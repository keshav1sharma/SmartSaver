package com.smartsaver.core.connectors

import com.smartsaver.core.http.ChallengeRecovery
import com.smartsaver.core.http.CookieBridge
import com.smartsaver.core.http.ProviderHttpClient
import com.smartsaver.core.http.ProviderHttpException
import com.smartsaver.core.model.CartCheckoutInfo
import com.smartsaver.core.model.CartFees
import com.smartsaver.core.model.CartLineItem
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.MatchType
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.PreExistingCartPolicy
import com.smartsaver.core.model.ProviderCartHandle
import com.smartsaver.core.model.QuoteFreshness
import com.smartsaver.core.model.QuoteStatus
import com.smartsaver.core.model.ShadowCartLedger
import com.smartsaver.core.model.WarmMode
import com.smartsaver.core.session.ProviderSessionGate
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.round

class InstamartConnector(
    private val httpClient: ProviderHttpClient,
    private val sessionGate: ProviderSessionGate,
    private val cookieBridge: CookieBridge,
    private val challengeRecovery: ChallengeRecovery? = null,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    },
) : StoreConnector {

    override val platformId: PlatformId = PlatformId.INSTAMART

    override suspend fun checkServiceabilityAndEta(pin: DeliveryPin): StoreContext {
        val warmMode = activeWarmMode()
        val expireWaf = !sessionGate.isWarmed(platformId)
        injectLocationCookies(pin, expireWaf = expireWaf)
        return sessionGate.execute(platformId, warmMode, ORIGIN) {
            selectLocation(pin)
        }
    }

    override suspend fun search(
        query: String,
        context: StoreContext,
        pin: DeliveryPin,
    ): List<StoreOffer> {
        val warmMode = activeWarmMode()
        if (!sessionGate.isWarmed(platformId)) {
            injectLocationCookies(pin, expireWaf = true)
        }
        return sessionGate.execute(platformId, warmMode, ORIGIN) {
            val body = buildJsonObject {
                put("query", query)
                put("facets", buildJsonArray {})
                put("sortAttribute", "")
                put("search_results_offset", "0")
                put("page_type", "INSTAMART_SEARCH_PAGE")
                put("is_pre_search_tag", false)
            }.toString()

            suspend fun tryWebViewSearch(fallbackStoreId: String?): List<StoreOffer>? {
                val webResp = sessionGate.fetchInPage(
                    platformId = platformId,
                    origin = ORIGIN,
                    url = SEARCH_URL,
                    method = "POST",
                    headers = buildInstamartHeaders(),
                    body = body,
                ) ?: return null
                if (webResp.statusCode != 200) return null
                if (isBodyRateLimited(webResp.body)) {
                    val locBody = buildSelectLocationBody(pin)
                    val locResp = sessionGate.fetchInPage(
                        platformId = platformId,
                        origin = ORIGIN,
                        url = SELECT_LOCATION_URL,
                        method = "POST",
                        headers = buildInstamartHeaders(),
                        body = locBody,
                    )
                    val refreshedId = locResp?.takeIf { it.statusCode == 200 }
                        ?.let { parseServiceability(it.body, pin).darkStoreId }
                        ?: fallbackStoreId
                    val retryResp = sessionGate.fetchInPage(
                        platformId = platformId,
                        origin = ORIGIN,
                        url = SEARCH_URL,
                        method = "POST",
                        headers = buildInstamartHeaders(),
                        body = body,
                    ) ?: return null
                    if (retryResp.statusCode != 200 || isBodyRateLimited(retryResp.body)) return null
                    challengeRecovery?.reset(platformId)
                    return parseSearchOffers(retryResp.body, refreshedId)
                }
                challengeRecovery?.reset(platformId)
                return parseSearchOffers(webResp.body, fallbackStoreId)
            }

            tryWebViewSearch(context.darkStoreId)?.takeIf { it.isNotEmpty() }?.let { return@execute it }

            val headers = buildInstamartHeaders()
            val response = try {
                val first = httpClient.post(SEARCH_URL, body = body, headers = headers)
                if (first.statusCode == HTTP_TOO_MANY_REQUESTS || isBodyRateLimited(first.body)) {
                    val refreshedContext = runCatching { selectLocation(pin) }.getOrNull()
                    val retryHeaders = buildInstamartHeaders()
                    val retried = httpClient.post(SEARCH_URL, body = body, headers = retryHeaders)
                    return@execute parseSearchOffers(retried.body, refreshedContext?.darkStoreId ?: context.darkStoreId)
                }
                first
            } catch (e: ProviderHttpException.ChallengeRequired) {
                if (e.statusCode != HTTP_TOO_MANY_REQUESTS) throw e
                challengeRecovery?.reset(platformId)
                val refreshedContext = runCatching { selectLocation(pin) }.getOrNull()
                val retryHeaders = buildInstamartHeaders()
                val retried = httpClient.post(SEARCH_URL, body = body, headers = retryHeaders)
                return@execute parseSearchOffers(retried.body, refreshedContext?.darkStoreId ?: context.darkStoreId)
            }
            parseSearchOffers(response.body, context.darkStoreId)
        }
    }

    private fun isBodyRateLimited(rawBody: String): Boolean {
        val statusCode = runCatching {
            json.parseToJsonElement(rawBody).jsonObject["statusCode"]?.asIntOrNull()
        }.getOrNull()
        return statusCode == HTTP_TOO_MANY_REQUESTS
    }

    override suspend fun fetchLiveBill(
        items: List<DesiredCartItem>,
        account: AccountPreferences,
        context: StoreContext,
        pin: DeliveryPin,
    ): CartQuote? = null

    override suspend fun syncCheckoutCart(
        items: List<DesiredCartItem>,
        policy: PreExistingCartPolicy,
        ledger: ShadowCartLedger?,
        context: StoreContext,
        pin: DeliveryPin,
    ): CheckoutSyncResult {
        if (items.isEmpty()) {
            return CheckoutSyncResult(
                synced = false,
                appliedPolicy = PreExistingCartPolicy.UNTOUCHED,
                errorMessage = "Refusing to sync or clear Instamart cart with empty items",
            )
        }
        val warmMode = activeWarmMode()
        if (!sessionGate.isWarmed(platformId)) {
            injectLocationCookies(pin, expireWaf = false)
        }
        sessionGate.ensureWarmed(platformId, warmMode, ORIGIN)

        var effectiveContext = context
        var fallbackStoreId = effectiveContext.darkStoreId?.toLongOrNull() ?: 0L
        val hasExplicitStoreId = items.any { item ->
            val handle = item.cartHandle as? ProviderCartHandle.Instamart
            (handle?.storeId?.toLongOrNull() ?: 0L) > 0L
        }
        if (fallbackStoreId == 0L && !hasExplicitStoreId) {
            val refreshed = runCatching { selectLocationViaBestTransport(pin) }.getOrNull()
            if (refreshed != null) {
                effectiveContext = refreshed
                fallbackStoreId = refreshed.darkStoreId?.toLongOrNull() ?: 0L
            }
        }

        val headers = buildInstamartHeaders()
        if (policy == PreExistingCartPolicy.REPLACED) {
            runCatching {
                postInstamartJson(
                    url = CART_CLEAR_URL,
                    body = """{"source":"USER_INITIATED"}""",
                    headers = headers,
                )
            }
        }

        var primaryStoreId = fallbackStoreId
        val storeIds = linkedSetOf<Long>()

        val itemsArray = buildJsonArray {
            items.forEach { item ->
                val handle = item.cartHandle as? ProviderCartHandle.Instamart
                    ?: throw IllegalArgumentException("Expected Instamart cart handle for ${item.catalogId}")
                val storeIdNum = handle.storeId.toLongOrNull() ?: fallbackStoreId
                if (primaryStoreId == 0L && storeIdNum > 0L) {
                    primaryStoreId = storeIdNum
                }
                if (storeIdNum > 0L) {
                    storeIds.add(storeIdNum)
                }
                add(
                    buildJsonObject {
                        put("quantity", item.quantity)
                        put("productId", handle.productId)
                        put("spin", handle.spin)
                        put("itemId", handle.itemId)
                        put(
                            "meta",
                            buildJsonObject {
                                put("type", "structure")
                                put("storeId", storeIdNum)
                            },
                        )
                        put("serviceLine", "INSTAMART")
                    },
                )
            }
        }
        if (storeIds.isEmpty() && primaryStoreId > 0L) {
            storeIds.add(primaryStoreId)
        }

        val payload = buildJsonObject {
            put(
                "data",
                buildJsonObject {
                    put("items", itemsArray)
                    put(
                        "cartMetaData",
                        buildJsonObject {
                            put("contactlessDelivery", false)
                            put("deliveryType", "INSTANT")
                            put("owner", "APP")
                            put("preferredAddressId", JsonNull)
                            put("ageConsentProvided", false)
                            put("useGiftBagPackaging", false)
                            put("useReusablePackaging", false)
                            put("incognitoCart", false)
                            put("includeConsents", buildJsonArray { add(JsonPrimitive("PHARMA")) })
                            put("primaryStoreId", primaryStoreId)
                            put("storeIds", buildJsonArray { storeIds.forEach { add(JsonPrimitive(it)) } })
                        },
                    )
                    put("cartType", "INSTAMART")
                },
            )
            put("source", "userInitiated")
            put(
                "cartAnalyticsMetaInfo",
                buildJsonObject {
                    put("actionType", "SYNC_CART")
                },
            )
        }.toString()

        val (statusCode, responseBody) = postInstamartJson(
            url = CART_SYNC_URL,
            body = payload,
            headers = buildInstamartHeaders(),
        )
        val quote = parseCartQuote(responseBody, items, effectiveContext)
        val synced = quote != null || isSuccessfulCartSyncResponse(statusCode, responseBody)
        val errorMessage = if (synced) {
            null
        } else {
            extractErrorMessage(responseBody) ?: "Failed to sync Instamart cart (HTTP $statusCode)"
        }

        return CheckoutSyncResult(
            synced = synced,
            quote = quote,
            appliedPolicy = policy,
            requiresIndexedDbClear = true,
            updatedLedger = ledger,
            errorMessage = errorMessage,
        )
    }

    override fun buildCheckoutHandoff(
        syncResult: CheckoutSyncResult,
        context: StoreContext,
    ): CheckoutHandoffDescriptor {
        val config = httpClient.currentConfig
        return CheckoutHandoffDescriptor(
            platformId = platformId,
            checkoutUrl = config.deepLinks.fallbackWebUrl ?: CHECKOUT_URL,
            appHandoffSupport = config.capabilities.appHandoffSupport,
            appHandoffNote = config.capabilities.appHandoffNote,
            clearIndexedDbBeforeLoad = true,
        )
    }

    private fun activeWarmMode(): WarmMode =
        httpClient.currentConfig.capabilities.warmMode.takeIf { it != WarmMode.NONE }
            ?: WarmMode.HIDDEN_WEBVIEW

    override suspend fun signOut() {
        val expiredCookies = listOf(
            "userLocation=; Max-Age=0; Path=/; Secure",
            "dadl=; Max-Age=0; Path=/; Secure",
            "aws-waf-token=; Max-Age=0; Path=/; Secure",
            "_sid=; Max-Age=0; Path=/; Secure",
            "_cid=; Max-Age=0; Path=/; Secure",
            "tid=; Max-Age=0; Path=/; Secure",
        )
        cookieBridge.persistSetCookies(ORIGIN, expiredCookies)
        httpClient.incrementSessionGeneration()
        sessionGate.markEvicted(platformId)
    }

    override suspend fun fetchProductDetails(
        catalogId: String,
        cartHandle: ProviderCartHandle,
        context: StoreContext,
        pin: DeliveryPin,
    ): StoreProductDetails? = runCatching {
        val productId = when (cartHandle) {
            is ProviderCartHandle.Instamart -> cartHandle.productId
            is ProviderCartHandle.Simple -> cartHandle.productId
            else -> catalogId
        }.trim()
        if (productId.isEmpty()) return null
        val url = "$ORIGIN/api/instamart/item/$productId/widgets"
        val headers = buildInstamartHeaders()
        val rawBody = sessionGate.fetchInPage(
            platformId = platformId,
            origin = ORIGIN,
            url = url,
            method = "GET",
            headers = headers,
        )?.takeIf { it.statusCode == 200 }?.body
            ?: runCatching { httpClient.get(url, headers = headers) }.getOrNull()
                ?.takeIf { it.statusCode == 200 }?.body
            ?: return null
        parseInstamartProductDetails(rawBody)
    }.getOrNull()

    private fun parseInstamartProductDetails(rawBody: String): StoreProductDetails? {
        val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull() ?: return null
        val data = root["data"]?.asObjectOrNull() ?: return null
        val itemObj = data["item"]?.asObjectOrNull() ?: data
        val variations = itemObj["variations"]?.asArrayOrNull().orEmpty()
        val firstVar = variations.firstOrNull()?.asObjectOrNull()

        val images = linkedSetOf<String>()
        listOfNotNull(firstVar, itemObj, data).forEach { obj ->
            obj["images"]?.asArrayOrNull()?.forEach { el ->
                el.asStringOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                    images.add(if (raw.startsWith("http")) raw else "$IMAGE_CDN_BASE/$raw")
                }
            }
            obj["imageIds"]?.asArrayOrNull()?.forEach { el ->
                el.asStringOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                    images.add(if (raw.startsWith("http")) raw else "$IMAGE_CDN_BASE/$raw")
                }
            }
        }
        val highlights = linkedMapOf<String, String>()
        var description: String? = cleanProductText(
            firstVar?.get("sku_description")?.asStringOrNull()
                ?: itemObj["description"]?.asStringOrNull()
                ?: data["description"]?.asStringOrNull(),
        )
        var returnPolicy: String? = firstVar?.let { extractInstamartReturnPolicy(it, itemObj) }

        data["cards"]?.asArrayOrNull()?.forEach { cardEl ->
            val card = cardEl.asObjectOrNull()?.get("card")?.asObjectOrNull()?.get("card")?.asObjectOrNull()
                ?: cardEl.asObjectOrNull()?.get("card")?.asObjectOrNull()
                ?: cardEl.asObjectOrNull()
                ?: return@forEach
            val header = card["header"]?.asStringOrNull()
                ?: card["title"]?.asStringOrNull()
                ?: ""
            val body = cleanProductText(
                card["description"]?.asStringOrNull()
                    ?: card["text"]?.asStringOrNull(),
            )
            if (!body.isNullOrBlank()) {
                val lower = header.lowercase()
                when {
                    "return" in lower || "replace" in lower || "refund" in lower -> {
                        if (returnPolicy == null) returnPolicy = body
                    }
                    "description" in lower || "about" in lower || "highlight" in lower -> {
                        if (description == null || body.length > description!!.length) description = body
                    }
                }
            }
            card["attributeValues"]?.asArrayOrNull()?.forEach { attrEl ->
                val attr = attrEl.asObjectOrNull() ?: return@forEach
                val k = attr["key"]?.asStringOrNull()?.trim() ?: attr["name"]?.asStringOrNull()?.trim()
                val v = cleanProductText(attr["value"]?.asStringOrNull())
                if (!k.isNullOrBlank() && !v.isNullOrBlank() && highlights.size < 20) {
                    val lower = k.lowercase()
                    if (("return" in lower || "replace" in lower) && returnPolicy == null) {
                        returnPolicy = v
                    }
                    highlights[k] = v
                }
            }
        }

        if (images.isEmpty() && description == null && returnPolicy == null && highlights.isEmpty()) {
            return null
        }
        return StoreProductDetails(
            imageUrls = images.toList(),
            description = description,
            returnPolicy = returnPolicy,
            highlights = highlights,
        )
    }

    private suspend fun buildInstamartHeaders(): Map<String, String> {
        val cookies = parseCookies(cookieBridge.getCookieHeader(ORIGIN))
        val rawDeviceId = cookies["deviceId"] ?: cookies["_device_id"] ?: cookies["sw_device_id"]
        val deviceId = rawDeviceId
            ?.removePrefix("s%3A")
            ?.removePrefix("s:")
            ?.substringBefore('.')
            ?.takeIf { it.isNotBlank() }
        return buildMap {
            putAll(defaultHeaders())
            put("priority", "u=4")
            if (!deviceId.isNullOrBlank()) {
                put("x-device-id", deviceId)
            }
        }
    }

    private fun buildSelectLocationBody(pin: DeliveryPin): String = buildJsonObject {
        put(
            "data",
            buildJsonObject {
                put("lat", round7(pin.lat))
                put("lng", round7(pin.lng))
                put("address", pin.formattedAddress)
                put("addressId", pin.addressId)
                put("annotation", pin.label)
                put("name", pin.label)
                put("clientId", "INSTAMART-APP")
            },
        )
    }.toString()

    private suspend fun postInstamartJson(
        url: String,
        body: String,
        headers: Map<String, String>,
    ): Pair<Int, String> {
        val webResp = sessionGate.fetchInPage(
            platformId = platformId,
            origin = ORIGIN,
            url = url,
            method = "POST",
            headers = headers,
            body = body,
        )
        if (webResp != null && webResp.statusCode in 200..299) {
            return webResp.statusCode to webResp.body
        }
        val response = httpClient.post(url, body = body, headers = headers)
        return response.statusCode to response.body
    }

    private suspend fun selectLocationViaBestTransport(pin: DeliveryPin): StoreContext {
        val body = buildSelectLocationBody(pin)
        val headers = buildInstamartHeaders()
        val (_, responseBody) = postInstamartJson(SELECT_LOCATION_URL, body, headers)
        return parseServiceability(responseBody, pin)
    }

    private fun isSuccessfulCartSyncResponse(statusCode: Int, rawBody: String): Boolean {
        if (statusCode !in 200..299) return false
        val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull() ?: return false
        val bodyStatus = root["statusCode"]?.asIntOrNull()
        if (bodyStatus != null && bodyStatus != 0) return false
        val data = root["data"]?.asObjectOrNull() ?: return false
        return data.isNotEmpty()
    }

    private fun extractErrorMessage(rawBody: String): String? {
        val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull() ?: return null
        return root["statusMessage"]?.asStringOrNull()?.takeIf { it.isNotBlank() }
            ?: root["message"]?.asStringOrNull()?.takeIf { it.isNotBlank() }
    }

    private suspend fun injectLocationCookies(pin: DeliveryPin, expireWaf: Boolean) {
        val lat = round7(pin.lat)
        val lng = round7(pin.lng)
        val locationJson = buildJsonObject {
            put("address", pin.formattedAddress)
            put("lat", lat)
            put("lng", lng)
            put("id", pin.addressId)
            put("annotation", pin.label)
            put("name", pin.label)
        }.toString()

        val cookies = mutableListOf(
            "address=; Max-Age=0; Path=/",
            "addressId=; Max-Age=0; Path=/",
            "lat=; Max-Age=0; Path=/",
            "lng=; Max-Age=0; Path=/",
            "LocSrc=; Max-Age=0; Path=/",
            "userLocation=${locationJson.encodeURLParameter()}; Path=/; Secure",
            "dadl=true; Path=/; Secure",
        )
        if (expireWaf) {
            cookies.add("aws-waf-token=; Max-Age=0; Path=/; Secure")
        }
        cookieBridge.persistSetCookies(ORIGIN, cookies)
    }

    private suspend fun selectLocation(pin: DeliveryPin): StoreContext {
        val headers = buildInstamartHeaders()
        val body = buildSelectLocationBody(pin)
        val response = httpClient.post(SELECT_LOCATION_URL, body = body, headers = headers)
        return parseServiceability(response.body, pin)
    }

    private fun parseServiceability(rawBody: String, pin: DeliveryPin): StoreContext {
        val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
            ?: return nonServiceableContext(pin)

        val podList = root["data"]?.asObjectOrNull()
            ?.get("configs")?.asObjectOrNull()
            ?.get("IM_PAGE_CONFIGS")?.asObjectOrNull()
            ?.get("configInfo")?.asObjectOrNull()
            ?.get("card")?.asObjectOrNull()
            ?.get("podDetailsList")?.asArrayOrNull()
            ?: return nonServiceableContext(pin)

        val validPod = podList
            .mapNotNull { it.asObjectOrNull() }
            .sortedBy { it["priority"]?.asIntOrNull() ?: Int.MAX_VALUE }
            .firstOrNull { pod ->
                val podId = pod["podId"]?.asStringOrNull()?.trim().orEmpty()
                NUMERIC_POD_REGEX.matches(podId)
            } ?: return nonServiceableContext(pin)

        val podId = validPod["podId"]?.asStringOrNull()?.trim() ?: return nonServiceableContext(pin)
        val serviceabilityDetails = validPod["serviceabilityDetails"]?.asObjectOrNull()
        val status = serviceabilityDetails?.get("serviceabilityStatus")?.asStringOrNull()
        val isServiceable = status == null ||
            status.equals("SERVICEABLE", ignoreCase = true) ||
            status.equals("SERVICEABILITY_STATUS_SERVICEABLE", ignoreCase = true) ||
            status.equals("OPEN", ignoreCase = true)
        val slaMinutes = serviceabilityDetails?.get("sla")?.asIntOrNull()
            ?: serviceabilityDetails?.get("sla")?.asStringOrNull()?.let(::extractFirstInt)

        return StoreContext(
            platformId = platformId,
            addressId = pin.addressId,
            darkStoreId = podId,
            isServiceable = isServiceable,
            etaMinutes = slaMinutes,
            minOrderPaise = httpClient.currentConfig.feeSlabs.minOrderPaise,
        )
    }

    private fun parseSearchOffers(rawBody: String, fallbackStoreId: String?): List<StoreOffer> {
        val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
            ?: return emptyList()
        val cards = root["data"]?.asObjectOrNull()?.get("cards")?.asArrayOrNull() ?: return emptyList()
        val offers = mutableListOf<StoreOffer>()

        for (cardElement in cards) {
            val cardObj = cardElement.asObjectOrNull() ?: continue
            val grid = cardObj["card"]?.asObjectOrNull()?.get("gridElements")?.asObjectOrNull()
                ?: cardObj["card"]?.asObjectOrNull()?.get("card")?.asObjectOrNull()?.get("gridElements")?.asObjectOrNull()
                ?: cardObj["gridElements"]?.asObjectOrNull()
                ?: continue
            val items = grid["infoWithStyle"]?.asObjectOrNull()?.get("items")?.asArrayOrNull() ?: continue

            for (itemElement in items) {
                val itemObj = itemElement.asObjectOrNull() ?: continue
                val variations = itemObj["variations"]?.asArrayOrNull().orEmpty()
                val firstVar = variations.firstOrNull()?.asObjectOrNull()
                val productId = itemObj["product_id"]?.asStringOrNull()
                    ?: itemObj["productId"]?.asStringOrNull()
                    ?: itemObj["id"]?.asStringOrNull()
                    ?: firstVar?.get("spinId")?.asStringOrNull()
                    ?: firstVar?.get("skuId")?.asStringOrNull()
                    ?: continue
                val itemTitle = itemObj["display_name"]?.asStringOrNull()
                    ?: itemObj["displayName"]?.asStringOrNull()
                    ?: itemObj["name"]?.asStringOrNull()
                    ?: continue
                val brand = itemObj["brand"]?.asStringOrNull()
                    ?: firstVar?.get("brandName")?.asStringOrNull()
                val itemInStock = itemObj["inStock"]?.asBooleanOrNull()
                    ?: itemObj["isAvail"]?.asBooleanOrNull()

                for (varElement in variations) {
                    val v = varElement.asObjectOrNull() ?: continue
                    val itemId = v["id"]?.asStringOrNull()
                        ?: v["skuId"]?.asStringOrNull()
                        ?: continue
                    val spin = v["spin"]?.asStringOrNull()
                        ?: v["spinId"]?.asStringOrNull()
                        ?: ""
                    val storeId = v["store_id"]?.asStringOrNull()
                        ?: v["storeId"]?.asStringOrNull()
                        ?: v["podId"]?.asStringOrNull()
                        ?: itemObj["storeId"]?.asStringOrNull()
                        ?: fallbackStoreId.orEmpty()

                    val priceObj = v["price"]?.asObjectOrNull()
                    val offerPaise = v["offer_price_paise"]?.asLongOrNull()
                        ?: moneyElementToPaise(v["offer_price"] ?: priceObj?.get("offer_price") ?: priceObj?.get("offerPrice"))
                        ?: moneyElementToPaise(priceObj?.get("store_price") ?: v["store_price"])
                        ?: moneyElementToPaise(v["mrp"] ?: priceObj?.get("mrp"))
                        ?: continue
                    val mrpPaise = v["mrp_paise"]?.asLongOrNull()
                        ?: moneyElementToPaise(v["mrp"] ?: priceObj?.get("mrp"))
                        ?: offerPaise

                    val inventoryObj = v["inventory"]?.asObjectOrNull()
                    val inStockFlag = v["inStock"]?.asBooleanOrNull()
                        ?: v["isAvail"]?.asBooleanOrNull()
                        ?: inventoryObj?.get("inStock")?.asBooleanOrNull()
                        ?: itemInStock
                    val inventoryCount = v["inventory"]?.asIntOrNull()
                    val inStock = inStockFlag ?: ((inventoryCount ?: 1) > 0)

                    val title = v["display_name"]?.asStringOrNull()
                        ?: v["displayName"]?.asStringOrNull()
                        ?: itemTitle
                    val weightGrams = v["weightInGrams"]?.asIntOrNull()
                    val packText = v["quantity"]?.asStringOrNull()
                        ?: v["quantityDescription"]?.asStringOrNull()
                        ?: weightGrams?.let { "${it} g" }
                        ?: ""
                    val imageUrls = buildList {
                        v["images"]?.asArrayOrNull()?.forEach { el ->
                            el.asStringOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
                        }
                        v["imageIds"]?.asArrayOrNull()?.forEach { el ->
                            el.asStringOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { id ->
                                val resolved = if (id.startsWith("http")) id else "$IMAGE_CDN_BASE/$id"
                                add(resolved)
                            }
                        }
                        itemObj["imageIds"]?.asArrayOrNull()?.forEach { el ->
                            el.asStringOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { id ->
                                val resolved = if (id.startsWith("http")) id else "$IMAGE_CDN_BASE/$id"
                                add(resolved)
                            }
                        }
                    }.distinct()
                    val imageUrl = imageUrls.firstOrNull()
                    val description = cleanProductText(
                        v["sku_description"]?.asStringOrNull()
                            ?: v["description"]?.asStringOrNull()
                            ?: itemObj["description"]?.asStringOrNull()
                            ?: itemObj["shortDescription"]?.asStringOrNull(),
                    )
                    val returnPolicy = extractInstamartReturnPolicy(v, itemObj)
                    val highlights = buildMap {
                        brand?.takeIf { it.isNotBlank() }?.let { put("Brand", it) }
                        (v["category"]?.asStringOrNull() ?: itemObj["category"]?.asStringOrNull())
                            ?.trim()?.takeIf { it.isNotEmpty() }?.let { put("Category", it) }
                        (v["subCategory"]?.asStringOrNull() ?: itemObj["subCategory"]?.asStringOrNull())
                            ?.trim()?.takeIf { it.isNotEmpty() }?.let { put("Sub-category", it) }
                        (v["shelfLife"]?.asStringOrNull() ?: v["shelf_life"]?.asStringOrNull()
                            ?: itemObj["meta"]?.asObjectOrNull()?.get("shelfLife")?.asStringOrNull())
                            ?.trim()?.takeIf { it.isNotEmpty() }?.let { put("Shelf life", it) }
                        (v["countryOfOrigin"]?.asStringOrNull() ?: v["country_of_origin"]?.asStringOrNull()
                            ?: itemObj["meta"]?.asObjectOrNull()?.get("countryOfOrigin")?.asStringOrNull())
                            ?.trim()?.takeIf { it.isNotEmpty() }?.let { put("Country of origin", it) }
                        (v["manufacturerName"]?.asStringOrNull() ?: itemObj["meta"]?.asObjectOrNull()?.get("manufacturerName")?.asStringOrNull())
                            ?.trim()?.takeIf { it.isNotEmpty() }?.let { put("Manufacturer", it) }
                        val ratingVal = itemObj["rating"]?.asStringOrNull()
                            ?: v["rating"]?.asStringOrNull()
                        ratingVal?.trim()?.takeIf { it.isNotEmpty() && it != "0" }?.let { put("Rating", it) }
                    }

                    offers.add(
                        StoreOffer(
                            platformId = platformId,
                            catalogId = itemId,
                            title = title,
                            brand = brand,
                            packText = packText,
                            pricePaise = offerPaise,
                            mrpPaise = mrpPaise,
                            inStock = inStock,
                            imageUrl = imageUrl,
                            cartHandle = ProviderCartHandle.Instamart(
                                productId = productId,
                                itemId = itemId,
                                spin = spin,
                                storeId = storeId,
                            ),
                            imageUrls = imageUrls,
                            description = description,
                            returnPolicy = returnPolicy,
                            highlights = highlights,
                        ),
                    )
                }
            }
        }
        return offers
    }

    private fun parseCartQuote(
        rawBody: String,
        requestedItems: List<DesiredCartItem>,
        context: StoreContext,
    ): CartQuote? {
        val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull() ?: return null
        val data = root["data"]?.asObjectOrNull() ?: return null
        val billRoot = data["bill"]?.asObjectOrNull() ?: return null
        val bill = billRoot["billBreakupDetails"]?.asObjectOrNull() ?: billRoot

        fun feeToPaise(element: JsonElement?): Long? {
            if (element is JsonObject) {
                return rupeesElementToPaise(element["price"])
                    ?: rupeesElementToPaise(element["value"])
                    ?: moneyElementToPaise(element)
            }
            return rupeesElementToPaise(element)
        }

        val responseItems = data["items"]?.asArrayOrNull().orEmpty().mapNotNull { it.asObjectOrNull() }
        val oosItemIds = responseItems
            .filter { it["outOfStock"]?.asBooleanOrNull() == true }
            .mapNotNull { it["itemId"]?.asStringOrNull() }
            .toSet()

        val lineItems = requestedItems.map { item ->
            val handle = item.cartHandle as? ProviderCartHandle.Instamart
            val isOos = handle != null && handle.itemId in oosItemIds
            CartLineItem(
                catalogId = item.catalogId,
                title = item.title,
                quantity = if (isOos) 0 else item.quantity,
                unitPricePaise = item.unitPricePaise,
                mrpPaise = item.mrpPaise,
                matchType = if (isOos) MatchType.OOS else MatchType.EXACT,
            )
        }

        val itemTotalPaise = bill["itemTotal_paise"]?.asLongOrNull()
            ?: rupeesElementToPaise(bill["itemTotal"])
            ?: rupeesElementToPaise(billRoot["itemTotal"])
            ?: requestedItems.sumOf { it.unitPricePaise * it.quantity }
        val deliveryPaise = bill["deliveryFeeAfterDiscount_paise"]?.asLongOrNull()
            ?: feeToPaise(bill["deliveryFeeAfterDiscount"])
            ?: feeToPaise(bill["deliveryFee"])
            ?: 0L
        val handlingPaise = feeToPaise(bill["packagingFee"]) ?: 0L
        val smallCartPaise = feeToPaise(bill["smallCartCharge"]) ?: 0L
        val surgePaise = feeToPaise(bill["surgeFee"]) ?: 0L
        val gstPaise = feeToPaise(bill["gst"]) ?: feeToPaise(billRoot["gst"]) ?: 0L
        val toPayPaise = bill["toPay_paise"]?.asLongOrNull()
            ?: rupeesElementToPaise(bill["toPay"])
            ?: rupeesElementToPaise(billRoot["toPay"])
            ?: (itemTotalPaise + deliveryPaise + handlingPaise + smallCartPaise + surgePaise + gstPaise)

        val feeSlabs = httpClient.currentConfig.feeSlabs
        val freeThreshold = feeSlabs.freeDeliveryThresholdPaise.takeIf { it > 0L }
        val amountToFree = if (freeThreshold != null) {
            (freeThreshold - itemTotalPaise).coerceAtLeast(0L)
        } else {
            null
        }

        val status = if (oosItemIds.isNotEmpty()) QuoteStatus.PARTIAL_OOS else QuoteStatus.READY

        return CartQuote(
            platformId = platformId,
            status = status,
            quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
            lineItems = lineItems,
            itemSubtotalPaise = itemTotalPaise,
            mrpTotalPaise = requestedItems.sumOf { it.mrpPaise * it.quantity },
            missingItemsCount = oosItemIds.size,
            fees = CartFees(
                deliveryPaise = deliveryPaise,
                handlingPaise = handlingPaise,
                smallCartPaise = smallCartPaise,
                surgePaise = surgePaise,
                taxOnChargesPaise = gstPaise,
            ),
            freeDeliveryThresholdPaise = freeThreshold,
            amountToFreeDeliveryPaise = amountToFree,
            netPayablePaise = toPayPaise,
            etaMinutes = context.etaMinutes,
            checkout = CartCheckoutInfo(
                inAppWebviewReady = true,
                appHandoffSupport = httpClient.currentConfig.capabilities.appHandoffSupport,
                appHandoffNote = httpClient.currentConfig.capabilities.appHandoffNote,
            ),
        )
    }

    private fun nonServiceableContext(pin: DeliveryPin): StoreContext = StoreContext(
        platformId = platformId,
        addressId = pin.addressId,
        darkStoreId = null,
        isServiceable = false,
        etaMinutes = null,
        minOrderPaise = httpClient.currentConfig.feeSlabs.minOrderPaise,
    )

    private fun defaultHeaders(): Map<String, String> = mapOf(
        "Accept" to "application/json, text/plain, */*",
        "Origin" to ORIGIN,
        "Referer" to "$ORIGIN/instamart",
        "Content-Type" to "application/json",
        "x-build-version" to BUILD_VERSION,
    )

    companion object {
        const val ORIGIN = "https://www.swiggy.com"
        private const val SELECT_LOCATION_URL = "$ORIGIN/api/instamart/home/select-location/v2"
        private const val SEARCH_URL = "$ORIGIN/api/instamart/search/v2?offset=0&ageConsent=false&voiceSearchTrackingId="
        private const val CART_SYNC_URL = "$ORIGIN/api/instamart/checkout/v2/cart?pageType=INSTAMART_CART"
        private const val CART_CLEAR_URL = "$ORIGIN/api/instamart/checkout/v2/cart/clear"
        private const val CHECKOUT_URL = "$ORIGIN/instamart/checkout"
        private const val IMAGE_CDN_BASE = "https://instamart-media-assets.swiggy.com/swiggy/image/upload/fl_lossy,f_auto,q_auto,h_600"
        private const val BUILD_VERSION = "2.372.0"
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private val NUMERIC_POD_REGEX = Regex("^\\d+$")
    }
}

