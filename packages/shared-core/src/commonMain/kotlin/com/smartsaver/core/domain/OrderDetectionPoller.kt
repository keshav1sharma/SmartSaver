package com.smartsaver.core.domain

import com.smartsaver.core.db.SmartSaverDatabase
import com.smartsaver.core.model.HandoffStatus
import com.smartsaver.core.model.OrderDetectionHandoff
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderConfig
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class OrderClassification(val wireName: String) {
    @SerialName("recorded")
    RECORDED("recorded"),

    @SerialName("low_intent")
    LOW_INTENT("low_intent"),

    @SerialName("outside")
    OUTSIDE("outside"),

    @SerialName("pending")
    PENDING("pending");

    companion object {
        fun fromWireName(value: String): OrderClassification? =
            entries.firstOrNull { it.wireName == value }
    }
}

@Serializable
data class OrderItemSnapshot(
    @SerialName("catalog_id") val catalogId: String,
    val title: String,
    val quantity: Int,
    @SerialName("unit_price_paise") val unitPricePaise: Long,
    @SerialName("canonical_sku_id") val canonicalSkuId: String? = null,
)

@Serializable
data class HandoffLaneSnapshot(
    @SerialName("expected_subtotal_paise") val expectedSubtotalPaise: Long,
    @SerialName("expected_payable_paise") val expectedPayablePaise: Long,
    @SerialName("runner_up_payable_paise") val runnerUpPayablePaise: Long? = null,
    val items: List<OrderItemSnapshot> = emptyList(),
)

@Serializable
data class OrderHistoryEntry(
    @SerialName("external_order_id") val externalOrderId: String,
    @SerialName("platform_id") val platformId: PlatformId,
    @SerialName("placed_at_epoch_ms") val placedAtEpochMs: Long,
    @SerialName("paid_paise") val paidPaise: Long,
    val items: List<OrderItemSnapshot> = emptyList(),
)

@Serializable
data class DetectedOrderRecord(
    val id: String,
    @SerialName("handoff_id") val handoffId: String?,
    @SerialName("platform_id") val platformId: PlatformId,
    @SerialName("external_order_id") val externalOrderId: String,
    val classification: OrderClassification,
    @SerialName("value_coverage_ratio") val valueCoverageRatio: Double? = null,
    @SerialName("paid_paise") val paidPaise: Long? = null,
    @SerialName("estimated_savings_paise") val estimatedSavingsPaise: Long? = null,
    @SerialName("detected_at_epoch_ms") val detectedAtEpochMs: Long,
    val items: List<OrderItemSnapshot> = emptyList(),
)

@Serializable
data class RegularSku(
    @SerialName("sku_key") val skuKey: String,
    val title: String,
    @SerialName("order_count") val orderCount: Int,
    @SerialName("total_quantity") val totalQuantity: Int,
    @SerialName("last_ordered_at_epoch_ms") val lastOrderedAtEpochMs: Long,
    @SerialName("last_platform_id") val lastPlatformId: PlatformId,
)

@Serializable
data class RealizedSavingsSummary(
    @SerialName("total_recorded_orders") val totalRecordedOrders: Int,
    @SerialName("total_paid_paise") val totalPaidPaise: Long,
    @SerialName("total_realized_savings_paise") val totalRealizedSavingsPaise: Long,
    val regulars: List<RegularSku>,
)

sealed interface OrderDetectionResult {
    data class Unsupported(val platformId: PlatformId, val reason: String) : OrderDetectionResult
    data class Recorded(val record: DetectedOrderRecord, val handoff: OrderDetectionHandoff) : OrderDetectionResult
    data class Outside(val record: DetectedOrderRecord, val handoff: OrderDetectionHandoff) : OrderDetectionResult
    data class LowIntent(val handoff: OrderDetectionHandoff) : OrderDetectionResult
    data class Pending(val handoff: OrderDetectionHandoff) : OrderDetectionResult
}

interface OrderHistoryFetcher {
    suspend fun fetchLatestOrder(platformId: PlatformId): OrderHistoryEntry?
}

interface OrderDetectionStore {
    fun saveHandoff(handoff: OrderDetectionHandoff)
    fun getHandoff(handoffId: String): OrderDetectionHandoff?
    fun saveDetectedOrder(record: DetectedOrderRecord)
    fun getRecordedOrders(): List<DetectedOrderRecord>
}

