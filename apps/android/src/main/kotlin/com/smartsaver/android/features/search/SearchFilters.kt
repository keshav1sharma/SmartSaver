package com.smartsaver.android.features.search

import com.smartsaver.android.data.PricingFormatter
import com.smartsaver.core.domain.UnifiedProductCard
import com.smartsaver.core.model.MatchType
import com.smartsaver.core.model.PlatformId

enum class SearchSortOption(val label: String) {
    RELEVANCE("Relevance"),
    PRICE_LOW_TO_HIGH("Price: Low"),
    PRICE_HIGH_TO_LOW("Price: High"),
    BRAND_AZ("Brand: A–Z"),
    QUANTITY_LOW_TO_HIGH("Qty: Low"),
    QUANTITY_HIGH_TO_LOW("Qty: High"),
}

enum class PriceBracket(
    val label: String,
    val minPaise: Long,
    val maxPaise: Long?,
) {
    UNDER_50("Under ₹50", 0L, 4_999L),
    FROM_50_TO_150("₹50–₹150", 5_000L, 14_999L),
    FROM_150_TO_300("₹150–₹300", 15_000L, 29_999L),
    FROM_300_TO_500("₹300–₹500", 30_000L, 49_999L),
    ABOVE_500("₹500+", 50_000L, null),
    ;

    fun matches(pricePaise: Long): Boolean =
        pricePaise >= minPaise && (maxPaise == null || pricePaise <= maxPaise)
}

data class SearchFilterState(
    val selectedProviders: Set<PlatformId> = emptySet(),
    val selectedPriceBrackets: Set<PriceBracket> = emptySet(),
    val sortOption: SearchSortOption = SearchSortOption.RELEVANCE,
) {
    val activeFilterCount: Int
        get() = selectedProviders.size + selectedPriceBrackets.size

    val hasFilters: Boolean
        get() = selectedProviders.isNotEmpty() || selectedPriceBrackets.isNotEmpty()

    val isDefault: Boolean
        get() = !hasFilters && sortOption == SearchSortOption.RELEVANCE
}

internal fun resolveCardBrand(card: UnifiedProductCard): String? =
    card.offers.firstNotNullOfOrNull { it.offer.brand?.trim()?.takeIf(String::isNotEmpty) }

internal fun resolveCardQuantity(card: UnifiedProductCard): PricingFormatter.NormalizedPack? =
    PricingFormatter.parseNormalizedPack(card.packSummary)
        ?: card.offers.firstNotNullOfOrNull { PricingFormatter.parseNormalizedPack(it.offer.packText) }

private fun unitGroupRank(unit: String): Int = when (unit) {
    "g" -> 0
    "ml" -> 1
    "pc" -> 2
    else -> 3
}

private fun bestInStockPricePaise(card: UnifiedProductCard): Long? =
    card.offers.firstOrNull { it.offer.inStock }?.offer?.pricePaise

internal fun applySearchFiltersAndSort(
    cards: List<UnifiedProductCard>,
    filters: SearchFilterState,
): List<UnifiedProductCard> {
    val filtered = cards.mapNotNull { card ->
        val providerFilteredOffers = if (filters.selectedProviders.isEmpty()) {
            card.offers
        } else {
            card.offers.filter { it.offer.platformId in filters.selectedProviders }
        }
        if (providerFilteredOffers.isEmpty()) return@mapNotNull null

        val updatedCard = if (filters.selectedProviders.isEmpty()) {
            card
        } else {
            card.copy(
                offers = providerFilteredOffers,
                hasPackVariance = providerFilteredOffers.size > 1 &&
                    providerFilteredOffers.any { it.matchType == MatchType.PACK_VARIANCE },
            )
        }

        if (filters.selectedPriceBrackets.isNotEmpty()) {
            val price = bestInStockPricePaise(updatedCard) ?: return@mapNotNull null
            if (filters.selectedPriceBrackets.none { it.matches(price) }) return@mapNotNull null
        }

        updatedCard
    }

    return when (filters.sortOption) {
        SearchSortOption.RELEVANCE -> filtered
        SearchSortOption.PRICE_LOW_TO_HIGH -> filtered.sortedWith(
            compareBy<UnifiedProductCard>(
                { bestInStockPricePaise(it) == null },
                { bestInStockPricePaise(it) ?: Long.MAX_VALUE },
                { it.displayTitle.lowercase() },
            ),
        )
        SearchSortOption.PRICE_HIGH_TO_LOW -> filtered.sortedWith(
            compareBy<UnifiedProductCard>(
                { bestInStockPricePaise(it) == null },
                { -(bestInStockPricePaise(it) ?: Long.MIN_VALUE) },
                { it.displayTitle.lowercase() },
            ),
        )
        SearchSortOption.BRAND_AZ -> filtered.sortedWith(
            compareBy<UnifiedProductCard, String?>(nullsLast(String.CASE_INSENSITIVE_ORDER)) {
                resolveCardBrand(it)
            }.thenBy { it.displayTitle.lowercase() },
        )
        SearchSortOption.QUANTITY_LOW_TO_HIGH -> filtered.sortedWith(
            compareBy<UnifiedProductCard>(
                { resolveCardQuantity(it) == null },
                { resolveCardQuantity(it)?.let { pack -> unitGroupRank(pack.unit) } ?: Int.MAX_VALUE },
                { resolveCardQuantity(it)?.totalQty ?: Double.MAX_VALUE },
                { it.displayTitle.lowercase() },
            ),
        )
        SearchSortOption.QUANTITY_HIGH_TO_LOW -> filtered.sortedWith(
            compareBy<UnifiedProductCard>(
                { resolveCardQuantity(it) == null },
                { resolveCardQuantity(it)?.let { pack -> unitGroupRank(pack.unit) } ?: Int.MAX_VALUE },
                { -(resolveCardQuantity(it)?.totalQty ?: Double.NEGATIVE_INFINITY) },
                { it.displayTitle.lowercase() },
            ),
        )
    }
}
