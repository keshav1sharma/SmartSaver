package com.smartsaver.core.http

import com.smartsaver.core.model.PlatformId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Clock

class ChallengeRecovery(
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val mutex = Mutex()
    private val cooldownUntilByStore = mutableMapOf<PlatformId, Long>()

    suspend fun remainingCooldownMs(platformId: PlatformId): Long = mutex.withLock {
        val until = cooldownUntilByStore[platformId] ?: return@withLock 0L
        val remaining = until - nowMs()
        if (remaining > 0L) {
            remaining
        } else {
            cooldownUntilByStore.remove(platformId)
            0L
        }
    }

    suspend fun isInCooldown(platformId: PlatformId): Boolean = remainingCooldownMs(platformId) > 0L

    suspend fun checkNotInCooldown(platformId: PlatformId) {
        val remaining = remainingCooldownMs(platformId)
        if (remaining > 0L) {
            throw ProviderHttpException.ChallengeCooldown(platformId, remaining)
        }
    }

    suspend fun attemptRecovery(
        platformId: PlatformId,
        origin: String,
        cookieBridge: CookieBridge,
        refreshAction: suspend () -> Unit,
    ): Boolean {
        if (isInCooldown(platformId)) {
            return false
        }
        val before = cookieBridge.snapshot(origin)
        refreshAction()
        val after = cookieBridge.snapshot(origin)
        return if (after != before) {
            true
        } else {
            recordChallengeFailure(platformId)
            false
        }
    }

    suspend fun recordChallengeFailure(platformId: PlatformId) = mutex.withLock {
        cooldownUntilByStore[platformId] = nowMs() + cooldownMs
    }

    suspend fun reset(platformId: PlatformId) = mutex.withLock {
        cooldownUntilByStore.remove(platformId)
    }

    companion object {
        const val DEFAULT_COOLDOWN_MS: Long = 600_000L
    }
}
