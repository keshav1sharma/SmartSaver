package com.smartsaver.core.domain

import com.smartsaver.core.db.JvmDatabaseDriverFactory
import com.smartsaver.core.db.SmartSaverDatabase
import com.smartsaver.core.model.AddressSyncMode
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.AuthSignals
import com.smartsaver.core.model.Basket
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.DeepLinks
import com.smartsaver.core.model.FeeSlabs
import com.smartsaver.core.model.HandoffStatus
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderCapabilities
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.RateLimits
import com.smartsaver.core.model.WarmMode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SqlDelightOrderAndSnapshotTest {

    @Test
    fun persistsOrderDetectionHandoffAndHydratesRecordedSummaryFromSqlDelight() = runTest {
        val db = SmartSaverDatabase(JvmDatabaseDriverFactory(inMemory = true).createDriver())
        db.smartSaverQueries.upsertBasket("b-1", "blinkit", "hash-1", null)

        var now = 1_000_000L
        val expectedItems = listOf(
            OrderItemSnapshot("bk-milk", "Amul Milk 1L", 2, 7000L, canonicalSkuId = "sku-milk"),
        )
        val fetcher = object : OrderHistoryFetcher {
            var order: OrderHistoryEntry? = OrderHistoryEntry(
                externalOrderId = "ord-base",
                platformId = PlatformId.BLINKIT,
                placedAtEpochMs = now - 5_000L,
                paidPaise = 10000L,
            )

            override suspend fun fetchLatestOrder(platformId: PlatformId): OrderHistoryEntry? = order
        }

        val store = SqlDelightOrderDetectionStore(db)
        val poller = OrderDetectionPoller(
            configsByPlatform = mapOf(PlatformId.BLINKIT to configFor(PlatformId.BLINKIT)),
            orderHistoryFetcher = fetcher,
            store = store,
            clockEpochMs = { now },
        )

        val handoff = assertNotNull(
            poller.beginHandoff(
                handoffId = "h-1",
                platformId = PlatformId.BLINKIT,
                basketId = "b-1",
                laneSnapshot = HandoffLaneSnapshot(
                    expectedSubtotalPaise = 14000L,
                    expectedPayablePaise = 14000L,
                    runnerUpPayablePaise = 16500L,
                    items = expectedItems,
                ),
            ),
        )

        now += 60_000L
        fetcher.order = OrderHistoryEntry(
            externalOrderId = "ord-new",
            platformId = PlatformId.BLINKIT,
            placedAtEpochMs = now - 1_000L,
            paidPaise = 14000L,
            items = expectedItems,
        )

        val result = assertIs<OrderDetectionResult.Recorded>(poller.poll(handoff))
        assertEquals(HandoffStatus.RESOLVED, result.handoff.status)

        val persisted = store.getRecordedOrders()
        assertEquals(1, persisted.size)
        assertEquals(2500L, persisted.single().estimatedSavingsPaise)
        assertEquals(expectedItems, persisted.single().items)

        val summary = poller.computeRealizedSavingsSummary()
        assertEquals(1, summary.totalRecordedOrders)
        assertEquals(14000L, summary.totalPaidPaise)
        assertEquals(2500L, summary.totalRealizedSavingsPaise)
        assertEquals(listOf("sku-milk"), summary.regulars.map { it.skuKey })
    }

    @Test
    fun persistsAndRestoresBasketUndoSnapshotViaSqlDelight() {
        val db = SmartSaverDatabase(JvmDatabaseDriverFactory(inMemory = true).createDriver())
        db.smartSaverQueries.upsertBasket("b-undo", "blinkit", "hash-u", null)

        val snapshotStore = SqlDelightBasketSnapshotStore(db)
        val optimizer = SplitCartOptimizer(
            configsByPlatform = emptyMap(),
            snapshotStore = snapshotStore,
        )

        val original = Basket(basketId = "b-undo", sourcePlatform = PlatformId.BLINKIT)
        val assignments = mapOf("milk" to PlatformId.BLINKIT, "bread" to PlatformId.ZEPTO)
        val captured = optimizer.capturePriorSnapshot(original, assignments)

        assertNotNull(captured.priorAssignmentSnapshotJson)
        assertEquals(captured.priorAssignmentSnapshotJson, snapshotStore.loadPriorAssignmentSnapshot("b-undo"))

        val restored = assertNotNull(optimizer.restorePriorSnapshot(original))
        assertEquals(assignments, restored.restoredAssignments)
        assertNull(restored.basket.priorAssignmentSnapshotJson)
        assertNull(snapshotStore.loadPriorAssignmentSnapshot("b-undo"))
    }

    private fun configFor(platformId: PlatformId) = ProviderConfig(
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
            cartTransferMode = CartTransferMode.SHARE_CART_DEEPLINK,
            appHandoffSupport = AppHandoffSupport.DIRECT_CART,
            supportsOrderHistory = true,
        ),
        feeSlabs = FeeSlabs(0L, 0L, 0L, 0L, 0L, 0L),
        rateLimits = RateLimits(2, 60_000L, 600_000L),
        authSignals = AuthSignals(),
        deepLinks = DeepLinks(),
    )
}
