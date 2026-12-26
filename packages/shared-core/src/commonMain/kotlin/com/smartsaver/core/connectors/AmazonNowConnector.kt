package com.smartsaver.core.connectors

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
import com.smartsaver.core.model.ShadowCartState
import com.smartsaver.core.model.WarmMode
import com.smartsaver.core.session.ProviderSessionGate
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToLong

class AmazonNowConnector(
    private val httpClient: ProviderHttpClient,
    private val sessionGate: ProviderSessionGate,
    private val cookieBridge: CookieBridge,
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    },
) : StoreConnector {

    override val platformId: PlatformId = PlatformId.AMAZON_NOW

    private var cachedTezCsrf: String? = null

    @Serializable
    private data class MirroredMutation(
        val asin: String,
        val offerId: String,
        val storeId: String,
        val previousQuantity: Int,
        val newQuantity: Int,
    )

    private data class GlowSyncOutcome(
        val addressId: String?,
        val guidedWebViewFallback: Boolean,
    )

    override suspend fun checkServiceabilityAndEta(pin: DeliveryPin): StoreContext {
        if (!hasAuthCookie()) {
            return authRequiredContext(pin)
        }

        return try {
            sessionGate.execute(platformId, activeWarmMode(), ORIGIN) {
                val brandId = brandIdKnob()
                val tezCsrf = ensureTezCsrf()
                val glowOutcome = syncGlowAddress(pin)
                val effectiveAddressId = glowOutcome.addressId ?: pin.addressId

                val metadata = buildMap {
                    put("resolved_address_id", effectiveAddressId)
                    if (glowOutcome.guidedWebViewFallback) {
                        put("address_sync_fallback", "guided_webview")
                        put("guided_address_url", GUIDED_ADDRESS_URL)
                    }
                }

                var isServiceable = true
                if (!effectiveAddressId.isNullOrBlank()) {
                    val validateBody = buildJsonObject {
                        put("addressId", effectiveAddressId)
                        put("brandId", brandId)
                    }.toString()
                    val validateResp = httpClient.post(
                        url = "$ORIGIN/tez/order/validateLocation?brandId=$brandId",
                        body = validateBody,
                        headers = writeHeaders(tezCsrf),
                    )
                    val validateData = parseJsonObject(validateResp.body)["data"]?.asObjectOrNull()
                    isServiceable = validateData?.get("isServiceable")?.asBooleanOrNull() ?: true
                }

                val storefrontResp = httpClient.get(
                    url = "$ORIGIN/tez/browse/storefront?brandId=$brandId&offset=99",
                    headers = readHeaders(),
                )
                val storeId = parseStorefrontStoreId(storefrontResp.body)

                val etaMinutes = if (!storeId.isNullOrBlank() && !effectiveAddressId.isNullOrBlank()) {
                    val etaResp = httpClient.get(
                        url = "$ORIGIN/tez/order/getPreOrderETA?brandId=$brandId&clientId=STOREFRONT&storeId=$storeId&addressId=$effectiveAddressId",
                        headers = readHeaders(),
                    )
                    parseEtaMinutes(etaResp.body)
                } else {
                    null
                }

                StoreContext(
                    platformId = platformId,
                    addressId = effectiveAddressId,
                    darkStoreId = storeId,
                    isServiceable = isServiceable,
                    etaMinutes = etaMinutes,
                    minOrderPaise = httpClient.currentConfig.feeSlabs.minOrderPaise,
                    providerMetadata = metadata,
                )
            }
        } catch (_: ProviderHttpException.SessionExpired) {
            authRequiredContext(pin, sessionExpired = true)
        }
    }

    override suspend fun search(
        query: String,
        context: StoreContext,
        pin: DeliveryPin,
    ): List<StoreOffer> {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || !hasAuthCookie()) return emptyList()

        return try {
            sessionGate.execute(platformId, activeWarmMode(), ORIGIN) {
                val brandId = brandIdKnob()
                val searchPages = knobInt("searchPages", DEFAULT_SEARCH_PAGES).coerceIn(1, 6)
                val resultLimit = knobInt("searchResultLimit", DEFAULT_SEARCH_RESULT_LIMIT).coerceIn(1, 200)
                val encodedQuery = trimmed.encodeURLParameter()
                val offers = mutableListOf<StoreOffer>()
                val seenAsins = mutableSetOf<String>()

                for (offset in 0 until searchPages) {
                    if (offers.size >= resultLimit) break
                    val url = "$ORIGIN/tez/browse/searchByKeyword?brandId=$brandId&keyword=$encodedQuery&offset=$offset"
                    val response = httpClient.get(url = url, headers = readHeaders())
                    val pageOffers = parseSearchOffers(response.body, context.darkStoreId)
                    if (pageOffers.isEmpty()) break
                    for (offer in pageOffers) {
                        if (seenAsins.add(offer.catalogId)) {
                            offers.add(offer)
                            if (offers.size >= resultLimit) break
                        }
                    }
                }
                offers
            }
        } catch (_: ProviderHttpException.SessionExpired) {
            emptyList()
        }
    }

    override suspend fun fetchLiveBill(
        items: List<DesiredCartItem>,
        account: AccountPreferences,
        context: StoreContext,
        pin: DeliveryPin,
    ): CartQuote? = null

    override suspend fun readExistingCart(
        context: StoreContext,
        pin: DeliveryPin,
    ): List<PreExistingCartItem> {
        if (!hasAuthCookie()) return emptyList()
        return try {
            readExistingCartInternal(context)
        } catch (_: ProviderHttpException.SessionExpired) {
            emptyList()
        }
    }

    private suspend fun readExistingCartInternal(context: StoreContext): List<PreExistingCartItem> {
        val brandId = brandIdKnob()
        val body = buildJsonObject {
            put("brandId", brandId)
        }.toString()
        val response = executeWithTezCsrfRetry { token ->
            httpClient.post(
                url = "$ORIGIN/tez/order/getcart?brandId=$brandId",
                body = body,
                headers = writeHeaders(token),
            )
        }
        return parseExistingCart(response.body, context.darkStoreId)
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
                appliedPolicy = PreExistingCartPolicy.UNTOUCHED,
                errorMessage = "Refusing to sync or clear Amazon Now cart with empty items",
            )
        }
        if (!hasAuthCookie()) {
            return CheckoutSyncResult(
                synced = false,
                appliedPolicy = policy,
                errorMessage = "Amazon Now requires sign-in (at-acbin cookie missing)",
            )
        }

        return try {
            sessionGate.ensureWarmed(platformId, activeWarmMode(), ORIGIN)
            val brandId = brandIdKnob()
            val existingItems = readExistingCartInternal(context)
            val existingByAsin = existingItems.associateBy { it.catalogId }

            val desiredByAsin = linkedMapOf<String, Pair<DesiredCartItem, ProviderCartHandle.AmazonNow>>()
            for (item in items) {
                val handle = item.cartHandle as? ProviderCartHandle.AmazonNow
                    ?: throw IllegalArgumentException("Expected AmazonNow cart handle for ${item.catalogId}")
                val prev = desiredByAsin[handle.asin]
                if (prev == null) {
                    desiredByAsin[handle.asin] = item to handle
                } else {
                    desiredByAsin[handle.asin] = prev.first.copy(quantity = prev.first.quantity + item.quantity) to handle
                }
            }

            val delayMs = knobLong("cartMutationDelayMs", DEFAULT_MUTATION_DELAY_MS).coerceIn(0L, 5_000L)
            val mutations = mutableListOf<MirroredMutation>()
            var didMutate = false

            if (policy == PreExistingCartPolicy.REPLACED) {
                for (existing in existingItems) {
                    if (existing.catalogId !in desiredByAsin && existing.quantity > 0) {
                        val handle = existing.cartHandle as? ProviderCartHandle.AmazonNow ?: continue
                        if (didMutate && delayMs > 0L) delayFn(delayMs)
                        postAtc(brandId, handle.asin, handle.offerId, handle.storeId, quantity = 0)
                        mutations.add(MirroredMutation(handle.asin, handle.offerId, handle.storeId, existing.quantity, 0))
                        didMutate = true
                    }
                }
            }

            for ((asin, entry) in desiredByAsin) {
                val (desired, handle) = entry
                val currentQty = existingByAsin[asin]?.quantity ?: 0
                val targetQty = when (policy) {
                    PreExistingCartPolicy.MERGED -> currentQty + desired.quantity
                    else -> desired.quantity
                }
                if (targetQty == currentQty) continue

                if (didMutate && delayMs > 0L) delayFn(delayMs)
                postAtc(brandId, handle.asin, handle.offerId, handle.storeId, quantity = targetQty)
                mutations.add(MirroredMutation(handle.asin, handle.offerId, handle.storeId, currentQty, targetQty))
                didMutate = true
            }

            val purchaseBody = buildJsonObject {
                put("brandId", brandId)
            }.toString()
            val purchaseResp = executeWithTezCsrfRetry { token ->
                httpClient.post(
                    url = "$ORIGIN/tez/order/createPurchase?brandId=$brandId",
                    body = purchaseBody,
                    headers = writeHeaders(token),
                )
            }
            val quote = parsePurchaseQuote(purchaseResp.body, items, context)
            val updatedLedger = ShadowCartLedger(
                basketId = ledger?.basketId ?: "amazon-now-${context.addressId}",
                platformId = platformId,
                preExistingCartPolicy = policy,
                preExistingItemsSnapshot = ledger?.preExistingItemsSnapshot ?: json.encodeToString(existingItems),
                mirroredMutations = json.encodeToString(mutations),
                state = ShadowCartState.SYNCED,
            )

            CheckoutSyncResult(
                synced = quote != null,
                quote = quote,
                existingCartItems = existingItems,
                appliedPolicy = policy,
                updatedLedger = updatedLedger,
                errorMessage = if (quote == null) "Failed to parse Amazon Now purchase summary" else null,
            )
        } catch (_: ProviderHttpException.SessionExpired) {
            CheckoutSyncResult(
                synced = false,
                appliedPolicy = policy,
                errorMessage = "Amazon Now session expired",
            )
        }
    }

    override suspend fun revertShadowCart(
        ledger: ShadowCartLedger,
        context: StoreContext,
        pin: DeliveryPin,
    ): Boolean {
        if (!hasAuthCookie()) return false
        val raw = ledger.mirroredMutations ?: return true
        val mutations = runCatching { json.decodeFromString<List<MirroredMutation>>(raw) }.getOrNull()
            ?: return false
        if (mutations.isEmpty()) return true

        val brandId = brandIdKnob()
        val delayMs = knobLong("cartMutationDelayMs", DEFAULT_MUTATION_DELAY_MS).coerceIn(0L, 5_000L)
        for ((idx, mutation) in mutations.reversed().withIndex()) {
            if (idx > 0 && delayMs > 0L) delayFn(delayMs)
            postAtc(brandId, mutation.asin, mutation.offerId, mutation.storeId, quantity = mutation.previousQuantity)
        }
        return true
    }

    override fun buildCheckoutHandoff(
        syncResult: CheckoutSyncResult,
        context: StoreContext,
    ): CheckoutHandoffDescriptor {
        val config = httpClient.currentConfig
        return CheckoutHandoffDescriptor(
            platformId = platformId,
            checkoutUrl = config.deepLinks.fallbackWebUrl ?: DEFAULT_CHECKOUT_URL,
            appHandoffSupport = config.capabilities.appHandoffSupport,
            appHandoffNote = config.capabilities.appHandoffNote,
        )
    }

    override suspend fun signOut() {
        val expiredCookies = listOf(
            "at-acbin=; Max-Age=0; Path=/; Secure",
            "sess-at-acbin=; Max-Age=0; Path=/; Secure",
            "session-id=; Max-Age=0; Path=/; Secure",
        )
        cookieBridge.persistSetCookies(ORIGIN, expiredCookies)
        cachedTezCsrf = null
        httpClient.incrementSessionGeneration()
        sessionGate.markEvicted(platformId)
    }

    private fun activeWarmMode(): WarmMode =
        httpClient.currentConfig.capabilities.warmMode.takeIf { it != WarmMode.NONE }
            ?: WarmMode.HIDDEN_WEBVIEW

    private suspend fun hasAuthCookie(): Boolean {
        val cookies = parseCookies(cookieBridge.getCookieHeader(ORIGIN))
        return !cookies[AUTH_COOKIE_NAME].isNullOrBlank()
    }

    private fun authRequiredContext(
        pin: DeliveryPin,
        sessionExpired: Boolean = false,
    ): StoreContext = StoreContext(
        platformId = platformId,
        addressId = pin.addressId,
        isServiceable = false,
        minOrderPaise = httpClient.currentConfig.feeSlabs.minOrderPaise,
        providerMetadata = buildMap {
            put("auth_required", "true")
            if (sessionExpired) put("session_expired", "true")
        },
    )

    private suspend fun ensureTezCsrf(forceRefresh: Boolean = false): String {
        val current = cachedTezCsrf
        if (!forceRefresh && !current.isNullOrBlank()) {
            return current
        }
        val response = httpClient.get(
            url = "$ORIGIN/tez/browse/csrf",
            headers = readHeaders(),
        )
        val root = parseJsonObject(response.body)
        val token = root["data"]?.asObjectOrNull()?.get("CSRFToken")?.asStringOrNull()
            ?: root["CSRFToken"]?.asStringOrNull()
            ?: ""
        cachedTezCsrf = token
        return token
    }

    private suspend fun executeWithTezCsrfRetry(
        call: suspend (String) -> com.smartsaver.core.http.ProviderHttpResponse,
    ): com.smartsaver.core.http.ProviderHttpResponse {
        val initialCsrf = ensureTezCsrf()
        val first = call(initialCsrf)
        if (first.statusCode !in setOf(400, 412, 419)) {
            return first
        }
        val refreshed = ensureTezCsrf(forceRefresh = true)
        return call(refreshed)
    }

    private suspend fun syncGlowAddress(pin: DeliveryPin): GlowSyncOutcome {
        val locationResp = httpClient.get(
            url = "$ORIGIN/portal-migration/hz/glow/get-location-label?storeContext=amazontez&pageType=amazontez&actionSource=tez-glow",
            headers = readHeaders(),
        )
        val locRoot = parseJsonObject(locationResp.body)
        val glowToken = locRoot["validationToken"]?.asStringOrNull()
            ?: locRoot["csrfToken"]?.asStringOrNull()
        val intent = locRoot["customerIntent"]?.asObjectOrNull()
            ?: locRoot["selectedDestination"]?.asObjectOrNull()
        val currentAddressId = intent?.get("addressId")?.asStringOrNull()
        val currentZip = intent?.get("zipCode")?.asStringOrNull()
            ?: intent?.get("postalCode")?.asStringOrNull()

        if (!currentAddressId.isNullOrBlank() &&
            (currentAddressId == pin.addressId || currentZip == pin.pincode)
        ) {
            return GlowSyncOutcome(addressId = currentAddressId, guidedWebViewFallback = false)
        }

        if (glowToken.isNullOrBlank()) {
            return GlowSyncOutcome(addressId = currentAddressId, guidedWebViewFallback = true)
        }

        val selectionsResp = httpClient.get(
            url = "$ORIGIN/portal-migration/hz/glow/get-address-selections-view-model?storeContext=amazontez&pageType=amazontez&actionSource=tez-glow",
            headers = readHeaders() + ("anti-csrftoken-a2z" to glowToken),
        )
        val selRoot = parseJsonObject(selectionsResp.body)
        val changeToken = selRoot["csrfToken"]?.asStringOrNull() ?: glowToken
        val addressList = selRoot["addressSection"]?.asObjectOrNull()
            ?.get("addressList")?.asArrayOrNull()
            .orEmpty()

        val matched = addressList
            .mapNotNull { it.asObjectOrNull() }
            .firstOrNull { addr ->
                val id = addr["addressId"]?.asStringOrNull()
                val zip = addr["postalCode"]?.asStringOrNull() ?: addr["zipCode"]?.asStringOrNull()
                id == pin.addressId || (pin.pincode.isNotBlank() && zip == pin.pincode)
            }
        val matchedId = matched?.get("addressId")?.asStringOrNull()
            ?: return GlowSyncOutcome(addressId = currentAddressId, guidedWebViewFallback = true)

        val changeBody = buildJsonObject {
            put("addressId", matchedId)
            put("actionSource", "tez-glow")
            put("pageType", "amazontez")
            put("storeContext", "amazontez")
            put("locationType", "ACCOUNT_ADDRESS")
        }.toString()

        val changeHeaders = writeHeaders(changeToken) + mapOf(
            "Priority" to "u=4",
            "TE" to "trailers",
        )
        val changeResp = httpClient.post(
            url = "$ORIGIN/portal-migration/hz/glow/address-change?actionSource=tez-glow",
            body = changeBody,
            headers = changeHeaders,
        )
        val confirmedId = parseJsonObject(changeResp.body)["addressId"]?.asStringOrNull() ?: matchedId
        return GlowSyncOutcome(addressId = confirmedId, guidedWebViewFallback = false)
    }

    private suspend fun postAtc(
        brandId: String,
        asin: String,
        offerId: String,
        storeId: String,
        quantity: Int,
    ) {
        val body = buildJsonObject {
            put("setQuantityFlag", true)
            put("asin", asin)
            put("offerId", offerId)
            put("brandId", brandId)
            put("storeId", storeId)
            put("quantity", quantity)
            put("initiatePurchase", false)
        }.toString()
        executeWithTezCsrfRetry { token ->
            httpClient.post(
                url = "$ORIGIN/tez/order/atc?brandId=$brandId",
                body = body,
                headers = writeHeaders(token),
            )
        }
    }

    private fun parseStorefrontStoreId(rawBody: String): String? {
        val root = parseJsonObject(rawBody)
        val stores = root["data"]?.asObjectOrNull()
            ?.get("metadata")?.asObjectOrNull()
            ?.get("stores")?.asArrayOrNull()
            .orEmpty()
        return stores.firstOrNull()?.asObjectOrNull()?.get("storeId")?.asStringOrNull()
    }

    private fun parseEtaMinutes(rawBody: String): Int? {
        val root = parseJsonObject(rawBody)
        val constraints = root["data"]?.asObjectOrNull()
            ?.get("preOrderETAResponse")?.asObjectOrNull()
            ?.get("constraints")?.asArrayOrNull()
            .orEmpty()
        val seconds = constraints.firstOrNull()?.asObjectOrNull()
            ?.get("relativeMinEtaInSeconds")?.asIntOrNull()
            ?: return null
        return if (seconds <= 0) 0 else ((seconds + 59) / 60).coerceAtLeast(1)
    }

    private fun parseSearchOffers(rawBody: String, fallbackStoreId: String?): List<StoreOffer> {
        val root = parseJsonObject(rawBody)
        val searchResponse = root["data"]?.asObjectOrNull()
            ?.get("searchResponse")?.asObjectOrNull()
        val products = searchResponse?.get("products")?.asArrayOrNull().orEmpty()
        val metadataStoreId = searchResponse?.get("metadata")?.asObjectOrNull()
            ?.get("stores")?.asArrayOrNull()
            ?.firstOrNull()?.asObjectOrNull()
            ?.get("storeId")?.asStringOrNull()
        val defaultStoreId = metadataStoreId ?: fallbackStoreId.orEmpty()

        val offers = mutableListOf<StoreOffer>()
        for (el in products) {
            val obj = el.asObjectOrNull() ?: continue
            val asin = obj["asin"]?.asStringOrNull() ?: continue
            val offerId = obj["offerId"]?.asStringOrNull() ?: ""
            val title = obj["title"]?.asStringOrNull()?.takeIf { it.isNotBlank() }
                ?: obj["shortTitle"]?.asStringOrNull()?.takeIf { it.isNotBlank() }
                ?: obj["productTitle"]?.asStringOrNull()?.takeIf { it.isNotBlank() }
                ?: continue
            val storeId = obj["storeId"]?.asStringOrNull()
                ?: obj["offerStoreId"]?.asStringOrNull()
                ?: defaultStoreId
            val packText = obj["packSize"]?.asStringOrNull() ?: ""
            val brand = obj["brand"]?.asStringOrNull()

            val pricePaise = obj["pricePaise"]?.asLongOrNull()
                ?: rupeesToPaise(
                    obj["buyingPrice"]?.asObjectOrNull()?.get("amount")?.asDoubleOrNull()
                        ?: obj["price"]?.asDoubleOrNull()
                        ?: obj["ourPrice"]?.asDoubleOrNull()
                        ?: obj["priceToPay"]?.asDoubleOrNull(),
                )
                ?: continue
            val mrpPaise = obj["mrpPaise"]?.asLongOrNull()
                ?: rupeesToPaise(
                    obj["listPrice"]?.asObjectOrNull()?.get("amount")?.asDoubleOrNull()
                        ?: obj["mrp"]?.asDoubleOrNull()
                        ?: obj["listPrice"]?.asDoubleOrNull(),
                )
                ?: pricePaise

            val availabilityType = obj["availability"]?.asObjectOrNull()?.get("type")?.asStringOrNull()
            val inStock = if (availabilityType != null) {
                availabilityType.equals("IN_STOCK", ignoreCase = true)
            } else {
                obj["inStock"]?.asBooleanOrNull() ?: true
            }
            val imageUrl = obj["heroImage"]?.asObjectOrNull()?.get("highResImageUrl")?.asStringOrNull()
                ?: obj["productImages"]?.asArrayOrNull()?.firstOrNull()?.asObjectOrNull()?.get("highResImageUrl")?.asStringOrNull()
                ?: obj["imageUrl"]?.asStringOrNull()

            offers.add(
                StoreOffer(
                    platformId = platformId,
                    catalogId = asin,
                    title = title,
                    brand = brand,
                    packText = packText,
                    pricePaise = pricePaise,
                    mrpPaise = mrpPaise,
                    inStock = inStock,
                    imageUrl = imageUrl,
                    cartHandle = ProviderCartHandle.AmazonNow(
                        asin = asin,
                        offerId = offerId,
                        storeId = storeId,
                    ),
                ),
            )
        }
        return offers
    }

    private fun parseExistingCart(rawBody: String, fallbackStoreId: String?): List<PreExistingCartItem> {
        val root = parseJsonObject(rawBody)
        val cartItems = root["data"]?.asObjectOrNull()
            ?.get("cartResponse")?.asObjectOrNull()
            ?.get("cartItems")?.asArrayOrNull()
            .orEmpty()

        return cartItems.mapNotNull { el ->
            val obj = el.asObjectOrNull() ?: return@mapNotNull null
            val asin = obj["asin"]?.asStringOrNull() ?: return@mapNotNull null
            val offerId = obj["offerId"]?.asStringOrNull() ?: ""
            val storeId = obj["storeId"]?.asStringOrNull() ?: fallbackStoreId.orEmpty()
            val title = obj["title"]?.asStringOrNull() ?: asin
            val qty = obj["quantity"]?.asIntOrNull() ?: 0
            if (qty <= 0) return@mapNotNull null
            PreExistingCartItem(
                catalogId = asin,
                title = title,
                quantity = qty,
                cartHandle = ProviderCartHandle.AmazonNow(asin = asin, offerId = offerId, storeId = storeId),
            )
        }
    }

    private fun parsePurchaseQuote(
        rawBody: String,
        desiredItems: List<DesiredCartItem>,
        context: StoreContext,
    ): CartQuote? {
        val root = parseJsonObject(rawBody)
        val purchaseResp = root["data"]?.asObjectOrNull()
            ?.get("purchaseResponse")?.asObjectOrNull()
            ?: return null

        val billLineItems = purchaseResp["billSummary"]?.asObjectOrNull()
            ?.get("lineItems")?.asArrayOrNull()
            .orEmpty()

        var itemSubtotalPaise: Long? = null
        var deliveryPaise = 0L
        var handlingPaise = 0L
        var netPayablePaise: Long? = null
        var freeDeliveryThresholdPaise: Long? = null

        for (el in billLineItems) {
            val obj = el.asObjectOrNull() ?: continue
            val type = obj["type"]?.asStringOrNull()
                ?: obj["label"]?.asStringOrNull()
                ?: obj["title"]?.asStringOrNull()
                ?: continue
            val amountPaise = obj["amountPaise"]?.asLongOrNull()
                ?: rupeesToPaise(obj["amount"]?.asDoubleOrNull() ?: obj["value"]?.asDoubleOrNull())

            when {
                type.equals("ourPrice", ignoreCase = true) || type.contains("item", ignoreCase = true) -> {
                    if (amountPaise != null) itemSubtotalPaise = amountPaise
                }
                type.equals("grandTotal", ignoreCase = true) || type.equals("totalPayable", ignoreCase = true) -> {
                    if (amountPaise != null) netPayablePaise = amountPaise
                }
                type.contains("delivery", ignoreCase = true) && !type.contains("threshold", ignoreCase = true) -> {
                    if (amountPaise != null) deliveryPaise = amountPaise
                }
                type.contains("handling", ignoreCase = true) -> {
                    if (amountPaise != null) handlingPaise = amountPaise
                }
                type.contains("threshold", ignoreCase = true) -> {
                    if (amountPaise != null) freeDeliveryThresholdPaise = amountPaise
                }
            }
        }

        val lineItems = desiredItems.map { desired ->
            CartLineItem(
                catalogId = desired.catalogId,
                title = desired.title,
                quantity = desired.quantity,
                unitPricePaise = desired.unitPricePaise,
                mrpPaise = desired.mrpPaise,
                matchType = MatchType.EXACT,
            )
        }
        val subtotal = itemSubtotalPaise ?: desiredItems.sumOf { it.unitPricePaise * it.quantity }
        val mrpTotal = desiredItems.sumOf { it.mrpPaise * it.quantity }
        val netPayable = netPayablePaise ?: (subtotal + deliveryPaise + handlingPaise)
        val threshold = freeDeliveryThresholdPaise ?: httpClient.currentConfig.feeSlabs.freeDeliveryThresholdPaise
        val amountToFree = (threshold - subtotal).coerceAtLeast(0L)

        val config = httpClient.currentConfig
        return CartQuote(
            platformId = platformId,
            status = QuoteStatus.READY,
            quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
            lineItems = lineItems,
            itemSubtotalPaise = subtotal,
            mrpTotalPaise = mrpTotal,
            missingItemsCount = 0,
            fees = CartFees(
                deliveryPaise = deliveryPaise,
                handlingPaise = handlingPaise,
            ),
            freeDeliveryThresholdPaise = threshold,
            amountToFreeDeliveryPaise = amountToFree,
            netPayablePaise = netPayable,
            etaMinutes = context.etaMinutes,
            checkout = CartCheckoutInfo(
                inAppWebviewReady = true,
                appHandoffSupport = config.capabilities.appHandoffSupport,
                appHandoffNote = config.capabilities.appHandoffNote,
            ),
        )
    }

    private fun readHeaders(): Map<String, String> = mapOf(
        "Accept" to "application/json",
        "Accept-Language" to "en-IN,en;q=0.9",
        "Referer" to "$ORIGIN/tez/browse",
        "Return-to-url" to "/tez/browse",
        "User-Agent" to IOS_SAFARI_UA,
    )

    private fun writeHeaders(csrfToken: String): Map<String, String> = readHeaders() + mapOf(
        "Origin" to ORIGIN,
        "Content-Type" to "application/json",
        "anti-csrftoken-a2z" to csrfToken,
    )

    private fun brandIdKnob(): String =
        httpClient.currentConfig.knobs["brandId"]?.value?.asStringOrNull()
            ?.takeIf { BRAND_ID_REGEX.matches(it) }
            ?: DEFAULT_BRAND_ID

    private fun knobInt(name: String, default: Int): Int =
        httpClient.currentConfig.knobs[name]?.value?.asIntOrNull() ?: default

    private fun knobLong(name: String, default: Long): Long =
        httpClient.currentConfig.knobs[name]?.value?.asLongOrNull() ?: default

    private fun parseJsonObject(raw: String): JsonObject =
        runCatching { json.parseToJsonElement(raw).jsonObject }.getOrDefault(buildJsonObject {})

    private fun parseCookies(header: String?): Map<String, String> {
        if (header.isNullOrBlank()) return emptyMap()
        return header.split(";")
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
            }
            .toMap()
    }

    private fun rupeesToPaise(rupees: Double?): Long? =
        rupees?.let { (it * 100.0).roundToLong() }

    private fun JsonElement.asObjectOrNull(): JsonObject? = this as? JsonObject
    private fun JsonElement.asArrayOrNull(): JsonArray? = this as? JsonArray
    private fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.asIntOrNull(): Int? = (this as? JsonPrimitive)?.intOrNull
    private fun JsonElement.asLongOrNull(): Long? = (this as? JsonPrimitive)?.longOrNull
    private fun JsonElement.asDoubleOrNull(): Double? = (this as? JsonPrimitive)?.doubleOrNull
    private fun JsonElement.asBooleanOrNull(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull

    companion object {
        private const val ORIGIN = "https://www.amazon.in"
        private const val DEFAULT_CHECKOUT_URL = "https://www.amazon.in/tez/browse"
        private const val GUIDED_ADDRESS_URL = "https://www.amazon.in/a/addresses"
        private const val AUTH_COOKIE_NAME = "at-acbin"
        private const val DEFAULT_BRAND_ID = "qqfsWw9RkO"
        private const val DEFAULT_SEARCH_PAGES = 3
        private const val DEFAULT_SEARCH_RESULT_LIMIT = 40
        private const val DEFAULT_MUTATION_DELAY_MS = 350L

        private val BRAND_ID_REGEX = Regex("^[A-Za-z0-9]{4,32}$")
        private const val IOS_SAFARI_UA =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
    }
}
