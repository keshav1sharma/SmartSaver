package com.smartsaver.core.session

import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.WarmMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SessionGateAndWarmSlotsTest {
    @Test
    fun warmSlotsNeverExceedsTwoConcurrentWarmersUnderSixStores() = runTest {
        var active = 0
        var maxObserved = 0
        val warmSlots = WarmSlots(maxConcurrent = 2)

        val stores = listOf(
            PlatformId.BLINKIT,
            PlatformId.ZEPTO,
            PlatformId.INSTAMART,
            PlatformId.BBNOW,
            PlatformId.FLIPKART_MINUTES,
            PlatformId.JIOMART,
        )

        val jobs = stores.map { platform ->
            async {
                warmSlots.withSlot(platform) {
                    active += 1
                    if (active > maxObserved) {
                        maxObserved = active
                    }
                    delay(25)
                    active -= 1
                }
            }
        }
        jobs.awaitAll()

        assertTrue(maxObserved <= 2, "Expected at most 2 concurrent warmers, observed $maxObserved")
        assertEquals(2, maxObserved)
    }

    @Test
    fun warmSlotsEvictsIdleStoresAfterTimeout() = runTest {
        var now = 1_000L
        val evicted = mutableListOf<PlatformId>()
        val warmSlots = WarmSlots(
            maxConcurrent = 2,
            idleTimeoutMs = 90_000L,
            nowMs = { now },
            onEvict = { evicted.add(it) },
        )

        warmSlots.withSlot(PlatformId.ZEPTO) {}
        now = 50_000L
        warmSlots.withSlot(PlatformId.INSTAMART) {}

        now = 91_000L
        val firstEviction = warmSlots.evictIdle()
        assertEquals(listOf(PlatformId.ZEPTO), firstEviction)
        assertEquals(listOf(PlatformId.ZEPTO), evicted)
        assertEquals(setOf(PlatformId.INSTAMART), warmSlots.trackedStores())
    }

    @Test
    fun coalescedRefreshRunsOnlyOneWarmForFiveConcurrentRequests() = runTest {
        var warmCalls = 0
        val gateOpen = CompletableDeferred<Unit>()
        val warmer = object : HiddenWebViewWarmer {
            override suspend fun warm(platformId: PlatformId, origin: String, timeoutMs: Long) {
                warmCalls += 1
                gateOpen.await()
            }

            override suspend fun dispose(platformId: PlatformId) {}
            override suspend fun disposeAll() {}
        }

        val sessionGate = ProviderSessionGate(
            warmSlots = WarmSlots(maxConcurrent = 2),
            warmer = warmer,
            timeouts = SessionGateTimeouts(coldTimeoutMs = 6_000L, warmTimeoutMs = 4_000L),
        )

        val requests = (1..5).map { index ->
            async {
                sessionGate.execute(
                    platformId = PlatformId.ZEPTO,
                    warmMode = WarmMode.HIDDEN_WEBVIEW,
                    origin = "https://www.zepto.com",
                ) {
                    "ok-$index"
                }
            }
        }

        delay(20)
        gateOpen.complete(Unit)
        val results = requests.awaitAll()

        assertEquals(1, warmCalls)
        assertEquals((1..5).map { "ok-$it" }, results)
        assertTrue(sessionGate.isWarmed(PlatformId.ZEPTO))
    }

    @Test
    fun noneAndNativeHttpSeedBypassHiddenWebViewWarmer() = runTest {
        var webViewWarms = 0
        var nativeSeeds = 0
        val warmer = object : HiddenWebViewWarmer {
            override suspend fun warm(platformId: PlatformId, origin: String, timeoutMs: Long) {
                webViewWarms += 1
            }

            override suspend fun dispose(platformId: PlatformId) {}
            override suspend fun disposeAll() {}
        }

        val sessionGate = ProviderSessionGate(
            warmSlots = WarmSlots(maxConcurrent = 2),
            warmer = warmer,
            nativeHttpSeed = { _, _ -> nativeSeeds += 1 },
        )

        sessionGate.execute(
            platformId = PlatformId.BLINKIT,
            warmMode = WarmMode.NONE,
            origin = "https://blinkit.com",
        ) { "blinkit" }

        sessionGate.execute(
            platformId = PlatformId.BBNOW,
            warmMode = WarmMode.NATIVE_HTTP_SEED,
            origin = "https://www.bigbasket.com",
        ) { "bbnow" }

        assertEquals(0, webViewWarms)
        assertEquals(1, nativeSeeds)
        assertFalse(sessionGate.isWarmed(PlatformId.BLINKIT))
        assertTrue(sessionGate.isWarmed(PlatformId.BBNOW))
    }

    @Test
    fun outerTimeoutCoversGateWaitAndExecution() = runTest {
        val warmer = object : HiddenWebViewWarmer {
            override suspend fun warm(platformId: PlatformId, origin: String, timeoutMs: Long) {
                delay(500)
            }

            override suspend fun dispose(platformId: PlatformId) {}
            override suspend fun disposeAll() {}
        }

        val sessionGate = ProviderSessionGate(
            warmSlots = WarmSlots(maxConcurrent = 2),
            warmer = warmer,
            timeouts = SessionGateTimeouts(coldTimeoutMs = 50L, warmTimeoutMs = 30L),
        )

        assertFailsWith<TimeoutCancellationException> {
            withTimeout(1_000L) {
                sessionGate.execute(
                    platformId = PlatformId.ZEPTO,
                    warmMode = WarmMode.HIDDEN_WEBVIEW,
                    origin = "https://www.zepto.com",
                ) {
                    "should-not-run"
                }
            }
        }
    }

    @Test
    fun subsequentCallRecoversCleanlyAfterLeaderTimeout() = runTest {
        var attempt = 0
        val warmer = object : HiddenWebViewWarmer {
            override suspend fun warm(platformId: PlatformId, origin: String, timeoutMs: Long) {
                attempt += 1
                if (attempt == 1) {
                    delay(500)
                }
            }

            override suspend fun dispose(platformId: PlatformId) {}
            override suspend fun disposeAll() {}
        }

        val sessionGate = ProviderSessionGate(
            warmSlots = WarmSlots(maxConcurrent = 2),
            warmer = warmer,
            timeouts = SessionGateTimeouts(coldTimeoutMs = 50L, warmTimeoutMs = 30L),
        )

        assertFailsWith<TimeoutCancellationException> {
            sessionGate.execute(
                platformId = PlatformId.ZEPTO,
                warmMode = WarmMode.HIDDEN_WEBVIEW,
                origin = "https://www.zepto.com",
            ) { "timed-out" }
        }

        val recovered = sessionGate.execute(
            platformId = PlatformId.ZEPTO,
            warmMode = WarmMode.HIDDEN_WEBVIEW,
            origin = "https://www.zepto.com",
        ) { "recovered" }

        assertEquals("recovered", recovered)
        assertEquals(2, attempt)
        assertTrue(sessionGate.isWarmed(PlatformId.ZEPTO))
    }
}
