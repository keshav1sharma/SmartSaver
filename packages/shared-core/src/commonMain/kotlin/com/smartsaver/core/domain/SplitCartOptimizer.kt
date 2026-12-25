package com.smartsaver.core.domain

import com.smartsaver.core.connectors.AccountPreferences
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.DesiredCartItem
import com.smartsaver.core.connectors.StoreConnector
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.connectors.StoreOffer
import com.smartsaver.core.db.SmartSaverDatabase
import com.smartsaver.core.model.Basket
import com.smartsaver.core.model.CartCheckoutInfo
import com.smartsaver.core.model.CartFees
import com.smartsaver.core.model.CartLineItem
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.FeeSlabs
import com.smartsaver.core.model.MatchType
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.QuoteFreshness
import com.smartsaver.core.model.QuoteStatus
import com.smartsaver.core.model.SplitCartPlan
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class BasketAssignmentSnapshot(
    @SerialName("basket_id") val basketId: String,
    val assignments: Map<String, PlatformId?>,
)

@Serializable
data class BasketUndoResult(
    val basket: Basket,
    val restoredAssignments: Map<String, PlatformId?>,
)

interface BasketSnapshotStore {
    fun savePriorAssignmentSnapshot(basketId: String, snapshotJson: String?)
    fun loadPriorAssignmentSnapshot(basketId: String): String?
}

class SqlDelightBasketSnapshotStore(
    private val database: SmartSaverDatabase,
) : BasketSnapshotStore {
    override fun savePriorAssignmentSnapshot(basketId: String, snapshotJson: String?) {
        val existing = database.smartSaverQueries.selectBasket(basketId).executeAsOneOrNull()
        database.smartSaverQueries.upsertBasket(
            basket_id = basketId,
            source_platform = existing?.source_platform,
            source_cart_hash = existing?.source_cart_hash,
            prior_assignment_snapshot_json = snapshotJson,
        )
    }

    override fun loadPriorAssignmentSnapshot(basketId: String): String? =
        database.smartSaverQueries.selectBasket(basketId).executeAsOneOrNull()?.prior_assignment_snapshot_json
}

