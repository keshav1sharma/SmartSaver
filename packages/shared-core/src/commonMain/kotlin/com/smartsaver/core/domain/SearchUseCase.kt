package com.smartsaver.core.domain

import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.StoreConnector
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.connectors.StoreOffer
import com.smartsaver.core.db.SmartSaverDatabase
import com.smartsaver.core.model.MatchType
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderCartHandle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.Clock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

interface LocalOfferStore {
    fun saveOffers(
        platformId: PlatformId,
        addressId: String,
        sessionGeneration: Long,
        offers: List<StoreOffer>,
        observedAtEpochMs: Long,
    )
}

class SqlDelightLocalOfferStore(
    private val database: SmartSaverDatabase,
    private val json: Json = DefaultJson,
) : LocalOfferStore {

    override fun saveOffers(
        platformId: PlatformId,
        addressId: String,
        sessionGeneration: Long,
        offers: List<StoreOffer>,
        observedAtEpochMs: Long,
    ) {
        if (offers.isEmpty()) return
        database.smartSaverQueries.transaction {
            if (database.smartSaverQueries.selectPlatformAccount(platformId.wireName).executeAsOneOrNull() == null) {
                database.smartSaverQueries.upsertPlatformAccount(
                    platform_id = platformId.wireName,
                    status = "guest_ready",
                    session_generation = sessionGeneration,
                    manual_membership_tier = null,
                    include_wallet_credit = false,
                    last_verified_at = null,
                    cooldown_until = null,
                )
            }
            if (database.smartSaverQueries.selectDeliveryAddress(addressId).executeAsOneOrNull() == null) {
                database.smartSaverQueries.upsertDeliveryAddress(
                    local_id = addressId,
                    label = addressId,
                    formatted_address = addressId,
                    lat = 0.0,
                    lng = 0.0,
                    pincode = "",
                    h3_cell_res8 = "",
                    is_active = true,
                )
            }
            if (database.smartSaverQueries.selectStoreContext(platformId.wireName, addressId, sessionGeneration)
                    .executeAsOneOrNull() == null
            ) {
                database.smartSaverQueries.upsertStoreContext(
                    platform_id = platformId.wireName,
                    address_local_id = addressId,
                    session_generation = sessionGeneration,
                    platform_address_id = null,
                    store_ids_json = "[]",
                    active_dc = null,
                    is_serviceable = true,
                    eta_minutes = null,
                    min_order_paise = null,
                    csrf_tokens_json = null,
                    location_fingerprint = addressId,
                    warmed_at = null,
                    checked_at = observedAtEpochMs,
                )
            }
            offers.forEach { offer ->
                val handleJson = json.encodeToString(ProviderCartHandle.serializer(), offer.cartHandle)
                database.smartSaverQueries.upsertStoreOffer(
                    platform_id = platformId.wireName,
                    address_local_id = addressId,
                    session_generation = sessionGeneration,
                    catalog_id = offer.catalogId,
                    canonical_sku_id = null,
                    selling_price_paise = offer.pricePaise,
                    mrp_paise = offer.mrpPaise,
                    in_stock = offer.inStock,
                    max_qty = null,
                    cart_handle_json = handleJson,
                    observed_at = observedAtEpochMs,
                )
            }
        }
    }

    companion object {
        val DefaultJson: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}

@Serializable
data class UnifiedProductOffer(
    val offer: StoreOffer,
    val matchType: MatchType,
)

@Serializable
data class UnifiedProductCard(
    val canonicalSkuId: String? = null,
    val displayTitle: String,
    val packSummary: String,
    val offers: List<UnifiedProductOffer>,
    val hasPackVariance: Boolean = false,
)

@Serializable
data class UnifiedSearchState(
    val query: String,
    val offersByStore: Map<PlatformId, List<StoreOffer>> = emptyMap(),
    val storeErrors: Map<PlatformId, String> = emptyMap(),
    val completedStores: Set<PlatformId> = emptySet(),
    val pendingStores: Set<PlatformId> = emptySet(),
    val clusters: List<UnifiedProductCard> = emptyList(),
    val matchFreshness: MatchFreshness = MatchFreshness.UNMERGED_LOCAL,
    val isComplete: Boolean = false,
)

class SearchUseCase(
    private val connectors: Map<PlatformId, StoreConnector>,
    private val matchClient: MatchServiceClient,
    private val offerStore: LocalOfferStore? = null,
    private val perStoreTimeoutMs: Long = DEFAULT_PER_STORE_TIMEOUT_MS,
    private val maxItemsPerStoreForClustering: Int = SdkMatchServiceClient.MAX_CLUSTER_ITEMS_PER_PLATFORM,
    private val clockMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {

    fun search(
        query: String,
        pin: DeliveryPin,
        storeContexts: Map<PlatformId, StoreContext>,
        sessionGenerations: Map<PlatformId, Long> = emptyMap(),
        enabledPlatforms: Set<PlatformId> = storeContexts.keys,
    ): Flow<UnifiedSearchState> = channelFlow {
        val activeTargets = enabledPlatforms.filter { it in connectors && it in storeContexts }.toSet()
        if (activeTargets.isEmpty()) {
            send(
                UnifiedSearchState(
                    query = query,
                    matchFreshness = MatchFreshness.UNMERGED_LOCAL,
                    isComplete = true,
                ),
            )
            return@channelFlow
        }

        val stateMutex = Mutex()
        val offersByStore = mutableMapOf<PlatformId, List<StoreOffer>>()
        val storeErrors = mutableMapOf<PlatformId, String>()
        val completedStores = mutableSetOf<PlatformId>()
        val pendingStores = activeTargets.toMutableSet()

        send(
            UnifiedSearchState(
                query = query,
                pendingStores = pendingStores.toSet(),
                matchFreshness = MatchFreshness.UNMERGED_LOCAL,
                isComplete = false,
            ),
        )

        coroutineScope {
            activeTargets.forEach { platformId ->
                val connector = connectors.getValue(platformId)
                val context = storeContexts.getValue(platformId)
                val sessionGeneration = sessionGenerations[platformId] ?: 0L

                launch {
                    val result = try {
                        val offers = withTimeout(perStoreTimeoutMs) {
                            connector.search(query, context, pin)
                        }
                        runCatching {
                            offerStore?.saveOffers(
                                platformId = platformId,
                                addressId = pin.addressId,
                                sessionGeneration = sessionGeneration,
                                offers = offers,
                                observedAtEpochMs = clockMs(),
                            )
                        }
                        Result.success(offers)
                    } catch (te: TimeoutCancellationException) {
                        Result.failure(te)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        Result.failure(t)
                    }

                    val snapshot = stateMutex.withLock {
                        pendingStores.remove(platformId)
                        completedStores.add(platformId)
                        result.fold(
                            onSuccess = { offers -> offersByStore[platformId] = offers },
                            onFailure = { error ->
                                storeErrors[platformId] = error.message ?: "Store search failed"
                            },
                        )
                        UnifiedSearchState(
                            query = query,
                            offersByStore = offersByStore.toMap(),
                            storeErrors = storeErrors.toMap(),
                            completedStores = completedStores.toSet(),
                            pendingStores = pendingStores.toSet(),
                            clusters = buildUnmergedCards(offersByStore),
                            matchFreshness = MatchFreshness.UNMERGED_LOCAL,
                            isComplete = false,
                        )
                    }
                    send(snapshot)
                }
            }
        }

        val finalOffers = offersByStore.toMap()
        val finalErrors = storeErrors.toMap()
        val (clusters, freshness) = clusterOrDegrade(query, finalOffers)

        send(
            UnifiedSearchState(
                query = query,
                offersByStore = finalOffers,
                storeErrors = finalErrors,
                completedStores = completedStores.toSet(),
                pendingStores = emptySet(),
                clusters = clusters,
                matchFreshness = freshness,
                isComplete = true,
            ),
        )
    }

    private suspend fun clusterOrDegrade(
        query: String,
        offersByStore: Map<PlatformId, List<StoreOffer>>,
    ): Pair<List<UnifiedProductCard>, MatchFreshness> {
        val nonEmpty = offersByStore.filterValues { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) {
            return emptyList<UnifiedProductCard>() to MatchFreshness.UNMERGED_LOCAL
        }

        val cap = maxItemsPerStoreForClustering.coerceIn(1, SdkMatchServiceClient.MAX_CLUSTER_ITEMS_PER_PLATFORM)
        val anonymizedPayload = nonEmpty.mapValues { (platformId, offers) ->
            offers.take(cap).map { offer ->
                AnonymizedMatchItem(
                    platformId = platformId.wireName,
                    catalogId = offer.catalogId,
                    rawTitle = offer.title,
                    rawPackText = offer.packText,
                    brand = offer.brand,
                    imageUrl = offer.imageUrl,
                )
            }
        }

        return try {
            val outcome = matchClient.cluster(query, anonymizedPayload)
            val cards = mergeClusters(outcome.clusters, nonEmpty)
            cards to outcome.matchFreshness
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            buildUnmergedCards(nonEmpty) to MatchFreshness.UNMERGED_LOCAL
        }
    }

    private fun mergeClusters(
        clusters: List<UnifiedCluster>,
        offersByStore: Map<PlatformId, List<StoreOffer>>,
    ): List<UnifiedProductCard> {
        val offerIndex = buildMap<Pair<PlatformId, String>, StoreOffer> {
            offersByStore.forEach { (platformId, offers) ->
                offers.forEach { offer ->
                    put(platformId to offer.catalogId, offer)
                }
            }
        }
        val placedKeys = mutableSetOf<Pair<PlatformId, String>>()
        val result = mutableListOf<UnifiedProductCard>()

        clusters.forEach { cluster ->
            val hydrated = cluster.offers.mapNotNull { ref ->
                val key = ref.platformId to ref.catalogId
                val offer = offerIndex[key] ?: return@mapNotNull null
                placedKeys.add(key)
                UnifiedProductOffer(offer = offer, matchType = ref.matchType)
            }
            if (hydrated.isNotEmpty()) {
                result.add(
                    UnifiedProductCard(
                        canonicalSkuId = cluster.canonicalSkuId,
                        displayTitle = cluster.displayTitle,
                        packSummary = cluster.packSummary,
                        offers = hydrated,
                        hasPackVariance = hydrated.any { it.matchType == MatchType.PACK_VARIANCE },
                    ),
                )
            }
        }

        offersByStore.forEach { (platformId, offers) ->
            offers.forEach { offer ->
                val key = platformId to offer.catalogId
                if (key !in placedKeys) {
                    result.add(
                        UnifiedProductCard(
                            displayTitle = offer.title,
                            packSummary = offer.packText,
                            offers = listOf(UnifiedProductOffer(offer = offer, matchType = MatchType.EXACT)),
                            hasPackVariance = false,
                        ),
                    )
                }
            }
        }

        return result
    }

    private fun buildUnmergedCards(
        offersByStore: Map<PlatformId, List<StoreOffer>>,
    ): List<UnifiedProductCard> =
        offersByStore.values.flatten().map { offer ->
            UnifiedProductCard(
                displayTitle = offer.title,
                packSummary = offer.packText,
                offers = listOf(UnifiedProductOffer(offer = offer, matchType = MatchType.EXACT)),
                hasPackVariance = false,
            )
        }

    companion object {
        const val DEFAULT_PER_STORE_TIMEOUT_MS = 15_000L
    }
}
