package com.smartsaver.core.runtime

import com.smartsaver.core.config.BundledProviderConfigs
import com.smartsaver.core.db.JvmDatabaseDriverFactory
import com.smartsaver.core.db.SmartSaverDatabase
import com.smartsaver.core.http.CookieBridge
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.PreExistingCartPolicy
import com.smartsaver.core.model.ShadowCartLedger
import com.smartsaver.core.model.ShadowCartState
import com.smartsaver.core.session.HiddenWebViewWarmer
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private class InMemoryCookieBridge : CookieBridge {
    private val cookies = mutableMapOf<String, MutableList<String>>()
    override suspend fun getCookieHeader(url: String): String? = cookies[url]?.joinToString("; ")
    override suspend fun persistSetCookies(url: String, setCookieHeaders: List<String>) {
        cookies.getOrPut(url) { mutableListOf() }.addAll(setCookieHeaders)
    }
    override suspend fun snapshot(origin: String): String = cookies[origin]?.joinToString(";").orEmpty()
}

private class NoOpWarmer : HiddenWebViewWarmer {
    override suspend fun warm(platformId: PlatformId, origin: String, timeoutMs: Long) = Unit
    override suspend fun dispose(platformId: PlatformId) = Unit
    override suspend fun disposeAll() = Unit
}

class LiveStoreRuntimeTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun initializesAllSevenConnectorsAndSeedsSqlDelightConfigs() {
        val db = SmartSaverDatabase(JvmDatabaseDriverFactory(inMemory = true).createDriver("test"))
        val mockHttp = HttpClient(MockEngine { respond("{}", HttpStatusCode.OK) })
        val runtime = LiveStoreRuntime(
            database = db,
            storeHttpClient = mockHttp,
            backendHttpClient = mockHttp,
            cookieBridge = InMemoryCookieBridge(),
            warmer = NoOpWarmer(),
            initialBackendBaseUrl = "http://127.0.0.1:8000/",
        )

        assertEquals(7, runtime.connectors.size)
        assertEquals(PlatformId.entries.toSet(), runtime.connectors.keys)
        assertEquals("http://127.0.0.1:8000", runtime.backendBaseUrl)
        assertEquals(2L, runtime.configStore.getStoredPublishSeq(PlatformId.BLINKIT))
        assertEquals(2L, runtime.configStore.getStoredPublishSeq(PlatformId.BBNOW))
        assertNotNull(runtime.configStore.get(PlatformId.FLIPKART_MINUTES))
        assertNotNull(runtime.configStore.get(PlatformId.AMAZON_NOW))
        assertNotNull(runtime.configStore.get(PlatformId.JIOMART))
    }

    @Test
    fun refreshesRemoteConfigsAcceptsUpgradesAndRejectsRollbacks() = runTest {
        val db = SmartSaverDatabase(JvmDatabaseDriverFactory(inMemory = true).createDriver("test"))
        val upgradedZepto = BundledProviderConfigs.get(PlatformId.ZEPTO).copy(publishSeq = 5)
        val rolledBackBlinkit = BundledProviderConfigs.get(PlatformId.BLINKIT).copy(publishSeq = 1)

        val configsPayload = """
            {
              "configs": [
                ${json.encodeToString(upgradedZepto)},
                ${json.encodeToString(rolledBackBlinkit)}
              ],
              "poll_interval_sec": 300
            }
        """.trimIndent()

        val backendClient = HttpClient(
            MockEngine { request ->
                when (request.url.encodedPath) {
                    "/healthz" -> respond(
                        content = """{"status":"ok","db":"ok"}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    "/v1/configs" -> respond(
                        content = configsPayload,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    else -> respond("{}", HttpStatusCode.NotFound)
                }
            },
        ) {
            install(ContentNegotiation) { json(json) }
        }

        val runtime = LiveStoreRuntime(
            database = db,
            storeHttpClient = backendClient,
            backendHttpClient = backendClient,
            cookieBridge = InMemoryCookieBridge(),
            warmer = NoOpWarmer(),
            initialBackendBaseUrl = "http://127.0.0.1:8000",
        )

        val sync = runtime.refreshAllRemoteConfigs()

        assertTrue(sync.backendOnline)
        assertEquals("ok", sync.dbStatus)
        assertEquals(2, sync.fetchedCount)
        assertEquals(1, sync.acceptedCount)
        assertEquals(1, sync.rejectedCount)
        assertEquals(5L, runtime.currentConfig(PlatformId.ZEPTO).publishSeq)
        assertEquals(2L, runtime.currentConfig(PlatformId.BLINKIT).publishSeq)
    }

    @Test
    fun persistsShadowCartLedgerAndIncrementsSessionGenerationOnSignOut() = runTest {
        val db = SmartSaverDatabase(JvmDatabaseDriverFactory(inMemory = true).createDriver("test"))
        val mockHttp = HttpClient(MockEngine { respond("{}", HttpStatusCode.OK) })
        val runtime = LiveStoreRuntime(
            database = db,
            storeHttpClient = mockHttp,
            backendHttpClient = mockHttp,
            cookieBridge = InMemoryCookieBridge(),
            warmer = NoOpWarmer(),
            initialBackendBaseUrl = "http://127.0.0.1:8000",
        )

        val ledger = ShadowCartLedger(
            basketId = "basket-1",
            platformId = PlatformId.INSTAMART,
            preExistingCartPolicy = PreExistingCartPolicy.MERGED,
            preExistingItemsSnapshot = "[]",
            state = ShadowCartState.PENDING_REVERT,
        )
        runtime.ledgerStore.save(ledger)
        assertEquals(1, runtime.ledgerStore.getPendingReverts().size)
        assertEquals(ShadowCartState.PENDING_REVERT, runtime.ledgerStore.get("basket-1", PlatformId.INSTAMART)?.state)

        runtime.offerStore.saveOffers(
            platformId = PlatformId.BLINKIT,
            addressId = "pin-560038",
            sessionGeneration = 0L,
            offers = listOf(
                com.smartsaver.core.connectors.StoreOffer(
                    platformId = PlatformId.BLINKIT,
                    catalogId = "blk-1",
                    title = "Amul Taaza 500ml",
                    pricePaise = 2800L,
                    mrpPaise = 2800L,
                    inStock = true,
                    cartHandle = com.smartsaver.core.model.ProviderCartHandle.Simple(
                        productId = "blk-1",
                    ),
                ),
            ),
            observedAtEpochMs = 1_700_000_000_000L,
        )
        val savedOffers = db.smartSaverQueries
            .selectStoreOffersForContext(PlatformId.BLINKIT.wireName, "pin-560038", 0L)
            .executeAsList()
        assertEquals(1, savedOffers.size)
        assertEquals(2800L, savedOffers.first().selling_price_paise)

        assertEquals(0L, runtime.sessionGeneration(PlatformId.BLINKIT))
        runtime.signOut(PlatformId.BLINKIT)
        assertEquals(1L, runtime.sessionGeneration(PlatformId.BLINKIT))
    }
}
