package com.smartsaver.android.data

import android.content.Context
import android.webkit.WebSettings
import com.smartsaver.android.BuildConfig
import com.smartsaver.android.storage.SecurePreferences
import com.smartsaver.core.AndroidCookieBridge
import com.smartsaver.core.AndroidHiddenWebViewWarmer
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.StoreConnector
import com.smartsaver.core.db.AndroidDatabaseDriverFactory
import com.smartsaver.core.db.SmartSaverDatabase
import com.smartsaver.core.domain.BasketComparisonUseCase
import com.smartsaver.core.domain.CheckoutHandoffCoordinator
import com.smartsaver.core.domain.CheckoutSyncUseCase
import com.smartsaver.core.domain.MatchServiceClient
import com.smartsaver.core.domain.SearchUseCase
import com.smartsaver.core.domain.ShadowCartLedgerStore
import com.smartsaver.core.domain.SplitCartOptimizer
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.ShadowCartLedger
import com.smartsaver.core.model.ShadowCartState
import com.smartsaver.core.runtime.LiveStoreRuntime
import com.smartsaver.core.runtime.RemoteConfigSyncResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

class InMemoryShadowCartLedgerStore : ShadowCartLedgerStore {
    private val ledgers = mutableMapOf<Pair<String, PlatformId>, ShadowCartLedger>()

    override fun save(ledger: ShadowCartLedger) {
        ledgers[ledger.basketId to ledger.platformId] = ledger
    }

    override fun get(basketId: String, platformId: PlatformId): ShadowCartLedger? =
        ledgers[basketId to platformId]

    override fun getPendingReverts(): List<ShadowCartLedger> =
        ledgers.values.filter { it.state == ShadowCartState.PENDING_REVERT }
}

