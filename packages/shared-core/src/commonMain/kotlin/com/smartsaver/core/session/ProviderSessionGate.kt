package com.smartsaver.core.session

import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.WarmMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

data class SessionGateTimeouts(
    val coldTimeoutMs: Long = DEFAULT_COLD_TIMEOUT_MS,
    val warmTimeoutMs: Long = DEFAULT_WARM_TIMEOUT_MS,
) {
    companion object {
        const val DEFAULT_COLD_TIMEOUT_MS: Long = 15_000L
        const val DEFAULT_WARM_TIMEOUT_MS: Long = 10_000L
    }
}

class ProviderSessionGate(
    private val warmSlots: WarmSlots = WarmSlots(),
    private val warmer: HiddenWebViewWarmer,
    private val nativeHttpSeed: (suspend (PlatformId, String) -> Unit)? = null,
    private val timeouts: SessionGateTimeouts = SessionGateTimeouts(),
) {
    private val mutex = Mutex()
    private val warmedStores = mutableSetOf<PlatformId>()
    private val inFlightWarms = mutableMapOf<PlatformId, CompletableDeferred<Unit>>()

    suspend fun isWarmed(platformId: PlatformId): Boolean = mutex.withLock {
        platformId in warmedStores
    }

    suspend fun markEvicted(platformId: PlatformId) = mutex.withLock {
        warmedStores.remove(platformId)
    }

    suspend fun ensureWarmed(
        platformId: PlatformId,
        warmMode: WarmMode,
        origin: String,
    ) {
        if (warmMode == WarmMode.NONE) {
            return
        }
        val timeoutMs = if (isWarmed(platformId)) timeouts.warmTimeoutMs else timeouts.coldTimeoutMs
        runCoalescedWarm(
            platformId = platformId,
            warmMode = warmMode,
            origin = origin,
            force = false,
            timeoutMs = timeoutMs,
        )
    }

    suspend fun forceRefresh(
        platformId: PlatformId,
        warmMode: WarmMode,
        origin: String,
    ) {
        if (warmMode == WarmMode.NONE) {
            return
        }
        mutex.withLock {
            warmedStores.remove(platformId)
        }
        runCoalescedWarm(
            platformId = platformId,
            warmMode = warmMode,
            origin = origin,
            force = true,
            timeoutMs = timeouts.warmTimeoutMs,
        )
    }

    suspend fun <T> execute(
        platformId: PlatformId,
        warmMode: WarmMode,
        origin: String,
        block: suspend () -> T,
    ): T {
        val timeoutMs = if (isWarmed(platformId)) timeouts.warmTimeoutMs else timeouts.coldTimeoutMs
        return withTimeout(timeoutMs) {
            ensureWarmed(platformId, warmMode, origin)
            block()
        }
    }

    suspend fun fetchInPage(
        platformId: PlatformId,
        origin: String,
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        timeoutMs: Long = timeouts.warmTimeoutMs,
    ): WebViewFetchResponse? = warmer.fetchInPage(
        platformId = platformId,
        origin = origin,
        url = url,
        method = method,
        headers = headers,
        body = body,
        timeoutMs = timeoutMs,
    )

    suspend fun evaluateInPage(
        platformId: PlatformId,
        origin: String,
        script: String,
        timeoutMs: Long = timeouts.warmTimeoutMs,
    ): String? = warmer.evaluateInPage(
        platformId = platformId,
        origin = origin,
        script = script,
        timeoutMs = timeoutMs,
    )

    suspend fun dispose(platformId: PlatformId) {
        markEvicted(platformId)
        warmer.dispose(platformId)
    }

    private suspend fun runCoalescedWarm(
        platformId: PlatformId,
        warmMode: WarmMode,
        origin: String,
        force: Boolean,
        timeoutMs: Long,
    ) {
        val (deferred, isLeader) = mutex.withLock {
            if (!force && platformId in warmedStores) {
                return
            }
            val existing = inFlightWarms[platformId]
            if (existing != null) {
                existing to false
            } else {
                val created = CompletableDeferred<Unit>()
                inFlightWarms[platformId] = created
                created to true
            }
        }

        if (!isLeader) {
            deferred.await()
            return
        }

        try {
            when (warmMode) {
                WarmMode.NONE -> Unit
                WarmMode.NATIVE_HTTP_SEED -> nativeHttpSeed?.invoke(platformId, origin)
                WarmMode.HIDDEN_WEBVIEW -> warmSlots.withSlot(platformId) {
                    warmer.warm(platformId, origin, timeoutMs)
                }
            }
            mutex.withLock {
                warmedStores.add(platformId)
                if (inFlightWarms[platformId] === deferred) {
                    inFlightWarms.remove(platformId)
                }
            }
            deferred.complete(Unit)
        } catch (t: Throwable) {
            withContext(NonCancellable) {
                mutex.withLock {
                    if (inFlightWarms[platformId] === deferred) {
                        inFlightWarms.remove(platformId)
                    }
                }
                deferred.completeExceptionally(t)
            }
            throw t
        }
    }
}
