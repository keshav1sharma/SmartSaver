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
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BlinkitConnectorTest {
    private val pin = DeliveryPin(
        addressId = "addr-1",
        label = "Home",
        lat = 12.9716,
        lng = 77.5946,
        pincode = "560001",
        city = "Bengaluru",
    )

    private fun blinkitConfig(): ProviderConfig = ProviderConfig(
        schemaVersion = 1,
        platformId = PlatformId.BLINKIT,
        publishSeq = 1L,
        minClientVersion = "1.0.0",
        enabled = true,
        allowedOrigins = listOf("https://blinkit.com"),
        capabilities = ProviderCapabilities(
            guestSearch = true,
            warmMode = WarmMode.NONE,
            addressSyncMode = AddressSyncMode.HEADER,
            cartTransferMode = CartTransferMode.SHARE_CART_DEEPLINK,
            appHandoffSupport = AppHandoffSupport.DIRECT_CART,
            appHandoffNote = "Opens Blinkit directly with your synced cart.",
            supportsOrderHistory = true,
        ),
        feeSlabs = FeeSlabs(
            minOrderPaise = 9900L,
            freeDeliveryThresholdPaise = 19900L,
            baseDeliveryFeePaise = 2500L,
            smallCartThresholdPaise = 9900L,
            smallCartFeePaise = 2000L,
            handlingFeePaise = 900L,
        ),
        knobs = mapOf(
            "searchPages" to KnobSpec(value = JsonPrimitive(2), type = "int", min = 1, max = 6),
            "searchPageSize" to KnobSpec(value = JsonPrimitive(12), type = "int", min = 1, max = 48),
            "searchResultLimit" to KnobSpec(value = JsonPrimitive(40), type = "int", min = 1, max = 200),
        ),
        rateLimits = RateLimits(
            maxConcurrentRequests = 2,
            searchCooldownMs = 60_000L,
            challengeCooldownMs = 600_000L,
        ),
        authSignals = AuthSignals(
            expiredHttpStatuses = listOf(401, 403),
            detectHtmlOnJson = true,
            challengedHttpStatuses = listOf(202, 429),
            upgradeRequiredStatuses = listOf(426),
        ),
        deepLinks = DeepLinks(
            androidPackages = listOf("com.grofers.customerapp"),
            fallbackWebUrl = "https://blinkit.com/cart",
        ),
    )

    private class FakeCookieBridge(var cookieHeader: String? = null) : CookieBridge {
        override suspend fun getCookieHeader(url: String): String? = cookieHeader
        override suspend fun persistSetCookies(url: String, setCookieHeaders: List<String>) {}
        override suspend fun snapshot(origin: String): String = cookieHeader.orEmpty()
    }

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun checkServiceabilityAndEtaParsesMetadataAndHeaders() = runTest {
        var sawEtaLat: String? = null
        var sawEtaLon: String? = null
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/location/info" -> {
                    assertEquals("12.9716", request.url.parameters["lat"])
                    assertEquals("77.5946", request.url.parameters["lon"])
                    respond(
                        content = """{"is_serviceable":true,"merchant_id":"m-101"}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders(),
                    )
                }

                "/v1/consumerweb/eta" -> {
                    sawEtaLat = request.headers["lat"]
                    sawEtaLon = request.headers["lon"]
                    respond(
                        content = """{"eta_in_minutes":11,"status_code":200}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders(),
                    )
                }

                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        }

        val bridge = FakeCookieBridge()
        val client = ProviderHttpClient(blinkitConfig(), HttpClient(engine), bridge)
        val connector = BlinkitConnector(client, bridge)

        val ctx = connector.checkServiceabilityAndEta(pin)
        assertEquals(PlatformId.BLINKIT, ctx.platformId)
        assertTrue(ctx.isServiceable)
        assertEquals(11, ctx.etaMinutes)
        assertEquals("m-101", ctx.darkStoreId)
        assertEquals(9900L, ctx.minOrderPaise)
        assertEquals("12.9716", sawEtaLat)
        assertEquals("77.5946", sawEtaLon)
    }

    @Test
    fun guestSearchParsesSimpleHandlesAndIntegerPaise() = runTest {
        var requests = 0
        val engine = MockEngine { request ->
            requests += 1
            assertEquals("12.9716", request.headers["lat"])
            assertEquals("77.5946", request.headers["lon"])
            assertNull(request.headers["access_token"])
            if (requests == 1) {
                respond(content = SEARCH_FIXTURE, status = HttpStatusCode.OK, headers = jsonHeaders())
            } else {
                respond(content = """{"is_success":true,"response":{"snippets":[]}}""", status = HttpStatusCode.OK, headers = jsonHeaders())
            }
        }

        val bridge = FakeCookieBridge()
        val client = ProviderHttpClient(blinkitConfig(), HttpClient(engine), bridge)
        val connector = BlinkitConnector(client, bridge)
        val ctx = StoreContext(platformId = PlatformId.BLINKIT, addressId = pin.addressId)

        val offers = connector.search("milk", ctx, pin)
        assertEquals(2, offers.size)

        val tonedMilk = offers[0]
        assertEquals(PlatformId.BLINKIT, tonedMilk.platformId)
        assertEquals("400101", tonedMilk.catalogId)
        assertEquals("Amul Taaza Toned Milk", tonedMilk.title)
        assertEquals("Amul", tonedMilk.brand)
        assertEquals("500 ml", tonedMilk.packText)
        assertEquals(2750L, tonedMilk.pricePaise)
        assertEquals(2800L, tonedMilk.mrpPaise)
        assertTrue(tonedMilk.inStock)
        assertEquals(ProviderCartHandle.Simple("400101"), tonedMilk.cartHandle)
        assertEquals("https://cdn.example/milk-500.png", tonedMilk.imageUrl)

        val oosMilk = offers[1]
        assertEquals("400102", oosMilk.catalogId)
        assertFalse(oosMilk.inStock)
        assertEquals(5400L, oosMilk.pricePaise)
        assertEquals(ProviderCartHandle.Simple("400102"), oosMilk.cartHandle)
    }

    @Test
    fun fetchLiveBillParsesAllChargesAndFreeDeliveryGap() = runTest {
        val engine = MockEngine { request ->
            assertEquals("/v5/carts", request.url.encodedPath)
            assertEquals("tok-1", request.headers["access_token"])
            assertEquals("key-1", request.headers["auth_key"])
            respond(content = BILL_FIXTURE, status = HttpStatusCode.OK, headers = jsonHeaders())
        }

        val bridge = FakeCookieBridge(cookieHeader = "gr_1_deviceId=dev-42")
        val client = ProviderHttpClient(blinkitConfig(), HttpClient(engine), bridge)
        val connector = BlinkitConnector(
            httpClient = client,
            cookieBridge = bridge,
            tokenProvider = { BlinkitSessionTokens(accessToken = "tok-1", authKey = "key-1") },
        )

        val items = listOf(
            DesiredCartItem(
                catalogId = "400101",
                title = "Amul Taaza Toned Milk",
                quantity = 2,
                unitPricePaise = 2750L,
                mrpPaise = 2800L,
                cartHandle = ProviderCartHandle.Simple("400101"),
            ),
            DesiredCartItem(
                catalogId = "400102",
                title = "Fresh Curd",
                quantity = 1,
                unitPricePaise = 4000L,
                mrpPaise = 4500L,
                cartHandle = ProviderCartHandle.Simple("400102"),
            ),
        )
        val ctx = StoreContext(platformId = PlatformId.BLINKIT, addressId = pin.addressId, etaMinutes = 12)
        val quote = connector.fetchLiveBill(items, AccountPreferences(isSignedIn = true), ctx, pin)

        assertNotNull(quote)
        assertEquals(QuoteStatus.PARTIAL_OOS, quote.status)
        assertEquals(QuoteFreshness.LIVE_CART_BILL, quote.quoteFreshness)
        assertEquals(9500L, quote.itemSubtotalPaise)
        assertEquals(10100L, quote.mrpTotalPaise)
        assertEquals(1, quote.missingItemsCount)
        assertEquals(MatchType.EXACT, quote.lineItems[0].matchType)
        assertEquals(MatchType.OOS, quote.lineItems[1].matchType)
        assertEquals(2500L, quote.fees.deliveryPaise)
        assertEquals(900L, quote.fees.handlingPaise)
        assertEquals(2000L, quote.fees.smallCartPaise)
        assertEquals(1000L, quote.fees.surgePaise)
        assertEquals(500L, quote.fees.slotPaise)
        assertEquals(270L, quote.fees.taxOnChargesPaise)
        assertEquals(30L, quote.fees.otherPaise)
        assertEquals(19900L, quote.freeDeliveryThresholdPaise)
        assertEquals(10400L, quote.amountToFreeDeliveryPaise)
        assertEquals(16700L, quote.netPayablePaise)
        assertEquals(12, quote.etaMinutes)
        assertEquals(AppHandoffSupport.DIRECT_CART, quote.checkout.appHandoffSupport)
    }

    @Test
    fun fetchLiveBillRefreshesTokensOnceOn401() = runTest {
        var billCalls = 0
        var refreshCalls = 0
        val observedTokens = mutableListOf<String?>()

        val engine = MockEngine { request ->
            billCalls += 1
            observedTokens.add(request.headers["access_token"])
            if (billCalls == 1) {
                respond("""{"error":"unauthorized"}""", HttpStatusCode.Unauthorized, jsonHeaders())
            } else {
                respond(BILL_FIXTURE, HttpStatusCode.OK, jsonHeaders())
            }
        }

        val bridge = FakeCookieBridge()
        val client = ProviderHttpClient(blinkitConfig(), HttpClient(engine), bridge)
        val connector = BlinkitConnector(
            httpClient = client,
            cookieBridge = bridge,
            tokenProvider = { BlinkitSessionTokens("expired-tok", "expired-key") },
            tokenRefresher = {
                refreshCalls += 1
                BlinkitSessionTokens("fresh-tok", "fresh-key")
            },
        )

        val item = DesiredCartItem(
            catalogId = "400101",
            title = "Milk",
            quantity = 1,
            unitPricePaise = 2750L,
            mrpPaise = 2800L,
            cartHandle = ProviderCartHandle.Simple("400101"),
        )
        val quote = connector.fetchLiveBill(
            listOf(item),
            AccountPreferences(isSignedIn = true),
            StoreContext(PlatformId.BLINKIT, pin.addressId),
            pin,
        )

        assertNotNull(quote)
        assertEquals(1, refreshCalls)
        assertEquals(2, billCalls)
        assertEquals(listOf<String?>("expired-tok", "fresh-tok"), observedTokens)
        assertEquals(QuoteFreshness.LIVE_CART_BILL, quote.quoteFreshness)
    }

    @Test
    fun syncCheckoutCartBuildsPreloadAndShareDeeplink() = runTest {
        var sentDeviceId: String? = null
        var sentBody = ""
        val engine = MockEngine { request ->
            assertEquals("/v1/assist/cart/share", request.url.encodedPath)
            sentDeviceId = request.headers["device_id"]
            sentBody = request.body.toByteArray().decodeToString()
            respond(SHARE_CART_FIXTURE, HttpStatusCode.OK, jsonHeaders())
        }

        val bridge = FakeCookieBridge(cookieHeader = "gr_1_deviceId=device-abc; other=1")
        val client = ProviderHttpClient(blinkitConfig(), HttpClient(engine), bridge)
        val connector = BlinkitConnector(client, bridge)
        val ctx = StoreContext(PlatformId.BLINKIT, pin.addressId)

        val item = DesiredCartItem(
            catalogId = "400101",
            title = "Amul Taaza Toned Milk",
            quantity = 2,
            unitPricePaise = 2750L,
            mrpPaise = 2800L,
            cartHandle = ProviderCartHandle.Simple("400101"),
            packText = "500 ml",
        )

        val emptyResult = connector.syncCheckoutCart(emptyList(), PreExistingCartPolicy.UNTOUCHED, null, ctx, pin)
        assertFalse(emptyResult.synced)
        assertNotNull(emptyResult.errorMessage)

        val syncResult = connector.syncCheckoutCart(listOf(item), PreExistingCartPolicy.REPLACED, null, ctx, pin)
        assertTrue(syncResult.synced)
        assertEquals("device-abc", sentDeviceId)
        assertTrue(sentBody.contains("400101"))
        assertEquals("https://blinkit.com/sc/shared-123", syncResult.shareCartUrl)
        val preloadJson = syncResult.localStoragePayload[BlinkitConnector.LOCAL_STORAGE_CART_KEY]
        assertNotNull(preloadJson)
        val preloadObj = Json.parseToJsonElement(preloadJson).jsonObject
        val preloadItems = preloadObj["items"]!!.jsonObject
        val preloadProduct = preloadItems["400101"]!!.jsonObject["product"]!!.jsonObject
        assertEquals(400101, preloadProduct["product_id"]!!.jsonPrimitive.content.toInt())
        assertEquals("500 ml", preloadProduct["unit"]!!.jsonPrimitive.content)
        assertEquals(2, preloadItems["400101"]!!.jsonObject["quantity"]!!.jsonPrimitive.content.toInt())
        assertTrue(preloadObj.containsKey("cartItems"))

        val locationJson = syncResult.localStoragePayload[BlinkitConnector.LOCAL_STORAGE_LOCATION_KEY]
        assertNotNull(locationJson)
        val coords = Json.parseToJsonElement(locationJson).jsonObject["coords"]!!.jsonObject
        assertEquals(pin.lat, coords["lat"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        assertEquals(pin.lng, coords["lon"]!!.jsonPrimitive.content.toDouble(), 0.0001)

        val handoff = connector.buildCheckoutHandoff(syncResult, ctx)
        assertEquals(PlatformId.BLINKIT, handoff.platformId)
        assertEquals(AppHandoffSupport.DIRECT_CART, handoff.appHandoffSupport)
        assertEquals("https://blinkit.com/sc/shared-123", handoff.shareCartDeeplink)
        assertEquals("https://blinkit.com/cart", handoff.checkoutUrl)
    }

    @Test
    fun signOutIncrementsSessionGenerationAndInvokesCallback() = runTest {
        var signedOut = false
        val bridge = FakeCookieBridge()
        val client = ProviderHttpClient(blinkitConfig(), HttpClient(MockEngine { respond("{}") }), bridge)
        val connector = BlinkitConnector(client, bridge, onSignOutCallback = { signedOut = true })

        val before = client.sessionGeneration
        connector.signOut()
        assertEquals(before + 1L, client.sessionGeneration)
        assertTrue(signedOut)
    }

    @Test
    fun searchParsesCurrentSnippetLayoutWithFormattedRupeePrices() = runTest {
        val bridge = FakeCookieBridge()
        val liveFixture = """
            {
              "is_success": true,
              "response": {
                "snippets": [
                  {
                    "data": {
                      "identity": { "id": "product_container" },
                      "title": { "text": "Showing results for \"milk\"" }
                    },
                    "widget_type": "image_text_vr_type_header"
                  },
                  {
                    "data": {
                      "identity": { "id": "735586" },
                      "name": { "text": "Country Delight 25 g High Protein Milk" },
                      "variant": { "text": "450 ml" },
                      "normal_price": { "text": "₹57" },
                      "mrp": { "text": "₹60" },
                      "inventory": 1,
                      "is_sold_out": false,
                      "product_state": "available",
                      "image": { "url": "https://cdn.grofers.com/example-milk.png" },
                      "atc_action": {
                        "add_to_cart": {
                          "cart_item": {
                            "product_id": 735586,
                            "product_name": "Country Delight 25 g High Protein Milk",
                            "price": 57,
                            "mrp": 60,
                            "unit": "450 ml",
                            "brand": "Country Delight",
                            "image_url": "https://cdn.grofers.com/example-milk.png"
                          }
                        }
                      }
                    }
                  }
                ]
              }
            }
        """.trimIndent()
        val mockEngine = MockEngine {
            respond(
                content = liveFixture,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val client = ProviderHttpClient(blinkitConfig(), HttpClient(mockEngine), bridge)
        val connector = BlinkitConnector(client, bridge)

        val offers = connector.search("milk", StoreContext(PlatformId.BLINKIT, "addr-1"), pin)
        assertEquals(1, offers.size)
        val first = offers.first()
        assertEquals("735586", first.catalogId)
        assertEquals("Country Delight 25 g High Protein Milk", first.title)
        assertEquals("Country Delight", first.brand)
        assertEquals("450 ml", first.packText)
        assertEquals(5700L, first.pricePaise)
        assertEquals(6000L, first.mrpPaise)
        assertTrue(first.inStock)
        assertEquals("https://cdn.grofers.com/example-milk.png", first.imageUrl)
    }

    @Test
    fun syncCheckoutCartGroupsDuplicateItemsAndUsesImageUrl() = runTest {
        var capturedBody = ""
        val engine = MockEngine { request ->
            capturedBody = request.body.toByteArray().decodeToString()
            respond(
                content = """{"data":{"shared_cart_id":"sc-9","deferred_deeplink":"https://link.blinkit.com/sc-9"}}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }
        val bridge = FakeCookieBridge(cookieHeader = "gr_1_deviceId=dev-9")
        val client = ProviderHttpClient(blinkitConfig(), HttpClient(engine), bridge)
        val connector = BlinkitConnector(client, bridge)
        val items = listOf(
            DesiredCartItem(
                catalogId = "19512",
                title = "Amul Taaza Toned Milk",
                quantity = 1,
                unitPricePaise = 2750L,
                mrpPaise = 2800L,
                cartHandle = ProviderCartHandle.Simple("19512"),
                imageUrl = "https://cdn.grofers.com/amul.png",
            ),
            DesiredCartItem(
                catalogId = "19512",
                title = "Amul Taaza Toned Milk",
                quantity = 2,
                unitPricePaise = 2750L,
                mrpPaise = 2800L,
                cartHandle = ProviderCartHandle.Simple("19512"),
                imageUrl = "https://cdn.grofers.com/amul.png",
            ),
        )

        val result = connector.syncCheckoutCart(
            items = items,
            policy = PreExistingCartPolicy.UNTOUCHED,
            ledger = null,
            context = StoreContext(PlatformId.BLINKIT, pin.addressId),
            pin = pin,
        )

        assertTrue(result.synced)
        assertEquals("https://link.blinkit.com/sc-9", result.shareCartUrl)
        val bodyObj = Json.parseToJsonElement(capturedBody).jsonObject
        assertEquals(3, bodyObj["total_items"]!!.jsonPrimitive.content.toInt())
        assertEquals(84, bodyObj["cart_value"]!!.jsonPrimitive.content.toInt())
        val line = bodyObj["items"]!!.jsonArray.single().jsonObject
        assertEquals("19512", line["product_id"]!!.jsonPrimitive.content)
        assertEquals(3, line["quantity"]!!.jsonPrimitive.content.toInt())
        assertEquals("https://cdn.grofers.com/amul.png", line["image_url"]!!.jsonPrimitive.content)
    }

    @Test
    fun searchForwardsSignedInAuthHeadersAndDeviceId() = runTest {
        var sentAccessToken: String? = null
        var sentAuthKey: String? = null
        var sentDeviceId: String? = null
        val engine = MockEngine { request ->
            sentAccessToken = request.headers["access_token"]
            sentAuthKey = request.headers["auth_key"]
            sentDeviceId = request.headers["device_id"]
            respond(content = SEARCH_FIXTURE, status = HttpStatusCode.OK, headers = jsonHeaders())
        }

        val bridge = FakeCookieBridge()
        val client = ProviderHttpClient(blinkitConfig(), HttpClient(engine), bridge)
        val connector = BlinkitConnector(
            httpClient = client,
            cookieBridge = bridge,
            tokenProvider = {
                BlinkitSessionTokens(
                    accessToken = "signed-in-token",
                    authKey = "signed-in-key",
                    deviceId = "dev-local-1",
                )
            },
        )

        val offers = connector.search("milk", StoreContext(PlatformId.BLINKIT, pin.addressId), pin)
        assertEquals(2, offers.size)
        assertEquals("signed-in-token", sentAccessToken)
        assertEquals("signed-in-key", sentAuthKey)
        assertEquals("dev-local-1", sentDeviceId)
    }

    @Test
    fun fetchLiveBillParsesTotalCostSurgeObjectAndRepricedItems() = runTest {
        var sentDeviceId: String? = null
        val liveFixture = """
            {
              "cart_data": {
                "bill_details": {
                  "total_cost": 31,
                  "total_mrp": 39,
                  "delivery_charge": 35,
                  "additional_charge": 35,
                  "surge_charge_v2": {
                    "surge_amount": 5,
                    "small_cart_fee": 15
                  },
                  "slot_charge": 0,
                  "total_tax_on_charges": 0,
                  "round_off_amount": 0,
                  "payable_amount": 106,
                  "bill_total": 106,
                  "free_delivery_mov": 99,
                  "flat_delivery_charge_attributes": {
                    "graded_delivery_charge_constructs": [
                      { "min_amount": 0, "delivery_charge": 35 },
                      { "min_amount": 199, "delivery_charge": 0 }
                    ]
                  }
                }
              },
              "shipments": [
                {
                  "items": [
                    { "product_id": "23343", "price": 31, "mrp": 39, "quantity": 1, "unavailable_quantity": 0 }
                  ]
                }
              ]
            }
        """.trimIndent()

        val engine = MockEngine { request ->
            sentDeviceId = request.headers["device_id"]
            respond(content = liveFixture, status = HttpStatusCode.OK, headers = jsonHeaders())
        }

        val bridge = FakeCookieBridge()
        val client = ProviderHttpClient(blinkitConfig(), HttpClient(engine), bridge)
        val connector = BlinkitConnector(
            httpClient = client,
            cookieBridge = bridge,
            tokenProvider = {
                BlinkitSessionTokens(
                    accessToken = "tok-live",
                    authKey = "key-live",
                    deviceId = "dev-storage-99",
                )
            },
        )

        val quote = connector.fetchLiveBill(
            items = listOf(
                DesiredCartItem(
                    catalogId = "23343",
                    title = "English Cucumber",
                    quantity = 1,
                    unitPricePaise = 2900L,
                    mrpPaise = 3600L,
                    cartHandle = ProviderCartHandle.Simple("23343"),
                ),
            ),
            account = AccountPreferences(isSignedIn = false),
            context = StoreContext(PlatformId.BLINKIT, pin.addressId, etaMinutes = 11),
            pin = pin,
        )

        assertNotNull(quote)
        assertEquals("dev-storage-99", sentDeviceId)
        assertEquals(3100L, quote.itemSubtotalPaise)
        assertEquals(3100L, quote.lineItems.single().unitPricePaise)
        assertEquals(3900L, quote.mrpTotalPaise)
        assertEquals(3500L, quote.fees.deliveryPaise)
        assertEquals(3500L, quote.fees.handlingPaise)
        assertEquals(500L, quote.fees.surgePaise)
        assertEquals(19900L, quote.freeDeliveryThresholdPaise)
        assertEquals(16800L, quote.amountToFreeDeliveryPaise)
        assertEquals(10600L, quote.netPayablePaise)
    }

    companion object {
        private val SEARCH_FIXTURE = """
            {
              "is_success": true,
              "response": {
                "snippets": [
                  {
                    "data": {
                      "variant_list": [
                        {
                          "product_id": "400101",
                          "title": { "text": "Amul Taaza Toned Milk" },
                          "brand_name": "Amul",
                          "variant": "500 ml",
                          "normal_price": 27.5,
                          "mrp": 28,
                          "inventory": 6,
                          "is_sold_out": false,
                          "product_state": "available",
                          "media_container": {
                            "items": [
                              { "image": { "url": "https://cdn.example/milk-500.png" } }
                            ]
                          }
                        },
                        {
                          "product_id": "400102",
                          "title": { "text": "Amul Gold Full Cream Milk" },
                          "brand_name": { "text": "Amul" },
                          "variant": "1 L",
                          "normal_price": 54,
                          "mrp": 54,
                          "inventory": 0,
                          "is_sold_out": true,
                          "product_state": "out_of_stock"
                        }
                      ]
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        private val BILL_FIXTURE = """
            {
              "cart_data": {
                "bill_details": {
                  "item_total": 95,
                  "delivery_charge": 25,
                  "additional_charge": 9,
                  "small_cart_charge": 20,
                  "surge_charge_v2": 10,
                  "slot_charge": 5,
                  "total_tax_on_charges": 2.7,
                  "round_off_amount": 0.3,
                  "free_delivery_mov": 199,
                  "payable_amount": 167,
                  "bill_total": 167
                }
              },
              "shipments": [
                {
                  "items": [
                    { "product_id": "400102", "unavailable_quantity": 1 }
                  ]
                }
              ]
            }
        """.trimIndent()

        private val SHARE_CART_FIXTURE = """
            {
              "data": {
                "shared_cart_id": "shared-123",
                "deferred_deeplink": "https://blinkit.com/sc/shared-123"
              }
            }
        """.trimIndent()
    }
}
