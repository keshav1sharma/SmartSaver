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

class BigBasketConnectorTest {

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

    private class NoopWarmer : HiddenWebViewWarmer {
        override suspend fun warm(platformId: PlatformId, origin: String, timeoutMs: Long) = Unit
        override suspend fun dispose(platformId: PlatformId) = Unit
        override suspend fun disposeAll() = Unit
    }

    private fun bbNowConfig(mutationDelayMs: Long = 350L): ProviderConfig = ProviderConfig(
        schemaVersion = 1,
        platformId = PlatformId.BBNOW,
        publishSeq = 1L,
        minClientVersion = "1.0.0",
        enabled = true,
        allowedOrigins = listOf("https://www.bigbasket.com"),
        capabilities = ProviderCapabilities(
            guestSearch = true,
            warmMode = WarmMode.HIDDEN_WEBVIEW,
            addressSyncMode = AddressSyncMode.COOKIE,
            cartTransferMode = CartTransferMode.SERVER_REST,
            appHandoffSupport = AppHandoffSupport.CLEAR_FIRST_TIP,
            supportsReadOnlyCartPoll = false,
        ),
        feeSlabs = FeeSlabs(
            minOrderPaise = 9900L,
            freeDeliveryThresholdPaise = 19900L,
            baseDeliveryFeePaise = 2000L,
            smallCartThresholdPaise = 9900L,
            smallCartFeePaise = 1000L,
            handlingFeePaise = 500L,
        ),
        knobs = mapOf(
            "cartMutationDelayMs" to KnobSpec(value = JsonPrimitive(mutationDelayMs), type = "int"),
            "searchPages" to KnobSpec(value = JsonPrimitive(1), type = "int"),
        ),
        rateLimits = RateLimits(
            maxConcurrentRequests = 2,
            searchCooldownMs = 1000L,
            challengeCooldownMs = 60_000L,
        ),
        authSignals = AuthSignals(
            expiredHttpStatuses = listOf(401),
            challengedHttpStatuses = listOf(202),
            upgradeRequiredStatuses = listOf(426),
        ),
        deepLinks = DeepLinks(fallbackWebUrl = "https://www.bigbasket.com/basket/"),
    )

    private val samplePin = DeliveryPin(
        addressId = "addr-bb-1",
        label = "Home",
        lat = 12.9716,
        lng = 77.5946,
        pincode = "560001",
    )

