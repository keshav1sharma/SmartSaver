package com.smartsaver.core.domain

import com.smartsaver.core.model.AddressSyncMode
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.AuthSignals
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.DeepLinks
import com.smartsaver.core.model.FeeSlabs
import com.smartsaver.core.model.HandoffStatus
import com.smartsaver.core.model.OrderDetectionHandoff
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
import kotlin.test.assertTrue

class OrderDetectionPollerTest {

    @Test
    fun neverPollsStoresWithSupportsOrderHistoryFalse() = runTest {
        val store = InMemoryOrderDetectionStore()
        val fetcher = FakeOrderHistoryFetcher()
        val poller = OrderDetectionPoller(
            configsByPlatform = mapOf(
                PlatformId.AMAZON_NOW to configFor(PlatformId.AMAZON_NOW, supportsOrderHistory = false),
                PlatformId.BBNOW to configFor(PlatformId.BBNOW, supportsOrderHistory = false),
            ),
            orderHistoryFetcher = fetcher,
            store = store,
            clockEpochMs = { 1_000_000L },
        )

        val snapshot = HandoffLaneSnapshot(expectedSubtotalPaise = 20000L, expectedPayablePaise = 20000L)
        assertNull(poller.beginHandoff("h-amz", PlatformId.AMAZON_NOW, "b-1", snapshot))
        assertNull(poller.beginHandoff("h-bb", PlatformId.BBNOW, "b-2", snapshot))

        val amazonHandoff = OrderDetectionHandoff(
            handoffId = "h-amz-direct",
            platformId = PlatformId.AMAZON_NOW,
            basketId = "b-1",
            baselineOrderId = null,
            handoffStartedAt = 1_000_000L,
            handoffLaneSnapshotJson = "{}",
        )
        val bbHandoff = OrderDetectionHandoff(
            handoffId = "h-bb-direct",
            platformId = PlatformId.BBNOW,
            basketId = "b-2",
            baselineOrderId = null,
            handoffStartedAt = 1_000_000L,
            handoffLaneSnapshotJson = "{}",
        )

        assertIs<OrderDetectionResult.Unsupported>(poller.poll(amazonHandoff))
        assertIs<OrderDetectionResult.Unsupported>(poller.poll(bbHandoff))
        assertEquals(0, fetcher.fetchCount)
        assertTrue(store.handoffs.isEmpty())
    }

    @Test
    fun classifiesRecordedOrderAndComputesRealizedSavingsAgainstRunnerUp() = runTest {
        var now = 1_000_000L
        val store = InMemoryOrderDetectionStore()
        val fetcher = FakeOrderHistoryFetcher(
            latestOrder = OrderHistoryEntry(
                externalOrderId = "ord-100",
                platformId = PlatformId.BLINKIT,
                placedAtEpochMs = now - 60_000L,
                paidPaise = 18000L,
            ),
        )
        val poller = OrderDetectionPoller(
            configsByPlatform = mapOf(
                PlatformId.BLINKIT to configFor(PlatformId.BLINKIT, supportsOrderHistory = true),
            ),
            orderHistoryFetcher = fetcher,
            store = store,
            clockEpochMs = { now },
        )

        val expectedItems = listOf(
            OrderItemSnapshot("milk-1", "Amul Taaza 1L", 2, 7000L, canonicalSkuId = "sku-milk"),
            OrderItemSnapshot("bread-1", "Whole Wheat Bread", 1, 5000L, canonicalSkuId = "sku-bread"),
        )
        val handoff = poller.beginHandoff(
            handoffId = "h-1",
            platformId = PlatformId.BLINKIT,
            basketId = "b-1",
            laneSnapshot = HandoffLaneSnapshot(
                expectedSubtotalPaise = 19000L,
                expectedPayablePaise = 19500L,
                runnerUpPayablePaise = 23500L,
                items = expectedItems,
            ),
        )
        assertNotNull(handoff)
        assertEquals("ord-100", handoff.baselineOrderId)
        assertEquals(HandoffStatus.POLLING, handoff.status)
        assertEquals(handoff, store.getHandoff("h-1"))

        now += 120_000L
        fetcher.latestOrder = OrderHistoryEntry(
            externalOrderId = "ord-101",
            platformId = PlatformId.BLINKIT,
            placedAtEpochMs = now - 10_000L,
            paidPaise = 19200L,
            items = expectedItems,
        )

        val result = poller.poll(handoff)
        val recorded = assertIs<OrderDetectionResult.Recorded>(result)
        assertEquals(OrderClassification.RECORDED, recorded.record.classification)
        assertEquals(4300L, recorded.record.estimatedSavingsPaise)
        assertEquals(1.0, recorded.record.valueCoverageRatio)
        assertEquals(HandoffStatus.RESOLVED, recorded.handoff.status)
        assertEquals(HandoffStatus.RESOLVED, store.getHandoff("h-1")?.status)
        assertEquals(1, store.getRecordedOrders().size)
    }

