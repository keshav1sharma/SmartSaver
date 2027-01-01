package com.smartsaver.core.runtime

import com.smartsaver.core.config.BundledProviderConfigs
import com.smartsaver.core.config.ProviderConfigStore
import com.smartsaver.core.config.VerificationResult
import com.smartsaver.core.connectors.AmazonNowConnector
import com.smartsaver.core.connectors.BigBasketConnector
import com.smartsaver.core.connectors.BlinkitConnector
import com.smartsaver.core.connectors.BlinkitSessionTokens
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.FlipkartMinutesConnector
import com.smartsaver.core.connectors.InstamartConnector
import com.smartsaver.core.connectors.JioMartConnector
import com.smartsaver.core.connectors.StoreConnector
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.connectors.ZeptoConnector
import com.smartsaver.core.db.SmartSaverDatabase
import com.smartsaver.core.domain.BasketComparisonUseCase
import com.smartsaver.core.domain.CheckoutHandoffCoordinator
import com.smartsaver.core.domain.CheckoutSyncUseCase
import com.smartsaver.core.domain.MatchServiceClient
import com.smartsaver.core.domain.SdkMatchServiceClient
import com.smartsaver.core.domain.SearchUseCase
import com.smartsaver.core.domain.SplitCartOptimizer
import com.smartsaver.core.domain.SqlDelightLocalOfferStore
import com.smartsaver.core.domain.SqlDelightShadowCartLedgerStore
import com.smartsaver.core.http.ChallengeRecovery
import com.smartsaver.core.http.CookieBridge
import com.smartsaver.core.http.ProviderHttpClient
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.WarmMode
import com.smartsaver.core.session.HiddenWebViewWarmer
import com.smartsaver.core.session.ProviderSessionGate
import com.smartsaver.core.session.WarmSlots
import com.smartsaver.sdk.apis.MatchApi
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class RemoteConfigSyncResult(
    val backendOnline: Boolean,
    val dbStatus: String = "unknown",
    val fetchedCount: Int = 0,
    val acceptedCount: Int = 0,
    val rejectedCount: Int = 0,
    val errorMessage: String? = null,
)

