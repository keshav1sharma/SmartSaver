package com.smartsaver.core

import com.smartsaver.core.connectors.AccountPreferences
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.DesiredCartItem
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.db.IosDatabaseDriverFactory
import com.smartsaver.core.db.SmartSaverDatabase
import com.smartsaver.core.domain.BasketItemSpec
import com.smartsaver.core.domain.CheckoutHandoffMode
import com.smartsaver.core.domain.CheckoutHandoffResult
import com.smartsaver.core.domain.CheckoutSyncOutcome
import com.smartsaver.core.domain.UnifiedSearchState
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.PreExistingCartPolicy
import com.smartsaver.core.runtime.LiveStoreRuntime
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.last
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class IosCheckoutHandoffResponse(
    val status: String,
    val platformId: String,
    val checkoutUrl: String? = null,
    val localStoragePreload: Map<String, String> = emptyMap(),
    val clearIndexedDbBeforeLoad: Boolean = false,
    val launchCandidates: List<String> = emptyList(),
    val appHandoffNote: String? = null,
    val errorMessage: String? = null,
)

class IosSharedCoreBridge(
    initialBackendBaseUrl: String = "http://127.0.0.1:8000",
    databaseName: String = "smartsaver.db",
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val storeHttpClient = HttpClient(Darwin) {
        followRedirects = true
    }

    private val backendHttpClient = HttpClient(Darwin) {
        install(ContentNegotiation) {
            json(json)
        }
    }

    private val database = SmartSaverDatabase(
        IosDatabaseDriverFactory().createDriver(databaseName),
    )

    private val runtime = LiveStoreRuntime(
        database = database,
        storeHttpClient = storeHttpClient,
        backendHttpClient = backendHttpClient,
        cookieBridge = IosCookieBridge(),
        warmer = IosHiddenWebViewWarmer(),
        initialBackendBaseUrl = initialBackendBaseUrl,
        json = json,
    )

    fun getBackendBaseUrl(): String = runtime.backendBaseUrl

    fun updateBackendBaseUrl(url: String) {
        runtime.updateBackendBaseUrl(url)
    }

    fun getCurrentConfigsJson(): String {
        val configs = runtime.currentConfigs().values.toList()
        return json.encodeToString(configs)
    }

    suspend fun refreshRemoteConfigsJson(): String {
        val result = runtime.refreshAllRemoteConfigs()
        return json.encodeToString(result)
    }

    suspend fun checkServiceabilityJson(
        pinJson: String,
        platformIds: List<String>,
    ): String {
        val pin = json.decodeFromString<DeliveryPin>(pinJson)
        val targets = platformIds.mapNotNull(PlatformId::fromWireName)
        val contexts = runtime.checkServiceability(pin, targets)
        val wireMap = contexts.entries.associate { (k, v) -> k.wireName to v }
        return json.encodeToString(wireMap)
    }

    suspend fun searchLiveJson(
        query: String,
        pinJson: String,
        contextsJson: String,
        sessionGenerationsJson: String,
        platformIds: List<String>,
    ): String {
        val pin = json.decodeFromString<DeliveryPin>(pinJson)
        val contexts = decodePlatformMap<StoreContext>(contextsJson)
        val generations = decodePlatformMap<Long>(sessionGenerationsJson)
        val enabled = platformIds.mapNotNull(PlatformId::fromWireName).toSet()
        val finalState: UnifiedSearchState = runtime.createSearchUseCase()
            .search(
                query = query,
                pin = pin,
                storeContexts = contexts,
                sessionGenerations = generations,
                enabledPlatforms = enabled,
            )
            .last()
        return json.encodeToString(finalState)
    }

    suspend fun compareBasketJson(
        itemsJson: String,
        pinJson: String,
        contextsJson: String,
        accountPreferencesJson: String,
        platformIds: List<String>,
    ): String {
        val items = json.decodeFromString<List<BasketItemSpec>>(itemsJson)
        val pin = json.decodeFromString<DeliveryPin>(pinJson)
        val contexts = decodePlatformMap<StoreContext>(contextsJson)
        val preferences = decodePlatformMap<AccountPreferences>(accountPreferencesJson)
        val targets = platformIds.mapNotNull(PlatformId::fromWireName).toSet()
        val result = runtime.createBasketComparisonUseCase().compare(
            items = items,
            pin = pin,
            storeContexts = contexts,
            accountPreferences = preferences,
            targetPlatforms = targets,
        )
        return json.encodeToString(result)
    }

    suspend fun syncAndBuildCheckoutHandoffJson(
        basketId: String,
        platformId: String,
        itemsJson: String,
        contextJson: String,
        pinJson: String,
        mode: String,
        policy: String?,
    ): String {
        val platform = PlatformId.fromWireName(platformId)
            ?: return json.encodeToString(
                IosCheckoutHandoffResponse(
                    status = "failed",
                    platformId = platformId,
                    errorMessage = "Unknown platform: $platformId",
                ),
            )
        val items = json.decodeFromString<List<DesiredCartItem>>(itemsJson)
        val context = json.decodeFromString<StoreContext>(contextJson)
        val pin = json.decodeFromString<DeliveryPin>(pinJson)
        val parsedPolicy = policy?.let { raw ->
            PreExistingCartPolicy.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
        }
        val handoffMode = if (mode.equals("native", ignoreCase = true)) {
            CheckoutHandoffMode.MODE_B_NATIVE_APP
        } else {
            CheckoutHandoffMode.MODE_A_WEBVIEW
        }

        val syncOutcome = runtime.createCheckoutSyncUseCase().syncSingleLane(
            basketId = basketId,
            platformId = platform,
            items = items,
            context = context,
            pin = pin,
            policy = parsedPolicy,
        )

        val response = when (syncOutcome) {
            is CheckoutSyncOutcome.Synced -> {
                when (
                    val handoff = runtime.createCheckoutHandoffCoordinator().buildHandoff(
                        platformId = platform,
                        syncResult = syncOutcome.result,
                        context = context,
                        mode = handoffMode,
                    )
                ) {
                    is CheckoutHandoffResult.WebViewReady -> IosCheckoutHandoffResponse(
                        status = "webview_ready",
                        platformId = platform.wireName,
                        checkoutUrl = handoff.payload.checkoutUrl,
                        localStoragePreload = handoff.payload.localStoragePreload,
                        clearIndexedDbBeforeLoad = handoff.payload.clearIndexedDbBeforeLoad,
                    )
                    is CheckoutHandoffResult.NativeReady -> IosCheckoutHandoffResponse(
                        status = "native_ready",
                        platformId = platform.wireName,
                        checkoutUrl = handoff.payload.fallbackWebUrl,
                        launchCandidates = handoff.payload.launchCandidates,
                        appHandoffNote = handoff.payload.appHandoffNote,
                    )
                    is CheckoutHandoffResult.Rejected -> IosCheckoutHandoffResponse(
                        status = "rejected",
                        platformId = platform.wireName,
                        errorMessage = handoff.reason,
                    )
                }
            }
            is CheckoutSyncOutcome.ExistingCartConflict -> IosCheckoutHandoffResponse(
                status = "existing_cart_conflict",
                platformId = platform.wireName,
                errorMessage = "Store already has ${syncOutcome.existingItems.size} item(s) in cart.",
            )
            is CheckoutSyncOutcome.Failed -> IosCheckoutHandoffResponse(
                status = "failed",
                platformId = platform.wireName,
                errorMessage = syncOutcome.reason,
            )
            is CheckoutSyncOutcome.Cancelled -> IosCheckoutHandoffResponse(
                status = "cancelled",
                platformId = platform.wireName,
            )
            CheckoutSyncOutcome.RefusedEmptyLane -> IosCheckoutHandoffResponse(
                status = "failed",
                platformId = platform.wireName,
                errorMessage = "Cannot sync an empty basket.",
            )
        }
        return json.encodeToString(response)
    }

    suspend fun signOutStore(platformId: String) {
        PlatformId.fromWireName(platformId)?.let { runtime.signOut(it) }
    }

    private inline fun <reified T> decodePlatformMap(rawJson: String): Map<PlatformId, T> {
        if (rawJson.isBlank() || rawJson == "{}") return emptyMap()
        val decoded = json.decodeFromString<Map<String, T>>(rawJson)
        return decoded.entries.mapNotNull { (key, value) ->
            PlatformId.fromWireName(key)?.let { it to value }
        }.toMap()
    }
}
