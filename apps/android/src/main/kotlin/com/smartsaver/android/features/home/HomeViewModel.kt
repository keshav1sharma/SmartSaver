package com.smartsaver.android.features.home

import com.smartsaver.android.data.DemoCatalogData
import com.smartsaver.android.data.DemoProductSeed
import com.smartsaver.android.features.search.rankAndDedupeCards
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.connectors.StoreOffer
import com.smartsaver.core.domain.SearchUseCase
import com.smartsaver.core.domain.UnifiedProductCard
import com.smartsaver.core.domain.UnifiedProductOffer
import com.smartsaver.core.model.MatchType
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderCartHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeFeedUiState(
    val selectedFilterId: String = "all",
    val isLoadingHomeDeals: Boolean = false,
    val isLiveData: Boolean = false,
    val homeDeals: List<UnifiedProductCard> = emptyList(),
    val homeError: String? = null,
    val recentSearchQuery: String? = null,
    val recentSearchCards: List<UnifiedProductCard> = emptyList(),
    // Category detail state
    val activeCategoryId: String? = null,
    val activeSubcategoryId: String = "all",
    val isLoadingCategory: Boolean = false,
    val categoryCards: List<UnifiedProductCard> = emptyList(),
    val categoryStoreErrors: Map<PlatformId, String> = emptyMap(),
)

private val HomeLiveQueryByFilter: Map<String, String> = mapOf(
    "all" to "milk",
    "steals" to "atta",
    "fresh" to "onion tomato",
    "dairy" to "amul milk",
    "staples" to "basmati rice",
    "snacks" to "maggi chips",
)

