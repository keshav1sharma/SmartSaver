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
import com.smartsaver.core.model.ShadowCartState
import com.smartsaver.core.model.WarmMode
import com.smartsaver.core.session.ProviderSessionGate
import io.ktor.http.HttpMethod
import io.ktor.http.encodeURLParameter
import io.ktor.util.encodeBase64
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.round

class BigBasketConnector(
    private val httpClient: ProviderHttpClient,
    private val sessionGate: ProviderSessionGate,
    private val cookieBridge: CookieBridge,
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
    private val challengeRecovery: ChallengeRecovery? = null,
    private val userAgent: String? = null,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    },
) : StoreConnector {

    override val platformId: PlatformId = PlatformId.BBNOW

    @Serializable
    private data class MirroredMutation(
        val prodId: String,
        val delta: Int,
    )

    override suspend fun checkServiceabilityAndEta(pin: DeliveryPin): StoreContext {
        injectGuestLatLngCookie(pin)
        return sessionGate.execute(platformId, activeWarmMode(), ORIGIN) {
            val svcUrl = "$ORIGIN/ui-svc/v1/serviceable/?lat=${pin.lat}&lng=${pin.lng}&send_all_serviceability=true"
            val hdrUrl = "$ORIGIN/ui-svc/v2/header/?send_door_info=true&send_address_set_by_user=true"
            val webSvc = sessionGate.fetchInPage(platformId, ORIGIN, svcUrl, "GET", defaultHeaders())
            val serviceableBody = if (webSvc != null && webSvc.statusCode == 200) {
                webSvc.body
            } else {
                httpClient.get(url = svcUrl, headers = defaultHeaders()).body
            }
            val webHdr = sessionGate.fetchInPage(platformId, ORIGIN, hdrUrl, "GET", defaultHeaders())
            val headerBody = if (webHdr != null && webHdr.statusCode == 200) {
                challengeRecovery?.reset(platformId)
                webHdr.body
            } else if (webHdr != null) {
                ""
            } else {
                try {
                    httpClient.get(url = hdrUrl, headers = defaultHeaders()).body
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: ProviderHttpException.ChallengeRequired) {
                    challengeRecovery?.reset(platformId)
                    ""
                } catch (_: Throwable) {
                    ""
                }
            }
            parseServiceability(serviceableBody, headerBody, pin)
        }
    }

    override suspend fun search(
        query: String,
        context: StoreContext,
        pin: DeliveryPin,
    ): List<StoreOffer> {
        injectGuestLatLngCookie(pin)
        return sessionGate.execute(platformId, activeWarmMode(), ORIGIN) {
            val headers = defaultHeaders() + mapOf(
                "osmos-enabled" to "true",
                "Alt-Used" to "www.bigbasket.com",
            )
            val maxPages = knobInt("searchPages", default = 1).coerceIn(1, 5)
            val offers = mutableListOf<StoreOffer>()

            for (page in 1..maxPages) {
                val url = "$ORIGIN/listing-svc/v2/products?type=ps&slug=${query.encodeURLParameter()}&page=$page"
                val webFirst = sessionGate.fetchInPage(
                    platformId = platformId,
                    origin = ORIGIN,
                    url = url,
                    method = "GET",
                    headers = headers,
                )
                val responseBody = if (webFirst != null && webFirst.statusCode == 200) {
                    challengeRecovery?.reset(platformId)
                    webFirst.body
                } else {
                    httpClient.get(url = url, headers = headers).body
                }
                val parsed = parseSearchOffers(responseBody)
                offers.addAll(parsed.offers)
                if (!parsed.hasMorePages || parsed.offers.isEmpty()) {
                    break
                }
            }
            offers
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
        val response = httpClient.get(
            url = "$ORIGIN/mapi/v4.2.0/cart/summary/?referrer=home",
            headers = defaultHeaders(),
        )
        val fromSummary = if (response.statusCode in 200..299) {
            parseExistingCart(response.body)
        } else {
            emptyList()
        }
        if (fromSummary.isNotEmpty()) return fromSummary

        // Fallback: some BigBasket sessions/versions only populate items in basket/detail.
        val basketHeaders = mutatingHeaders() + mapOf(
            "Referer" to BASKET_URL,
            "common-client-static-version" to "101",
            "Alt-Used" to "www.bigbasket.com",
        )
        val basketResp = runCatching {
            httpClient.post(
                url = "$ORIGIN/order/v3/basket/detail",
                body = """{"is_split_order_supported":true,"offer_communication":true,"optional_charges_applied":{}}""",
                headers = basketHeaders,
            )
        }.getOrNull() ?: return emptyList()
        if (basketResp.statusCode !in 200..299) return emptyList()
        return parseExistingCart(basketResp.body)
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
                errorMessage = "Refusing to sync or clear BigBasket cart with empty items",
            )
        }
        sessionGate.ensureWarmed(platformId, activeWarmMode(), ORIGIN)

        syncSignedInAddressIfNeeded(pin)
        val existingItems = readExistingCart(context, pin)

        val existingQtyByProdId = existingItems.associate { it.catalogId to it.quantity }.toMutableMap()
        val desiredQtyByProdId = linkedMapOf<String, Int>()
        for (item in items) {
            val prodId = (item.cartHandle as? ProviderCartHandle.Simple)?.productId ?: item.catalogId
            desiredQtyByProdId[prodId] = (desiredQtyByProdId[prodId] ?: 0) + item.quantity
        }

        val delayMs = knobLong("cartMutationDelayMs", default = DEFAULT_MUTATION_DELAY_MS).coerceIn(0L, 5_000L)
        val mutations = mutableListOf<MirroredMutation>()
        var didMutate = false

        if (policy == PreExistingCartPolicy.REPLACED) {
            for (existing in existingItems) {
                if (existing.catalogId !in desiredQtyByProdId && existing.quantity > 0) {
                    if (didMutate && delayMs > 0L) delayFn(delayMs)
                    val decr = decrementItem(existing.catalogId, existing.quantity, delayMs)
                    if (decr > 0) {
                        mutations.add(MirroredMutation(existing.catalogId, -decr))
                    }
                    existingQtyByProdId[existing.catalogId] = (existing.quantity - decr).coerceAtLeast(0)
                    didMutate = true
                }
            }
        }

        val cappedQtyByProdId = mutableMapOf<String, Int>()
        for ((prodId, targetQty) in desiredQtyByProdId) {
            val currentQty = existingQtyByProdId[prodId] ?: 0
            val delta = when (policy) {
                PreExistingCartPolicy.MERGED -> targetQty
                else -> targetQty - currentQty
            }
            if (delta > 0) {
                if (didMutate && delayMs > 0L) delayFn(delayMs)
                val added = incrementWithQtyCapStepDown(
                    prodId = prodId,
                    desiredDelta = delta,
                    isFirstAtb = currentQty == 0,
                    delayMs = delayMs,
                )
                if (added > 0) {
                    mutations.add(MirroredMutation(prodId, added))
                }
                cappedQtyByProdId[prodId] = currentQty + added
                didMutate = true
            } else if (delta < 0) {
                if (didMutate && delayMs > 0L) delayFn(delayMs)
                val removed = decrementItem(prodId, -delta, delayMs)
                if (removed > 0) {
                    mutations.add(MirroredMutation(prodId, -removed))
                }
                cappedQtyByProdId[prodId] = (currentQty - removed).coerceAtLeast(0)
                didMutate = true
            } else {
                cappedQtyByProdId[prodId] = currentQty
            }
        }

        val quote = fetchCheckoutOrderSummary(items, cappedQtyByProdId, context)
        val updatedLedger = ShadowCartLedger(
            basketId = ledger?.basketId ?: "bbnow-${context.addressId}",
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
            errorMessage = if (quote == null) "Failed to extract BigBasket checkout summary" else null,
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

        val delayMs = knobLong("cartMutationDelayMs", default = DEFAULT_MUTATION_DELAY_MS).coerceIn(0L, 5_000L)
        for ((idx, mutation) in mutations.reversed().withIndex()) {
            if (idx > 0 && delayMs > 0L) delayFn(delayMs)
            if (mutation.delta > 0) {
                decrementItem(mutation.prodId, mutation.delta, delayMs)
            } else if (mutation.delta < 0) {
                incrementWithQtyCapStepDown(
                    prodId = mutation.prodId,
                    desiredDelta = -mutation.delta,
                    isFirstAtb = false,
                    delayMs = delayMs,
                )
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
            checkoutUrl = config.deepLinks.fallbackWebUrl ?: BASKET_URL,
            appHandoffSupport = config.capabilities.appHandoffSupport,
            appHandoffNote = config.capabilities.appHandoffNote,
        )
    }

    private fun activeWarmMode(): WarmMode =
        httpClient.currentConfig.capabilities.warmMode.takeIf { it != WarmMode.NONE }
            ?: WarmMode.HIDDEN_WEBVIEW

    override suspend fun signOut() {
        val expiredCookies = listOf(
            "_bb_lat_long=; Max-Age=0; Path=/; Secure",
            "BBAUTHTOKEN=; Max-Age=0; Path=/; Secure",
            "csurftoken=; Max-Age=0; Path=/; Secure",
            "_bb_cid=; Max-Age=0; Path=/; Secure",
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
            is ProviderCartHandle.Simple -> cartHandle.productId
            else -> catalogId
        }.trim()
        if (productId.isEmpty()) return null
        val url = "$ORIGIN/pd/$productId/"
        val resp = httpClient.get(url, headers = defaultHeaders() + ("Accept" to "text/html,*/*"))
        if (resp.statusCode != 200) return null
        parseBigBasketProductHtml(resp.body)
    }.getOrNull()

    private fun parseBigBasketProductHtml(html: String): StoreProductDetails? {
        val nextMatch = Regex("""<script[^>]+id="__NEXT_DATA__"[^>]*>(.*?)</script>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(html)?.groupValues?.getOrNull(1)
            ?: return null
        val root = runCatching { json.parseToJsonElement(nextMatch).jsonObject }.getOrNull() ?: return null
        val product = root["props"]?.asObjectOrNull()
            ?.get("pageProps")?.asObjectOrNull()
            ?.get("productDetails")?.asObjectOrNull()
            ?.get("children")?.asArrayOrNull()?.firstOrNull()?.asObjectOrNull()
            ?: root["props"]?.asObjectOrNull()
                ?.get("pageProps")?.asObjectOrNull()
                ?.get("product")?.asObjectOrNull()
            ?: return null

        val images = linkedSetOf<String>()
        product["images"]?.asArrayOrNull()?.forEach { el ->
            val obj = el.asObjectOrNull() ?: return@forEach
            val best = obj["l"]?.asStringOrNull() ?: obj["m"]?.asStringOrNull() ?: obj["s"]?.asStringOrNull()
            best?.trim()?.takeIf { it.startsWith("http") }?.let(images::add)
        }
        val highlights = linkedMapOf<String, String>()
        var description: String? = null
        var returnPolicy: String? = null

        product["tabs"]?.asArrayOrNull()?.forEach { tabEl ->
            val tab = tabEl.asObjectOrNull() ?: return@forEach
            val title = tab["title"]?.asStringOrNull()?.trim().orEmpty()
            val content = cleanProductText(tab["content"]?.asStringOrNull()) ?: return@forEach
            val lower = title.lowercase()
            when {
                "return" in lower || "refund" in lower || "replace" in lower -> {
                    if (returnPolicy == null) returnPolicy = content
                }
                "about" in lower || "description" in lower -> {
                    if (description == null || content.length > description!!.length) description = content
                }
                else -> if (title.isNotBlank() && highlights.size < 20) highlights[title] = content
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

    private suspend fun injectGuestLatLngCookie(pin: DeliveryPin) {
        val encoded = "${pin.lat}|${pin.lng}".encodeBase64()
        cookieBridge.persistSetCookies(
            ORIGIN,
            listOf("_bb_lat_long=$encoded; Path=/; Secure"),
        )
    }

    private suspend fun syncSignedInAddressIfNeeded(pin: DeliveryPin) {
        val cookies = parseCookies(cookieBridge.getCookieHeader(ORIGIN))
        if (cookies["BBAUTHTOKEN"].isNullOrBlank()) return

        val headers = mutatingHeaders()
        val createBody = buildJsonObject {
            put("lat", pin.lat)
            put("lng", pin.lng)
            put("is_partial", true)
            put("set_current_address", true)
        }.toString()

        val createResp = httpClient.post("$ORIGIN/member-svc/v2/address/", body = createBody, headers = headers)
        val addressId = runCatching {
            json.parseToJsonElement(createResp.body).jsonObject["id"]?.asLongOrNull()
        }.getOrNull() ?: return

        val setCurrentBody = buildJsonObject {
            put("address_id", addressId)
            put("return_hub_cookies", true)
        }.toString()
        httpClient.execute(
            method = HttpMethod.Put,
            url = "$ORIGIN/member-svc/v2/member/current-delivery-address/",
            headers = headers,
            body = setCurrentBody,
        )
    }

    private suspend fun incrementWithQtyCapStepDown(
        prodId: String,
        desiredDelta: Int,
        isFirstAtb: Boolean,
        delayMs: Long,
    ): Int {
        var remaining = desiredDelta
        var added = 0
        var first = isFirstAtb
        var attempts = 0

        while (remaining > 0) {
            if (attempts > 0 && delayMs > 0L) delayFn(delayMs)
            attempts += 1
            val body = buildJsonObject {
                put("prod_id", prodId)
                put("qty", remaining)
                put("_bb_client_type", "PWA")
                put("first_atb", first)
                put("inv_info", buildJsonObject {})
            }.toString()
            val response = httpClient.post(
                url = "$ORIGIN/mapi/v4.2.0/c-incr-i/",
                body = body,
                headers = mutatingHeaders(),
            )
            val root = runCatching { json.parseToJsonElement(response.body).jsonObject }.getOrNull()
            val errType = root?.get("errType")?.asStringOrNull()
                ?: root?.get("error_type")?.asStringOrNull()
            val isQtyExceeded = errType == "ProdAddQtyExceeded" ||
                response.body.contains("ProdAddQtyExceeded")

            if (!isQtyExceeded) {
                added += remaining
                break
            }
            if (remaining <= 1) {
                break
            }
            remaining -= 1
            first = false
        }
        return added
    }

    private suspend fun decrementItem(prodId: String, qty: Int, delayMs: Long = 0L): Int {
        if (qty <= 0) return 0
        var remaining = qty
        var removed = 0
        var attempts = 0
        var singleStepFallback = false

        while (remaining > 0 && attempts < qty + 2) {
            if (attempts > 0 && delayMs > 0L) delayFn(delayMs)
            attempts += 1
            val reqQty = if (singleStepFallback) 1 else remaining
            val body = buildJsonObject {
                put("prod_id", prodId)
                put("qty", reqQty)
                put("_bb_client_type", "PWA")
                put("first_atb", false)
                put("inv_info", buildJsonObject {})
            }.toString()
            val response = httpClient.post(
                url = "$ORIGIN/mapi/v4.2.0/c-decr-i/",
                body = body,
                headers = mutatingHeaders(),
            )
            if (response.statusCode !in 200..299) {
                if (!singleStepFallback && reqQty > 1) {
                    singleStepFallback = true
                    continue
                }
                break
            }
            val root = runCatching { json.parseToJsonElement(response.body).jsonObject }.getOrNull()
            val errType = root?.get("errType")?.asStringOrNull()
                ?: root?.get("error_type")?.asStringOrNull()
            if (!errType.isNullOrBlank()) {
                if (!singleStepFallback && reqQty > 1) {
                    singleStepFallback = true
                    continue
                }
                break
            }
            removed += reqQty
            remaining -= reqQty
        }
        return removed
    }

    private suspend fun fetchCheckoutOrderSummary(
        requestedItems: List<DesiredCartItem>,
        cappedQtyByProdId: Map<String, Int>,
        context: StoreContext,
    ): CartQuote? {
        val basketHeaders = mutatingHeaders() + mapOf(
            "Referer" to BASKET_URL,
            "common-client-static-version" to "101",
            "Alt-Used" to "www.bigbasket.com",
        )
        httpClient.post(
            url = "$ORIGIN/order/v3/basket/detail",
            body = """{"is_split_order_supported":true,"offer_communication":true,"optional_charges_applied":{}}""",
            headers = basketHeaders,
        )

        val checkoutResp = httpClient.post(
            url = "$ORIGIN/order/v3/checkout",
            body = """{"member_address_id":"","is_split_order_supported":true,"offer_communication":true,"action":"default"}""",
            headers = mutatingHeaders(),
        )
        val checkoutObj = runCatching { json.parseToJsonElement(checkoutResp.body).jsonObject }.getOrNull()
        val poId = checkoutObj?.get("poId")?.asStringOrNull()
            ?: checkoutObj?.get("po_id")?.asStringOrNull()
            ?: checkoutObj?.get("poId")?.asLongOrNull()?.toString()
            ?: checkoutObj?.get("response")?.asObjectOrNull()?.get("poId")?.asStringOrNull()
            ?: return null

        val summaryResp = httpClient.post(
            url = "$ORIGIN/order/v2/potentialorder/$poId/summary",
            body = "{}",
            headers = mutatingHeaders(),
        )
        return parseOrderSummaryQuote(summaryResp.body, requestedItems, cappedQtyByProdId, context)
    }

    private fun parseServiceability(
        serviceableBody: String,
        headerBody: String,
        pin: DeliveryPin,
    ): StoreContext {
        val svcObj = runCatching { json.parseToJsonElement(serviceableBody).jsonObject }.getOrNull()
        val hdrObj = runCatching { json.parseToJsonElement(headerBody).jsonObject }.getOrNull()

        val bbnowSvc = svcObj?.get("serviceable_ecs_info")?.asObjectOrNull()?.get("bbnow")?.asObjectOrNull()
        val ecDoors = hdrObj?.get("ec_doors")?.asArrayOrNull().orEmpty().mapNotNull { it.asObjectOrNull() }
        val bbnowDoor = ecDoors.firstOrNull { it["slug"]?.asStringOrNull() == "bbnow" }

        val entryAllowed = bbnowDoor?.get("door_config")?.asObjectOrNull()?.get("entry_allowed")?.asBooleanOrNull()
            ?: bbnowDoor?.get("entry_allowed")?.asBooleanOrNull()
            ?: true
        val slotsFull = bbnowDoor?.get("door_config")?.asObjectOrNull()?.get("slots_full")?.asBooleanOrNull()
            ?: bbnowDoor?.get("slots_full")?.asBooleanOrNull()
            ?: false
        val svcFlag = bbnowSvc?.get("serviceable")?.asBooleanOrNull()
            ?: (bbnowSvc != null || bbnowDoor != null)
        val isServiceable = svcFlag && entryAllowed && !slotsFull

        val darkStoreId = bbnowSvc?.get("store_id")?.asStringOrNull()
            ?: bbnowSvc?.get("store_id")?.asLongOrNull()?.toString()
            ?: bbnowSvc?.get("fc_id")?.asStringOrNull()
            ?: bbnowSvc?.get("fc_id")?.asLongOrNull()?.toString()
            ?: bbnowDoor?.get("store_id")?.asStringOrNull()
            ?: bbnowDoor?.get("store_id")?.asLongOrNull()?.toString()

        val etaText = hdrObj?.get("serviceable_ecs")?.asObjectOrNull()
            ?.get("next_available_slots")?.asObjectOrNull()
            ?.get("eta_message")?.asStringOrNull()
            ?: bbnowDoor?.get("eta_message")?.asStringOrNull()
            ?: bbnowSvc?.get("eta_message")?.asStringOrNull()

        return StoreContext(
            platformId = platformId,
            addressId = pin.addressId,
            darkStoreId = darkStoreId,
            isServiceable = isServiceable,
            etaMinutes = etaText?.let(::extractFirstInt),
            minOrderPaise = httpClient.currentConfig.feeSlabs.minOrderPaise,
        )
    }

    private data class ParsedSearchPage(
        val offers: List<StoreOffer>,
        val hasMorePages: Boolean,
    )

    private fun parseSearchOffers(rawBody: String): ParsedSearchPage {
        val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
            ?: return ParsedSearchPage(emptyList(), false)
        val tabs = root["tabs"]?.asArrayOrNull() ?: return ParsedSearchPage(emptyList(), false)
        val offers = mutableListOf<StoreOffer>()
        var hasMore = false

        for (tab in tabs) {
            val productInfo = tab.asObjectOrNull()?.get("product_info")?.asObjectOrNull() ?: continue
            val totalPages = productInfo["number_of_pages"]?.asIntOrNull() ?: 1
            val currentPage = productInfo["page"]?.asIntOrNull() ?: 1
            if (currentPage < totalPages) hasMore = true

            val products = productInfo["products"]?.asArrayOrNull() ?: continue
            for (prodElement in products) {
                val p = prodElement.asObjectOrNull() ?: continue
                val id = p["id"]?.asStringOrNull()
                    ?: p["id"]?.asLongOrNull()?.toString()
                    ?: continue
                val rawTitle = p["desc"]?.asStringOrNull()?.trim() ?: continue
                val brand = p["brand"]?.asObjectOrNull()?.get("name")?.asStringOrNull()?.trim()
                val title = if (
                    !brand.isNullOrBlank() &&
                    !rawTitle.startsWith(brand, ignoreCase = true)
                ) {
                    "$brand $rawTitle"
                } else {
                    rawTitle
                }
                val weightText = p["w"]?.asStringOrNull()?.trim().orEmpty()
                val packDesc = p["pack_desc"]?.asStringOrNull()?.trim().orEmpty()
                val packText = when {
                    weightText.isNotEmpty() && packDesc.isNotEmpty() &&
                        !weightText.contains(packDesc, ignoreCase = true) -> "$weightText $packDesc"
                    weightText.isNotEmpty() -> weightText
                    else -> packDesc
                }

                val discountObj = p["pricing"]?.asObjectOrNull()?.get("discount")?.asObjectOrNull()
                val spElem = discountObj?.get("prim_price")?.asObjectOrNull()?.get("sp")
                    ?: discountObj?.get("sp")
                val mrpElem = discountObj?.get("mrp")
                val pricePaise = rupeesElementToPaise(spElem) ?: continue
                val mrpPaise = rupeesElementToPaise(mrpElem) ?: pricePaise

                val availObj = p["availability"]?.asObjectOrNull()
                val availStatus = availObj?.get("avail_status")?.asStringOrNull()
                val inStock = availObj?.get("in_stock")?.asBooleanOrNull()
                    ?: (availStatus == null || availStatus == "001" || availStatus.equals("A", ignoreCase = true))

                val imageUrls = buildList {
                    p["images"]?.asArrayOrNull()?.forEach { el ->
                        val imgObj = el.asObjectOrNull() ?: return@forEach
                        val best = imgObj["l"]?.asStringOrNull()
                            ?: imgObj["m"]?.asStringOrNull()
                            ?: imgObj["s"]?.asStringOrNull()
                        best?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }.distinct()
                val imageUrl = imageUrls.firstOrNull()
                val description = cleanProductText(
                    p["long_desc"]?.asStringOrNull()
                        ?: p["description"]?.asStringOrNull()
                        ?: p["additional_info"]?.asStringOrNull(),
                )
                val returnPolicy = cleanProductText(
                    p["return_policy"]?.asStringOrNull()
                        ?: p["returns_exchange"]?.asStringOrNull(),
                ) ?: when (p["is_returnable"]?.asBooleanOrNull()) {
                    true -> "Returnable (check window in BigBasket)"
                    false -> "Non-returnable item"
                    null -> null
                }
                val highlights = buildMap {
                    brand?.takeIf { it.isNotBlank() }?.let { put("Brand", it) }
                    val catObj = p["category"]?.asObjectOrNull()
                    val catLabel = listOfNotNull(
                        catObj?.get("tlc_name")?.asStringOrNull(),
                        catObj?.get("llc_name")?.asStringOrNull(),
                    ).filter { it.isNotBlank() }.distinct().joinToString(" › ")
                    if (catLabel.isNotBlank()) put("Category", catLabel)
                    p["country_of_origin"]?.asStringOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { put("Country of origin", it) }
                    p["shelf_life"]?.asStringOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { put("Shelf life", it) }
                    p["fssai"]?.asStringOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { put("FSSAI license", it) }
                    val ratingObj = p["rating_info"]?.asObjectOrNull()
                    val avgRating = ratingObj?.get("avg_rating")?.asStringOrNull()
                        ?: (ratingObj?.get("avg_rating") as? JsonPrimitive)?.doubleOrNull?.toString()
                    val ratingCount = ratingObj?.get("rating_count")?.asStringOrNull()
                        ?: ratingObj?.get("rating_count")?.asIntOrNull()?.toString()
                    if (!avgRating.isNullOrBlank() && avgRating != "0" && avgRating != "0.0") {
                        put("Rating", if (!ratingCount.isNullOrBlank()) "$avgRating ($ratingCount)" else avgRating)
                    }
                }

                offers.add(
                    StoreOffer(
                        platformId = platformId,
                        catalogId = id,
                        title = title,
                        brand = brand,
                        packText = packText,
                        pricePaise = pricePaise,
                        mrpPaise = mrpPaise,
                        inStock = inStock,
                        imageUrl = imageUrl,
                        cartHandle = ProviderCartHandle.Simple(productId = id),
                        imageUrls = imageUrls,
                        description = description,
                        returnPolicy = returnPolicy,
                        highlights = highlights,
                    ),
                )
            }
        }
        return ParsedSearchPage(offers, hasMore)
    }

    private fun parseExistingCart(rawBody: String): List<PreExistingCartItem> {
        val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull() ?: return emptyList()
        val parsed = linkedMapOf<String, PreExistingCartItem>()

        fun addEntry(prodId: String?, title: String?, qty: Int?) {
            val cleanId = prodId?.trim()?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                ?: return
            val cleanQty = (qty ?: 0).takeIf { it > 0 } ?: return
            if (cleanId in parsed) return
            parsed[cleanId] = PreExistingCartItem(
                catalogId = cleanId,
                title = title?.trim()?.takeIf(String::isNotEmpty) ?: cleanId,
                quantity = cleanQty,
                cartHandle = ProviderCartHandle.Simple(cleanId),
            )
        }

        fun collectItemObject(obj: kotlinx.serialization.json.JsonObject, fallbackId: String? = null) {
            val prodId = obj["prod_id"]?.asStringOrNull()
                ?: obj["prod_id"]?.asLongOrNull()?.toString()
                ?: obj["sku_id"]?.asStringOrNull()
                ?: obj["sku_id"]?.asLongOrNull()?.toString()
                ?: obj["sku"]?.asStringOrNull()
                ?: obj["sku"]?.asLongOrNull()?.toString()
                ?: obj["id"]?.asStringOrNull()
                ?: obj["id"]?.asLongOrNull()?.toString()
                ?: fallbackId
            val title = obj["desc"]?.asStringOrNull()
                ?: obj["p_desc"]?.asStringOrNull()
                ?: obj["name"]?.asStringOrNull()
                ?: obj["title"]?.asStringOrNull()
            val qty = obj["qty"]?.asIntOrNull()
                ?: obj["quantity"]?.asIntOrNull()
                ?: obj["cart_qty"]?.asIntOrNull()
                ?: obj["num_items"]?.asIntOrNull()
                ?: obj["count"]?.asIntOrNull()
            addEntry(prodId, title, qty)
        }

        fun collectContainer(container: kotlinx.serialization.json.JsonElement?) {
            when (container) {
                is kotlinx.serialization.json.JsonArray -> {
                    container.forEach { el ->
                        el.asObjectOrNull()?.let { collectItemObject(it) }
                    }
                }
                is kotlinx.serialization.json.JsonObject -> {
                    // Check well-known nested item collections first.
                    val nestedListKeys = listOf("items", "cart_items", "qc_items", "products", "skus", "sku_ids")
                    for (key in nestedListKeys) {
                        container[key]?.let(::collectContainer)
                    }
                    // Also handle SKU-ID keyed maps like {"123456": 2} or {"123456": {"qty": 2, "desc": "..."}}.
                    for ((key, value) in container) {
                        if (!key.all(Char::isDigit)) continue
                        val directQty = value.asIntOrNull()
                        if (directQty != null) {
                            addEntry(key, null, directQty)
                        } else {
                            value.asObjectOrNull()?.let { obj ->
                                collectItemObject(obj, fallbackId = key)
                            }
                        }
                    }
                }
                else -> Unit
            }
        }

        val responseObj = root["response"]?.asObjectOrNull()
        collectContainer(responseObj?.get("cart_info"))
        collectContainer(root["cart_info"])
        collectContainer(responseObj?.get("items"))
        collectContainer(root["items"])
        collectContainer(root["basket"])
        collectContainer(root["qc_info"])
        collectContainer(responseObj?.get("qc_info"))

        // Also handle sectioned basket/detail payloads (e.g. ec_carts/carts/baskets/sections).
        for (listKey in listOf("ec_carts", "carts", "baskets", "sections", "ec_info")) {
            root[listKey]?.asArrayOrNull()?.forEach { collectContainer(it) }
            responseObj?.get(listKey)?.asArrayOrNull()?.forEach { collectContainer(it) }
        }
        return parsed.values.toList()
    }

    private fun parseOrderSummaryQuote(
        rawBody: String,
        requestedItems: List<DesiredCartItem>,
        cappedQtyByProdId: Map<String, Int>,
        context: StoreContext,
    ): CartQuote? {
        val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull() ?: return null
        val orderDetails = root["order_details"]?.asObjectOrNull()
            ?: root["response"]?.asObjectOrNull()?.get("order_details")?.asObjectOrNull()
            ?: return null

        var deliveryPaise = 0L
        var handlingPaise = 0L
        var smallCartPaise = 0L
        var surgePaise = 0L
        var otherPaise = 0L

        val charges = orderDetails["charges"]?.asArrayOrNull().orEmpty()
        for (chargeElement in charges) {
            val c = chargeElement.asObjectOrNull() ?: continue
            val waived = c["waive_off_applied"]?.asBooleanOrNull() == true
            if (waived) continue

            val slug = c["slug"]?.asStringOrNull()?.lowercase().orEmpty()
            val desc = c["description"]?.asStringOrNull()?.lowercase().orEmpty()
            val amountPaise = c["charge_paise"]?.asLongOrNull()
                ?: rupeesElementToPaise(c["charge"] ?: c["amount"])
                ?: 0L

            when {
                "delivery" in slug || "delivery" in desc -> deliveryPaise += amountPaise
                "handling" in slug || "handling" in desc -> handlingPaise += amountPaise
                "small" in slug || "small cart" in desc -> smallCartPaise += amountPaise
                "surge" in slug || "surge" in desc -> surgePaise += amountPaise
                else -> otherPaise += amountPaise
            }
        }

        val lineItems = requestedItems.map { item ->
            val prodId = (item.cartHandle as? ProviderCartHandle.Simple)?.productId ?: item.catalogId
            val actualQty = cappedQtyByProdId[prodId] ?: item.quantity
            CartLineItem(
                catalogId = item.catalogId,
                title = item.title,
                quantity = actualQty,
                unitPricePaise = item.unitPricePaise,
                mrpPaise = item.mrpPaise,
                matchType = if (actualQty == 0) MatchType.OOS else MatchType.EXACT,
            )
        }

        val subtotalPaise = rupeesElementToPaise(orderDetails["sub_total"] ?: orderDetails["item_total"])
            ?: lineItems.sumOf { it.unitPricePaise * it.quantity }
        val feesTotal = deliveryPaise + handlingPaise + smallCartPaise + surgePaise + otherPaise
        val netPayablePaise = rupeesElementToPaise(orderDetails["final_total"] ?: orderDetails["total_payable"])
            ?: (subtotalPaise + feesTotal)

        val feeSlabs = httpClient.currentConfig.feeSlabs
        val freeThreshold = feeSlabs.freeDeliveryThresholdPaise.takeIf { it > 0L }
        val amountToFree = if (freeThreshold != null) {
            (freeThreshold - subtotalPaise).coerceAtLeast(0L)
        } else {
            null
        }

        val missingItemsCount = lineItems.count { it.matchType == MatchType.OOS }
        val status = if (missingItemsCount > 0) QuoteStatus.PARTIAL_OOS else QuoteStatus.READY

        return CartQuote(
            platformId = platformId,
            status = status,
            quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
            lineItems = lineItems,
            itemSubtotalPaise = subtotalPaise,
            mrpTotalPaise = lineItems.sumOf { it.mrpPaise * it.quantity },
            missingItemsCount = missingItemsCount,
            fees = CartFees(
                deliveryPaise = deliveryPaise,
                handlingPaise = handlingPaise,
                smallCartPaise = smallCartPaise,
                surgePaise = surgePaise,
                otherPaise = otherPaise,
            ),
            freeDeliveryThresholdPaise = freeThreshold,
            amountToFreeDeliveryPaise = amountToFree,
            netPayablePaise = netPayablePaise,
            etaMinutes = context.etaMinutes,
            checkout = CartCheckoutInfo(
                inAppWebviewReady = true,
                appHandoffSupport = httpClient.currentConfig.capabilities.appHandoffSupport,
                appHandoffNote = httpClient.currentConfig.capabilities.appHandoffNote,
            ),
        )
    }

    private fun knobInt(name: String, default: Int): Int =
        httpClient.currentConfig.knobs[name]?.value?.asIntOrNull() ?: default

    private fun knobLong(name: String, default: Long): Long =
        httpClient.currentConfig.knobs[name]?.value?.asLongOrNull() ?: default

    private fun defaultHeaders(): Map<String, String> = mapOf(
        "Accept" to "application/json, text/plain, */*",
        "Content-Type" to "application/json",
        "User-Agent" to (userAgent?.takeIf { it.isNotBlank() } ?: MOBILE_BROWSER_UA),
        "x-caller" to "bigbasket-pwa",
        "x-channel" to "BB-PWA",
        "x-entry-context" to ENTRY_CONTEXT,
        "x-entry-context-id" to ENTRY_CONTEXT_ID,
        "x-integrated-fc-door-visible" to "false",
        "x-requested-with" to "XMLHttpRequest",
    )

    private suspend fun mutatingHeaders(): Map<String, String> {
        val cookies = parseCookies(cookieBridge.getCookieHeader(ORIGIN))
        val csrf = cookies["csurftoken"].orEmpty()
        return buildMap {
            putAll(defaultHeaders())
            put("Origin", ORIGIN)
            if (csrf.isNotEmpty()) {
                put("x-csurftoken", csrf)
            }
        }
    }

    companion object {
        const val ORIGIN = "https://www.bigbasket.com"
        const val ENTRY_CONTEXT = "bbnow"
        const val ENTRY_CONTEXT_ID = "10"
        private const val BASKET_URL = "$ORIGIN/basket/"
        private const val DEFAULT_MUTATION_DELAY_MS = 350L
        private const val MOBILE_BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}
