package com.smartsaver.core.connectors

import com.smartsaver.core.http.ChallengeRecovery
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
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.QuoteFreshness
import com.smartsaver.core.model.QuoteStatus
import com.smartsaver.core.model.ShadowCartLedger
import com.smartsaver.core.model.WarmMode
import com.smartsaver.core.session.ProviderSessionGate
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.Clock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.random.Random

class ZeptoConnector(
    private val httpClient: ProviderHttpClient,
    private val cookieBridge: CookieBridge,
    private val sessionGate: ProviderSessionGate,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val deviceIdFallback: String = generatePseudoUuid(),
    private val sessionIdFallback: String = generatePseudoUuid(),
    private val requestIdProvider: () -> String = { generatePseudoUuid() },
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val onSignOutCallback: (suspend () -> Unit)? = null,
    private val challengeRecovery: ChallengeRecovery? = null,
) : StoreConnector {
    override val platformId: PlatformId = PlatformId.ZEPTO

    private var throttleUntilMs: Long = 0L
    private var throttleStatusCode: Int = 0

    override suspend fun checkServiceabilityAndEta(pin: DeliveryPin): StoreContext =
        sessionGate.execute(
            platformId = PlatformId.ZEPTO,
            warmMode = WarmMode.HIDDEN_WEBVIEW,
            origin = WEB_ORIGIN,
        ) {
            val sessionHeaders = buildSessionHeaders()
            val serviceabilityUrl =
                "$BFF_BASE_URL/serviceability-service/api/v1/serviceability?lat=${pin.lat}&long=${pin.lng}"
            val webSvc = sessionGate.fetchInPage(
                platformId = PlatformId.ZEPTO,
                origin = WEB_ORIGIN,
                url = serviceabilityUrl,
                method = "GET",
                headers = baseHeaders() + sessionHeaders,
            )
            val serviceabilityBody = if (webSvc != null && webSvc.statusCode == 200) {
                challengeRecovery?.reset(PlatformId.ZEPTO)
                webSvc.body
            } else {
                httpClient.get(
                    url = serviceabilityUrl,
                    headersProvider = { cfg -> baseHeaders(cfg) + sessionHeaders },
                ).body
            }

            val serviceabilityObj = parseJsonObject(serviceabilityBody)
            val stores = serviceabilityObj["data"]?.asObjectOrNull()?.get("stores")?.asArrayOrNull().orEmpty()
            val storeIds = stores.mapNotNull { it.asObjectOrNull()?.get("storeId")?.jsonPrimitive?.contentOrNull }
            val primaryStore = stores.firstOrNull()?.asObjectOrNull()
            val primaryStoreId = storeIds.firstOrNull()
            val storeIdsHeader = storeIds.joinToString(",")
            val minOrderPaise = primaryStore?.get("cost")?.jsonPrimitive?.longOrNull
                ?: primaryStore?.get("minOrderAmount")?.jsonPrimitive?.longOrNull
                ?: httpClient.currentConfig.feeSlabs.minOrderPaise

            val pageUrl = "$BFF_BASE_URL/lms/api/v2/get_page" +
                "?latitude=${pin.lat}&longitude=${pin.lng}" +
                "&page_type=HOME&version=v2&show_new_eta_banner=true&page_size=4&enforce_platform_type=WEB"
            val pageHeaders = buildMap {
                putAll(baseHeaders())
                putAll(sessionHeaders)
                put("compatible_components", COMPATIBLE_COMPONENTS_GET_PAGE)
                if (primaryStoreId != null) {
                    put("storeId", primaryStoreId)
                    put("store_id", primaryStoreId)
                }
                if (storeIdsHeader.isNotEmpty()) {
                    put("store_ids", storeIdsHeader)
                }
            }
            val pageObj = try {
                val webPage = sessionGate.fetchInPage(
                    platformId = PlatformId.ZEPTO,
                    origin = WEB_ORIGIN,
                    url = pageUrl,
                    method = "GET",
                    headers = pageHeaders,
                )
                if (webPage != null && webPage.statusCode == 200) {
                    parseJsonObject(webPage.body)
                } else {
                    val pageResp = httpClient.get(
                        url = pageUrl,
                        headersProvider = { cfg ->
                            buildMap {
                                putAll(baseHeaders(cfg))
                                putAll(sessionHeaders)
                                put("compatible_components", COMPATIBLE_COMPONENTS_GET_PAGE)
                                if (primaryStoreId != null) {
                                    put("storeId", primaryStoreId)
                                    put("store_id", primaryStoreId)
                                }
                                if (storeIdsHeader.isNotEmpty()) {
                                    put("store_ids", storeIdsHeader)
                                }
                            }
                        },
                    )
                    parseJsonObject(pageResp.body)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: ProviderHttpException.ChallengeRequired) {
                if (e.statusCode == 429) {
                    challengeRecovery?.reset(PlatformId.ZEPTO)
                }
                JsonObject(emptyMap())
            } catch (_: Throwable) {
                JsonObject(emptyMap())
            }
            val view = pageObj["storeServiceableInfo"]?.asObjectOrNull()
                ?.get("storeServiceabilityView")?.asObjectOrNull()

            val etaMinutes = view?.get("eta")?.jsonPrimitive?.intOrNull
                ?: parseEtaMinutes(view?.get("eta")?.jsonPrimitive?.contentOrNull)
            val isServiceable = stores.isNotEmpty() &&
                (view?.get("isServiceable")?.jsonPrimitive?.booleanOrNull ?: true)

            persistLocationCookies(pin, primaryStoreId, storeIds, view)

            val metadata = buildMap {
                if (storeIdsHeader.isNotEmpty()) put("store_ids", storeIdsHeader)
                view?.get("storeConstruct")?.jsonPrimitive?.contentOrNull?.let { put("store_construct", it) }
                view?.get("deliverableSubtype")?.jsonPrimitive?.contentOrNull?.let { put("deliverable_subtype", it) }
            }

            StoreContext(
                platformId = PlatformId.ZEPTO,
                addressId = pin.addressId,
                darkStoreId = primaryStoreId,
                isServiceable = isServiceable,
                etaMinutes = etaMinutes,
                minOrderPaise = minOrderPaise,
                providerMetadata = metadata,
            )
        }

    override suspend fun search(query: String, context: StoreContext, pin: DeliveryPin): List<StoreOffer> {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty()) return emptyList()
        if (isThrottled()) {
            if (throttleStatusCode == 299) return emptyList()
            val remainingMs = (throttleUntilMs - nowMs()).coerceAtLeast(1L)
            throw ProviderHttpException.ChallengeCooldown(PlatformId.ZEPTO, remainingMs)
        }

        return sessionGate.execute(
            platformId = PlatformId.ZEPTO,
            warmMode = WarmMode.HIDDEN_WEBVIEW,
            origin = WEB_ORIGIN,
        ) {
            val maxPages = readIntKnob("searchPageCount", DEFAULT_SEARCH_PAGE_COUNT)
            var cookieHeader = cookieBridge.getCookieHeader(WEB_ORIGIN)
            var storeIdsHeader = (context.providerMetadata["store_ids"]
                ?: extractStoreIdsFromCookie(cookieHeader)
                ?: context.darkStoreId.orEmpty())
                .takeUnless { it.startsWith("zepto-ds-") }
                .orEmpty()
            var primaryStoreId = context.darkStoreId
                ?.takeUnless { it.isBlank() || it.startsWith("zepto-ds-") }
                ?: storeIdsHeader.split(',')
                    .map { it.trim() }
                    .firstOrNull { it.isNotBlank() && !it.startsWith("zepto-ds-") }
                    .orEmpty()

            var sessionHeaders = buildSessionHeaders(cookieHeader)
            if (primaryStoreId.isBlank() && storeIdsHeader.isBlank()) {
                val svcUrl = "$BFF_BASE_URL/serviceability-service/api/v1/serviceability?lat=${pin.lat}&long=${pin.lng}"
                val svcBody = runCatching {
                    sessionGate.fetchInPage(
                        platformId = PlatformId.ZEPTO,
                        origin = WEB_ORIGIN,
                        url = svcUrl,
                        method = "GET",
                        headers = baseHeaders() + sessionHeaders,
                    )?.takeIf { it.statusCode == 200 }?.body
                }.getOrNull()
                if (!svcBody.isNullOrBlank()) {
                    val stores = parseJsonObject(svcBody)["data"]?.asObjectOrNull()?.get("stores")?.asArrayOrNull().orEmpty()
                    val storeIds = stores.mapNotNull { it.asObjectOrNull()?.get("storeId")?.jsonPrimitive?.contentOrNull }
                    if (storeIds.isNotEmpty()) {
                        primaryStoreId = storeIds.first()
                        storeIdsHeader = storeIds.joinToString(",")
                        persistLocationCookies(pin, primaryStoreId, storeIds, null)
                        cookieHeader = cookieBridge.getCookieHeader(WEB_ORIGIN)
                        sessionHeaders = buildSessionHeaders(cookieHeader)
                    }
                }
            }

            val offers = mutableListOf<StoreOffer>()
            val seenIds = mutableSetOf<String>()
            var lastChallengeError: ProviderHttpException.ChallengeRequired? = null

            val storeIdsList = storeIdsHeader.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val storeEtasHeader = if (storeIdsList.isNotEmpty()) {
                json.encodeToString(
                    JsonObject.serializer(),
                    buildJsonObject { storeIdsList.forEach { put(it, -1) } },
                )
            } else {
                ""
            }

            for (page in 0 until maxPages) {
                val searchUrl = "$BFF_BASE_URL/search-federator-service/api/v1/search" +
                    "?query=${trimmedQuery.encodeURLParameter()}&mode=SHOW_ALL_RESULTS&pageNumber=$page"

                val searchHeaders = buildMap {
                    putAll(baseHeaders())
                    putAll(sessionHeaders)
                    put("X-WITHOUT-BEARER", "true")
                    put("x-widget-id", requestIdProvider())
                    if (primaryStoreId.isNotEmpty()) {
                        put("storeId", primaryStoreId)
                        put("store_id", primaryStoreId)
                    }
                    if (storeIdsHeader.isNotEmpty()) put("store_ids", storeIdsHeader)
                    if (storeEtasHeader.isNotEmpty()) put("store_etas", storeEtasHeader)
                }

                val webFirst = sessionGate.fetchInPage(
                    platformId = PlatformId.ZEPTO,
                    origin = WEB_ORIGIN,
                    url = searchUrl,
                    method = "GET",
                    headers = searchHeaders,
                )
                val responseBody = if (webFirst != null && webFirst.statusCode == 200) {
                    challengeRecovery?.reset(PlatformId.ZEPTO)
                    webFirst.body
                } else {
                    try {
                        httpClient.get(
                            url = searchUrl,
                            headersProvider = { cfg ->
                                buildMap {
                                    putAll(baseHeaders(cfg))
                                    putAll(sessionHeaders)
                                    put("X-WITHOUT-BEARER", "true")
                                    put("x-widget-id", requestIdProvider())
                                    if (primaryStoreId.isNotEmpty()) {
                                        put("storeId", primaryStoreId)
                                        put("store_id", primaryStoreId)
                                    }
                                    if (storeIdsHeader.isNotEmpty()) put("store_ids", storeIdsHeader)
                                    if (storeEtasHeader.isNotEmpty()) put("store_etas", storeEtasHeader)
                                }
                            },
                        ).body
                    } catch (e: ProviderHttpException.ChallengeRequired) {
                        lastChallengeError = e
                        if (e.statusCode == 299 || e.statusCode == 429) {
                            throttleStatusCode = e.statusCode
                            throttleUntilMs = nowMs() + httpClient.currentConfig.rateLimits.searchCooldownMs
                        }
                        break
                    }
                }

                val pageObj = parseJsonObject(responseBody)
                val pageOffers = parseSearchOffers(responseBody, primaryStoreId)
                if (pageOffers.isEmpty()) break

                for (offer in pageOffers) {
                    if (seenIds.add(offer.catalogId)) {
                        offers.add(offer)
                    }
                }
                if (pageObj["hasReachedEnd"]?.jsonPrimitive?.booleanOrNull == true) break
            }

            val errToThrow = lastChallengeError
            if (offers.isEmpty() && errToThrow != null && errToThrow.statusCode != 299) {
                throw errToThrow
            }

            offers
        }
    }

    override suspend fun fetchLiveBill(
        items: List<DesiredCartItem>,
        account: AccountPreferences,
        context: StoreContext,
        pin: DeliveryPin,
    ): CartQuote? {
        if (items.isEmpty()) return null
        if (isThrottled()) return errorQuote(QuoteStatus.UNAVAILABLE, context.etaMinutes)

        return sessionGate.execute(
            platformId = PlatformId.ZEPTO,
            warmMode = WarmMode.HIDDEN_WEBVIEW,
            origin = WEB_ORIGIN,
        ) {
            val isPass = !account.manualMembershipTier.isNullOrBlank()
            val useZeptoCash = account.includeWalletCredit
            val maxAttempts = readIntKnob("billingMaxAttempts", DEFAULT_BILLING_MAX_ATTEMPTS)
            val cookieHeader = cookieBridge.getCookieHeader(WEB_ORIGIN)
            val storeIdsHeader = context.providerMetadata["store_ids"]
                ?: extractStoreIdsFromCookie(cookieHeader)
                ?: context.darkStoreId.orEmpty()
            val primaryStoreId = context.darkStoreId
                ?: storeIdsHeader.split(',').firstOrNull()?.takeIf { it.isNotBlank() }
                .orEmpty()

            val sessionHeaders = buildSessionHeaders(cookieHeader)
            val body = buildCartBillRequestBody(items, pin, useZeptoCash)
            var lastBody: String? = null

            for (attempt in 1..maxAttempts) {
                val response = try {
                    httpClient.post(
                        url = "$BFF_BASE_URL/cfs/api/v1/cart/create",
                        body = body,
                        headersProvider = { cfg ->
                            buildMap {
                                putAll(baseHeaders(cfg))
                                putAll(sessionHeaders)
                                put("Content-Type", "application/json")
                                put("compatible_components", COMPATIBLE_COMPONENTS_BILLING)
                                put("isPass", isPass.toString())
                                if (primaryStoreId.isNotEmpty()) put("storeId", primaryStoreId)
                                if (storeIdsHeader.isNotEmpty()) put("store_ids", storeIdsHeader)
                            }
                        },
                    )
                } catch (_: ProviderHttpException.SessionExpired) {
                    return@execute errorQuote(QuoteStatus.EXPIRED_SESSION, context.etaMinutes)
                } catch (e: ProviderHttpException.ChallengeRequired) {
                    if (e.statusCode == 299 || e.statusCode == 429) {
                        throttleUntilMs = nowMs() + httpClient.currentConfig.rateLimits.searchCooldownMs
                    }
                    return@execute errorQuote(QuoteStatus.UNAVAILABLE, context.etaMinutes)
                }

                lastBody = response.body
                val parsed = parseJsonObject(response.body)
                if (parsed["fees"] is JsonArray) {
                    return@execute parseLiveBill(parsed, items, isPass, context.etaMinutes)
                }
            }

            if (lastBody != null) {
                parseLiveBill(parseJsonObject(lastBody), items, isPass, context.etaMinutes)
            } else {
                errorQuote(QuoteStatus.ERROR, context.etaMinutes)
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
            LOCAL_STORAGE_CART_KEY to buildLocalStorageCartJson(items),
        )

        return CheckoutSyncResult(
            synced = true,
            appliedPolicy = policy,
            shareCartUrl = null,
            localStoragePayload = localStoragePayload,
            requiresIndexedDbClear = false,
            updatedLedger = ledger,
        )
    }

    override fun buildCheckoutHandoff(
        syncResult: CheckoutSyncResult,
        context: StoreContext,
    ): CheckoutHandoffDescriptor {
        val config = httpClient.currentConfig
        val checkoutUrl = config.deepLinks.fallbackWebUrl ?: DEFAULT_CHECKOUT_URL
        return CheckoutHandoffDescriptor(
            platformId = PlatformId.ZEPTO,
            checkoutUrl = checkoutUrl,
            appHandoffSupport = AppHandoffSupport.UNSUPPORTED,
            appHandoffNote = config.capabilities.appHandoffNote,
            shareCartDeeplink = null,
            localStoragePreload = syncResult.localStoragePayload,
            clearIndexedDbBeforeLoad = false,
        )
    }

    override suspend fun signOut() {
        throttleUntilMs = 0L
        throttleStatusCode = 0
        httpClient.incrementSessionGeneration()
        sessionGate.markEvicted(PlatformId.ZEPTO)
        onSignOutCallback?.invoke()
    }

    private fun isThrottled(): Boolean = nowMs() < throttleUntilMs

    private fun baseHeaders(config: ProviderConfig = httpClient.currentConfig): Map<String, String> {
        val appVersion = readStringKnob(config, "appVersion", MIN_APP_VERSION)
        return mapOf(
            "Origin" to WEB_ORIGIN,
            "Referer" to "$WEB_ORIGIN/",
            "Accept" to "application/json, text/plain, */*",
            "appVersion" to appVersion,
            "app_version" to appVersion,
            "source" to "DIRECT",
            "platform" to "WEB",
            "tenant" to "ZEPTO",
            "marketplace_type" to "SUPER_SAVER",
            "auth_from_cookie" to "true",
            "auth_revamp_flow" to "v2",
            "app_sub_platform" to "WEB",
        )
    }

    private suspend fun buildSessionHeaders(existingCookieHeader: String? = null): Map<String, String> {
        val cookieHeader = existingCookieHeader ?: cookieBridge.getCookieHeader(WEB_ORIGIN)
        val deviceId = extractCookieValue(cookieHeader, "device_id") ?: deviceIdFallback
        val sessionId = extractCookieValue(cookieHeader, "session_id") ?: sessionIdFallback
        val requestId = requestIdProvider()
        val xsrfToken = extractCookieValue(cookieHeader, "XSRF-TOKEN")
        val csrfSecret = extractCookieValue(cookieHeader, "csrfSecret")

        return buildMap {
            if (!cookieHeader.isNullOrBlank()) {
                // Forward www.zepto.com cookies (including aws-waf-token & XSRF-TOKEN) to bff-gateway.
                put("Cookie", cookieHeader)
            }
            put("deviceId", deviceId)
            put("device_id", deviceId)
            put("sessionId", sessionId)
            put("session_id", sessionId)
            put("requestId", requestId)
            put("request_id", requestId)
            if (!xsrfToken.isNullOrBlank()) {
                put("request-signature", xsrfToken)
                put("x-xsrf-token", xsrfToken)
            }
            if (!csrfSecret.isNullOrBlank()) {
                put("x-csrf-secret", csrfSecret)
            }
        }
    }

    private suspend fun persistLocationCookies(
        pin: DeliveryPin,
        primaryStoreId: String?,
        storeIds: List<String>,
        view: JsonObject?,
    ) {
        val ssiJson = json.encodeToString(
            JsonObject.serializer(),
            buildJsonObject {
                primaryStoreId?.let { put("storeId", it) }
                put("storeIds", buildJsonArray { storeIds.forEach { add(JsonPrimitive(it)) } })
                view?.get("storeConstruct")?.jsonPrimitive?.contentOrNull?.let { put("storeConstruct", it) }
                view?.get("deliverableSubtype")?.jsonPrimitive?.contentOrNull?.let { put("deliverableSubtype", it) }
            },
        )
        val serviceabilityJson = json.encodeToString(
            JsonObject.serializer(),
            buildJsonObject {
                put("lat", pin.lat)
                put("lng", pin.lng)
                primaryStoreId?.let { put("storeId", it) }
                put("storeIds", storeIds.joinToString(","))
            },
        )
        cookieBridge.persistSetCookies(
            WEB_ORIGIN,
            listOf(
                "ssi=$ssiJson; Path=/; Secure",
                "serviceability=$serviceabilityJson; Path=/; Secure",
            ),
        )
    }

    private fun extractStoreIdsFromCookie(cookieHeader: String?): String? {
        val raw = extractCookieValue(cookieHeader, "ssi")
            ?: extractCookieValue(cookieHeader, "serviceability")
            ?: return null
        val obj = parseJsonObject(raw)
        val arrayIds = obj["storeIds"]?.asArrayOrNull()
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?.joinToString(",")
        if (!arrayIds.isNullOrBlank()) return arrayIds
        return obj["storeIds"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: obj["storeId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    }

    private fun parseSearchOffers(responseBody: String, defaultStoreId: String): List<StoreOffer> {
        val root = parseJsonObject(responseBody)
        val layout = root["layout"]?.asArrayOrNull() ?: return emptyList()
        val offers = mutableListOf<StoreOffer>()

        for (entry in layout) {
            val resolver = entry.asObjectOrNull()
                ?.get("data")?.asObjectOrNull()
                ?.get("resolver")?.asObjectOrNull()
            val items = resolver?.get("data")?.asObjectOrNull()?.get("items")?.asArrayOrNull()
                ?: resolver?.get("items")?.asArrayOrNull()
                ?: continue

            for (item in items) {
                val productResponse = item.asObjectOrNull()?.get("productResponse")?.asObjectOrNull()
                    ?: continue
                val product = productResponse["product"]?.asObjectOrNull()
                val variant = productResponse["productVariant"]?.asObjectOrNull()
                val variantId = variant?.get("id")?.jsonPrimitive?.contentOrNull
                    ?: productResponse["productVariantId"]?.jsonPrimitive?.contentOrNull
                    ?: continue
                val storeProductId = productResponse["id"]?.jsonPrimitive?.contentOrNull
                    ?: productResponse["storeProductId"]?.jsonPrimitive?.contentOrNull
                    ?: variantId
                val storeId = productResponse["storeId"]?.jsonPrimitive?.contentOrNull
                    ?: defaultStoreId

                val title = (product?.get("name")?.jsonPrimitive?.contentOrNull
                    ?: productResponse["name"]?.jsonPrimitive?.contentOrNull
                    ?: variant?.get("name")?.jsonPrimitive?.contentOrNull)
                    ?.trim()
                    .orEmpty()
                if (title.isEmpty()) continue

                val brand = (product?.get("brand")?.jsonPrimitive?.contentOrNull
                    ?: productResponse["brand"]?.jsonPrimitive?.contentOrNull)
                    ?.takeIf { it.isNotBlank() }

                val packText = (variant?.get("formattedPacksize")?.jsonPrimitive?.contentOrNull
                    ?: productResponse["formattedPacksize"]?.jsonPrimitive?.contentOrNull)
                    .orEmpty()

                val pricePaise = productResponse["discountedSellingPrice"]?.jsonPrimitive?.longOrNull
                    ?: productResponse["sellingPrice"]?.jsonPrimitive?.longOrNull
                    ?: productResponse["mrp"]?.jsonPrimitive?.longOrNull
                    ?: continue
                val mrpPaise = productResponse["mrp"]?.jsonPrimitive?.longOrNull ?: pricePaise
                val availableQuantity = productResponse["availableQuantity"]?.jsonPrimitive?.intOrNull
                val outOfStock = productResponse["outOfStock"]?.jsonPrimitive?.booleanOrNull == true
                val inStock = !outOfStock && (availableQuantity == null || availableQuantity > 0)

                val imageUrls = buildList {
                    variant?.get("images")?.asArrayOrNull()?.forEach { imgEl ->
                        val raw = imgEl.asObjectOrNull()?.get("path")?.jsonPrimitive?.contentOrNull
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?: return@forEach
                        val resolved = if (raw.startsWith("http://") || raw.startsWith("https://")) {
                            raw
                        } else {
                            "$IMAGE_CDN_BASE/${raw.trimStart('/')}"
                        }
                        add(resolved)
                    }
                    productResponse["imageUrl"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                        val resolved = if (raw.startsWith("http://") || raw.startsWith("https://")) {
                            raw
                        } else {
                            "$IMAGE_CDN_BASE/${raw.trimStart('/')}"
                        }
                        add(resolved)
                    }
                }.distinct()
                val imageUrl = imageUrls.firstOrNull()
                val description = cleanProductText(
                    product?.get("description")?.jsonPrimitive?.contentOrNull
                        ?: variant?.get("description")?.jsonPrimitive?.contentOrNull
                        ?: productResponse["description"]?.jsonPrimitive?.contentOrNull
                        ?: product?.get("metaDescription")?.jsonPrimitive?.contentOrNull,
                )
                val returnPolicy = cleanProductText(
                    product?.get("returnPolicy")?.jsonPrimitive?.contentOrNull
                        ?: productResponse["returnPolicy"]?.jsonPrimitive?.contentOrNull
                        ?: product?.get("replacementPolicy")?.jsonPrimitive?.contentOrNull
                        ?: variant?.get("returnPolicy")?.jsonPrimitive?.contentOrNull,
                ) ?: when (
                    product?.get("isReturnable")?.jsonPrimitive?.booleanOrNull
                        ?: variant?.get("isReturnable")?.jsonPrimitive?.booleanOrNull
                        ?: productResponse["isReturnable"]?.jsonPrimitive?.booleanOrNull
                ) {
                    true -> "Returnable (check window in Zepto)"
                    false -> "Non-returnable item"
                    null -> null
                }
                val highlights = buildMap {
                    brand?.takeIf { it.isNotBlank() }?.let { put("Brand", it) }
                    product?.get("countryOfOrigin")?.jsonPrimitive?.contentOrNull
                        ?.trim()?.takeIf { it.isNotEmpty() }?.let { put("Country of origin", it) }
                    product?.get("manufacturerName")?.jsonPrimitive?.contentOrNull
                        ?.trim()?.takeIf { it.isNotEmpty() }?.let { put("Manufacturer", it) }
                    product?.get("ingredients")?.jsonPrimitive?.contentOrNull
                        ?.trim()?.takeIf { it.isNotEmpty() }?.let { put("Ingredients", it) }
                    (variant?.get("shelfLifeInHours")?.jsonPrimitive?.intOrNull
                        ?: product?.get("shelfLifeInHours")?.jsonPrimitive?.intOrNull)
                        ?.takeIf { it > 0 }?.let { hrs ->
                            val label = if (hrs >= 48) "${hrs / 24} days" else "$hrs hours"
                            put("Shelf life", label)
                        }
                    val rating = productResponse["ratingSummary"]?.asObjectOrNull()
                        ?.get("averageRating")?.jsonPrimitive?.contentOrNull
                    val ratingCount = productResponse["ratingSummary"]?.asObjectOrNull()
                        ?.get("totalRatings")?.jsonPrimitive?.contentOrNull
                    if (!rating.isNullOrBlank() && rating != "0") {
                        put("Rating", if (!ratingCount.isNullOrBlank()) "$rating ($ratingCount)" else rating)
                    }
                    product?.get("keyFeatures")?.jsonPrimitive?.contentOrNull
                        ?.let(::cleanProductText)?.let { put("Key features", it) }
                }

                offers.add(
                    StoreOffer(
                        platformId = PlatformId.ZEPTO,
                        catalogId = variantId,
                        title = title,
                        brand = brand,
                        packText = packText,
                        pricePaise = pricePaise,
                        mrpPaise = mrpPaise,
                        inStock = inStock,
                        imageUrl = imageUrl,
                        cartHandle = ProviderCartHandle.Zepto(
                            productVariantId = variantId,
                            storeProductId = storeProductId,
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

        return offers
    }

    private fun buildCartBillRequestBody(
        items: List<DesiredCartItem>,
        pin: DeliveryPin,
        useZeptoCash: Boolean,
    ): String {
        val payload = buildJsonObject {
            put("cartId", "")
            put("latitude", pin.lat)
            put("longitude", pin.lng)
            put(
                "cartProducts",
                buildJsonArray {
                    items.forEach { item ->
                        val handle = item.cartHandle as? ProviderCartHandle.Zepto
                        add(
                            buildJsonObject {
                                put("storeProductId", handle?.storeProductId ?: item.catalogId)
                                put("productVariantId", handle?.productVariantId ?: item.catalogId)
                                put("mrp", item.mrpPaise)
                                put("quantity", item.quantity)
                                put("isDiscountApplicable", true)
                                put("isAddedToGiftBag", false)
                                put("actionType", "INCREMENT")
                            },
                        )
                    }
                },
            )
            put("useZeptoCash", useZeptoCash)
            put("isLayoutRequired", true)
            put("riderTip", 0)
            put("locationToAddressDistance", -1)
            put("deliveryInstructions", JsonObject(emptyMap()))
            put("swappedPvIds", JsonObject(emptyMap()))
            put("removedCampaignProducts", JsonArray(emptyList()))
            put("availedCampaignProducts", JsonArray(emptyList()))
            put("availedCampaignProductIds", JsonArray(emptyList()))
            put("oosProductMeta", JsonArray(emptyList()))
            put("oosRecommendationsPvids", JsonArray(emptyList()))
            put("sessionMeta", buildJsonObject { put("clearUnserviceableProductsWidget", false) })
        }
        return json.encodeToString(JsonObject.serializer(), payload)
    }

    private fun parseLiveBill(
        root: JsonObject,
        requestedItems: List<DesiredCartItem>,
        isPass: Boolean,
        etaMinutes: Int?,
    ): CartQuote {
        val itemTotalPaise = root["itemTotalAmount"]?.jsonPrimitive?.longOrNull
            ?: requestedItems.sumOf { it.unitPricePaise * it.quantity }
        val mrpTotalPaise = root["mrpTotalAmount"]?.jsonPrimitive?.longOrNull
            ?: requestedItems.sumOf { it.mrpPaise * it.quantity }

        var deliveryPaise = root["deliveryFee"]?.jsonPrimitive?.longOrNull ?: 0L
        var handlingPaise = 0L
        var smallCartPaise = 0L
        var surgePaise = 0L
        var taxOnChargesPaise = root["taxesAndChargesAmount"]?.jsonPrimitive?.longOrNull ?: 0L
        var otherPaise = 0L

        val feesArray = root["fees"]?.asArrayOrNull().orEmpty()
        for (fee in feesArray) {
            val feeObj = fee.asObjectOrNull() ?: continue
            val amount = feeObj["amount"]?.jsonPrimitive?.longOrNull ?: 0L
            val type = (feeObj["type"]?.jsonPrimitive?.contentOrNull
                ?: feeObj["name"]?.jsonPrimitive?.contentOrNull)
                .orEmpty()
                .uppercase()
            when {
                type.contains("DELIVERY") -> if (deliveryPaise == 0L) deliveryPaise = amount
                type.contains("HANDLING") -> handlingPaise += amount
                type.contains("SMALL") -> smallCartPaise += amount
                type.contains("SURGE") || type.contains("RAIN") -> surgePaise += amount
                type.contains("TAX") || type.contains("GST") -> if (taxOnChargesPaise == 0L) taxOnChargesPaise = amount
                else -> otherPaise += amount
            }
        }

        val fees = CartFees(
            deliveryPaise = deliveryPaise,
            handlingPaise = handlingPaise,
            smallCartPaise = smallCartPaise,
            surgePaise = surgePaise,
            taxOnChargesPaise = taxOnChargesPaise,
            otherPaise = otherPaise,
        )

        val walletCreditAppliedPaise = root["zeptoCashUsed"]?.jsonPrimitive?.longOrNull
            ?: root["walletCreditApplied"]?.jsonPrimitive?.longOrNull
            ?: 0L

        val freeDeliveryThresholdPaise = if (isPass) {
            root["zeroFeeMov"]?.jsonPrimitive?.longOrNull
        } else {
            root["nonPassZeroFeeMov"]?.jsonPrimitive?.longOrNull
                ?: root["zeroFeeMov"]?.jsonPrimitive?.longOrNull
        } ?: httpClient.currentConfig.feeSlabs.freeDeliveryThresholdPaise.takeIf { it > 0L }

        val amountToFreeDeliveryPaise = freeDeliveryThresholdPaise?.let { threshold ->
            (threshold - itemTotalPaise).coerceAtLeast(0L)
        }

        val unitPriceByVariant = mutableMapOf<String, Long>()
        val outOfStockVariants = mutableSetOf<String>()
        var missingItemsCount = 0
        val storeCarts = root["storeLevelCartProducts"]?.asArrayOrNull().orEmpty()
        for (storeCart in storeCarts) {
            val cartProducts = storeCart.asObjectOrNull()?.get("cartProducts")?.asArrayOrNull().orEmpty()
            for (product in cartProducts) {
                val productObj = product.asObjectOrNull() ?: continue
                val pvId = productObj["productVariantId"]?.jsonPrimitive?.contentOrNull
                val finalPrice = productObj["unitFinalSellingPrice"]?.jsonPrimitive?.longOrNull
                if (pvId != null && finalPrice != null) {
                    unitPriceByVariant[pvId] = finalPrice
                }
                if (productObj["outOfStock"]?.jsonPrimitive?.booleanOrNull == true) {
                    missingItemsCount += 1
                    if (pvId != null) {
                        outOfStockVariants.add(pvId)
                    }
                }
            }
        }

        val lineItems = requestedItems.map { item ->
            val pvId = (item.cartHandle as? ProviderCartHandle.Zepto)?.productVariantId ?: item.catalogId
            CartLineItem(
                catalogId = item.catalogId,
                title = item.title,
                quantity = item.quantity,
                unitPricePaise = unitPriceByVariant[pvId] ?: item.unitPricePaise,
                mrpPaise = item.mrpPaise,
                matchType = if (pvId in outOfStockVariants) MatchType.OOS else MatchType.EXACT,
            )
        }

        val netPayablePaise = root["toPay"]?.jsonPrimitive?.longOrNull
            ?: root["grandTotalAmount"]?.jsonPrimitive?.longOrNull
            ?: (itemTotalPaise + deliveryPaise + handlingPaise + smallCartPaise + surgePaise + taxOnChargesPaise + otherPaise - walletCreditAppliedPaise)

        return CartQuote(
            platformId = PlatformId.ZEPTO,
            status = if (missingItemsCount > 0) QuoteStatus.PARTIAL_OOS else QuoteStatus.READY,
            quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
            lineItems = lineItems,
            itemSubtotalPaise = itemTotalPaise,
            mrpTotalPaise = mrpTotalPaise,
            missingItemsCount = missingItemsCount,
            fees = fees,
            freeDeliveryThresholdPaise = freeDeliveryThresholdPaise,
            amountToFreeDeliveryPaise = amountToFreeDeliveryPaise,
            walletCreditAppliedPaise = walletCreditAppliedPaise,
            netPayablePaise = netPayablePaise,
            etaMinutes = etaMinutes,
            checkout = CartCheckoutInfo(
                inAppWebviewReady = true,
                appHandoffSupport = AppHandoffSupport.UNSUPPORTED,
                appHandoffNote = httpClient.currentConfig.capabilities.appHandoffNote,
            ),
        )
    }

    private fun buildLocalStorageCartJson(items: List<DesiredCartItem>): String {
        val timestampMs = nowMs()
        val cartContent = buildJsonObject {
            items.forEach { item ->
                val handle = item.cartHandle as? ProviderCartHandle.Zepto
                val variantId = handle?.productVariantId ?: item.catalogId
                val storeProductId = handle?.storeProductId ?: item.catalogId
                put(
                    variantId,
                    buildJsonObject {
                        put("storeProductId", storeProductId)
                        put("quantity", item.quantity)
                        put("weightInGms", 0)
                        put("price", (item.unitPricePaise / 100L).toInt())
                        put("image", buildJsonObject {})
                        put("title", "")
                        put("productVariantId", variantId)
                        put("discountApplicable", true)
                        put("mrp", (item.mrpPaise / 100L).toInt())
                        put("timestamp", timestampMs)
                        put("superSaverSellingPrice", 0)
                        put("zeptoNowSellingPrice", 0)
                        put("quantityText", "")
                    },
                )
            }
        }
        val payload = buildJsonObject {
            put(
                "state",
                buildJsonObject {
                    put("cartId", "")
                    put("cartContent", cartContent)
                },
            )
            put("version", 0)
        }
        return json.encodeToString(JsonObject.serializer(), payload)
    }

    private fun errorQuote(status: QuoteStatus, etaMinutes: Int?): CartQuote = CartQuote(
        platformId = PlatformId.ZEPTO,
        status = status,
        quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
        etaMinutes = etaMinutes,
        checkout = CartCheckoutInfo(
            inAppWebviewReady = true,
            appHandoffSupport = AppHandoffSupport.UNSUPPORTED,
            appHandoffNote = httpClient.currentConfig.capabilities.appHandoffNote,
        ),
    )

    private fun parseEtaMinutes(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        return Regex("\\d+").find(raw)?.value?.toIntOrNull()
    }

    private fun readIntKnob(name: String, defaultValue: Int): Int {
        val spec = httpClient.currentConfig.knobs[name] ?: return defaultValue
        return spec.value.jsonPrimitive.intOrNull ?: defaultValue
    }

    private fun readStringKnob(config: ProviderConfig, name: String, defaultValue: String): String {
        val spec = config.knobs[name] ?: return defaultValue
        return spec.value.jsonPrimitive.contentOrNull?.takeIf { it.isNotBlank() } ?: defaultValue
    }

    private fun parseJsonObject(body: String): JsonObject =
        runCatching { json.parseToJsonElement(body).jsonObject }.getOrDefault(JsonObject(emptyMap()))

    companion object {
        const val WEB_ORIGIN = "https://www.zepto.com"
        const val BFF_BASE_URL = "https://bff-gateway.zepto.com"
        const val IMAGE_CDN_BASE = "https://cdn.zeptonow.com/production"
        const val DEFAULT_CHECKOUT_URL = "https://www.zepto.com/cart"
        const val LOCAL_STORAGE_CART_KEY = "cart"
        const val MIN_APP_VERSION = "18.3.0"

        private const val COMPATIBLE_COMPONENTS_SEARCH =
            "CONVENIENCE_FEE,RAIN_FEE,EXTERNAL_COUPONS,STANDSTILL,BUNDLE,MULTI_SELLER_ENABLED,PIP_V1,ROLLUPS,SCHEDULED_DELIVERY,SAMPLING_ENABLED,ETA_NORMAL_WITH_149_DELIVERY,ETA_NORMAL_WITH_199_DELIVERY,HOMEPAGE_V2,NEW_ETA_BANNER,VERTICAL_FEED_PRODUCT_GRID,AUTOSUGGESTION_PAGE_ENABLED,AUTOSUGGESTION_PIP,AUTOSUGGESTION_AD_PIP,BOTTOM_NAV_FULL_ICON,COUPON_WIDGET_CART_REVAMP,DELIVERY_UPSELLING_WIDGET,MARKETPLACE_CATEGORY_GRID,NO_PLATFORM_CHECK_ENABLED_V2,SUPER_SAVER:1,SUPERSTORE_V1,PROMO_CASH:0,24X7_ENABLED_V1,TABBED_CAROUSEL_V2,HP_V4_FEED,WIDGET_BASED_ETA,PC_REVAMP_1,NO_COST_EMI_V1,PRE_SEARCH,ITEMISATION_ENABLED,ZEPTO_PASS,ZEPTO_PASS:5,BACHAT_FOR_ALL,SAMPLING_UPSELL_CAMPAIGN,DISCOUNTED_ADDONS_ENABLED,UPSELL_COUPON_SS:0,ENABLE_FLOATING_CART_BUTTON,NEW_ROLLUPS_ENABLED,RERANKING_QCL_RELATED_PRODUCTS,PLP_ON_SEARCH,PAAN_BANNER_WIDGETIZED,ROLLUPS_UOM,DYNAMIC_FILTERS,PHARMA_ENABLED,AUTOSUGGESTION_RECIPE_PIP,SEARCH_FILTERS_V1,QUERY_DESCRIPTION_WIDGET,MEDS_WITH_SIMILAR_SALT_WIDGET,SEARCH_RELOOK,FILTER_ATTRIBUTES,LMS_BROWSE,SEARCH_PRODUCT_GRID_V2,FASHION_REVAMP,L3_UNDERSTANDING_LAYOUT,NEW_FEE_STRUCTURE,NEW_BILL_INFO,RE_PROMISE_ETA_ORDER_SCREEN_ENABLED,MANUALLY_APPLIED_DELIVERY_FEE_RECEIVABLE,MARKETPLACE_REPLACEMENT,ZEPTO_PASS_RENEWAL,CART_REDESIGN_ENABLED,SHIPMENT_WIDGETIZATION_ENABLED,GIFT_CARD,SCLP_ADD_MONEY,GIFTING_ENABLED,OFSE,SWAP_AND_SAVE_ON_CART,WIDGET_RESTRUCTURE,PRICING_CAMPAIGN_ID,TABBED_CAROUSEL_V3,CART_LMS:2,SIZE_EXCHANGE_ENABLED,SAMPLING_V3,HYBRID_CAMPAIGN,"
        private const val COMPATIBLE_COMPONENTS_GET_PAGE =
            "EXTERNAL_COUPONS,BUNDLE,MULTI_SELLER_ENABLED,ROLLUPS,SCHEDULED_DELIVERY,HOMEPAGE_V2,NEW_ETA_BANNER,VERTICAL_FEED_PRODUCT_GRID,AUTOSUGGESTION_PAGE_ENABLED,AUTOSUGGESTION_PIP,AUTOSUGGESTION_AD_PIP,BOTTOM_NAV_FULL_ICON,COUPON_WIDGET_CART_REVAMP,DELIVERY_UPSELLING_WIDGET,MARKETPLACE_CATEGORY_GRID,NO_PLATFORM_CHECK_ENABLED_V2,SUPER_SAVER:1,SUPERSTORE_V1,PROMO_CASH:0,24X7_ENABLED_V1,TABBED_CAROUSEL_V2,HP_V4_FEED,WIDGET_BASED_ETA,PC_REVAMP_1,NO_COST_EMI_V1,PRE_SEARCH,ITEMISATION_ENABLED,ZEPTO_PASS:5,BACHAT_FOR_ALL,SAMPLING_UPSELL_CAMPAIGN,DISCOUNTED_ADDONS_ENABLED,UPSELL_COUPON_SS:0,ENABLE_FLOATING_CART_BUTTON,FASHION_REVAMP,WIDGET_RESTRUCTURE,MULTITAB_V2,NEW_BILL_INFO,RE_PROMISE_ETA_ORDER_SCREEN_ENABLED,MANUALLY_APPLIED_DELIVERY_FEE_RECEIVABLE,CART_REDESIGN_ENABLED,SHIPMENT_WIDGETIZATION_ENABLED,GIFT_CARD,SCLP_ADD_MONEY,GIFTING_ENABLED,OFSE,SWAP_AND_SAVE_ON_CART,PRICING_CAMPAIGN_ID,TABBED_CAROUSEL_V3,CART_LMS:2,SIZE_EXCHANGE_ENABLED,SAMPLING_V3,HYBRID_CAMPAIGN,"
        private const val COMPATIBLE_COMPONENTS_BILLING =
            "CONVENIENCE_FEE,RAIN_FEE,EXTERNAL_COUPONS,STANDSTILL,BUNDLE,MULTI_SELLER_ENABLED,PIP_V1,ETA_NORMAL_WITH_149_DELIVERY,ETA_NORMAL_WITH_199_DELIVERY,SAMPLING_ENABLED,COUPON_WIDGET_CART_REVAMP,DELIVERY_UPSELLING_WIDGET,OOS_RECOMMENDATIONS,GIFT_CARD,PROMO_CASH:0,PHARMACY_ENABLED,SUPER_SAVER:1,OFSE,PC_REVAMP_1,ENABLE_FLOATING_CART_BUTTON,SAMPLING_V3,HYBRID_CAMPAIGN,NEW_FEE_STRUCTURE,NEW_BILL_INFO,RE_PROMISE_ETA_ORDER_SCREEN_ENABLED,SUPERSTORE_V1,MANUALLY_APPLIED_DELIVERY_FEE_RECEIVABLE,MARKETPLACE_REPLACEMENT,ZEPTO_PASS,ZEPTO_PASS:5,ZEPTO_PASS_RENEWAL,CART_REDESIGN_ENABLED,SHIPMENT_WIDGETIZATION_ENABLED,TABBED_CAROUSEL_V2,24X7_ENABLED_V1,HOMEPAGE_V2,NO_PLATFORM_CHECK_ENABLED_V2,HP_V4_FEED,SCLP_ADD_MONEY,GIFTING_ENABLED,WIDGET_BASED_ETA,NEW_ETA_BANNER,NO_COST_EMI_V1,ITEMISATION_ENABLED,SWAP_AND_SAVE_ON_CART,WIDGET_RESTRUCTURE,PRICING_CAMPAIGN_ID,BACHAT_FOR_ALL,TABBED_CAROUSEL_V3,CART_LMS:2,SAMPLING_UPSELL_CAMPAIGN,DISCOUNTED_ADDONS_ENABLED,UPSELL_COUPON_SS:0,SIZE_EXCHANGE_ENABLED,"
        private const val DEFAULT_SEARCH_PAGE_COUNT = 5
        private const val DEFAULT_BILLING_MAX_ATTEMPTS = 5

        private fun generatePseudoUuid(): String {
            fun hex(len: Int): String = buildString(len) {
                repeat(len) { append("0123456789abcdef"[Random.nextInt(16)]) }
            }
            return "${hex(8)}-${hex(4)}-4${hex(3)}-${"89ab"[Random.nextInt(4)]}${hex(3)}-${hex(12)}"
        }
    }
}


