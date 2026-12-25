package com.smartsaver.core.session

import com.smartsaver.core.model.PlatformId
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock

class WarmSlots(
    val maxConcurrent: Int = DEFAULT_MAX_CONCURRENT,
    val idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val onEvict: (suspend (PlatformId) -> Unit)? = null,
) {
    private val semaphore = Semaphore(maxConcurrent.coerceAtLeast(1))
    private val mutex = Mutex()
    private val lastUsedAtMs = mutableMapOf<PlatformId, Long>()

    suspend fun <T> withSlot(platformId: PlatformId, block: suspend () -> T): T {
        return semaphore.withPermit {
            mutex.withLock {
                lastUsedAtMs[platformId] = nowMs()
            }
            try {
                block()
            } finally {
                withContext(NonCancellable) {
                    mutex.withLock {
                        lastUsedAtMs[platformId] = nowMs()
                    }
                }
            }
        }
    }

    suspend fun evictIdle(): List<PlatformId> {
        val now = nowMs()
        val evicted = mutex.withLock {
            val expired = lastUsedAtMs.entries
                .filter { (_, lastUsed) -> now - lastUsed >= idleTimeoutMs }
                .map { it.key }
            expired.forEach { lastUsedAtMs.remove(it) }
            expired
        }
        evicted.forEach { onEvict?.invoke(it) }
        return evicted
    }

    suspend fun trackedStores(): Set<PlatformId> = mutex.withLock {
        lastUsedAtMs.keys.toSet()
    }

    companion object {
        const val DEFAULT_MAX_CONCURRENT: Int = 2
        const val DEFAULT_IDLE_TIMEOUT_MS: Long = 90_000L
    }
}