private fun round7(value: Double): Double = round(value * 10_000_000.0) / 10_000_000.0

internal fun parseCookies(header: String?): Map<String, String> {
    if (header.isNullOrBlank()) return emptyMap()
    return header.split(";")
        .mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null
            else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
        }
        .toMap()
}

internal fun extractFirstInt(text: String): Int? =
    Regex("\\d+").find(text)?.value?.toIntOrNull()

internal fun rupeesElementToPaise(element: JsonElement?): Long? {
    val primitive = element as? JsonPrimitive ?: return null
    val number = primitive.doubleOrNull ?: return null
    return round(number * 100.0).toLong()
}

internal fun moneyElementToPaise(element: JsonElement?): Long? {
    if (element is JsonObject) {
        val units = element["units"]?.asLongOrNull()
            ?: element["units"]?.asStringOrNull()?.toLongOrNull()
            ?: return null
        val nanos = element["nanos"]?.asLongOrNull()
            ?: element["nanos"]?.asStringOrNull()?.toLongOrNull()
            ?: 0L
        return units * 100L + round(nanos / 10_000_000.0).toLong()
    }
    return rupeesElementToPaise(element)
}

internal fun cleanProductText(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val cleaned = raw
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</p>", RegexOption.IGNORE_CASE), "\n\n")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
    return cleaned.takeIf { it.isNotEmpty() }
}

