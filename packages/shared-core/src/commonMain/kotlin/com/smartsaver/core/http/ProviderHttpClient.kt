package com.smartsaver.core.http

import com.smartsaver.core.config.CompiledAllowlists
import com.smartsaver.core.config.ProviderConfigVerifier
import com.smartsaver.core.config.VerificationResult
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderConfig
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.util.toMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

sealed class ProviderHttpException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class OriginRejected(val platformId: PlatformId, val url: String) :
        ProviderHttpException("Origin rejected for ${platformId.wireName}: $url")

    class SessionExpired(val platformId: PlatformId, val statusCode: Int, val reason: String) :
        ProviderHttpException("Session expired for ${platformId.wireName} (status=$statusCode): $reason")

    class ChallengeRequired(val platformId: PlatformId, val statusCode: Int, val reason: String) :
        ProviderHttpException("Challenge required for ${platformId.wireName} (status=$statusCode): $reason")

    class ChallengeCooldown(val platformId: PlatformId, val remainingMs: Long) :
        ProviderHttpException("Store ${platformId.wireName} is in challenge cooldown for ${remainingMs}ms")

    class UpgradeRequired(val platformId: PlatformId, val statusCode: Int, val publishSeq: Long) :
        ProviderHttpException("Upgrade required for ${platformId.wireName} (status=$statusCode, publishSeq=$publishSeq)")
}

data class ProviderHttpResponse(
    val statusCode: Int,
    val body: String,
    val headers: Map<String, List<String>>,
    val finalUrl: String,
)

