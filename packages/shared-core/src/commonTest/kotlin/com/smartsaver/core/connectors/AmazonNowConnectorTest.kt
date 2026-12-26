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
import io.ktor.http.HttpStatusCode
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

class AmazonNowConnectorTest {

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

    private fun amazonConfig(): ProviderConfig = ProviderConfig(
        schemaVersion = 1,
        platformId = PlatformId.AMAZON_NOW,
        publishSeq = 1L,
        minClientVersion = "1.0.0",
        enabled = true,
        allowedOrigins = listOf("https://www.amazon.in"),
        capabilities = ProviderCapabilities(
            guestSearch = false,
            warmMode = WarmMode.HIDDEN_WEBVIEW,
            addressSyncMode = AddressSyncMode.GLOW_SAVED_ADDRESS,
            cartTransferMode = CartTransferMode.SERVER_REST,
            appHandoffSupport = AppHandoffSupport.HOME_WITH_TIP,
            appHandoffNote = "Open Amazon and tap Amazon Now to review your synced cart.",
            supportsReadOnlyCartPoll = true,
        ),
        feeSlabs = FeeSlabs(
            minOrderPaise = 9900L,
            freeDeliveryThresholdPaise = 19900L,
            baseDeliveryFeePaise = 2500L,
            smallCartThresholdPaise = 9900L,
            smallCartFeePaise = 2000L,
            handlingFeePaise = 0L,
        ),
        knobs = mapOf(
            "brandId" to KnobSpec(value = JsonPrimitive("qqfsWw9RkO"), type = "regex"),
            "searchPages" to KnobSpec(value = JsonPrimitive(1), type = "int"),
            "cartMutationDelayMs" to KnobSpec(value = JsonPrimitive(0), type = "int"),
        ),
        rateLimits = RateLimits(
            maxConcurrentRequests = 2,
            searchCooldownMs = 1000L,
            challengeCooldownMs = 60_000L,
        ),
        authSignals = AuthSignals(
            expiredHttpStatuses = listOf(401, 403),
            expiredBodySubstrings = listOf("Sign in to Amazon to continue"),
            detectHtmlOnJson = true,
            challengedHttpStatuses = listOf(202, 429),
            upgradeRequiredStatuses = listOf(426),
        ),
        deepLinks = DeepLinks(
            fallbackWebUrl = "https://www.amazon.in/tez/browse",
        ),
    )