class SqlDelightOrderDetectionStore(
    private val database: SmartSaverDatabase,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : OrderDetectionStore {

    override fun saveHandoff(handoff: OrderDetectionHandoff) {
        database.smartSaverQueries.upsertOrderDetectionHandoff(
            handoff_id = handoff.handoffId,
            platform_id = handoff.platformId.wireName,
            basket_id = handoff.basketId,
            baseline_order_id = handoff.baselineOrderId,
            handoff_started_at = handoff.handoffStartedAt,
            handoff_lane_snapshot_json = handoff.handoffLaneSnapshotJson,
            status = handoff.status.name.lowercase(),
        )
    }

    override fun getHandoff(handoffId: String): OrderDetectionHandoff? {
        val row = database.smartSaverQueries.selectOrderDetectionHandoff(handoffId).executeAsOneOrNull()
            ?: return null
        val platformId = PlatformId.fromWireName(row.platform_id) ?: return null
        val status = HandoffStatus.entries.firstOrNull { it.name.equals(row.status, ignoreCase = true) }
            ?: HandoffStatus.POLLING
        return OrderDetectionHandoff(
            handoffId = row.handoff_id,
            platformId = platformId,
            basketId = row.basket_id,
            baselineOrderId = row.baseline_order_id,
            handoffStartedAt = row.handoff_started_at,
            handoffLaneSnapshotJson = row.handoff_lane_snapshot_json,
            status = status,
        )
    }

    override fun saveDetectedOrder(record: DetectedOrderRecord) {
        database.smartSaverQueries.upsertDetectedOrder(
            id = record.id,
            handoff_id = record.handoffId,
            platform_id = record.platformId.wireName,
            external_order_id = record.externalOrderId,
            classification = record.classification.wireName,
            value_coverage_ratio = record.valueCoverageRatio,
            paid_paise = record.paidPaise,
            estimated_savings_paise = record.estimatedSavingsPaise,
            detected_at = record.detectedAtEpochMs,
        )
    }

    override fun getRecordedOrders(): List<DetectedOrderRecord> {
        val snapshotItemsCache = mutableMapOf<String, List<OrderItemSnapshot>>()
        return database.smartSaverQueries.selectRecordedDetectedOrders()
            .executeAsList()
            .mapNotNull { row ->
                val platformId = PlatformId.fromWireName(row.platform_id) ?: return@mapNotNull null
                val classification = OrderClassification.fromWireName(row.classification) ?: return@mapNotNull null
                val items = row.handoff_id?.let { handoffId ->
                    snapshotItemsCache.getOrPut(handoffId) {
                        getHandoff(handoffId)?.let { handoff ->
                            try {
                                json.decodeFromString<HandoffLaneSnapshot>(handoff.handoffLaneSnapshotJson).items
                            } catch (_: Throwable) {
                                emptyList()
                            }
                        } ?: emptyList()
                    }
                } ?: emptyList()
                DetectedOrderRecord(
                    id = row.id,
                    handoffId = row.handoff_id,
                    platformId = platformId,
                    externalOrderId = row.external_order_id,
                    classification = classification,
                    valueCoverageRatio = row.value_coverage_ratio,
                    paidPaise = row.paid_paise,
                    estimatedSavingsPaise = row.estimated_savings_paise,
                    detectedAtEpochMs = row.detected_at,
                    items = items,
                )
            }
    }

    fun getDetectedOrdersForHandoff(handoffId: String): List<DetectedOrderRecord> {
        val handoffSnapshotItems = getHandoff(handoffId)?.let { handoff ->
            try {
                json.decodeFromString<HandoffLaneSnapshot>(handoff.handoffLaneSnapshotJson).items
            } catch (_: Throwable) {
                emptyList()
            }
        } ?: emptyList()

        return database.smartSaverQueries.selectDetectedOrdersForHandoff(handoffId)
            .executeAsList()
            .mapNotNull { row ->
                val platformId = PlatformId.fromWireName(row.platform_id) ?: return@mapNotNull null
                val classification = OrderClassification.fromWireName(row.classification) ?: return@mapNotNull null
                DetectedOrderRecord(
                    id = row.id,
                    handoffId = row.handoff_id,
                    platformId = platformId,
                    externalOrderId = row.external_order_id,
                    classification = classification,
                    valueCoverageRatio = row.value_coverage_ratio,
                    paidPaise = row.paid_paise,
                    estimatedSavingsPaise = row.estimated_savings_paise,
                    detectedAtEpochMs = row.detected_at,
                    items = handoffSnapshotItems,
                )
            }
    }
}

class OrderDetectionPoller(
    private val configsByPlatform: Map<PlatformId, ProviderConfig>,
    private val orderHistoryFetcher: OrderHistoryFetcher,
    private val store: OrderDetectionStore,
    private val clockEpochMs: () -> Long,
    private val pollTimeoutMs: Long = DEFAULT_POLL_TIMEOUT_MS,
    private val maxMatchWindowMs: Long = DEFAULT_MAX_MATCH_WINDOW_MS,
    private val clockSkewToleranceMs: Long = DEFAULT_CLOCK_SKEW_TOLERANCE_MS,
    private val minOverlapRatio: Double = DEFAULT_MIN_OVERLAP_RATIO,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {

    suspend fun beginHandoff(
        handoffId: String,
        platformId: PlatformId,
        basketId: String,
        laneSnapshot: HandoffLaneSnapshot,
    ): OrderDetectionHandoff? {
        if (!supportsOrderHistory(platformId)) {
            return null
        }

        val baselineOrderId = orderHistoryFetcher.fetchLatestOrder(platformId)?.externalOrderId
        val handoff = OrderDetectionHandoff(
            handoffId = handoffId,
            platformId = platformId,
            basketId = basketId,
            baselineOrderId = baselineOrderId,
            handoffStartedAt = clockEpochMs(),
            handoffLaneSnapshotJson = json.encodeToString(laneSnapshot),
            status = HandoffStatus.POLLING,
        )
        store.saveHandoff(handoff)
        return handoff
    }

    suspend fun poll(handoff: OrderDetectionHandoff): OrderDetectionResult {
        if (!supportsOrderHistory(handoff.platformId)) {
            return OrderDetectionResult.Unsupported(
                platformId = handoff.platformId,
                reason = "Order history polling is disabled for ${handoff.platformId.wireName}",
            )
        }

        val now = clockEpochMs()
        val latestOrder = orderHistoryFetcher.fetchLatestOrder(handoff.platformId)

        if (latestOrder == null || latestOrder.externalOrderId == handoff.baselineOrderId) {
            return if (now - handoff.handoffStartedAt >= pollTimeoutMs) {
                val expired = handoff.copy(status = HandoffStatus.EXPIRED)
                store.saveHandoff(expired)
                OrderDetectionResult.LowIntent(expired)
            } else {
                OrderDetectionResult.Pending(handoff)
            }
        }

        val snapshot = decodeLaneSnapshot(handoff.handoffLaneSnapshotJson)
        val withinTimeWindow = latestOrder.placedAtEpochMs >= handoff.handoffStartedAt - clockSkewToleranceMs &&
            latestOrder.placedAtEpochMs <= handoff.handoffStartedAt + maxMatchWindowMs
        val coverageRatio = computeValueCoverageRatio(snapshot.items, latestOrder.items)

        val isRecorded = withinTimeWindow && coverageRatio >= minOverlapRatio
        val classification = if (isRecorded) OrderClassification.RECORDED else OrderClassification.OUTSIDE
        val realizedSavingsPaise = if (isRecorded) {
            snapshot.runnerUpPayablePaise?.let { maxOf(0L, it - latestOrder.paidPaise) } ?: 0L
        } else {
            0L
        }

        val record = DetectedOrderRecord(
            id = "det-${handoff.handoffId}-${latestOrder.externalOrderId}",
            handoffId = handoff.handoffId,
            platformId = handoff.platformId,
            externalOrderId = latestOrder.externalOrderId,
            classification = classification,
            valueCoverageRatio = coverageRatio,
            paidPaise = latestOrder.paidPaise,
            estimatedSavingsPaise = realizedSavingsPaise,
            detectedAtEpochMs = now,
            items = latestOrder.items,
        )
        val resolvedHandoff = handoff.copy(status = HandoffStatus.RESOLVED)
        store.saveDetectedOrder(record)
        store.saveHandoff(resolvedHandoff)

        return if (isRecorded) {
            OrderDetectionResult.Recorded(record, resolvedHandoff)
        } else {
            OrderDetectionResult.Outside(record, resolvedHandoff)
        }
    }

    fun computeRealizedSavingsSummary(
        recordedOrders: List<DetectedOrderRecord> = store.getRecordedOrders(),
        maxRegulars: Int = DEFAULT_MAX_REGULARS,
    ): RealizedSavingsSummary {
        val eligible = recordedOrders.filter { it.classification == OrderClassification.RECORDED }
        val totalPaidPaise = eligible.sumOf { it.paidPaise ?: 0L }
        val totalSavingsPaise = eligible.sumOf { it.estimatedSavingsPaise ?: 0L }

        val statsBySku = mutableMapOf<String, MutableSkuAccumulator>()
        for (order in eligible) {
            for (item in order.items) {
                val key = item.canonicalSkuId ?: item.catalogId
                val acc = statsBySku.getOrPut(key) {
                    MutableSkuAccumulator(
                        skuKey = key,
                        title = item.title,
                        lastOrderedAtEpochMs = order.detectedAtEpochMs,
                        lastPlatformId = order.platformId,
                    )
                }
                acc.orderIds.add(order.externalOrderId)
                acc.totalQuantity += item.quantity
                if (order.detectedAtEpochMs >= acc.lastOrderedAtEpochMs) {
                    acc.lastOrderedAtEpochMs = order.detectedAtEpochMs
                    acc.lastPlatformId = order.platformId
                    acc.title = item.title
                }
            }
        }

        val regulars = statsBySku.values
            .map { acc ->
                RegularSku(
                    skuKey = acc.skuKey,
                    title = acc.title,
                    orderCount = acc.orderIds.size,
                    totalQuantity = acc.totalQuantity,
                    lastOrderedAtEpochMs = acc.lastOrderedAtEpochMs,
                    lastPlatformId = acc.lastPlatformId,
                )
            }
            .sortedWith(
                compareByDescending<RegularSku> { it.orderCount }
                    .thenByDescending { it.totalQuantity }
                    .thenByDescending { it.lastOrderedAtEpochMs },
            )
            .take(maxRegulars)

        return RealizedSavingsSummary(
            totalRecordedOrders = eligible.size,
            totalPaidPaise = totalPaidPaise,
            totalRealizedSavingsPaise = totalSavingsPaise,
            regulars = regulars,
        )
    }

    private fun supportsOrderHistory(platformId: PlatformId): Boolean =
        configsByPlatform[platformId]?.capabilities?.supportsOrderHistory == true

    private fun decodeLaneSnapshot(raw: String): HandoffLaneSnapshot =
        try {
            json.decodeFromString<HandoffLaneSnapshot>(raw)
        } catch (_: Throwable) {
            HandoffLaneSnapshot(expectedSubtotalPaise = 0L, expectedPayablePaise = 0L)
        }

    private fun computeValueCoverageRatio(
        expectedItems: List<OrderItemSnapshot>,
        actualItems: List<OrderItemSnapshot>,
    ): Double {
        if (expectedItems.isEmpty()) return 0.0
        val expectedTotal = expectedItems.sumOf { it.unitPricePaise * it.quantity }
        if (expectedTotal <= 0L) return 0.0

        val actualKeys = actualItems.map { skuKeyOf(it) }.toSet()
        val matchedValue = expectedItems
            .filter { skuKeyOf(it) in actualKeys }
            .sumOf { it.unitPricePaise * it.quantity }

        return matchedValue.toDouble() / expectedTotal.toDouble()
    }

    private fun skuKeyOf(item: OrderItemSnapshot): String =
        (item.canonicalSkuId ?: item.catalogId).lowercase()

    private class MutableSkuAccumulator(
        val skuKey: String,
        var title: String,
        var lastOrderedAtEpochMs: Long,
        var lastPlatformId: PlatformId,
        val orderIds: MutableSet<String> = mutableSetOf(),
        var totalQuantity: Int = 0,
    )

    companion object {
        const val DEFAULT_POLL_TIMEOUT_MS = 30 * 60 * 1_000L
        const val DEFAULT_MAX_MATCH_WINDOW_MS = 60 * 60 * 1_000L
        const val DEFAULT_CLOCK_SKEW_TOLERANCE_MS = 60 * 1_000L
        const val DEFAULT_MIN_OVERLAP_RATIO = 0.5
        const val DEFAULT_MAX_REGULARS = 20
    }
}
