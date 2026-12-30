package com.smartsaver.core.connectors

import com.smartsaver.core.http.CookieBridge
import com.smartsaver.core.http.ProviderHttpClient
import com.smartsaver.core.http.ProviderHttpException
import com.smartsaver.core.model.AppHandoffSupport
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
import io.ktor.http.encodeURLQueryComponent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToLong

data class BlinkitSessionTokens(
    val accessToken: String,
    val authKey: String,
    val deviceId: String? = null,
) {
    fun hasAuthCredentials(): Boolean = accessToken.isNotBlank() || authKey.isNotBlank()
}

class BlinkitConnector(
    private val httpClient: ProviderHttpClient,
    private val cookieBridge: CookieBridge,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val tokenProvider: suspend () -> BlinkitSessionTokens? = { null },
    private val tokenRefresher: suspend () -> BlinkitSessionTokens? = { null },
    private val onSignOutCallback: (suspend () -> Unit)? = null,
    private val sessionGate: ProviderSessionGate? = null,
) : StoreConnector {
    override val platformId: PlatformId = PlatformId.BLINKIT

    override suspend fun checkServiceabilityAndEta(pin: DeliveryPin): StoreContext {
        val locationUrl = "$BASE_URL/location/info?lat=${pin.lat}&lon=${pin.lng}"
        val locationResponse = httpClient.get(
            url = locationUrl,
            headers = defaultHeaders(),
        )
        val locationObj = parseJsonObject(locationResponse.body)
        val isServiceable = locationObj["is_serviceable"]?.jsonPrimitive?.booleanOrNull ?: true
        val merchantId = locationObj["merchant_id"]?.jsonPrimitive?.contentOrNull
            ?: locationObj["store_id"]?.jsonPrimitive?.contentOrNull

        val etaResponse = httpClient.get(
            url = "$BASE_URL/v1/consumerweb/eta",
            headers = defaultHeaders() + mapOf(
                "lat" to pin.lat.toString(),
                "lon" to pin.lng.toString(),
            ),
        )
        val etaObj = parseJsonObject(etaResponse.body)
        val etaMinutes = etaObj["eta_in_minutes"]?.jsonPrimitive?.intOrNull
        val etaStoreId = etaObj["store_id"]?.jsonPrimitive?.contentOrNull
            ?: etaObj["merchant_id"]?.jsonPrimitive?.contentOrNull

        val metadata = buildMap {
            merchantId?.let { put("merchant_id", it) }
            etaObj["status_code"]?.jsonPrimitive?.contentOrNull?.let { put("status_code", it) }
        }

        return StoreContext(
            platformId = PlatformId.BLINKIT,
            addressId = pin.addressId,
            darkStoreId = merchantId ?: etaStoreId,
            isServiceable = isServiceable,
            etaMinutes = etaMinutes,
            minOrderPaise = httpClient.currentConfig.feeSlabs.minOrderPaise,
            providerMetadata = metadata,
        )
    }

    override suspend fun search(query: String, context: StoreContext, pin: DeliveryPin): List<StoreOffer> {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty()) return emptyList()

        val searchPages = readIntKnob("searchPages", DEFAULT_SEARCH_PAGES)
        val pageSize = readIntKnob("searchPageSize", DEFAULT_SEARCH_PAGE_SIZE)
        val resultLimit = readIntKnob("searchResultLimit", DEFAULT_SEARCH_RESULT_LIMIT)
        val encodedQuery = trimmedQuery.encodeURLQueryComponent()

        val tokens = runCatching { tokenProvider() }.getOrNull()
        val deviceId = extractCookieValue(cookieBridge.getCookieHeader(BASE_URL), DEVICE_ID_COOKIE)
            ?: tokens?.deviceId?.takeIf { it.isNotBlank() }

        val headers = buildMap {
            putAll(defaultHeaders())
            put("lat", pin.lat.toString())
            put("lon", pin.lng.toString())
            if (!deviceId.isNullOrBlank()) {
                put("device_id", deviceId)
            }
            if (tokens != null) {
                if (tokens.authKey.isNotBlank()) put("auth_key", tokens.authKey)
                if (tokens.accessToken.isNotBlank()) put("access_token", tokens.accessToken)
            }
        }

        val offers = mutableListOf<StoreOffer>()
        val seenIds = mutableSetOf<String>()

        for (page in 0 until searchPages) {
            if (offers.size >= resultLimit) break
            val offset = page * pageSize
            val url = "$BASE_URL/v1/layout/search?q=$encodedQuery&offset=$offset&limit=$pageSize"
            val response = httpClient.post(
                url = url,
                body = "{}",
                headers = headers,
            )
            val pageOffers = parseSearchOffers(response.body)
            if (pageOffers.isEmpty()) break

            for (offer in pageOffers) {
                if (seenIds.add(offer.catalogId)) {
                    offers.add(offer)
                    if (offers.size >= resultLimit) break
                }
            }
        }

        return offers
    }

    override suspend fun fetchLiveBill(
        items: List<DesiredCartItem>,
        account: AccountPreferences,
        context: StoreContext,
        pin: DeliveryPin,
    ): CartQuote? {
        if (items.isEmpty()) return null

        val initialTokens = runCatching { tokenProvider() }.getOrNull()
        val effectiveTokens = if (account.isSignedIn && (initialTokens == null || !initialTokens.hasAuthCredentials())) {
            runCatching { tokenRefresher() }.getOrNull() ?: initialTokens
        } else {
            initialTokens
        }
        if (account.isSignedIn && (effectiveTokens == null || !effectiveTokens.hasAuthCredentials())) {
            return errorQuote(QuoteStatus.AUTH_REQUIRED, context.etaMinutes)
        }

        val deviceId = extractCookieValue(cookieBridge.getCookieHeader(BASE_URL), DEVICE_ID_COOKIE)
            ?: effectiveTokens?.deviceId?.takeIf { it.isNotBlank() }
        val body = buildCartBillRequestBody(items)

        return try {
            val response = executeBillRequest(body, pin, effectiveTokens, deviceId)
            parseLiveBill(response.body, items, context.etaMinutes)
        } catch (_: ProviderHttpException.SessionExpired) {
            val refreshed = runCatching { tokenRefresher() }.getOrNull()
            if (refreshed == null || !refreshed.hasAuthCredentials()) {
                return errorQuote(
                    if (effectiveTokens == null || !effectiveTokens.hasAuthCredentials()) {
                        QuoteStatus.AUTH_REQUIRED
                    } else {
                        QuoteStatus.EXPIRED_SESSION
                    },
                    context.etaMinutes,
                )
            }
            val refreshedDeviceId = extractCookieValue(cookieBridge.getCookieHeader(BASE_URL), DEVICE_ID_COOKIE)
                ?: refreshed.deviceId?.takeIf { it.isNotBlank() }
                ?: deviceId
            try {
                val retryResponse = executeBillRequest(body, pin, refreshed, refreshedDeviceId)
                parseLiveBill(retryResponse.body, items, context.etaMinutes)
            } catch (_: ProviderHttpException.SessionExpired) {
                errorQuote(QuoteStatus.EXPIRED_SESSION, context.etaMinutes)
            }
        }
    }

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
                appliedPolicy = policy,
                errorMessage = "Cannot sync an empty cart",
            )
        }

        val localStoragePayload = mapOf(
            LOCAL_STORAGE_LOCATION_KEY to buildLocalStorageLocationJson(pin),
            LOCAL_STORAGE_CART_KEY to buildLocalStorageCartJson(items),
        )

        sessionGate?.let { gate ->
            runCatching {
                gate.ensureWarmed(PlatformId.BLINKIT, WarmMode.HIDDEN_WEBVIEW, BASE_URL)
            }
        }
        val deviceId = extractCookieValue(cookieBridge.getCookieHeader(BASE_URL), DEVICE_ID_COOKIE)

        val shareHeaders = buildMap {
            putAll(defaultHeaders())
            put("Referer", DEFAULT_CHECKOUT_URL)
            put("lat", pin.lat.toString())
            put("lon", pin.lng.toString())
            if (!deviceId.isNullOrBlank()) {
                put("device_id", deviceId)
            }
        }
        val shareBody = buildShareCartRequestBody(items)
        val shareUrl = "$BASE_URL/v1/assist/cart/share"
        var shareError: String? = null

        val inPageResponse = sessionGate?.let { gate ->
            runCatching {
                gate.fetchInPage(
                    platformId = PlatformId.BLINKIT,
                    origin = BASE_URL,
                    url = shareUrl,
                    method = "POST",
                    headers = shareHeaders,
                    body = shareBody,
                )
            }.getOrNull()
        }

        val shareCartUrl = when {
            inPageResponse != null && inPageResponse.statusCode in 200..299 -> {
                parseShareCartDeeplink(inPageResponse.body).also { parsed ->
                    if (parsed == null) {
                        shareError = "Blinkit share response did not include a cart link."
                    }
                }
            }
            inPageResponse != null -> {
                shareError = "Blinkit share HTTP ${inPageResponse.statusCode}: ${inPageResponse.body.take(120)}"
                null
            }
            else -> {
                runCatching {
                    val response = httpClient.post(
                        url = shareUrl,
                        body = shareBody,
                        headers = shareHeaders,
                    )
                    parseShareCartDeeplink(response.body)
                }.onFailure { err ->
                    shareError = err.message ?: "Failed to create Blinkit share-cart link."
                }.getOrNull()
            }
        }

        return CheckoutSyncResult(
            synced = true,
            appliedPolicy = policy,
            shareCartUrl = shareCartUrl,
            localStoragePayload = localStoragePayload,
            requiresIndexedDbClear = false,
            updatedLedger = ledger,
            errorMessage = shareError,
        )
    }

    override fun buildCheckoutHandoff(
        syncResult: CheckoutSyncResult,
        context: StoreContext,
    ): CheckoutHandoffDescriptor {
        val config = httpClient.currentConfig
        val checkoutUrl = config.deepLinks.fallbackWebUrl ?: DEFAULT_CHECKOUT_URL
        return CheckoutHandoffDescriptor(
            platformId = PlatformId.BLINKIT,
            checkoutUrl = checkoutUrl,
            appHandoffSupport = config.capabilities.appHandoffSupport,
            appHandoffNote = config.capabilities.appHandoffNote,
            shareCartDeeplink = syncResult.shareCartUrl,
            localStoragePreload = syncResult.localStoragePayload,
            clearIndexedDbBeforeLoad = false,
        )
    }

    override suspend fun signOut() {
        httpClient.incrementSessionGeneration()
        onSignOutCallback?.invoke()
    }

    override suspend fun fetchProductDetails(
        catalogId: String,
        cartHandle: ProviderCartHandle,
        context: StoreContext,
        pin: DeliveryPin,
    ): StoreProductDetails? = runCatching {
        val productId = when (cartHandle) {
            is ProviderCartHandle.Simple -> cartHandle.productId
            else -> catalogId
        }.trim()
        if (productId.isEmpty()) return null
        val tokens = runCatching { tokenProvider() }.getOrNull()
        val deviceId = extractCookieValue(cookieBridge.getCookieHeader(BASE_URL), DEVICE_ID_COOKIE)
            ?: tokens?.deviceId?.takeIf { it.isNotBlank() }
        val headers = buildMap {
            putAll(defaultHeaders())
            put("lat", pin.lat.toString())
            put("lon", pin.lng.toString())
            put("Referer", "$BASE_URL/prn/x/prid/$productId")
            if (!deviceId.isNullOrBlank()) put("device_id", deviceId)
            if (tokens != null) {
                if (tokens.authKey.isNotBlank()) put("auth_key", tokens.authKey)
                if (tokens.accessToken.isNotBlank()) put("access_token", tokens.accessToken)
            }
        }
        val response = httpClient.post(
            url = "$BASE_URL/v1/layout/product/$productId",
            body = "{}",
            headers = headers,
        )
        if (response.statusCode != 200) return null
        parseProductDetails(response.body)
    }.getOrNull()

    private fun parseProductDetails(responseBody: String): StoreProductDetails? {
        val root = parseJsonObject(responseBody)
        val snippets = root["response"]?.asObjectOrNull()?.get("snippets")?.asArrayOrNull() ?: return null
        val images = linkedSetOf<String>()
        val highlights = linkedMapOf<String, String>()
        var description: String? = null
        var returnPolicy: String? = null

        for (snippet in snippets) {
            val data = snippet.asObjectOrNull()?.get("data")?.asObjectOrNull() ?: continue
            data["media_container"]?.asObjectOrNull()?.get("items")?.asArrayOrNull()?.forEach { el ->
                el.asObjectOrNull()?.get("image")?.asObjectOrNull()?.get("url")?.jsonPrimitive?.contentOrNull
                    ?.trim()?.takeIf { it.startsWith("http") }?.let(images::add)
            }
            data["items"]?.asArrayOrNull()?.forEach { el ->
                val obj = el.asObjectOrNull() ?: return@forEach
                obj["image"]?.asObjectOrNull()?.get("url")?.jsonPrimitive?.contentOrNull
                    ?.trim()?.takeIf { it.startsWith("http") }?.let(images::add)
                val attrTitle = extractText(obj["title"])
                val attrValue = cleanProductText(
                    extractText(obj["subtitle"]) ?: extractText(obj["description"]),
                )
                if (!attrTitle.isNullOrBlank() && !attrValue.isNullOrBlank()) {
                    val lower = attrTitle.lowercase()
                    when {
                        "return" in lower || "replace" in lower || "refund" in lower -> {
                            if (returnPolicy == null) returnPolicy = attrValue
                            highlights[attrTitle] = attrValue
                        }
                        "description" in lower || "about" in lower -> {
                            if (description == null || attrValue.length > description!!.length) {
                                description = attrValue
                            }
                        }
                        else -> if (highlights.size < 20) highlights[attrTitle] = attrValue
                    }
                }
            }
            val title = extractText(data["title"])
            val body = cleanProductText(
                extractText(data["subtitle"])
                    ?: extractText(data["subtitle1"])
                    ?: extractText(data["description"]),
            )
            if (!title.isNullOrBlank() && !body.isNullOrBlank()) {
                val lower = title.lowercase()
                when {
                    "return" in lower || "replace" in lower || "refund" in lower -> {
                        if (returnPolicy == null) returnPolicy = body
                    }
                    "description" in lower || "product details" in lower || "key features" in lower -> {
                        if (description == null || body.length > description!!.length) {
                            description = body
                        }
                    }
                }
            }
            val rightData = extractText(data["right_title"])
            if (!title.isNullOrBlank() && !rightData.isNullOrBlank() && highlights.size < 20) {
                highlights[title] = rightData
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

    private suspend fun executeBillRequest(
        body: String,
        pin: DeliveryPin,
        tokens: BlinkitSessionTokens?,
        deviceId: String?,
    ) = httpClient.post(
        url = "$BASE_URL/v5/carts",
        body = body,
        headers = billingHeaders(pin, tokens, deviceId),
    )

    private fun defaultHeaders(): Map<String, String> = mapOf(
        "Accept" to "*/*",
        "Accept-Language" to "en-US,en;q=0.5",
        "Content-Type" to "application/json",
        "Origin" to BASE_URL,
        "app_client" to "consumer_web",
        "platform" to "mobile_web",
        "rn_bundle_version" to RN_BUNDLE_VERSION,
        "web_app_version" to WEB_APP_VERSION,
    )

    private fun billingHeaders(
        pin: DeliveryPin,
        tokens: BlinkitSessionTokens?,
        deviceId: String?,
    ): Map<String, String> = buildMap {
        putAll(defaultHeaders())
        put("Referer", DEFAULT_CHECKOUT_URL)
        put("qd_sdk_request", "true")
        put("x-age-consent-granted", "false")
        put("app_version", BILLING_APP_VERSION)
        put("lat", pin.lat.toString())
        put("lon", pin.lng.toString())
        if (!deviceId.isNullOrBlank()) {
            put("device_id", deviceId)
        }
        if (tokens != null) {
            if (tokens.authKey.isNotBlank()) put("auth_key", tokens.authKey)
            if (tokens.accessToken.isNotBlank()) put("access_token", tokens.accessToken)
        }
    }

    private fun buildCartBillRequestBody(items: List<DesiredCartItem>): String {
        val payload = buildJsonObject {
            put("promo_codes", buildJsonArray { add(JsonPrimitive("")) })
            put(
                "items",
                buildJsonArray {
                    items.forEach { item ->
                        add(
                            buildJsonObject {
                                put("product_id", item.productId())
                                put("quantity", item.quantity)
                            },
                        )
                    }
                },
            )
        }
        return json.encodeToString(JsonObject.serializer(), payload)
    }

    private fun buildShareCartRequestBody(items: List<DesiredCartItem>): String {
        val grouped = items.groupBy { it.productId() }
        val shareLines = grouped.map { (productId, entries) ->
            val first = entries.first()
            val qty = entries.sumOf { it.quantity }
            val unitRupees = (first.unitPricePaise / 100.0).roundToLong()
            Triple(productId, first, qty to unitRupees)
        }
        val totalItems = shareLines.sumOf { it.third.first }
        val totalValueRupees = shareLines.sumOf { it.third.second * it.third.first }
        val payload = buildJsonObject {
            put("total_items", totalItems)
            put("cart_value", totalValueRupees)
            put(
                "items",
                buildJsonArray {
                    shareLines.forEach { (productId, item, qtyAndPrice) ->
                        val (qty, unitRupees) = qtyAndPrice
                        add(
                            buildJsonObject {
                                put("product_id", productId)
                                put("name", item.title)
                                put("image_url", item.imageUrl.orEmpty())
                                put("mrp", unitRupees)
                                put("quantity", qty)
                            },
                        )
                    }
                },
            )
        }
        return json.encodeToString(JsonObject.serializer(), payload)
    }

    private fun buildLocalStorageCartJson(items: List<DesiredCartItem>): String {
        val grouped = linkedMapOf<String, DesiredCartItem>()
        items.forEach { item ->
            val key = item.productId()
            val existing = grouped[key]
            grouped[key] = if (existing == null) {
                item
            } else {
                existing.copy(quantity = existing.quantity + item.quantity)
            }
        }
        val totalRupees = grouped.values.sumOf { ((it.unitPricePaise / 100L) * it.quantity).toInt() }
        val itemsMap = buildJsonObject {
            grouped.forEach { (productId, item) ->
                put(
                    productId,
                    buildJsonObject {
                        put(
                            "product",
                            buildJsonObject {
                                put("product_id", productId.toIntOrNull() ?: 0)
                                put("price", (item.unitPricePaise / 100L).toInt())
                                put("image_url", item.imageUrl.orEmpty())
                                put("unit", item.packText)
                                put("mrp", (item.mrpPaise / 100L).toInt())
                                put("group_id", 0)
                            },
                        )
                        put("quantity", item.quantity)
                    },
                )
            }
        }
        val payload = buildJsonObject {
            put("count", grouped.size)
            put("total", totalRupees)
            put("chargeableDeliveryCost", 0)
            put("items", itemsMap)
            put("promoInfo", buildJsonArray {})
            put("paymentMode", kotlinx.serialization.json.JsonNull)
            put("step", buildJsonArray { add(JsonPrimitive("cart")) })
            put("version", 1)
            put("promo_id", "")
            put("CartAddressScreenVisible", false)
            put("uniqueSkuInCart", grouped.size)
            put("cart_type", "")
            put("cart_state", "valid")
            put("id", "")
            put("cartItems", buildJsonObject {})
        }
        return json.encodeToString(JsonObject.serializer(), payload)
    }

    private fun buildLocalStorageLocationJson(pin: DeliveryPin): String {
        val locality = pin.label.ifBlank { pin.formattedAddress }
        val payload = buildJsonObject {
            put(
                "coords",
                buildJsonObject {
                    put("isDefault", false)
                    put("lat", pin.lat)
                    put("lon", pin.lng)
                    put("locality", locality)
                    put("id", 0)
                    put("isTopCity", false)
                    put("cityName", pin.city)
                    put("landmark", pin.formattedAddress.ifBlank { locality })
                    put("addressId", kotlinx.serialization.json.JsonNull)
                },
            )
        }
        return json.encodeToString(JsonObject.serializer(), payload)
    }

    private fun parseSearchOffers(responseBody: String): List<StoreOffer> {
        val root = parseJsonObject(responseBody)
        val snippets = root["response"]?.asObjectOrNull()?.get("snippets")?.asArrayOrNull() ?: return emptyList()
        val offers = mutableListOf<StoreOffer>()

        for (snippet in snippets) {
            val data = snippet.asObjectOrNull()?.get("data")?.asObjectOrNull() ?: continue
            val variants = data["variant_list"]?.asArrayOrNull()
            if (!variants.isNullOrEmpty()) {
                variants.forEach { variant ->
                    parseOfferObject(variant.asObjectOrNull() ?: return@forEach)?.let(offers::add)
                }
            } else {
                parseOfferObject(data)?.let(offers::add)
            }
        }

        return offers
    }

    private fun parseOfferObject(data: JsonObject): StoreOffer? {
        val cartItem = data["atc_action"]?.asObjectOrNull()
            ?.get("add_to_cart")?.asObjectOrNull()
            ?.get("cart_item")?.asObjectOrNull()

        val productId = data["product_id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: data["meta"]?.asObjectOrNull()?.get("product_id")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: cartItem?.get("product_id")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: data["identity"]?.asObjectOrNull()?.get("id")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
            ?: return null

        val title = extractText(data["title"])
            ?: extractText(data["name"])
            ?: cartItem?.get("product_name")?.jsonPrimitive?.contentOrNull?.trim()
            ?: cartItem?.get("display_name")?.jsonPrimitive?.contentOrNull?.trim()
            ?: ""
        if (title.isEmpty()) return null

        val pricePaise = parseRupeesToPaise(data["normal_price"] ?: data["price"])
            ?: parseRupeesToPaise(cartItem?.get("price"))
            ?: return null
        val mrpPaise = parseRupeesToPaise(data["mrp"])
            ?: parseRupeesToPaise(cartItem?.get("mrp"))
            ?: pricePaise
        val inventory = data["inventory"]?.jsonPrimitive?.intOrNull
            ?: cartItem?.get("inventory")?.jsonPrimitive?.intOrNull
        val isSoldOut = data["is_sold_out"]?.jsonPrimitive?.booleanOrNull == true
        val productState = data["product_state"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val inStock = !isSoldOut &&
            !productState.equals("out_of_stock", ignoreCase = true) &&
            (inventory == null || inventory > 0)

        val brand = extractText(data["brand_name"])
            ?: cartItem?.get("brand")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

        val packText = extractText(data["variant"])
            ?: extractText(data["unit"])
            ?: cartItem?.get("unit")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: ""

        val imageUrls = buildList {
            data["media_container"]?.asObjectOrNull()
                ?.get("items")?.asArrayOrNull()
                ?.forEach { itemEl ->
                    itemEl.asObjectOrNull()
                        ?.get("image")?.asObjectOrNull()
                        ?.get("url")?.jsonPrimitive?.contentOrNull
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let(::add)
                }
            data["image"]?.asObjectOrNull()?.get("url")?.jsonPrimitive?.contentOrNull
                ?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            data["image_url"]?.jsonPrimitive?.contentOrNull
                ?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            cartItem?.get("image_url")?.jsonPrimitive?.contentOrNull
                ?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
        }.distinct()
        val imageUrl = imageUrls.firstOrNull()
        val description = cleanProductText(
            extractText(data["description"])
                ?: extractText(data["meta"]?.asObjectOrNull()?.get("description"))
                ?: extractText(cartItem?.get("description")),
        )
        val returnPolicy = cleanProductText(
            extractText(data["return_policy"])
                ?: extractText(data["replacement_policy"])
                ?: extractText(data["meta"]?.asObjectOrNull()?.get("return_policy")),
        ) ?: when (data["is_returnable"]?.jsonPrimitive?.booleanOrNull ?: data["returnable"]?.jsonPrimitive?.booleanOrNull) {
            true -> "Returnable (check window in Blinkit)"
            false -> "Non-returnable item"
            null -> null
        }
        val highlights = buildMap {
            brand?.takeIf { it.isNotBlank() }?.let { put("Brand", it) }
            extractText(data["shelf_life"])?.let { put("Shelf life", it) }
            extractText(data["country_of_origin"])?.let { put("Country of origin", it) }
            extractText(data["manufacturer_name"] ?: data["manufacturer"])?.let { put("Manufacturer", it) }
            extractText(data["seller_name"] ?: data["seller"])?.let { put("Seller", it) }
            extractText(data["category_name"] ?: data["category"])?.let { put("Category", it) }
            extractText(data["unit_details"])?.let { put("Unit details", it) }
        }

        return StoreOffer(
            platformId = PlatformId.BLINKIT,
            catalogId = productId,
            title = title,
            brand = brand,
            packText = packText,
            pricePaise = pricePaise,
            mrpPaise = mrpPaise,
            inStock = inStock,
            imageUrl = imageUrl,
            cartHandle = ProviderCartHandle.Simple(productId),
            imageUrls = imageUrls,
            description = description,
            returnPolicy = returnPolicy,
            highlights = highlights,
        )
    }

    private fun extractText(element: JsonElement?): String? = when (element) {
        is JsonObject -> element["text"]?.jsonPrimitive?.contentOrNull
        is JsonPrimitive -> element.contentOrNull
        else -> null
    }?.trim()?.takeIf { it.isNotEmpty() }

    private fun parseLiveBill(
        responseBody: String,
        requestedItems: List<DesiredCartItem>,
        etaMinutes: Int?,
    ): CartQuote {
        val root = parseJsonObject(responseBody)
        val billDetails = root["cart_data"]?.asObjectOrNull()?.get("bill_details")?.asObjectOrNull()
            ?: root["bill_details"]?.asObjectOrNull()
            ?: JsonObject(emptyMap())

        val unavailableByProduct = mutableMapOf<String, Int>()
        val repricedUnitByProduct = mutableMapOf<String, Long>()
        val repricedMrpByProduct = mutableMapOf<String, Long>()
        val shipments = root["shipments"]?.asArrayOrNull()
            ?: root["cart_data"]?.asObjectOrNull()?.get("shipments")?.asArrayOrNull()
            ?: emptyList()
        for (shipment in shipments) {
            val shipmentItems = shipment.asObjectOrNull()?.get("items")?.asArrayOrNull().orEmpty()
            for (item in shipmentItems) {
                val itemObj = item.asObjectOrNull() ?: continue
                val pid = itemObj["product_id"]?.jsonPrimitive?.contentOrNull ?: continue
                val unavailableQty = itemObj["unavailable_quantity"]?.jsonPrimitive?.intOrNull ?: 0
                if (unavailableQty > 0) {
                    unavailableByProduct[pid] = (unavailableByProduct[pid] ?: 0) + unavailableQty
                }
                parseRupeesToPaise(itemObj["price"])?.takeIf { it > 0L }?.let { livePrice ->
                    repricedUnitByProduct[pid] = livePrice
                }
                parseRupeesToPaise(itemObj["mrp"])?.takeIf { it > 0L }?.let { liveMrp ->
                    repricedMrpByProduct[pid] = liveMrp
                }
            }
        }

        val missingItemsCount = unavailableByProduct.values.sum()
        val lineItems = requestedItems.map { item ->
            val pid = item.productId()
            val unavailableQty = unavailableByProduct[pid] ?: 0
            val effectiveUnitPrice = repricedUnitByProduct[pid] ?: item.unitPricePaise
            val effectiveMrp = repricedMrpByProduct[pid] ?: item.mrpPaise
            CartLineItem(
                catalogId = item.catalogId,
                title = item.title,
                quantity = item.quantity,
                unitPricePaise = effectiveUnitPrice,
                mrpPaise = effectiveMrp,
                matchType = if (unavailableQty >= item.quantity) MatchType.OOS else MatchType.EXACT,
            )
        }

        val computedSubtotal = lineItems.sumOf { it.unitPricePaise * it.quantity }
        val mrpTotalPaise = parseRupeesToPaise(billDetails["total_mrp"])?.takeIf { it > 0L }
            ?: lineItems.sumOf { it.mrpPaise * it.quantity }

        val deliveryPaise = parseRupeesToPaise(billDetails["delivery_charge"]) ?: 0L
        val handlingPaise = parseRupeesToPaise(billDetails["additional_charge"]) ?: 0L
        val smallCartPaise = parseRupeesToPaise(billDetails["small_cart_charge"]) ?: 0L
        val surgeObj = billDetails["surge_charge_v2"]?.asObjectOrNull()
        val surgePaise = parseRupeesToPaise(surgeObj?.get("surge_amount"))
            ?: parseRupeesToPaise(billDetails["surge_charge_v2"])
            ?: parseRupeesToPaise(billDetails["surge_charge"])
            ?: 0L
        val slotPaise = parseRupeesToPaise(billDetails["slot_charge"]) ?: 0L
        val taxOnChargesPaise = parseRupeesToPaise(billDetails["total_tax_on_charges"]) ?: 0L
        val roundOffPaise = parseRupeesToPaise(billDetails["round_off_amount"]) ?: 0L

        val itemSubtotalPaise = parseRupeesToPaise(billDetails["total_cost"])?.takeIf { it > 0L }
            ?: parseRupeesToPaise(billDetails["item_total"])?.takeIf { it > 0L }
            ?: computedSubtotal

        val flatDeliveryAttrs = billDetails["flat_delivery_charge_attributes"]?.asObjectOrNull()
        val gradedFreeThresholdPaise = flatDeliveryAttrs
            ?.get("graded_delivery_charge_constructs")
            ?.asArrayOrNull()
            ?.firstNotNullOfOrNull { tier ->
                val tierObj = tier.asObjectOrNull() ?: return@firstNotNullOfOrNull null
                val tierCharge = parseRupeesToPaise(tierObj["delivery_charge"]) ?: return@firstNotNullOfOrNull null
                val tierMin = parseRupeesToPaise(tierObj["min_amount"]) ?: return@firstNotNullOfOrNull null
                if (tierCharge == 0L && tierMin > 0L) tierMin else null
            }

        val freeDeliveryThresholdPaise = gradedFreeThresholdPaise
            ?: parseRupeesToPaise(flatDeliveryAttrs?.get("free_delivery_mov"))?.takeIf { it > 0L }
            ?: parseRupeesToPaise(flatDeliveryAttrs?.get("min_order_value"))?.takeIf { it > 0L }
            ?: parseRupeesToPaise(billDetails["free_delivery_mov"])?.takeIf { it > 0L }
            ?: httpClient.currentConfig.feeSlabs.freeDeliveryThresholdPaise.takeIf { it > 0L }

        val amountToFreeDeliveryPaise = freeDeliveryThresholdPaise?.let { threshold ->
            (threshold - itemSubtotalPaise).coerceAtLeast(0L)
        }

        val knownChargesSum = itemSubtotalPaise +
            deliveryPaise +
            handlingPaise +
            smallCartPaise +
            surgePaise +
            slotPaise +
            taxOnChargesPaise +
            roundOffPaise

        val netPayablePaise = parseRupeesToPaise(billDetails["payable_amount"])
            ?: parseRupeesToPaise(billDetails["bill_total"])
            ?: knownChargesSum

        val reconciledOtherPaise = if (netPayablePaise > knownChargesSum && (netPayablePaise - knownChargesSum) > 1L) {
            roundOffPaise + (netPayablePaise - knownChargesSum)
        } else {
            roundOffPaise
        }

        val fees = CartFees(
            deliveryPaise = deliveryPaise,
            handlingPaise = handlingPaise,
            smallCartPaise = smallCartPaise,
            surgePaise = surgePaise,
            slotPaise = slotPaise,
            taxOnChargesPaise = taxOnChargesPaise,
            otherPaise = reconciledOtherPaise,
        )

        return CartQuote(
            platformId = PlatformId.BLINKIT,
            status = if (missingItemsCount > 0) QuoteStatus.PARTIAL_OOS else QuoteStatus.READY,
            quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
            lineItems = lineItems,
            itemSubtotalPaise = itemSubtotalPaise,
            mrpTotalPaise = mrpTotalPaise,
            missingItemsCount = missingItemsCount,
            fees = fees,
            freeDeliveryThresholdPaise = freeDeliveryThresholdPaise,
            amountToFreeDeliveryPaise = amountToFreeDeliveryPaise,
            netPayablePaise = netPayablePaise,
            etaMinutes = etaMinutes,
            checkout = checkoutInfo(),
        )
    }

    private fun parseShareCartDeeplink(responseBody: String): String? {
        val root = parseJsonObject(responseBody)
        val data = root["data"]?.asObjectOrNull() ?: return null
        return data["deferred_deeplink"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: data["share_link"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: data["deeplink"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: data["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    }

    private fun errorQuote(status: QuoteStatus, etaMinutes: Int?): CartQuote = CartQuote(
        platformId = PlatformId.BLINKIT,
        status = status,
        quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
        etaMinutes = etaMinutes,
        checkout = checkoutInfo(),
    )

    private fun checkoutInfo(): CartCheckoutInfo {
        val capabilities = httpClient.currentConfig.capabilities
        return CartCheckoutInfo(
            inAppWebviewReady = true,
            appHandoffSupport = capabilities.appHandoffSupport,
            appHandoffNote = capabilities.appHandoffNote,
        )
    }

    private fun readIntKnob(name: String, defaultValue: Int): Int {
        val spec = httpClient.currentConfig.knobs[name] ?: return defaultValue
        return spec.value.jsonPrimitive.intOrNull ?: defaultValue
    }

    private fun parseJsonObject(body: String): JsonObject =
        runCatching { json.parseToJsonElement(body).jsonObject }.getOrDefault(JsonObject(emptyMap()))

    private fun DesiredCartItem.productId(): String = when (val handle = cartHandle) {
        is ProviderCartHandle.Simple -> handle.productId
        else -> catalogId
    }

    companion object {
        const val BASE_URL = "https://blinkit.com"
        const val DEFAULT_CHECKOUT_URL = "https://blinkit.com/cart"
        const val LOCAL_STORAGE_CART_KEY = "cart"
        const val LOCAL_STORAGE_LOCATION_KEY = "location"
        const val DEVICE_ID_COOKIE = "gr_1_deviceId"

        private const val RN_BUNDLE_VERSION = "1009003012"
        private const val WEB_APP_VERSION = "1008010016"
        private const val BILLING_APP_VERSION = "1010101010"
        private const val DEFAULT_SEARCH_PAGES = 3
        private const val DEFAULT_SEARCH_PAGE_SIZE = 12
        private const val DEFAULT_SEARCH_RESULT_LIMIT = 40
    }
}


private fun parseRupeesToPaise(element: JsonElement?): Long? {
    val primitive = when (element) {
        is JsonObject -> element["text"] as? JsonPrimitive
        is JsonPrimitive -> element
        else -> null
    } ?: return null
    val numeric = primitive.doubleOrNull
        ?: primitive.contentOrNull
            ?.replace("₹", "")
            ?.replace(",", "")
            ?.trim()
            ?.toDoubleOrNull()
        ?: return null
    return (numeric * 100.0).roundToLong()
}

internal fun extractCookieValue(cookieHeader: String?, name: String): String? {
    if (cookieHeader.isNullOrBlank()) return null
    return cookieHeader.split(';')
        .map { it.trim() }
        .firstOrNull { it.startsWith("$name=") }
        ?.substringAfter('=')
        ?.takeIf { it.isNotEmpty() }
}
