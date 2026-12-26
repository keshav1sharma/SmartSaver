package com.smartsaver.android.features.search

import com.smartsaver.android.data.DemoCatalogData
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.domain.MatchFreshness
import com.smartsaver.core.domain.SearchUseCase
import com.smartsaver.core.domain.UnifiedProductCard
import com.smartsaver.core.model.PlatformId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val isLoading: Boolean = false,
    val demoMode: Boolean = true,
    val pendingStores: Set<PlatformId> = emptySet(),
    val completedStores: Set<PlatformId> = emptySet(),
    val storeErrors: Map<PlatformId, String> = emptyMap(),
    val cards: List<UnifiedProductCard> = emptyList(),
    val cardIds: List<String> = emptyList(),
    val matchFreshness: MatchFreshness = MatchFreshness.UNMERGED_LOCAL,
    val quickChips: List<String> = DemoCatalogData.quickSearchChips,
    val hasSearched: Boolean = false,
)

class SearchViewModel(
    private val searchUseCaseFactory: (demoMode: Boolean) -> SearchUseCase,
    private val pinProvider: () -> DeliveryPin,
    private val storeContextsProvider: () -> Map<PlatformId, StoreContext>,
    private val sessionGenerationsProvider: () -> Map<PlatformId, Long>,
    private val scope: CoroutineScope,
    initialDemoMode: Boolean = true,
) {
    private val _uiState = MutableStateFlow(SearchUiState(demoMode = initialDemoMode))
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var activeSearchJob: Job? = null

    fun onQueryChanged(query: String) {
        _uiState.update { it.copy(query = query) }
    }

    fun toggleDemoMode() {
        val next = !_uiState.value.demoMode
        _uiState.update { it.copy(demoMode = next) }
        if (_uiState.value.query.isNotBlank() || _uiState.value.hasSearched) {
            submitSearch(_uiState.value.query)
        }
    }

    fun selectQuickChip(chip: String) {
        _uiState.update { it.copy(query = chip) }
        submitSearch(chip)
    }

    fun submitSearch(rawQuery: String = _uiState.value.query) {
        val query = rawQuery.trim()
        activeSearchJob?.cancel()
        activeSearchJob = scope.launch {
            _uiState.update {
                it.copy(
                    query = query,
                    isLoading = true,
                    hasSearched = true,
                    storeErrors = emptyMap(),
                    completedStores = emptySet(),
                )
            }

            val useCase = searchUseCaseFactory(_uiState.value.demoMode)
            useCase.search(
                query = query,
                pin = pinProvider(),
                storeContexts = storeContextsProvider(),
                sessionGenerations = sessionGenerationsProvider(),
            ).collect { searchState ->
                val sortedCards = searchState.clusters.map { card ->
                    card.copy(
                        offers = card.offers.sortedWith(
                            compareBy({ !it.offer.inStock }, { it.offer.pricePaise }),
                        ),
                    )
                }
                val cardIds = buildUniqueCardIds(sortedCards)
                _uiState.update {
                    it.copy(
                        isLoading = !searchState.isComplete,
                        pendingStores = searchState.pendingStores,
                        completedStores = searchState.completedStores,
                        storeErrors = searchState.storeErrors,
                        cards = sortedCards,
                        cardIds = cardIds,
                        matchFreshness = searchState.matchFreshness,
                    )
                }
            }
        }
    }
}

private fun buildUniqueCardIds(cards: List<UnifiedProductCard>): List<String> {
    val seenCounts = mutableMapOf<String, Int>()
    return cards.map { card ->
        val offerIds = card.offers
            .map { "${it.offer.platformId.wireName}:${it.offer.catalogId}" }
            .sorted()
            .joinToString(",")
        val baseKey = card.canonicalSkuId?.takeIf { it.isNotBlank() }
            ?: listOf(card.displayTitle, card.packSummary, offerIds)
                .filter { it.isNotBlank() }
                .joinToString("|")
        val count = seenCounts.getOrDefault(baseKey, 0)
        seenCounts[baseKey] = count + 1
        if (count == 0) baseKey else "$baseKey#$count"
    }
}
