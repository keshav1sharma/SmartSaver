package com.smartsaver.core.http

import com.smartsaver.core.model.AddressSyncMode
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.AuthSignals
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.DeepLinks
import com.smartsaver.core.model.FeeSlabs
import com.smartsaver.core.model.KnobSpec
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderCapabilities
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.RateLimits
import com.smartsaver.core.model.WarmMode
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ProviderHttpClientTest {
    private fun zeptoConfig(
        publishSeq: Long = 10L,
        allowedOrigins: List<String> = listOf("https://www.zepto.com", "https://bff-gateway.zepto.com"),
        maxConcurrent: Int = 2,
    ): ProviderConfig = ProviderConfig(
        schemaVersion = 1,
        platformId = PlatformId.ZEPTO,
        publishSeq = publishSeq,
        minClientVersion = "1.0.0",
        enabled = true,
        allowedOrigins = allowedOrigins,
        capabilities = ProviderCapabilities(
            guestSearch = true,
            warmMode = WarmMode.HIDDEN_WEBVIEW,
            addressSyncMode = AddressSyncMode.COOKIE,
            cartTransferMode = CartTransferMode.LOCAL_STORAGE_PRELOAD,
            appHandoffSupport = AppHandoffSupport.UNSUPPORTED,
        ),
        feeSlabs = FeeSlabs(0, 0, 0, 0, 0, 0),
        rateLimits = RateLimits(
            maxConcurrentRequests = maxConcurrent,
            searchCooldownMs = 60_000L,
            challengeCooldownMs = 600_000L,
        ),
        authSignals = AuthSignals(
            expiredHttpStatuses = listOf(401),
            expiredBodySubstrings = listOf("LOGIN_REQUIRED"),
            detectHtmlOnJson = true,
            challengedHttpStatuses = listOf(202),
            upgradeRequiredStatuses = listOf(426),
        ),
        deepLinks = DeepLinks(),
    )

    private class FakeCookieBridge(
        var cookieHeader: String? = null,
        var jarSnapshot: String = "v1",
    ) : CookieBridge {
        val persistedWrites = mutableListOf<Pair<String, List<String>>>()

        override suspend fun getCookieHeader(url: String): String? = cookieHeader

        override suspend fun persistSetCookies(url: String, setCookieHeaders: List<String>) {
            persistedWrites.add(url to setCookieHeaders)
        }

        override suspend fun snapshot(origin: String): String = jarSnapshot
    }

    @Test
    fun rejectsNonAllowlistedUrlsBeforeNetworkCall() = runTest {
        var networkCalls = 0
        val engine = MockEngine {
            networkCalls += 1
            respond("{}", HttpStatusCode.OK)
        }
        val bridge = FakeCookieBridge()
        val client = ProviderHttpClient(
            initialConfig = zeptoConfig(allowedOrigins = listOf("https://www.zepto.com")),
            httpClient = HttpClient(engine),
            cookieBridge = bridge,
        )

        assertFailsWith<ProviderHttpException.OriginRejected> {
            client.get("https://evil.example.com/api/search")
        }
        assertFailsWith<ProviderHttpException.OriginRejected> {
            client.get("https://bff-gateway.zepto.com/api/search")
        }
        assertEquals(0, networkCalls)
    }

    @Test
    fun sessionGenerationIncrementDiscardsLateCookieWrites() = runTest {
        val requestStarted = CompletableDeferred<Unit>()
        val releaseResponse = CompletableDeferred<Unit>()
        val engine = MockEngine {
            requestStarted.complete(Unit)
            releaseResponse.await()
            respond(
                content = """{"ok":true}""",
                status = HttpStatusCode.OK,
                headers = headersOf(
                    HttpHeaders.ContentType to listOf("application/json"),
                    HttpHeaders.SetCookie to listOf("sid=stale; Path=/; Secure"),
                ),
            )
        }
        val bridge = FakeCookieBridge(cookieHeader = "sid=initial")
        val client = ProviderHttpClient(
            initialConfig = zeptoConfig(),
            httpClient = HttpClient(engine),
            cookieBridge = bridge,
        )

        val job = async {
            client.get("https://www.zepto.com/api/search")
        }
        requestStarted.await()
        assertEquals(1L, client.incrementSessionGeneration())
        releaseResponse.complete(Unit)
        job.await()

        assertTrue(bridge.persistedWrites.isEmpty(), "Expected stale Set-Cookie write to be discarded")

        val engineFresh = MockEngine { request ->
            assertEquals("sid=initial", request.headers[HttpHeaders.Cookie])
            respond(
                content = """{"ok":true}""",
                status = HttpStatusCode.OK,
                headers = headersOf(
                    HttpHeaders.ContentType to listOf("application/json"),
                    HttpHeaders.SetCookie to listOf("sid=fresh; Path=/; Secure"),
                ),
            )
        }
        val freshClient = ProviderHttpClient(
            initialConfig = zeptoConfig(),
            httpClient = HttpClient(engineFresh),
            cookieBridge = bridge,
        )
        freshClient.get("https://www.zepto.com/api/search")
        assertEquals(1, bridge.persistedWrites.size)
        assertEquals(listOf("sid=fresh; Path=/; Secure"), bridge.persistedWrites.single().second)
    }

    @Test
    fun http426TriggersRefreshAtMostOncePerPublishSeq() = runTest {
        var refreshCalls = 0
        val observedDelays = mutableListOf<Long>()
        val engine = MockEngine {
            respond("upgrade", HttpStatusCode.UpgradeRequired)
        }
        val client = ProviderHttpClient(
            initialConfig = zeptoConfig(publishSeq = 10L),
            httpClient = HttpClient(engine),
            cookieBridge = FakeCookieBridge(),
            refreshConfigOnRejection = { _, seq ->
                refreshCalls += 1
                delay(20)
                if (seq == 10L) zeptoConfig(publishSeq = 10L) else null
            },
            delayMs = { observedDelays.add(it) },
            jitterMsProvider = { 2_500L },
        )

        val results = (1..3).map {
            async {
                runCatching { client.get("https://www.zepto.com/api/search") }
            }
        }.awaitAll()

        assertEquals(1, refreshCalls)
        assertEquals(listOf(2_500L), observedDelays)
        assertTrue(results.all { it.exceptionOrNull() is ProviderHttpException.UpgradeRequired })
    }

    @Test
    fun http202RetriesOnceWhenCookieJarChangesThenEntersCooldownOnSecond202() = runTest {
        var networkCalls = 0
        var warmCalls = 0
        var now = 1_000L
        val bridge = FakeCookieBridge(jarSnapshot = "before")
        val recovery = ChallengeRecovery(cooldownMs = 600_000L, nowMs = { now })

        val engine = MockEngine {
            networkCalls += 1
            respond("challenge", HttpStatusCode.Accepted)
        }
        val client = ProviderHttpClient(
            initialConfig = zeptoConfig(),
            httpClient = HttpClient(engine),
            cookieBridge = bridge,
            challengeRecovery = recovery,
            silentWarmRefresh = {
                warmCalls += 1
                bridge.jarSnapshot = "after-$warmCalls"
            },
        )

        assertFailsWith<ProviderHttpException.ChallengeRequired> {
            client.get("https://www.zepto.com/api/search")
        }
        assertEquals(1, warmCalls)
        assertEquals(2, networkCalls)
        assertTrue(recovery.isInCooldown(PlatformId.ZEPTO))

        assertFailsWith<ProviderHttpException.ChallengeCooldown> {
            client.get("https://www.zepto.com/api/search")
        }
        assertEquals(2, networkCalls)

        now += 600_001L
        assertTrue(!recovery.isInCooldown(PlatformId.ZEPTO))
    }

    @Test
    fun http202DoesNotRetryWhenCookieJarUnchanged() = runTest {
        var networkCalls = 0
        var warmCalls = 0
        val bridge = FakeCookieBridge(jarSnapshot = "unchanged")
        val recovery = ChallengeRecovery(cooldownMs = 600_000L)

        val engine = MockEngine {
            networkCalls += 1
            respond("challenge", HttpStatusCode.Accepted)
        }
        val client = ProviderHttpClient(
            initialConfig = zeptoConfig(),
            httpClient = HttpClient(engine),
            cookieBridge = bridge,
            challengeRecovery = recovery,
            silentWarmRefresh = {
                warmCalls += 1
            },
        )

        assertFailsWith<ProviderHttpException.ChallengeRequired> {
            client.get("https://www.zepto.com/api/search")
        }
        assertEquals(1, warmCalls)
        assertEquals(1, networkCalls)
        assertTrue(recovery.isInCooldown(PlatformId.ZEPTO))
    }

    @Test
    fun detectsHtmlResponseWhenJsonExpected() = runTest {
        val engine = MockEngine {
            respond(
                content = "<!DOCTYPE html><html><body>Login</body></html>",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"),
            )
        }
        val client = ProviderHttpClient(
            initialConfig = zeptoConfig(),
            httpClient = HttpClient(engine),
            cookieBridge = FakeCookieBridge(),
        )

        assertFailsWith<ProviderHttpException.SessionExpired> {
            client.get("https://www.zepto.com/api/search", expectJson = true)
        }
    }

    @Test
    fun rateLimiterCapsPerStoreConcurrencyAtTwo() = runTest {
        val limiter = PerStoreRateLimiter(maxConcurrentRequests = 5)
        assertEquals(2, limiter.maxConcurrent)

        var active = 0
        var maxObserved = 0
        (1..6).map {
            async {
                limiter.withPermit {
                    active += 1
                    if (active > maxObserved) maxObserved = active
                    delay(15)
                    active -= 1
                }
            }
        }.awaitAll()

        assertEquals(2, maxObserved)
    }

    @Test
    fun http426RejectsTamperedRefreshedConfigViaVerifier() = runTest {
        val initial = zeptoConfig(publishSeq = 10L)
        val tampered = zeptoConfig(
            publishSeq = 11L,
            allowedOrigins = listOf("https://evil.example.com"),
        ).copy(
            knobs = mapOf(
                "appVersion" to KnobSpec(
                    value = JsonPrimitive("17.0.0"),
                    type = "regex",
                    minFloor = "18.3.0",
                ),
            ),
        )
        val engine = MockEngine {
            respond("upgrade", HttpStatusCode.UpgradeRequired)
        }
        val client = ProviderHttpClient(
            initialConfig = initial,
            httpClient = HttpClient(engine),
            cookieBridge = FakeCookieBridge(),
            refreshConfigOnRejection = { _, _ -> tampered },
            delayMs = {},
            jitterMsProvider = { 2_000L },
        )

        assertFailsWith<ProviderHttpException.UpgradeRequired> {
            client.get("https://www.zepto.com/api/search")
        }
        assertEquals(10L, client.currentConfig.publishSeq)
        assertEquals(initial.allowedOrigins, client.currentConfig.allowedOrigins)
    }

    @Test
    fun http403WithCfMitigatedChallengeRoutesToChallengeRecoveryInsteadOfSessionExpired() = runTest {
        var warmCalls = 0
        val bridge = FakeCookieBridge(jarSnapshot = "before")
        val recovery = ChallengeRecovery(cooldownMs = 600_000L)
        val config = zeptoConfig().copy(
            authSignals = AuthSignals(
                expiredHttpStatuses = listOf(401, 403),
                detectHtmlOnJson = true,
                challengedHttpStatuses = listOf(202, 429),
                upgradeRequiredStatuses = listOf(426),
            ),
        )
        val engine = MockEngine {
            respond(
                content = "<!DOCTYPE html><html><body>Just a moment...</body></html>",
                status = HttpStatusCode.Forbidden,
                headers = headersOf(
                    HttpHeaders.ContentType to listOf("text/html; charset=UTF-8"),
                    "cf-mitigated" to listOf("challenge"),
                ),
            )
        }
        val client = ProviderHttpClient(
            initialConfig = config,
            httpClient = HttpClient(engine),
            cookieBridge = bridge,
            challengeRecovery = recovery,
            silentWarmRefresh = {
                warmCalls += 1
                bridge.jarSnapshot = "after-$warmCalls"
            },
        )

        assertFailsWith<ProviderHttpException.ChallengeRequired> {
            client.get("https://www.zepto.com/api/search", expectJson = true)
        }
        assertEquals(1, warmCalls)
        assertTrue(recovery.isInCooldown(PlatformId.ZEPTO))
    }

    @Test
    fun amazonWafChallengeHeaderRoutesToChallengeRequired() = runTest {
        val bridge = FakeCookieBridge()
        val recovery = ChallengeRecovery(cooldownMs = 600_000L)
        val config = zeptoConfig().copy(
            authSignals = AuthSignals(
                expiredHttpStatuses = listOf(401, 403),
                detectHtmlOnJson = true,
                challengedHttpStatuses = listOf(429),
                upgradeRequiredStatuses = listOf(426),
            ),
        )
        val engine = MockEngine {
            respond(
                content = "<!DOCTYPE html><html><body>Verify</body></html>",
                status = HttpStatusCode.Forbidden,
                headers = headersOf(
                    HttpHeaders.ContentType to listOf("text/html"),
                    "x-amzn-waf-action" to listOf("challenge"),
                ),
            )
        }
        val client = ProviderHttpClient(
            initialConfig = config,
            httpClient = HttpClient(engine),
            cookieBridge = bridge,
            challengeRecovery = recovery,
        )

        val ex = assertFailsWith<ProviderHttpException.ChallengeRequired> {
            client.get("https://www.zepto.com/api/search", expectJson = true)
        }
        assertTrue(ex.message.orEmpty().contains("Challenge required"))
    }
}
