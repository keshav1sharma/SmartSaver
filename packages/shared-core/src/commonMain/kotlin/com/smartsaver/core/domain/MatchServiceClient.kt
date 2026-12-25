package com.smartsaver.core.domain

import com.smartsaver.core.model.MatchType
import com.smartsaver.core.model.PlatformId
import com.smartsaver.sdk.apis.MatchApi
import com.smartsaver.sdk.models.ClusterOffer
import com.smartsaver.sdk.models.MatchClusterRequest
import com.smartsaver.sdk.models.MatchClusterResponse
import com.smartsaver.sdk.models.MatchResolveRequest
import com.smartsaver.sdk.models.RawPlatformItem
import com.smartsaver.sdk.models.ResolveInputItem
import kotlinx.serialization.Serializable

@Serializable
data class AnonymizedMatchItem(
    val platformId: String,
    val catalogId: String,
    val rawTitle: String,
    val rawPackText: String = "",
    val brand: String? = null,
    val imageUrl: String? = null,
)

@Serializable
data class MatchClusterOffer(
    val platformId: PlatformId,
    val catalogId: String,
    val matchType: MatchType,
)

@Serializable
data class UnifiedCluster(
    val displayTitle: String,
    val packSummary: String,
    val offers: List<MatchClusterOffer>,
    val canonicalSkuId: String? = null,
)

@Serializable
enum class MatchFreshness {
    CANONICAL,
    PROVISIONAL,
    UNMERGED_LOCAL,
}

@Serializable
data class MatchClusterOutcome(
    val clusters: List<UnifiedCluster>,
    val matchFreshness: MatchFreshness,
)

@Serializable
data class ResolveItemRequest(
    val platformId: PlatformId,
    val catalogId: String,
    val rawTitle: String,
    val rawPackText: String = "",
)

@Serializable
data class ResolveItemOutcome(
    val sourcePlatformId: PlatformId,
    val sourceCatalogId: String,
    val resolvedCatalogIds: Map<PlatformId, String>,
    val needsSearchPlatforms: List<PlatformId>,
    val normalizedSearchQuery: String,
    val canonicalSkuId: String? = null,
)

interface MatchServiceClient {
    suspend fun cluster(
        query: String,
        itemsByPlatform: Map<PlatformId, List<AnonymizedMatchItem>>,
    ): MatchClusterOutcome

    suspend fun resolve(
        targetPlatforms: List<PlatformId>,
        items: List<ResolveItemRequest>,
    ): List<ResolveItemOutcome>
}

class SdkMatchServiceClient(
    private val matchApi: MatchApi,
) : MatchServiceClient {

    override suspend fun cluster(
        query: String,
        itemsByPlatform: Map<PlatformId, List<AnonymizedMatchItem>>,
    ): MatchClusterOutcome {
        val request = MatchClusterRequest(
            query = query,
            resultsByPlatform = itemsByPlatform.mapKeys { (platform, _) -> platform.wireName }
                .mapValues { (_, items) ->
                    items.take(MAX_CLUSTER_ITEMS_PER_PLATFORM).map { item ->
                        RawPlatformItem(
                            catalogId = item.catalogId,
                            rawTitle = item.rawTitle,
                            rawPackText = item.rawPackText,
                            brand = item.brand,
                            imageUrl = item.imageUrl,
                        )
                    }
                },
        )
        val response = matchApi.matchClusterV1MatchClusterPost(request)
        if (!response.success) {
            throw IllegalStateException("Match cluster request failed with HTTP ${response.status}")
        }
        val body = response.body()
        return MatchClusterOutcome(
            clusters = body.clusters.map { cluster ->
                UnifiedCluster(
                    displayTitle = cluster.displayTitle,
                    packSummary = cluster.packSummary,
                    canonicalSkuId = cluster.canonicalSkuId,
                    offers = cluster.offers.mapNotNull { offer ->
                        val platformId = PlatformId.fromWireName(offer.platformId) ?: return@mapNotNull null
                        MatchClusterOffer(
                            platformId = platformId,
                            catalogId = offer.catalogId,
                            matchType = when (offer.matchType) {
                                ClusterOffer.MatchType.exact -> MatchType.EXACT
                                ClusterOffer.MatchType.pack_variance -> MatchType.PACK_VARIANCE
                            },
                        )
                    },
                )
            },
            matchFreshness = when (body.matchFreshness) {
                MatchClusterResponse.MatchFreshness.canonical -> MatchFreshness.CANONICAL
                MatchClusterResponse.MatchFreshness.provisional -> MatchFreshness.PROVISIONAL
            },
        )
    }

    override suspend fun resolve(
        targetPlatforms: List<PlatformId>,
        items: List<ResolveItemRequest>,
    ): List<ResolveItemOutcome> {
        val request = MatchResolveRequest(
            targetPlatforms = targetPlatforms.map { it.wireName },
            items = items.map { item ->
                ResolveInputItem(
                    platformId = item.platformId.wireName,
                    catalogId = item.catalogId,
                    rawTitle = item.rawTitle,
                    rawPackText = item.rawPackText,
                )
            },
        )
        val response = matchApi.matchResolveV1MatchResolvePost(request)
        if (!response.success) {
            throw IllegalStateException("Match resolve request failed with HTTP ${response.status}")
        }
        val body = response.body()
        return body.items.mapNotNull { item ->
            val sourcePlatform = PlatformId.fromWireName(item.sourcePlatformId) ?: return@mapNotNull null
            ResolveItemOutcome(
                sourcePlatformId = sourcePlatform,
                sourceCatalogId = item.sourceCatalogId,
                resolvedCatalogIds = item.resolvedCatalogIds.entries
                    .mapNotNull { (wire, catalogId) ->
                        PlatformId.fromWireName(wire)?.let { it to catalogId }
                    }
                    .toMap(),
                needsSearchPlatforms = item.needsSearchPlatforms.mapNotNull(PlatformId::fromWireName),
                normalizedSearchQuery = item.normalizedSearchQuery,
                canonicalSkuId = item.canonicalSkuId,
            )
        }
    }

    companion object {
        const val MAX_CLUSTER_ITEMS_PER_PLATFORM = 20
    }
}
