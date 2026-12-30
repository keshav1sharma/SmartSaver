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

    @Test
    fun itemDetailSheetOpensDismissesAndClearsWhenItemRemovedOrCleared() = runTest {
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

        val card = UnifiedProductCard(
            canonicalSkuId = "amul-butter-500",
            displayTitle = "Amul Pasteurised Salted Butter Family Pack",
            packSummary = "500 g",
            offers = listOf(
                UnifiedProductOffer(
                    offer = StoreOffer(
                        platformId = PlatformId.BLINKIT,
                        catalogId = "blk-butter-500",
                        title = "Amul Pasteurised Salted Butter Family Pack",
                        brand = "Amul",
                        packText = "500 g",
                        pricePaise = 27_500L,
                        mrpPaise = 29_500L,
                        inStock = true,
                        cartHandle = ProviderCartHandle.Simple("blk-butter-500"),
                    ),
                    matchType = MatchType.EXACT,
                ),
            ),
        )

        vm.openItemDetail("missing-id")
        assertEquals(null, vm.uiState.value.selectedItem)

        vm.addProduct(card)
        advanceUntilIdle()
        val key = vm.itemKey(card)

        vm.openItemDetail(key)
        assertEquals(key, vm.uiState.value.selectedItemCatalogId)
        assertEquals("Amul Pasteurised Salted Butter Family Pack", vm.uiState.value.selectedItem?.title)

        vm.dismissItemDetail()
        assertEquals(null, vm.uiState.value.selectedItem)

        vm.openItemDetail(key)
        vm.decrementItem(key)
        advanceUntilIdle()
        assertEquals(null, vm.uiState.value.selectedItemCatalogId)
        assertEquals(null, vm.uiState.value.selectedItem)

        vm.addProduct(card)
        advanceUntilIdle()
        vm.openItemDetail(key)
        vm.clearBasket()
        assertEquals(null, vm.uiState.value.selectedItemCatalogId)
    }

    @Test
    fun availableQuotesExcludeUnavailableOrEmptyLineItemStores() = runTest {
        val state = BasketUiState(
            rankedQuotes = listOf(
                com.smartsaver.core.model.CartQuote(
                    platformId = PlatformId.ZEPTO,
                    status = com.smartsaver.core.model.QuoteStatus.UNAVAILABLE,
                    quoteFreshness = QuoteFreshness.LIVE_ITEMS_EST,
                    lineItems = emptyList(),
                    itemSubtotalPaise = 0L,
                    mrpTotalPaise = 0L,
                    missingItemsCount = 2,
                    fees = com.smartsaver.core.model.CartFees(),
                    netPayablePaise = 0L,
                    checkout = com.smartsaver.core.model.CartCheckoutInfo(
                        inAppWebviewReady = true,
                        appHandoffSupport = com.smartsaver.core.model.AppHandoffSupport.UNSUPPORTED,
                    ),
                ),
                com.smartsaver.core.model.CartQuote(
                    platformId = PlatformId.INSTAMART,
                    status = com.smartsaver.core.model.QuoteStatus.READY,
                    quoteFreshness = QuoteFreshness.LIVE_ITEMS_EST,
                    lineItems = listOf(
                        com.smartsaver.core.model.CartLineItem(
                            catalogId = "im-1",
                            title = "Item",
                            quantity = 1,
                            unitPricePaise = 9_500L,
                            mrpPaise = 10_000L,
                            matchType = MatchType.EXACT,
                        ),
                    ),
                    itemSubtotalPaise = 9_500L,
                    mrpTotalPaise = 10_000L,
                    missingItemsCount = 0,
                    fees = com.smartsaver.core.model.CartFees(deliveryPaise = 2_500L),
                    netPayablePaise = 12_000L,
                    checkout = com.smartsaver.core.model.CartCheckoutInfo(
                        inAppWebviewReady = true,
                        appHandoffSupport = com.smartsaver.core.model.AppHandoffSupport.UNSUPPORTED,
                    ),
                ),
            ),
        )
        assertEquals(listOf(PlatformId.INSTAMART), state.availableQuotes.map { it.platformId })
        assertEquals(PlatformId.INSTAMART, state.bestQuote?.platformId)
    }

    @Test
    fun selectingProviderInItemDetailFetchesAndCachesStoreSpecificDetails() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val pin = IndianLocalities.defaultPin
        val contexts = mapOf(
            PlatformId.INSTAMART to StoreContext(platformId = PlatformId.INSTAMART, addressId = pin.addressId),
            PlatformId.BLINKIT to StoreContext(platformId = PlatformId.BLINKIT, addressId = pin.addressId),
        )
        val detailCalls = mutableListOf<PlatformId>()
        val fakeConnectors = mapOf(
            PlatformId.INSTAMART to object : com.smartsaver.core.connectors.StoreConnector by DemoCatalogConnector(PlatformId.INSTAMART) {
                override suspend fun fetchProductDetails(
                    catalogId: String,
                    cartHandle: ProviderCartHandle,
                    context: StoreContext,
                    pin: com.smartsaver.core.connectors.DeliveryPin,
                ): com.smartsaver.core.connectors.StoreProductDetails {
                    detailCalls.add(PlatformId.INSTAMART)
                    return com.smartsaver.core.connectors.StoreProductDetails(
                        description = "Instamart description",
                        returnPolicy = "Instamart non-returnable",
                    )
                }
            },
            PlatformId.BLINKIT to object : com.smartsaver.core.connectors.StoreConnector by DemoCatalogConnector(PlatformId.BLINKIT) {
                override suspend fun fetchProductDetails(
                    catalogId: String,
                    cartHandle: ProviderCartHandle,
                    context: StoreContext,
                    pin: com.smartsaver.core.connectors.DeliveryPin,
                ): com.smartsaver.core.connectors.StoreProductDetails {
                    detailCalls.add(PlatformId.BLINKIT)
                    return com.smartsaver.core.connectors.StoreProductDetails(
                        description = "Blinkit description",
                        returnPolicy = "Blinkit 24h replacement",
                    )
                }
            },
        )
        val vm = BasketViewModel(
            comparisonUseCaseFactory = {
                BasketComparisonUseCase(
                    connectors = emptyMap(),
                    configsByPlatform = StoreCatalog.defaultConfigs,
                    matchClient = DemoMatchServiceClient(),
                )
            },
            pinProvider = { pin },
            storeContextsProvider = { contexts },
            accountPreferencesProvider = { emptyMap() },
            demoModeProvider = { true },
            scope = scope,
            connectorsProvider = { fakeConnectors },
        )

        val card = UnifiedProductCard(
            canonicalSkuId = "amul-gold-1l",
            displayTitle = "Amul Gold Milk",
            packSummary = "1 L",
            offers = listOf(
                UnifiedProductOffer(
                    offer = StoreOffer(
                        platformId = PlatformId.INSTAMART,
                        catalogId = "im-gold",
                        title = "Amul Gold Milk 1 Ltr",
                        packText = "1 ltr",
                        pricePaise = 7_400L,
                        mrpPaise = 7_600L,
                        inStock = true,
                        cartHandle = ProviderCartHandle.Simple("im-gold"),
                    ),
                    matchType = MatchType.EXACT,
                ),
                UnifiedProductOffer(
                    offer = StoreOffer(
                        platformId = PlatformId.BLINKIT,
                        catalogId = "blk-gold",
                        title = "Amul Gold Full Cream Milk",
                        packText = "1 ltr",
                        pricePaise = 7_600L,
                        mrpPaise = 7_600L,
                        inStock = true,
                        cartHandle = ProviderCartHandle.Simple("blk-gold"),
                    ),
                    matchType = MatchType.EXACT,
                ),
            ),
        )

        vm.addProduct(card)
        advanceUntilIdle()
        val key = vm.itemKey(card)

        vm.openItemDetail(key)
        advanceUntilIdle()
        assertEquals(PlatformId.INSTAMART, vm.uiState.value.selectedItemPlatformId)
        assertEquals("Instamart non-returnable", vm.uiState.value.selectedItemDetails?.returnPolicy)

        vm.selectItemDetailPlatform(PlatformId.BLINKIT)
        advanceUntilIdle()
        assertEquals(PlatformId.BLINKIT, vm.uiState.value.selectedItemPlatformId)
        assertEquals("Blinkit 24h replacement", vm.uiState.value.selectedItemDetails?.returnPolicy)
        assertEquals(listOf(PlatformId.INSTAMART, PlatformId.BLINKIT), detailCalls)

        // Switching back uses cache and does not re-fetch.
        vm.selectItemDetailPlatform(PlatformId.INSTAMART)
        advanceUntilIdle()
        assertEquals("Instamart non-returnable", vm.uiState.value.selectedItemDetails?.returnPolicy)
        assertEquals(listOf(PlatformId.INSTAMART, PlatformId.BLINKIT), detailCalls)
    }

    @Test
    fun openingCardDetailSharesCacheWithBasketItemDetailAndSwitchesStores() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val pin = IndianLocalities.defaultPin
        val contexts = mapOf(
            PlatformId.INSTAMART to StoreContext(platformId = PlatformId.INSTAMART, addressId = pin.addressId),
            PlatformId.BLINKIT to StoreContext(platformId = PlatformId.BLINKIT, addressId = pin.addressId),
        )
        val detailCalls = mutableListOf<PlatformId>()
        val fakeConnectors = mapOf(
            PlatformId.INSTAMART to object : com.smartsaver.core.connectors.StoreConnector by DemoCatalogConnector(PlatformId.INSTAMART) {
                override suspend fun fetchProductDetails(
                    catalogId: String,
                    cartHandle: ProviderCartHandle,
                    context: StoreContext,
                    pin: com.smartsaver.core.connectors.DeliveryPin,
                ): com.smartsaver.core.connectors.StoreProductDetails {
                    detailCalls.add(PlatformId.INSTAMART)
                    return com.smartsaver.core.connectors.StoreProductDetails(
                        description = "Instamart carrot details",
                        returnPolicy = "Instamart policy",
                    )
                }
            },
            PlatformId.BLINKIT to object : com.smartsaver.core.connectors.StoreConnector by DemoCatalogConnector(PlatformId.BLINKIT) {
                override suspend fun fetchProductDetails(
                    catalogId: String,
                    cartHandle: ProviderCartHandle,
                    context: StoreContext,
                    pin: com.smartsaver.core.connectors.DeliveryPin,
                ): com.smartsaver.core.connectors.StoreProductDetails {
                    detailCalls.add(PlatformId.BLINKIT)
                    return com.smartsaver.core.connectors.StoreProductDetails(
                        description = "Blinkit carrot details",
                        returnPolicy = "Blinkit policy",
                    )
                }
            },
        )
        val vm = BasketViewModel(
            comparisonUseCaseFactory = {
                BasketComparisonUseCase(
                    connectors = emptyMap(),
                    configsByPlatform = StoreCatalog.defaultConfigs,
                    matchClient = DemoMatchServiceClient(),
                )
            },
            pinProvider = { pin },
            storeContextsProvider = { contexts },
            accountPreferencesProvider = { emptyMap() },
            demoModeProvider = { true },
            scope = scope,
            connectorsProvider = { fakeConnectors },
        )

        val card = UnifiedProductCard(
            canonicalSkuId = "red-carrot-500g",
            displayTitle = "Red Carrot (Gajar)",
            packSummary = "500 g",
            offers = listOf(
                UnifiedProductOffer(
                    offer = StoreOffer(
                        platformId = PlatformId.BLINKIT,
                        catalogId = "blk-carrot",
                        title = "Red Carrot",
                        packText = "500 g",
                        pricePaise = 2_400L,
                        mrpPaise = 3_000L,
                        inStock = true,
                        cartHandle = ProviderCartHandle.Simple("blk-carrot"),
                    ),
                    matchType = MatchType.EXACT,
                ),
                UnifiedProductOffer(
                    offer = StoreOffer(
                        platformId = PlatformId.INSTAMART,
                        catalogId = "im-carrot",
                        title = "Fresh Red Carrot",
                        packText = "500 g",
                        pricePaise = 2_400L,
                        mrpPaise = 3_100L,
                        inStock = true,
                        cartHandle = ProviderCartHandle.Simple("im-carrot"),
                    ),
                    matchType = MatchType.EXACT,
                ),
            ),
        )

        // Open directly from Browse/Search/Categories without adding to basket yet.
        vm.openCardDetail(card, initialPlatformId = PlatformId.INSTAMART)
        advanceUntilIdle()
        assertEquals(PlatformId.INSTAMART, vm.uiState.value.selectedItemPlatformId)
        assertEquals("Instamart policy", vm.uiState.value.selectedItemDetails?.returnPolicy)

        // Switch store inside the sheet.
        vm.selectItemDetailPlatform(PlatformId.BLINKIT)
        advanceUntilIdle()
        assertEquals(PlatformId.BLINKIT, vm.uiState.value.selectedItemPlatformId)
        assertEquals("Blinkit policy", vm.uiState.value.selectedItemDetails?.returnPolicy)
        assertEquals(listOf(PlatformId.INSTAMART, PlatformId.BLINKIT), detailCalls)

        // Add to basket and open from Basket -> reuses cache without re-fetching.
        vm.dismissItemDetail()
        vm.addProduct(card)
        advanceUntilIdle()
        vm.openItemDetail(vm.itemKey(card), initialPlatformId = PlatformId.BLINKIT)
        advanceUntilIdle()
        assertEquals("Blinkit policy", vm.uiState.value.selectedItemDetails?.returnPolicy)
        assertEquals(listOf(PlatformId.INSTAMART, PlatformId.BLINKIT), detailCalls)
    }
}