data class BackendSyncUiState(
    val baseUrl: String,
    val isSyncing: Boolean = false,
    val isOnline: Boolean = false,
    val statusSummary: String = "Using bundled store configs",
)

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val securePreferences = SecurePreferences(appContext)
    private val geocodingHttpClient: HttpClient = HttpClient(OkHttp) {
        followRedirects = true
    }

    @Volatile
    private var placesBiasLocation: Pair<Double, Double>? = null

    fun updatePlacesBias(pin: DeliveryPin) {
        if (pin.lat != 0.0 || pin.lng != 0.0) {
            placesBiasLocation = pin.lat to pin.lng
        }
    }

    val placesClient: PlacesAutocompleteClient = RemotePlacesAutocompleteClient(
        httpClient = geocodingHttpClient,
        backendBaseUrlProvider = { liveRuntime.backendBaseUrl },
        biasLocationProvider = { placesBiasLocation },
    )

    private val apiJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val webViewUserAgent: String = runCatching {
        WebSettings.getDefaultUserAgent(appContext)
    }.getOrDefault(FALLBACK_MOBILE_UA)

    private val storeHttpClient: HttpClient = HttpClient(OkHttp) {
        followRedirects = true
        engine {
            addInterceptor { chain ->
                val original = chain.request()
                val existingUa = original.header("User-Agent")
                val req = if (existingUa.isNullOrBlank() || existingUa.contains("ktor-client", ignoreCase = true)) {
                    original.newBuilder()
                        .header("User-Agent", webViewUserAgent)
                        .build()
                } else {
                    original
                }
                chain.proceed(req)
            }
        }
    }

    private val backendHttpClient: HttpClient = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(apiJson)
        }
    }

    val database: SmartSaverDatabase = SmartSaverDatabase(
        AndroidDatabaseDriverFactory(appContext).createDriver("smartsaver.db"),
    )

    val cookieBridge: AndroidCookieBridge = AndroidCookieBridge()
    val hiddenWebViewWarmer: AndroidHiddenWebViewWarmer = AndroidHiddenWebViewWarmer(appContext)

    val liveRuntime: LiveStoreRuntime = LiveStoreRuntime(
        database = database,
        storeHttpClient = storeHttpClient,
        backendHttpClient = backendHttpClient,
        cookieBridge = cookieBridge,
        warmer = hiddenWebViewWarmer,
        initialBackendBaseUrl = BuildConfig.MATCH_API_BASE_URL,
        userAgent = webViewUserAgent,
        json = apiJson,
    )

    val ledgerStore: ShadowCartLedgerStore
        get() = liveRuntime.ledgerStore

    val liveMatchClient: MatchServiceClient
        get() = liveRuntime.createMatchClient()

    val demoMatchClient: MatchServiceClient = DemoMatchServiceClient()

    val demoConnectors: Map<PlatformId, StoreConnector> = mapOf(
        PlatformId.BLINKIT to DemoCatalogConnector(PlatformId.BLINKIT, simulatedDelayMs = 180L),
        PlatformId.ZEPTO to DemoCatalogConnector(PlatformId.ZEPTO, simulatedDelayMs = 340L),
        PlatformId.INSTAMART to DemoCatalogConnector(PlatformId.INSTAMART, simulatedDelayMs = 520L),
        PlatformId.BBNOW to DemoCatalogConnector(PlatformId.BBNOW, simulatedDelayMs = 700L),
    )

    val liveConnectors: Map<PlatformId, StoreConnector>
        get() = liveRuntime.connectors

    private val _backendState = MutableStateFlow(
        BackendSyncUiState(baseUrl = liveRuntime.backendBaseUrl),
    )
    val backendState: StateFlow<BackendSyncUiState> = _backendState.asStateFlow()

    fun connectorsFor(demoMode: Boolean): Map<PlatformId, StoreConnector> =
        if (demoMode) demoConnectors else liveConnectors

    fun configsFor(demoMode: Boolean): Map<PlatformId, ProviderConfig> =
        if (demoMode) StoreCatalog.defaultConfigs else liveRuntime.currentConfigs()

    fun activePlatformsFor(demoMode: Boolean): List<PlatformId> {
        if (demoMode) return StoreCatalog.activeM1Platforms
        val enabled = liveRuntime.currentConfigs().values
            .filter { it.enabled }
            .map { it.platformId }
        return if (enabled.isNotEmpty()) enabled else StoreCatalog.activeM1Platforms
    }

    fun createSearchUseCase(demoMode: Boolean): SearchUseCase =
        if (demoMode) {
            SearchUseCase(
                connectors = demoConnectors,
                matchClient = demoMatchClient,
            )
        } else {
            liveRuntime.createSearchUseCase()
        }

    fun createBasketComparisonUseCase(demoMode: Boolean): BasketComparisonUseCase =
        if (demoMode) {
            BasketComparisonUseCase(
                connectors = demoConnectors,
                configsByPlatform = StoreCatalog.defaultConfigs,
                matchClient = demoMatchClient,
            )
        } else {
            liveRuntime.createBasketComparisonUseCase()
        }

    fun createCheckoutSyncUseCase(demoMode: Boolean): CheckoutSyncUseCase =
        if (demoMode) {
            CheckoutSyncUseCase(
                connectors = demoConnectors,
                configsByPlatform = StoreCatalog.defaultConfigs,
                ledgerStore = ledgerStore,
            )
        } else {
            liveRuntime.createCheckoutSyncUseCase()
        }

    fun createCheckoutHandoffCoordinator(demoMode: Boolean): CheckoutHandoffCoordinator =
        if (demoMode) {
            CheckoutHandoffCoordinator(
                connectors = demoConnectors,
                configsByPlatform = StoreCatalog.defaultConfigs,
            )
        } else {
            liveRuntime.createCheckoutHandoffCoordinator()
        }

    fun createSplitCartOptimizer(demoMode: Boolean): SplitCartOptimizer =
        if (demoMode) {
            SplitCartOptimizer(configsByPlatform = StoreCatalog.defaultConfigs)
        } else {
            liveRuntime.createSplitCartOptimizer()
        }

    suspend fun hydrateBackendUrlFromPrefs() {
        val saved = runCatching { securePreferences.getBackendBaseUrl() }.getOrNull()
        if (!saved.isNullOrBlank()) {
            liveRuntime.updateBackendBaseUrl(saved)
            _backendState.value = _backendState.value.copy(baseUrl = liveRuntime.backendBaseUrl)
        }
    }

    suspend fun updateBackendBaseUrl(rawUrl: String): RemoteConfigSyncResult {
        val normalized = LiveStoreRuntime.normalizeBaseUrl(rawUrl)
        if (normalized.startsWith("http://") || normalized.startsWith("https://")) {
            liveRuntime.updateBackendBaseUrl(normalized)
            runCatching { securePreferences.setBackendBaseUrl(normalized) }
            _backendState.value = _backendState.value.copy(baseUrl = liveRuntime.backendBaseUrl)
        }
        return refreshRemoteConfigs()
    }

    suspend fun refreshRemoteConfigs(): RemoteConfigSyncResult {
        _backendState.value = _backendState.value.copy(
            isSyncing = true,
            statusSummary = "Checking ${liveRuntime.backendBaseUrl}...",
        )
        val result = liveRuntime.refreshAllRemoteConfigs()
        val summary = if (result.backendOnline) {
            if (result.fetchedCount > 0) {
                "Online (${result.dbStatus}) · ${result.fetchedCount} store configs synced"
            } else {
                "Online (${result.dbStatus}) · Using bundled configs"
            }
        } else {
            "Offline · Using bundled configs (direct store calls still work)"
        }
        _backendState.value = BackendSyncUiState(
            baseUrl = liveRuntime.backendBaseUrl,
            isSyncing = false,
            isOnline = result.backendOnline,
            statusSummary = summary,
        )
        return result
    }

    suspend fun signOutLiveStore(platformId: PlatformId) {
        liveRuntime.signOut(platformId)
    }

    val defaultPin: DeliveryPin = IndianLocalities.defaultPin

    companion object {
        private const val FALLBACK_MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}
