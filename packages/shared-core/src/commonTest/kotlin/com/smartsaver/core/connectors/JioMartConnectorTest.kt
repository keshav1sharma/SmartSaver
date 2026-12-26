package com.smartsaver.core.connectors

import com.smartsaver.core.http.CookieBridge
import com.smartsaver.core.http.ProviderHttpClient
import com.smartsaver.core.model.AddressSyncMode
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.AuthSignals
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.DeepLinks
import com.smartsaver.core.model.FeeSlabs
import com.smartsaver.core.model.KnobSpec
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.PreExistingCartPolicy
import com.smartsaver.core.model.ProviderCapabilities
import com.smartsaver.core.model.ProviderCartHandle
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.QuoteFreshness
import com.smartsaver.core.model.QuoteStatus
import com.smartsaver.core.model.RateLimits
import com.smartsaver.core.model.WarmMode
import com.smartsaver.core.session.HiddenWebViewWarmer
import com.smartsaver.core.session.ProviderSessionGate
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JioMartConnectorTest {

    private class InMemoryCookieBridge(
        initialCookies: MutableMap<String, String> = mutableMapOf(),
    ) : CookieBridge {
        val cookies = initialCookies

        override suspend fun getCookieHeader(url: String): String? =
            cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }.ifBlank { null }

        override suspend fun persistSetCookies(url: String, setCookieHeaders: List<String>) {
            for (header in setCookieHeaders) {
                val pair = header.substringBefore(";").trim()
                val idx = pair.indexOf('=')
                if (idx > 0) {
                    val name = pair.substring(0, idx).trim()
                    val value = pair.substring(idx + 1).trim()
                    if (header.contains("Max-Age=0", ignoreCase = true) || value.isEmpty()) {
                        cookies.remove(name)
                    } else {
                        cookies[name] = value
                    }
                }
            }
        }

        override suspend fun snapshot(origin: String): String = cookies.toString()
    }

    private class NoOpWarmer : HiddenWebViewWarmer {
        override suspend fun warm(platformId: PlatformId, origin: String, timeoutMs: Long) = Unit
        override suspend fun dispose(platformId: PlatformId) = Unit
        override suspend fun disposeAll() = Unit
    }

    private fun jiomartConfig(): ProviderConfig = ProviderConfig(
        schemaVersion = 1,
        platformId = PlatformId.JIOMART,
        publishSeq = 1L,
        minClientVersion = "1.0.0",
        enabled = true,
        allowedOrigins = listOf("https://www.jiomart.com"),
        capabilities = ProviderCapabilities(
            guestSearch = true,
            warmMode = WarmMode.NATIVE_HTTP_SEED,
            addressSyncMode = AddressSyncMode.HEADER,
            cartTransferMode = CartTransferMode.SERVER_REST,
            appHandoffSupport = AppHandoffSupport.HOME_WITH_TIP,
            appHandoffNote = "Open JioMart to review your synced basket and complete payment.",
            supportsReadOnlyCartPoll = true,
        ),
        feeSlabs = FeeSlabs(
            minOrderPaise = 9900L,
            freeDeliveryThresholdPaise = 9900L,
            baseDeliveryFeePaise = 2500L,
            smallCartThresholdPaise = 9900L,
            smallCartFeePaise = 0L,
            handlingFeePaise = 0L,
        ),
        knobs = mapOf(
            "searchPageSize" to KnobSpec(value = JsonPrimitive(40), type = "int"),
            "cartMaxAttempts" to KnobSpec(value = JsonPrimitive(3), type = "int"),
            "cartRetryDelayMs" to KnobSpec(value = JsonPrimitive(0), type = "int"),
        ),
        rateLimits = RateLimits(
            maxConcurrentRequests = 2,
            searchCooldownMs = 1000L,
            challengeCooldownMs = 60_000L,
        ),
        authSignals = AuthSignals(
            expiredHttpStatuses = listOf(401),
            expiredBodySubstrings = emptyList(),
            detectHtmlOnJson = true,
            challengedHttpStatuses = listOf(202, 403, 429),
            upgradeRequiredStatuses = listOf(426),
        ),
        deepLinks = DeepLinks(
            fallbackWebUrl = "https://www.jiomart.com/checkout/cart",
        ),
    )

    private val samplePin = DeliveryPin(
        addressId = "jio-addr-1",
        label = "Home",
        lat = 12.9715987,
        lng = 77.5945627,
        pincode = "560001",
        formattedAddress = "MG Road, Bengaluru",
        city = "Bengaluru",
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun TestScope.mockHttpClient(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): HttpClient = HttpClient(MockEngine) {
        engine {
            dispatcher = UnconfinedTestDispatcher(testScheduler)
            addHandler(handler)
        }
    }

    @Test
    fun deliveryPromiseAndVertexGuestSearchHydrateJioMartHandles() = runTest {
        val cookieBridge = InMemoryCookieBridge()
        var seedCalls = 0

        val client = mockHttpClient { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/logistics/v1.0/delivery-promise") -> respond(
                    content = """
                        {
                          "journey_wise_promise": [
                            {
                              "journey": "quickcommerce",
                              "delivery_promise": {
                                "code": "JIO_STORE_7",
                                "open": true,
                                "is_accepting_order": true,
                                "timings": { "eta_minutes": 14 }
                              }
                            }
                          ],
                          "meta": {
                            "mbv_config": { "minBasketValue": 99.0 }
                          }
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/ext/vertex/application/api/v1.0/products") -> respond(
                    content = """
                        {
                          "items": [
                            {
                              "uid": "490001234",
                              "name": "Amul Taaza Toned Milk",
                              "brand": { "name": "Amul" },
                              "slug": "amul-taaza-milk-500ml",
                              "seller_id": "42",
                              "article_id": "ART_500",
                              "sizes": [{ "value": "500ML" }],
                              "effective": 28.0,
                              "marked": 30.0,
                              "sellable": true
                            }
                          ]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }

        val sessionGate = ProviderSessionGate(
            warmer = NoOpWarmer(),
            nativeHttpSeed = { _, _ -> seedCalls += 1 },
        )
        val connector = JioMartConnector(
            httpClient = ProviderHttpClient(jiomartConfig(), client, cookieBridge),
            sessionGate = sessionGate,
            cookieBridge = cookieBridge,
        )

        val ctx = connector.checkServiceabilityAndEta(samplePin)
        assertEquals(1, seedCalls)
        assertTrue(ctx.isServiceable)
        assertEquals("JIO_STORE_7", ctx.darkStoreId)
        assertEquals(14, ctx.etaMinutes)
        assertEquals(9900L, ctx.minOrderPaise)

        val offers = connector.search("milk", ctx, samplePin)
        assertEquals(1, offers.size)
        val offer = offers.first()
        assertEquals(2800L, offer.pricePaise)
        assertEquals(3000L, offer.mrpPaise)
        assertEquals(
            ProviderCartHandle.JioMart(
                itemId = "490001234",
                itemSize = "500ML",
                sellerId = "42",
                slug = "amul-taaza-milk-500ml",
                articleId = "ART_500",
            ),
            offer.cartHandle,
        )
    }

    @Test
    fun silentSessionRefreshAndOverLimitQtyStepDown() = runTest {
        val cookieBridge = InMemoryCookieBridge(
            mutableMapOf(
                "f.session" to "expired-session",
                "R.session" to "valid-refresh-token",
            ),
        )
        var refreshCalled = false
        val postQuantities = mutableListOf<Int>()

        val client = mockHttpClient { request ->
            val path = request.url.encodedPath
            val cookieHeader = request.headers[HttpHeaders.Cookie].orEmpty()
            when {
                path.endsWith("/authentication/v1.0/token/refresh") -> {
                    refreshCalled = true
                    respond(
                        content = """{"refreshed":true}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf("application/json"),
                            HttpHeaders.SetCookie to listOf("f.session=fresh-session; Path=/; Secure"),
                        ),
                    )
                }
                path.endsWith("/cart/v1.0/detail") && request.method == HttpMethod.Get -> {
                    if (!cookieHeader.contains("f.session=fresh-session")) {
                        respond(
                            content = """{"error":"unauthorized"}""",
                            status = HttpStatusCode.Unauthorized,
                            headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                        )
                    } else {
                        respond(
                            content = """
                                {
                                  "items": [],
                                  "breakup_values": {
                                    "raw": {
                                      "subtotal": 56.0,
                                      "delivery_charge": 25.0,
                                      "total": 81.0
                                    }
                                  }
                                }
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                        )
                    }
                }
                path.endsWith("/cart/v1.0/detail") && request.method == HttpMethod.Post -> {
                    val bodyText = (request.body as? TextContent)?.text ?: request.body.toString()
                    val qtyMatch = Regex(""""quantity":(\d+)""").find(bodyText)
                    val qty = qtyMatch?.groupValues?.get(1)?.toInt() ?: 0
                    postQuantities.add(qty)
                    if (qty > 2) {
                        respond(
                            content = """{"error":"OverLimit","max_qty":2}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                        )
                    } else {
                        respond(
                            content = """{"status":"ok"}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                        )
                    }
                }
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }

        val connector = JioMartConnector(
            httpClient = ProviderHttpClient(jiomartConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = NoOpWarmer()),
            cookieBridge = cookieBridge,
        )

        val ctx = StoreContext(PlatformId.JIOMART, samplePin.addressId, darkStoreId = "JIO_STORE_7", etaMinutes = 14)
        val desired = listOf(
            DesiredCartItem(
                catalogId = "490001234",
                title = "Amul Taaza Toned Milk",
                quantity = 5,
                unitPricePaise = 2800L,
                mrpPaise = 3000L,
                cartHandle = ProviderCartHandle.JioMart("490001234", "500ML", "42", "amul-taaza", "ART_500"),
            ),
        )

        assertNull(connector.fetchLiveBill(desired, AccountPreferences(), ctx, samplePin))
        assertFalse(refreshCalled)

        val emptySync = connector.syncCheckoutCart(emptyList(), PreExistingCartPolicy.REPLACED, null, ctx, samplePin)
        assertFalse(emptySync.synced)
        assertEquals(PreExistingCartPolicy.UNTOUCHED, emptySync.appliedPolicy)

        val syncResult = connector.syncCheckoutCart(desired, PreExistingCartPolicy.REPLACED, null, ctx, samplePin)
        assertTrue(refreshCalled)
        assertEquals("fresh-session", cookieBridge.cookies["f.session"])
        assertEquals(listOf(5, 2), postQuantities)
        assertTrue(syncResult.synced)
        val quote = syncResult.quote
        assertNotNull(quote)
        assertEquals(QuoteStatus.READY, quote.status)
        assertEquals(QuoteFreshness.LIVE_CART_BILL, quote.quoteFreshness)
        assertEquals(5600L, quote.itemSubtotalPaise)
        assertEquals(2500L, quote.fees.deliveryPaise)
        assertEquals(8100L, quote.netPayablePaise)
        assertEquals(1, quote.lineItems.size)
        assertEquals(2, quote.lineItems.first().quantity)
        assertEquals(6000L, quote.mrpTotalPaise)
        assertEquals(0, quote.missingItemsCount)

        val ledger = assertNotNull(syncResult.updatedLedger)
        assertTrue(connector.revertShadowCart(ledger, ctx, samplePin))
    }

    @Test
    fun overLimitToZeroMarksPartialOosAndNon2xxDetailReturnsNullQuote() = runTest {
        val cookieBridge = InMemoryCookieBridge(mutableMapOf("f.session" to "fresh-session"))
        val client = mockHttpClient { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/cart/v1.0/detail") && request.method == HttpMethod.Get -> respond(
                    content = """
                        {
                          "items": [],
                          "breakup_values": {
                            "raw": { "subtotal": 0.0, "delivery_charge": 0.0, "total": 0.0 }
                          }
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/cart/v1.0/detail") && request.method == HttpMethod.Post -> respond(
                    content = """{"error":"OverLimit"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }

        val connector = JioMartConnector(
            httpClient = ProviderHttpClient(jiomartConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = NoOpWarmer()),
            cookieBridge = cookieBridge,
        )
        val ctx = StoreContext(PlatformId.JIOMART, samplePin.addressId)
        val desired = listOf(
            DesiredCartItem(
                catalogId = "490001234",
                title = "Amul Taaza Toned Milk",
                quantity = 1,
                unitPricePaise = 2800L,
                mrpPaise = 3000L,
                cartHandle = ProviderCartHandle.JioMart("490001234", "500ML", "42", "amul-taaza", "ART_500"),
            ),
        )

        val oosResult = connector.syncCheckoutCart(desired, PreExistingCartPolicy.REPLACED, null, ctx, samplePin)
        assertTrue(oosResult.synced)
        val oosQuote = assertNotNull(oosResult.quote)
        assertEquals(QuoteStatus.PARTIAL_OOS, oosQuote.status)
        assertEquals(1, oosQuote.missingItemsCount)
        assertEquals(0, oosQuote.lineItems.first().quantity)

        var getCount = 0
        val errClient = mockHttpClient { request ->
            if (request.method == HttpMethod.Get) {
                getCount += 1
                if (getCount == 1) {
                    respond("""{"items":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType to listOf("application/json")))
                } else {
                    respond("""{"error":"server error"}""", HttpStatusCode.InternalServerError, headersOf(HttpHeaders.ContentType to listOf("application/json")))
                }
            } else {
                respond("""{"status":"ok"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType to listOf("application/json")))
            }
        }
        val errConnector = JioMartConnector(
            httpClient = ProviderHttpClient(jiomartConfig(), errClient, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = NoOpWarmer()),
            cookieBridge = cookieBridge,
        )
        val errResult = errConnector.syncCheckoutCart(desired, PreExistingCartPolicy.REPLACED, null, ctx, samplePin)
        assertFalse(errResult.synced)
        assertNull(errResult.quote)
    }

    @Test
    fun searchResolvesMissingDarkStoreIdAndSkipsVertexWhenUnavailable() = runTest {
        val cookieBridge = InMemoryCookieBridge()
        var deliveryPromiseCalls = 0
        var vertexCalls = 0

        val unresolvableClient = mockHttpClient { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/logistics/v1.0/delivery-promise") -> {
                    deliveryPromiseCalls += 1
                    respond(
                        content = """{"error":"Invalid authorization token"}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                    )
                }
                path.endsWith("/ext/vertex/application/api/v1.0/products") -> {
                    vertexCalls += 1
                    respond("{}", HttpStatusCode.BadRequest)
                }
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }
        val unresolvableConnector = JioMartConnector(
            httpClient = ProviderHttpClient(jiomartConfig(), unresolvableClient, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = NoOpWarmer()),
            cookieBridge = cookieBridge,
        )
        val blankCtx = StoreContext(PlatformId.JIOMART, samplePin.addressId, darkStoreId = null)
        val emptyOffers = unresolvableConnector.search("Amul Taaza", blankCtx, samplePin)
        assertTrue(emptyOffers.isEmpty())
        assertEquals(1, deliveryPromiseCalls)
        assertEquals(0, vertexCalls)

        var seenFilter = ""
        val resolvableClient = mockHttpClient { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/logistics/v1.0/delivery-promise") -> respond(
                    content = """
                        {
                          "journey_wise_promise": [
                            {
                              "journey": "quickcommerce",
                              "delivery_promise": { "code": "JIO_RESOLVED_9", "open": true, "is_accepting_order": true }
                            }
                          ]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/ext/vertex/application/api/v1.0/products") -> {
                    seenFilter = request.url.parameters["f"].orEmpty()
                    respond(
                        content = """{"items":[{"uid":"4901","name":"Amul Taaza","effective":28.0,"marked":30.0,"sellable":true}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                    )
                }
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }
        val resolvableConnector = JioMartConnector(
            httpClient = ProviderHttpClient(jiomartConfig(), resolvableClient, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = NoOpWarmer()),
            cookieBridge = cookieBridge,
        )
        val offers = resolvableConnector.search("Amul Taaza", blankCtx, samplePin)
        assertEquals(1, offers.size)
        assertEquals("journey:quickcommerce:::store_ids:JIO_RESOLVED_9", seenFilter)
    }
}
