package com.smartsaver.core.connectors

import com.smartsaver.core.config.CompiledAllowlists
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
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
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
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToLong

class FlipkartMinutesConnector(
    private val httpClient: ProviderHttpClient,
    private val sessionGate: ProviderSessionGate,
    private val cookieBridge: CookieBridge,
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    },
) : StoreConnector {

    override val platformId: PlatformId = PlatformId.FLIPKART_MINUTES

    private var activeOrigin: String = PRIMARY_ORIGIN
    private var lastUdKey: String? = null

    @Serializable
    private data class MirroredMutation(
        val productId: String,
        val listingId: String,
        val previousQuantity: Int,
        val newQuantity: Int,
    )

    override suspend fun checkServiceabilityAndEta(pin: DeliveryPin): StoreContext {
        return sessionGate.execute(platformId, activeWarmMode(), WWW_ORIGIN) {
            val servBody = buildJsonObject {
                put("latitude", pin.lat)
                put("longitude", pin.lng)
            }.toString()
            val servResp = executeOnRome(
                method = HttpMethod.Post,
                pathAndQuery = SERVICEABILITY_PATH,
                body = servBody,
            )
            val servRoot = parseJsonObject(servResp.body)
            val respNode = servRoot["RESPONSE"]?.asObjectOrNull() ?: servRoot
            val isServiceable = respNode["serviceable"]?.asBooleanOrNull()
                ?: respNode["isServiceable"]?.asBooleanOrNull()
                ?: respNode["hyperlocalServiceable"]?.asBooleanOrNull()
                ?: true

            ensureUd(pin)

            val etaBody = buildJsonObject {
                put("pageUri", STOREFRONT_PAGE_URI)
                put(
                    "pageContext",
                    buildJsonObject {
                        put("trackingContext", buildJsonObject {})
                        put("fetchSeoData", true)
                        put("networkSpeed", 0)
                    },
                )
                put(
                    "locationContext",
                    buildJsonObject {
                        put("pincode", pin.pincode.toIntOrNull() ?: 0)
                        put("changed", false)
                    },
                )
            }.toString()
            val etaResp = executeOnRome(
                method = HttpMethod.Post,
                pathAndQuery = PAGE_FETCH_PATH,
                body = etaBody,
            )
            val etaMinutes = parseSlaMinutes(etaResp.body)
            val storeId = parseStoreId(etaResp.body) ?: parseStoreId(servResp.body)

            StoreContext(
                platformId = platformId,
                addressId = pin.addressId,
                darkStoreId = storeId,
                isServiceable = isServiceable,
                etaMinutes = etaMinutes,
                minOrderPaise = httpClient.currentConfig.feeSlabs.minOrderPaise,
            )
        }
    }

    override suspend fun search(
        query: String,
        context: StoreContext,
        pin: DeliveryPin,
    ): List<StoreOffer> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        return sessionGate.execute(platformId, activeWarmMode(), WWW_ORIGIN) {
            ensureUd(pin)

            val maxPages = knobInt("searchMaxPages", DEFAULT_SEARCH_MAX_PAGES).coerceIn(1, 10)
            val resultLimit = knobInt("searchResultLimit", DEFAULT_SEARCH_RESULT_LIMIT).coerceIn(1, 200)
            val offers = mutableListOf<StoreOffer>()
            val seenIds = mutableSetOf<String>()
            var paginationContextMap: JsonObject = buildJsonObject {}
            var udRefreshed = false

            for (page in 1..maxPages) {
                if (offers.size >= resultLimit) break
                val body = buildSearchBody(trimmed, page, paginationContextMap)
                val response = try {
                    executeOnRome(
                        method = HttpMethod.Post,
                        pathAndQuery = PAGE_FETCH_PATH,
                        body = body,
                    )
                } catch (e: ProviderHttpException.SessionExpired) {
                    if (!udRefreshed && e.reason.contains("locationNotSet", ignoreCase = true)) {
                        udRefreshed = true
                        ensureUd(pin, forceRefresh = true)
                        executeOnRome(
                            method = HttpMethod.Post,
                            pathAndQuery = PAGE_FETCH_PATH,
                            body = body,
                        )
                    } else {
                        throw e
                    }
                }

                var parsed = parseSearchPage(response.body)
                if (parsed.isLocationRedirect && !udRefreshed) {
                    udRefreshed = true
                    ensureUd(pin, forceRefresh = true)
                    val retryResp = executeOnRome(
                        method = HttpMethod.Post,
                        pathAndQuery = PAGE_FETCH_PATH,
                        body = body,
                    )
                    parsed = parseSearchPage(retryResp.body)
                }
                for (offer in parsed.offers) {
                    if (seenIds.add(offer.catalogId)) {
                        offers.add(offer)
                        if (offers.size >= resultLimit) break
                    }
                }
                if (!parsed.hasMorePages || parsed.offers.isEmpty()) {
                    break
                }
                paginationContextMap = parsed.paginationContextMap ?: paginationContextMap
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
        ensureUd(pin)
        val response = fetchViewCartPage(pin)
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
                errorMessage = "Refusing to sync or clear Flipkart Minutes cart with empty items",
            )
        }
        sessionGate.ensureWarmed(platformId, activeWarmMode(), WWW_ORIGIN)
        ensureUd(pin)

        val existingItems = readExistingCart(context, pin)
        val existingByProductId = existingItems.associateBy { it.catalogId }
        val desiredByProductId = linkedMapOf<String, Pair<DesiredCartItem, ProviderCartHandle.FlipkartMinutes>>()
        for (item in items) {
            val handle = item.cartHandle as? ProviderCartHandle.FlipkartMinutes
                ?: throw IllegalArgumentException("Expected FlipkartMinutes cart handle for ${item.catalogId}")
            val prev = desiredByProductId[handle.productId]
            if (prev == null) {
                desiredByProductId[handle.productId] = item to handle
            } else {
                desiredByProductId[handle.productId] = prev.first.copy(quantity = prev.first.quantity + item.quantity) to handle
            }
        }

        val delayMs = knobLong("cartMutationDelayMs", DEFAULT_MUTATION_DELAY_MS).coerceIn(0L, 5_000L)
        val mutations = mutableListOf<MirroredMutation>()
        var didMutate = false

        if (policy == PreExistingCartPolicy.REPLACED) {
            val toRemove = existingItems.filter { it.catalogId !in desiredByProductId && it.quantity > 0 }
            if (toRemove.isNotEmpty()) {
                val removeItems = toRemove.mapNotNull { existing ->
                    val handle = existing.cartHandle as? ProviderCartHandle.FlipkartMinutes
                    handle?.let { existing.catalogId to it.listingId }
                }
                if (removeItems.isNotEmpty()) {
                    removeCartLines(removeItems)
                    toRemove.forEach { existing ->
                        val listingId = (existing.cartHandle as? ProviderCartHandle.FlipkartMinutes)?.listingId.orEmpty()
                        mutations.add(MirroredMutation(existing.catalogId, listingId, existing.quantity, 0))
                    }
                    didMutate = true
                }
            }
        }

        for ((productId, entry) in desiredByProductId) {
            val (desired, handle) = entry
            val currentQty = existingByProductId[productId]?.quantity ?: 0
            val targetQty = when (policy) {
                PreExistingCartPolicy.MERGED -> currentQty + desired.quantity
                else -> desired.quantity
            }
            if (targetQty == currentQty) continue

            if (didMutate && delayMs > 0L) delayFn(delayMs)
            val method = if (currentQty == 0) HttpMethod.Post else HttpMethod.Put
            val body = buildCartBrowseBody(
                productId = handle.productId,
                listingId = handle.listingId,
                quantity = targetQty,
                previousQuantity = currentQty,
            )
            executeOnRome(
                method = method,
                pathAndQuery = CART_BROWSE_PATH,
                body = body,
            )
            mutations.add(MirroredMutation(productId, handle.listingId, currentQty, targetQty))
            didMutate = true
        }

        val cartResponse = fetchViewCartPage(pin)
        val quote = parseCartQuote(cartResponse, items, context)
        val updatedLedger = ShadowCartLedger(
            basketId = ledger?.basketId ?: "flipkart-minutes-${context.addressId}",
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
            errorMessage = if (quote == null) "Failed to parse Flipkart Minutes cart bill" else null,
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

        ensureUd(pin)
        val delayMs = knobLong("cartMutationDelayMs", DEFAULT_MUTATION_DELAY_MS).coerceIn(0L, 5_000L)
        for ((idx, mutation) in mutations.reversed().withIndex()) {
            if (idx > 0 && delayMs > 0L) delayFn(delayMs)
            if (mutation.previousQuantity <= 0) {
                removeCartLines(listOf(mutation.productId to mutation.listingId))
            } else {
                val method = if (mutation.newQuantity <= 0) HttpMethod.Post else HttpMethod.Put
                val body = buildCartBrowseBody(
                    productId = mutation.productId,
                    listingId = mutation.listingId,
                    quantity = mutation.previousQuantity,
                    previousQuantity = mutation.newQuantity,
                )
                executeOnRome(
                    method = method,
                    pathAndQuery = CART_BROWSE_PATH,
                    body = body,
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
            checkoutUrl = config.deepLinks.fallbackWebUrl ?: DEFAULT_CHECKOUT_URL,
            appHandoffSupport = config.capabilities.appHandoffSupport,
            appHandoffNote = config.capabilities.appHandoffNote,
        )
    }

    override suspend fun signOut() {
        val expiredCookies = listOf(
            "ud=; Max-Age=0; Path=/; Secure",
            "SN=; Max-Age=0; Path=/; Secure",
            "T=; Max-Age=0; Path=/; Secure",
        )
        cookieBridge.persistSetCookies(WWW_ORIGIN, expiredCookies)
        cookieBridge.persistSetCookies(activeOrigin, expiredCookies)
        lastUdKey = null
        httpClient.incrementSessionGeneration()
        sessionGate.markEvicted(platformId)
    }

    private fun activeWarmMode(): WarmMode =
        httpClient.currentConfig.capabilities.warmMode.takeIf { it != WarmMode.NONE }
            ?: WarmMode.HIDDEN_WEBVIEW

    private suspend fun ensureUd(pin: DeliveryPin, forceRefresh: Boolean = false) {
        val wwwCookies = parseCookies(cookieBridge.getCookieHeader(WWW_ORIGIN))
        val romeCookies = parseCookies(cookieBridge.getCookieHeader(activeOrigin))
        val allCookies = romeCookies + wwwCookies
        val signedIn = !allCookies["SN"].isNullOrBlank() || !allCookies["T"].isNullOrBlank()
        val key = "${pin.lat}|${pin.lng}|${pin.pincode}|$signedIn"
        val existingUd = allCookies["ud"]

        if (!forceRefresh && existingUd != null && existingUd.length >= MIN_UD_LENGTH && lastUdKey == key) {
            return
        }

        val mintBody = buildJsonObject {
            put(
                "geoLocation",
                buildJsonObject {
                    put("latitude", pin.lat)
                    put("longitude", pin.lng)
                },
            )
            put(
                "addressInfo",
                buildJsonObject {
                    put("addressLine1", pin.formattedAddress)
                    put("pincode", pin.pincode)
                    put("city", pin.city)
                    put("state", "")
                },
            )
            put("marketplace", HYPERLOCAL)
            put("redirectionUrl", STOREFRONT_PAGE_URI)
        }.toString()

        val response = executeOnRome(
            method = HttpMethod.Post,
            pathAndQuery = LOCATION_UPDATE_PATH,
            body = mintBody,
        )

        val setCookies = response.headers.entries
            .firstOrNull { (k, _) -> k.equals(HttpHeaders.SetCookie, ignoreCase = true) }
            ?.value
            .orEmpty()
        if (setCookies.isNotEmpty()) {
            cookieBridge.persistSetCookies(WWW_ORIGIN, setCookies)
        }
        lastUdKey = key
    }

    private suspend fun executeOnRome(
        method: HttpMethod,
        pathAndQuery: String,
        body: String? = null,
    ): ProviderHttpResponse {
        val maxRetries = knobInt("maxDcRetries", DEFAULT_MAX_DC_RETRIES).coerceIn(0, 5)
        var attempts = 0
        while (true) {
            val url = "$activeOrigin$pathAndQuery"
            val response = httpClient.execute(
                method = method,
                url = url,
                body = body,
                headersProvider = { defaultHeaders() },
            )
            if (!isDcChangeResponse(response)) {
                return response
            }
            if (attempts >= maxRetries) {
                throw IllegalStateException(
                    "Flipkart DC failover exhausted after $maxRetries retries (status=${response.statusCode})",
                )
            }
            attempts += 1
            activeOrigin = resolveFailoverOrigin(response.body)
        }
    }

    private fun isDcChangeResponse(response: ProviderHttpResponse): Boolean {
        val failover = httpClient.currentConfig.failover
        val statusTriggers = failover.triggerStatuses.ifEmpty { listOf(HTTP_NOT_ACCEPTABLE) }
        if (response.statusCode in statusTriggers) {
            return true
        }
        val markers = failover.triggerBodySubstrings.ifEmpty { listOf("dc change") }
        return markers.any { marker ->
            marker.isNotBlank() && response.body.contains(marker, ignoreCase = true)
        }
    }

    private fun resolveFailoverOrigin(responseBody: String): String {
        val extracted = extractDcChangeHost(responseBody)
        if (extracted != null) {
            val rawCandidate = if (extracted.contains("://")) extracted else "https://$extracted"
            val candidate = CompiledAllowlists.extractHttpsOrigin(rawCandidate)
                ?: throw ProviderHttpException.OriginRejected(platformId, rawCandidate)
            if (!CompiledAllowlists.isOriginAllowed(platformId, candidate)) {
                throw ProviderHttpException.OriginRejected(platformId, candidate)
            }
            val configOrigins = httpClient.currentConfig.allowedOrigins
                .mapNotNull { CompiledAllowlists.extractHttpsOrigin(it) }
                .toSet()
            if (candidate !in configOrigins) {
                throw ProviderHttpException.OriginRejected(platformId, candidate)
            }
            return candidate
        }

        val retryOrigins = httpClient.currentConfig.failover.retryOrigins
            .mapNotNull { CompiledAllowlists.extractHttpsOrigin(it) }
            .filter { CompiledAllowlists.isOriginAllowed(platformId, it) }
        val next = retryOrigins.firstOrNull { it != activeOrigin }
        if (next != null) return next

        return if (activeOrigin == PRIMARY_ORIGIN) SECONDARY_ORIGIN else PRIMARY_ORIGIN
    }

    private fun extractDcChangeHost(body: String): String? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        val fromJson = root?.get("RESPONSE")?.asObjectOrNull()?.get("dcChangeHost")?.asStringOrNull()
            ?: root?.get("dcChangeHost")?.asStringOrNull()
            ?: root?.get("host")?.asStringOrNull()
        if (!fromJson.isNullOrBlank()) return fromJson.trim()

        val match = DC_HOST_REGEX.find(body)
        return match?.value
    }

    private suspend fun fetchViewCartPage(pin: DeliveryPin): ProviderHttpResponse {
        val body = buildJsonObject {
            put("pageUri", VIEWCART_PAGE_URI)
            put(
                "pageContext",
                buildJsonObject {
                    put(
                        "trackingContext",
                        buildJsonObject {
                            put(
                                "context",
                                buildJsonObject {
                                    put("eVar61", "search")
                                    put("eVar51", "config")
                                },
                            )
                        },
                    )
                    put("networkSpeed", 0)
                },
            )
            put(
                "locationContext",
                buildJsonObject {
                    put("pincode", pin.pincode.toIntOrNull() ?: 0)
                    put("changed", false)
                },
            )
        }.toString()
        return executeOnRome(
            method = HttpMethod.Post,
            pathAndQuery = PAGE_FETCH_PATH,
            body = body,
        )
    }

    private suspend fun removeCartLines(items: List<Pair<String, String>>) {
        val body = buildJsonObject {
            put(
                "actionRequestContext",
                buildJsonObject {
                    put("isPartialPageLoadEnabled", false)
                    put("pageSlotsMap", buildJsonArray {})
                    put(
                        "pageFetchRequest",
                        buildJsonObject {
                            put("pageUri", VIEWCART_PAGE_URI)
                        },
                    )
                    put("type", "CART_REMOVE")
                    put("pageUri", VIEWCART_PAGE_URI)
                    put("pageNumber", 1)
                    put("marketPlaces", buildJsonArray { add(JsonPrimitive(HYPERLOCAL)) })
                    put("userContext", buildJsonObject {})
                    put(
                        "items",
                        buildJsonArray {
                            items.forEach { (productId, listingId) ->
                                add(
                                    buildJsonObject {
                                        put("productId", productId)
                                        put("listingId", listingId)
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }.toString()
        executeOnRome(
            method = HttpMethod.Post,
            pathAndQuery = ACTION_VIEW_PATH,
            body = body,
        )
    }

    private fun buildSearchBody(
        query: String,
        pageNumber: Int,
        paginationContextMap: JsonObject,
    ): String = buildJsonObject {
        put("pageUri", "/search?q=${query.encodeURLParameter()}&marketplace=$HYPERLOCAL")
        put(
            "requestContext",
            buildJsonObject {
                put("type", "BROWSE_PAGE")
            },
        )
        put(
            "pageContext",
            buildJsonObject {
                put("paginationContextMap", paginationContextMap)
                put("paginatedFetch", true)
                put("pageNumber", pageNumber)
            },
        )
    }.toString()

    private fun buildCartBrowseBody(
        productId: String,
        listingId: String,
        quantity: Int,
        previousQuantity: Int,
    ): String = buildJsonObject {
        put(
            "browseContext",
            buildJsonObject {
                put("marketplace", HYPERLOCAL)
                put("listings", buildJsonArray { add(JsonPrimitive(listingId)) })
            },
        )
        put(
            "browseCartContext",
            buildJsonObject {
                put(
                    "cartContext",
                    buildJsonObject {
                        put(
                            listingId,
                            buildJsonObject {
                                put("productId", productId)
                                put("quantity", quantity)
                                put("previousQuantity", previousQuantity)
                                put("cashifyDiscountApplied", false)
                                put("vulcanDiscountApplied", false)
                            },
                        )
                    },
                )
                put("pageType", "CLP")
                put("pageUri", STOREFRONT_PAGE_URI)
            },
        )
    }.toString()

    private data class ParsedSearchPage(
        val offers: List<StoreOffer>,
        val hasMorePages: Boolean,
        val paginationContextMap: JsonObject?,
        val isLocationRedirect: Boolean = false,
    )

    private fun parseSearchPage(rawBody: String): ParsedSearchPage {
        val root = parseJsonObject(rawBody)
        val resp = root["RESPONSE"]?.asObjectOrNull() ?: root
        val pageData = resp["pageData"]?.asObjectOrNull()
        val hasMorePages = resp["hasMorePages"]?.asBooleanOrNull()
            ?: pageData?.get("hasMorePages")?.asBooleanOrNull()
            ?: false
        val paginationContextMap = resp["paginationContextMap"]?.asObjectOrNull()
            ?: pageData?.get("paginationContextMap")?.asObjectOrNull()

        val pageMeta = resp["pageMeta"]?.asObjectOrNull()
        val redirection = pageMeta?.get("redirectionObject")?.asObjectOrNull()
        val redirectStatus = redirection?.get("statusCode")?.asIntOrNull()
        val redirectScreen = redirection?.get("redirectionAction")?.asObjectOrNull()
            ?.get("params")?.asObjectOrNull()
            ?.get("screenName")?.asStringOrNull()
        val redirectUrl = redirection?.get("url")?.asStringOrNull()

        val offers = mutableListOf<StoreOffer>()
        val slots = resp["slots"]?.asArrayOrNull().orEmpty()
        val isLocationRedirect = slots.isEmpty() && (
            redirectStatus == 302 ||
                redirectScreen.equals("HYPERLOCAL_PREVIEW_PAGE", ignoreCase = true) ||
                redirectUrl?.contains("hyperlocal-preview-page", ignoreCase = true) == true
            )
        for (slotElement in slots) {
            val slotObj = slotElement.asObjectOrNull() ?: continue
            val widget = slotObj["widget"]?.asObjectOrNull() ?: continue
            val data = widget["data"]?.asObjectOrNull() ?: widget
            val products = data["products"]?.asArrayOrNull()
            if (products != null) {
                for (prodElement in products) {
                    val prodObj = prodElement.asObjectOrNull() ?: continue
                    val info = prodObj["productInfo"]?.asObjectOrNull()?.get("value")?.asObjectOrNull()
                        ?: prodObj["productInfo"]?.asObjectOrNull()
                        ?: prodObj
                    parseProductOffer(info)?.let(offers::add)
                }
            } else {
                val info = widget["productInfo"]?.asObjectOrNull()?.get("value")?.asObjectOrNull()
                    ?: widget["productInfo"]?.asObjectOrNull()
                    ?: data["productInfo"]?.asObjectOrNull()
                if (info != null) {
                    parseProductOffer(info)?.let(offers::add)
                }
            }
        }
        return ParsedSearchPage(offers, hasMorePages, paginationContextMap, isLocationRedirect)
    }

    private fun parseProductOffer(info: JsonObject): StoreOffer? {
        val productId = info["productId"]?.asStringOrNull()
            ?: info["id"]?.asStringOrNull()
            ?: return null
        val listingId = info["listingId"]?.asStringOrNull()
            ?: info["spinId"]?.asStringOrNull()
            ?: return null

        val titles = info["titles"]?.asObjectOrNull()
        val title = titles?.get("title")?.asStringOrNull()
            ?: info["title"]?.asStringOrNull()
            ?: info["name"]?.asStringOrNull()
            ?: return null
        val brand = titles?.get("superTitle")?.asStringOrNull()
            ?: info["brand"]?.asStringOrNull()
        val packText = titles?.get("subtitle")?.asStringOrNull()
            ?: info["packText"]?.asStringOrNull()
            ?: ""

        val pricing = info["pricing"]?.asObjectOrNull()
        val finalPricePaise = pricing?.get("finalPricePaise")?.asLongOrNull()
            ?: rupeesToPaise(
                pricing?.get("finalPrice")?.asObjectOrNull()?.get("value")?.asDoubleOrNull()
                    ?: pricing?.get("finalPrice")?.asDoubleOrNull()
                    ?: info["price"]?.asDoubleOrNull(),
            )
            ?: return null
        val mrpPaise = pricing?.get("mrpPaise")?.asLongOrNull()
            ?: rupeesToPaise(
                pricing?.get("mrp")?.asObjectOrNull()?.get("value")?.asDoubleOrNull()
                    ?: pricing?.get("mrp")?.asDoubleOrNull()
                    ?: info["mrp"]?.asDoubleOrNull(),
            )
            ?: finalPricePaise

        val availability = info["availability"]?.asObjectOrNull()
        val inStock = availability?.get("displayState")?.asStringOrNull()?.let {
            !it.equals("OUT_OF_STOCK", ignoreCase = true)
        } ?: info["inStock"]?.asBooleanOrNull() ?: true

        val imageUrl = info["media"]?.asObjectOrNull()
            ?.get("images")?.asArrayOrNull()
            ?.firstOrNull()?.asObjectOrNull()
            ?.get("url")?.asStringOrNull()

        return StoreOffer(
            platformId = platformId,
            catalogId = productId,
            title = title,
            brand = brand,
            packText = packText,
            pricePaise = finalPricePaise,
            mrpPaise = mrpPaise,
            inStock = inStock,
            imageUrl = imageUrl,
            cartHandle = ProviderCartHandle.FlipkartMinutes(
                productId = productId,
                listingId = listingId,
            ),
        )
    }

    private fun parseSlaMinutes(rawBody: String): Int? {
        val root = parseJsonObject(rawBody)
        val resp = root["RESPONSE"]?.asObjectOrNull() ?: root
        val slaSec = findIntRecursive(resp, "slaInSec") ?: return null
        return if (slaSec <= 0) 0 else ((slaSec + 59) / 60).coerceAtLeast(1)
    }

    private fun parseStoreId(rawBody: String): String? {
        val root = parseJsonObject(rawBody)
        val resp = root["RESPONSE"]?.asObjectOrNull() ?: root
        return resp["storeId"]?.asStringOrNull()
            ?: resp["darkStoreId"]?.asStringOrNull()
    }

    private fun parseExistingCart(rawBody: String): List<PreExistingCartItem> {
        val root = parseJsonObject(rawBody)
        val resp = root["RESPONSE"]?.asObjectOrNull() ?: root
        val items = mutableListOf<PreExistingCartItem>()

        val directItems = resp["cartItems"]?.asArrayOrNull() ?: resp["items"]?.asArrayOrNull()
        if (directItems != null) {
            for (el in directItems) {
                val obj = el.asObjectOrNull() ?: continue
                val productId = obj["productId"]?.asStringOrNull() ?: continue
                val listingId = obj["listingId"]?.asStringOrNull() ?: ""
                val title = obj["title"]?.asStringOrNull() ?: productId
                val qty = obj["quantity"]?.asIntOrNull() ?: 0
                if (qty > 0) {
                    items.add(
                        PreExistingCartItem(
                            catalogId = productId,
                            title = title,
                            quantity = qty,
                            cartHandle = ProviderCartHandle.FlipkartMinutes(productId, listingId),
                        ),
                    )
                }
            }
            return items
        }

        val slots = resp["slots"]?.asArrayOrNull().orEmpty()
        for (slot in slots) {
            val widget = slot.asObjectOrNull()?.get("widget")?.asObjectOrNull() ?: continue
            val data = widget["data"]?.asObjectOrNull() ?: continue
            val cartItems = data["items"]?.asArrayOrNull() ?: data["cartItems"]?.asArrayOrNull() ?: continue
            for (el in cartItems) {
                val obj = el.asObjectOrNull() ?: continue
                val productId = obj["productId"]?.asStringOrNull() ?: continue
                val listingId = obj["listingId"]?.asStringOrNull() ?: ""
                val title = obj["title"]?.asStringOrNull() ?: productId
                val qty = obj["quantity"]?.asIntOrNull() ?: 0
                if (qty > 0) {
                    items.add(
                        PreExistingCartItem(
                            catalogId = productId,
                            title = title,
                            quantity = qty,
                            cartHandle = ProviderCartHandle.FlipkartMinutes(productId, listingId),
                        ),
                    )
                }
            }
        }
        return items
    }

    private fun parseCartQuote(
        response: ProviderHttpResponse,
        desiredItems: List<DesiredCartItem>,
        context: StoreContext,
    ): CartQuote? {
        if (response.statusCode !in 200..299) return null
        val root = parseJsonObject(response.body)
        if (root.isEmpty()) return null
        val resp = root["RESPONSE"]?.asObjectOrNull() ?: root
        val bill = resp["billSummary"]?.asObjectOrNull()
            ?: resp["cartSummary"]?.asObjectOrNull()
            ?: return null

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
        val fallbackSubtotal = desiredItems.sumOf { it.unitPricePaise * it.quantity }
        val mrpTotal = desiredItems.sumOf { it.mrpPaise * it.quantity }

        val itemSubtotalPaise = bill["itemTotalPaise"]?.asLongOrNull()
            ?: rupeesToPaise(bill["itemTotal"]?.asDoubleOrNull())
            ?: fallbackSubtotal
        val deliveryPaise = bill["deliveryFeePaise"]?.asLongOrNull()
            ?: rupeesToPaise(bill["deliveryFee"]?.asDoubleOrNull() ?: bill["deliveryCharge"]?.asDoubleOrNull())
            ?: 0L
        val handlingPaise = bill["handlingFeePaise"]?.asLongOrNull()
            ?: rupeesToPaise(bill["handlingFee"]?.asDoubleOrNull())
            ?: 0L
        val netPayablePaise = bill["totalPayablePaise"]?.asLongOrNull()
            ?: rupeesToPaise(bill["totalPayable"]?.asDoubleOrNull() ?: bill["totalAmount"]?.asDoubleOrNull())
            ?: (itemSubtotalPaise + deliveryPaise + handlingPaise)

        val d2rThresholdPaise = resp["d2rBasketOffer"]?.asObjectOrNull()?.get("thresholdPaise")?.asLongOrNull()
            ?: rupeesToPaise(resp["d2rBasketOffer"]?.asObjectOrNull()?.get("threshold")?.asDoubleOrNull())
            ?: httpClient.currentConfig.feeSlabs.freeDeliveryThresholdPaise
        val amountToFreeDelivery = (d2rThresholdPaise - itemSubtotalPaise).coerceAtLeast(0L)

        val config = httpClient.currentConfig
        return CartQuote(
            platformId = platformId,
            status = QuoteStatus.READY,
            quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
            lineItems = lineItems,
            itemSubtotalPaise = itemSubtotalPaise,
            mrpTotalPaise = mrpTotal,
            missingItemsCount = 0,
            fees = CartFees(
                deliveryPaise = deliveryPaise,
                handlingPaise = handlingPaise,
            ),
            freeDeliveryThresholdPaise = d2rThresholdPaise,
            amountToFreeDeliveryPaise = amountToFreeDelivery,
            netPayablePaise = netPayablePaise,
            etaMinutes = context.etaMinutes,
            checkout = CartCheckoutInfo(
                inAppWebviewReady = true,
                appHandoffSupport = config.capabilities.appHandoffSupport,
                appHandoffNote = config.capabilities.appHandoffNote,
            ),
        )
    }

    private fun defaultHeaders(): Map<String, String> = mapOf(
        "User-Agent" to USER_AGENT,
        "X-User-Agent" to X_USER_AGENT,
        "Origin" to WWW_ORIGIN,
        "Referer" to "$WWW_ORIGIN/",
        "Content-Type" to "application/json",
        "Sec-Fetch-Site" to "same-site",
    )

    private fun knobInt(name: String, default: Int): Int =
        httpClient.currentConfig.knobs[name]?.value?.asIntOrNull() ?: default

    private fun knobLong(name: String, default: Long): Long =
        httpClient.currentConfig.knobs[name]?.value?.asLongOrNull() ?: default

    private fun parseJsonObject(raw: String): JsonObject =
        runCatching { json.parseToJsonElement(raw).jsonObject }.getOrDefault(buildJsonObject {})

    private fun findIntRecursive(element: JsonElement, key: String): Int? {
        when (element) {
            is JsonObject -> {
                element[key]?.asIntOrNull()?.let { return it }
                for (value in element.values) {
                    findIntRecursive(value, key)?.let { return it }
                }
            }
            is JsonArray -> {
                for (item in element) {
                    findIntRecursive(item, key)?.let { return it }
                }
            }
            else -> Unit
        }
        return null
    }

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
        private const val PRIMARY_ORIGIN = "https://1.rome.api.flipkart.com"
        private const val SECONDARY_ORIGIN = "https://2.rome.api.flipkart.com"
        private const val WWW_ORIGIN = "https://www.flipkart.com"
        private const val HYPERLOCAL = "HYPERLOCAL"
        private const val STOREFRONT_PAGE_URI = "/flipkart-minutes-store?marketplace=HYPERLOCAL&autoSwitchAddress=true"
        private const val VIEWCART_PAGE_URI = "/viewcart?marketplace=HYPERLOCAL"
        private const val DEFAULT_CHECKOUT_URL = "https://www.flipkart.com/viewcart?marketplace=HYPERLOCAL"

        private const val SERVICEABILITY_PATH = "/api/1/location/serviceability"
        private const val LOCATION_UPDATE_PATH = "/api/4/location/update"
        private const val PAGE_FETCH_PATH = "/api/4/page/fetch?cacheFirst=false"
        private const val CART_BROWSE_PATH = "/api/5/cart/browse"
        private const val ACTION_VIEW_PATH = "/api/1/action/view"

        private const val HTTP_NOT_ACCEPTABLE = 406
        private const val MIN_UD_LENGTH = 200
        private const val DEFAULT_SEARCH_MAX_PAGES = 5
        private const val DEFAULT_SEARCH_RESULT_LIMIT = 40
        private const val DEFAULT_MUTATION_DELAY_MS = 350L
        private const val DEFAULT_MAX_DC_RETRIES = 3

        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/146.0.0.0 Mobile Safari/537.36"
        private const val X_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 FKUA/msite/0.0.3/msite/Mobile"

        private val DC_HOST_REGEX = Regex("""[12]\.rome\.api\.flipkart\.com""")
    }
}