class HomeViewModel(
    private val searchUseCaseFactory: (demoMode: Boolean) -> SearchUseCase,
    private val pinProvider: () -> DeliveryPin,
    private val storeContextsProvider: () -> Map<PlatformId, StoreContext>,
    private val sessionGenerationsProvider: () -> Map<PlatformId, Long>,
    private val demoModeProvider: () -> Boolean,
    private val scope: CoroutineScope,
) {
    private val _uiState = MutableStateFlow(
        HomeFeedUiState(
            homeDeals = demoDealsForFilter("all"),
            isLiveData = !demoModeProvider(),
        ),
    )
    val uiState: StateFlow<HomeFeedUiState> = _uiState.asStateFlow()

    private val queryCache = mutableMapOf<String, List<UnifiedProductCard>>()
    private var homeLoadJob: Job? = null
    private var categoryLoadJob: Job? = null

    fun selectHomeFilter(filterId: String, forceRefresh: Boolean = false) {
        _uiState.update { it.copy(selectedFilterId = filterId) }
        loadHomeDeals(filterId = filterId, forceRefresh = forceRefresh)
    }

    fun refreshForContextChange() {
        val current = _uiState.value
        loadHomeDeals(filterId = current.selectedFilterId, forceRefresh = false)
        val activeCategoryId = current.activeCategoryId
        if (activeCategoryId != null) {
            val cat = CategoryCatalog.findById(activeCategoryId)
            val sub = cat.subcategories.firstOrNull { it.id == current.activeSubcategoryId }
                ?: cat.subcategories.first()
            loadCategoryItems(cat, sub, forceRefresh = false)
        }
    }

    fun recordRecentSearch(query: String, cards: List<UnifiedProductCard>) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || cards.isEmpty()) return
        _uiState.update {
            it.copy(
                recentSearchQuery = trimmed,
                recentSearchCards = cards.take(8),
            )
        }
    }

    fun openCategory(category: BrowseCategory, subcategoryId: String = "all") {
        val sub = category.subcategories.firstOrNull { it.id == subcategoryId }
            ?: category.subcategories.first()
        _uiState.update {
            it.copy(
                activeCategoryId = category.id,
                activeSubcategoryId = sub.id,
            )
        }
        loadCategoryItems(category, sub, forceRefresh = false)
    }

    fun selectSubcategory(subcategory: CategorySubItem, forceRefresh: Boolean = false) {
        val categoryId = _uiState.value.activeCategoryId ?: return
        val category = CategoryCatalog.findById(categoryId)
        _uiState.update { it.copy(activeSubcategoryId = subcategory.id) }
        loadCategoryItems(category, subcategory, forceRefresh = forceRefresh)
    }

    fun closeCategory() {
        categoryLoadJob?.cancel()
        _uiState.update {
            it.copy(
                activeCategoryId = null,
                isLoadingCategory = false,
            )
        }
    }

    private fun loadHomeDeals(filterId: String, forceRefresh: Boolean) {
        val isDemo = demoModeProvider()
        homeLoadJob?.cancel()

        if (isDemo) {
            _uiState.update {
                it.copy(
                    isLoadingHomeDeals = false,
                    isLiveData = false,
                    homeDeals = demoDealsForFilter(filterId),
                    homeError = null,
                )
            }
            return
        }

        val query = HomeLiveQueryByFilter[filterId] ?: "milk"
        val pin = pinProvider()
        val cacheKey = "live:${pin.pincode}:home:$query"
        if (!forceRefresh) {
            queryCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { cached ->
                _uiState.update {
                    it.copy(
                        isLoadingHomeDeals = false,
                        isLiveData = true,
                        homeDeals = cached,
                        homeError = null,
                    )
                }
                return
            }
        }

        homeLoadJob = scope.launch {
            _uiState.update {
                it.copy(
                    isLoadingHomeDeals = true,
                    isLiveData = true,
                    homeError = null,
                )
            }

            val storeContexts = storeContextsProvider()
            val useCase = searchUseCaseFactory(false)
            useCase.search(
                query = query,
                pin = pin,
                storeContexts = storeContexts,
                sessionGenerations = sessionGenerationsProvider(),
            ).collect { searchState ->
                if (!searchState.isComplete) return@collect

                val ranked = rankAndDedupeCards(searchState.clusters, query, storeContexts)
                    .sortedByDescending { card -> bestSavingsPaise(card) }
                    .take(12)

                if (ranked.isNotEmpty()) {
                    queryCache[cacheKey] = ranked
                }

                _uiState.update {
                    it.copy(
                        isLoadingHomeDeals = false,
                        isLiveData = true,
                        homeDeals = ranked,
                        homeError = if (ranked.isEmpty()) {
                            searchState.storeErrors.values.firstOrNull()
                                ?: "Live stores returned no items for \"$query\" right now."
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    private fun loadCategoryItems(
        category: BrowseCategory,
        subcategory: CategorySubItem,
        forceRefresh: Boolean,
    ) {
        val isDemo = demoModeProvider()
        categoryLoadJob?.cancel()

        if (isDemo) {
            val demoCards = demoDealsForCategory(category.id, subcategory.query)
            _uiState.update {
                it.copy(
                    isLoadingCategory = false,
                    categoryCards = demoCards,
                    categoryStoreErrors = emptyMap(),
                )
            }
            return
        }

        val pin = pinProvider()
        val cacheKey = "live:${pin.pincode}:cat:${category.id}:${subcategory.id}"
        if (!forceRefresh) {
            queryCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { cached ->
                _uiState.update {
                    it.copy(
                        isLoadingCategory = false,
                        categoryCards = cached,
                        categoryStoreErrors = emptyMap(),
                    )
                }
                return
            }
        }

        categoryLoadJob = scope.launch {
            _uiState.update {
                it.copy(
                    isLoadingCategory = true,
                    categoryCards = emptyList(),
                    categoryStoreErrors = emptyMap(),
                )
            }

            val storeContexts = storeContextsProvider()
            val useCase = searchUseCaseFactory(false)
            useCase.search(
                query = subcategory.query,
                pin = pin,
                storeContexts = storeContexts,
                sessionGenerations = sessionGenerationsProvider(),
            ).collect { searchState ->
                if (!searchState.isComplete) return@collect

                val ranked = rankAndDedupeCards(searchState.clusters, subcategory.query, storeContexts)
                if (ranked.isNotEmpty()) {
                    queryCache[cacheKey] = ranked
                }

                _uiState.update {
                    it.copy(
                        isLoadingCategory = false,
                        categoryCards = ranked,
                        categoryStoreErrors = searchState.storeErrors,
                    )
                }
            }
        }
    }

    private fun bestSavingsPaise(card: UnifiedProductCard): Long {
        val inStock = card.offers.map { it.offer }.filter { it.inStock }
        if (inStock.isEmpty()) return 0L
        val minPrice = inStock.minOf { it.pricePaise }
        val maxPrice = inStock.maxOf { it.pricePaise }
        val maxMrp = inStock.maxOf { it.mrpPaise }
        return maxOf(maxPrice - minPrice, maxMrp - minPrice).coerceAtLeast(0L)
    }

    private fun demoDealsForFilter(filterId: String): List<UnifiedProductCard> {
        val all = DemoCatalogData.products.map { it to it.toUnifiedCard() }
        val filtered = when (filterId) {
            "all" -> all
            "steals" -> all.sortedByDescending { (seed, _) ->
                val min = seed.pricesByStore.values.minOrNull() ?: seed.mrpPaise
                seed.mrpPaise - min
            }
            "fresh" -> all.filter { (s, _) -> s.keywords.any { it in setOf("onion", "vegetable", "fresh") } }.ifEmpty { all }
            "dairy" -> all.filter { (s, _) -> s.keywords.any { it in setOf("milk", "dairy", "butter", "eggs") } }.ifEmpty { all }
            "staples" -> all.filter { (s, _) -> s.keywords.any { it in setOf("atta", "rice", "oil", "salt", "staples") } }.ifEmpty { all }
            "snacks" -> all.filter { (s, _) -> s.keywords.any { it in setOf("snacks", "maggi", "tea", "beverage") } }.ifEmpty { all }
            else -> all
        }
        return filtered
            .sortedByDescending { (seed, _) ->
                val min = seed.pricesByStore.values.minOrNull() ?: seed.mrpPaise
                (seed.mrpPaise - min).coerceAtLeast(0L)
            }
            .map { it.second }
    }

    private fun demoDealsForCategory(categoryId: String, query: String): List<UnifiedProductCard> {
        val tokens = query.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }
        val all = DemoCatalogData.products
        val byQuery = all.filter { seed ->
            val hay = (seed.title + " " + seed.brand + " " + seed.keywords.joinToString(" ")).lowercase()
            tokens.any { hay.contains(it) }
        }
        if (byQuery.isNotEmpty()) return byQuery.map { it.toUnifiedCard() }
        val byCategory = when (categoryId) {
            "produce" -> all.filter { it.keywords.any { k -> k in setOf("onion", "vegetable", "fresh") } }
            "dairy" -> all.filter { it.keywords.any { k -> k in setOf("milk", "dairy", "butter", "eggs") } }
            "staples" -> all.filter { it.keywords.any { k -> k in setOf("atta", "rice", "salt", "staples") } }
            "oil_masala" -> all.filter { it.keywords.any { k -> k in setOf("oil", "salt", "staples") } }
            "snacks", "bakery" -> all.filter { it.keywords.any { k -> k in setOf("snacks", "maggi") } }
            "beverages" -> all.filter { it.keywords.any { k -> k in setOf("tea", "beverage", "milk") } }
            else -> all
        }
        return (byCategory.ifEmpty { all }).map { it.toUnifiedCard() }
    }

    private fun DemoProductSeed.toUnifiedCard(): UnifiedProductCard {
        val offers = pricesByStore.entries.map { (platformId, price) ->
            UnifiedProductOffer(
                offer = StoreOffer(
                    platformId = platformId,
                    catalogId = "${platformId.wireName}:$canonicalId",
                    title = title,
                    brand = brand,
                    packText = packOverrides[platformId] ?: packText,
                    pricePaise = price,
                    mrpPaise = mrpPaise,
                    inStock = platformId !in outOfStockStores,
                    cartHandle = ProviderCartHandle.Simple(productId = canonicalId),
                ),
                matchType = if (platformId in packOverrides) MatchType.PACK_VARIANCE else MatchType.EXACT,
            )
        }
        return UnifiedProductCard(
            canonicalSkuId = canonicalId,
            displayTitle = title,
            packSummary = packText,
            offers = offers,
            hasPackVariance = packOverrides.isNotEmpty(),
        )
    }
}