    @Test
    fun classifiesOutsideWhenOverlapOrTimeWindowFails() = runTest {
        var now = 2_000_000L
        val store = InMemoryOrderDetectionStore()
        val fetcher = FakeOrderHistoryFetcher()
        val poller = OrderDetectionPoller(
            configsByPlatform = mapOf(
                PlatformId.ZEPTO to configFor(PlatformId.ZEPTO, supportsOrderHistory = true),
            ),
            orderHistoryFetcher = fetcher,
            store = store,
            clockEpochMs = { now },
        )

        val handoff = assertNotNull(
            poller.beginHandoff(
                handoffId = "h-out-1",
                platformId = PlatformId.ZEPTO,
                basketId = "b-2",
                laneSnapshot = HandoffLaneSnapshot(
                    expectedSubtotalPaise = 20000L,
                    expectedPayablePaise = 20000L,
                    runnerUpPayablePaise = 25000L,
                    items = listOf(OrderItemSnapshot("rice", "Basmati Rice 1kg", 1, 20000L)),
                ),
            ),
        )

        now += 60_000L
        fetcher.latestOrder = OrderHistoryEntry(
            externalOrderId = "ord-unrelated",
            platformId = PlatformId.ZEPTO,
            placedAtEpochMs = now,
            paidPaise = 9900L,
            items = listOf(OrderItemSnapshot("chips", "Salted Chips", 1, 9900L)),
        )
        val unrelated = assertIs<OrderDetectionResult.Outside>(poller.poll(handoff))
        assertEquals(OrderClassification.OUTSIDE, unrelated.record.classification)
        assertEquals(0L, unrelated.record.estimatedSavingsPaise)

        now += OrderDetectionPoller.DEFAULT_MAX_MATCH_WINDOW_MS + 10_000L
        fetcher.latestOrder = OrderHistoryEntry(
            externalOrderId = "ord-late",
            platformId = PlatformId.ZEPTO,
            placedAtEpochMs = now,
            paidPaise = 20000L,
            items = listOf(OrderItemSnapshot("rice", "Basmati Rice 1kg", 1, 20000L)),
        )
        val late = assertIs<OrderDetectionResult.Outside>(poller.poll(handoff))
        assertEquals(OrderClassification.OUTSIDE, late.record.classification)
        assertEquals(0L, late.record.estimatedSavingsPaise)
    }

    @Test
    fun classifiesPendingBeforeTimeoutAndLowIntentAfterTimeout() = runTest {
        var now = 3_000_000L
        val store = InMemoryOrderDetectionStore()
        val fetcher = FakeOrderHistoryFetcher(
            latestOrder = OrderHistoryEntry(
                externalOrderId = "ord-base",
                platformId = PlatformId.INSTAMART,
                placedAtEpochMs = now - 5_000L,
                paidPaise = 15000L,
            ),
        )
        val poller = OrderDetectionPoller(
            configsByPlatform = mapOf(
                PlatformId.INSTAMART to configFor(PlatformId.INSTAMART, supportsOrderHistory = true),
            ),
            orderHistoryFetcher = fetcher,
            store = store,
            clockEpochMs = { now },
            pollTimeoutMs = 60_000L,
        )

        val handoff = assertNotNull(
            poller.beginHandoff(
                handoffId = "h-pend",
                platformId = PlatformId.INSTAMART,
                basketId = "b-3",
                laneSnapshot = HandoffLaneSnapshot(10000L, 10000L),
            ),
        )

        now += 30_000L
        assertIs<OrderDetectionResult.Pending>(poller.poll(handoff))
        assertEquals(HandoffStatus.POLLING, store.getHandoff("h-pend")?.status)

        now += 30_000L
        val lowIntent = assertIs<OrderDetectionResult.LowIntent>(poller.poll(handoff))
        assertEquals(HandoffStatus.EXPIRED, lowIntent.handoff.status)
        assertEquals(HandoffStatus.EXPIRED, store.getHandoff("h-pend")?.status)
    }

