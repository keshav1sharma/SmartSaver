package com.smartsaver.android.features.basket

import com.smartsaver.android.data.DemoCatalogConnector
import com.smartsaver.android.data.DemoMatchServiceClient
import com.smartsaver.android.data.IndianLocalities
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.connectors.StoreOffer
import com.smartsaver.core.domain.BasketComparisonUseCase
import com.smartsaver.core.domain.SplitCartOptimizer
import com.smartsaver.core.domain.UnifiedProductCard
import com.smartsaver.core.domain.UnifiedProductOffer
import com.smartsaver.core.model.MatchType
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderCartHandle
import com.smartsaver.core.model.QuoteFreshness
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class BasketViewModelTest {
    @Test
    fun ranksLiveBillAndEstimatedQuotesAndComputesFreeDeliveryGap() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val pin = IndianLocalities.defaultPin
        val contexts = StoreCatalog.activeM1Platforms.associateWith {
            StoreContext(platformId = it, addressId = pin.addressId, isServiceable = true, etaMinutes = 10)
        }
        val connectors = StoreCatalog.activeM1Platforms.associateWith { DemoCatalogConnector(it) }
        val vm = BasketViewModel(
            comparisonUseCaseFactory = {
                BasketComparisonUseCase(
                    connectors = connectors,
                    configsByPlatform = StoreCatalog.defaultConfigs,
                    matchClient = DemoMatchServiceClient(),
                )
            },
            pinProvider = { pin },
            storeContextsProvider = { contexts },
            accountPreferencesProvider = { emptyMap() },
            demoModeProvider = { true },
            scope = scope,
        )

        val fortuneOilCard = UnifiedProductCard(
            canonicalSkuId = "fortune-sunlite-oil-1l",
            displayTitle = "Fortune Sunlite Refined Sunflower Oil",
            packSummary = "1 L",
            offers = listOf(
                UnifiedProductOffer(
                    offer = StoreOffer(
                        platformId = PlatformId.ZEPTO,
                        catalogId = "zepto:fortune-sunlite-oil-1l",
                        title = "Fortune Sunlite Refined Sunflower Oil",
                        packText = "1 L",
                        pricePaise = 12_900L,
                        mrpPaise = 16_500L,
                        inStock = true,
                        cartHandle = ProviderCartHandle.Zepto("v", "sp", "s"),
                    ),
                    matchType = MatchType.EXACT,
                ),
                UnifiedProductOffer(
                    offer = StoreOffer(
                        platformId = PlatformId.BLINKIT,
                        catalogId = "blinkit:fortune-sunlite-oil-1l",
                        title = "Fortune Sunlite Refined Sunflower Oil",
                        packText = "1 L",
                        pricePaise = 13_400L,
                        mrpPaise = 16_500L,
                        inStock = true,
                        cartHandle = ProviderCartHandle.Simple("blk-1"),
                    ),
                    matchType = MatchType.EXACT,
                ),
                UnifiedProductOffer(
                    offer = StoreOffer(
                        platformId = PlatformId.INSTAMART,
                        catalogId = "instamart:fortune-sunlite-oil-1l",
                        title = "Fortune Sunlite Refined Sunflower Oil",
                        packText = "1 L",
                        pricePaise = 13_900L,
                        mrpPaise = 16_500L,
                        inStock = true,
                        cartHandle = ProviderCartHandle.Instamart("p", "i", "sp", "s"),
                    ),
                    matchType = MatchType.EXACT,
                ),
            ),
        )

        vm.addProduct(fortuneOilCard)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(1, state.totalItemCount)
        assertEquals(4, state.rankedQuotes.size)

        val zeptoQuote = state.rankedQuotes.first { it.platformId == PlatformId.ZEPTO }
        val instamartQuote = state.rankedQuotes.first { it.platformId == PlatformId.INSTAMART }
        assertEquals(QuoteFreshness.LIVE_CART_BILL, zeptoQuote.quoteFreshness)
        assertEquals(QuoteFreshness.LIVE_ITEMS_EST, instamartQuote.quoteFreshness)
        assertEquals(7_000L, zeptoQuote.amountToFreeDeliveryPaise)
        assertEquals(PlatformId.ZEPTO, state.bestQuote?.platformId)

        vm.incrementItem("fortune-sunlite-oil-1l")
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.totalItemCount)
        assertEquals(0L, vm.uiState.value.bestQuote?.amountToFreeDeliveryPaise)

        vm.markOrderedAndClear()
        assertTrue(vm.uiState.value.items.isEmpty())
        assertNotNull(vm.uiState.value.statusBanner)
    }

    @Test
    fun computesSplitCartRecommendationWhenSavingsExceedTenRupees() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val pin = IndianLocalities.defaultPin
        val contexts = StoreCatalog.activeM1Platforms.associateWith {
            StoreContext(platformId = it, addressId = pin.addressId, isServiceable = true, etaMinutes = 10)
        }
        val connectors = StoreCatalog.activeM1Platforms.associateWith { DemoCatalogConnector(it) }
        val vm = BasketViewModel(
            comparisonUseCaseFactory = {
                BasketComparisonUseCase(
                    connectors = connectors,
                    configsByPlatform = StoreCatalog.defaultConfigs,
                    matchClient = DemoMatchServiceClient(),
                )
            },
            pinProvider = { pin },
            storeContextsProvider = { contexts },
            accountPreferencesProvider = { emptyMap() },
            demoModeProvider = { true },
            scope = scope,
            splitCartOptimizer = SplitCartOptimizer(configsByPlatform = StoreCatalog.defaultConfigs),
        )

        val itemACard = UnifiedProductCard(
            canonicalSkuId = "premium-ghee-1l",
            displayTitle = "A2 Cow Ghee",
            packSummary = "1 L",
            offers = listOf(
                UnifiedProductOffer(
                    offer = StoreOffer(
                        platformId = PlatformId.BLINKIT,
                        catalogId = "blinkit:premium-ghee-1l",
                        title = "A2 Cow Ghee",
                        packText = "1 L",
                        pricePaise = 40_000L,
                        mrpPaise = 60_000L,
                        inStock = true,
                        cartHandle = ProviderCartHandle.Simple("blk-ghee"),
                    ),
                    matchType = MatchType.EXACT,
                ),
                UnifiedProductOffer(
                    offer = StoreOffer(
                        platformId = PlatformId.ZEPTO,
                        catalogId = "zepto:premium-ghee-1l",
                        title = "A2 Cow Ghee",
                        packText = "1 L",
                        pricePaise = 52_000L,
                        mrpPaise = 60_000L,
                        inStock = true,
                        cartHandle = ProviderCartHandle.Zepto("vg", "spg", "s"),
                    ),
                    matchType = MatchType.EXACT,
                ),
            ),
        )

        val itemBCard = UnifiedProductCard(
            canonicalSkuId = "basmati-rice-5kg",
            displayTitle = "Royal Basmati Rice",
            packSummary = "5 kg",
            offers = listOf(
                UnifiedProductOffer(
                    offer = StoreOffer(
                        platformId = PlatformId.BLINKIT,
                        catalogId = "blinkit:basmati-rice-5kg",
                        title = "Royal Basmati Rice",
                        packText = "5 kg",
                        pricePaise = 50_000L,
                        mrpPaise = 60_000L,
                        inStock = true,
                        cartHandle = ProviderCartHandle.Simple("blk-rice"),
                    ),
                    matchType = MatchType.EXACT,
                ),
                UnifiedProductOffer(
                    offer = StoreOffer(
                        platformId = PlatformId.ZEPTO,
                        catalogId = "zepto:basmati-rice-5kg",
                        title = "Royal Basmati Rice",
                        packText = "5 kg",
                        pricePaise = 38_000L,
                        mrpPaise = 60_000L,
                        inStock = true,
                        cartHandle = ProviderCartHandle.Zepto("vr", "spr", "s"),
                    ),
                    matchType = MatchType.EXACT,
                ),
            ),
        )

        vm.addProduct(itemACard)
        vm.addProduct(itemBCard)
        advanceUntilIdle()

        val plan = vm.uiState.value.splitCartPlan
        assertNotNull(plan)
        assertEquals(2, plan.legs.size)
        assertTrue(plan.savingsVsBestSinglePaise >= SplitCartOptimizer.DEFAULT_MIN_SAVINGS_FLOOR_PAISE)
    }

    @Test
    fun provisionalCardsWithSameTitleDoNotShareBasketQuantity() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val pin = IndianLocalities.defaultPin
        val vm = BasketViewModel(
            comparisonUseCaseFactory = {
                BasketComparisonUseCase(
                    connectors = emptyMap(),
                    configsByPlatform = StoreCatalog.defaultConfigs,
                    matchClient = DemoMatchServiceClient(),
                )
            },
            pinProvider = { pin },
            storeContextsProvider = { emptyMap() },
            accountPreferencesProvider = { emptyMap() },
            demoModeProvider = { true },
            scope = scope,
        )

        val milk1000 = UnifiedProductCard(
            canonicalSkuId = null,
            displayTitle = "Amul Taaza Homogenised Toned Milk",
            packSummary = "1000 ml",
            offers = listOf(
                UnifiedProductOffer(
                    offer = StoreOffer(
                        platformId = PlatformId.BBNOW,
                        catalogId = "bbnow:amul-taaza-1000",
                        title = "Amul Taaza Homogenised Toned Milk",
                        packText = "1000 ml",
                        pricePaise = 7_700L,
                        mrpPaise = 8_000L,
                        inStock = true,
                        cartHandle = ProviderCartHandle.Simple("1000"),
                    ),
                    matchType = MatchType.EXACT,
                ),
            ),
        )
        val milk200 = milk1000.copy(
            packSummary = "200 ml",
            offers = listOf(
                milk1000.offers.first().copy(
                    offer = milk1000.offers.first().offer.copy(
                        catalogId = "bbnow:amul-taaza-200",
                        packText = "200 ml",
                        pricePaise = 1_700L,
                    ),
                ),
            ),
        )
        val milk500 = milk1000.copy(
            packSummary = "500 ml",
            offers = listOf(
                milk1000.offers.first().copy(
                    offer = milk1000.offers.first().offer.copy(
                        catalogId = "bbnow:amul-taaza-500",
                        packText = "500 ml",
                        pricePaise = 3_100L,
                    ),
                ),
            ),
        )

        vm.addProduct(milk1000)
        advanceUntilIdle()

        assertEquals(1, vm.quantityFor(milk1000))
        assertEquals(0, vm.quantityFor(milk200))
        assertEquals(0, vm.quantityFor(milk500))
        assertEquals(1, vm.uiState.value.totalItemCount)
    }
}
