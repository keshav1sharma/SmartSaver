package com.smartsaver.android.features.basket

import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.core.connectors.AccountPreferences
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.domain.BasketComparisonUseCase
import com.smartsaver.core.domain.BasketItemSpec
import com.smartsaver.core.domain.SplitCartOptimizer
import com.smartsaver.core.domain.UnifiedProductCard
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.PlatformId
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
    val statusBanner: String? = null,
) {
    val totalItemCount: Int
        get() = items.sumOf(BasketItemSpec::quantity)

    val bestQuote: CartQuote?
        get() = rankedQuotes.firstOrNull()
}

class BasketViewModel(
    private val comparisonUseCaseFactory: (demoMode: Boolean) -> BasketComparisonUseCase,
    private val pinProvider: () -> DeliveryPin,
    private val storeContextsProvider: () -> Map<PlatformId, StoreContext>,
    private val accountPreferencesProvider: () -> Map<PlatformId, AccountPreferences>,
    private val demoModeProvider: () -> Boolean,
    private val scope: CoroutineScope,
    private val splitCartOptimizer: SplitCartOptimizer? = null,
) {
    private val _uiState = MutableStateFlow(BasketUiState())
    val uiState: StateFlow<BasketUiState> = _uiState.asStateFlow()

    private var compareJob: Job? = null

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
            state.copy(
                items = updated,
                rankedQuotes = if (updated.isEmpty()) emptyList() else state.rankedQuotes,
                splitCartPlan = if (updated.size < 2) null else state.splitCartPlan,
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

    fun markOrderedAndClear() {
        compareJob?.cancel()
        _uiState.update {
            BasketUiState(statusBanner = "Order marked complete — basket cleared.")
        }
    }

    fun clearBasket() {
        compareJob?.cancel()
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
