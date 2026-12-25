package com.smartsaver.core.domain

import com.smartsaver.core.connectors.AccountPreferences
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.DesiredCartItem
import com.smartsaver.core.connectors.StoreConnector
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.connectors.StoreOffer
import com.smartsaver.core.model.CartCheckoutInfo
import com.smartsaver.core.model.CartFees
import com.smartsaver.core.model.CartLineItem
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.FeeSlabs
import com.smartsaver.core.model.MatchType
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderCartHandle
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.QuoteFreshness
import com.smartsaver.core.model.QuoteStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable

@Serializable
data class BasketItemSpec(
    val catalogId: String,
    val sourcePlatformId: PlatformId,
    val title: String,
    val packText: String = "",
    val quantity: Int,
    val unitPricePaise: Long,
    val mrpPaise: Long,
    val knownHandlesByPlatform: Map<PlatformId, ProviderCartHandle> = emptyMap(),
    val knownOffersByPlatform: Map<PlatformId, StoreOffer> = emptyMap(),
)

@Serializable
data class BasketComparisonResult(
    val quotesByPlatform: Map<PlatformId, CartQuote>,
    val rankedQuotes: List<CartQuote>,
    val timedOutOrFailedPlatforms: Map<PlatformId, String> = emptyMap(),
    val isPartial: Boolean = false,
)

