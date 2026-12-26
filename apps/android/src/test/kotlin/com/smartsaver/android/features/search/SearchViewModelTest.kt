package com.smartsaver.android.features.search

import com.smartsaver.android.data.DemoCatalogConnector
import com.smartsaver.android.data.DemoMatchServiceClient
import com.smartsaver.android.data.IndianLocalities
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.domain.MatchFreshness
import com.smartsaver.core.domain.SearchUseCase
import com.smartsaver.core.model.PlatformId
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
            // Advance past Blinkit + Zepto so unmerged duplicate-title cards are emitted
            testScheduler.advanceTimeBy(25L)
            testScheduler.runCurrent()
            val midState = vm.uiState.value
            assertTrue(midState.cards.isNotEmpty(), "Expected streaming results for $query")
            assertEquals(midState.cards.size, midState.cardIds.size)
            assertEquals(
                midState.cardIds.size,
                midState.cardIds.toSet().size,
                "Expected strictly unique cardIds while streaming $query",
            )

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
}
