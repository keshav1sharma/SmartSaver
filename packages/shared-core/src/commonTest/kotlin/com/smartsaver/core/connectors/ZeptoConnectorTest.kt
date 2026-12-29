package com.smartsaver.core.connectors

import com.smartsaver.core.http.ChallengeRecovery
import com.smartsaver.core.http.CookieBridge
import com.smartsaver.core.http.ProviderHttpClient
import com.smartsaver.core.model.AddressSyncMode
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.AuthSignals
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.DeepLinks
import com.smartsaver.core.model.FeeSlabs
import com.smartsaver.core.model.KnobSpec
import com.smartsaver.core.model.MatchType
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
import com.smartsaver.core.session.WarmSlots
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ZeptoConnectorTest {
    private val pin = DeliveryPin(
        addressId = "addr-1",
        label = "Home",
        lat = 12.9716,
        lng = 77.5946,
        pincode = "560001",
        city = "Bengaluru",
    )

    private fun zeptoConfig(publishSeq: Long = 1L, appVersion: String = "18.3.0"): ProviderConfig = ProviderConfig(
        schemaVersion = 1,
        platformId = PlatformId.ZEPTO,
        publishSeq = publishSeq,
        minClientVersion = "1.0.0",
        enabled = true,
        allowedOrigins = listOf("https://www.zepto.com", "https://bff-gateway.zepto.com"),
        capabilities = ProviderCapabilities(
            guestSearch = true,
            warmMode = WarmMode.HIDDEN_WEBVIEW,
            addressSyncMode = AddressSyncMode.COOKIE,
            cartTransferMode = CartTransferMode.LOCAL_STORAGE_PRELOAD,
            appHandoffSupport = AppHandoffSupport.UNSUPPORTED,
            appHandoffNote = "Complete checkout in the embedded browser.",
            supportsOrderHistory = true,
        ),
        feeSlabs = FeeSlabs(
            minOrderPaise = 9900L,
            freeDeliveryThresholdPaise = 19900L,
            baseDeliveryFeePaise = 2500L,
            smallCartThresholdPaise = 9900L,
            smallCartFeePaise = 2000L,
            handlingFeePaise = 990L,
        ),
        knobs = mapOf(
            "appVersion" to KnobSpec(
                value = JsonPrimitive(appVersion),
                type = "regex",
                pattern = "^\\d+(\\.\\d+){1,3}$",
                minFloor = "18.3.0",
            ),
            "searchPageCount" to KnobSpec(value = JsonPrimitive(2), type = "int", min = 1, max = 10),
            "billingMaxAttempts" to KnobSpec(value = JsonPrimitive(4), type = "int", min = 1, max = 10),
        ),
        rateLimits = RateLimits(
            maxConcurrentRequests = 2,
            searchCooldownMs = 60_000L,
            challengeCooldownMs = 600_000L,
        ),
        authSignals = AuthSignals(
            expiredHttpStatuses = listOf(401),
            expiredBodySubstrings = listOf("LOGIN_REQUIRED"),
            detectHtmlOnJson = true,
            challengedHttpStatuses = listOf(202, 403, 429, 299),
            upgradeRequiredStatuses = listOf(426),
        ),
        deepLinks = DeepLinks(
            androidPackages = listOf("com.zeptoconsumerapp"),
            fallbackWebUrl = "https://www.zepto.com/cart",
        ),
    )

    private class FakeCookieBridge(var cookieHeader: String? = null) : CookieBridge {
        val persistedWrites = mutableListOf<Pair<String, List<String>>>()
        override suspend fun getCookieHeader(url: String): String? = cookieHeader
        override suspend fun persistSetCookies(url: String, setCookieHeaders: List<String>) {
            persistedWrites.add(url to setCookieHeaders)
        }
        override suspend fun snapshot(origin: String): String = cookieHeader.orEmpty()
    }

    private class FakeWarmer : HiddenWebViewWarmer {
        var warmCalls = 0
        override suspend fun warm(platformId: PlatformId, origin: String, timeoutMs: Long) {
            warmCalls += 1
        }
        override suspend fun dispose(platformId: PlatformId) {}
        override suspend fun disposeAll() {}
    }

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, "application/json")

    private fun runRealTimeTest(block: suspend () -> Unit) = runTest {
        withContext(Dispatchers.Default) {
            block()
        }
    }

    @Test
    fun checkServiceabilityAndEtaWarmsSessionSendsXsrfAndPersistsCookies() = runRealTimeTest {
        val bridge = FakeCookieBridge(
            cookieHeader = "device_id=dev-1; session_id=sess-1; XSRF-TOKEN=xsrf-xyz",
        )
        val warmer = FakeWarmer()
        val gate = ProviderSessionGate(warmSlots = WarmSlots(2), warmer = warmer)
        var sawStoreIdsHeader: String? = null

        val engine = MockEngine { request ->
            assertEquals("xsrf-xyz", request.headers["request-signature"])
            assertEquals("xsrf-xyz", request.headers["x-xsrf-token"])
            assertEquals("dev-1", request.headers["deviceId"])
            assertEquals("dev-1", request.headers["device_id"])
            assertEquals("sess-1", request.headers["sessionId"])
            assertEquals("sess-1", request.headers["session_id"])
            assertEquals("18.3.0", request.headers["appVersion"])
            assertEquals("18.3.0", request.headers["app_version"])

            when (request.url.encodedPath) {
                "/serviceability-service/api/v1/serviceability" -> respond(
                    content = """{"data":{"stores":[{"storeId":"store-9","cost":9900}]}}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders(),
                )

                "/lms/api/v2/get_page" -> {
                    sawStoreIdsHeader = request.headers["store_ids"]
                    respond(
                        content = """{"storeServiceableInfo":{"storeServiceabilityView":{"eta":9,"storeConstruct":"DARK","deliverableSubtype":"EXPRESS"}}}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders(),
                    )
                }

                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        }

        val client = ProviderHttpClient(zeptoConfig(), HttpClient(engine), bridge)
        val connector = ZeptoConnector(client, bridge, gate, requestIdProvider = { "req-1" })

        val ctx = connector.checkServiceabilityAndEta(pin)
        assertEquals(1, warmer.warmCalls)
        assertEquals("store-9", ctx.darkStoreId)
        assertEquals(9, ctx.etaMinutes)
        assertEquals(9900L, ctx.minOrderPaise)
        assertTrue(ctx.isServiceable)
        assertEquals("store-9", sawStoreIdsHeader)
        assertEquals(1, bridge.persistedWrites.size)
        val cookies = bridge.persistedWrites.single().second
        assertTrue(cookies.any { it.startsWith("ssi=") })
        assertTrue(cookies.any { it.startsWith("serviceability=") })
    }

    @Test
    fun guestSearchHydratesZeptoCartHandleAndPaisePrices() = runRealTimeTest {
        var calls = 0
        val bridge = FakeCookieBridge(cookieHeader = "XSRF-TOKEN=tok-1")
        val gate = ProviderSessionGate(warmSlots = WarmSlots(2), warmer = FakeWarmer())

        val engine = MockEngine { request ->
            calls += 1
            assertEquals("/search-federator-service/api/v1/search", request.url.encodedPath)
            assertEquals("curd", request.url.parameters["query"])
            assertEquals("SHOW_ALL_RESULTS", request.url.parameters["mode"])
            assertEquals("true", request.headers["X-WITHOUT-BEARER"])
            assertEquals("store-9", request.headers["storeId"])
            assertEquals("store-9", request.headers["store_id"])
            assertTrue(!request.headers["x-widget-id"].isNullOrBlank())
            assertEquals("""{"store-9":-1}""", request.headers["store_etas"])
            if (calls == 1) {
                respond(SEARCH_FIXTURE, HttpStatusCode.OK, jsonHeaders())
            } else {
                respond("""{"layout":[]}""", HttpStatusCode.OK, jsonHeaders())
            }
        }

        val client = ProviderHttpClient(zeptoConfig(), HttpClient(engine), bridge)
        val connector = ZeptoConnector(client, bridge, gate)
        val ctx = StoreContext(
            platformId = PlatformId.ZEPTO,
            addressId = pin.addressId,
            darkStoreId = "store-9",
            providerMetadata = mapOf("store_ids" to "store-9"),
        )

        val offers = connector.search("curd", ctx, pin)
        assertEquals(1, offers.size)
        val offer = offers.single()
        assertEquals("pv-123", offer.catalogId)
        assertEquals(4200L, offer.pricePaise)
        assertEquals(4500L, offer.mrpPaise)
        assertTrue(offer.inStock)
        assertEquals(
            ProviderCartHandle.Zepto(
                productVariantId = "pv-123",
                storeProductId = "sp-456",
                storeId = "store-9",
            ),
            offer.cartHandle,
        )
    }

    @Test
    fun fetchLiveBillHonorsMembershipAndWalletPreferences() = runRealTimeTest {
        val observedIsPass = mutableListOf<String?>()
        val observedUseCash = mutableListOf<Boolean>()
        val bridge = FakeCookieBridge(cookieHeader = "XSRF-TOKEN=tok-1")
        val gate = ProviderSessionGate(warmSlots = WarmSlots(2), warmer = FakeWarmer())

        val engine = MockEngine { request ->
            observedIsPass.add(request.headers["isPass"])
            val bodyJson = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
            observedUseCash.add(bodyJson["useZeptoCash"]!!.jsonPrimitive.boolean)
            respond(BILL_WITH_FEES_FIXTURE, HttpStatusCode.OK, jsonHeaders())
        }

        val client = ProviderHttpClient(zeptoConfig(), HttpClient(engine), bridge)
        val connector = ZeptoConnector(client, bridge, gate)
        val ctx = StoreContext(PlatformId.ZEPTO, pin.addressId, darkStoreId = "store-9", etaMinutes = 10)
        val items = listOf(
            DesiredCartItem(
                catalogId = "pv-123",
                title = "Fresh Curd",
                quantity = 2,
                unitPricePaise = 4200L,
                mrpPaise = 4500L,
                cartHandle = ProviderCartHandle.Zepto("pv-123", "sp-456", "store-9"),
            ),
        )

        val optedOutQuote = connector.fetchLiveBill(
            items,
            AccountPreferences(isSignedIn = true, manualMembershipTier = null, includeWalletCredit = false),
            ctx,
            pin,
        )
        val optedInQuote = connector.fetchLiveBill(
            items,
            AccountPreferences(isSignedIn = true, manualMembershipTier = "pass", includeWalletCredit = true),
            ctx,
            pin,
        )

        assertEquals(listOf<String?>("false", "true"), observedIsPass)
        assertEquals(listOf(false, true), observedUseCash)

        assertNotNull(optedOutQuote)
        assertEquals(QuoteStatus.READY, optedOutQuote.status)
        assertEquals(QuoteFreshness.LIVE_CART_BILL, optedOutQuote.quoteFreshness)
        assertEquals(19900L, optedOutQuote.freeDeliveryThresholdPaise)
        assertEquals(11500L, optedOutQuote.amountToFreeDeliveryPaise)
        assertEquals(2500L, optedOutQuote.fees.deliveryPaise)
        assertEquals(990L, optedOutQuote.fees.handlingPaise)
        assertEquals(1500L, optedOutQuote.fees.smallCartPaise)
        assertEquals(AppHandoffSupport.UNSUPPORTED, optedOutQuote.checkout.appHandoffSupport)

        assertNotNull(optedInQuote)
        assertEquals(9900L, optedInQuote.freeDeliveryThresholdPaise)
        assertEquals(1500L, optedInQuote.amountToFreeDeliveryPaise)
        assertEquals(1000L, optedInQuote.walletCreditAppliedPaise)
    }

    @Test
    fun fetchLiveBillRetriesUntilFeesArrayIsPresent() = runRealTimeTest {
        var attempts = 0
        val bridge = FakeCookieBridge()
        val gate = ProviderSessionGate(warmSlots = WarmSlots(2), warmer = FakeWarmer())

        val engine = MockEngine {
            attempts += 1
            if (attempts < 3) {
                respond("""{"itemTotalAmount":8400}""", HttpStatusCode.OK, jsonHeaders())
            } else {
                respond(BILL_WITH_FEES_FIXTURE, HttpStatusCode.OK, jsonHeaders())
            }
        }

        val client = ProviderHttpClient(zeptoConfig(), HttpClient(engine), bridge)
        val connector = ZeptoConnector(client, bridge, gate)
        val items = listOf(
            DesiredCartItem(
                catalogId = "pv-123",
                title = "Fresh Curd",
                quantity = 2,
                unitPricePaise = 4200L,
                mrpPaise = 4500L,
                cartHandle = ProviderCartHandle.Zepto("pv-123", "sp-456", "store-9"),
            ),
        )
        val quote = connector.fetchLiveBill(
            items,
            AccountPreferences(),
            StoreContext(PlatformId.ZEPTO, pin.addressId, darkStoreId = "store-9"),
            pin,
        )

        assertNotNull(quote)
        assertEquals(3, attempts)
        assertEquals(2500L, quote.fees.deliveryPaise)
    }

    @Test
    fun http426TriggersSingleConfigRefreshAndRetries() = runRealTimeTest {
        var refreshCalls = 0
        var billCalls = 0
        val observedAppVersions = mutableListOf<String?>()
        val observedAppVersionSnake = mutableListOf<String?>()
        val bridge = FakeCookieBridge()
        val gate = ProviderSessionGate(warmSlots = WarmSlots(2), warmer = FakeWarmer())

        val engine = MockEngine { request ->
            billCalls += 1
            observedAppVersions.add(request.headers["appVersion"])
            observedAppVersionSnake.add(request.headers["app_version"])
            if (billCalls == 1) {
                respond("""{"error":"upgrade"}""", HttpStatusCode.UpgradeRequired, jsonHeaders())
            } else {
                respond(BILL_WITH_FEES_FIXTURE, HttpStatusCode.OK, jsonHeaders())
            }
        }

        val client = ProviderHttpClient(
            initialConfig = zeptoConfig(publishSeq = 1L, appVersion = "18.3.0"),
            httpClient = HttpClient(engine),
            cookieBridge = bridge,
            refreshConfigOnRejection = { _, _ ->
                refreshCalls += 1
                zeptoConfig(publishSeq = 2L, appVersion = "18.4.0")
            },
            delayMs = {},
            jitterMsProvider = { 2_000L },
        )
        val connector = ZeptoConnector(client, bridge, gate)
        val items = listOf(
            DesiredCartItem(
                catalogId = "pv-123",
                title = "Fresh Curd",
                quantity = 2,
                unitPricePaise = 4200L,
                mrpPaise = 4500L,
                cartHandle = ProviderCartHandle.Zepto("pv-123", "sp-456", "store-9"),
            ),
        )

        val quote = connector.fetchLiveBill(
            items,
            AccountPreferences(),
            StoreContext(PlatformId.ZEPTO, pin.addressId, darkStoreId = "store-9"),
            pin,
        )

        assertNotNull(quote)
        assertEquals(1, refreshCalls)
        assertEquals(2, billCalls)
        assertEquals(2L, client.currentConfig.publishSeq)
        assertEquals(listOf<String?>("18.3.0", "18.4.0"), observedAppVersions)
        assertEquals(listOf<String?>("18.3.0", "18.4.0"), observedAppVersionSnake)
    }

    @Test
    fun http299ThrottlePausesSubsequentSearchUntilCooldownElapses() = runRealTimeTest {
        var now = 1_000L
        var searchCalls = 0
        val bridge = FakeCookieBridge()
        val gate = ProviderSessionGate(warmSlots = WarmSlots(2), warmer = FakeWarmer())
        val engine = MockEngine {
            searchCalls += 1
            if (searchCalls == 1) {
                respond("""{"error_code":"LOGIN_REQUIRED"}""", HttpStatusCode(299, "Throttled"), jsonHeaders())
            } else {
                respond(SEARCH_FIXTURE, HttpStatusCode.OK, jsonHeaders())
            }
        }

        val config = zeptoConfig().copy(
            authSignals = zeptoConfig().authSignals.copy(expiredBodySubstrings = emptyList()),
            rateLimits = zeptoConfig().rateLimits.copy(challengeCooldownMs = 1L),
        )
        val client = ProviderHttpClient(
            initialConfig = config,
            httpClient = HttpClient(engine),
            cookieBridge = bridge,
            challengeRecovery = ChallengeRecovery(cooldownMs = 60_000L, nowMs = { now }),
        )
        val connector = ZeptoConnector(client, bridge, gate, nowMs = { now })
        val ctx = StoreContext(PlatformId.ZEPTO, pin.addressId, darkStoreId = "store-9")

        val first = connector.search("curd", ctx, pin)
        assertTrue(first.isEmpty())
        assertEquals(1, searchCalls)

        val throttled = connector.search("curd", ctx, pin)
        assertTrue(throttled.isEmpty())
        assertEquals(1, searchCalls)

        now += 60_001L
        val afterCooldown = connector.search("curd", ctx, pin)
        assertEquals(1, afterCooldown.size)
        assertEquals(3, searchCalls)
    }

    @Test
    fun fetchLiveBillMarksOutOfStockLineItemAsOos() = runRealTimeTest {
        val bridge = FakeCookieBridge()
        val gate = ProviderSessionGate(warmSlots = WarmSlots(2), warmer = FakeWarmer())
        val oosBill = """
            {
              "itemTotalAmount": 4200,
              "mrpTotalAmount": 4500,
              "deliveryFee": 2500,
              "toPay": 6700,
              "fees": [{ "type": "DELIVERY_FEE", "amount": 2500 }],
              "storeLevelCartProducts": [
                {
                  "cartProducts": [
                    { "productVariantId": "pv-oos", "unitFinalSellingPrice": 4200, "outOfStock": true }
                  ]
                }
              ]
            }
        """.trimIndent()
        val engine = MockEngine { respond(oosBill, HttpStatusCode.OK, jsonHeaders()) }
        val client = ProviderHttpClient(zeptoConfig(), HttpClient(engine), bridge)
        val connector = ZeptoConnector(client, bridge, gate)
        val quote = connector.fetchLiveBill(
            listOf(
                DesiredCartItem(
                    catalogId = "pv-oos",
                    title = "Sold Out Curd",
                    quantity = 1,
                    unitPricePaise = 4200L,
                    mrpPaise = 4500L,
                    cartHandle = ProviderCartHandle.Zepto("pv-oos", "sp-oos", "store-9"),
                ),
            ),
            AccountPreferences(),
            StoreContext(PlatformId.ZEPTO, pin.addressId, darkStoreId = "store-9"),
            pin,
        )

        assertNotNull(quote)
        assertEquals(QuoteStatus.PARTIAL_OOS, quote.status)
        assertEquals(1, quote.missingItemsCount)
        assertEquals(MatchType.OOS, quote.lineItems.single().matchType)
    }

    @Test
    fun syncCheckoutCartBuildsModeAPreloadAndUnsupportedAppHandoff() = runTest {
        val bridge = FakeCookieBridge()
        val gate = ProviderSessionGate(warmSlots = WarmSlots(2), warmer = FakeWarmer())
        val client = ProviderHttpClient(zeptoConfig(), HttpClient(MockEngine { respond("{}") }), bridge)
        val connector = ZeptoConnector(client, bridge, gate)
        val ctx = StoreContext(PlatformId.ZEPTO, pin.addressId, darkStoreId = "store-9")

        val emptySync = connector.syncCheckoutCart(emptyList(), PreExistingCartPolicy.UNTOUCHED, null, ctx, pin)
        assertFalse(emptySync.synced)
        assertNotNull(emptySync.errorMessage)

        val item = DesiredCartItem(
            catalogId = "pv-123",
            title = "Fresh Curd",
            quantity = 1,
            unitPricePaise = 4200L,
            mrpPaise = 4500L,
            cartHandle = ProviderCartHandle.Zepto("pv-123", "sp-456", "store-9"),
        )
        val syncResult = connector.syncCheckoutCart(listOf(item), PreExistingCartPolicy.REPLACED, null, ctx, pin)
        assertTrue(syncResult.synced)
        assertNull(syncResult.shareCartUrl)
        val preloadJson = syncResult.localStoragePayload[ZeptoConnector.LOCAL_STORAGE_CART_KEY]
        assertNotNull(preloadJson)
        assertEquals("cart", ZeptoConnector.LOCAL_STORAGE_CART_KEY)
        val cartContent = Json.parseToJsonElement(preloadJson).jsonObject["state"]!!
            .jsonObject["cartContent"]!!.jsonObject
        assertTrue(cartContent.containsKey("pv-123"))
        assertEquals("sp-456", cartContent["pv-123"]!!.jsonObject["storeProductId"]!!.jsonPrimitive.content)

        val handoff = connector.buildCheckoutHandoff(syncResult, ctx)
        assertEquals(PlatformId.ZEPTO, handoff.platformId)
        assertEquals(AppHandoffSupport.UNSUPPORTED, handoff.appHandoffSupport)
        assertNull(handoff.shareCartDeeplink)
        assertEquals("https://www.zepto.com/cart", handoff.checkoutUrl)
    }

    companion object {
        private val SEARCH_FIXTURE = """
            {
              "layout": [
                {
                  "data": {
                    "resolver": {
                      "items": [
                        {
                          "productResponse": {
                            "id": "sp-456",
                            "storeId": "store-9",
                            "name": "Fresh Curd",
                            "brand": "Milky",
                            "formattedPacksize": "400 g",
                            "mrp": 4500,
                            "discountedSellingPrice": 4200,
                            "availableQuantity": 5,
                            "outOfStock": false,
                            "productVariant": {
                              "id": "pv-123",
                              "images": [
                                { "path": "https://cdn.example/curd.png" }
                              ]
                            }
                          }
                        }
                      ]
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        private val BILL_WITH_FEES_FIXTURE = """
            {
              "itemTotalAmount": 8400,
              "mrpTotalAmount": 9000,
              "deliveryFee": 2500,
              "taxesAndChargesAmount": 180,
              "zeptoCashUsed": 1000,
              "zeroFeeMov": 9900,
              "nonPassZeroFeeMov": 19900,
              "toPay": 12570,
              "grandTotalAmount": 13570,
              "fees": [
                { "type": "DELIVERY_FEE", "amount": 2500 },
                { "type": "HANDLING_CHARGE", "amount": 990 },
                { "type": "SMALL_CART_FEE", "amount": 1500 }
              ],
              "storeLevelCartProducts": [
                {
                  "cartProducts": [
                    { "productVariantId": "pv-123", "unitFinalSellingPrice": 4200, "outOfStock": false }
                  ]
                }
              ]
            }
        """.trimIndent()

        private val FEDERATOR_SEARCH_FIXTURE = """
            {
              "hasReachedEnd": true,
              "layout": [
                {
                  "widgetId": "PRODUCT_GRID",
                  "data": {
                    "resolver": {
                      "data": {
                        "items": [
                          {
                            "productResponse": {
                              "id": "sp-fed-1",
                              "storeId": "real-1",
                              "mrp": 4500,
                              "sellingPrice": 4300,
                              "discountedSellingPrice": 4300,
                              "availableQuantity": 12,
                              "outOfStock": false,
                              "product": {
                                "name": "Amul A2 Buffalo Fresh Milk | Pouch",
                                "brand": "Amul"
                              },
                              "productVariant": {
                                "id": "pv-fed-1",
                                "formattedPacksize": "500 ml",
                                "images": [{ "path": "cms/product_variant/milk.png" }]
                              }
                            }
                          }
                        ]
                      }
                    }
                  }
                }
              ]
            }
        """.trimIndent()
    }

    @Test
    fun searchForwardsWebOriginCookiesAndFederatorHeaders() = runRealTimeTest {
        var sentCookie: String? = null
        var sentCsrfSecret: String? = null
        var sentStoreId: String? = null
        var sentStoreIds: String? = null
        var sentStoreEtas: String? = null
        var sentDeviceId: String? = null
        val engine = MockEngine { request ->
            sentCookie = request.headers[HttpHeaders.Cookie]
            sentCsrfSecret = request.headers["x-csrf-secret"]
            sentStoreId = request.headers["storeId"]
            sentStoreIds = request.headers["store_ids"]
            sentStoreEtas = request.headers["store_etas"]
            sentDeviceId = request.headers["device_id"]
            respond(
                content = FEDERATOR_SEARCH_FIXTURE,
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }

        // Return cookies ONLY for https://www.zepto.com, simulating real CookieManager domain scoping.
        val domainScopedBridge = object : CookieBridge {
            override suspend fun getCookieHeader(url: String): String? =
                if (url.startsWith("https://www.zepto.com")) {
                    "aws-waf-token=waf-123; XSRF-TOKEN=xsrf-9; csrfSecret=sec-7; ssi={\"storeId\":\"s1\"}"
                } else {
                    null
                }
            override suspend fun persistSetCookies(url: String, setCookieHeaders: List<String>) {}
            override suspend fun snapshot(origin: String): String = ""
        }

        val gate = ProviderSessionGate(WarmSlots(2), FakeWarmer())
        val client = ProviderHttpClient(zeptoConfig(), HttpClient(engine), domainScopedBridge)
        val connector = ZeptoConnector(client, domainScopedBridge, gate)

        val offers = connector.search(
            query = "milk",
            context = StoreContext(
                platformId = PlatformId.ZEPTO,
                addressId = pin.addressId,
                darkStoreId = "zepto-ds-122018",
                providerMetadata = mapOf("store_ids" to "real-1,real-2"),
            ),
            pin = pin,
        )

        assertTrue(sentCookie?.contains("aws-waf-token=waf-123") == true)
        assertEquals("sec-7", sentCsrfSecret)
        assertEquals("real-1", sentStoreId)
        assertEquals("real-1,real-2", sentStoreIds)
        assertEquals("""{"real-1":-1,"real-2":-1}""", sentStoreEtas)
        assertTrue(Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$").matches(sentDeviceId.orEmpty()))
        assertEquals(1, offers.size)
        val offer = offers.single()
        assertEquals("Amul A2 Buffalo Fresh Milk | Pouch", offer.title)
        assertEquals("Amul", offer.brand)
        assertEquals("500 ml", offer.packText)
        assertEquals(4300L, offer.pricePaise)
        assertEquals("https://cdn.zeptonow.com/production/cms/product_variant/milk.png", offer.imageUrl)
        assertEquals("real-1", (offer.cartHandle as ProviderCartHandle.Zepto).storeId)
    }

    @Test
    fun http429ThrottleThrowsChallengeCooldownOnSubsequentSearch() = runRealTimeTest {
        var now = 1_000L
        var searchCalls = 0
        val bridge = FakeCookieBridge()
        val gate = ProviderSessionGate(warmSlots = WarmSlots(2), warmer = FakeWarmer())
        val engine = MockEngine {
            searchCalls += 1
            respond("", HttpStatusCode.TooManyRequests, jsonHeaders())
        }
        val client = ProviderHttpClient(
            initialConfig = zeptoConfig(),
            httpClient = HttpClient(engine),
            cookieBridge = bridge,
            challengeRecovery = ChallengeRecovery(cooldownMs = 1L, nowMs = { now }),
        )
        val connector = ZeptoConnector(client, bridge, gate, nowMs = { now })
        val ctx = StoreContext(PlatformId.ZEPTO, pin.addressId, darkStoreId = "store-9")

        var firstErr: Throwable? = null
        try {
            connector.search("milk", ctx, pin)
        } catch (t: Throwable) {
            firstErr = t
        }
        assertTrue(firstErr is com.smartsaver.core.http.ProviderHttpException.ChallengeRequired)
        assertEquals(1, searchCalls)

        var secondErr: Throwable? = null
        try {
            connector.search("milk", ctx, pin)
        } catch (t: Throwable) {
            secondErr = t
        }
        assertTrue(secondErr is com.smartsaver.core.http.ProviderHttpException.ChallengeCooldown)
        assertEquals(1, searchCalls)
    }
}
