package com.smartsaver.android.features.address

import com.smartsaver.android.data.IndianLocalities
import com.smartsaver.android.data.PlaceSuggestion
import com.smartsaver.android.data.PlacesAutocompleteClient
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.StoreConnector
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.model.PlatformId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class PinPickerUiState(
    val selectedPin: DeliveryPin = IndianLocalities.defaultPin,
    val query: String = "",
    val sessionToken: String = UUID.randomUUID().toString(),
    val suggestions: List<PlaceSuggestion> = emptyList(),
    val isSearching: Boolean = false,
    val isLocating: Boolean = false,
    val locationError: String? = null,
    val hasSearchedQuery: Boolean = false,
    val presets: List<DeliveryPin> = IndianLocalities.presets,
    val storeContexts: Map<PlatformId, StoreContext> = emptyMap(),
)

@OptIn(FlowPreview::class)
class PinPickerViewModel(
    private val placesClient: PlacesAutocompleteClient,
    private val connectorsProvider: () -> Map<PlatformId, StoreConnector>,
    private val activePlatformsProvider: () -> List<PlatformId> = { StoreCatalog.activeM1Platforms },
    private val scope: CoroutineScope,
    initialPin: DeliveryPin = IndianLocalities.defaultPin,
    debounceMs: Long = DEFAULT_DEBOUNCE_MS,
) {
    constructor(
        placesClient: PlacesAutocompleteClient,
        connectors: Map<PlatformId, StoreConnector>,
        scope: CoroutineScope,
        initialPin: DeliveryPin = IndianLocalities.defaultPin,
        debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    ) : this(
        placesClient = placesClient,
        connectorsProvider = { connectors },
        activePlatformsProvider = { StoreCatalog.activeM1Platforms },
        scope = scope,
        initialPin = initialPin,
        debounceMs = debounceMs,
    )

    private val _uiState = MutableStateFlow(PinPickerUiState(selectedPin = initialPin))
    val uiState: StateFlow<PinPickerUiState> = _uiState.asStateFlow()

    private val queryFlow = MutableStateFlow("")
    private var contextRefreshJob: Job? = null

    init {
        refreshStoreContexts(initialPin)
        scope.launch {
            queryFlow
                .map { it.trim() }
                .distinctUntilChanged()
                .debounce(debounceMs)
                .collectLatest { query ->
                    runAutocomplete(query)
                }
        }
    }

    fun onQueryChanged(query: String) {
        val trimmed = query.trim()
        _uiState.update { state ->
            val token = if (trimmed.isEmpty()) UUID.randomUUID().toString() else state.sessionToken
            state.copy(
                query = query,
                sessionToken = token,
                suggestions = if (trimmed.length < MIN_QUERY_LENGTH) emptyList() else state.suggestions,
                isSearching = if (trimmed.length < MIN_QUERY_LENGTH) false else state.isSearching,
                hasSearchedQuery = false,
                locationError = null,
            )
        }
        queryFlow.value = query
    }

    fun setLocating(locating: Boolean) {
        _uiState.update { it.copy(isLocating = locating, locationError = if (locating) null else it.locationError) }
    }

    fun setLocationError(message: String?) {
        _uiState.update { it.copy(isLocating = false, locationError = message) }
    }

    suspend fun resolveAndSelectGpsLocation(lat: Double, lng: Double, fallbackPin: DeliveryPin? = null): DeliveryPin {
        val resolved = runCatching { placesClient.reverseGeocode(lat, lng) }.getOrNull()
            ?: fallbackPin
            ?: DeliveryPin(
                addressId = "gps-${String.format(java.util.Locale.US, "%.4f_%.4f", lat, lng)}",
                label = "Current GPS Location",
                lat = lat,
                lng = lng,
                pincode = "",
                formattedAddress = String.format(java.util.Locale.US, "GPS %.4f, %.4f", lat, lng),
                city = "Detected",
            )
        selectPin(resolved)
        _uiState.update { it.copy(isLocating = false, locationError = null) }
        return resolved
    }

    fun selectPin(pin: DeliveryPin) {
        _uiState.update {
            it.copy(
                selectedPin = pin,
                query = "",
                suggestions = emptyList(),
                isSearching = false,
                isLocating = false,
                locationError = null,
                hasSearchedQuery = false,
                sessionToken = UUID.randomUUID().toString(),
            )
        }
        queryFlow.value = ""
        refreshStoreContexts(pin)
    }

    fun refreshCurrentPin() {
        refreshStoreContexts(_uiState.value.selectedPin)
    }

    fun selectSuggestion(suggestion: PlaceSuggestion, onResolved: () -> Unit = {}) {
        if (!suggestion.needsDetailsLookup) {
            selectPin(suggestion.resolvedPin)
            onResolved()
            return
        }
        scope.launch {
            _uiState.update { it.copy(isSearching = true, locationError = null) }
            val resolved = runCatching { placesClient.resolveSuggestion(suggestion) }.getOrNull()
            if (resolved != null && (resolved.lat != 0.0 || resolved.lng != 0.0)) {
                selectPin(resolved)
                onResolved()
            } else {
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        locationError = "Could not load coordinates for that place. Try another suggestion.",
                    )
                }
            }
        }
    }

    private suspend fun runAutocomplete(query: String) {
        if (query.length < MIN_QUERY_LENGTH) {
            _uiState.update { it.copy(suggestions = emptyList(), isSearching = false, hasSearchedQuery = false) }
            return
        }
        _uiState.update { it.copy(isSearching = true, locationError = null) }
        val token = _uiState.value.sessionToken
        val results = runCatching { placesClient.autocomplete(query, token) }.getOrDefault(emptyList())
        _uiState.update { it.copy(suggestions = results, isSearching = false, hasSearchedQuery = true) }
    }

    private fun refreshStoreContexts(pin: DeliveryPin) {
        contextRefreshJob?.cancel()
        contextRefreshJob = scope.launch {
            val connectors = connectorsProvider()
            val platforms = activePlatformsProvider()
            val contexts = platforms.map { platformId ->
                async {
                    val connector = connectors[platformId]
                    val ctx = if (connector != null) {
                        runCatching { connector.checkServiceabilityAndEta(pin) }.getOrNull()
                    } else {
                        null
                    } ?: StoreContext(
                        platformId = platformId,
                        addressId = pin.addressId,
                        isServiceable = true,
                        etaMinutes = StoreCatalog.metadata(platformId).defaultEtaMinutes,
                        minOrderPaise = 9_900L,
                    )
                    platformId to ctx
                }
            }.awaitAll().toMap()
            _uiState.update { it.copy(storeContexts = contexts) }
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 500L
        const val MIN_QUERY_LENGTH = 3
    }
}
