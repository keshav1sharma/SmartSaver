package com.smartsaver.core.connectors

import com.smartsaver.core.http.CookieBridge
import com.smartsaver.core.http.ProviderHttpClient
import com.smartsaver.core.http.ProviderHttpException
import com.smartsaver.core.model.AddressSyncMode
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.AuthSignals
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.DeepLinks
import com.smartsaver.core.model.FailoverConfig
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
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FlipkartMinutesConnectorTest {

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

    private class RecordingWarmer : HiddenWebViewWarmer {
        var warmCalls = 0
        override suspend fun warm(platformId: PlatformId, origin: String, timeoutMs: Long) {
            warmCalls += 1
        }
        override suspend fun dispose(platformId: PlatformId) = Unit
        override suspend fun disposeAll() = Unit
    }

    private fun flipkartConfig(): ProviderConfig = ProviderConfig(
        schemaVersion = 1,
        platformId = PlatformId.FLIPKART_MINUTES,
        publishSeq = 1L,
        minClientVersion = "1.0.0",
        enabled = true,
        allowedOrigins = listOf(
            "https://www.flipkart.com",
            "https://1.rome.api.flipkart.com",
            "https://2.rome.api.flipkart.com",
        ),
        capabilities = ProviderCapabilities(
            guestSearch = true,
            warmMode = WarmMode.HIDDEN_WEBVIEW,
            addressSyncMode = AddressSyncMode.API,
            cartTransferMode = CartTransferMode.SERVER_REST,
            appHandoffSupport = AppHandoffSupport.HOME_WITH_TIP,
            appHandoffNote = "Open Flipkart and tap Minutes to view your synced basket.",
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
            "searchMaxPages" to KnobSpec(value = JsonPrimitive(2), type = "int"),
            "searchResultLimit" to KnobSpec(value = JsonPrimitive(20), type = "int"),
            "cartMutationDelayMs" to KnobSpec(value = JsonPrimitive(0), type = "int"),
            "maxDcRetries" to KnobSpec(value = JsonPrimitive(3), type = "int"),
        ),
        rateLimits = RateLimits(
            maxConcurrentRequests = 2,
            searchCooldownMs = 1000L,
            challengeCooldownMs = 60_000L,
        ),
        authSignals = AuthSignals(
            expiredHttpStatuses = listOf(401),
            expiredBodySubstrings = listOf("locationNotSet"),
            detectHtmlOnJson = true,
            challengedHttpStatuses = listOf(202, 403, 429),
            upgradeRequiredStatuses = listOf(426),
        ),
        failover = FailoverConfig(
            triggerStatuses = listOf(406),
            triggerBodySubstrings = listOf("dc change"),
            retryOrigins = listOf(
                "https://1.rome.api.flipkart.com",
                "https://2.rome.api.flipkart.com",
            ),
        ),
        deepLinks = DeepLinks(
            fallbackWebUrl = "https://www.flipkart.com/viewcart?marketplace=HYPERLOCAL",
        ),
    )

    private val samplePin = DeliveryPin(
        addressId = "addr-fk-1",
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
    fun ensureUdAndGuestSearchHydratesOffersInIntegerPaise() = runTest {
        val cookieBridge = InMemoryCookieBridge()
        val warmer = RecordingWarmer()
        val requestedUrls = mutableListOf<String>()
        val mintedUd = "ud_" + "a".repeat(210)

        val client = mockHttpClient { request ->
            val url = request.url.toString()
            requestedUrls.add(url)
            when {
                url.endsWith("/api/4/location/update") -> respond(
                    content = """{"RESPONSE":{"currentPincode":"560001","SESSION":{"isLoggedIn":false}}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf("application/json"),
                        HttpHeaders.SetCookie to listOf("ud=$mintedUd; Path=/; Secure"),
                    ),
                )
                url.contains("/api/4/page/fetch") -> respond(
                    content = """
                        {
                          "RESPONSE": {
                            "hasMorePages": false,
                            "slots": [
                              {
                                "widget": {
                                  "data": {
                                    "products": [
                                      {
                                        "productInfo": {
                                          "value": {
                                            "productId": "PROD_AMUL_1",
                                            "listingId": "LST_AMUL_1",
                                            "titles": {
                                              "title": "Amul Taaza Milk",
                                              "superTitle": "Amul",
                                              "subtitle": "500 ml"
                                            },
                                            "pricing": {
                                              "finalPrice": { "value": 28.0 },
                                              "mrp": { "value": 30.0 }
                                            },
                                            "availability": { "displayState": "IN_STOCK" }
                                          }
                                        }
                                      }
                                    ]
                                  }
                                }
                              }
                            ]
                          }
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                else -> respond(
                    content = "{}",
                    status = HttpStatusCode.NotFound,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
            }
        }

        val connector = FlipkartMinutesConnector(
            httpClient = ProviderHttpClient(flipkartConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = warmer),
            cookieBridge = cookieBridge,
        )

        val context = StoreContext(PlatformId.FLIPKART_MINUTES, samplePin.addressId, isServiceable = true)
        val offers = connector.search("milk", context, samplePin)

        assertEquals(1, warmer.warmCalls)
        assertEquals(1, offers.size)
        val offer = offers.first()
        assertEquals("PROD_AMUL_1", offer.catalogId)
        assertEquals(2800L, offer.pricePaise)
        assertEquals(3000L, offer.mrpPaise)
        assertEquals(ProviderCartHandle.FlipkartMinutes("PROD_AMUL_1", "LST_AMUL_1"), offer.cartHandle)
        assertTrue(requestedUrls.any { it.endsWith("/api/4/location/update") })
        assertEquals(mintedUd, cookieBridge.cookies["ud"])
    }

    @Test
    fun failoverFrom1RomeTo2RomeOn406DcChange() = runTest {
        val cookieBridge = InMemoryCookieBridge()
        val warmer = RecordingWarmer()
        val seenHosts = mutableListOf<String>()

        val client = mockHttpClient { request ->
            val host = request.url.host
            seenHosts.add(host)
            if (host == "1.rome.api.flipkart.com") {
                respond(
                    content = """{"RESPONSE":{"dcChangeHost":"2.rome.api.flipkart.com","message":"dc change"}}""",
                    status = HttpStatusCode.NotAcceptable,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
            } else {
                when {
                    request.url.encodedPath.endsWith("/api/1/location/serviceability") -> respond(
                        content = """{"RESPONSE":{"serviceable":true,"storeId":"FKM_BLR_1"}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                    )
                    request.url.encodedPath.endsWith("/api/4/location/update") -> respond(
                        content = """{"RESPONSE":{"currentPincode":"560001"}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf("application/json"),
                            HttpHeaders.SetCookie to listOf("ud=${"u".repeat(205)}; Path=/; Secure"),
                        ),
                    )
                    else -> respond(
                        content = """{"RESPONSE":{"slaInSec":540,"storeId":"FKM_BLR_1"}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                    )
                }
            }
        }

        val connector = FlipkartMinutesConnector(
            httpClient = ProviderHttpClient(flipkartConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = warmer),
            cookieBridge = cookieBridge,
        )

        val ctx = connector.checkServiceabilityAndEta(samplePin)
        assertTrue(ctx.isServiceable)
        assertEquals(9, ctx.etaMinutes)
        assertEquals("FKM_BLR_1", ctx.darkStoreId)
        assertEquals("1.rome.api.flipkart.com", seenHosts.first())
        assertTrue(seenHosts.drop(1).all { it == "2.rome.api.flipkart.com" })
    }

    @Test
    fun rejectsNonAllowlistedDcChangeHost() = runTest {
        val cookieBridge = InMemoryCookieBridge()
        val client = mockHttpClient {
            respond(
                content = """{"RESPONSE":{"dcChangeHost":"evil.example.com","message":"dc change"}}""",
                status = HttpStatusCode.NotAcceptable,
                headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
            )
        }

        val connector = FlipkartMinutesConnector(
            httpClient = ProviderHttpClient(flipkartConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )

        assertFailsWith<ProviderHttpException.OriginRejected> {
            connector.checkServiceabilityAndEta(samplePin)
        }
    }

    @Test
    fun fetchLiveBillMakesZeroHttpWritesAndSyncRefusesEmptyItems() = runTest {
        var httpCalls = 0
        val cookieBridge = InMemoryCookieBridge()
        val client = mockHttpClient {
            httpCalls += 1
            respond("{}", HttpStatusCode.OK)
        }

        val connector = FlipkartMinutesConnector(
            httpClient = ProviderHttpClient(flipkartConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )

        val context = StoreContext(PlatformId.FLIPKART_MINUTES, samplePin.addressId, etaMinutes = 10)
        val desired = listOf(
            DesiredCartItem(
                catalogId = "PROD_1",
                title = "Amul Milk",
                quantity = 1,
                unitPricePaise = 2800L,
                mrpPaise = 3000L,
                cartHandle = ProviderCartHandle.FlipkartMinutes("PROD_1", "LST_1"),
            ),
        )

        val liveBill = connector.fetchLiveBill(desired, AccountPreferences(), context, samplePin)
        assertNull(liveBill)
        assertEquals(0, httpCalls)

        val emptySync = connector.syncCheckoutCart(
            items = emptyList(),
            policy = PreExistingCartPolicy.REPLACED,
            ledger = null,
            context = context,
            pin = samplePin,
        )
        assertFalse(emptySync.synced)
        assertEquals(PreExistingCartPolicy.UNTOUCHED, emptySync.appliedPolicy)
        assertNotNull(emptySync.errorMessage)
        assertEquals(0, httpCalls)
    }

    @Test
    fun syncCheckoutCartMutatesAndParsesLiveCartBill() = runTest {
        val cookieBridge = InMemoryCookieBridge(mutableMapOf("ud" to "u".repeat(210)))
        val calls = mutableListOf<String>()

        val client = mockHttpClient { request ->
            val path = request.url.encodedPath
            calls.add("${request.method.value} $path")
            when {
                path.endsWith("/api/4/location/update") -> respond(
                    content = """{"RESPONSE":{"currentPincode":"560001"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf("application/json"),
                        HttpHeaders.SetCookie to listOf("ud=${"u".repeat(210)}; Path=/; Secure"),
                    ),
                )
                path.endsWith("/api/4/page/fetch") -> respond(
                    content = """
                        {
                          "RESPONSE": {
                            "cartItems": [],
                            "d2rBasketOffer": { "threshold": 99.0 },
                            "billSummary": {
                              "itemTotal": 56.0,
                              "deliveryFee": 25.0,
                              "totalPayable": 81.0
                            }
                          }
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/api/5/cart/browse") -> respond(
                    content = """{"RESPONSE":{"status":"OK"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                else -> respond(
                    content = """{"RESPONSE":{"actionSuccess":true}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
            }
        }

        val connector = FlipkartMinutesConnector(
            httpClient = ProviderHttpClient(flipkartConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )

        val context = StoreContext(PlatformId.FLIPKART_MINUTES, samplePin.addressId, etaMinutes = 11)
        val desired = listOf(
            DesiredCartItem(
                catalogId = "PROD_1",
                title = "Amul Milk",
                quantity = 2,
                unitPricePaise = 2800L,
                mrpPaise = 3000L,
                cartHandle = ProviderCartHandle.FlipkartMinutes("PROD_1", "LST_1"),
            ),
        )

        val result = connector.syncCheckoutCart(desired, PreExistingCartPolicy.REPLACED, null, context, samplePin)
        assertTrue(result.synced)
        val quote = result.quote
        assertNotNull(quote)
        assertEquals(QuoteStatus.READY, quote.status)
        assertEquals(QuoteFreshness.LIVE_CART_BILL, quote.quoteFreshness)
        assertEquals(5600L, quote.itemSubtotalPaise)
        assertEquals(2500L, quote.fees.deliveryPaise)
        assertEquals(8100L, quote.netPayablePaise)
        assertEquals(4300L, quote.amountToFreeDeliveryPaise)
        assertTrue(calls.any { it == "POST /api/5/cart/browse" })

        val handoff = connector.buildCheckoutHandoff(result, context)
        assertEquals(AppHandoffSupport.HOME_WITH_TIP, handoff.appHandoffSupport)
        assertEquals("https://www.flipkart.com/viewcart?marketplace=HYPERLOCAL", handoff.checkoutUrl)
    }

    @Test
    fun replacedPolicyRemovesPreExistingItemsAndRevertShadowCartRestores() = runTest {
        val cookieBridge = InMemoryCookieBridge(mutableMapOf("ud" to "u".repeat(210)))
        val calls = mutableListOf<String>()
        var viewCartCount = 0

        val client = mockHttpClient { request ->
            val path = request.url.encodedPath
            calls.add("${request.method.value} $path")
            when {
                path.endsWith("/api/4/location/update") -> respond(
                    content = """{"RESPONSE":{"currentPincode":"560001"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf("application/json"),
                        HttpHeaders.SetCookie to listOf("ud=${"u".repeat(210)}; Path=/; Secure"),
                    ),
                )
                path.endsWith("/api/4/page/fetch") -> {
                    viewCartCount += 1
                    val body = if (viewCartCount == 1) {
                        """{"RESPONSE":{"cartItems":[{"productId":"OLD_PROD","listingId":"OLD_LST","title":"Old Item","quantity":1}]}}"""
                    } else {
                        """{"RESPONSE":{"billSummary":{"itemTotal":28.0,"deliveryFee":25.0,"totalPayable":53.0}}}"""
                    }
                    respond(
                        content = body,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                    )
                }
                path.endsWith("/api/1/action/view") -> respond(
                    content = """{"RESPONSE":{"actionSuccess":true}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/api/5/cart/browse") -> respond(
                    content = """{"RESPONSE":{"status":"OK"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }

        val connector = FlipkartMinutesConnector(
            httpClient = ProviderHttpClient(flipkartConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )

        val context = StoreContext(PlatformId.FLIPKART_MINUTES, samplePin.addressId, etaMinutes = 10)
        val desired = listOf(
            DesiredCartItem(
                catalogId = "PROD_NEW",
                title = "Amul Milk",
                quantity = 1,
                unitPricePaise = 2800L,
                mrpPaise = 3000L,
                cartHandle = ProviderCartHandle.FlipkartMinutes("PROD_NEW", "LST_NEW"),
            ),
        )

        val syncResult = connector.syncCheckoutCart(desired, PreExistingCartPolicy.REPLACED, null, context, samplePin)
        assertTrue(syncResult.synced)
        assertEquals(1, syncResult.existingCartItems.size)
        assertTrue(calls.any { it == "POST /api/1/action/view" })
        assertTrue(calls.any { it == "POST /api/5/cart/browse" })

        val ledger = assertNotNull(syncResult.updatedLedger)
        calls.clear()
        assertTrue(connector.revertShadowCart(ledger, context, samplePin))
        assertTrue(calls.any { it == "POST /api/1/action/view" })
        assertTrue(calls.any { it == "POST /api/5/cart/browse" })
    }

    @Test
    fun non2xxViewCartDoesNotFabricateReadyQuoteAndExhaustedDcRetriesThrow() = runTest {
        val cookieBridge = InMemoryCookieBridge(mutableMapOf("ud" to "u".repeat(210)))
        val client = mockHttpClient { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/api/4/location/update") -> respond(
                    content = """{"RESPONSE":{"currentPincode":"560001"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf("application/json"),
                        HttpHeaders.SetCookie to listOf("ud=${"u".repeat(210)}; Path=/; Secure"),
                    ),
                )
                path.endsWith("/api/4/page/fetch") -> respond(
                    content = """{"error":"upstream error"}""",
                    status = HttpStatusCode.InternalServerError,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                else -> respond(
                    content = """{"RESPONSE":{"status":"OK"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
            }
        }

        val connector = FlipkartMinutesConnector(
            httpClient = ProviderHttpClient(flipkartConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )
        val context = StoreContext(PlatformId.FLIPKART_MINUTES, samplePin.addressId)
        val desired = listOf(
            DesiredCartItem(
                catalogId = "PROD_1",
                title = "Amul Milk",
                quantity = 1,
                unitPricePaise = 2800L,
                mrpPaise = 3000L,
                cartHandle = ProviderCartHandle.FlipkartMinutes("PROD_1", "LST_1"),
            ),
        )

        val syncResult = connector.syncCheckoutCart(desired, PreExistingCartPolicy.REPLACED, null, context, samplePin)
        assertFalse(syncResult.synced)
        assertNull(syncResult.quote)

        val always406Client = mockHttpClient {
            respond(
                content = """{"RESPONSE":{"dcChangeHost":"2.rome.api.flipkart.com","message":"dc change"}}""",
                status = HttpStatusCode.NotAcceptable,
                headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
            )
        }
        val failingConnector = FlipkartMinutesConnector(
            httpClient = ProviderHttpClient(flipkartConfig(), always406Client, InMemoryCookieBridge()),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = InMemoryCookieBridge(),
        )
        assertFailsWith<IllegalStateException> {
            failingConnector.checkServiceabilityAndEta(samplePin)
        }
    }

    @Test
    fun hyperlocalPreviewRedirectTriggersSingleUdRefreshAndParsesOffers() = runTest {
        val cookieBridge = InMemoryCookieBridge(mutableMapOf("ud" to "u".repeat(210)))
        var locationUpdateCalls = 0
        var pageFetchCalls = 0

        val client = mockHttpClient { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/api/4/location/update") -> {
                    locationUpdateCalls += 1
                    respond(
                        content = """{"RESPONSE":{"currentPincode":"560001"}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf("application/json"),
                            HttpHeaders.SetCookie to listOf("ud=${"v".repeat(210)}; Path=/; Secure"),
                        ),
                    )
                }
                path.endsWith("/api/4/page/fetch") -> {
                    pageFetchCalls += 1
                    val content = if (pageFetchCalls == 1) {
                        """
                            {
                              "RESPONSE": {
                                "pageMeta": {
                                  "redirectionObject": {
                                    "statusCode": 302,
                                    "url": "https://www.flipkart.com/hyperlocal-preview-page?marketplace=HYPERLOCAL",
                                    "redirectionAction": {
                                      "params": {
                                        "screenName": "HYPERLOCAL_PREVIEW_PAGE",
                                        "marketplace": "HYPERLOCAL"
                                      }
                                    }
                                  }
                                },
                                "slots": []
                              }
                            }
                        """.trimIndent()
                    } else {
                        """
                            {
                              "RESPONSE": {
                                "hasMorePages": false,
                                "slots": [
                                  {
                                    "widget": {
                                      "data": {
                                        "products": [
                                          {
                                            "productInfo": {
                                              "value": {
                                                "productId": "PROD_RETRY_1",
                                                "listingId": "LST_RETRY_1",
                                                "titles": {
                                                  "title": "Amul Taaza Milk",
                                                  "superTitle": "Amul",
                                                  "subtitle": "500 ml"
                                                },
                                                "pricing": {
                                                  "finalPrice": { "value": 29.0 },
                                                  "mrp": { "value": 30.0 }
                                                },
                                                "availability": { "displayState": "IN_STOCK" }
                                              }
                                            }
                                          }
                                        ]
                                      }
                                    }
                                  }
                                ]
                              }
                            }
                        """.trimIndent()
                    }
                    respond(
                        content = content,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                    )
                }
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }

        val connector = FlipkartMinutesConnector(
            httpClient = ProviderHttpClient(flipkartConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )

        val context = StoreContext(PlatformId.FLIPKART_MINUTES, samplePin.addressId, isServiceable = true)
        val offers = connector.search("Amul Taaza", context, samplePin)

        assertEquals(2, locationUpdateCalls)
        assertEquals(2, pageFetchCalls)
        assertEquals(1, offers.size)
        assertEquals("PROD_RETRY_1", offers.first().catalogId)
        assertEquals(2900L, offers.first().pricePaise)
        assertEquals("v".repeat(210), cookieBridge.cookies["ud"])
    }
}
