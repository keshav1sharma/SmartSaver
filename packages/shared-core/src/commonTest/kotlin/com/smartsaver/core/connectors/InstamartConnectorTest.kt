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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InstamartConnectorTest {

    private class InMemoryCookieBridge(
        initialCookies: MutableMap<String, String> = mutableMapOf(),
    ) : CookieBridge {
        val cookies = initialCookies
        val persistedWrites = mutableListOf<List<String>>()

        override suspend fun getCookieHeader(url: String): String? =
            cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }.ifBlank { null }

        override suspend fun persistSetCookies(url: String, setCookieHeaders: List<String>) {
            persistedWrites.add(setCookieHeaders)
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

    private fun instamartConfig(): ProviderConfig = ProviderConfig(
        schemaVersion = 1,
        platformId = PlatformId.INSTAMART,
        publishSeq = 1L,
        minClientVersion = "1.0.0",
        enabled = true,
        allowedOrigins = listOf("https://www.swiggy.com"),
        capabilities = ProviderCapabilities(
            guestSearch = true,
            warmMode = WarmMode.HIDDEN_WEBVIEW,
            addressSyncMode = AddressSyncMode.COOKIE,
            cartTransferMode = CartTransferMode.SERVER_REST,
            appHandoffSupport = AppHandoffSupport.HOME_WITH_TIP,
            supportsReadOnlyCartPoll = false,
        ),
        feeSlabs = FeeSlabs(
            minOrderPaise = 9900L,
            freeDeliveryThresholdPaise = 19900L,
            baseDeliveryFeePaise = 2500L,
            smallCartThresholdPaise = 9900L,
            smallCartFeePaise = 1500L,
            handlingFeePaise = 500L,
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
        deepLinks = DeepLinks(fallbackWebUrl = "https://www.swiggy.com/instamart/checkout"),
    )

    private val samplePin = DeliveryPin(
        addressId = "addr-1",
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
    fun numericPodIdGuardRejectsNonNumericPodIdAndAcceptsValidNumericPod() = runTest {
        var callCount = 0
        val client = mockHttpClient {
            callCount += 1
            val body = if (callCount == 1) {
                """
                {
                  "data": {
                    "configs": {
                      "IM_PAGE_CONFIGS": {
                        "configInfo": {
                          "card": {
                            "podDetailsList": [
                              {
                                "podId": "abc-not-numeric",
                                "priority": 1,
                                "serviceabilityDetails": {
                                  "serviceabilityStatus": "SERVICEABLE",
                                  "sla": 12
                                }
                              }
                            ]
                          }
                        }
                      }
                    }
                  }
                }
                """.trimIndent()
            } else {
                """
                {
                  "data": {
                    "configs": {
                      "IM_PAGE_CONFIGS": {
                        "configInfo": {
                          "card": {
                            "podDetailsList": [
                              {
                                "podId": "1384920",
                                "priority": 1,
                                "serviceabilityDetails": {
                                  "serviceabilityStatus": "SERVICEABLE",
                                  "sla": 11
                                }
                              }
                            ]
                          }
                        }
                      }
                    }
                  }
                }
                """.trimIndent()
            }
            respond(
                content = body,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val bridge = InMemoryCookieBridge(mutableMapOf("aws-waf-token" to "stale-token"))
        val warmer = RecordingWarmer()
        val connector = InstamartConnector(
            httpClient = ProviderHttpClient(instamartConfig(), client, bridge),
            sessionGate = ProviderSessionGate(warmer = warmer),
            cookieBridge = bridge,
        )

        val invalidCtx = connector.checkServiceabilityAndEta(samplePin)
        assertFalse(invalidCtx.isServiceable)
        assertNull(invalidCtx.darkStoreId)
        assertEquals(1, warmer.warmCalls)
        assertTrue(bridge.cookies.containsKey("userLocation"))
        assertEquals("true", bridge.cookies["dadl"])
        assertFalse(bridge.cookies.containsKey("aws-waf-token"))

        val validCtx = connector.checkServiceabilityAndEta(samplePin)
        assertTrue(validCtx.isServiceable)
        assertEquals("1384920", validCtx.darkStoreId)
        assertEquals(11, validCtx.etaMinutes)
    }

    @Test
    fun search429TriggersSingleSelectLocationRebindAndRetriesOnce() = runTest {
        val requestedUrls = mutableListOf<String>()
        var searchAttempts = 0
        val client = mockHttpClient { request ->
            val url = request.url.toString()
            requestedUrls.add(url)
            when {
                url.contains("search/v2") && searchAttempts == 0 -> {
                    searchAttempts += 1
                    respond(
                        content = """{"statusMessage":"rate limited"}""",
                        status = HttpStatusCode.TooManyRequests,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                url.contains("select-location/v2") -> {
                    respond(
                        content = """
                        {
                          "data": {
                            "configs": {
                              "IM_PAGE_CONFIGS": {
                                "configInfo": {
                                  "card": {
                                    "podDetailsList": [
                                      {
                                        "podId": "54321",
                                        "priority": 1,
                                        "serviceabilityDetails": { "serviceabilityStatus": "SERVICEABLE", "sla": 9 }
                                      }
                                    ]
                                  }
                                }
                              }
                            }
                          }
                        }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                url.contains("search/v2") -> {
                    searchAttempts += 1
                    respond(
                        content = """
                        {
                          "data": {
                            "cards": [
                              {
                                "card": {
                                  "gridElements": {
                                    "infoWithStyle": {
                                      "items": [
                                        {
                                          "product_id": "PROD-101",
                                          "display_name": "Fresh Toned Milk",
                                          "brand": "Nandini",
                                          "variations": [
                                            {
                                              "id": "ITEM-202",
                                              "spin": "SPIN-303",
                                              "offer_price": 27.5,
                                              "mrp": 30,
                                              "inStock": true,
                                              "weightInGrams": 500
                                            }
                                          ]
                                        }
                                      ]
                                    }
                                  }
                                }
                              }
                            ]
                          }
                        }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                else -> error("Unexpected URL: $url")
            }
        }

        val bridge = InMemoryCookieBridge()
        val connector = InstamartConnector(
            httpClient = ProviderHttpClient(instamartConfig(), client, bridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = bridge,
        )

        val context = StoreContext(PlatformId.INSTAMART, samplePin.addressId, darkStoreId = "11111")
        val offers = connector.search("milk", context, samplePin)

        assertEquals(3, requestedUrls.size)
        assertTrue(requestedUrls[0].contains("search/v2"))
        assertTrue(requestedUrls[1].contains("select-location/v2"))
        assertTrue(requestedUrls[2].contains("search/v2"))
        assertEquals(1, offers.size)
        val offer = offers.first()
        assertEquals(2750L, offer.pricePaise)
        assertEquals(3000L, offer.mrpPaise)
        assertTrue(offer.inStock)
        assertEquals("500 g", offer.packText)
        assertEquals(
            ProviderCartHandle.Instamart(
                productId = "PROD-101",
                itemId = "ITEM-202",
                spin = "SPIN-303",
                storeId = "54321",
            ),
            offer.cartHandle,
        )
    }

    @Test
    fun fetchLiveBillMakesZeroHttpCallsAndReturnsNull() = runTest {
        var httpCalls = 0
        val client = mockHttpClient {
            httpCalls += 1
            respond("{}", HttpStatusCode.OK)
        }
        val bridge = InMemoryCookieBridge()
        val connector = InstamartConnector(
            httpClient = ProviderHttpClient(instamartConfig(), client, bridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = bridge,
        )

        val items = listOf(
            DesiredCartItem(
                catalogId = "ITEM-202",
                title = "Fresh Toned Milk",
                quantity = 2,
                unitPricePaise = 2750L,
                mrpPaise = 3000L,
                cartHandle = ProviderCartHandle.Instamart("PROD-101", "ITEM-202", "SPIN-303", "54321"),
            ),
        )
        val quote = connector.fetchLiveBill(
            items = items,
            account = AccountPreferences(),
            context = StoreContext(PlatformId.INSTAMART, samplePin.addressId, darkStoreId = "54321"),
            pin = samplePin,
        )

        assertNull(quote)
        assertEquals(0, httpCalls)
    }

    @Test
    fun syncCheckoutCartRefusesEmptyWipeAndSyncsSinglePostWithIndexedDbClearFlag() = runTest {
        val calledPaths = mutableListOf<String>()
        val client = mockHttpClient { request ->
            val path = request.url.encodedPath
            calledPaths.add(path)
            when {
                path.endsWith("/checkout/v2/cart/clear") -> respond(
                    content = """{"statusCode":0,"statusMessage":"cleared"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/checkout/v2/cart") -> respond(
                    content = """
                    {
                      "data": {
                        "items": [
                          { "itemId": "ITEM-202", "outOfStock": false }
                        ],
                        "bill": {
                          "billBreakupDetails": {
                            "itemTotal": 55.0,
                            "deliveryFee": 25.0,
                            "deliveryFeeAfterDiscount": 15.0,
                            "packagingFee": 5.0,
                            "smallCartCharge": 0.0,
                            "surgeFee": 0.0,
                            "gst": 2.5,
                            "toPay": 77.5
                          }
                        }
                      }
                    }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> error("Unexpected path: $path")
            }
        }

        val bridge = InMemoryCookieBridge()
        val httpClient = ProviderHttpClient(instamartConfig(), client, bridge)
        val connector = InstamartConnector(
            httpClient = httpClient,
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = bridge,
        )
        val context = StoreContext(PlatformId.INSTAMART, samplePin.addressId, darkStoreId = "54321", etaMinutes = 10)

        val emptyResult = connector.syncCheckoutCart(
            items = emptyList(),
            policy = PreExistingCartPolicy.REPLACED,
            ledger = null,
            context = context,
            pin = samplePin,
        )
        assertFalse(emptyResult.synced)
        assertEquals(0, calledPaths.size)

        val items = listOf(
            DesiredCartItem(
                catalogId = "ITEM-202",
                title = "Fresh Toned Milk",
                quantity = 2,
                unitPricePaise = 2750L,
                mrpPaise = 3000L,
                cartHandle = ProviderCartHandle.Instamart("PROD-101", "ITEM-202", "SPIN-303", "54321"),
            ),
        )
        val syncResult = connector.syncCheckoutCart(
            items = items,
            policy = PreExistingCartPolicy.REPLACED,
            ledger = null,
            context = context,
            pin = samplePin,
        )

        assertTrue(syncResult.synced)
        assertTrue(syncResult.requiresIndexedDbClear)
        assertEquals(listOf("/api/instamart/checkout/v2/cart/clear", "/api/instamart/checkout/v2/cart"), calledPaths)

        val quote = assertNotNull(syncResult.quote)
        assertEquals(QuoteStatus.READY, quote.status)
        assertEquals(QuoteFreshness.LIVE_CART_BILL, quote.quoteFreshness)
        assertEquals(5500L, quote.itemSubtotalPaise)
        assertEquals(1500L, quote.fees.deliveryPaise)
        assertEquals(500L, quote.fees.handlingPaise)
        assertEquals(250L, quote.fees.taxOnChargesPaise)
        assertEquals(7750L, quote.netPayablePaise)

        val handoff = connector.buildCheckoutHandoff(syncResult, context)
        assertTrue(handoff.clearIndexedDbBeforeLoad)
        assertEquals(AppHandoffSupport.HOME_WITH_TIP, handoff.appHandoffSupport)

        val genBefore = httpClient.sessionGeneration
        connector.signOut()
        assertEquals(genBefore + 1, httpClient.sessionGeneration)
    }

    @Test
    fun search429ChallengeRequiredResetsCooldownRebindsAndRetries() = runTest {
        val requestedUrls = mutableListOf<String>()
        var searchAttempts = 0
        val client = mockHttpClient { request ->
            val url = request.url.toString()
            requestedUrls.add(url)
            when {
                url.contains("search/v2") && searchAttempts == 0 -> {
                    searchAttempts += 1
                    respond(
                        content = """{"statusMessage":"rate limited"}""",
                        status = HttpStatusCode.TooManyRequests,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                url.contains("select-location/v2") -> respond(
                    content = """
                    {
                      "data": {
                        "configs": {
                          "IM_PAGE_CONFIGS": {
                            "configInfo": {
                              "card": {
                                "podDetailsList": [
                                  {
                                    "podId": "98765",
                                    "priority": 1,
                                    "serviceabilityDetails": { "serviceabilityStatus": "SERVICEABLE", "sla": 10 }
                                  }
                                ]
                              }
                            }
                          }
                        }
                      }
                    }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                url.contains("search/v2") -> {
                    searchAttempts += 1
                    respond(
                        content = """
                        {
                          "data": {
                            "cards": [
                              {
                                "card": {
                                  "gridElements": {
                                    "infoWithStyle": {
                                      "items": [
                                        {
                                          "product_id": "PROD-777",
                                          "display_name": "Brown Bread",
                                          "variations": [
                                            { "id": "ITEM-888", "spin": "SPIN-999", "offer_price": 45, "mrp": 50, "inStock": true }
                                          ]
                                        }
                                      ]
                                    }
                                  }
                                }
                              }
                            ]
                          }
                        }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                else -> error("Unexpected URL: $url")
            }
        }

        val prodLikeConfig = instamartConfig().copy(
            authSignals = AuthSignals(
                expiredHttpStatuses = listOf(401),
                challengedHttpStatuses = listOf(202, 403, 429),
                upgradeRequiredStatuses = listOf(426),
            ),
        )
        val bridge = InMemoryCookieBridge()
        val challengeRecovery = ChallengeRecovery(cooldownMs = 60_000L)
        val connector = InstamartConnector(
            httpClient = ProviderHttpClient(prodLikeConfig, client, bridge, challengeRecovery = challengeRecovery),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = bridge,
            challengeRecovery = challengeRecovery,
        )

        val offers = connector.search("bread", StoreContext(PlatformId.INSTAMART, samplePin.addressId), samplePin)
        assertEquals(3, requestedUrls.size)
        assertEquals(1, offers.size)
        assertEquals("98765", (offers.first().cartHandle as ProviderCartHandle.Instamart).storeId)
    }

    @Test
    fun searchParsesCamelCaseItemCollectionCardSchema() = runTest {
        val client = mockHttpClient {
            respond(
                content = """
                {
                  "data": {
                    "cards": [
                      {
                        "card": {
                          "card": {
                            "gridElements": {
                              "infoWithStyle": {
                                "items": [
                                  {
                                    "displayName": "Nandini Pasteurised Toned Milk",
                                    "brand": "Nandini",
                                    "inStock": true,
                                    "variations": [
                                      {
                                        "skuId": "59HIYGZIMQ",
                                        "spinId": "Q3L8WG2OTP",
                                        "quantityDescription": "500 ml",
                                        "displayName": "Nandini Pasteurised Toned Milk",
                                        "brandName": "Nandini",
                                        "podId": "1405035",
                                        "price": {
                                          "mrp": { "currencyCode": "INR", "units": "27", "nanos": 0 },
                                          "offerPrice": { "currencyCode": "INR", "units": "26", "nanos": 500000000 }
                                        },
                                        "inventory": { "inStock": true },
                                        "imageIds": ["NI_CATALOG/IMAGES/milk.png"]
                                      }
                                    ]
                                  }
                                ]
                              }
                            }
                          }
                        }
                      }
                    ]
                  }
                }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val bridge = InMemoryCookieBridge()
        val connector = InstamartConnector(
            httpClient = ProviderHttpClient(instamartConfig(), client, bridge),
            sessionGate = ProviderSessionGate(warmer = RecordingWarmer()),
            cookieBridge = bridge,
        )

        val offers = connector.search("milk", StoreContext(PlatformId.INSTAMART, samplePin.addressId), samplePin)
        assertEquals(1, offers.size)
        val first = offers.first()
        assertEquals("59HIYGZIMQ", first.catalogId)
        assertEquals("Nandini Pasteurised Toned Milk", first.title)
        assertEquals("Nandini", first.brand)
        assertEquals("500 ml", first.packText)
        assertEquals(2650L, first.pricePaise)
        assertEquals(2700L, first.mrpPaise)
        assertTrue(first.inStock)
        val handle = first.cartHandle as ProviderCartHandle.Instamart
        assertEquals("Q3L8WG2OTP", handle.spin)
        assertEquals("1405035", handle.storeId)
        assertTrue(first.imageUrl?.endsWith("NI_CATALOG/IMAGES/milk.png") == true)
    }

    @Test
    fun syncCheckoutCartUsesInPageFetchWithDeviceIdAndAcceptsPartialBillResponse() = runTest {
        val fetchedUrls = mutableListOf<String>()
        val capturedHeaders = mutableListOf<Map<String, String>>()
        val capturedBodies = mutableListOf<String?>()
        val inPageWarmer = object : HiddenWebViewWarmer {
            override suspend fun warm(platformId: PlatformId, origin: String, timeoutMs: Long) = Unit
            override suspend fun dispose(platformId: PlatformId) = Unit
            override suspend fun disposeAll() = Unit
            override suspend fun fetchInPage(
                platformId: PlatformId,
                origin: String,
                url: String,
                method: String,
                headers: Map<String, String>,
                body: String?,
                timeoutMs: Long,
            ): com.smartsaver.core.session.WebViewFetchResponse {
                fetchedUrls.add(url)
                capturedHeaders.add(headers)
                capturedBodies.add(body)
                return when {
                    url.contains("select-location/v2") -> com.smartsaver.core.session.WebViewFetchResponse(
                        statusCode = 200,
                        body = """
                        {
                          "data": {
                            "configs": {
                              "IM_PAGE_CONFIGS": {
                                "configInfo": {
                                  "card": {
                                    "podDetailsList": [
                                      {
                                        "podId": "778899",
                                        "priority": 1,
                                        "serviceabilityDetails": { "serviceabilityStatus": "SERVICEABLE", "sla": 12 }
                                      }
                                    ]
                                  }
                                }
                              }
                            }
                          }
                        }
                        """.trimIndent(),
                    )
                    url.contains("/checkout/v2/cart/clear") -> com.smartsaver.core.session.WebViewFetchResponse(
                        statusCode = 200,
                        body = """{"statusCode":0,"statusMessage":"cleared"}""",
                    )
                    url.contains("/checkout/v2/cart") -> com.smartsaver.core.session.WebViewFetchResponse(
                        statusCode = 200,
                        body = """{"statusCode":0,"data":{"cartId":"im-cart-1"}}""",
                    )
                    else -> error("Unexpected in-page URL: $url")
                }
            }
        }

        val client = mockHttpClient { error("HTTP fallback should not be called when in-page fetch succeeds") }
        val bridge = InMemoryCookieBridge(mutableMapOf("_device_id" to "s%3Adev-xyz-123.sig"))
        val connector = InstamartConnector(
            httpClient = ProviderHttpClient(instamartConfig(), client, bridge),
            sessionGate = ProviderSessionGate(warmer = inPageWarmer),
            cookieBridge = bridge,
        )

        val items = listOf(
            DesiredCartItem(
                catalogId = "ITEM-9",
                title = "Curd",
                quantity = 1,
                unitPricePaise = 4000L,
                mrpPaise = 4500L,
                cartHandle = ProviderCartHandle.Instamart("PROD-9", "ITEM-9", "SPIN-9", ""),
            ),
        )
        val result = connector.syncCheckoutCart(
            items = items,
            policy = PreExistingCartPolicy.REPLACED,
            ledger = null,
            context = StoreContext(PlatformId.INSTAMART, samplePin.addressId, darkStoreId = null),
            pin = samplePin,
        )

        assertTrue(result.synced)
        assertNull(result.errorMessage)
        assertEquals(3, fetchedUrls.size)
        assertTrue(fetchedUrls[0].contains("select-location/v2"))
        assertTrue(fetchedUrls[1].contains("/checkout/v2/cart/clear"))
        assertTrue(fetchedUrls[2].contains("/checkout/v2/cart"))
        assertTrue(capturedHeaders.all { it["x-device-id"] == "dev-xyz-123" })
        val cartBody = assertNotNull(capturedBodies[2])
        assertTrue(cartBody.contains("\"cartType\":\"INSTAMART\""))
        assertTrue(cartBody.contains("\"source\":\"userInitiated\""))
        assertTrue(cartBody.contains("\"actionType\":\"SYNC_CART\""))
        assertTrue(cartBody.contains("\"primaryStoreId\":778899"))
    }
}
