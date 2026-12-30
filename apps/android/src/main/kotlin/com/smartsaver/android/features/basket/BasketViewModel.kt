package com.smartsaver.android.features.basket

import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.core.connectors.AccountPreferences
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.StoreConnector
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.connectors.StoreProductDetails
import com.smartsaver.core.domain.BasketComparisonUseCase
import com.smartsaver.core.domain.BasketItemSpec
import com.smartsaver.core.domain.SplitCartOptimizer
import com.smartsaver.core.domain.UnifiedProductCard
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.QuoteStatus
import com.smartsaver.core.model.SplitCartPlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BasketUiState(
    val items: List<BasketItemSpec> = emptyList(),
    val rankedQuotes: List<CartQuote> = emptyList(),
    val splitCartPlan: SplitCartPlan? = null,
    val failedStores: Map<PlatformId, String> = emptyMap(),
    val isComparing: Boolean = false,
    val expandedQuoteStore: PlatformId? = null,
    val checkoutQuote: CartQuote? = null,
    val selectedItemCatalogId: String? = null,
    val selectedCard: UnifiedProductCard? = null,
    val selectedItemPlatformId: PlatformId? = null,
    val selectedItemDetails: StoreProductDetails? = null,
    val isLoadingItemDetails: Boolean = false,
    val statusBanner: String? = null,
) {
    val totalItemCount: Int
        get() = items.sumOf(BasketItemSpec::quantity)

    /** Quotes for stores that actually have at least one basket item available. */
    val availableQuotes: List<CartQuote>
        get() = rankedQuotes.filter { it.status != QuoteStatus.UNAVAILABLE && it.lineItems.isNotEmpty() }

    val bestQuote: CartQuote?
        get() = availableQuotes.firstOrNull()

    val selectedItem: BasketItemSpec?
        get() = selectedItemCatalogId?.let { id -> items.firstOrNull { it.catalogId == id } }
}