class ProviderHttpClient(
    initialConfig: ProviderConfig,
    private val httpClient: HttpClient,
    private val cookieBridge: CookieBridge,
    private val challengeRecovery: ChallengeRecovery = ChallengeRecovery(
        cooldownMs = initialConfig.rateLimits.challengeCooldownMs,
    ),
    private val rateLimiter: PerStoreRateLimiter = PerStoreRateLimiter(
        maxConcurrentRequests = initialConfig.rateLimits.maxConcurrentRequests,
    ),
    private val refreshConfigOnRejection: (suspend (PlatformId, Long) -> ProviderConfig?)? = null,
    private val silentWarmRefresh: (suspend () -> Unit)? = null,
    private val delayMs: suspend (Long) -> Unit = { delay(it) },
    private val jitterMsProvider: () -> Long = {
        Random.nextLong(MIN_UPGRADE_JITTER_MS, MAX_UPGRADE_JITTER_MS + 1L)
    },
) {
    private val currentConfigState = MutableStateFlow(initialConfig)
    private val sessionGenerationState = MutableStateFlow(0L)
    private val refreshMutex = Mutex()
    private val attemptedRefreshKeys = mutableSetOf<Pair<PlatformId, Long>>()

    val currentConfig: ProviderConfig
        get() = currentConfigState.value

    val sessionGeneration: Long
        get() = sessionGenerationState.value

    fun incrementSessionGeneration(): Long = sessionGenerationState.updateAndGet { it + 1L }

    fun updateConfig(config: ProviderConfig) {
        currentConfigState.value = config
    }

    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        expectJson: Boolean = true,
    ): ProviderHttpResponse = execute(
        method = HttpMethod.Get,
        url = url,
        headers = headers,
        body = null,
        expectJson = expectJson,
    )

    suspend fun get(
        url: String,
        expectJson: Boolean = true,
        headersProvider: (ProviderConfig) -> Map<String, String>,
    ): ProviderHttpResponse = execute(
        method = HttpMethod.Get,
        url = url,
        body = null,
        expectJson = expectJson,
        headersProvider = headersProvider,
    )

    suspend fun post(
        url: String,
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
        expectJson: Boolean = true,
    ): ProviderHttpResponse = execute(
        method = HttpMethod.Post,
        url = url,
        headers = headers,
        body = body,
        expectJson = expectJson,
    )

    suspend fun post(
        url: String,
        body: String? = null,
        expectJson: Boolean = true,
        headersProvider: (ProviderConfig) -> Map<String, String>,
    ): ProviderHttpResponse = execute(
        method = HttpMethod.Post,
        url = url,
        body = body,
        expectJson = expectJson,
        headersProvider = headersProvider,
    )

    suspend fun execute(
        method: HttpMethod,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        expectJson: Boolean = true,
    ): ProviderHttpResponse = executeInternal(
        method = method,
        url = url,
        headersProvider = { headers },
        body = body,
        expectJson = expectJson,
        challengeRetried = false,
        upgradeRetried = false,
    )

    suspend fun execute(
        method: HttpMethod,
        url: String,
        body: String? = null,
        expectJson: Boolean = true,
        headersProvider: (ProviderConfig) -> Map<String, String>,
    ): ProviderHttpResponse = executeInternal(
        method = method,
        url = url,
        headersProvider = headersProvider,
        body = body,
        expectJson = expectJson,
        challengeRetried = false,
        upgradeRetried = false,
    )

    private suspend fun executeInternal(
        method: HttpMethod,
        url: String,
        headersProvider: (ProviderConfig) -> Map<String, String>,
        body: String?,
        expectJson: Boolean,
        challengeRetried: Boolean,
        upgradeRetried: Boolean,
    ): ProviderHttpResponse {
        val activeConfig = currentConfigState.value
        val origin = validateOrigin(activeConfig, url)
        challengeRecovery.checkNotInCooldown(activeConfig.platformId)
        val headers = headersProvider(activeConfig)

        val response = rateLimiter.withPermit {
            val capturedGeneration = sessionGenerationState.value
            val hasExplicitCookie = headers.keys.any { it.equals(HttpHeaders.Cookie, ignoreCase = true) }
            val cookieHeader = if (hasExplicitCookie) null else cookieBridge.getCookieHeader(url)
            val httpResponse = httpClient.request(url) {
                this.method = method
                headers.forEach { (name, value) ->
                    header(name, value)
                }
                if (!cookieHeader.isNullOrBlank()) {
                    header(HttpHeaders.Cookie, cookieHeader)
                }
                if (body != null) {
                    setBody(body)
                }
            }

            val setCookies = httpResponse.headers.getAll(HttpHeaders.SetCookie).orEmpty()
            if (setCookies.isNotEmpty() && sessionGenerationState.value == capturedGeneration) {
                cookieBridge.persistSetCookies(url, setCookies)
            }

            val responseBody = httpResponse.bodyAsText()
            ProviderHttpResponse(
                statusCode = httpResponse.status.value,
                body = responseBody,
                headers = httpResponse.headers.toMap(),
                finalUrl = httpResponse.call.request.url.toString(),
            )
        }

        val postConfig = currentConfigState.value
        val upgradeStatuses = postConfig.authSignals.upgradeRequiredStatuses.ifEmpty {
            listOf(DEFAULT_UPGRADE_REQUIRED_STATUS)
        }
        if (response.statusCode in upgradeStatuses) {
            if (!upgradeRetried) {
                val refreshed = refreshAfterRejection(postConfig.platformId, postConfig.publishSeq)
                if (refreshed) {
                    return executeInternal(
                        method = method,
                        url = url,
                        headersProvider = headersProvider,
                        body = body,
                        expectJson = expectJson,
                        challengeRetried = challengeRetried,
                        upgradeRetried = true,
                    )
                }
            }
            throw ProviderHttpException.UpgradeRequired(
                platformId = postConfig.platformId,
                statusCode = response.statusCode,
                publishSeq = postConfig.publishSeq,
            )
        }

        val challengedStatuses = postConfig.authSignals.challengedHttpStatuses.ifEmpty {
            listOf(DEFAULT_CHALLENGE_STATUS)
        }
        val challengeHeaderReason = detectChallengeHeader(response)
        val isHtmlChallengeOn403 = response.statusCode == HTTP_FORBIDDEN &&
            expectJson &&
            postConfig.authSignals.detectHtmlOnJson &&
            looksLikeHtml(response)
        if (response.statusCode in challengedStatuses || challengeHeaderReason != null || isHtmlChallengeOn403) {
            val reason = challengeHeaderReason
                ?: if (isHtmlChallengeOn403) {
                    "HTML challenge response on HTTP 403"
                } else {
                    "Challenged status ${response.statusCode}"
                }
            if (challengeRetried || silentWarmRefresh == null) {
                challengeRecovery.recordChallengeFailure(postConfig.platformId)
                throw ProviderHttpException.ChallengeRequired(
                    platformId = postConfig.platformId,
                    statusCode = response.statusCode,
                    reason = reason,
                )
            }
            val recovered = challengeRecovery.attemptRecovery(
                platformId = postConfig.platformId,
                origin = origin,
                cookieBridge = cookieBridge,
                refreshAction = silentWarmRefresh,
            )
            if (recovered) {
                return executeInternal(
                    method = method,
                    url = url,
                    headersProvider = headersProvider,
                    body = body,
                    expectJson = expectJson,
                    challengeRetried = true,
                    upgradeRetried = upgradeRetried,
                )
            }
            throw ProviderHttpException.ChallengeRequired(
                platformId = postConfig.platformId,
                statusCode = response.statusCode,
                reason = "Challenge recovery did not update cookie jar",
            )
        }

        if (expectJson && postConfig.authSignals.detectHtmlOnJson && looksLikeHtml(response)) {
            throw ProviderHttpException.SessionExpired(
                platformId = postConfig.platformId,
                statusCode = response.statusCode,
                reason = "HTML response received when JSON expected",
            )
        }

        if (response.statusCode in postConfig.authSignals.expiredHttpStatuses) {
            throw ProviderHttpException.SessionExpired(
                platformId = postConfig.platformId,
                statusCode = response.statusCode,
                reason = "Expired HTTP status ${response.statusCode}",
            )
        }

        val expiredSubstring = postConfig.authSignals.expiredBodySubstrings
            .firstOrNull { marker -> marker.isNotEmpty() && response.body.contains(marker) }
        if (expiredSubstring != null) {
            throw ProviderHttpException.SessionExpired(
                platformId = postConfig.platformId,
                statusCode = response.statusCode,
                reason = "Expired body marker '$expiredSubstring'",
            )
        }

        return response
    }

    private suspend fun refreshAfterRejection(platformId: PlatformId, publishSeq: Long): Boolean {
        val key = platformId to publishSeq
        val refresher = refreshConfigOnRejection ?: return false
        val shouldAttempt = refreshMutex.withLock {
            if (key in attemptedRefreshKeys) {
                false
            } else {
                attemptedRefreshKeys.add(key)
                true
            }
        }
        if (!shouldAttempt) return false

        delayMs(jitterMsProvider())
        val updated = refresher(platformId, publishSeq) ?: return false
        if (updated.platformId != platformId) return false
        val verification = ProviderConfigVerifier.verify(updated, storedPublishSeq = publishSeq)
        if (verification is VerificationResult.Accepted) {
            currentConfigState.value = verification.config
            return true
        }
        return false
    }

    private fun validateOrigin(config: ProviderConfig, rawUrl: String): String {
        val origin = CompiledAllowlists.extractHttpsOrigin(rawUrl)
            ?: throw ProviderHttpException.OriginRejected(config.platformId, rawUrl)
        val configOrigins = config.allowedOrigins
            .mapNotNull { CompiledAllowlists.extractHttpsOrigin(it) }
            .toSet()
        if (!CompiledAllowlists.isOriginAllowed(config.platformId, origin) || origin !in configOrigins) {
            throw ProviderHttpException.OriginRejected(config.platformId, rawUrl)
        }
        return origin
    }

    private fun detectChallengeHeader(response: ProviderHttpResponse): String? {
        val cfMitigated = response.headers.entries
            .firstOrNull { (k, _) -> k.equals("cf-mitigated", ignoreCase = true) }
            ?.value
            ?.joinToString(",")
        if (cfMitigated?.contains("challenge", ignoreCase = true) == true) {
            return "Cloudflare challenge header (cf-mitigated: $cfMitigated)"
        }
        val amznWafAction = response.headers.entries
            .firstOrNull { (k, _) -> k.equals("x-amzn-waf-action", ignoreCase = true) }
            ?.value
            ?.joinToString(",")
        if (amznWafAction?.contains("challenge", ignoreCase = true) == true) {
            return "AWS WAF challenge header (x-amzn-waf-action: $amznWafAction)"
        }
        return null
    }

    private fun looksLikeHtml(response: ProviderHttpResponse): Boolean {
        val contentType = response.headers.entries
            .firstOrNull { (k, _) -> k.equals(HttpHeaders.ContentType, ignoreCase = true) }
            ?.value
            ?.joinToString(";")
            .orEmpty()
        if (contentType.contains("text/html", ignoreCase = true)) {
            return true
        }
        val trimmed = response.body.trimStart().lowercase()
        return trimmed.startsWith("<!doctype html") || trimmed.startsWith("<html")
    }

    companion object {
        const val DEFAULT_CHALLENGE_STATUS: Int = 202
        const val DEFAULT_UPGRADE_REQUIRED_STATUS: Int = 426
        private const val HTTP_FORBIDDEN: Int = 403
        const val MIN_UPGRADE_JITTER_MS: Long = 2_000L
        const val MAX_UPGRADE_JITTER_MS: Long = 8_000L
    }
}
