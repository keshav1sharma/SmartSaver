package com.smartsaver.core.domain

import com.smartsaver.core.connectors.AccountPreferences
import com.smartsaver.core.connectors.CheckoutHandoffDescriptor
import com.smartsaver.core.connectors.CheckoutSyncResult
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.DesiredCartItem
import com.smartsaver.core.connectors.StoreConnector
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.connectors.StoreOffer
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.MatchType
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.PreExistingCartPolicy
import com.smartsaver.core.model.ProviderCartHandle
import com.smartsaver.core.model.ShadowCartLedger
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SearchUseCaseTest {

    private val pin = DeliveryPin(
        addressId = "addr-1",
        label = "Home",
        lat = 12.9716,
        lng = 77.5946,
        pincode = "560001",
    )

    @Test
    fun streamsProgressiveResultsPersistsOffersAndClustersAnonymizedTuples() = runTest {
        val blinkitOffer = sampleOffer(PlatformId.BLINKIT, "b-1", "Amul Taaza 500ml", "500 ml", 2800L, 2900L)
        val zeptoOffer = sampleOffer(PlatformId.ZEPTO, "z-1", "Amul Taaza Toned Milk", "490 ml", 2700L, 2900L)
        val savedOffers = mutableListOf<Pair<PlatformId, List<StoreOffer>>>()
        var capturedMatchPayload: Map<PlatformId, List<AnonymizedMatchItem>>? = null

        val useCase = SearchUseCase(
            connectors = mapOf(
                PlatformId.BLINKIT to FakeSearchConnector(PlatformId.BLINKIT, delayMs = 20L, offers = listOf(blinkitOffer)),
                PlatformId.ZEPTO to FakeSearchConnector(PlatformId.ZEPTO, delayMs = 150L, offers = listOf(zeptoOffer)),
            ),
            matchClient = object : MatchServiceClient {
                override suspend fun cluster(
                    query: String,
                    itemsByPlatform: Map<PlatformId, List<AnonymizedMatchItem>>,
                ): MatchClusterOutcome {
                    capturedMatchPayload = itemsByPlatform
                    return MatchClusterOutcome(
                        clusters = listOf(
                            UnifiedCluster(
                                displayTitle = "Amul Taaza Milk",
                                packSummary = "500 ml",
                                canonicalSkuId = "sku-amul-taaza-500",
                                offers = listOf(
                                    MatchClusterOffer(PlatformId.BLINKIT, "b-1", MatchType.EXACT),
                                    MatchClusterOffer(PlatformId.ZEPTO, "z-1", MatchType.PACK_VARIANCE),
                                ),
                            ),
                        ),
                        matchFreshness = MatchFreshness.CANONICAL,
                    )
                }

                override suspend fun resolve(
                    targetPlatforms: List<PlatformId>,
                    items: List<ResolveItemRequest>,
                ): List<ResolveItemOutcome> = emptyList()
            },
            offerStore = object : LocalOfferStore {
                override fun saveOffers(
                    platformId: PlatformId,
                    addressId: String,
                    sessionGeneration: Long,
                    offers: List<StoreOffer>,
                    observedAtEpochMs: Long,
                ) {
                    savedOffers.add(platformId to offers)
                }
            },
            clockMs = { 1_700_000_000_000L },
        )

        val contexts = mapOf(
            PlatformId.BLINKIT to StoreContext(PlatformId.BLINKIT, "addr-1", etaMinutes = 9),
            PlatformId.ZEPTO to StoreContext(PlatformId.ZEPTO, "addr-1", etaMinutes = 11),
        )

        val states = useCase.search("amul taaza", pin, contexts).toList()

        assertTrue(states.size >= 4)
        assertFalse(states.first().isComplete)
        val firstPartial = states.first { it.completedStores.isNotEmpty() && !it.isComplete }
        assertEquals(setOf(PlatformId.BLINKIT), firstPartial.completedStores)
        assertEquals(setOf(PlatformId.ZEPTO), firstPartial.pendingStores)

        val finalState = states.last()
        assertTrue(finalState.isComplete)
        assertEquals(MatchFreshness.CANONICAL, finalState.matchFreshness)
        assertEquals(1, finalState.clusters.size)
        assertTrue(finalState.clusters.single().hasPackVariance)
        assertEquals(2, finalState.clusters.single().offers.size)
        assertEquals(2, savedOffers.size)

        val payload = requireNotNull(capturedMatchPayload)
        assertEquals(1, payload[PlatformId.BLINKIT]?.size)
        assertEquals("b-1", payload[PlatformId.BLINKIT]?.single()?.catalogId)
    }

    @Test
    fun capsClusterPayloadAtTwentyItemsPerStoreAndPreservesUnclusteredOffers() = runTest {
        val offers = (1..25).map { idx ->
            sampleOffer(PlatformId.BLINKIT, "b-$idx", "Item $idx", "500 g", idx * 100L, idx * 110L)
        }
        var sentCount = 0

        val useCase = SearchUseCase(
            connectors = mapOf(
                PlatformId.BLINKIT to FakeSearchConnector(PlatformId.BLINKIT, offers = offers),
            ),
            matchClient = object : MatchServiceClient {
                override suspend fun cluster(
                    query: String,
                    itemsByPlatform: Map<PlatformId, List<AnonymizedMatchItem>>,
                ): MatchClusterOutcome {
                    sentCount = itemsByPlatform[PlatformId.BLINKIT]?.size ?: 0
                    return MatchClusterOutcome(
                        clusters = listOf(
                            UnifiedCluster(
                                displayTitle = "Item 1",
                                packSummary = "500 g",
                                offers = listOf(MatchClusterOffer(PlatformId.BLINKIT, "b-1", MatchType.EXACT)),
                            ),
                        ),
                        matchFreshness = MatchFreshness.PROVISIONAL,
                    )
                }

                override suspend fun resolve(
                    targetPlatforms: List<PlatformId>,
                    items: List<ResolveItemRequest>,
                ): List<ResolveItemOutcome> = emptyList()
            },
        )

        val finalState = useCase.search(
            query = "item",
            pin = pin,
            storeContexts = mapOf(PlatformId.BLINKIT to StoreContext(PlatformId.BLINKIT, "addr-1")),
        ).toList().last()

        assertEquals(20, sentCount)
        assertEquals(25, finalState.clusters.size)
        assertEquals(MatchFreshness.PROVISIONAL, finalState.matchFreshness)
    }

    @Test
    fun isolatesFailingStoreAndDegradesGracefullyWhenMatchApiUnreachable() = runTest {
        val blinkitOffer = sampleOffer(PlatformId.BLINKIT, "b-1", "Curd 400g", "400 g", 3500L, 3800L)

        val useCase = SearchUseCase(
            connectors = mapOf(
                PlatformId.BLINKIT to FakeSearchConnector(PlatformId.BLINKIT, offers = listOf(blinkitOffer)),
                PlatformId.ZEPTO to FakeSearchConnector(PlatformId.ZEPTO, error = RuntimeException("503 upstream")),
            ),
            matchClient = object : MatchServiceClient {
                override suspend fun cluster(
                    query: String,
                    itemsByPlatform: Map<PlatformId, List<AnonymizedMatchItem>>,
                ): MatchClusterOutcome {
                    throw RuntimeException("Backend unreachable")
                }

                override suspend fun resolve(
                    targetPlatforms: List<PlatformId>,
                    items: List<ResolveItemRequest>,
                ): List<ResolveItemOutcome> = emptyList()
            },
        )

        val finalState = useCase.search(
            query = "curd",
            pin = pin,
            storeContexts = mapOf(
                PlatformId.BLINKIT to StoreContext(PlatformId.BLINKIT, "addr-1"),
                PlatformId.ZEPTO to StoreContext(PlatformId.ZEPTO, "addr-1"),
            ),
        ).toList().last()

        assertTrue(finalState.isComplete)
        assertEquals(MatchFreshness.UNMERGED_LOCAL, finalState.matchFreshness)
        assertEquals(1, finalState.offersByStore[PlatformId.BLINKIT]?.size)
        assertTrue(finalState.storeErrors.containsKey(PlatformId.ZEPTO))
        assertEquals(1, finalState.clusters.size)
    }

    private fun sampleOffer(
        platformId: PlatformId,
        catalogId: String,
        title: String,
        packText: String,
        pricePaise: Long,
        mrpPaise: Long,
    ) = StoreOffer(
        platformId = platformId,
        catalogId = catalogId,
        title = title,
        packText = packText,
        pricePaise = pricePaise,
        mrpPaise = mrpPaise,
        inStock = true,
        cartHandle = ProviderCartHandle.Simple(catalogId),
    )

    private class FakeSearchConnector(
        override val platformId: PlatformId,
        private val delayMs: Long = 0L,
        private val offers: List<StoreOffer> = emptyList(),
        private val error: Throwable? = null,
    ) : StoreConnector {
        override suspend fun checkServiceabilityAndEta(pin: DeliveryPin): StoreContext =
            StoreContext(platformId, pin.addressId)

        override suspend fun search(query: String, context: StoreContext, pin: DeliveryPin): List<StoreOffer> {
            if (delayMs > 0L) delay(delayMs)
            error?.let { throw it }
            return offers
        }

        override suspend fun fetchLiveBill(
            items: List<DesiredCartItem>,
            account: AccountPreferences,
            context: StoreContext,
            pin: DeliveryPin,
        ): CartQuote? = null

        override suspend fun syncCheckoutCart(
            items: List<DesiredCartItem>,
            policy: PreExistingCartPolicy,
            ledger: ShadowCartLedger?,
            context: StoreContext,
            pin: DeliveryPin,
        ): CheckoutSyncResult = CheckoutSyncResult(synced = false)

        override fun buildCheckoutHandoff(
            syncResult: CheckoutSyncResult,
            context: StoreContext,
        ): CheckoutHandoffDescriptor = CheckoutHandoffDescriptor(
            platformId = platformId,
            checkoutUrl = "https://example.com",
            appHandoffSupport = AppHandoffSupport.UNSUPPORTED,
        )

        override suspend fun signOut() = Unit
    }
}