    private val samplePin = DeliveryPin(
        addressId = "amzn-addr-1",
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
    fun missingAtAcbinCookieReturnsAuthRequiredWithoutNetworkCalls() = runTest {
        var networkCalls = 0
        val cookieBridge = InMemoryCookieBridge()
        val client = mockHttpClient {
            networkCalls += 1
            respond("{}", HttpStatusCode.OK)
        }

        val connector = AmazonNowConnector(
            httpClient = ProviderHttpClient(amazonConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )

        val ctx = connector.checkServiceabilityAndEta(samplePin)
        assertFalse(ctx.isServiceable)
        assertEquals("true", ctx.providerMetadata["auth_required"])
        assertEquals(0, networkCalls)
        assertTrue(connector.search("milk", ctx, samplePin).isEmpty())
        assertEquals(0, networkCalls)
    }

    @Test
    fun htmlOn200LoginPageTriggersCleanSessionExpiredHandling() = runTest {
        val cookieBridge = InMemoryCookieBridge(mutableMapOf("at-acbin" to "Atza|token"))
        val client = mockHttpClient {
            respond(
                content = "<!DOCTYPE html><html><body>Sign in to Amazon to continue</body></html>",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType to listOf("text/html")),
            )
        }

        val connector = AmazonNowConnector(
            httpClient = ProviderHttpClient(amazonConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )

        val ctx = connector.checkServiceabilityAndEta(samplePin)
        assertFalse(ctx.isServiceable)
        assertEquals("true", ctx.providerMetadata["auth_required"])
        assertEquals("true", ctx.providerMetadata["session_expired"])
    }

    @Test
    fun glowCsrfAddressSyncAndServiceabilityCheckSucceed() = runTest {
        val cookieBridge = InMemoryCookieBridge(mutableMapOf("at-acbin" to "Atza|token"))
        val seenHeaders = mutableMapOf<String, String?>()

        val client = mockHttpClient { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/tez/browse/csrf") -> respond(
                    content = """{"data":{"CSRFToken":"tez-csrf-123"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/glow/get-location-label") -> respond(
                    content = """{"validationToken":"glow-csrf-456","customerIntent":{"addressId":"old-addr","zipCode":"560002"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/glow/get-address-selections-view-model") -> {
                    seenHeaders["selections-csrf"] = request.headers["anti-csrftoken-a2z"]
                    respond(
                        content = """{"csrfToken":"glow-csrf-789","addressSection":{"addressList":[{"addressId":"saved-560001","postalCode":"560001"}]}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                    )
                }
                path.endsWith("/glow/address-change") -> {
                    seenHeaders["change-csrf"] = request.headers["anti-csrftoken-a2z"]
                    respond(
                        content = """{"addressId":"saved-560001"}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                    )
                }
                path.endsWith("/tez/order/validateLocation") -> respond(
                    content = """{"data":{"isServiceable":true}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/tez/browse/storefront") -> respond(
                    content = """{"data":{"metadata":{"stores":[{"storeId":"AMZN_STORE_1"}]}}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/tez/order/getPreOrderETA") -> respond(
                    content = """{"data":{"preOrderETAResponse":{"constraints":[{"relativeMinEtaInSeconds":720}]}}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }

        val connector = AmazonNowConnector(
            httpClient = ProviderHttpClient(amazonConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )

        val ctx = connector.checkServiceabilityAndEta(samplePin)
        assertTrue(ctx.isServiceable)
        assertEquals("saved-560001", ctx.addressId)
        assertEquals("AMZN_STORE_1", ctx.darkStoreId)
        assertEquals(12, ctx.etaMinutes)
        assertEquals("glow-csrf-456", seenHeaders["selections-csrf"])
        assertEquals("glow-csrf-789", seenHeaders["change-csrf"])
    }

    @Test
    fun searchAtcAndCreatePurchaseParseIntegerPaiseAndFetchLiveBillIsNoOp() = runTest {
        val cookieBridge = InMemoryCookieBridge(mutableMapOf("at-acbin" to "Atza|token"))
        var atcCalls = 0
        var purchaseCalls = 0

        val client = mockHttpClient { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/tez/browse/searchByKeyword") -> respond(
                    content = """
                        {
                          "data": {
                            "searchResponse": {
                              "products": [
                                {
                                  "asin": "B0AMUL500",
                                  "offerId": "OFFER_1",
                                  "storeId": "AMZN_STORE_1",
                                  "title": "Amul Taaza Milk",
                                  "packSize": "500 ml",
                                  "price": 28.0,
                                  "mrp": 30.0,
                                  "availability": { "type": "IN_STOCK" }
                                }
                              ]
                            }
                          }
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/tez/browse/csrf") -> respond(
                    content = """{"data":{"CSRFToken":"tez-csrf-999"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/tez/order/getcart") -> respond(
                    content = """{"data":{"cartResponse":{"cartItems":[]}}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/tez/order/atc") -> {
                    atcCalls += 1
                    respond(
                        content = """{"statusList":[{"status":"SUCCESS"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                    )
                }
                path.endsWith("/tez/order/createPurchase") -> {
                    purchaseCalls += 1
                    respond(
                        content = """
                            {
                              "data": {
                                "purchaseResponse": {
                                  "billSummary": {
                                    "lineItems": [
                                      { "type": "ourPrice", "amount": 56.0 },
                                      { "type": "deliveryFee", "amount": 25.0 },
                                      { "type": "grandTotal", "amount": 81.0 }
                                    ]
                                  }
                                }
                              }
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                    )
                }
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }

        val connector = AmazonNowConnector(
            httpClient = ProviderHttpClient(amazonConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )

        val ctx = StoreContext(PlatformId.AMAZON_NOW, samplePin.addressId, darkStoreId = "AMZN_STORE_1", etaMinutes = 12)
        val offers = connector.search("milk", ctx, samplePin)
        assertEquals(1, offers.size)
        assertEquals(2800L, offers.first().pricePaise)
        assertEquals(ProviderCartHandle.AmazonNow("B0AMUL500", "OFFER_1", "AMZN_STORE_1"), offers.first().cartHandle)

        val desired = listOf(
            DesiredCartItem(
                catalogId = "B0AMUL500",
                title = "Amul Taaza Milk",
                quantity = 2,
                unitPricePaise = 2800L,
                mrpPaise = 3000L,
                cartHandle = offers.first().cartHandle,
            ),
        )

        assertNull(connector.fetchLiveBill(desired, AccountPreferences(), ctx, samplePin))
        assertEquals(0, atcCalls)
        assertEquals(0, purchaseCalls)

        val syncResult = connector.syncCheckoutCart(desired, PreExistingCartPolicy.REPLACED, null, ctx, samplePin)
        assertTrue(syncResult.synced)
        assertEquals(1, atcCalls)
        assertEquals(1, purchaseCalls)
        val quote = syncResult.quote
        assertNotNull(quote)
        assertEquals(QuoteStatus.READY, quote.status)
        assertEquals(QuoteFreshness.LIVE_CART_BILL, quote.quoteFreshness)
        assertEquals(5600L, quote.itemSubtotalPaise)
        assertEquals(2500L, quote.fees.deliveryPaise)
        assertEquals(8100L, quote.netPayablePaise)
    }

    @Test
    fun glowFallbackSetsGuidedWebViewMetadataAndSyncAbortsOnExpiredSession() = runTest {
        val cookieBridge = InMemoryCookieBridge(mutableMapOf("at-acbin" to "Atza|token"))
        val client = mockHttpClient { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/tez/browse/csrf") -> respond(
                    content = """{"data":{"CSRFToken":"tez-csrf-1"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/glow/get-location-label") -> respond(
                    content = """{"validationToken":"glow-1","customerIntent":{"addressId":"old-addr","zipCode":"560099"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/glow/get-address-selections-view-model") -> respond(
                    content = """{"csrfToken":"glow-2","addressSection":{"addressList":[{"addressId":"other-addr","postalCode":"110001"}]}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/tez/order/validateLocation") -> respond(
                    content = """{"data":{"isServiceable":true}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/tez/browse/storefront") -> respond(
                    content = """{"data":{"metadata":{"stores":[{"storeId":"AMZN_STORE_1"}]}}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/tez/order/getPreOrderETA") -> respond(
                    content = """{"data":{"preOrderETAResponse":{"constraints":[{"relativeMinEtaInSeconds":600}]}}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }

        val connector = AmazonNowConnector(
            httpClient = ProviderHttpClient(amazonConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )

        val ctx = connector.checkServiceabilityAndEta(samplePin)
        assertEquals("guided_webview", ctx.providerMetadata["address_sync_fallback"])
        assertEquals("https://www.amazon.in/a/addresses", ctx.providerMetadata["guided_address_url"])

        val expiredClient = mockHttpClient { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/tez/browse/csrf") -> respond(
                    content = """{"data":{"CSRFToken":"tez-csrf-1"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                else -> respond(
                    content = "<!DOCTYPE html><html><body>Sign in to Amazon to continue</body></html>",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("text/html")),
                )
            }
        }
        val expiredConnector = AmazonNowConnector(
            httpClient = ProviderHttpClient(amazonConfig(), expiredClient, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )
        val desired = listOf(
            DesiredCartItem(
                catalogId = "B0AMUL500",
                title = "Amul Taaza Milk",
                quantity = 1,
                unitPricePaise = 2800L,
                mrpPaise = 3000L,
                cartHandle = ProviderCartHandle.AmazonNow("B0AMUL500", "OFFER_1", "AMZN_STORE_1"),
            ),
        )
        val syncResult = expiredConnector.syncCheckoutCart(desired, PreExistingCartPolicy.REPLACED, null, ctx, samplePin)
        assertFalse(syncResult.synced)
        assertEquals("Amazon Now session expired", syncResult.errorMessage)
    }

    @Test
    fun replacedPolicyRemovesPreExistingItemsAndRevertShadowCartRestores() = runTest {
        val cookieBridge = InMemoryCookieBridge(mutableMapOf("at-acbin" to "Atza|token"))
        val atcPayloads = mutableListOf<String>()

        val client = mockHttpClient { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/tez/browse/csrf") -> respond(
                    content = """{"data":{"CSRFToken":"tez-csrf-1"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/tez/order/getcart") -> respond(
                    content = """{"data":{"cartResponse":{"cartItems":[{"asin":"OLD_ASIN","offerId":"OLD_OFFER","storeId":"AMZN_STORE_1","title":"Old Item","quantity":1}]}}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                path.endsWith("/tez/order/atc") -> {
                    atcPayloads.add((request.body as? io.ktor.http.content.TextContent)?.text.orEmpty())
                    respond(
                        content = """{"statusList":[{"status":"SUCCESS"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                    )
                }
                path.endsWith("/tez/order/createPurchase") -> respond(
                    content = """{"data":{"purchaseResponse":{"billSummary":{"lineItems":[{"type":"ourPrice","amount":28.0},{"type":"grandTotal","amount":28.0}]}}}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }

        val connector = AmazonNowConnector(
            httpClient = ProviderHttpClient(amazonConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )
        val ctx = StoreContext(PlatformId.AMAZON_NOW, samplePin.addressId, darkStoreId = "AMZN_STORE_1")
        val desired = listOf(
            DesiredCartItem(
                catalogId = "B0AMUL500",
                title = "Amul Taaza Milk",
                quantity = 1,
                unitPricePaise = 2800L,
                mrpPaise = 3000L,
                cartHandle = ProviderCartHandle.AmazonNow("B0AMUL500", "OFFER_1", "AMZN_STORE_1"),
            ),
        )

        val syncResult = connector.syncCheckoutCart(desired, PreExistingCartPolicy.REPLACED, null, ctx, samplePin)
        assertTrue(syncResult.synced)
        assertEquals(2, atcPayloads.size)
        assertTrue(atcPayloads[0].contains("OLD_ASIN") && atcPayloads[0].contains("\"quantity\":0"))
        assertTrue(atcPayloads[1].contains("B0AMUL500") && atcPayloads[1].contains("\"quantity\":1"))

        val ledger = assertNotNull(syncResult.updatedLedger)
        atcPayloads.clear()
        assertTrue(connector.revertShadowCart(ledger, ctx, samplePin))
        assertEquals(2, atcPayloads.size)
    }

    @Test
    fun parsesLiveSearchByKeywordSchemaWithNestedPricesImagesAndMetadataStoreId() = runTest {
        val cookieBridge = InMemoryCookieBridge(mutableMapOf("at-acbin" to "Atza|token"))
        val client = mockHttpClient { request ->
            if (request.url.encodedPath.endsWith("/tez/browse/searchByKeyword")) {
                respond(
                    content = """
                        {
                          "success": true,
                          "statusCode": "200",
                          "message": "OK",
                          "data": {
                            "searchResponse": {
                              "products": [
                                {
                                  "asin": "B0LIVE001",
                                  "offerId": "OFFER_LIVE_1",
                                  "shortTitle": "Amul Taaza Toned Milk",
                                  "packSize": "500 ml",
                                  "price": null,
                                  "buyingPrice": { "code": "INR", "amount": 31.0 },
                                  "listPrice": { "code": "INR", "amount": 40.0 },
                                  "availability": { "type": "IN_STOCK" },
                                  "heroImage": {
                                    "highResImageUrl": "https://m.media-amazon.com/images/I/sample-hero.jpg",
                                    "lowResImageUrl": "https://m.media-amazon.com/images/I/sample-low.jpg"
                                  },
                                  "productImages": [
                                    { "highResImageUrl": "https://m.media-amazon.com/images/I/sample-alt.jpg" }
                                  ]
                                },
                                {
                                  "asin": "B0LIVE002",
                                  "offerId": "OFFER_LIVE_2",
                                  "title": "Amul Gold Milk",
                                  "packSize": "1 L",
                                  "buyingPrice": { "code": "INR", "amount": 61.0 },
                                  "listPrice": { "code": "INR", "amount": 80.0 },
                                  "availability": { "type": "OUT_OF_STOCK" },
                                  "productImages": [
                                    { "highResImageUrl": "https://m.media-amazon.com/images/I/sample-gold.jpg" }
                                  ]
                                }
                              ],
                              "metadata": {
                                "stores": [
                                  { "storeId": "15n9da", "brandId": "qqfsWw9RkO" }
                                ]
                              }
                            }
                          }
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
                )
            } else {
                respond("{}", HttpStatusCode.NotFound)
            }
        }

        val connector = AmazonNowConnector(
            httpClient = ProviderHttpClient(amazonConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )

        val ctx = StoreContext(PlatformId.AMAZON_NOW, samplePin.addressId, darkStoreId = null)
        val offers = connector.search("Amul Taaza 500ml", ctx, samplePin)
        assertEquals(2, offers.size)

        val first = offers[0]
        assertEquals("B0LIVE001", first.catalogId)
        assertEquals("Amul Taaza Toned Milk", first.title)
        assertEquals("500 ml", first.packText)
        assertEquals(3100L, first.pricePaise)
        assertEquals(4000L, first.mrpPaise)
        assertTrue(first.inStock)
        assertEquals("https://m.media-amazon.com/images/I/sample-hero.jpg", first.imageUrl)
        assertEquals(ProviderCartHandle.AmazonNow("B0LIVE001", "OFFER_LIVE_1", "15n9da"), first.cartHandle)

        val second = offers[1]
        assertEquals("B0LIVE002", second.catalogId)
        assertEquals(6100L, second.pricePaise)
        assertEquals(8000L, second.mrpPaise)
        assertFalse(second.inStock)
        assertEquals("https://m.media-amazon.com/images/I/sample-gold.jpg", second.imageUrl)
        assertEquals(ProviderCartHandle.AmazonNow("B0LIVE002", "OFFER_LIVE_2", "15n9da"), second.cartHandle)
    }

    @Test
    fun jsonNullFieldsFallBackCleanlyWithoutLiteralNullStrings() = runTest {
        val cookieBridge = InMemoryCookieBridge(mutableMapOf("at-acbin" to "Atza|token"))
        val client = mockHttpClient {
            respond(
                content = """
                    {
                      "data": {
                        "searchResponse": {
                          "products": [
                            {
                              "asin": "B0NULL001",
                              "offerId": "OFFER_NULL",
                              "title": null,
                              "shortTitle": null,
                              "productTitle": "Amul Slim n Trim",
                              "brand": null,
                              "storeId": null,
                              "packSize": "1 L",
                              "buyingPrice": { "amount": 72.0 },
                              "listPrice": { "amount": 75.0 },
                              "availability": { "type": "IN_STOCK" },
                              "heroImage": { "highResImageUrl": null },
                              "productImages": [
                                { "highResImageUrl": "https://m.media-amazon.com/images/I/fallback.jpg" }
                              ]
                            }
                          ],
                          "metadata": {
                            "stores": [
                              { "storeId": "15n9da" }
                            ]
                          }
                        }
                      }
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
            )
        }

        val connector = AmazonNowConnector(
            httpClient = ProviderHttpClient(amazonConfig(), client, cookieBridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = cookieBridge,
        )

        val ctx = StoreContext(PlatformId.AMAZON_NOW, samplePin.addressId, darkStoreId = null)
        val offers = connector.search("Amul Slim", ctx, samplePin)
        assertEquals(1, offers.size)
        val offer = offers.single()
        assertEquals("Amul Slim n Trim", offer.title)
        assertNull(offer.brand)
        assertEquals("https://m.media-amazon.com/images/I/fallback.jpg", offer.imageUrl)
        assertEquals(ProviderCartHandle.AmazonNow("B0NULL001", "OFFER_NULL", "15n9da"), offer.cartHandle)
    }
}
