package com.smartsaver.android.data

import android.content.Context
import com.smartsaver.android.BuildConfig
import com.smartsaver.android.storage.SecurePreferences
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.StoreConnector
import com.smartsaver.core.domain.BasketComparisonUseCase
import com.smartsaver.core.domain.CheckoutHandoffCoordinator
import com.smartsaver.core.domain.CheckoutSyncUseCase
import com.smartsaver.core.domain.MatchServiceClient
import com.smartsaver.core.domain.SdkMatchServiceClient
import com.smartsaver.core.domain.SearchUseCase
import com.smartsaver.core.domain.ShadowCartLedgerStore
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ShadowCartLedger
import com.smartsaver.core.model.ShadowCartState
import com.smartsaver.sdk.apis.MatchApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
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

class AppContainer(context: Context) {
    val securePreferences = SecurePreferences(context)
    val placesClient: PlacesAutocompleteClient = LocalPlacesAutocompleteClient()
    val ledgerStore: ShadowCartLedgerStore = InMemoryShadowCartLedgerStore()

    private val apiJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val httpClient: HttpClient = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(apiJson)
        }
    }

    val liveMatchClient: MatchServiceClient = SdkMatchServiceClient(
        matchApi = MatchApi(
            baseUrl = BuildConfig.MATCH_API_BASE_URL,
            httpClient = httpClient,
        ),
    )

    val demoMatchClient: MatchServiceClient = DemoMatchServiceClient()

    val demoConnectors: Map<PlatformId, StoreConnector> = mapOf(
        PlatformId.BLINKIT to DemoCatalogConnector(PlatformId.BLINKIT, simulatedDelayMs = 180L),
        PlatformId.ZEPTO to DemoCatalogConnector(PlatformId.ZEPTO, simulatedDelayMs = 340L),
        PlatformId.INSTAMART to DemoCatalogConnector(PlatformId.INSTAMART, simulatedDelayMs = 520L),
        PlatformId.BBNOW to DemoCatalogConnector(PlatformId.BBNOW, simulatedDelayMs = 700L),
    )

    fun createSearchUseCase(demoMode: Boolean): SearchUseCase = SearchUseCase(
        connectors = demoConnectors,
        matchClient = if (demoMode) demoMatchClient else liveMatchClient,
    )

    fun createBasketComparisonUseCase(demoMode: Boolean): BasketComparisonUseCase = BasketComparisonUseCase(
        connectors = demoConnectors,
        configsByPlatform = StoreCatalog.defaultConfigs,
        matchClient = if (demoMode) demoMatchClient else liveMatchClient,
    )

    val checkoutSyncUseCase: CheckoutSyncUseCase = CheckoutSyncUseCase(
        connectors = demoConnectors,
        configsByPlatform = StoreCatalog.defaultConfigs,
        ledgerStore = ledgerStore,
    )

    val checkoutHandoffCoordinator: CheckoutHandoffCoordinator = CheckoutHandoffCoordinator(
        connectors = demoConnectors,
        configsByPlatform = StoreCatalog.defaultConfigs,
    )

    val defaultPin: DeliveryPin = IndianLocalities.defaultPin
}