private fun extractInstamartReturnPolicy(variation: JsonObject, item: JsonObject): String? {
    val vMeta = variation["meta"]?.asObjectOrNull()
    val iMeta = item["meta"]?.asObjectOrNull()
    val explicit = variation["returnPolicy"]?.asStringOrNull()
        ?: variation["return_policy"]?.asStringOrNull()
        ?: variation["replacementPolicy"]?.asStringOrNull()
        ?: vMeta?.get("returnPolicy")?.asStringOrNull()
        ?: item["returnPolicy"]?.asStringOrNull()
        ?: iMeta?.get("returnPolicy")?.asStringOrNull()
    cleanProductText(explicit)?.let { return it }
    val returnable = variation["isReturnable"]?.asBooleanOrNull()
        ?: vMeta?.get("isReturnable")?.asBooleanOrNull()
        ?: item["isReturnable"]?.asBooleanOrNull()
        ?: iMeta?.get("isReturnable")?.asBooleanOrNull()
    return when (returnable) {
        true -> "Returnable (check window in Instamart)"
        false -> "Non-returnable item"
        null -> null
    }
}

internal fun JsonElement.asObjectOrNull(): JsonObject? = this as? JsonObject
internal fun JsonElement.asArrayOrNull(): JsonArray? = this as? JsonArray
internal fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
internal fun JsonElement.asIntOrNull(): Int? = (this as? JsonPrimitive)?.intOrNull
internal fun JsonElement.asLongOrNull(): Long? = (this as? JsonPrimitive)?.longOrNull
internal fun JsonElement.asBooleanOrNull(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull
