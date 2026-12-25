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
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BasketComparisonUseCaseTest {

    private val pin = DeliveryPin(
        addressId = "addr-1",
        label = "Home",
        lat = 12.9716,
        lng = 77.5946,
        pincode = "560001",
    )

    @Test
    fun guaranteesZeroRestMutationsAndComputesFeeSlabsAndLiveBills() = runTest {
        val blinkitConnector = RecordingComparisonConnector(
            platformId = PlatformId.BLINKIT,
            liveBill = CartQuote(
                platformId = PlatformId.BLINKIT,
                status = QuoteStatus.READY,
                quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
                itemSubtotalPaise = 8000L,
                mrpTotalPaise = 9000L,
                fees = CartFees(deliveryPaise = 2500L, handlingPaise = 400L, smallCartPaise = 1500L),
                netPayablePaise = 12400L,
                etaMinutes = 10,
                checkout = CartCheckoutInfo(true, AppHandoffSupport.DIRECT_CART),
            ),
        )
        val instamartConnector = RecordingComparisonConnector(
            platformId = PlatformId.INSTAMART,
            searchOffers = listOf(
                StoreOffer(
                    platformId = PlatformId.INSTAMART,
                    catalogId = "im-milk",
                    title = "Amul Taaza 500ml",
                    pricePaise = 8000L,
                    mrpPaise = 9000L,
                    inStock = true,
                    cartHandle = ProviderCartHandle.Instamart("p1", "i1", "s1", "st1"),
                ),
            ),
        )

        val useCase = BasketComparisonUseCase(
            connectors = mapOf(
                PlatformId.BLINKIT to blinkitConnector,
                PlatformId.INSTAMART to instamartConnector,
            ),
            configsByPlatform = mapOf(
                PlatformId.BLINKIT to configFor(
                    PlatformId.BLINKIT,
                    CartTransferMode.SHARE_CART_DEEPLINK,
                    FeeSlabs(9900, 19900, 2500, 9900, 1500, 400),
                ),
                PlatformId.INSTAMART to configFor(
                    PlatformId.INSTAMART,
                    CartTransferMode.SERVER_REST,
                    FeeSlabs(9900, 19900, 3000, 9900, 2000, 500),
                ),
            ),
            matchClient = object : MatchServiceClient {
                override suspend fun cluster(
                    query: String,
                    itemsByPlatform: Map<PlatformId, List<AnonymizedMatchItem>>,
                ): MatchClusterOutcome = MatchClusterOutcome(emptyList(), MatchFreshness.UNMERGED_LOCAL)

                override suspend fun resolve(
                    targetPlatforms: List<PlatformId>,
                    items: List<ResolveItemRequest>,
                ): List<ResolveItemOutcome> = listOf(
                    ResolveItemOutcome(
                        sourcePlatformId = PlatformId.BLINKIT,
                        sourceCatalogId = "bk-milk",
                        resolvedCatalogIds = mapOf(PlatformId.INSTAMART to "im-milk"),
                        needsSearchPlatforms = listOf(PlatformId.INSTAMART),
                        normalizedSearchQuery = "amul taaza 500ml",
                    ),
                )
            },
        )

        val item = BasketItemSpec(
            catalogId = "bk-milk",
            sourcePlatformId = PlatformId.BLINKIT,
            title = "Amul Taaza 500ml",
            quantity = 1,
            unitPricePaise = 8000L,
            mrpPaise = 9000L,
            knownHandlesByPlatform = mapOf(PlatformId.BLINKIT to ProviderCartHandle.Simple("bk-milk")),
        )

        val result = useCase.compare(
            items = listOf(item),
            pin = pin,
            storeContexts = mapOf(
                PlatformId.BLINKIT to StoreContext(PlatformId.BLINKIT, "addr-1", etaMinutes = 10),
                PlatformId.INSTAMART to StoreContext(PlatformId.INSTAMART, "addr-1", etaMinutes = 12),
            ),
        )

        assertFalse(result.isPartial)
        assertEquals(0, instamartConnector.syncCartCalls)
        assertEquals(0, instamartConnector.readCartCalls)
        assertEquals(0, instamartConnector.revertCartCalls)
        assertEquals(0, blinkitConnector.syncCartCalls)

        val blinkitQuote = requireNotNull(result.quotesByPlatform[PlatformId.BLINKIT])
        assertEquals(QuoteFreshness.LIVE_CART_BILL, blinkitQuote.quoteFreshness)
        assertEquals(19900L, blinkitQuote.freeDeliveryThresholdPaise)
        assertEquals(11900L, blinkitQuote.amountToFreeDeliveryPaise)

        val instamartQuote = requireNotNull(result.quotesByPlatform[PlatformId.INSTAMART])
        assertEquals(QuoteFreshness.LIVE_ITEMS_EST, instamartQuote.quoteFreshness)
        assertEquals(3000L, instamartQuote.fees.deliveryPaise)
        assertEquals(2000L, instamartQuote.fees.smallCartPaise)
        assertEquals(500L, instamartQuote.fees.handlingPaise)
        assertEquals(13500L, instamartQuote.netPayablePaise)
        assertEquals(11900L, instamartQuote.amountToFreeDeliveryPaise)
        assertEquals(PlatformId.BLINKIT, result.rankedQuotes.first().platformId)
    }

    @Test
    fun excludesOutOfStockKnownOffersAndSumsMissingItemCounts() = runTest {
        val blinkitConnector = RecordingComparisonConnector(
            platformId = PlatformId.BLINKIT,
            liveBill = CartQuote(
                platformId = PlatformId.BLINKIT,
                status = QuoteStatus.READY,
                quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
                itemSubtotalPaise = 5000L,
                mrpTotalPaise = 5500L,
                missingItemsCount = 1,
                netPayablePaise = 5000L,
                checkout = CartCheckoutInfo(true, AppHandoffSupport.DIRECT_CART),
            ),
        )
        val useCase = BasketComparisonUseCase(
            connectors = mapOf(PlatformId.BLINKIT to blinkitConnector),
            configsByPlatform = mapOf(
                PlatformId.BLINKIT to configFor(
                    PlatformId.BLINKIT,
                    CartTransferMode.SHARE_CART_DEEPLINK,
                    FeeSlabs(9900, 19900, 2500, 9900, 1500, 400),
                ),
            ),
            matchClient = object : MatchServiceClient {
                override suspend fun cluster(
                    query: String,
                    itemsByPlatform: Map<PlatformId, List<AnonymizedMatchItem>>,
                ): MatchClusterOutcome = MatchClusterOutcome(emptyList(), MatchFreshness.UNMERGED_LOCAL)

                override suspend fun resolve(
                    targetPlatforms: List<PlatformId>,
                    items: List<ResolveItemRequest>,
                ): List<ResolveItemOutcome> = emptyList()
            },
        )

        val inStockItem = BasketItemSpec(
            catalogId = "bk-in",
            sourcePlatformId = PlatformId.BLINKIT,
            title = "Milk",
            quantity = 1,
            unitPricePaise = 5000L,
            mrpPaise = 5500L,
            knownOffersByPlatform = mapOf(
                PlatformId.BLINKIT to StoreOffer(
                    platformId = PlatformId.BLINKIT,
                    catalogId = "bk-in",
                    title = "Milk",
                    pricePaise = 5000L,
                    mrpPaise = 5500L,
                    inStock = true,
                    cartHandle = ProviderCartHandle.Simple("bk-in"),
                ),
            ),
        )
        val oosItem = BasketItemSpec(
            catalogId = "bk-oos",
            sourcePlatformId = PlatformId.BLINKIT,
            title = "Eggs",
            quantity = 1,
            unitPricePaise = 7000L,
            mrpPaise = 7500L,
            knownOffersByPlatform = mapOf(
                PlatformId.BLINKIT to StoreOffer(
                    platformId = PlatformId.BLINKIT,
                    catalogId = "bk-oos",
                    title = "Eggs",
                    pricePaise = 7000L,
                    mrpPaise = 7500L,
                    inStock = false,
                    cartHandle = ProviderCartHandle.Simple("bk-oos"),
                ),
            ),
        )

        val result = useCase.compare(
            items = listOf(inStockItem, oosItem),
            pin = pin,
            storeContexts = mapOf(PlatformId.BLINKIT to StoreContext(PlatformId.BLINKIT, "addr-1")),
        )
        val quote = requireNotNull(result.quotesByPlatform[PlatformId.BLINKIT])
        assertEquals(QuoteStatus.PARTIAL_OOS, quote.status)
        assertEquals(2, quote.missingItemsCount)
    }

    @Test
    fun returnsPartialQuotesWhenOneStoreTimesOut() = runTest {
        val fastConnector = RecordingComparisonConnector(
            platformId = PlatformId.BBNOW,
            searchOffers = listOf(
                StoreOffer(
                    platformId = PlatformId.BBNOW,
                    catalogId = "bb-1",
                    title = "Bread",
                    pricePaise = 25000L,
                    mrpPaise = 26000L,
                    inStock = true,
                    cartHandle = ProviderCartHandle.Simple("bb-1"),
                ),
            ),
        )
        val slowConnector = RecordingComparisonConnector(
            platformId = PlatformId.INSTAMART,
            searchDelayMs = 500L,
        )

        val useCase = BasketComparisonUseCase(
            connectors = mapOf(
                PlatformId.BBNOW to fastConnector,
                PlatformId.INSTAMART to slowConnector,
            ),
            configsByPlatform = mapOf(
                PlatformId.BBNOW to configFor(
                    PlatformId.BBNOW,
                    CartTransferMode.SERVER_REST,
                    FeeSlabs(9900, 19900, 2000, 9900, 1000, 400),
                ),
                PlatformId.INSTAMART to configFor(
                    PlatformId.INSTAMART,
                    CartTransferMode.SERVER_REST,
                    FeeSlabs(9900, 19900, 3000, 9900, 2000, 500),
                ),
            ),
            matchClient = object : MatchServiceClient {
                override suspend fun cluster(
                    query: String,
                    itemsByPlatform: Map<PlatformId, List<AnonymizedMatchItem>>,
                ): MatchClusterOutcome = MatchClusterOutcome(emptyList(), MatchFreshness.UNMERGED_LOCAL)

                override suspend fun resolve(
                    targetPlatforms: List<PlatformId>,
                    items: List<ResolveItemRequest>,
                ): List<ResolveItemOutcome> = emptyList()
            },
            perStoreTimeoutMs = 50L,
        )

        val result = useCase.compare(
            items = listOf(
                BasketItemSpec("bb-1", PlatformId.BBNOW, "Bread", quantity = 1, unitPricePaise = 25000L, mrpPaise = 26000L),
            ),
            pin = pin,
            storeContexts = mapOf(
                PlatformId.BBNOW to StoreContext(PlatformId.BBNOW, "addr-1"),
                PlatformId.INSTAMART to StoreContext(PlatformId.INSTAMART, "addr-1"),
            ),
        )

        assertTrue(result.isPartial)
        assertTrue(result.timedOutOrFailedPlatforms.containsKey(PlatformId.INSTAMART))
        val bbQuote = requireNotNull(result.quotesByPlatform[PlatformId.BBNOW])
        assertEquals(0L, bbQuote.fees.deliveryPaise)
        assertEquals(0L, bbQuote.fees.smallCartPaise)
        assertEquals(0L, bbQuote.amountToFreeDeliveryPaise)
        assertEquals(25400L, bbQuote.netPayablePaise)
    }

    private fun configFor(
        platformId: PlatformId,
        cartTransferMode: CartTransferMode,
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
            cartTransferMode = cartTransferMode,
            appHandoffSupport = AppHandoffSupport.HOME_WITH_TIP,
        ),
        feeSlabs = feeSlabs,
        rateLimits = RateLimits(2, 60_000, 600_000),
        authSignals = AuthSignals(),
        deepLinks = DeepLinks(fallbackWebUrl = "https://example.com/cart"),
    )

    private class RecordingComparisonConnector(
        override val platformId: PlatformId,
        private val searchOffers: List<StoreOffer> = emptyList(),
        private val searchDelayMs: Long = 0L,
        private val liveBill: CartQuote? = null,
    ) : StoreConnector {
        var syncCartCalls = 0
        var readCartCalls = 0
        var revertCartCalls = 0

        override suspend fun checkServiceabilityAndEta(pin: DeliveryPin): StoreContext =
            StoreContext(platformId, pin.addressId)

        override suspend fun search(query: String, context: StoreContext, pin: DeliveryPin): List<StoreOffer> {
            if (searchDelayMs > 0L) delay(searchDelayMs)
            return searchOffers
        }

        override suspend fun fetchLiveBill(
            items: List<DesiredCartItem>,
            account: AccountPreferences,
            context: StoreContext,
            pin: DeliveryPin,
        ): CartQuote? = liveBill

        override suspend fun readExistingCart(context: StoreContext, pin: DeliveryPin): List<PreExistingCartItem> {
            readCartCalls++
            return emptyList()
        }

        override suspend fun syncCheckoutCart(
            items: List<DesiredCartItem>,
            policy: PreExistingCartPolicy,
            ledger: ShadowCartLedger?,
            context: StoreContext,
            pin: DeliveryPin,
        ): CheckoutSyncResult {
            syncCartCalls++
            return CheckoutSyncResult(synced = true)
        }

        override suspend fun revertShadowCart(
            ledger: ShadowCartLedger,
            context: StoreContext,
            pin: DeliveryPin,
        ): Boolean {
            revertCartCalls++
            return true
        }

        override fun buildCheckoutHandoff(
            syncResult: CheckoutSyncResult,
            context: StoreContext,
        ): CheckoutHandoffDescriptor = CheckoutHandoffDescriptor(
            platformId = platformId,
            checkoutUrl = "https://example.com/cart",
            appHandoffSupport = AppHandoffSupport.HOME_WITH_TIP,
        )

        override suspend fun signOut() = Unit
    }
}
