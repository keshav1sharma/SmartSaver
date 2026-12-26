package com.smartsaver.core.connectors

import com.smartsaver.core.http.CookieBridge
import com.smartsaver.core.http.ProviderHttpClient
import com.smartsaver.core.http.ProviderHttpException
import com.smartsaver.core.http.ProviderHttpResponse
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
import io.ktor.http.HttpMethod
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToLong

class JioMartConnector(
    private val httpClient: ProviderHttpClient,
    private val sessionGate: ProviderSessionGate,
    private val cookieBridge: CookieBridge,
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    },
) : StoreConnector {

    override val platformId: PlatformId = PlatformId.JIOMART

    @Serializable
    private data class MirroredMutation(
        val itemId: String,
        val itemSize: String,
        val sellerId: String,
        val slug: String,
        val articleId: String,
        val previousQuantity: Int,
        val newQuantity: Int,
    )

    override suspend fun checkServiceabilityAndEta(pin: DeliveryPin): StoreContext {
        return sessionGate.execute(platformId, activeWarmMode(), ORIGIN) {
            val response = httpClient.get(
                url = "$ORIGIN/api/service/application/logistics/v1.0/delivery-promise",
                headers = defaultHeaders() + locationHeaders(pin),
            )
            parseDeliveryPromise(response.body, pin)
        }
    }

    override suspend fun search(
        query: String,
        context: StoreContext,
        pin: DeliveryPin,
    ): List<StoreOffer> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val resolvedStoreId = if (context.darkStoreId.isNullOrBlank()) {
            try {
                checkServiceabilityAndEta(pin).darkStoreId
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        } else {
            context.darkStoreId
        }
        if (resolvedStoreId.isNullOrBlank()) return emptyList()

        return sessionGate.execute(platformId, activeWarmMode(), ORIGIN) {
            val pageSize = knobInt("searchPageSize", DEFAULT_SEARCH_PAGE_SIZE).coerceIn(1, 100)
            val filterParam = "journey:quickcommerce:::store_ids:$resolvedStoreId".encodeURLParameter()
            val url = "$ORIGIN/ext/vertex/application/api/v1.0/products" +
                "?f=$filterParam&page_id=*&page_size=$pageSize&q=${trimmed.encodeURLParameter()}"

            val response = httpClient.get(
                url = url,
                headers = defaultHeaders() + locationHeaders(pin),
            )
            parseSearchOffers(response.body)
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
        val response = executeWithSessionRefresh {
            httpClient.get(
                url = "$ORIGIN/api/service/application/cart/v1.0/detail?b=true&i=true&area_code=${pin.pincode}",
                headers = defaultHeaders() + locationHeaders(pin),
            )
        }
        return parseExistingCart(response.body)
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
                errorMessage = "Refusing to sync or clear JioMart cart with empty items",
            )
        }
        sessionGate.ensureWarmed(platformId, activeWarmMode(), ORIGIN)

        val existingItems = readExistingCart(context, pin)
        val existingByItemId = existingItems.associateBy { it.catalogId }
        val desiredByItemId = linkedMapOf<String, Pair<DesiredCartItem, ProviderCartHandle.JioMart>>()
        for (item in items) {
            val handle = item.cartHandle as? ProviderCartHandle.JioMart
                ?: throw IllegalArgumentException("Expected JioMart cart handle for ${item.catalogId}")
            val prev = desiredByItemId[handle.itemId]
            if (prev == null) {
                desiredByItemId[handle.itemId] = item to handle
            } else {
                desiredByItemId[handle.itemId] = prev.first.copy(quantity = prev.first.quantity + item.quantity) to handle
            }
        }

        val retryDelayMs = knobLong("cartRetryDelayMs", DEFAULT_RETRY_DELAY_MS).coerceIn(0L, 5_000L)
        val mutations = mutableListOf<MirroredMutation>()
        val syncedQtyByItemId = mutableMapOf<String, Int>()
        var didMutate = false

        if (policy == PreExistingCartPolicy.REPLACED) {
            for (existing in existingItems) {
                if (existing.catalogId !in desiredByItemId && existing.quantity > 0) {
                    val handle = existing.cartHandle as? ProviderCartHandle.JioMart ?: continue
                    if (didMutate && retryDelayMs > 0L) delayFn(retryDelayMs)
                    updateOrRemoveCartItem(
                        operation = "remove_item",
                        handle = handle,
                        quantity = 0,
                        pin = pin,
                    )
                    mutations.add(
                        MirroredMutation(
                            itemId = handle.itemId,
                            itemSize = handle.itemSize,
                            sellerId = handle.sellerId,
                            slug = handle.slug,
                            articleId = handle.articleId,
                            previousQuantity = existing.quantity,
                            newQuantity = 0,
                        ),
                    )
                    didMutate = true
                }
            }
        }

        for ((itemId, entry) in desiredByItemId) {
            val (desired, handle) = entry
            val currentQty = existingByItemId[itemId]?.quantity ?: 0
            val targetQty = when (policy) {
                PreExistingCartPolicy.MERGED -> currentQty + desired.quantity
                else -> desired.quantity
            }
            if (targetQty == currentQty) {
                syncedQtyByItemId[itemId] = currentQty
                continue
            }

            if (didMutate && retryDelayMs > 0L) delayFn(retryDelayMs)
            val finalQty = if (currentQty == 0) {
                addWithOverLimitStepDown(handle, targetQty, pin, retryDelayMs)
            } else if (targetQty <= 0) {
                updateOrRemoveCartItem("remove_item", handle, 0, pin)
                0
            } else {
                updateOrRemoveCartItem("update_item", handle, targetQty, pin)
                targetQty
            }
            syncedQtyByItemId[itemId] = finalQty
            mutations.add(
                MirroredMutation(
                    itemId = handle.itemId,
                    itemSize = handle.itemSize,
                    sellerId = handle.sellerId,
                    slug = handle.slug,
                    articleId = handle.articleId,
                    previousQuantity = currentQty,
                    newQuantity = finalQty,
                ),
            )
            didMutate = true
        }

        val cartResp = executeWithSessionRefresh {
            httpClient.get(
                url = "$ORIGIN/api/service/application/cart/v1.0/detail?b=true&i=true&area_code=${pin.pincode}",
                headers = defaultHeaders() + locationHeaders(pin),
            )
        }
        val quote = parseCartQuote(cartResp, items, syncedQtyByItemId, context)
        val updatedLedger = ShadowCartLedger(
            basketId = ledger?.basketId ?: "jiomart-${context.addressId}",
            platformId = platformId,
            preExistingCartPolicy = policy,
            preExistingItemsSnapshot = ledger?.preExistingItemsSnapshot ?: json.encodeToString(existingItems),
            mirroredMutations = json.encodeToString(mutations),
            state = ShadowCartState.SYNCED,
        )

        return CheckoutSyncResult(
            synced = quote != null,
            quote = quote,
            existingCartItems = existingItems,
            appliedPolicy = policy,
            updatedLedger = updatedLedger,
            errorMessage = if (quote == null) "Failed to parse JioMart cart bill" else null,
        )
    }

    override suspend fun revertShadowCart(
        ledger: ShadowCartLedger,
        context: StoreContext,
        pin: DeliveryPin,
    ): Boolean {
        val raw = ledger.mirroredMutations ?: return true
        val mutations = runCatching { json.decodeFromString<List<MirroredMutation>>(raw) }.getOrNull()
            ?: return false
        if (mutations.isEmpty()) return true

        val retryDelayMs = knobLong("cartRetryDelayMs", DEFAULT_RETRY_DELAY_MS).coerceIn(0L, 5_000L)
        for ((idx, mutation) in mutations.reversed().withIndex()) {
            if (idx > 0 && retryDelayMs > 0L) delayFn(retryDelayMs)
            val handle = ProviderCartHandle.JioMart(
                itemId = mutation.itemId,
                itemSize = mutation.itemSize,
                sellerId = mutation.sellerId,
                slug = mutation.slug,
                articleId = mutation.articleId,
            )
            if (mutation.previousQuantity <= 0) {
                updateOrRemoveCartItem("remove_item", handle, 0, pin)
            } else if (mutation.newQuantity <= 0) {
                addWithOverLimitStepDown(handle, mutation.previousQuantity, pin, retryDelayMs)
            } else {
                updateOrRemoveCartItem("update_item", handle, mutation.previousQuantity, pin)
            }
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
            "f.session=; Max-Age=0; Path=/; Secure",
            "R.session=; Max-Age=0; Path=/; Secure",
        )
        cookieBridge.persistSetCookies(ORIGIN, expiredCookies)
        httpClient.incrementSessionGeneration()
        sessionGate.markEvicted(platformId)
    }

    private fun activeWarmMode(): WarmMode =
        httpClient.currentConfig.capabilities.warmMode.takeIf { it != WarmMode.NONE }
            ?: WarmMode.NATIVE_HTTP_SEED

    private suspend fun executeWithSessionRefresh(
        block: suspend () -> ProviderHttpResponse,
    ): ProviderHttpResponse {
        return try {
            block()
        } catch (e: ProviderHttpException.SessionExpired) {
            val refreshed = refreshSessionIfPossible()
            if (!refreshed) throw e
            block()
        }
    }

    private suspend fun refreshSessionIfPossible(): Boolean {
        val cookies = parseCookies(cookieBridge.getCookieHeader(ORIGIN))
        if (cookies[REFRESH_COOKIE_NAME].isNullOrBlank()) {
            return false
        }
        return runCatching {
            val resp = httpClient.post(
                url = "$ORIGIN/api/service/application/user/authentication/v1.0/token/refresh",
                body = "{}",
                headers = defaultHeaders() + ("Content-Type" to "application/json"),
            )
            resp.statusCode in 200..299
        }.getOrDefault(false)
    }

    private suspend fun addWithOverLimitStepDown(
        handle: ProviderCartHandle.JioMart,
        desiredQty: Int,
        pin: DeliveryPin,
        retryDelayMs: Long,
    ): Int {
        val maxAttempts = knobInt("cartMaxAttempts", DEFAULT_CART_MAX_ATTEMPTS).coerceIn(1, 5)
        var attemptQty = desiredQty.coerceAtLeast(1)

        for (attempt in 0 until maxAttempts) {
            if (attempt > 0 && retryDelayMs > 0L) delayFn(retryDelayMs)
            val body = buildJsonObject {
                put(
                    "items",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("item_id", handle.itemId.toLongOrNull() ?: 0L)
                                put("item_size", handle.itemSize.ifBlank { "OS" })
                                put("quantity", attemptQty)
                                put("seller_id", handle.sellerId.toLongOrNull() ?: 1L)
                                put(
                                    "meta",
                                    buildJsonObject {
                                        put("vertical_code", "")
                                        put("compute_delivery_fee", true)
                                    },
                                )
                            },
                        )
                    },
                )
            }.toString()

            val response = executeWithSessionRefresh {
                httpClient.post(
                    url = "$ORIGIN/api/service/application/cart/v1.0/detail?b=true&i=true",
                    body = body,
                    headers = defaultHeaders() + locationHeaders(pin) + ("Content-Type" to "application/json"),
                )
            }

            if (!response.body.contains("OverLimit", ignoreCase = true)) {
                return attemptQty
            }

            val parsedMax = parseOverLimitMaxQty(response.body)
            val nextQty = if (parsedMax != null && parsedMax in 1 until attemptQty) {
                parsedMax
            } else {
                attemptQty - 1
            }
            if (nextQty <= 0) return 0
            attemptQty = nextQty
        }
        return 0
    }

    private suspend fun updateOrRemoveCartItem(
        operation: String,
        handle: ProviderCartHandle.JioMart,
        quantity: Int,
        pin: DeliveryPin,
    ) {
        val body = buildJsonObject {
            put("operation", operation)
            put(
                "items",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("article_id", handle.articleId)
                            put("item_id", handle.itemId.toLongOrNull() ?: 0L)
                            put("identifiers", buildJsonObject { put("identifier", "") })
                            put("item_size", handle.itemSize.ifBlank { "OS" })
                            put("quantity", quantity)
                            put("seller_id", handle.sellerId.toLongOrNull() ?: 1L)
                            put("item_index", 0)
                            put(
                                "meta",
                                buildJsonObject {
                                    put("vertical_code", "GROCERIES")
                                    put("compute_delivery_fee", true)
                                },
                            )
                        },
                    )
                },
            )
        }.toString()

        executeWithSessionRefresh {
            httpClient.execute(
                method = HttpMethod.Put,
                url = "$ORIGIN/api/service/application/cart/v1.0/detail?b=true&i=true",
                body = body,
                headers = defaultHeaders() + locationHeaders(pin) + ("Content-Type" to "application/json"),
            )
        }
    }

    private fun parseDeliveryPromise(rawBody: String, pin: DeliveryPin): StoreContext {
        val root = parseJsonObject(rawBody)
        val journeyPromise = root["journey_wise_promise"]?.asArrayOrNull()
            ?.mapNotNull { it.asObjectOrNull() }
            ?.firstOrNull { it["journey"]?.asStringOrNull() == "quickcommerce" }
            ?: root["journey_wise_promise"]?.asArrayOrNull()?.firstOrNull()?.asObjectOrNull()

        val promise = journeyPromise?.get("delivery_promise")?.asObjectOrNull()
            ?: root["delivery_promise"]?.asObjectOrNull()
            ?: root

        val storeId = promise["code"]?.asStringOrNull()
            ?: promise["store_id"]?.asStringOrNull()
        val isOpen = promise["open"]?.asBooleanOrNull() ?: true
        val isAccepting = promise["is_accepting_order"]?.asBooleanOrNull() ?: true
        val isServiceable = isOpen && isAccepting && !storeId.isNullOrBlank()

        val timings = promise["timings"]?.asObjectOrNull()
        val etaMinutes = timings?.get("eta_minutes")?.asIntOrNull()
            ?: timings?.get("eta")?.asIntOrNull()
            ?: promise["eta_minutes"]?.asIntOrNull()

        val mbvRupees = root["meta"]?.asObjectOrNull()
            ?.get("mbv_config")?.asObjectOrNull()
            ?.get("minBasketValue")?.asDoubleOrNull()
        val minOrderPaise = rupeesToPaise(mbvRupees) ?: httpClient.currentConfig.feeSlabs.minOrderPaise

        return StoreContext(
            platformId = platformId,
            addressId = pin.addressId,
            darkStoreId = storeId,
            isServiceable = isServiceable,
            etaMinutes = etaMinutes,
            minOrderPaise = minOrderPaise,
        )
    }

    private fun parseSearchOffers(rawBody: String): List<StoreOffer> {
        val root = parseJsonObject(rawBody)
        val items = root["items"]?.asArrayOrNull().orEmpty()
        val offers = mutableListOf<StoreOffer>()

        for (el in items) {
            val obj = el.asObjectOrNull() ?: continue
            val uid = obj["uid"]?.asStringOrNull() ?: obj["id"]?.asStringOrNull() ?: continue
            val title = obj["name"]?.asStringOrNull() ?: continue
            val brand = obj["brand"]?.asObjectOrNull()?.get("name")?.asStringOrNull()
                ?: obj["brand"]?.asStringOrNull()
            val slug = obj["slug"]?.asStringOrNull() ?: uid
            val sellerId = obj["seller_id"]?.asStringOrNull() ?: "1"
            val articleId = obj["article_id"]?.asStringOrNull() ?: ""
            val itemSize = obj["sizes"]?.asArrayOrNull()?.firstOrNull()?.asObjectOrNull()?.get("value")?.asStringOrNull()
                ?: obj["sizes"]?.asArrayOrNull()?.firstOrNull()?.asStringOrNull()
                ?: "OS"
            val packText = obj["attributes"]?.asObjectOrNull()?.get("pack_size")?.asStringOrNull()
                ?: itemSize

            val pricePaise = obj["pricePaise"]?.asLongOrNull()
                ?: rupeesToPaise(
                    obj["effective"]?.asDoubleOrNull()
                        ?: obj["price"]?.asObjectOrNull()?.get("effective")?.asObjectOrNull()?.get("min")?.asDoubleOrNull(),
                )
                ?: continue
            val mrpPaise = obj["mrpPaise"]?.asLongOrNull()
                ?: rupeesToPaise(
                    obj["marked"]?.asDoubleOrNull()
                        ?: obj["price"]?.asObjectOrNull()?.get("marked")?.asObjectOrNull()?.get("max")?.asDoubleOrNull(),
                )
                ?: pricePaise

            val inStock = obj["sellable"]?.asBooleanOrNull() ?: true
            val imageUrl = obj["medias"]?.asArrayOrNull()?.firstOrNull()?.asObjectOrNull()?.get("url")?.asStringOrNull()

            offers.add(
                StoreOffer(
                    platformId = platformId,
                    catalogId = uid,
                    title = title,
                    brand = brand,
                    packText = packText,
                    pricePaise = pricePaise,
                    mrpPaise = mrpPaise,
                    inStock = inStock,
                    imageUrl = imageUrl,
                    cartHandle = ProviderCartHandle.JioMart(
                        itemId = uid,
                        itemSize = itemSize,
                        sellerId = sellerId,
                        slug = slug,
                        articleId = articleId,
                    ),
                ),
            )
        }
        return offers
    }

    private fun parseExistingCart(rawBody: String): List<PreExistingCartItem> {
        val root = parseJsonObject(rawBody)
        val items = root["items"]?.asArrayOrNull().orEmpty()
        return items.mapNotNull { el ->
            val obj = el.asObjectOrNull() ?: return@mapNotNull null
            val product = obj["product"]?.asObjectOrNull()
            val itemId = product?.get("uid")?.asStringOrNull()
                ?: obj["item_id"]?.asStringOrNull()
                ?: return@mapNotNull null
            val title = product?.get("name")?.asStringOrNull() ?: itemId
            val qty = obj["quantity"]?.asIntOrNull() ?: 0
            if (qty <= 0) return@mapNotNull null

            val itemSize = obj["size"]?.asStringOrNull() ?: obj["item_size"]?.asStringOrNull() ?: "OS"
            val sellerId = obj["seller_id"]?.asStringOrNull() ?: "1"
            val slug = product?.get("slug")?.asStringOrNull() ?: obj["slug"]?.asStringOrNull() ?: itemId
            val articleId = obj["article_id"]?.asStringOrNull() ?: ""

            PreExistingCartItem(
                catalogId = itemId,
                title = title,
                quantity = qty,
                cartHandle = ProviderCartHandle.JioMart(
                    itemId = itemId,
                    itemSize = itemSize,
                    sellerId = sellerId,
                    slug = slug,
                    articleId = articleId,
                ),
            )
        }
    }

    private fun parseCartQuote(
        response: ProviderHttpResponse,
        desiredItems: List<DesiredCartItem>,
        syncedQtyByItemId: Map<String, Int>,
        context: StoreContext,
    ): CartQuote? {
        if (response.statusCode !in 200..299) return null
        val root = parseJsonObject(response.body)
        if (root.isEmpty()) return null

        val breakup = root["breakup_values"]?.asObjectOrNull() ?: return null
        val rawBreakup = breakup["raw"]?.asObjectOrNull()
        val displayBreakup = breakup["display"]?.asArrayOrNull().orEmpty()
        if (rawBreakup == null && displayBreakup.isEmpty()) return null

        var subtotalPaise = rawBreakup?.get("subtotal")?.asDoubleOrNull()?.let { rupeesToPaise(it) }
        var deliveryPaise = rawBreakup?.get("delivery_charge")?.asDoubleOrNull()?.let { rupeesToPaise(it) } ?: 0L
        var netPayablePaise = rawBreakup?.get("total")?.asDoubleOrNull()?.let { rupeesToPaise(it) }

        for (el in displayBreakup) {
            val obj = el.asObjectOrNull() ?: continue
            val key = obj["key"]?.asStringOrNull() ?: obj["display"]?.asStringOrNull() ?: continue
            val valuePaise = obj["value"]?.asDoubleOrNull()?.let { rupeesToPaise(it) } ?: continue
            when {
                key.equals("subtotal", ignoreCase = true) -> if (subtotalPaise == null) subtotalPaise = valuePaise
                key.contains("delivery", ignoreCase = true) -> deliveryPaise = valuePaise
                key.equals("total", ignoreCase = true) -> if (netPayablePaise == null) netPayablePaise = valuePaise
            }
        }

        val lineItems = desiredItems.map { desired ->
            val handle = desired.cartHandle as? ProviderCartHandle.JioMart
            val actualQty = handle?.let { syncedQtyByItemId[it.itemId] } ?: desired.quantity
            CartLineItem(
                catalogId = desired.catalogId,
                title = desired.title,
                quantity = actualQty,
                unitPricePaise = desired.unitPricePaise,
                mrpPaise = desired.mrpPaise,
                matchType = if (actualQty <= 0) MatchType.OOS else MatchType.EXACT,
            )
        }
        val missingCount = lineItems.count { it.quantity <= 0 }
        val effectiveSubtotal = subtotalPaise ?: lineItems.sumOf { it.unitPricePaise * it.quantity }
        val mrpTotal = lineItems.sumOf { it.mrpPaise * it.quantity }
        val effectiveTotal = netPayablePaise ?: (effectiveSubtotal + deliveryPaise)
        val threshold = httpClient.currentConfig.feeSlabs.freeDeliveryThresholdPaise
        val amountToFree = (threshold - effectiveSubtotal).coerceAtLeast(0L)

        val config = httpClient.currentConfig
        return CartQuote(
            platformId = platformId,
            status = if (missingCount > 0) QuoteStatus.PARTIAL_OOS else QuoteStatus.READY,
            quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
            lineItems = lineItems,
            itemSubtotalPaise = effectiveSubtotal,
            mrpTotalPaise = mrpTotal,
            missingItemsCount = missingCount,
            fees = CartFees(deliveryPaise = deliveryPaise),
            freeDeliveryThresholdPaise = threshold,
            amountToFreeDeliveryPaise = amountToFree,
            netPayablePaise = effectiveTotal,
            etaMinutes = context.etaMinutes,
            checkout = CartCheckoutInfo(
                inAppWebviewReady = true,
                appHandoffSupport = config.capabilities.appHandoffSupport,
                appHandoffNote = config.capabilities.appHandoffNote,
            ),
        )
    }

    private fun parseOverLimitMaxQty(rawBody: String): Int? {
        val root = parseJsonObject(rawBody)
        val fromField = root["max_qty"]?.asIntOrNull()
            ?: root["maxQuantity"]?.asIntOrNull()
            ?: root["data"]?.asObjectOrNull()?.get("max_qty")?.asIntOrNull()
        if (fromField != null && fromField > 0) return fromField

        val match = OVER_LIMIT_MAX_REGEX.find(rawBody)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun defaultHeaders(): Map<String, String> = mapOf(
        "Accept" to "application/json, text/javascript, */*; q=0.01",
        "Referer" to "$ORIGIN/?tab=groceries",
        "User-Agent" to SAMSUNG_BROWSER_UA,
    )

    private fun locationHeaders(pin: DeliveryPin): Map<String, String> {
        val geoJson = buildJsonObject {
            put("latitude", pin.lat.toString())
            put("longitude", pin.lng.toString())
        }.toString()
        val detailJson = buildJsonObject {
            put("country", "INDIA")
            put("country_iso_code", "IN")
            put("city", pin.city)
            put("pincode", pin.pincode)
            put("state", "")
        }.toString()
        return mapOf(
            "x-geolocation" to geoJson,
            "x-location-detail" to detailJson,
        )
    }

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
        private const val ORIGIN = "https://www.jiomart.com"
        private const val DEFAULT_CHECKOUT_URL = "https://www.jiomart.com/checkout/cart"
        private const val REFRESH_COOKIE_NAME = "R.session"
        private const val DEFAULT_SEARCH_PAGE_SIZE = 40
        private const val DEFAULT_CART_MAX_ATTEMPTS = 3
        private const val DEFAULT_RETRY_DELAY_MS = 500L

        private val OVER_LIMIT_MAX_REGEX = Regex("""max(?:_qty|Quantity)?\s*[:=]\s*(\d+)""", RegexOption.IGNORE_CASE)
        private const val SAMSUNG_BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 14; SM-S918B) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/25.0 Chrome/121.0.0.0 Mobile Safari/537.36"
    }
}
