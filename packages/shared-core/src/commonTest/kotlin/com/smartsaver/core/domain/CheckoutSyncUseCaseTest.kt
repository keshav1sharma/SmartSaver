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
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.DeepLinks
import com.smartsaver.core.model.FeeSlabs
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.PreExistingCartPolicy
import com.smartsaver.core.model.ProviderCapabilities
import com.smartsaver.core.model.ProviderCartHandle
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.RateLimits
import com.smartsaver.core.model.ShadowCartLedger
import com.smartsaver.core.model.ShadowCartState
import com.smartsaver.core.model.WarmMode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CheckoutSyncUseCaseTest {

    private val pin = DeliveryPin(
        addressId = "addr-1",
        label = "Home",
        lat = 12.9716,
        lng = 77.5946,
        pincode = "560001",
    )

    private val sampleItem = DesiredCartItem(
        catalogId = "im-1",
        title = "Milk 500ml",
        quantity = 2,
        unitPricePaise = 2800L,
        mrpPaise = 2900L,
        cartHandle = ProviderCartHandle.Instamart("p1", "i1", "s1", "st1"),
    )

    @Test
    fun refusesToSyncOrWipeEmptyLaneWithoutTouchingConnector() = runTest {
        val connector = RecordingSyncConnector(PlatformId.INSTAMART)
        val ledgerStore = InMemoryShadowCartLedgerStore()
        val useCase = CheckoutSyncUseCase(
            connectors = mapOf(PlatformId.INSTAMART to connector),
            configsByPlatform = mapOf(PlatformId.INSTAMART to configFor(PlatformId.INSTAMART, CartTransferMode.SERVER_REST)),
            ledgerStore = ledgerStore,
        )

        val outcome = useCase.syncSingleLane(
            basketId = "b-1",
            platformId = PlatformId.INSTAMART,
            items = emptyList(),
            context = StoreContext(PlatformId.INSTAMART, "addr-1"),
            pin = pin,
        )

        assertIs<CheckoutSyncOutcome.RefusedEmptyLane>(outcome)
        assertEquals(0, connector.readCartCalls)
        assertEquals(0, connector.syncCartCalls)
    }

    @Test
    fun promptsExistingCartConflictBeforeMutatingRestStoreAndRecoversPendingReverts() = runTest {
        val existing = listOf(PreExistingCartItem("old-1", "Existing Bread", 1))
        val connector = RecordingSyncConnector(
            platformId = PlatformId.INSTAMART,
            existingItems = existing,
            failSyncWith = RuntimeException("Network dropped mid-sync"),
        )
        val ledgerStore = InMemoryShadowCartLedgerStore()
        val context = StoreContext(PlatformId.INSTAMART, "addr-1")
        val useCase = CheckoutSyncUseCase(
            connectors = mapOf(PlatformId.INSTAMART to connector),
            configsByPlatform = mapOf(PlatformId.INSTAMART to configFor(PlatformId.INSTAMART, CartTransferMode.SERVER_REST)),
            ledgerStore = ledgerStore,
        )

        val conflict = useCase.syncSingleLane(
            basketId = "b-1",
            platformId = PlatformId.INSTAMART,
            items = listOf(sampleItem),
            context = context,
            pin = pin,
            policy = null,
        )
        assertIs<CheckoutSyncOutcome.ExistingCartConflict>(conflict)
        assertEquals(existing, conflict.existingItems)
        assertEquals(0, connector.syncCartCalls)

        val failedSync = useCase.syncSingleLane(
            basketId = "b-1",
            platformId = PlatformId.INSTAMART,
            items = listOf(sampleItem),
            context = context,
            pin = pin,
            policy = PreExistingCartPolicy.REPLACED,
        )
        assertIs<CheckoutSyncOutcome.Failed>(failedSync)
        assertEquals(ShadowCartState.PENDING_REVERT, ledgerStore.get("b-1", PlatformId.INSTAMART)?.state)

        val freshUseCase = CheckoutSyncUseCase(
            connectors = mapOf(PlatformId.INSTAMART to connector),
            configsByPlatform = mapOf(PlatformId.INSTAMART to configFor(PlatformId.INSTAMART, CartTransferMode.SERVER_REST)),
            ledgerStore = ledgerStore,
        )
        val report = freshUseCase.recoverPendingReverts(mapOf(PlatformId.INSTAMART to context), pin)
        assertEquals(1, report.revertedLedgers.size)
        assertTrue(report.failedLedgers.isEmpty())
        assertEquals(1, connector.revertCalls)
        assertEquals(ShadowCartState.REVERTED, ledgerStore.get("b-1", PlatformId.INSTAMART)?.state)
    }

    @Test
    fun routesStatelessPatternsWithoutRemoteCartReadsOrLedgers() = runTest {
        val zeptoConnector = RecordingSyncConnector(
            platformId = PlatformId.ZEPTO,
            syncResult = CheckoutSyncResult(
                synced = true,
                localStoragePayload = mapOf("cart" to "{}"),
            ),
        )
        val blinkitConnector = RecordingSyncConnector(
            platformId = PlatformId.BLINKIT,
            syncResult = CheckoutSyncResult(
                synced = true,
                shareCartUrl = "https://blinkit.com/share/cart/abc",
            ),
        )
        val ledgerStore = InMemoryShadowCartLedgerStore()
        val useCase = CheckoutSyncUseCase(
            connectors = mapOf(
                PlatformId.ZEPTO to zeptoConnector,
                PlatformId.BLINKIT to blinkitConnector,
            ),
            configsByPlatform = mapOf(
                PlatformId.ZEPTO to configFor(PlatformId.ZEPTO, CartTransferMode.LOCAL_STORAGE_PRELOAD),
                PlatformId.BLINKIT to configFor(PlatformId.BLINKIT, CartTransferMode.SHARE_CART_DEEPLINK),
            ),
            ledgerStore = ledgerStore,
        )

        val zeptoOutcome = useCase.syncSingleLane(
            basketId = "b-2",
            platformId = PlatformId.ZEPTO,
            items = listOf(sampleItem),
            context = StoreContext(PlatformId.ZEPTO, "addr-1"),
            pin = pin,
        )
        val blinkitOutcome = useCase.syncSingleLane(
            basketId = "b-2",
            platformId = PlatformId.BLINKIT,
            items = listOf(sampleItem),
            context = StoreContext(PlatformId.BLINKIT, "addr-1"),
            pin = pin,
        )

        assertIs<CheckoutSyncOutcome.Synced>(zeptoOutcome)
        assertNull(zeptoOutcome.ledger)
        assertEquals(0, zeptoConnector.readCartCalls)
        assertEquals(1, zeptoConnector.syncCartCalls)

        assertIs<CheckoutSyncOutcome.Synced>(blinkitOutcome)
        assertNull(blinkitOutcome.ledger)
        assertEquals(0, blinkitConnector.readCartCalls)
        assertEquals(1, blinkitConnector.syncCartCalls)
        assertTrue(ledgerStore.getPendingReverts().isEmpty())
    }

    private fun configFor(platformId: PlatformId, mode: CartTransferMode) = ProviderConfig(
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
            cartTransferMode = mode,
            appHandoffSupport = AppHandoffSupport.DIRECT_CART,
        ),
        feeSlabs = FeeSlabs(9900, 19900, 2500, 9900, 1500, 400),
        rateLimits = RateLimits(2, 60_000, 600_000),
        authSignals = AuthSignals(),
        deepLinks = DeepLinks(fallbackWebUrl = "https://example.com/cart"),
    )

    private class InMemoryShadowCartLedgerStore : ShadowCartLedgerStore {
        private val rows = mutableMapOf<Pair<String, PlatformId>, ShadowCartLedger>()
        override fun save(ledger: ShadowCartLedger) {
            rows[ledger.basketId to ledger.platformId] = ledger
        }

        override fun get(basketId: String, platformId: PlatformId): ShadowCartLedger? =
            rows[basketId to platformId]

        override fun getPendingReverts(): List<ShadowCartLedger> =
            rows.values.filter { it.state == ShadowCartState.SYNCING || it.state == ShadowCartState.PENDING_REVERT }
    }

    private class RecordingSyncConnector(
        override val platformId: PlatformId,
        private val existingItems: List<PreExistingCartItem> = emptyList(),
        private val syncResult: CheckoutSyncResult = CheckoutSyncResult(synced = true),
        private val failSyncWith: Throwable? = null,
    ) : StoreConnector {
        var readCartCalls = 0
        var syncCartCalls = 0
        var revertCalls = 0

        override suspend fun checkServiceabilityAndEta(pin: DeliveryPin): StoreContext =
            StoreContext(platformId, pin.addressId)

        override suspend fun search(query: String, context: StoreContext, pin: DeliveryPin): List<StoreOffer> = emptyList()

        override suspend fun fetchLiveBill(
            items: List<DesiredCartItem>,
            account: AccountPreferences,
            context: StoreContext,
            pin: DeliveryPin,
        ): CartQuote? = null

        override suspend fun readExistingCart(context: StoreContext, pin: DeliveryPin): List<PreExistingCartItem> {
            readCartCalls++
            return existingItems
        }

        override suspend fun syncCheckoutCart(
            items: List<DesiredCartItem>,
            policy: PreExistingCartPolicy,
            ledger: ShadowCartLedger?,
            context: StoreContext,
            pin: DeliveryPin,
        ): CheckoutSyncResult {
            syncCartCalls++
            failSyncWith?.let { throw it }
            return syncResult
        }

        override suspend fun revertShadowCart(
            ledger: ShadowCartLedger,
            context: StoreContext,
            pin: DeliveryPin,
        ): Boolean {
            revertCalls++
            return true
        }

        override fun buildCheckoutHandoff(
            syncResult: CheckoutSyncResult,
            context: StoreContext,
        ): CheckoutHandoffDescriptor = CheckoutHandoffDescriptor(
            platformId = platformId,
            checkoutUrl = "https://example.com/cart",
            appHandoffSupport = AppHandoffSupport.DIRECT_CART,
        )

        override suspend fun signOut() = Unit
    }
}