class BasketViewModel(
    private val comparisonUseCaseFactory: (demoMode: Boolean) -> BasketComparisonUseCase,
    private val pinProvider: () -> DeliveryPin,
    private val storeContextsProvider: () -> Map<PlatformId, StoreContext>,
    private val accountPreferencesProvider: () -> Map<PlatformId, AccountPreferences>,
    private val demoModeProvider: () -> Boolean,
    private val scope: CoroutineScope,
    private val splitCartOptimizer: SplitCartOptimizer? = null,
    private val connectorsProvider: () -> Map<PlatformId, StoreConnector> = { emptyMap() },
) {
    private val _uiState = MutableStateFlow(BasketUiState())
    val uiState: StateFlow<BasketUiState> = _uiState.asStateFlow()

    private var compareJob: Job? = null
    private var detailJob: Job? = null
    private val productDetailsCache = mutableMapOf<Pair<String, PlatformId>, StoreProductDetails>()

    fun itemKey(card: UnifiedProductCard): String {
        card.canonicalSkuId?.takeIf { it.isNotBlank() }?.let { return it }
        val primaryOffer = card.offers
            .sortedWith(compareBy({ it.offer.platformId.wireName }, { it.offer.catalogId }))
            .firstOrNull()
            ?.offer
        return buildString {
            append(card.displayTitle.trim().lowercase())
            append("|")
            append(card.packSummary.trim().lowercase())
            if (primaryOffer != null) {
                append("|")
                append(primaryOffer.platformId.wireName)
                append(":")
                append(primaryOffer.catalogId)
            }
        }
    }

    fun quantityFor(card: UnifiedProductCard): Int {
        val key = itemKey(card)
        return _uiState.value.items.firstOrNull { it.catalogId == key }?.quantity ?: 0
    }

    fun addProduct(card: UnifiedProductCard) {
        val key = itemKey(card)
        val primaryOffer = card.offers.minByOrNull { if (it.offer.inStock) it.offer.pricePaise else Long.MAX_VALUE }?.offer
            ?: return
        val knownOffers = card.offers.associate { it.offer.platformId to it.offer }
        val knownHandles = card.offers.associate { it.offer.platformId to it.offer.cartHandle }

        _uiState.update { state ->
            val existing = state.items.firstOrNull { it.catalogId == key }
            val updatedItems = if (existing != null) {
                state.items.map {
                    if (it.catalogId == key) it.copy(quantity = it.quantity + 1) else it
                }
            } else {
                state.items + BasketItemSpec(
                    catalogId = key,
                    sourcePlatformId = primaryOffer.platformId,
                    title = card.displayTitle,
                    packText = card.packSummary,
                    quantity = 1,
                    unitPricePaise = primaryOffer.pricePaise,
                    mrpPaise = primaryOffer.mrpPaise,
                    knownHandlesByPlatform = knownHandles,
                    knownOffersByPlatform = knownOffers,
                )
            }
            state.copy(items = updatedItems, statusBanner = null)
        }
        refreshComparison()
    }

    fun incrementItem(catalogId: String) {
        _uiState.update { state ->
            state.copy(
                items = state.items.map {
                    if (it.catalogId == catalogId) it.copy(quantity = it.quantity + 1) else it
                },
                statusBanner = null,
            )
        }
        refreshComparison()
    }

    fun decrementItem(catalogId: String) {
        _uiState.update { state ->
            val updated = state.items.mapNotNull { item ->
                if (item.catalogId == catalogId) {
                    val nextQty = item.quantity - 1
                    if (nextQty > 0) item.copy(quantity = nextQty) else null
                } else {
                    item
                }
            }
            val keepDetailOpen = state.selectedCard != null || state.selectedItemCatalogId?.let { selected ->
                updated.any { it.catalogId == selected }
            } == true
            state.copy(
                items = updated,
                rankedQuotes = if (updated.isEmpty()) emptyList() else state.rankedQuotes,
                splitCartPlan = if (updated.size < 2) null else state.splitCartPlan,
                selectedItemCatalogId = if (keepDetailOpen) state.selectedItemCatalogId else null,
                selectedItemPlatformId = if (keepDetailOpen) state.selectedItemPlatformId else null,
                selectedItemDetails = if (keepDetailOpen) state.selectedItemDetails else null,
                isLoadingItemDetails = if (keepDetailOpen) state.isLoadingItemDetails else false,
                statusBanner = null,
            )
        }
        refreshComparison()
    }

    fun toggleQuoteExpanded(platformId: PlatformId) {
        _uiState.update { state ->
            val next = if (state.expandedQuoteStore == platformId) null else platformId
            state.copy(expandedQuoteStore = next)
        }
    }

    fun openCheckoutSheet(quote: CartQuote) {
        _uiState.update { it.copy(checkoutQuote = quote) }
    }

    fun dismissCheckoutSheet() {
        _uiState.update { it.copy(checkoutQuote = null) }
    }

    fun openItemDetail(catalogId: String, initialPlatformId: PlatformId? = null) {
        val item = _uiState.value.items.firstOrNull { it.catalogId == catalogId } ?: return
        val availablePlatforms = buildList {
            item.knownOffersByPlatform.keys.forEach(::add)
            _uiState.value.availableQuotes.forEach { quote ->
                val knownOffer = item.knownOffersByPlatform[quote.platformId]
                val matches = quote.lineItems.any { line ->
                    (knownOffer != null && line.catalogId == knownOffer.catalogId) ||
                        (line.canonicalSkuId != null && line.canonicalSkuId == item.catalogId) ||
                        line.catalogId == item.catalogId
                }
                if (matches) add(quote.platformId)
            }
        }.distinct()
        val chosenPlatform = initialPlatformId?.takeIf { it in availablePlatforms }
            ?: item.sourcePlatformId.takeIf { it in availablePlatforms }
            ?: availablePlatforms.firstOrNull()
            ?: item.sourcePlatformId

        loadItemDetailsForPlatform(item, chosenPlatform)
    }

    fun openCardDetail(card: UnifiedProductCard, initialPlatformId: PlatformId? = null) {
        val availablePlatforms = card.offers.map { it.offer.platformId }.distinct()
        val cheapestPlatform = card.offers
            .filter { it.offer.inStock }
            .minByOrNull { it.offer.pricePaise }
            ?.offer
            ?.platformId
        val chosenPlatform = initialPlatformId?.takeIf { it in availablePlatforms }
            ?: cheapestPlatform
            ?: availablePlatforms.firstOrNull()
            ?: return

        loadCardDetailsForPlatform(card, chosenPlatform)
    }

    fun selectItemDetailPlatform(platformId: PlatformId) {
        if (_uiState.value.selectedItemPlatformId == platformId) return
        _uiState.value.selectedItem?.let { item ->
            loadItemDetailsForPlatform(item, platformId)
            return
        }
        _uiState.value.selectedCard?.let { card ->
            loadCardDetailsForPlatform(card, platformId)
        }
    }

    private fun loadItemDetailsForPlatform(item: BasketItemSpec, platformId: PlatformId) {
        val offer = item.knownOffersByPlatform[platformId]
        val quoteLine = _uiState.value.availableQuotes
            .firstOrNull { it.platformId == platformId }
            ?.lineItems
            ?.firstOrNull { line ->
                (offer != null && line.catalogId == offer.catalogId) ||
                    (line.canonicalSkuId != null && line.canonicalSkuId == item.catalogId) ||
                    line.catalogId == item.catalogId
            }
        loadDetailsForTarget(
            cacheScopeKey = item.catalogId,
            selectedItemCatalogId = item.catalogId,
            selectedCard = null,
            platformId = platformId,
            targetCatalogId = offer?.catalogId ?: quoteLine?.catalogId,
            targetHandle = offer?.cartHandle ?: item.knownHandlesByPlatform[platformId],
        )
    }

    private fun loadCardDetailsForPlatform(card: UnifiedProductCard, platformId: PlatformId) {
        val cacheScopeKey = itemKey(card)
        val offer = card.offers.firstOrNull { it.offer.platformId == platformId }?.offer
        loadDetailsForTarget(
            cacheScopeKey = cacheScopeKey,
            selectedItemCatalogId = null,
            selectedCard = card,
            platformId = platformId,
            targetCatalogId = offer?.catalogId,
            targetHandle = offer?.cartHandle,
        )
    }

    private fun loadDetailsForTarget(
        cacheScopeKey: String,
        selectedItemCatalogId: String?,
        selectedCard: UnifiedProductCard?,
        platformId: PlatformId,
        targetCatalogId: String?,
        targetHandle: com.smartsaver.core.model.ProviderCartHandle?,
    ) {
        val cacheKey = cacheScopeKey to platformId
        val cached = productDetailsCache[cacheKey]
        detailJob?.cancel()
        _uiState.update {
            it.copy(
                selectedItemCatalogId = selectedItemCatalogId,
                selectedCard = selectedCard,
                selectedItemPlatformId = platformId,
                selectedItemDetails = cached,
                isLoadingItemDetails = cached == null,
            )
        }
        if (cached != null) return

        val connector = connectorsProvider()[platformId]
        val context = storeContextsProvider()[platformId]
        if (targetCatalogId == null || targetHandle == null || connector == null || context == null) {
            _uiState.update { it.copy(isLoadingItemDetails = false) }
            return
        }

        detailJob = scope.launch {
            val fetched = runCatching {
                connector.fetchProductDetails(
                    catalogId = targetCatalogId,
                    cartHandle = targetHandle,
                    context = context,
                    pin = pinProvider(),
                )
            }.getOrNull()
            if (fetched != null) {
                productDetailsCache[cacheKey] = fetched
            }
            _uiState.update { state ->
                val sameTarget = if (selectedItemCatalogId != null) {
                    state.selectedItemCatalogId == selectedItemCatalogId
                } else {
                    state.selectedCard != null && itemKey(state.selectedCard) == cacheScopeKey
                }
                if (sameTarget && state.selectedItemPlatformId == platformId) {
                    state.copy(
                        selectedItemDetails = fetched,
                        isLoadingItemDetails = false,
                    )
                } else {
                    state
                }
            }
        }
    }

    fun dismissItemDetail() {
        detailJob?.cancel()
        _uiState.update {
            it.copy(
                selectedItemCatalogId = null,
                selectedCard = null,
                selectedItemPlatformId = null,
                selectedItemDetails = null,
                isLoadingItemDetails = false,
            )
        }
    }

    fun markOrderedAndClear() {
        compareJob?.cancel()
        detailJob?.cancel()
        _uiState.update {
            BasketUiState(statusBanner = "Order marked complete — basket cleared.")
        }
    }

    fun clearBasket() {
        compareJob?.cancel()
        detailJob?.cancel()
        _uiState.update {
            BasketUiState(statusBanner = "Basket cleared.")
        }
    }

    fun refreshComparison() {
        val currentItems = _uiState.value.items
        if (currentItems.isEmpty()) {
            _uiState.update {
                it.copy(
                    rankedQuotes = emptyList(),
                    splitCartPlan = null,
                    failedStores = emptyMap(),
                    isComparing = false,
                )
            }
            return
        }

        compareJob?.cancel()
        compareJob = scope.launch {
            _uiState.update { it.copy(isComparing = true) }
            val contexts = storeContextsProvider()
            val accounts = accountPreferencesProvider()
            val pin = pinProvider()
            val result = comparisonUseCaseFactory(demoModeProvider()).compare(
                items = currentItems,
                pin = pin,
                storeContexts = contexts,
                accountPreferences = accounts,
            )
            val splitPlan = splitCartOptimizer?.optimize(
                items = currentItems,
                candidatePlatforms = StoreCatalog.activeM1Platforms,
                singleStoreQuotes = result.rankedQuotes.associateBy { it.platformId },
                storeContexts = contexts,
                accountPreferences = accounts,
                pin = pin,
            )
            _uiState.update {
                it.copy(
                    rankedQuotes = result.rankedQuotes,
                    splitCartPlan = splitPlan,
                    failedStores = result.timedOutOrFailedPlatforms,
                    isComparing = false,
                )
            }
        }
    }
}
