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
}
