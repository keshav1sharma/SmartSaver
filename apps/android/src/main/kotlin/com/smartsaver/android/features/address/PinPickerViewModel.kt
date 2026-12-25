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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class PinPickerUiState(
    val selectedPin: DeliveryPin = IndianLocalities.defaultPin,
    val query: String = "",
    val sessionToken: String = UUID.randomUUID().toString(),
    val suggestions: List<PlaceSuggestion> = emptyList(),
    val isSearching: Boolean = false,
    val presets: List<DeliveryPin> = IndianLocalities.presets,
    val storeContexts: Map<PlatformId, StoreContext> = emptyMap(),
)

@OptIn(FlowPreview::class)
class PinPickerViewModel(
    private val placesClient: PlacesAutocompleteClient,
    private val connectors: Map<PlatformId, StoreConnector>,
    private val scope: CoroutineScope,
    initialPin: DeliveryPin = IndianLocalities.defaultPin,
    debounceMs: Long = DEFAULT_DEBOUNCE_MS,
) {
    private val _uiState = MutableStateFlow(PinPickerUiState(selectedPin = initialPin))
    val uiState: StateFlow<PinPickerUiState> = _uiState.asStateFlow()

    private val queryFlow = MutableStateFlow("")

    init {
        refreshStoreContexts(initialPin)
        scope.launch {
            queryFlow
                .debounce(debounceMs)
                .distinctUntilChanged()
                .collect { query ->
                    runAutocomplete(query)
                }
        }
    }

    fun onQueryChanged(query: String) {
        _uiState.update { state ->
            val token = if (query.isBlank()) UUID.randomUUID().toString() else state.sessionToken
            state.copy(query = query, sessionToken = token)
        }
        queryFlow.value = query
    }

    fun selectPin(pin: DeliveryPin) {
        _uiState.update {
            it.copy(
                selectedPin = pin,
                query = "",
                suggestions = emptyList(),
                isSearching = false,
                sessionToken = UUID.randomUUID().toString(),
            )
        }
        queryFlow.value = ""
        refreshStoreContexts(pin)
    }

    fun selectSuggestion(suggestion: PlaceSuggestion) {
        selectPin(suggestion.resolvedPin)
    }

    private suspend fun runAutocomplete(query: String) {
        if (query.isBlank()) {
            _uiState.update { it.copy(suggestions = emptyList(), isSearching = false) }
            return
        }
        _uiState.update { it.copy(isSearching = true) }
        val token = _uiState.value.sessionToken
        val results = runCatching { placesClient.autocomplete(query, token) }.getOrDefault(emptyList())
        _uiState.update { it.copy(suggestions = results, isSearching = false) }
    }

    private fun refreshStoreContexts(pin: DeliveryPin) {
        scope.launch {
            val contexts = buildMap {
                StoreCatalog.activeM1Platforms.forEach { platformId ->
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
                    put(platformId, ctx)
                }
            }
            _uiState.update { it.copy(storeContexts = contexts) }
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 400L
    }
}