    private fun assertBbNowIsolationHeaders(request: HttpRequestData) {
        assertEquals("bbnow", request.headers["x-entry-context"])
        assertEquals("10", request.headers["x-entry-context-id"])
        assertTrue(!request.headers["User-Agent"].isNullOrBlank())
    }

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
    fun enforcesBbNowHeadersAcrossServiceabilitySearchAndCartRead() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val client = mockHttpClient { request ->
            requests.add(request)
            assertBbNowIsolationHeaders(request)
            val path = request.url.encodedPath
            val body = when {
                path.contains("ui-svc/v1/serviceable") -> """
                    { "serviceable_ecs_info": { "bbnow": { "serviceable": true, "store_id": "fc-88" } } }
                """.trimIndent()
                path.contains("ui-svc/v2/header") -> """
                    {
                      "ec_doors": [{ "slug": "bbnow", "door_config": { "entry_allowed": true, "slots_full": false } }],
                      "serviceable_ecs": { "next_available_slots": { "eta_message": "12 mins" } }
                    }
                """.trimIndent()
                path.contains("listing-svc/v2/products") -> """
                    {
                      "tabs": [
                        {
                          "product_info": {
                            "page": 1,
                            "number_of_pages": 1,
                            "products": [
                              {
                                "id": "400123",
                                "desc": "Farm Fresh Eggs",
                                "brand": { "name": "Fresho" },
                                "w": "6 pcs",
                                "pricing": { "discount": { "prim_price": { "sp": "54.00" }, "mrp": "60.00" } },
                                "availability": { "avail_status": "001" }
                              }
                            ]
                          }
                        }
                      ]
                    }
                """.trimIndent()
                path.contains("cart/summary") -> """
                    { "response": { "cart_info": { "items": [{ "prod_id": "400123", "desc": "Farm Fresh Eggs", "qty": 1 }] } } }
                """.trimIndent()
                else -> error("Unexpected path: $path")
            }
            respond(
                content = body,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val bridge = InMemoryCookieBridge()
        val connector = BigBasketConnector(
            httpClient = ProviderHttpClient(bbNowConfig(), client, bridge),
            sessionGate = ProviderSessionGate(warmer = NoopWarmer()),
            cookieBridge = bridge,
            delayFn = {},
        )

        val context = connector.checkServiceabilityAndEta(samplePin)
        assertTrue(context.isServiceable)
        assertEquals("fc-88", context.darkStoreId)
        assertEquals(12, context.etaMinutes)
        assertTrue(bridge.cookies.containsKey("_bb_lat_long"))

        val offers = connector.search("eggs", context, samplePin)
        assertEquals(1, offers.size)
        assertEquals(5400L, offers.first().pricePaise)
        assertEquals(6000L, offers.first().mrpPaise)
        assertEquals(ProviderCartHandle.Simple("400123"), offers.first().cartHandle)

        val existing = connector.readExistingCart(context, samplePin)
        assertEquals(1, existing.size)
        assertEquals("400123", existing.first().catalogId)
        assertEquals(1, existing.first().quantity)
        assertEquals(4, requests.size)
    }

    @Test
    fun fetchLiveBillMakesZeroHttpCallsAndReturnsNull() = runTest {
        var httpCalls = 0
        val client = mockHttpClient {
            httpCalls += 1
            respond("{}", HttpStatusCode.OK)
        }
        val bridge = InMemoryCookieBridge()
        val connector = BigBasketConnector(
            httpClient = ProviderHttpClient(bbNowConfig(), client, bridge),
            sessionGate = ProviderSessionGate(warmer = NoopWarmer()),
            cookieBridge = bridge,
            delayFn = {},
        )

        val quote = connector.fetchLiveBill(
            items = listOf(
                DesiredCartItem("400123", "Eggs", 2, 5400L, 6000L, ProviderCartHandle.Simple("400123")),
            ),
            account = AccountPreferences(),
            context = StoreContext(PlatformId.BBNOW, samplePin.addressId),
            pin = samplePin,
        )
        assertNull(quote)
        assertEquals(0, httpCalls)
    }

    @Test
    fun syncCartHandlesQtyExceededStepDownPacingBillExtractionAndRevert() = runTest {
        val recordedDelays = mutableListOf<Long>()
        val incrQuantities = mutableListOf<Int>()
        val decrCalls = mutableListOf<String>()

        val client = mockHttpClient { request ->
            assertBbNowIsolationHeaders(request)
            val path = request.url.encodedPath
            val bodyText = (request.body as? TextContent)?.text.orEmpty()
            val responseBody = when {
                path.contains("cart/summary") -> """
                    { "response": { "cart_info": { "items": [] } } }
                """.trimIndent()
                path.contains("c-incr-i") -> {
                    assertEquals("csrf-xyz", request.headers["x-csurftoken"])
                    if (bodyText.contains("\"qty\":3")) {
                        incrQuantities.add(3)
                        """{ "errType": "ProdAddQtyExceeded", "message": "Max qty exceeded" }"""
                    } else {
                        incrQuantities.add(2)
                        """{ "response": { "status": "ok" } }"""
                    }
                }
                path.contains("c-decr-i") -> {
                    assertEquals("csrf-xyz", request.headers["x-csurftoken"])
                    decrCalls.add(bodyText)
                    """{ "response": { "status": "ok" } }"""
                }
                path.contains("order/v3/basket/detail") -> """{ "qc_info": { "qc_items": [] } }"""
                path.contains("order/v3/checkout") -> """{ "poId": "PO-998877" }"""
                path.contains("potentialorder/PO-998877/summary") -> """
                    {
                      "order_details": {
                        "sub_total": 108.0,
                        "final_total": 133.0,
                        "charges": [
                          { "slug": "delivery_charge", "description": "Delivery Charge", "charge": 20.0, "waive_off_applied": false },
                          { "slug": "handling_fee", "description": "Handling Fee", "charge": 5.0, "waive_off_applied": false }
                        ]
                      }
                    }
                """.trimIndent()
                else -> error("Unexpected path: $path")
            }
            respond(
                content = responseBody,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val bridge = InMemoryCookieBridge(mutableMapOf("csurftoken" to "csrf-xyz"))
        val connector = BigBasketConnector(
            httpClient = ProviderHttpClient(bbNowConfig(mutationDelayMs = 350L), client, bridge),
            sessionGate = ProviderSessionGate(warmer = NoopWarmer()),
            cookieBridge = bridge,
            delayFn = { ms -> recordedDelays.add(ms) },
        )
        val context = StoreContext(PlatformId.BBNOW, samplePin.addressId, darkStoreId = "fc-88", etaMinutes = 12)

        val emptySync = connector.syncCheckoutCart(
            items = emptyList(),
            policy = PreExistingCartPolicy.REPLACED,
            ledger = null,
            context = context,
            pin = samplePin,
        )
        assertFalse(emptySync.synced)

        val result = connector.syncCheckoutCart(
            items = listOf(
                DesiredCartItem("400123", "Farm Fresh Eggs", 3, 5400L, 6000L, ProviderCartHandle.Simple("400123")),
            ),
            policy = PreExistingCartPolicy.REPLACED,
            ledger = null,
            context = context,
            pin = samplePin,
        )

        assertTrue(result.synced)
        assertEquals(listOf(3, 2), incrQuantities)
        assertEquals(listOf(350L), recordedDelays)

        val quote = assertNotNull(result.quote)
        assertEquals(QuoteFreshness.LIVE_CART_BILL, quote.quoteFreshness)
        assertEquals(10800L, quote.itemSubtotalPaise)
        assertEquals(2000L, quote.fees.deliveryPaise)
        assertEquals(500L, quote.fees.handlingPaise)
        assertEquals(13300L, quote.netPayablePaise)
        assertEquals(2, quote.lineItems.first().quantity)

        val ledger = assertNotNull(result.updatedLedger)
        val reverted = connector.revertShadowCart(ledger, context, samplePin)
        assertTrue(reverted)
        assertEquals(1, decrCalls.size)
        assertTrue(decrCalls.first().contains("\"qty\":2"))

        val handoff = connector.buildCheckoutHandoff(result, context)
        assertEquals(AppHandoffSupport.CLEAR_FIRST_TIP, handoff.appHandoffSupport)
    }

    @Test
    fun signedInAddressSyncSendsBbNowIsolationHeaders() = runTest {
        val addressCalls = mutableListOf<String>()
        val client = mockHttpClient { request ->
            assertBbNowIsolationHeaders(request)
            val path = request.url.encodedPath
            val body = when {
                path.contains("cart/summary") -> """{ "response": { "cart_info": { "items": [] } } }"""
                path.contains("member-svc/v2/address") -> {
                    addressCalls.add(path)
                    """{ "id": 987654, "is_partial": true }"""
                }
                path.contains("current-delivery-address") -> {
                    addressCalls.add(path)
                    """{ "status": "ok" }"""
                }
                path.contains("c-incr-i") -> """{ "response": { "status": "ok" } }"""
                path.contains("order/v3/basket/detail") -> """{ "qc_info": { "qc_items": [] } }"""
                path.contains("order/v3/checkout") -> """{ "poId": "PO-1122" }"""
                path.contains("potentialorder/PO-1122/summary") -> """
                    { "order_details": { "sub_total": 54.0, "final_total": 54.0, "charges": [] } }
                """.trimIndent()
                else -> error("Unexpected path: $path")
            }
            respond(
                content = body,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val bridge = InMemoryCookieBridge(
            mutableMapOf(
                "BBAUTHTOKEN" to "auth-token-123",
                "csurftoken" to "csrf-123",
            ),
        )
        val connector = BigBasketConnector(
            httpClient = ProviderHttpClient(bbNowConfig(), client, bridge),
            sessionGate = ProviderSessionGate(warmer = NoopWarmer()),
            cookieBridge = bridge,
            delayFn = {},
        )
        val result = connector.syncCheckoutCart(
            items = listOf(
                DesiredCartItem("400123", "Eggs", 1, 5400L, 6000L, ProviderCartHandle.Simple("400123")),
            ),
            policy = PreExistingCartPolicy.REPLACED,
            ledger = null,
            context = StoreContext(PlatformId.BBNOW, samplePin.addressId),
            pin = samplePin,
        )

        assertTrue(result.synced)
        assertEquals(
            listOf("/member-svc/v2/address/", "/member-svc/v2/member/current-delivery-address/"),
            addressCalls,
        )
    }

    @Test
    fun replacesSkuMapCartAndCombinesPackDescWithoutDoublingQty() = runTest {
        val decrBodies = mutableListOf<String>()
        val incrBodies = mutableListOf<String>()
        val client = mockHttpClient { request ->
            val path = request.url.encodedPath
            val bodyText = (request.body as? TextContent)?.text.orEmpty()
            val responseBody = when {
                path.contains("listing-svc/v2/products") -> """
                    {
                      "tabs": [{
                        "product_info": {
                          "page": 1,
                          "number_of_pages": 1,
                          "products": [{
                            "id": "400999",
                            "desc": "Amul Gold Homogenised Standardised Milk",
                            "brand": { "name": "Amul" },
                            "w": "1 L",
                            "pack_desc": "Tetra Pak",
                            "pricing": { "discount": { "prim_price": { "sp": "83.00" }, "mrp": "83.00" } },
                            "availability": { "avail_status": "001" }
                          }]
                        }
                      }]
                    }
                """.trimIndent()
                path.contains("cart/summary") -> """
                    { "response": { "cart_info": { "111222": 1, "400999": 3, "total_qty": 4 } } }
                """.trimIndent()
                path.contains("c-decr-i") -> {
                    decrBodies.add(bodyText)
                    """{ "response": { "status": "ok" } }"""
                }
                path.contains("c-incr-i") -> {
                    incrBodies.add(bodyText)
                    """{ "response": { "status": "ok" } }"""
                }
                path.contains("order/v3/basket/detail") -> """{ "qc_info": { "qc_items": [] } }"""
                path.contains("order/v3/checkout") -> """{ "poId": "PO-5566" }"""
                path.contains("potentialorder/PO-5566/summary") -> """
                    { "order_details": { "sub_total": 249.0, "final_total": 249.0, "charges": [] } }
                """.trimIndent()
                else -> error("Unexpected path: $path")
            }
            respond(
                content = responseBody,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val bridge = InMemoryCookieBridge(mutableMapOf("csurftoken" to "csrf-map"))
        val connector = BigBasketConnector(
            httpClient = ProviderHttpClient(bbNowConfig(mutationDelayMs = 0L), client, bridge),
            sessionGate = ProviderSessionGate(warmer = NoopWarmer()),
            cookieBridge = bridge,
            delayFn = {},
        )
        val context = StoreContext(PlatformId.BBNOW, samplePin.addressId)

        val offers = connector.search("amul gold", context, samplePin)
        assertEquals("1 L Tetra Pak", offers.first().packText)

        val result = connector.syncCheckoutCart(
            items = listOf(
                DesiredCartItem("400999", "Amul Gold", 3, 8300L, 8300L, ProviderCartHandle.Simple("400999")),
            ),
            policy = PreExistingCartPolicy.REPLACED,
            ledger = null,
            context = context,
            pin = samplePin,
        )
        assertTrue(result.synced)
        assertEquals(1, decrBodies.size)
        assertTrue(decrBodies.first().contains("\"prod_id\":\"111222\""))
        assertTrue(decrBodies.first().contains("\"qty\":1"))
        // Existing qty for 400999 was already 3, so we must NOT increment again.
        assertTrue(incrBodies.isEmpty())
    }

    @Test
    fun fallsBackToBasketDetailWhenCartSummaryIsEmpty() = runTest {
        val decrBodies = mutableListOf<String>()
        val client = mockHttpClient { request ->
            val path = request.url.encodedPath
            val bodyText = (request.body as? TextContent)?.text.orEmpty()
            val responseBody = when {
                path.contains("cart/summary") -> """{ "response": { "cart_info": {} } }"""
                path.contains("order/v3/basket/detail") -> """
                    {
                      "items": [
                        { "sku_id": 555666, "p_desc": "Old Milk", "qty": 2 }
                      ]
                    }
                """.trimIndent()
                path.contains("c-decr-i") -> {
                    decrBodies.add(bodyText)
                    """{ "response": { "status": "ok" } }"""
                }
                path.contains("c-incr-i") -> """{ "response": { "status": "ok" } }"""
                path.contains("order/v3/checkout") -> """{ "poId": "PO-7788" }"""
                path.contains("potentialorder/PO-7788/summary") -> """
                    { "order_details": { "sub_total": 83.0, "final_total": 83.0, "charges": [] } }
                """.trimIndent()
                else -> error("Unexpected path: $path")
            }
            respond(
                content = responseBody,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val bridge = InMemoryCookieBridge(mutableMapOf("csurftoken" to "csrf-fb"))
        val connector = BigBasketConnector(
            httpClient = ProviderHttpClient(bbNowConfig(mutationDelayMs = 0L), client, bridge),
            sessionGate = ProviderSessionGate(warmer = NoopWarmer()),
            cookieBridge = bridge,
            delayFn = {},
        )
        val context = StoreContext(PlatformId.BBNOW, samplePin.addressId)

        val result = connector.syncCheckoutCart(
            items = listOf(
                DesiredCartItem("400999", "Amul Gold", 1, 8300L, 8300L, ProviderCartHandle.Simple("400999")),
            ),
            policy = PreExistingCartPolicy.REPLACED,
            ledger = null,
            context = context,
            pin = samplePin,
        )
        assertTrue(result.synced)
        assertEquals(1, decrBodies.size)
        assertTrue(decrBodies.first().contains("\"prod_id\":\"555666\""))
        assertTrue(decrBodies.first().contains("\"qty\":2"))
    }
}