class SplitCartOptimizer(
    private val configsByPlatform: Map<PlatformId, ProviderConfig>,
    private val connectors: Map<PlatformId, StoreConnector> = emptyMap(),
    private val minSavingsFloorPaise: Long = DEFAULT_MIN_SAVINGS_FLOOR_PAISE,
    private val snapshotStore: BasketSnapshotStore? = null,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {

    suspend fun optimize(
        items: List<BasketItemSpec>,
        candidatePlatforms: List<PlatformId>,
        singleStoreQuotes: Map<PlatformId, CartQuote> = emptyMap(),
        storeContexts: Map<PlatformId, StoreContext> = emptyMap(),
        accountPreferences: Map<PlatformId, AccountPreferences> = emptyMap(),
        pin: DeliveryPin? = null,
        verifyLiveLegs: Boolean = false,
    ): SplitCartPlan? {
        val eligiblePlatforms = candidatePlatforms
            .distinct()
            .filter { it in configsByPlatform }
            .take(MAX_CANDIDATE_STORES)

        if (items.size < 2 || eligiblePlatforms.size < 2) {
            return null
        }

        val bestSingleBaseline = resolveBestSingleStoreBaseline(
            items = items,
            eligiblePlatforms = eligiblePlatforms,
            singleStoreQuotes = singleStoreQuotes,
            storeContexts = storeContexts,
        ) ?: return null

        var bestPlan: SplitCartPlan? = null

        for (i in eligiblePlatforms.indices) {
            for (j in i + 1 until eligiblePlatforms.size) {
                val first = eligiblePlatforms[i]
                val second = eligiblePlatforms[j]
                val candidate = evaluatePair(
                    items = items,
                    firstPlatform = first,
                    secondPlatform = second,
                    storeContexts = storeContexts,
                    bestSinglePayablePaise = bestSingleBaseline.netPayablePaise,
                ) ?: continue

                if (candidate.blockerSubstitutes.size > bestSingleBaseline.missingItemsCount) {
                    continue
                }

                if (candidate.savingsVsBestSinglePaise < minSavingsFloorPaise) {
                    continue
                }

                if (bestPlan == null || candidate.combinedPayablePaise < bestPlan.combinedPayablePaise) {
                    bestPlan = candidate
                }
            }
        }

        val winningPlan = bestPlan ?: return null

        if (!verifyLiveLegs || pin == null || connectors.isEmpty()) {
            return winningPlan
        }

        val verifiedPlan = rebillStatelessLegs(
            plan = winningPlan,
            items = items,
            storeContexts = storeContexts,
            accountPreferences = accountPreferences,
            pin = pin,
            bestSinglePayablePaise = bestSingleBaseline.netPayablePaise,
        )

        return if (verifiedPlan.savingsVsBestSinglePaise >= minSavingsFloorPaise) {
            verifiedPlan
        } else {
            null
        }
    }

    fun capturePriorSnapshot(
        basket: Basket,
        currentAssignments: Map<String, PlatformId?>,
    ): Basket {
        val snapshotJson = encodeAssignmentSnapshot(
            BasketAssignmentSnapshot(
                basketId = basket.basketId,
                assignments = currentAssignments,
            ),
        )
        snapshotStore?.savePriorAssignmentSnapshot(basket.basketId, snapshotJson)
        return basket.copy(priorAssignmentSnapshotJson = snapshotJson)
    }

    fun restorePriorSnapshot(basket: Basket): BasketUndoResult? {
        val rawSnapshot = basket.priorAssignmentSnapshotJson
            ?: snapshotStore?.loadPriorAssignmentSnapshot(basket.basketId)
            ?: return null
        val decoded = decodeAssignmentSnapshot(rawSnapshot) ?: return null
        snapshotStore?.savePriorAssignmentSnapshot(basket.basketId, null)
        return BasketUndoResult(
            basket = basket.copy(priorAssignmentSnapshotJson = null),
            restoredAssignments = decoded.assignments,
        )
    }

    fun encodeAssignmentSnapshot(snapshot: BasketAssignmentSnapshot): String =
        json.encodeToString(snapshot)

    fun decodeAssignmentSnapshot(snapshotJson: String): BasketAssignmentSnapshot? =
        try {
            json.decodeFromString<BasketAssignmentSnapshot>(snapshotJson)
        } catch (_: Throwable) {
            null
        }

    private fun evaluatePair(
        items: List<BasketItemSpec>,
        firstPlatform: PlatformId,
        secondPlatform: PlatformId,
        storeContexts: Map<PlatformId, StoreContext>,
        bestSinglePayablePaise: Long,
    ): SplitCartPlan? {
        val firstConfig = configsByPlatform[firstPlatform] ?: return null
        val secondConfig = configsByPlatform[secondPlatform] ?: return null
        val firstContext = storeContexts[firstPlatform]
        val secondContext = storeContexts[secondPlatform]

        val firstItems = mutableListOf<DesiredCartItem>()
        val secondItems = mutableListOf<DesiredCartItem>()
        val blockerSubstitutes = mutableListOf<String>()

        for (item in items) {
            val firstOffer = item.knownOffersByPlatform[firstPlatform]?.takeIf { it.inStock }
            val secondOffer = item.knownOffersByPlatform[secondPlatform]?.takeIf { it.inStock }

            when {
                firstOffer == null && secondOffer == null -> {
                    blockerSubstitutes.add(item.title)
                }

                firstOffer != null && secondOffer == null -> {
                    firstItems.add(item.toDesiredCartItem(firstOffer))
                }

                firstOffer == null && secondOffer != null -> {
                    secondItems.add(item.toDesiredCartItem(secondOffer))
                }

                firstOffer != null && secondOffer != null -> {
                    val chooseFirst = when {
                        firstOffer.pricePaise < secondOffer.pricePaise -> true
                        secondOffer.pricePaise < firstOffer.pricePaise -> false
                        else -> (firstContext?.etaMinutes ?: Int.MAX_VALUE) <=
                            (secondContext?.etaMinutes ?: Int.MAX_VALUE)
                    }
                    if (chooseFirst) {
                        firstItems.add(item.toDesiredCartItem(firstOffer))
                    } else {
                        secondItems.add(item.toDesiredCartItem(secondOffer))
                    }
                }
            }
        }

        if (firstItems.isEmpty() || secondItems.isEmpty()) {
            return null
        }

        val firstQuote = estimateLegQuote(firstPlatform, firstItems, firstConfig, firstContext)
        val secondQuote = estimateLegQuote(secondPlatform, secondItems, secondConfig, secondContext)

        val firstMinOrder = maxOf(firstConfig.feeSlabs.minOrderPaise, firstContext?.minOrderPaise ?: 0L)
        val secondMinOrder = maxOf(secondConfig.feeSlabs.minOrderPaise, secondContext?.minOrderPaise ?: 0L)

        if (firstQuote.itemSubtotalPaise < firstMinOrder || secondQuote.itemSubtotalPaise < secondMinOrder) {
            return null
        }

        val combinedPayable = firstQuote.netPayablePaise + secondQuote.netPayablePaise
        val savings = bestSinglePayablePaise - combinedPayable
        val maxEta = listOfNotNull(firstQuote.etaMinutes, secondQuote.etaMinutes).maxOrNull()

        return SplitCartPlan(
            legs = listOf(firstQuote, secondQuote),
            verifiedLive = false,
            combinedPayablePaise = combinedPayable,
            savingsVsBestSinglePaise = savings,
            blockerSubstitutes = blockerSubstitutes.distinct(),
            maxEtaMinutes = maxEta,
        )
    }

    private suspend fun rebillStatelessLegs(
        plan: SplitCartPlan,
        items: List<BasketItemSpec>,
        storeContexts: Map<PlatformId, StoreContext>,
        accountPreferences: Map<PlatformId, AccountPreferences>,
        pin: DeliveryPin,
        bestSinglePayablePaise: Long,
    ): SplitCartPlan {
        val offersByPlatformAndCatalogId = mutableMapOf<Pair<PlatformId, String>, StoreOffer>()
        items.forEach { item ->
            item.knownOffersByPlatform.forEach { (platform, offer) ->
                offersByPlatformAndCatalogId[platform to offer.catalogId] = offer
            }
        }

        var allVerifiedLive = true
        val updatedLegs = plan.legs.map { leg ->
            val config = configsByPlatform[leg.platformId]
            val connector = connectors[leg.platformId]
            val context = storeContexts[leg.platformId]
            val isStateless = config != null && config.capabilities.cartTransferMode != CartTransferMode.SERVER_REST

            if (!isStateless || connector == null || context == null) {
                allVerifiedLive = false
                return@map leg
            }

            val desiredItems = leg.lineItems.mapNotNull { line ->
                val offer = offersByPlatformAndCatalogId[leg.platformId to line.catalogId] ?: return@mapNotNull null
                DesiredCartItem(
                    catalogId = line.catalogId,
                    title = line.title,
                    quantity = line.quantity,
                    unitPricePaise = line.unitPricePaise,
                    mrpPaise = line.mrpPaise,
                    cartHandle = offer.cartHandle,
                )
            }
            if (desiredItems.size != leg.lineItems.size) {
                allVerifiedLive = false
                return@map leg
            }

            val account = accountPreferences[leg.platformId] ?: AccountPreferences()
            val liveQuote = connector.fetchLiveBill(desiredItems, account, context, pin)
            if (liveQuote != null && (liveQuote.status == QuoteStatus.READY || liveQuote.status == QuoteStatus.PARTIAL_OOS)) {
                liveQuote
            } else {
                allVerifiedLive = false
                leg
            }
        }

        val combinedPayable = updatedLegs.sumOf { it.netPayablePaise }
        val maxEta = updatedLegs.mapNotNull { it.etaMinutes }.maxOrNull()

        return plan.copy(
            legs = updatedLegs,
            verifiedLive = allVerifiedLive,
            combinedPayablePaise = combinedPayable,
            savingsVsBestSinglePaise = bestSinglePayablePaise - combinedPayable,
            maxEtaMinutes = maxEta,
        )
    }

    private data class SingleStoreBaseline(
        val netPayablePaise: Long,
        val missingItemsCount: Int,
    )

    private fun resolveBestSingleStoreBaseline(
        items: List<BasketItemSpec>,
        eligiblePlatforms: List<PlatformId>,
        singleStoreQuotes: Map<PlatformId, CartQuote>,
        storeContexts: Map<PlatformId, StoreContext>,
    ): SingleStoreBaseline? {
        val candidateQuotes = if (singleStoreQuotes.isNotEmpty()) {
            singleStoreQuotes.values.filter {
                it.status == QuoteStatus.READY || it.status == QuoteStatus.PARTIAL_OOS
            }
        } else {
            eligiblePlatforms.mapNotNull { platformId ->
                val config = configsByPlatform[platformId] ?: return@mapNotNull null
                val available = items.mapNotNull { item ->
                    val offer = item.knownOffersByPlatform[platformId]?.takeIf { it.inStock } ?: return@mapNotNull null
                    item.toDesiredCartItem(offer)
                }
                if (available.isEmpty()) return@mapNotNull null
                val quote = estimateLegQuote(platformId, available, config, storeContexts[platformId])
                val missing = items.size - available.size
                quote.copy(
                    status = if (missing > 0) QuoteStatus.PARTIAL_OOS else QuoteStatus.READY,
                    missingItemsCount = missing,
                )
            }
        }

        val readyQuotes = candidateQuotes.filter { it.status == QuoteStatus.READY }
        val bestQuote = if (readyQuotes.isNotEmpty()) {
            readyQuotes.minByOrNull { it.netPayablePaise }
        } else {
            candidateQuotes.minWithOrNull(compareBy({ it.missingItemsCount }, { it.netPayablePaise }))
        }
        return bestQuote?.let { SingleStoreBaseline(it.netPayablePaise, it.missingItemsCount) }
    }

    private fun estimateLegQuote(
        platformId: PlatformId,
        desiredItems: List<DesiredCartItem>,
        config: ProviderConfig,
        context: StoreContext?,
    ): CartQuote {
        val feeSlabs: FeeSlabs = config.feeSlabs
        val subtotalPaise = desiredItems.sumOf { it.unitPricePaise * it.quantity }
        val mrpTotalPaise = desiredItems.sumOf { it.mrpPaise * it.quantity }
        val deliveryPaise = if (subtotalPaise in 1 until feeSlabs.freeDeliveryThresholdPaise) {
            feeSlabs.baseDeliveryFeePaise
        } else {
            0L
        }
        val smallCartPaise = if (subtotalPaise in 1 until feeSlabs.smallCartThresholdPaise) {
            feeSlabs.smallCartFeePaise
        } else {
            0L
        }
        val handlingPaise = if (subtotalPaise > 0L) feeSlabs.handlingFeePaise else 0L
        val netPayablePaise = subtotalPaise + deliveryPaise + smallCartPaise + handlingPaise
        val amountToFreeDelivery = maxOf(0L, feeSlabs.freeDeliveryThresholdPaise - subtotalPaise)

        return CartQuote(
            platformId = platformId,
            status = QuoteStatus.READY,
            quoteFreshness = QuoteFreshness.LIVE_ITEMS_EST,
            lineItems = desiredItems.map { item ->
                CartLineItem(
                    catalogId = item.catalogId,
                    title = item.title,
                    quantity = item.quantity,
                    unitPricePaise = item.unitPricePaise,
                    mrpPaise = item.mrpPaise,
                    matchType = MatchType.EXACT,
                )
            },
            itemSubtotalPaise = subtotalPaise,
            mrpTotalPaise = mrpTotalPaise,
            fees = CartFees(
                deliveryPaise = deliveryPaise,
                handlingPaise = handlingPaise,
                smallCartPaise = smallCartPaise,
            ),
            freeDeliveryThresholdPaise = feeSlabs.freeDeliveryThresholdPaise,
            amountToFreeDeliveryPaise = amountToFreeDelivery,
            netPayablePaise = netPayablePaise,
            etaMinutes = context?.etaMinutes,
            checkout = CartCheckoutInfo(
                inAppWebviewReady = true,
                appHandoffSupport = config.capabilities.appHandoffSupport,
                appHandoffNote = config.capabilities.appHandoffNote,
            ),
        )
    }

    private fun BasketItemSpec.toDesiredCartItem(offer: StoreOffer): DesiredCartItem =
        DesiredCartItem(
            catalogId = offer.catalogId,
            title = title,
            quantity = quantity,
            unitPricePaise = offer.pricePaise,
            mrpPaise = offer.mrpPaise,
            cartHandle = offer.cartHandle,
        )

    companion object {
        const val DEFAULT_MIN_SAVINGS_FLOOR_PAISE = 1_000L
        const val MAX_CANDIDATE_STORES = 7
    }
}
