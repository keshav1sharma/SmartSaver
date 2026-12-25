package com.smartsaver.core.domain

import com.smartsaver.core.connectors.AccountPreferences
import com.smartsaver.core.connectors.CheckoutHandoffDescriptor
import com.smartsaver.core.connectors.CheckoutSyncResult
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.DesiredCartItem
import com.smartsaver.core.connectors.PreExistingCartItem
import com.smartsaver.core.connectors.StoreConnector
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.connectors.StoreOffer
import com.smartsaver.core.model.AddressSyncMode
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.AuthSignals
import com.smartsaver.core.model.Basket
import com.smartsaver.core.model.CartCheckoutInfo
import com.smartsaver.core.model.CartFees
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.DeepLinks
import com.smartsaver.core.model.FeeSlabs
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.PreExistingCartPolicy
import com.smartsaver.core.model.ProviderCapabilities
import com.smartsaver.core.model.ProviderCartHandle
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.QuoteFreshness
import com.smartsaver.core.model.QuoteStatus
import com.smartsaver.core.model.RateLimits
import com.smartsaver.core.model.ShadowCartLedger
import com.smartsaver.core.model.WarmMode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SplitCartOptimizerTest {

    private val pin = DeliveryPin(
        addressId = "addr-1",
        label = "Home",
        lat = 12.9716,
        lng = 77.5946,
        pincode = "560001",
    )

    @Test
    fun optimalTwoStoreSplitBeatsBestSingleStoreAfterPayingTwoSetsOfFees() = runTest {
        val configs = mapOf(
            PlatformId.BLINKIT to configFor(
                platformId = PlatformId.BLINKIT,
                transferMode = CartTransferMode.SHARE_CART_DEEPLINK,
                feeSlabs = FeeSlabs(
                    minOrderPaise = 9900L,
                    freeDeliveryThresholdPaise = 19900L,
                    baseDeliveryFeePaise = 2500L,
                    smallCartThresholdPaise = 9900L,
                    smallCartFeePaise = 1500L,
                    handlingFeePaise = 400L,
                ),
            ),
            PlatformId.ZEPTO to configFor(
                platformId = PlatformId.ZEPTO,
                transferMode = CartTransferMode.LOCAL_STORAGE_PRELOAD,
                feeSlabs = FeeSlabs(
                    minOrderPaise = 9900L,
                    freeDeliveryThresholdPaise = 19900L,
                    baseDeliveryFeePaise = 2000L,
                    smallCartThresholdPaise = 9900L,
                    smallCartFeePaise = 1500L,
                    handlingFeePaise = 500L,
                ),
            ),
            PlatformId.INSTAMART to configFor(
                platformId = PlatformId.INSTAMART,
                transferMode = CartTransferMode.SERVER_REST,
                feeSlabs = FeeSlabs(
                    minOrderPaise = 9900L,
                    freeDeliveryThresholdPaise = 29900L,
                    baseDeliveryFeePaise = 3000L,
                    smallCartThresholdPaise = 9900L,
                    smallCartFeePaise = 2000L,
                    handlingFeePaise = 500L,
                ),
            ),
        )

        val items = listOf(
            itemWithOffers(
                id = "oil",
                title = "Sunflower Oil 1L",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-oil", "Sunflower Oil 1L", 12000L),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-oil", "Sunflower Oil 1L", 18000L),
                    PlatformId.INSTAMART to offer(PlatformId.INSTAMART, "im-oil", "Sunflower Oil 1L", 17000L),
                ),
            ),
            itemWithOffers(
                id = "coffee",
                title = "Filter Coffee 500g",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-coffee", "Filter Coffee 500g", 28000L),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-coffee", "Filter Coffee 500g", 21000L),
                    PlatformId.INSTAMART to offer(PlatformId.INSTAMART, "im-coffee", "Filter Coffee 500g", 25000L),
                ),
            ),
        )

        val contexts = mapOf(
            PlatformId.BLINKIT to StoreContext(PlatformId.BLINKIT, "addr-1", etaMinutes = 11),
            PlatformId.ZEPTO to StoreContext(PlatformId.ZEPTO, "addr-1", etaMinutes = 14),
            PlatformId.INSTAMART to StoreContext(PlatformId.INSTAMART, "addr-1", etaMinutes = 12),
        )

        val optimizer = SplitCartOptimizer(configsByPlatform = configs)
        val plan = optimizer.optimize(
            items = items,
            candidatePlatforms = configs.keys.toList(),
            storeContexts = contexts,
        )

        assertNotNull(plan)
        assertEquals(listOf(PlatformId.BLINKIT, PlatformId.ZEPTO), plan.legs.map { it.platformId })
        assertFalse(plan.verifiedLive)
        assertEquals(14, plan.maxEtaMinutes)
        assertEquals(36400L, plan.combinedPayablePaise)
        assertEquals(3100L, plan.savingsVsBestSinglePaise)
        assertEquals(14900L, plan.legs[0].netPayablePaise)
        assertEquals(21500L, plan.legs[1].netPayablePaise)
    }

    @Test
    fun enforcesTenRupeeSavingsFloorAndSuppressesMarginalSplits() = runTest {
        val feeSlabs = FeeSlabs(
            minOrderPaise = 5000L,
            freeDeliveryThresholdPaise = 10000L,
            baseDeliveryFeePaise = 0L,
            smallCartThresholdPaise = 0L,
            smallCartFeePaise = 0L,
            handlingFeePaise = 0L,
        )
        val configs = mapOf(
            PlatformId.BLINKIT to configFor(PlatformId.BLINKIT, CartTransferMode.SHARE_CART_DEEPLINK, feeSlabs),
            PlatformId.ZEPTO to configFor(PlatformId.ZEPTO, CartTransferMode.LOCAL_STORAGE_PRELOAD, feeSlabs),
        )

        val optimizer = SplitCartOptimizer(configsByPlatform = configs)

        val belowFloorItems = listOf(
            itemWithOffers(
                id = "a",
                title = "Item A",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-a", "Item A", 10000L),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-a", "Item A", 10999L),
                ),
            ),
            itemWithOffers(
                id = "b",
                title = "Item B",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-b", "Item B", 12000L),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-b", "Item B", 10000L),
                ),
            ),
        )
        assertNull(optimizer.optimize(belowFloorItems, listOf(PlatformId.BLINKIT, PlatformId.ZEPTO)))

        val atFloorItems = listOf(
            itemWithOffers(
                id = "a",
                title = "Item A",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-a", "Item A", 10000L),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-a", "Item A", 11000L),
                ),
            ),
            itemWithOffers(
                id = "b",
                title = "Item B",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-b", "Item B", 12000L),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-b", "Item B", 10000L),
                ),
            ),
        )
        val plan = optimizer.optimize(atFloorItems, listOf(PlatformId.BLINKIT, PlatformId.ZEPTO))
        assertNotNull(plan)
        assertEquals(1000L, plan.savingsVsBestSinglePaise)
    }

    @Test
    fun rejectsPairWhenEitherLegFailsMinOrderPreGate() = runTest {
        val configs = mapOf(
            PlatformId.BLINKIT to configFor(
                PlatformId.BLINKIT,
                CartTransferMode.SHARE_CART_DEEPLINK,
                FeeSlabs(10000L, 19900L, 0L, 0L, 0L, 0L),
            ),
            PlatformId.ZEPTO to configFor(
                PlatformId.ZEPTO,
                CartTransferMode.LOCAL_STORAGE_PRELOAD,
                FeeSlabs(10000L, 19900L, 0L, 0L, 0L, 0L),
            ),
        )

        val items = listOf(
            itemWithOffers(
                id = "a",
                title = "Cheap Snack",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-a", "Cheap Snack", 5000L),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-a", "Cheap Snack", 9000L),
                ),
            ),
            itemWithOffers(
                id = "b",
                title = "Pantry Staple",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-b", "Pantry Staple", 20000L),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-b", "Pantry Staple", 15000L),
                ),
            ),
        )

        val optimizer = SplitCartOptimizer(configsByPlatform = configs)
        assertNull(optimizer.optimize(items, listOf(PlatformId.BLINKIT, PlatformId.ZEPTO)))
    }

    @Test
    fun identifiesBlockerSubstitutesWhenItemsAreOosOnBothLegs() = runTest {
        val feeSlabs = FeeSlabs(5000L, 10000L, 0L, 0L, 0L, 0L)
        val configs = mapOf(
            PlatformId.BLINKIT to configFor(PlatformId.BLINKIT, CartTransferMode.SHARE_CART_DEEPLINK, feeSlabs),
            PlatformId.ZEPTO to configFor(PlatformId.ZEPTO, CartTransferMode.LOCAL_STORAGE_PRELOAD, feeSlabs),
        )

        val items = listOf(
            itemWithOffers(
                id = "a",
                title = "Atta 5kg",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-a", "Atta 5kg", 22000L),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-a", "Atta 5kg", 26000L),
                ),
            ),
            itemWithOffers(
                id = "b",
                title = "Ghee 500ml",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-b", "Ghee 500ml", 34000L),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-b", "Ghee 500ml", 30000L),
                ),
            ),
            itemWithOffers(
                id = "c",
                title = "Organic Honey 250g",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-c", "Organic Honey 250g", 18000L, inStock = false),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-c", "Organic Honey 250g", 19000L, inStock = false),
                ),
            ),
        )

        val optimizer = SplitCartOptimizer(configsByPlatform = configs)
        val plan = optimizer.optimize(items, listOf(PlatformId.BLINKIT, PlatformId.ZEPTO))

        assertNotNull(plan)
        assertEquals(listOf("Organic Honey 250g"), plan.blockerSubstitutes)
    }

    @Test
    fun rebillsStatelessLegsOnlyAndNeverMutatesRestCarts() = runTest {
        val feeSlabs = FeeSlabs(5000L, 10000L, 0L, 0L, 0L, 0L)
        val configs = mapOf(
            PlatformId.BLINKIT to configFor(PlatformId.BLINKIT, CartTransferMode.SHARE_CART_DEEPLINK, feeSlabs),
            PlatformId.INSTAMART to configFor(PlatformId.INSTAMART, CartTransferMode.SERVER_REST, feeSlabs),
        )

        val blinkitConnector = RecordingSplitConnector(
            platformId = PlatformId.BLINKIT,
            liveBill = CartQuote(
                platformId = PlatformId.BLINKIT,
                status = QuoteStatus.READY,
                quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
                itemSubtotalPaise = 10000L,
                fees = CartFees(deliveryPaise = 0L, handlingPaise = 300L),
                netPayablePaise = 10300L,
                etaMinutes = 10,
                checkout = CartCheckoutInfo(true, AppHandoffSupport.DIRECT_CART),
            ),
        )
        val instamartConnector = RecordingSplitConnector(platformId = PlatformId.INSTAMART)

        val items = listOf(
            itemWithOffers(
                id = "a",
                title = "Milk 1L",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-a", "Milk 1L", 10000L),
                    PlatformId.INSTAMART to offer(PlatformId.INSTAMART, "im-a", "Milk 1L", 13000L),
                ),
            ),
            itemWithOffers(
                id = "b",
                title = "Bread",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-b", "Bread", 15000L),
                    PlatformId.INSTAMART to offer(PlatformId.INSTAMART, "im-b", "Bread", 10000L),
                ),
            ),
        )

        val optimizer = SplitCartOptimizer(
            configsByPlatform = configs,
            connectors = mapOf(
                PlatformId.BLINKIT to blinkitConnector,
                PlatformId.INSTAMART to instamartConnector,
            ),
        )
        val plan = optimizer.optimize(
            items = items,
            candidatePlatforms = listOf(PlatformId.BLINKIT, PlatformId.INSTAMART),
            storeContexts = mapOf(
                PlatformId.BLINKIT to StoreContext(PlatformId.BLINKIT, "addr-1", etaMinutes = 10),
                PlatformId.INSTAMART to StoreContext(PlatformId.INSTAMART, "addr-1", etaMinutes = 12),
            ),
            pin = pin,
            verifyLiveLegs = true,
        )

        assertNotNull(plan)
        assertEquals(1, blinkitConnector.fetchLiveBillCalls)
        assertEquals(0, instamartConnector.fetchLiveBillCalls)
        assertEquals(0, blinkitConnector.syncCalls)
        assertEquals(0, instamartConnector.syncCalls)
        assertFalse(plan.verifiedLive)
        assertEquals(20300L, plan.combinedPayablePaise)
        assertEquals(2700L, plan.savingsVsBestSinglePaise)
    }

    @Test
    fun rejectsErrorLiveBillQuoteAndFallsBackToEstimate() = runTest {
        val feeSlabs = FeeSlabs(5000L, 10000L, 0L, 0L, 0L, 0L)
        val configs = mapOf(
            PlatformId.BLINKIT to configFor(PlatformId.BLINKIT, CartTransferMode.SHARE_CART_DEEPLINK, feeSlabs),
            PlatformId.ZEPTO to configFor(PlatformId.ZEPTO, CartTransferMode.LOCAL_STORAGE_PRELOAD, feeSlabs),
        )

        val failingBlinkit = RecordingSplitConnector(
            platformId = PlatformId.BLINKIT,
            liveBill = CartQuote(
                platformId = PlatformId.BLINKIT,
                status = QuoteStatus.ERROR,
                quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
                netPayablePaise = 0L,
                checkout = CartCheckoutInfo(true, AppHandoffSupport.DIRECT_CART),
            ),
        )
        val healthyZepto = RecordingSplitConnector(
            platformId = PlatformId.ZEPTO,
            liveBill = CartQuote(
                platformId = PlatformId.ZEPTO,
                status = QuoteStatus.READY,
                quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
                itemSubtotalPaise = 10000L,
                netPayablePaise = 10000L,
                checkout = CartCheckoutInfo(true, AppHandoffSupport.DIRECT_CART),
            ),
        )

        val items = listOf(
            itemWithOffers(
                id = "a",
                title = "Milk 1L",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-a", "Milk 1L", 10000L),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-a", "Milk 1L", 13000L),
                ),
            ),
            itemWithOffers(
                id = "b",
                title = "Bread",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-b", "Bread", 15000L),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-b", "Bread", 10000L),
                ),
            ),
        )

        val optimizer = SplitCartOptimizer(
            configsByPlatform = configs,
            connectors = mapOf(
                PlatformId.BLINKIT to failingBlinkit,
                PlatformId.ZEPTO to healthyZepto,
            ),
        )
        val plan = optimizer.optimize(
            items = items,
            candidatePlatforms = listOf(PlatformId.BLINKIT, PlatformId.ZEPTO),
            storeContexts = mapOf(
                PlatformId.BLINKIT to StoreContext(PlatformId.BLINKIT, "addr-1", etaMinutes = 10),
                PlatformId.ZEPTO to StoreContext(PlatformId.ZEPTO, "addr-1", etaMinutes = 12),
            ),
            pin = pin,
            verifyLiveLegs = true,
        )

        assertNotNull(plan)
        assertFalse(plan.verifiedLive)
        assertEquals(20000L, plan.combinedPayablePaise)
        assertEquals(3000L, plan.savingsVsBestSinglePaise)
    }

    @Test
    fun rejectsSplitThatDropsMoreItemsThanBestSingleStore() = runTest {
        val feeSlabs = FeeSlabs(5000L, 10000L, 0L, 0L, 0L, 0L)
        val configs = mapOf(
            PlatformId.BLINKIT to configFor(PlatformId.BLINKIT, CartTransferMode.SHARE_CART_DEEPLINK, feeSlabs),
            PlatformId.ZEPTO to configFor(PlatformId.ZEPTO, CartTransferMode.LOCAL_STORAGE_PRELOAD, feeSlabs),
            PlatformId.INSTAMART to configFor(PlatformId.INSTAMART, CartTransferMode.SERVER_REST, feeSlabs),
        )

        val items = listOf(
            itemWithOffers(
                id = "a",
                title = "Atta 5kg",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-a", "Atta 5kg", 20000L),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-a", "Atta 5kg", 26000L),
                    PlatformId.INSTAMART to offer(PlatformId.INSTAMART, "im-a", "Atta 5kg", 22000L),
                ),
            ),
            itemWithOffers(
                id = "b",
                title = "Ghee 500ml",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-b", "Ghee 500ml", 30000L),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-b", "Ghee 500ml", 24000L),
                    PlatformId.INSTAMART to offer(PlatformId.INSTAMART, "im-b", "Ghee 500ml", 26000L),
                ),
            ),
            itemWithOffers(
                id = "c",
                title = "Organic Honey 250g",
                offers = mapOf(
                    PlatformId.BLINKIT to offer(PlatformId.BLINKIT, "bk-c", "Organic Honey 250g", 18000L, inStock = false),
                    PlatformId.ZEPTO to offer(PlatformId.ZEPTO, "zp-c", "Organic Honey 250g", 19000L, inStock = false),
                    PlatformId.INSTAMART to offer(PlatformId.INSTAMART, "im-c", "Organic Honey 250g", 18000L, inStock = true),
                ),
            ),
        )

        val optimizer = SplitCartOptimizer(configsByPlatform = configs)
        val plan = optimizer.optimize(items, listOf(PlatformId.BLINKIT, PlatformId.ZEPTO, PlatformId.INSTAMART))

        assertNotNull(plan)
        assertTrue(plan.legs.any { it.platformId == PlatformId.INSTAMART })
        assertTrue(plan.blockerSubstitutes.isEmpty())
    }

    @Test
    fun capturesAndRestoresUndoSnapshotRoundTrip() {
        val inMemorySnapshots = mutableMapOf<String, String?>()
        val store = object : BasketSnapshotStore {
            override fun savePriorAssignmentSnapshot(basketId: String, snapshotJson: String?) {
                inMemorySnapshots[basketId] = snapshotJson
            }

            override fun loadPriorAssignmentSnapshot(basketId: String): String? =
                inMemorySnapshots[basketId]
        }

        val optimizer = SplitCartOptimizer(configsByPlatform = emptyMap(), snapshotStore = store)
        val basket = Basket(basketId = "b-42", sourcePlatform = PlatformId.BLINKIT)
        val prior = mapOf("oil" to PlatformId.BLINKIT, "coffee" to PlatformId.BLINKIT)

        val withSnapshot = optimizer.capturePriorSnapshot(basket, prior)
        assertNotNull(withSnapshot.priorAssignmentSnapshotJson)
        assertTrue(inMemorySnapshots["b-42"]?.contains("oil") == true)

        val restored = optimizer.restorePriorSnapshot(withSnapshot)
        assertNotNull(restored)
        assertEquals(prior, restored.restoredAssignments)
        assertNull(restored.basket.priorAssignmentSnapshotJson)
        assertNull(inMemorySnapshots["b-42"])
    }

    private fun itemWithOffers(
        id: String,
        title: String,
        offers: Map<PlatformId, StoreOffer>,
    ) = BasketItemSpec(
        catalogId = id,
        sourcePlatformId = PlatformId.BLINKIT,
        title = title,
        quantity = 1,
        unitPricePaise = offers.values.first().pricePaise,
        mrpPaise = offers.values.first().mrpPaise,
        knownOffersByPlatform = offers,
    )

    private fun offer(
        platformId: PlatformId,
        catalogId: String,
        title: String,
        pricePaise: Long,
        inStock: Boolean = true,
    ) = StoreOffer(
        platformId = platformId,
        catalogId = catalogId,
        title = title,
        pricePaise = pricePaise,
        mrpPaise = pricePaise + 1000L,
        inStock = inStock,
        cartHandle = ProviderCartHandle.Simple(catalogId),
    )

    private fun configFor(
        platformId: PlatformId,
        transferMode: CartTransferMode,
        feeSlabs: FeeSlabs,
    ) = ProviderConfig(
        schemaVersion = 1,
        platformId = platformId,
        publishSeq = 1L,
        minClientVersion = "1.0.0",
        enabled = true,
        allowedOrigins = listOf("https://example.com"),
        capabilities = ProviderCapabilities(
            guestSearch = true,
            warmMode = WarmMode.NONE,
            addressSyncMode = AddressSyncMode.HEADER,
            cartTransferMode = transferMode,
            appHandoffSupport = AppHandoffSupport.DIRECT_CART,
        ),
        feeSlabs = feeSlabs,
        rateLimits = RateLimits(2, 60_000L, 600_000L),
        authSignals = AuthSignals(),
        deepLinks = DeepLinks(),
    )

    private class RecordingSplitConnector(
        override val platformId: PlatformId,
        private val liveBill: CartQuote? = null,
    ) : StoreConnector {
        var fetchLiveBillCalls = 0
        var syncCalls = 0

        override suspend fun checkServiceabilityAndEta(pin: DeliveryPin): StoreContext =
            StoreContext(platformId, pin.addressId)

        override suspend fun search(query: String, context: StoreContext, pin: DeliveryPin): List<StoreOffer> =
            emptyList()

        override suspend fun fetchLiveBill(
            items: List<DesiredCartItem>,
            account: AccountPreferences,
            context: StoreContext,
            pin: DeliveryPin,
        ): CartQuote? {
            fetchLiveBillCalls++
            return liveBill
        }

        override suspend fun syncCheckoutCart(
            items: List<DesiredCartItem>,
            policy: PreExistingCartPolicy,
            ledger: ShadowCartLedger?,
            context: StoreContext,
            pin: DeliveryPin,
        ): CheckoutSyncResult {
            syncCalls++
            return CheckoutSyncResult(synced = false)
        }

        override fun buildCheckoutHandoff(
            syncResult: CheckoutSyncResult,
            context: StoreContext,
        ): CheckoutHandoffDescriptor = CheckoutHandoffDescriptor(
            platformId = platformId,
            checkoutUrl = "https://example.com/checkout",
            appHandoffSupport = AppHandoffSupport.DIRECT_CART,
        )

        override suspend fun signOut() = Unit
    }
}
