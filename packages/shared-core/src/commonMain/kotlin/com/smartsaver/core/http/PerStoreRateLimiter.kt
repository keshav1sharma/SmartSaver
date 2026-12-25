package com.smartsaver.core.http

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class PerStoreRateLimiter(
    maxConcurrentRequests: Int = MAX_CONCURRENT_REQUESTS,
) {
    val maxConcurrent: Int = minOf(maxConcurrentRequests.coerceAtLeast(1), MAX_CONCURRENT_REQUESTS)
    private val semaphore = Semaphore(maxConcurrent)

    suspend fun <T> withPermit(block: suspend () -> T): T = semaphore.withPermit {
        block()
    }

    companion object {
        const val MAX_CONCURRENT_REQUESTS: Int = 2
    }
}