class BasketComparisonUseCase(
    private val connectors: Map<PlatformId, StoreConnector>,
    private val configsByPlatform: Map<PlatformId, ProviderConfig>,
    private val matchClient: MatchServiceClient,
    private val perStoreTimeoutMs: Long = DEFAULT_PER_STORE_TIMEOUT_MS,
) {

    suspend fun compare(
        items: List<BasketItemSpec>,
        pin: DeliveryPin,
        storeContexts: Map<PlatformId, StoreContext>,
        accountPreferences: Map<PlatformId, AccountPreferences> = emptyMap(),
        targetPlatforms: Set<PlatformId> = storeContexts.keys,
    ): BasketComparisonResult {
        val activeTargets = targetPlatforms.filter {
            it in connectors && it in storeContexts && it in configsByPlatform
        }
        if (activeTargets.isEmpty() || items.isEmpty()) {
            return BasketComparisonResult(
                quotesByPlatform = emptyMap(),
                rankedQuotes = emptyList(),
            )
        }

        val resolvedBySource = resolveMissingCatalogIds(items, activeTargets)

        val quotesByPlatform = mutableMapOf<PlatformId, CartQuote>()
        val failedPlatforms = mutableMapOf<PlatformId, String>()

        val outcomes = coroutineScope {
            activeTargets.map { platformId ->
                async {
                    val connector = connectors.getValue(platformId)
                    val config = configsByPlatform.getValue(platformId)
                    val context = storeContexts.getValue(platformId)
                    val account = accountPreferences[platformId] ?: AccountPreferences()

                    try {
                        val quote = withTimeout(perStoreTimeoutMs) {
                            quoteSingleStoreReadOnly(
                                platformId = platformId,
                                connector = connector,
                                config = config,
                                items = items,
                                resolvedBySource = resolvedBySource,
                                account = account,
                                context = context,
                                pin = pin,
                            )
                        }
                        platformId to Result.success(quote)
                    } catch (te: TimeoutCancellationException) {
                        platformId to Result.failure(te)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        platformId to Result.failure(t)
                    }
                }
            }.awaitAll()
        }

        outcomes.forEach { (platformId, result) ->
            result.fold(
                onSuccess = { quote -> quotesByPlatform[platformId] = quote },
                onFailure = { error -> failedPlatforms[platformId] = error.message ?: "Quote timed out or failed" },
            )
        }

        val ranked = quotesByPlatform.values.sortedWith(
            compareBy<CartQuote>(
                { statusRank(it.status) },
                { it.netPayablePaise },
                { it.missingItemsCount },
                { it.etaMinutes ?: Int.MAX_VALUE },
            ),
        )

        return BasketComparisonResult(
            quotesByPlatform = quotesByPlatform,
            rankedQuotes = ranked,
            timedOutOrFailedPlatforms = failedPlatforms,
            isPartial = failedPlatforms.isNotEmpty(),
        )
    }

    private suspend fun resolveMissingCatalogIds(
        items: List<BasketItemSpec>,
        targetPlatforms: List<PlatformId>,
    ): Map<Pair<PlatformId, String>, ResolveItemOutcome> {
        val unresolved = items.filter { item ->
            targetPlatforms.any { platform ->
                platform !in item.knownOffersByPlatform && platform !in item.knownHandlesByPlatform
            }
        }
        if (unresolved.isEmpty()) return emptyMap()

        return try {
            val responses = matchClient.resolve(
                targetPlatforms = targetPlatforms,
                items = unresolved.map { item ->
                    ResolveItemRequest(
                        platformId = item.sourcePlatformId,
                        catalogId = item.catalogId,
                        rawTitle = item.title,
                        rawPackText = item.packText,
                    )
                },
            )
            responses.associateBy { it.sourcePlatformId to it.sourceCatalogId }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private suspend fun quoteSingleStoreReadOnly(
        platformId: PlatformId,
        connector: StoreConnector,
        config: ProviderConfig,
        items: List<BasketItemSpec>,
        resolvedBySource: Map<Pair<PlatformId, String>, ResolveItemOutcome>,
        account: AccountPreferences,
        context: StoreContext,
        pin: DeliveryPin,
    ): CartQuote {
        val desiredItems = mutableListOf<DesiredCartItem>()
        var missingCount = 0

        for (item in items) {
            val knownOffer = item.knownOffersByPlatform[platformId]
            if (knownOffer != null) {
                if (knownOffer.inStock) {
                    desiredItems.add(
                        DesiredCartItem(
                            catalogId = knownOffer.catalogId,
                            title = knownOffer.title,
                            quantity = item.quantity,
                            unitPricePaise = knownOffer.pricePaise,
                            mrpPaise = knownOffer.mrpPaise,
                            cartHandle = knownOffer.cartHandle,
                        ),
                    )
                } else {
                    missingCount++
                }
                continue
            }

            val knownHandle = item.knownHandlesByPlatform[platformId]
            if (knownHandle != null) {
                desiredItems.add(
                    DesiredCartItem(
                        catalogId = item.catalogId,
                        title = item.title,
                        quantity = item.quantity,
                        unitPricePaise = item.unitPricePaise,
                        mrpPaise = item.mrpPaise,
                        cartHandle = knownHandle,
                    ),
                )
                continue
            }

            val resolved = resolvedBySource[item.sourcePlatformId to item.catalogId]
            val targetCatalogId = resolved?.resolvedCatalogIds?.get(platformId)
            val searchQuery = resolved?.normalizedSearchQuery?.takeIf { it.isNotBlank() } ?: item.title
            val candidates = connector.search(searchQuery, context, pin)
            val matchedOffer = (if (targetCatalogId != null) {
                candidates.firstOrNull { it.catalogId == targetCatalogId && it.inStock }
            } else {
                null
            }) ?: candidates.firstOrNull { it.inStock }

            if (matchedOffer != null) {
                desiredItems.add(
                    DesiredCartItem(
                        catalogId = matchedOffer.catalogId,
                        title = matchedOffer.title,
                        quantity = item.quantity,
                        unitPricePaise = matchedOffer.pricePaise,
                        mrpPaise = matchedOffer.mrpPaise,
                        cartHandle = matchedOffer.cartHandle,
                    ),
                )
            } else {
                missingCount++
            }
        }

        val feeSlabs = config.feeSlabs
        val isStatelessBilling = config.capabilities.cartTransferMode != CartTransferMode.SERVER_REST

        if (isStatelessBilling && desiredItems.isNotEmpty()) {
            val liveQuote = connector.fetchLiveBill(desiredItems, account, context, pin)
            if (liveQuote != null) {
                val threshold = liveQuote.freeDeliveryThresholdPaise ?: feeSlabs.freeDeliveryThresholdPaise
                val amountToFree = liveQuote.amountToFreeDeliveryPaise
                    ?: maxOf(0L, threshold - liveQuote.itemSubtotalPaise)
                val effectiveStatus = if (missingCount > 0 && liveQuote.status == QuoteStatus.READY) {
                    QuoteStatus.PARTIAL_OOS
                } else {
                    liveQuote.status
                }
                return liveQuote.copy(
                    status = effectiveStatus,
                    missingItemsCount = liveQuote.missingItemsCount + missingCount,
                    freeDeliveryThresholdPaise = threshold,
                    amountToFreeDeliveryPaise = amountToFree,
                )
            }
        }

        return estimateFromFeeSlabs(
            platformId = platformId,
            desiredItems = desiredItems,
            missingCount = missingCount,
            feeSlabs = feeSlabs,
            config = config,
            etaMinutes = context.etaMinutes,
        )
    }

    private fun estimateFromFeeSlabs(
        platformId: PlatformId,
        desiredItems: List<DesiredCartItem>,
        missingCount: Int,
        feeSlabs: FeeSlabs,
        config: ProviderConfig,
        etaMinutes: Int?,
    ): CartQuote {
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
        val amountToFreeDeliveryPaise = maxOf(0L, feeSlabs.freeDeliveryThresholdPaise - subtotalPaise)
        val netPayablePaise = subtotalPaise + deliveryPaise + smallCartPaise + handlingPaise

        val status = when {
            desiredItems.isEmpty() -> QuoteStatus.UNAVAILABLE
            missingCount > 0 -> QuoteStatus.PARTIAL_OOS
            else -> QuoteStatus.READY
        }

        return CartQuote(
            platformId = platformId,
            status = status,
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
            missingItemsCount = missingCount,
            fees = CartFees(
                deliveryPaise = deliveryPaise,
                handlingPaise = handlingPaise,
                smallCartPaise = smallCartPaise,
            ),
            freeDeliveryThresholdPaise = feeSlabs.freeDeliveryThresholdPaise,
            amountToFreeDeliveryPaise = amountToFreeDeliveryPaise,
            netPayablePaise = netPayablePaise,
            etaMinutes = etaMinutes,
            checkout = CartCheckoutInfo(
                inAppWebviewReady = true,
                appHandoffSupport = config.capabilities.appHandoffSupport,
                appHandoffNote = config.capabilities.appHandoffNote,
            ),
        )
    }

    private fun statusRank(status: QuoteStatus): Int = when (status) {
        QuoteStatus.READY -> 0
        QuoteStatus.PARTIAL_OOS -> 1
        QuoteStatus.AUTH_REQUIRED -> 2
        QuoteStatus.EXPIRED_SESSION -> 3
        QuoteStatus.UNAVAILABLE -> 4
        QuoteStatus.ERROR -> 5
    }

    companion object {
        const val DEFAULT_PER_STORE_TIMEOUT_MS = 6_000L
    }
}