    @Test
    fun aggregatesRealizedSavingsAndRegularsFromRecordedOrdersOnly() {
        val store = InMemoryOrderDetectionStore()
        store.saveDetectedOrder(
            DetectedOrderRecord(
                id = "d-1",
                handoffId = "h-1",
                platformId = PlatformId.BLINKIT,
                externalOrderId = "o-1",
                classification = OrderClassification.RECORDED,
                paidPaise = 15000L,
                estimatedSavingsPaise = 2500L,
                detectedAtEpochMs = 100L,
                items = listOf(
                    OrderItemSnapshot("bk-milk", "Amul Milk 500ml", 2, 2800L, canonicalSkuId = "sku-milk"),
                    OrderItemSnapshot("bk-eggs", "Eggs 6pc", 1, 5400L, canonicalSkuId = "sku-eggs"),
                ),
            ),
        )
        store.saveDetectedOrder(
            DetectedOrderRecord(
                id = "d-2",
                handoffId = "h-2",
                platformId = PlatformId.ZEPTO,
                externalOrderId = "o-2",
                classification = OrderClassification.RECORDED,
                paidPaise = 12000L,
                estimatedSavingsPaise = 1500L,
                detectedAtEpochMs = 200L,
                items = listOf(
                    OrderItemSnapshot("zp-milk", "Amul Milk 500ml", 3, 2700L, canonicalSkuId = "sku-milk"),
                ),
            ),
        )
        store.saveDetectedOrder(
            DetectedOrderRecord(
                id = "d-3",
                handoffId = "h-3",
                platformId = PlatformId.ZEPTO,
                externalOrderId = "o-3",
                classification = OrderClassification.OUTSIDE,
                paidPaise = 9900L,
                estimatedSavingsPaise = 9900L,
                detectedAtEpochMs = 300L,
                items = listOf(
                    OrderItemSnapshot("zp-ice", "Ice Cream", 1, 9900L, canonicalSkuId = "sku-ice"),
                ),
            ),
        )

        val poller = OrderDetectionPoller(
            configsByPlatform = emptyMap(),
            orderHistoryFetcher = FakeOrderHistoryFetcher(),
            store = store,
            clockEpochMs = { 400L },
        )

        val summary = poller.computeRealizedSavingsSummary()
        assertEquals(2, summary.totalRecordedOrders)
        assertEquals(27000L, summary.totalPaidPaise)
        assertEquals(4000L, summary.totalRealizedSavingsPaise)
        assertEquals(listOf("sku-milk", "sku-eggs"), summary.regulars.map { it.skuKey })
        assertEquals(2, summary.regulars[0].orderCount)
        assertEquals(5, summary.regulars[0].totalQuantity)
        assertEquals(PlatformId.ZEPTO, summary.regulars[0].lastPlatformId)
    }

    private fun configFor(platformId: PlatformId, supportsOrderHistory: Boolean) = ProviderConfig(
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
            supportsOrderHistory = supportsOrderHistory,
        ),
        feeSlabs = FeeSlabs(0L, 0L, 0L, 0L, 0L, 0L),
        rateLimits = RateLimits(2, 60_000L, 600_000L),
        authSignals = AuthSignals(),
        deepLinks = DeepLinks(),
    )

    private class FakeOrderHistoryFetcher(
        var latestOrder: OrderHistoryEntry? = null,
    ) : OrderHistoryFetcher {
        var fetchCount = 0

        override suspend fun fetchLatestOrder(platformId: PlatformId): OrderHistoryEntry? {
            fetchCount++
            return latestOrder?.takeIf { it.platformId == platformId }
        }
    }

    private class InMemoryOrderDetectionStore : OrderDetectionStore {
        val handoffs = mutableMapOf<String, OrderDetectionHandoff>()
        val orders = mutableMapOf<String, DetectedOrderRecord>()

        override fun saveHandoff(handoff: OrderDetectionHandoff) {
            handoffs[handoff.handoffId] = handoff
        }

        override fun getHandoff(handoffId: String): OrderDetectionHandoff? = handoffs[handoffId]

        override fun saveDetectedOrder(record: DetectedOrderRecord) {
            orders[record.id] = record
        }

        override fun getRecordedOrders(): List<DetectedOrderRecord> =
            orders.values.filter { it.classification == OrderClassification.RECORDED }
    }
}
