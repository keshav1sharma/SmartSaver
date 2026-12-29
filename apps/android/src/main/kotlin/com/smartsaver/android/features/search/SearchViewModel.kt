package com.smartsaver.android.features.search

import com.smartsaver.android.data.DemoCatalogData
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.domain.MatchFreshness
import com.smartsaver.core.domain.SearchUseCase
import com.smartsaver.core.domain.UnifiedProductCard
import com.smartsaver.core.domain.UnifiedProductOffer
import com.smartsaver.core.model.MatchType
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
    val rawCards: List<UnifiedProductCard> = emptyList(),
    val filters: SearchFilterState = SearchFilterState(),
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

    fun toggleProviderFilter(platformId: PlatformId) {
        _uiState.update { state ->
            val nextProviders = if (platformId in state.filters.selectedProviders) {
                state.filters.selectedProviders - platformId
            } else {
                state.filters.selectedProviders + platformId
            }
            state.withFilters(state.filters.copy(selectedProviders = nextProviders))
        }
    }

    fun togglePriceBracket(bracket: PriceBracket) {
        _uiState.update { state ->
            val nextBrackets = if (bracket in state.filters.selectedPriceBrackets) {
                state.filters.selectedPriceBrackets - bracket
            } else {
                state.filters.selectedPriceBrackets + bracket
            }
            state.withFilters(state.filters.copy(selectedPriceBrackets = nextBrackets))
        }
    }

    fun setSortOption(option: SearchSortOption) {
        _uiState.update { state ->
            state.withFilters(state.filters.copy(sortOption = option))
        }
    }

    fun applyFilters(filters: SearchFilterState) {
        _uiState.update { state -> state.withFilters(filters) }
    }

    fun resetFilters() {
        _uiState.update { state -> state.withFilters(SearchFilterState()) }
    }

    private fun SearchUiState.withFilters(nextFilters: SearchFilterState): SearchUiState {
        val visibleCards = applySearchFiltersAndSort(rawCards, nextFilters)
        return copy(
            filters = nextFilters,
            cards = visibleCards,
            cardIds = buildUniqueCardIds(visibleCards),
        )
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
                    rawCards = emptyList(),
                    cards = emptyList(),
                    cardIds = emptyList(),
                )
            }

            val storeContexts = storeContextsProvider()
            val useCase = searchUseCaseFactory(_uiState.value.demoMode)
            useCase.search(
                query = query,
                pin = pinProvider(),
                storeContexts = storeContexts,
                sessionGenerations = sessionGenerationsProvider(),
            ).collect { searchState ->
                if (!searchState.isComplete) {
                    _uiState.update {
                        it.copy(
                            isLoading = true,
                            pendingStores = searchState.pendingStores,
                            completedStores = searchState.completedStores,
                            storeErrors = searchState.storeErrors,
                        )
                    }
                    return@collect
                }

                val rankedCards = rankAndDedupeCards(searchState.clusters, query, storeContexts)
                _uiState.update { state ->
                    val visibleCards = applySearchFiltersAndSort(rankedCards, state.filters)
                    state.copy(
                        isLoading = false,
                        pendingStores = emptySet(),
                        completedStores = searchState.completedStores,
                        storeErrors = searchState.storeErrors,
                        rawCards = rankedCards,
                        cards = visibleCards,
                        cardIds = buildUniqueCardIds(visibleCards),
                        matchFreshness = searchState.matchFreshness,
                    )
                }
            }
        }
    }
}

enum class OfferHighlightBadge(val label: String) {
    LOWEST("Lowest"),
    FASTEST("Fastest"),
}

internal fun resolveOfferEtaMinutes(
    platformId: PlatformId,
    storeContexts: Map<PlatformId, StoreContext>,
): Int = storeContexts[platformId]?.etaMinutes
    ?: StoreCatalog.metadata(platformId).defaultEtaMinutes

internal fun sortCardOffers(
    offers: List<UnifiedProductOffer>,
    storeContexts: Map<PlatformId, StoreContext> = emptyMap(),
): List<UnifiedProductOffer> = offers.sortedWith(
    compareBy<UnifiedProductOffer>(
        { !it.offer.inStock },
        { it.offer.pricePaise },
        { resolveOfferEtaMinutes(it.offer.platformId, storeContexts) },
        { it.offer.platformId.wireName },
    ),
)

internal fun resolveCardOfferBadges(
    offers: List<UnifiedProductOffer>,
    storeContexts: Map<PlatformId, StoreContext> = emptyMap(),
): Map<PlatformId, OfferHighlightBadge> {
    val sortedInStock = sortCardOffers(offers, storeContexts).filter { it.offer.inStock }
    if (sortedInStock.size <= 1) return emptyMap()

    val minPrice = sortedInStock.first().offer.pricePaise
    val maxPrice = sortedInStock.last().offer.pricePaise
    return if (minPrice == maxPrice) {
        mapOf(sortedInStock.first().offer.platformId to OfferHighlightBadge.FASTEST)
    } else {
        sortedInStock
            .filter { it.offer.pricePaise == minPrice }
            .associate { it.offer.platformId to OfferHighlightBadge.LOWEST }
    }
}

internal fun rankAndDedupeCards(
    cards: List<UnifiedProductCard>,
    query: String,
    storeContexts: Map<PlatformId, StoreContext> = emptyMap(),
): List<UnifiedProductCard> {
    val queryTokens = query
        .lowercase()
        .split(Regex("\\s+"))
        .map { it.trim() }
        .filter { it.length >= 2 }

    val deduped = cards.mapNotNull { card ->
        val bestByStore = sortCardOffers(
            offers = card.offers
                .groupBy { it.offer.platformId }
                .values
                .map { storeOffers ->
                    storeOffers.minWith(
                        compareBy<UnifiedProductOffer>(
                            { !it.offer.inStock },
                            { it.matchType != MatchType.EXACT },
                            { it.offer.pricePaise },
                        ),
                    )
                },
            storeContexts = storeContexts,
        )
        if (bestByStore.isEmpty()) {
            null
        } else {
            card.copy(
                offers = bestByStore,
                hasPackVariance = bestByStore.any { it.matchType == MatchType.PACK_VARIANCE },
            )
        }
    }

    return deduped.sortedWith(
        compareBy<UnifiedProductCard>(
            { -it.offers.size },
            { it.offers.none { offer -> offer.offer.inStock } },
            { card ->
                val titleLower = card.displayTitle.lowercase()
                val matches = queryTokens.count { token -> titleLower.contains(token) }
                -matches
            },
            { card ->
                card.offers.firstOrNull { it.offer.inStock }?.offer?.pricePaise ?: Long.MAX_VALUE
            },
        ),
    )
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
