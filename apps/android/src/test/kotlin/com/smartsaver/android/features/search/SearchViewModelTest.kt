package com.smartsaver.android.features.search

import com.smartsaver.android.data.DemoCatalogConnector
import com.smartsaver.android.data.DemoMatchServiceClient
import com.smartsaver.android.data.IndianLocalities
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.connectors.StoreOffer
import com.smartsaver.core.domain.MatchFreshness
import com.smartsaver.core.domain.SearchUseCase
import com.smartsaver.core.domain.UnifiedProductCard
import com.smartsaver.core.domain.UnifiedProductOffer
import com.smartsaver.core.model.MatchType
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderCartHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    @Test
    fun quickChipSearchStreamsAllStoresClustersAndSortsBestPriceFirst() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val pin = IndianLocalities.defaultPin
        val contexts = StoreCatalog.activeM1Platforms.associateWith {
            StoreContext(platformId = it, addressId = pin.addressId, isServiceable = true, etaMinutes = 10)
        }
        val connectors = StoreCatalog.activeM1Platforms.associateWith {
            DemoCatalogConnector(it, simulatedDelayMs = 0L)
        }

        val vm = SearchViewModel(
            searchUseCaseFactory = {
                SearchUseCase(connectors = connectors, matchClient = DemoMatchServiceClient())
            },
            pinProvider = { pin },
            storeContextsProvider = { contexts },
            sessionGenerationsProvider = { emptyMap() },
            scope = scope,
            initialDemoMode = true,
        )

        vm.selectQuickChip("Aashirvaad Atta 5kg")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.hasSearched)
        assertEquals(MatchFreshness.CANONICAL, state.matchFreshness)
        assertEquals(4, state.completedStores.size)
        val attaCard = state.cards.first { it.canonicalSkuId == "aashirvaad-atta-5kg" }
        assertEquals(PlatformId.BBNOW, attaCard.offers.first().offer.platformId)
        assertEquals(23_800L, attaCard.offers.first().offer.pricePaise)
    }

    @Test
    fun togglingDemoModeFlipsFlagAndRefreshesActiveSearch() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val pin = IndianLocalities.defaultPin
        val contexts = mapOf(
            PlatformId.BLINKIT to StoreContext(platformId = PlatformId.BLINKIT, addressId = pin.addressId),
        )
        var lastDemoFlag = true
        val vm = SearchViewModel(
            searchUseCaseFactory = { demoMode ->
                lastDemoFlag = demoMode
                SearchUseCase(
                    connectors = mapOf(PlatformId.BLINKIT to DemoCatalogConnector(PlatformId.BLINKIT)),
                    matchClient = DemoMatchServiceClient(),
                )
            },
            pinProvider = { pin },
            storeContextsProvider = { contexts },
            sessionGenerationsProvider = { emptyMap() },
            scope = scope,
            initialDemoMode = true,
        )

        vm.selectQuickChip("Amul")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.demoMode)

        vm.toggleDemoMode()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.demoMode)
        assertFalse(lastDemoFlag)
    }

    @Test
    fun amulTaazaAndFortuneOilProduceUniqueCardIdsAcrossStreamingAndFinalStates() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val pin = IndianLocalities.defaultPin
        val contexts = StoreCatalog.activeM1Platforms.associateWith {
            StoreContext(platformId = it, addressId = pin.addressId, isServiceable = true, etaMinutes = 10)
        }
        val connectors = mapOf(
            PlatformId.BLINKIT to DemoCatalogConnector(PlatformId.BLINKIT, simulatedDelayMs = 10L),
            PlatformId.ZEPTO to DemoCatalogConnector(PlatformId.ZEPTO, simulatedDelayMs = 20L),
            PlatformId.INSTAMART to DemoCatalogConnector(PlatformId.INSTAMART, simulatedDelayMs = 30L),
            PlatformId.BBNOW to DemoCatalogConnector(PlatformId.BBNOW, simulatedDelayMs = 40L),
        )
        val vm = SearchViewModel(
            searchUseCaseFactory = {
                SearchUseCase(connectors = connectors, matchClient = DemoMatchServiceClient())
            },
            pinProvider = { pin },
            storeContextsProvider = { contexts },
            sessionGenerationsProvider = { emptyMap() },
            scope = scope,
            initialDemoMode = true,
        )

        listOf("Amul Taaza 500ml", "Fortune Oil 1L").forEach { query ->
            vm.selectQuickChip(query)
            // Advance past Blinkit + Zepto so stores are still pending; UI must wait for all stores before rendering cards
            testScheduler.advanceTimeBy(25L)
            testScheduler.runCurrent()
            val midState = vm.uiState.value
            assertTrue(midState.isLoading, "Expected loading while waiting for all stores for $query")
            assertTrue(midState.cards.isEmpty(), "Expected no unmerged partial cards while loading $query")

            advanceUntilIdle()
            val finalState = vm.uiState.value
            assertFalse(finalState.isLoading)
            assertTrue(finalState.cards.isNotEmpty(), "Expected final results for $query")
            assertEquals(finalState.cards.size, finalState.cardIds.size)
            assertEquals(
                finalState.cardIds.size,
                finalState.cardIds.toSet().size,
                "Expected strictly unique cardIds for final $query",
            )
        }
    }

    @Test
    fun rankAndDedupeCardsCollapsesDuplicateStoresAndRanksMultiStoreRelevantCardsFirst() {
        fun offer(
            platformId: PlatformId,
            catalogId: String,
            title: String,
            pricePaise: Long,
            inStock: Boolean = true,
            matchType: MatchType = MatchType.EXACT,
        ) = UnifiedProductOffer(
            offer = StoreOffer(
                platformId = platformId,
                catalogId = catalogId,
                title = title,
                packText = "500 ml",
                pricePaise = pricePaise,
                mrpPaise = pricePaise,
                inStock = inStock,
                cartHandle = ProviderCartHandle.Simple(catalogId),
            ),
            matchType = matchType,
        )

        val sponsoredSingle = UnifiedProductCard(
            displayTitle = "Sunfeast Nutty Cashew Cookies",
            packSummary = "180 g",
            offers = listOf(offer(PlatformId.BLINKIT, "c1", "Sunfeast Nutty Cashew Cookies", 23_000L)),
        )
        val relevantSingle = UnifiedProductCard(
            displayTitle = "Country Delight Buffalo Milk",
            packSummary = "450 ml",
            offers = listOf(offer(PlatformId.BLINKIT, "cd1", "Country Delight Buffalo Milk", 5_900L)),
        )
        val amulMultiWithDuplicateBbNow = UnifiedProductCard(
            canonicalSkuId = "amul-taaza",
            displayTitle = "Amul Taaza Toned Milk",
            packSummary = "500 ml",
            offers = listOf(
                offer(PlatformId.BLINKIT, "b1", "Amul Taaza Toned Milk", 3_000L),
                offer(PlatformId.BBNOW, "bb-oos", "Amul Taaza Toned Milk", 2_800L, inStock = false),
                offer(PlatformId.BBNOW, "bb-live", "Amul Taaza Toned Milk", 3_200L, inStock = true, matchType = MatchType.PACK_VARIANCE),
            ),
        )

        val ranked = rankAndDedupeCards(
            cards = listOf(sponsoredSingle, relevantSingle, amulMultiWithDuplicateBbNow),
            query = "milk",
        )

        assertEquals("Amul Taaza Toned Milk", ranked[0].displayTitle)
        assertEquals(2, ranked[0].offers.size)
        assertEquals(PlatformId.BLINKIT, ranked[0].offers[0].offer.platformId)
        assertEquals(PlatformId.BBNOW, ranked[0].offers[1].offer.platformId)
        assertEquals("bb-live", ranked[0].offers[1].offer.catalogId)
        assertTrue(ranked[0].offers[1].offer.inStock)

        assertEquals("Country Delight Buffalo Milk", ranked[1].displayTitle)
        assertEquals("Sunfeast Nutty Cashew Cookies", ranked[2].displayTitle)
    }

    @Test
    fun filtersByProvidersPriceBracketsAndSortsByPriceBrandAndQuantity() {
        fun card(
            title: String,
            brand: String?,
            packText: String,
            offers: List<UnifiedProductOffer>,
        ) = UnifiedProductCard(
            displayTitle = title,
            packSummary = packText,
            offers = offers.map { unified ->
                if (brand != null && unified.offer.brand == null) {
                    unified.copy(offer = unified.offer.copy(brand = brand))
                } else {
                    unified
                }
            },
        )

        fun offer(
            platformId: PlatformId,
            catalogId: String,
            pricePaise: Long,
            packText: String,
            inStock: Boolean = true,
            matchType: MatchType = MatchType.EXACT,
        ) = UnifiedProductOffer(
            offer = StoreOffer(
                platformId = platformId,
                catalogId = catalogId,
                title = catalogId,
                packText = packText,
                pricePaise = pricePaise,
                mrpPaise = pricePaise,
                inStock = inStock,
                cartHandle = ProviderCartHandle.Simple(catalogId),
            ),
            matchType = matchType,
        )

        val atta = card(
            title = "Aashirvaad Atta",
            brand = "Aashirvaad",
            packText = "5 kg",
            offers = listOf(
                offer(PlatformId.BLINKIT, "a1", 24_900L, "5 kg"),
                offer(PlatformId.BBNOW, "a2", 23_800L, "5 kg"),
            ),
        )
        val oil = card(
            title = "Fortune Oil",
            brand = "Fortune",
            packText = "1 L",
            offers = listOf(
                offer(PlatformId.ZEPTO, "o1", 12_900L, "1 L"),
                offer(PlatformId.INSTAMART, "o2", 13_900L, "910 ml", matchType = MatchType.PACK_VARIANCE),
            ),
        )
        val milk = card(
            title = "Amul Milk",
            brand = "Amul",
            packText = "500 ml",
            offers = listOf(
                offer(PlatformId.BLINKIT, "m1", 2_800L, "500 ml"),
                offer(PlatformId.ZEPTO, "m2", 2_700L, "500 ml"),
            ),
        )
        val unknownBrand = card(
            title = "Generic Salt",
            brand = null,
            packText = "500 g",
            offers = listOf(
                offer(PlatformId.BBNOW, "s1", 2_000L, "500 g"),
            ),
        )
        val oosItem = card(
            title = "Sold Out Paneer",
            brand = "Mother Dairy",
            packText = "200 g",
            offers = listOf(
                offer(PlatformId.BLINKIT, "p1", 8_000L, "200 g", inStock = false),
            ),
        )

        val all = listOf(atta, oil, milk, unknownBrand, oosItem)

        // Provider filter trims offers and drops non-matching cards
        val zeptoOnly = applySearchFiltersAndSort(
            cards = all,
            filters = SearchFilterState(selectedProviders = setOf(PlatformId.ZEPTO)),
        )
        assertEquals(listOf("Fortune Oil", "Amul Milk"), zeptoOnly.map { it.displayTitle })
        assertTrue(zeptoOnly.all { c -> c.offers.all { it.offer.platformId == PlatformId.ZEPTO } })
        assertFalse(zeptoOnly.first { it.displayTitle == "Fortune Oil" }.hasPackVariance)

        // Price bracket filter matches in-stock prices and excludes OOS cards
        val midPriced = applySearchFiltersAndSort(
            cards = all,
            filters = SearchFilterState(
                selectedPriceBrackets = setOf(PriceBracket.FROM_50_TO_150, PriceBracket.FROM_150_TO_300),
            ),
        )
        assertEquals(listOf("Aashirvaad Atta", "Fortune Oil"), midPriced.map { it.displayTitle })

        // Price low-to-high keeps OOS last
        val priceLow = applySearchFiltersAndSort(
            cards = all,
            filters = SearchFilterState(sortOption = SearchSortOption.PRICE_LOW_TO_HIGH),
        )
        assertEquals(
            listOf("Generic Salt", "Amul Milk", "Fortune Oil", "Aashirvaad Atta", "Sold Out Paneer"),
            priceLow.map { it.displayTitle },
        )

        // Price high-to-low keeps OOS last
        val priceHigh = applySearchFiltersAndSort(
            cards = all,
            filters = SearchFilterState(sortOption = SearchSortOption.PRICE_HIGH_TO_LOW),
        )
        assertEquals(
            listOf("Aashirvaad Atta", "Fortune Oil", "Amul Milk", "Generic Salt", "Sold Out Paneer"),
            priceHigh.map { it.displayTitle },
        )

        // Brand A-Z sorts case-insensitively with unknown brand last
        val brandSorted = applySearchFiltersAndSort(
            cards = all,
            filters = SearchFilterState(sortOption = SearchSortOption.BRAND_AZ),
        )
        assertEquals(
            listOf("Aashirvaad Atta", "Amul Milk", "Fortune Oil", "Sold Out Paneer", "Generic Salt"),
            brandSorted.map { it.displayTitle },
        )

        // Quantity low-to-high normalizes kg->g and L->ml within unit groups
        val qtyLow = applySearchFiltersAndSort(
            cards = all,
            filters = SearchFilterState(sortOption = SearchSortOption.QUANTITY_LOW_TO_HIGH),
        )
        assertEquals(
            listOf("Sold Out Paneer", "Generic Salt", "Aashirvaad Atta", "Amul Milk", "Fortune Oil"),
            qtyLow.map { it.displayTitle },
        )

        // Quantity high-to-low reverses within each unit group
        val qtyHigh = applySearchFiltersAndSort(
            cards = all,
            filters = SearchFilterState(sortOption = SearchSortOption.QUANTITY_HIGH_TO_LOW),
        )
        assertEquals(
            listOf("Aashirvaad Atta", "Generic Salt", "Sold Out Paneer", "Fortune Oil", "Amul Milk"),
            qtyHigh.map { it.displayTitle },
        )
    }

    @Test
    fun searchViewModelAppliesAndResetsFiltersWithoutRefetching() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val pin = IndianLocalities.defaultPin
        val contexts = StoreCatalog.activeM1Platforms.associateWith {
            StoreContext(platformId = it, addressId = pin.addressId, isServiceable = true, etaMinutes = 10)
        }
        val connectors = StoreCatalog.activeM1Platforms.associateWith {
            DemoCatalogConnector(it, simulatedDelayMs = 0L)
        }
        var searchCalls = 0
        val vm = SearchViewModel(
            searchUseCaseFactory = {
                searchCalls += 1
                SearchUseCase(connectors = connectors, matchClient = DemoMatchServiceClient())
            },
            pinProvider = { pin },
            storeContextsProvider = { contexts },
            sessionGenerationsProvider = { emptyMap() },
            scope = scope,
            initialDemoMode = true,
        )

        vm.submitSearch("")
        advanceUntilIdle()
        assertEquals(1, searchCalls)
        val totalRaw = vm.uiState.value.rawCards.size
        assertTrue(totalRaw > 3)

        vm.togglePriceBracket(PriceBracket.UNDER_50)
        vm.toggleProviderFilter(PlatformId.BLINKIT)
        vm.setSortOption(SearchSortOption.BRAND_AZ)
        assertEquals(1, searchCalls)
        assertTrue(vm.uiState.value.cards.isNotEmpty())
        assertTrue(vm.uiState.value.cards.size < totalRaw)
        assertTrue(
            vm.uiState.value.cards.all { card ->
                card.offers.all { it.offer.platformId == PlatformId.BLINKIT } &&
                    (card.offers.firstOrNull { it.offer.inStock }?.offer?.pricePaise ?: Long.MAX_VALUE) < 5_000L
            },
        )

        vm.resetFilters()
        assertEquals(1, searchCalls)
        assertEquals(totalRaw, vm.uiState.value.cards.size)
        assertTrue(vm.uiState.value.filters.isDefault)
    }

    @Test
    fun tieBreakingSortsByEtaThenPlatformIdAndBadgesFastestOrAllLowest() {
        fun offer(
            platformId: PlatformId,
            pricePaise: Long,
            inStock: Boolean = true,
        ) = UnifiedProductOffer(
            offer = StoreOffer(
                platformId = platformId,
                catalogId = "${platformId.wireName}-1",
                title = "Amul A2 Buffalo Milk",
                packText = "500 ml",
                pricePaise = pricePaise,
                mrpPaise = pricePaise,
                inStock = inStock,
                cartHandle = ProviderCartHandle.Simple("${platformId.wireName}-1"),
            ),
            matchType = MatchType.EXACT,
        )

        val contexts = mapOf(
            PlatformId.INSTAMART to StoreContext(PlatformId.INSTAMART, "addr", etaMinutes = 14),
            PlatformId.ZEPTO to StoreContext(PlatformId.ZEPTO, "addr", etaMinutes = 11),
            PlatformId.BBNOW to StoreContext(PlatformId.BBNOW, "addr", etaMinutes = 17),
            PlatformId.BLINKIT to StoreContext(PlatformId.BLINKIT, "addr", etaMinutes = 8),
        )

        // All in-stock stores same price -> sorted fastest ETA first, single Fastest badge
        val allSameCard = UnifiedProductCard(
            displayTitle = "Amul A2 Buffalo Milk",
            packSummary = "500 ml",
            offers = listOf(
                offer(PlatformId.INSTAMART, 4_300L),
                offer(PlatformId.BBNOW, 4_300L),
                offer(PlatformId.ZEPTO, 4_300L),
                offer(PlatformId.BLINKIT, 4_300L),
            ),
        )
        val rankedAllSame = rankAndDedupeCards(listOf(allSameCard), "milk", contexts).single()
        assertEquals(
            listOf(PlatformId.BLINKIT, PlatformId.ZEPTO, PlatformId.INSTAMART, PlatformId.BBNOW),
            rankedAllSame.offers.map { it.offer.platformId },
        )
        assertEquals(
            mapOf(PlatformId.BLINKIT to OfferHighlightBadge.FASTEST),
            resolveCardOfferBadges(rankedAllSame.offers, contexts),
        )

        // Equal ETA tie-breaks deterministically by platformId wireName
        val sameEtaContexts = mapOf(
            PlatformId.ZEPTO to StoreContext(PlatformId.ZEPTO, "addr", etaMinutes = 10),
            PlatformId.BLINKIT to StoreContext(PlatformId.BLINKIT, "addr", etaMinutes = 10),
        )
        val sameEtaCard = UnifiedProductCard(
            displayTitle = "Amul Taaza",
            packSummary = "500 ml",
            offers = listOf(offer(PlatformId.ZEPTO, 2_800L), offer(PlatformId.BLINKIT, 2_800L)),
        )
        val rankedSameEta = rankAndDedupeCards(listOf(sameEtaCard), "milk", sameEtaContexts).single()
        assertEquals(
            listOf(PlatformId.BLINKIT, PlatformId.ZEPTO),
            rankedSameEta.offers.map { it.offer.platformId },
        )
        assertEquals(
            mapOf(PlatformId.BLINKIT to OfferHighlightBadge.FASTEST),
            resolveCardOfferBadges(rankedSameEta.offers, sameEtaContexts),
        )

        // Subset tied for lowest (spread > 0) -> fastest cheapest first, ALL tied cheapest get Lowest badge
        val subsetTieCard = UnifiedProductCard(
            displayTitle = "Amul Gold",
            packSummary = "500 ml",
            offers = listOf(
                offer(PlatformId.INSTAMART, 3_600L),
                offer(PlatformId.BBNOW, 3_300L),
                offer(PlatformId.ZEPTO, 3_300L),
                offer(PlatformId.BLINKIT, 2_900L, inStock = false),
            ),
        )
        val rankedSubset = rankAndDedupeCards(listOf(subsetTieCard), "milk", contexts).single()
        assertEquals(
            listOf(PlatformId.ZEPTO, PlatformId.BBNOW, PlatformId.INSTAMART, PlatformId.BLINKIT),
            rankedSubset.offers.map { it.offer.platformId },
        )
        assertEquals(
            mapOf(
                PlatformId.ZEPTO to OfferHighlightBadge.LOWEST,
                PlatformId.BBNOW to OfferHighlightBadge.LOWEST,
            ),
            resolveCardOfferBadges(rankedSubset.offers, contexts),
        )

        // Single in-stock store -> no Lowest or Fastest badge
        val singleInStockCard = UnifiedProductCard(
            displayTitle = "Farm Eggs",
            packSummary = "6 pc",
            offers = listOf(
                offer(PlatformId.BLINKIT, 5_000L, inStock = true),
                offer(PlatformId.ZEPTO, 4_800L, inStock = false),
            ),
        )
        assertTrue(resolveCardOfferBadges(singleInStockCard.offers, contexts).isEmpty())
    }
}