class LiveStoreRuntime(
    database: SmartSaverDatabase,
    private val storeHttpClient: HttpClient,
    private val backendHttpClient: HttpClient,
    private val cookieBridge: CookieBridge,
    warmer: HiddenWebViewWarmer,
    initialBackendBaseUrl: String,
    bundledConfigs: Map<PlatformId, ProviderConfig> = BundledProviderConfigs.all,
    private val userAgent: String? = null,
    private val json: Json = DefaultJson,
) {
    val configStore: ProviderConfigStore = ProviderConfigStore(database, json)
    val offerStore: SqlDelightLocalOfferStore = SqlDelightLocalOfferStore(database, json)
    val ledgerStore: SqlDelightShadowCartLedgerStore = SqlDelightShadowCartLedgerStore(database)
    val warmSlots: WarmSlots = WarmSlots(maxConcurrent = 2)

    val sessionGate: ProviderSessionGate = ProviderSessionGate(
        warmSlots = warmSlots,
        warmer = warmer,
        nativeHttpSeed = { _, origin ->
            val response = storeHttpClient.get(origin)
            val setCookies = response.headers.getAll(HttpHeaders.SetCookie).orEmpty()
            if (setCookies.isNotEmpty()) {
                cookieBridge.persistSetCookies(origin, setCookies)
            }
        },
    )

    private var _backendBaseUrl: String = normalizeBaseUrl(initialBackendBaseUrl)
    val backendBaseUrl: String
        get() = _backendBaseUrl

    private val blinkitTokenMutex = Mutex()
    private var cachedBlinkitTokens: BlinkitSessionTokens? = null
    private var blinkitTokenAttempted: Boolean = false

    private val challengeRecoveries: Map<PlatformId, ChallengeRecovery>
    private val providerClients: Map<PlatformId, ProviderHttpClient>
    val connectors: Map<PlatformId, StoreConnector>

    init {
        bundledConfigs.values.forEach { config ->
            configStore.saveIfValid(config)
        }

        val initialConfigs = PlatformId.entries.associateWith { platformId ->
            configStore.get(platformId)
                ?: bundledConfigs[platformId]
                ?: BundledProviderConfigs.get(platformId)
        }

        challengeRecoveries = initialConfigs.mapValues { (_, config) ->
            ChallengeRecovery(cooldownMs = config.rateLimits.challengeCooldownMs)
        }

        providerClients = initialConfigs.mapValues { (platformId, config) ->
            val primaryOrigin = config.allowedOrigins.first()
            ProviderHttpClient(
                initialConfig = config,
                httpClient = storeHttpClient,
                cookieBridge = cookieBridge,
                challengeRecovery = challengeRecoveries.getValue(platformId),
                refreshConfigOnRejection = { targetPlatform, _ ->
                    refreshSingleRemoteConfig(targetPlatform)
                },
                silentWarmRefresh = {
                    val activeConfig = currentConfig(platformId)
                    val warmMode = when (activeConfig.capabilities.warmMode) {
                        WarmMode.NONE -> WarmMode.HIDDEN_WEBVIEW
                        else -> activeConfig.capabilities.warmMode
                    }
                    sessionGate.forceRefresh(
                        platformId = platformId,
                        warmMode = warmMode,
                        origin = activeConfig.allowedOrigins.firstOrNull() ?: primaryOrigin,
                    )
                },
            )
        }

        connectors = mapOf(
            PlatformId.BLINKIT to BlinkitConnector(
                httpClient = providerClients.getValue(PlatformId.BLINKIT),
                cookieBridge = cookieBridge,
                tokenProvider = { readBlinkitTokens(forceRefresh = false) },
                tokenRefresher = { readBlinkitTokens(forceRefresh = true) },
                onSignOutCallback = { clearBlinkitTokens() },
                sessionGate = sessionGate,
            ),
            PlatformId.ZEPTO to ZeptoConnector(
                httpClient = providerClients.getValue(PlatformId.ZEPTO),
                cookieBridge = cookieBridge,
                sessionGate = sessionGate,
                challengeRecovery = challengeRecoveries.getValue(PlatformId.ZEPTO),
            ),
            PlatformId.INSTAMART to InstamartConnector(
                httpClient = providerClients.getValue(PlatformId.INSTAMART),
                sessionGate = sessionGate,
                cookieBridge = cookieBridge,
                challengeRecovery = challengeRecoveries.getValue(PlatformId.INSTAMART),
            ),
            PlatformId.BBNOW to BigBasketConnector(
                httpClient = providerClients.getValue(PlatformId.BBNOW),
                sessionGate = sessionGate,
                cookieBridge = cookieBridge,
                challengeRecovery = challengeRecoveries.getValue(PlatformId.BBNOW),
                userAgent = userAgent,
            ),
            PlatformId.FLIPKART_MINUTES to FlipkartMinutesConnector(
                httpClient = providerClients.getValue(PlatformId.FLIPKART_MINUTES),
                sessionGate = sessionGate,
                cookieBridge = cookieBridge,
            ),
            PlatformId.AMAZON_NOW to AmazonNowConnector(
                httpClient = providerClients.getValue(PlatformId.AMAZON_NOW),
                sessionGate = sessionGate,
                cookieBridge = cookieBridge,
            ),
            PlatformId.JIOMART to JioMartConnector(
                httpClient = providerClients.getValue(PlatformId.JIOMART),
                sessionGate = sessionGate,
                cookieBridge = cookieBridge,
            ),
        )
    }

    fun updateBackendBaseUrl(url: String) {
        val normalized = normalizeBaseUrl(url)
        if (normalized.isNotBlank()) {
            _backendBaseUrl = normalized
        }
    }

    fun currentConfig(platformId: PlatformId): ProviderConfig =
        providerClients.getValue(platformId).currentConfig

    fun currentConfigs(): Map<PlatformId, ProviderConfig> =
        providerClients.mapValues { (_, client) -> client.currentConfig }

    fun sessionGeneration(platformId: PlatformId): Long =
        providerClients.getValue(platformId).sessionGeneration

    fun createMatchClient(): MatchServiceClient = SdkMatchServiceClient(
        matchApi = MatchApi(
            baseUrl = _backendBaseUrl,
            httpClient = backendHttpClient,
        ),
    )

    fun createSearchUseCase(
        perStoreTimeoutMs: Long = DEFAULT_LIVE_SEARCH_TIMEOUT_MS,
    ): SearchUseCase = SearchUseCase(
        connectors = connectors,
        matchClient = createMatchClient(),
        offerStore = offerStore,
        perStoreTimeoutMs = perStoreTimeoutMs,
    )

    fun createBasketComparisonUseCase(
        perStoreTimeoutMs: Long = DEFAULT_LIVE_SEARCH_TIMEOUT_MS,
    ): BasketComparisonUseCase = BasketComparisonUseCase(
        connectors = connectors,
        configsByPlatform = currentConfigs(),
        matchClient = createMatchClient(),
        perStoreTimeoutMs = perStoreTimeoutMs,
    )

    fun createCheckoutSyncUseCase(): CheckoutSyncUseCase = CheckoutSyncUseCase(
        connectors = connectors,
        configsByPlatform = currentConfigs(),
        ledgerStore = ledgerStore,
    )

    fun createCheckoutHandoffCoordinator(): CheckoutHandoffCoordinator = CheckoutHandoffCoordinator(
        connectors = connectors,
        configsByPlatform = currentConfigs(),
    )

    fun createSplitCartOptimizer(): SplitCartOptimizer = SplitCartOptimizer(
        configsByPlatform = currentConfigs(),
    )

    suspend fun checkServiceability(
        pin: DeliveryPin,
        platforms: List<PlatformId>,
    ): Map<PlatformId, StoreContext> = coroutineScope {
        platforms.mapNotNull { platformId ->
            connectors[platformId]?.let { connector ->
                async {
                    val context = try {
                        connector.checkServiceabilityAndEta(pin)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        StoreContext(
                            platformId = platformId,
                            addressId = pin.addressId,
                            isServiceable = true,
                        )
                    }
                    platformId to context
                }
            }
        }.awaitAll().toMap()
    }

    suspend fun signOut(platformId: PlatformId) {
        if (platformId == PlatformId.BLINKIT) {
            blinkitTokenMutex.withLock {
                cachedBlinkitTokens = null
                blinkitTokenAttempted = false
            }
        }
        runCatching { sessionGate.dispose(platformId) }
        connectors[platformId]?.signOut()
    }

    suspend fun refreshBlinkitTokens(): BlinkitSessionTokens? = readBlinkitTokens(forceRefresh = true)

    suspend fun clearBlinkitTokens() {
        blinkitTokenMutex.withLock {
            cachedBlinkitTokens = null
            blinkitTokenAttempted = false
        }
        runCatching {
            sessionGate.evaluateInPage(
                platformId = PlatformId.BLINKIT,
                origin = BlinkitConnector.BASE_URL,
                script = CLEAR_BLINKIT_AUTH_JS,
                timeoutMs = 3_000L,
            )
        }
        runCatching { sessionGate.dispose(PlatformId.BLINKIT) }
    }

    private suspend fun readBlinkitTokens(forceRefresh: Boolean): BlinkitSessionTokens? {
        return blinkitTokenMutex.withLock {
            if (!forceRefresh && blinkitTokenAttempted) {
                return@withLock cachedBlinkitTokens
            }
            blinkitTokenAttempted = true
            val raw = runCatching {
                sessionGate.evaluateInPage(
                    platformId = PlatformId.BLINKIT,
                    origin = BlinkitConnector.BASE_URL,
                    script = READ_BLINKIT_TOKENS_JS,
                    timeoutMs = BLINKIT_TOKEN_READ_TIMEOUT_MS,
                )
            }.getOrNull()
            val parsed = parseBlinkitTokensJson(raw)
            if (parsed != null || forceRefresh) {
                cachedBlinkitTokens = parsed
            }
            cachedBlinkitTokens
        }
    }

    private fun parseBlinkitTokensJson(raw: String?): BlinkitSessionTokens? {
        if (raw.isNullOrBlank()) return null
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val accessToken = obj["accessToken"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val authKey = obj["authKey"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val deviceId = obj["deviceId"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        if (accessToken.isEmpty() && authKey.isEmpty() && deviceId == null) {
            return null
        }
        return BlinkitSessionTokens(
            accessToken = accessToken,
            authKey = authKey,
            deviceId = deviceId,
        )
    }

    suspend fun warmLiveStores(platforms: List<PlatformId>) = coroutineScope {
        platforms
            .mapNotNull { platformId ->
                if (platformId == PlatformId.BLINKIT) {
                    async {
                        runCatching { readBlinkitTokens(forceRefresh = false) }
                    }
                } else {
                    val cfg = currentConfigs()[platformId] ?: return@mapNotNull null
                    val origin = cfg.allowedOrigins.firstOrNull() ?: return@mapNotNull null
                    async {
                        runCatching {
                            sessionGate.ensureWarmed(platformId, cfg.capabilities.warmMode, origin)
                        }
                    }
                }
            }.awaitAll()
    }

    suspend fun refreshAllRemoteConfigs(): RemoteConfigSyncResult {
        val dbStatus = try {
            val primaryHealth = backendHttpClient.get("$_backendBaseUrl/health")
            val healthResponse = if (primaryHealth.status.value == 404) {
                backendHttpClient.get("$_backendBaseUrl/healthz")
            } else {
                primaryHealth
            }
            if (!healthResponse.status.isSuccess()) {
                return RemoteConfigSyncResult(
                    backendOnline = false,
                    errorMessage = "Health check returned HTTP ${healthResponse.status.value}",
                )
            }
            val parsed = json.parseToJsonElement(healthResponse.bodyAsText()).jsonObject
            parsed["db"]?.toString()?.trim('"') ?: "ok"
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            return RemoteConfigSyncResult(
                backendOnline = false,
                errorMessage = t.message ?: "Backend unreachable",
            )
        }

        return try {
            val response = backendHttpClient.get("$_backendBaseUrl/v1/configs")
            if (!response.status.isSuccess()) {
                return RemoteConfigSyncResult(
                    backendOnline = true,
                    dbStatus = dbStatus,
                    errorMessage = "Configs endpoint returned HTTP ${response.status.value}",
                )
            }
            val root = json.parseToJsonElement(response.bodyAsText()).jsonObject
            val configsArray = root["configs"]?.jsonArray.orEmpty()
            var accepted = 0
            var rejected = 0

            configsArray.forEach { element ->
                val raw = element.toString()
                when (val result = configStore.saveJsonIfValid(raw)) {
                    is VerificationResult.Accepted -> {
                        providerClients[result.config.platformId]?.updateConfig(result.config)
                        accepted++
                    }
                    is VerificationResult.Rejected -> {
                        rejected++
                    }
                }
            }

            RemoteConfigSyncResult(
                backendOnline = true,
                dbStatus = dbStatus,
                fetchedCount = configsArray.size,
                acceptedCount = accepted,
                rejectedCount = rejected,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            RemoteConfigSyncResult(
                backendOnline = true,
                dbStatus = dbStatus,
                errorMessage = t.message ?: "Failed to parse remote configs",
            )
        }
    }

    suspend fun refreshSingleRemoteConfig(platformId: PlatformId): ProviderConfig? {
        return try {
            val response = backendHttpClient.get("$_backendBaseUrl/v1/configs/${platformId.wireName}")
            if (!response.status.isSuccess()) return null
            val bodyText = response.bodyAsText()
            val element = json.parseToJsonElement(bodyText)
            val rawConfig = if (element is JsonObject && "config" in element) {
                element["config"].toString()
            } else {
                bodyText
            }
            when (val result = configStore.saveJsonIfValid(rawConfig)) {
                is VerificationResult.Accepted -> {
                    providerClients[platformId]?.updateConfig(result.config)
                    result.config
                }
                is VerificationResult.Rejected -> null
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val DEFAULT_LIVE_SEARCH_TIMEOUT_MS: Long = 15_000L
        private const val BLINKIT_TOKEN_READ_TIMEOUT_MS: Long = 8_000L

        private const val READ_BLINKIT_TOKENS_JS = """
            (function() {
              try {
                var authRaw = window.localStorage.getItem('auth');
                var authKey = window.localStorage.getItem('authKey') || '';
                var deviceId = window.localStorage.getItem('deviceId') || '';
                var accessToken = '';
                if (authRaw) {
                  var authObj = JSON.parse(authRaw);
                  accessToken = (authObj && authObj.accessToken) ? String(authObj.accessToken) : '';
                }
                return JSON.stringify({
                  accessToken: accessToken,
                  authKey: String(authKey),
                  deviceId: String(deviceId)
                });
              } catch (e) {
                return null;
              }
            })();
        """

        private const val CLEAR_BLINKIT_AUTH_JS = """
            (function() {
              try {
                window.localStorage.removeItem('auth');
                window.localStorage.removeItem('authKey');
                window.localStorage.removeItem('authKeyITS');
                window.localStorage.removeItem('user');
                window.localStorage.removeItem('addresses');
                window.localStorage.removeItem('addressesV2');
                window.localStorage.removeItem('cart');
                window.localStorage.removeItem('checkout');
              } catch (e) {}
              return 'OK';
            })();
        """

        val DefaultJson: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun normalizeBaseUrl(raw: String): String =
            raw.trim().trimEnd('/')
    }
}
