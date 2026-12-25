package com.smartsaver.android.data

import com.smartsaver.core.connectors.AccountPreferences
import com.smartsaver.core.connectors.CheckoutHandoffDescriptor
import com.smartsaver.core.connectors.CheckoutSyncResult
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.DesiredCartItem
import com.smartsaver.core.connectors.StoreConnector
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.connectors.StoreOffer
import com.smartsaver.core.domain.AnonymizedMatchItem
import com.smartsaver.core.domain.MatchClusterOffer
import com.smartsaver.core.domain.MatchClusterOutcome
import com.smartsaver.core.domain.MatchFreshness
import com.smartsaver.core.domain.MatchServiceClient
import com.smartsaver.core.domain.ResolveItemOutcome
import com.smartsaver.core.domain.ResolveItemRequest
import com.smartsaver.core.domain.UnifiedCluster
import com.smartsaver.core.model.CartCheckoutInfo
import com.smartsaver.core.model.CartFees
import com.smartsaver.core.model.CartLineItem
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.MatchType
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.PreExistingCartPolicy
import com.smartsaver.core.model.ProviderCartHandle
import com.smartsaver.core.model.QuoteFreshness
import com.smartsaver.core.model.QuoteStatus
import com.smartsaver.core.model.ShadowCartLedger
import kotlinx.coroutines.delay

data class DemoProductSeed(
    val canonicalId: String,
    val title: String,
    val brand: String,
    val packText: String,
    val mrpPaise: Long,
    val pricesByStore: Map<PlatformId, Long>,
    val packOverrides: Map<PlatformId, String> = emptyMap(),
    val outOfStockStores: Set<PlatformId> = emptySet(),
    val keywords: List<String>,
)

object DemoCatalogData {
    val products: List<DemoProductSeed> = listOf(
        DemoProductSeed(
            canonicalId = "amul-taaza-500ml",
            title = "Amul Taaza Toned Milk",
            brand = "Amul",
            packText = "500 ml",
            mrpPaise = 2_800,
            pricesByStore = mapOf(
                PlatformId.BLINKIT to 2_800,
                PlatformId.ZEPTO to 2_700,
                PlatformId.INSTAMART to 2_800,
                PlatformId.BBNOW to 2_700,
            ),
            keywords = listOf("milk", "amul", "taaza", "toned", "dairy", "500ml"),
        ),
        DemoProductSeed(
            canonicalId = "aashirvaad-atta-5kg",
            title = "Aashirvaad Shudh Chakki Atta",
            brand = "Aashirvaad",
            packText = "5 kg",
            mrpPaise = 29_500,
            pricesByStore = mapOf(
                PlatformId.BLINKIT to 24_900,
                PlatformId.ZEPTO to 24_200,
                PlatformId.INSTAMART to 25_400,
                PlatformId.BBNOW to 23_800,
            ),
            keywords = listOf("atta", "aashirvaad", "wheat", "flour", "5kg", "chakki"),
        ),
        DemoProductSeed(
            canonicalId = "fortune-sunlite-oil-1l",
            title = "Fortune Sunlite Refined Sunflower Oil",
            brand = "Fortune",
            packText = "1 L",
            mrpPaise = 16_500,
            pricesByStore = mapOf(
                PlatformId.BLINKIT to 13_400,
                PlatformId.ZEPTO to 12_900,
                PlatformId.INSTAMART to 13_900,
                PlatformId.BBNOW to 13_100,
            ),
            packOverrides = mapOf(PlatformId.INSTAMART to "910 ml"),
            keywords = listOf("oil", "fortune", "sunlite", "sunflower", "cooking", "1l"),
        ),
        DemoProductSeed(
            canonicalId = "farm-eggs-6pc",
            title = "Farm Fresh White Eggs",
            brand = "Farm Fresh",
            packText = "6 pcs",
            mrpPaise = 6_000,
            pricesByStore = mapOf(
                PlatformId.BLINKIT to 4_900,
                PlatformId.ZEPTO to 4_600,
                PlatformId.INSTAMART to 5_100,
                PlatformId.BBNOW to 4_800,
            ),
            keywords = listOf("eggs", "farm", "white", "protein", "6pc"),
        ),
        DemoProductSeed(
            canonicalId = "tata-salt-1kg",
            title = "Tata Salt Vacuum Evaporated",
            brand = "Tata",
            packText = "1 kg",
            mrpPaise = 3_000,
            pricesByStore = mapOf(
                PlatformId.BLINKIT to 2_800,
                PlatformId.ZEPTO to 2_700,
                PlatformId.INSTAMART to 2_800,
                PlatformId.BBNOW to 2_600,
            ),
            keywords = listOf("salt", "tata", "iodised", "1kg", "staples"),
        ),
        DemoProductSeed(
            canonicalId = "amul-butter-100g",
            title = "Amul Pasteurised Salted Butter",
            brand = "Amul",
            packText = "100 g",
            mrpPaise = 6_000,
            pricesByStore = mapOf(
                PlatformId.BLINKIT to 5_800,
                PlatformId.ZEPTO to 5_700,
                PlatformId.INSTAMART to 5_900,
                PlatformId.BBNOW to 5_600,
            ),
            outOfStockStores = setOf(PlatformId.INSTAMART),
            keywords = listOf("butter", "amul", "salted", "dairy", "100g"),
        ),
        DemoProductSeed(
            canonicalId = "maggi-noodles-4pk",
            title = "Maggi 2-Minute Masala Noodles",
            brand = "Maggi",
            packText = "280 g",
            mrpPaise = 5_800,
            pricesByStore = mapOf(
                PlatformId.BLINKIT to 5_600,
                PlatformId.ZEPTO to 5_200,
                PlatformId.INSTAMART to 5_500,
                PlatformId.BBNOW to 5_400,
            ),
            keywords = listOf("maggi", "noodles", "masala", "snacks"),
        ),
        DemoProductSeed(
            canonicalId = "daawat-basmati-rice-5kg",
            title = "Daawat Rozana Gold Basmati Rice",
            brand = "Daawat",
            packText = "5 kg",
            mrpPaise = 49_000,
            pricesByStore = mapOf(
                PlatformId.BLINKIT to 38_500,
                PlatformId.ZEPTO to 39_900,
                PlatformId.INSTAMART to 37_900,
                PlatformId.BBNOW to 36_800,
            ),
            keywords = listOf("rice", "basmati", "daawat", "5kg", "grain"),
        ),
        DemoProductSeed(
            canonicalId = "red-label-tea-500g",
            title = "Brooke Bond Red Label Tea",
            brand = "Red Label",
            packText = "500 g",
            mrpPaise = 31_000,
            pricesByStore = mapOf(
                PlatformId.BLINKIT to 26_500,
                PlatformId.ZEPTO to 25_900,
                PlatformId.INSTAMART to 26_800,
                PlatformId.BBNOW to 25_200,
            ),
            keywords = listOf("tea", "chai", "red label", "500g", "beverage"),
        ),
        DemoProductSeed(
            canonicalId = "fresh-onion-1kg",
            title = "Fresh Red Onion",
            brand = "Farm Produce",
            packText = "1 kg",
            mrpPaise = 5_200,
            pricesByStore = mapOf(
                PlatformId.BLINKIT to 3_800,
                PlatformId.ZEPTO to 3_600,
                PlatformId.INSTAMART to 4_100,
                PlatformId.BBNOW to 3_400,
            ),
            keywords = listOf("onion", "vegetable", "veggies", "fresh", "1kg"),
        ),
    )

    val quickSearchChips: List<String> = listOf(
        "Amul Taaza 500ml",
        "Aashirvaad Atta 5kg",
        "Fortune Oil 1L",
        "Farm Eggs 6pc",
        "Tata Salt 1kg",
    )
}

class DemoCatalogConnector(
    override val platformId: PlatformId,
    private val simulatedDelayMs: Long = 0L,
) : StoreConnector {

    override suspend fun checkServiceabilityAndEta(pin: DeliveryPin): StoreContext {
        val baseEta = StoreCatalog.metadata(platformId).defaultEtaMinutes
        val etaOffset = when (pin.pincode) {
            "560038" -> 0
            "560034" -> 1
            "400050" -> 2
            "110017" -> 2
            "122009" -> 3
            else -> 2
        }
        return StoreContext(
            platformId = platformId,
            addressId = pin.addressId,
            darkStoreId = "${platformId.wireName}-ds-${pin.pincode}",
            isServiceable = true,
            etaMinutes = baseEta + etaOffset,
            minOrderPaise = 9_900L,
        )
    }

    override suspend fun search(query: String, context: StoreContext, pin: DeliveryPin): List<StoreOffer> {
        if (simulatedDelayMs > 0L) delay(simulatedDelayMs)
        val tokens = query.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 }

        val matches = if (tokens.isEmpty()) {
            DemoCatalogData.products
        } else {
            DemoCatalogData.products.filter { seed ->
                val haystack = (seed.title + " " + seed.brand + " " + seed.packText + " " + seed.keywords.joinToString(" ")).lowercase()
                tokens.any { token -> haystack.contains(token) }
            }
        }

        return matches.mapNotNull { seed ->
            val price = seed.pricesByStore[platformId] ?: return@mapNotNull null
            val packText = seed.packOverrides[platformId] ?: seed.packText
            StoreOffer(
                platformId = platformId,
                catalogId = "${platformId.wireName}:${seed.canonicalId}",
                title = seed.title,
                brand = seed.brand,
                packText = packText,
                pricePaise = price,
                mrpPaise = seed.mrpPaise,
                inStock = platformId !in seed.outOfStockStores,
                cartHandle = buildHandle(seed.canonicalId),
            )
        }
    }

    override suspend fun fetchLiveBill(
        items: List<DesiredCartItem>,
        account: AccountPreferences,
        context: StoreContext,
        pin: DeliveryPin,
    ): CartQuote? {
        if (platformId != PlatformId.BLINKIT && platformId != PlatformId.ZEPTO) {
            return null
        }
        val config = StoreCatalog.defaultConfigs.getValue(platformId)
        val slabs = config.feeSlabs
        val subtotalPaise = items.sumOf { it.unitPricePaise * it.quantity }
        val mrpTotalPaise = items.sumOf { it.mrpPaise * it.quantity }

        val hasMembership = !account.manualMembershipTier.isNullOrBlank() && account.manualMembershipTier != "None"
        val deliveryPaise = when {
            subtotalPaise <= 0L -> 0L
            hasMembership && subtotalPaise >= 9_900L -> 0L
            subtotalPaise < slabs.freeDeliveryThresholdPaise -> slabs.baseDeliveryFeePaise
            else -> 0L
        }
        val smallCartPaise = if (subtotalPaise in 1 until slabs.smallCartThresholdPaise) slabs.smallCartFeePaise else 0L
        val handlingPaise = if (subtotalPaise > 0L) slabs.handlingFeePaise else 0L
        val walletCreditPaise = if (account.includeWalletCredit && subtotalPaise >= 10_000L) 2_500L else 0L
        val netPayablePaise = (subtotalPaise + deliveryPaise + smallCartPaise + handlingPaise - walletCreditPaise)
            .coerceAtLeast(0L)

        return CartQuote(
            platformId = platformId,
            status = if (items.isEmpty()) QuoteStatus.UNAVAILABLE else QuoteStatus.READY,
            quoteFreshness = QuoteFreshness.LIVE_CART_BILL,
            lineItems = items.map { item ->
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
            freeDeliveryThresholdPaise = slabs.freeDeliveryThresholdPaise,
            amountToFreeDeliveryPaise = if (hasMembership && subtotalPaise >= 9_900L) {
                0L
            } else {
                maxOf(0L, slabs.freeDeliveryThresholdPaise - subtotalPaise)
            },
            walletCreditAppliedPaise = walletCreditPaise,
            netPayablePaise = netPayablePaise,
            etaMinutes = context.etaMinutes,
            checkout = CartCheckoutInfo(
                inAppWebviewReady = true,
                appHandoffSupport = config.capabilities.appHandoffSupport,
                appHandoffNote = config.capabilities.appHandoffNote,
            ),
        )
    }

    override suspend fun syncCheckoutCart(
        items: List<DesiredCartItem>,
        policy: PreExistingCartPolicy,
        ledger: ShadowCartLedger?,
        context: StoreContext,
        pin: DeliveryPin,
    ): CheckoutSyncResult {
        val config = StoreCatalog.defaultConfigs.getValue(platformId)
        return CheckoutSyncResult(
            synced = true,
            appliedPolicy = policy,
            shareCartUrl = config.deepLinks.checkoutCandidates.firstOrNull(),
        )
    }

    override fun buildCheckoutHandoff(
        syncResult: CheckoutSyncResult,
        context: StoreContext,
    ): CheckoutHandoffDescriptor {
        val config = StoreCatalog.defaultConfigs.getValue(platformId)
        return CheckoutHandoffDescriptor(
            platformId = platformId,
            checkoutUrl = config.deepLinks.checkoutCandidates.firstOrNull() ?: config.deepLinks.fallbackWebUrl.orEmpty(),
            appHandoffSupport = config.capabilities.appHandoffSupport,
            appHandoffNote = config.capabilities.appHandoffNote,
            shareCartDeeplink = syncResult.shareCartUrl,
        )
    }

    override suspend fun signOut() = Unit

    private fun buildHandle(canonicalId: String): ProviderCartHandle = when (platformId) {
        PlatformId.ZEPTO -> ProviderCartHandle.Zepto(
            productVariantId = "var-$canonicalId",
            storeProductId = "sp-$canonicalId",
            storeId = "zepto-store-1",
        )
        PlatformId.INSTAMART -> ProviderCartHandle.Instamart(
            productId = "im-$canonicalId",
            itemId = "item-$canonicalId",
            spin = "spin-$canonicalId",
            storeId = "im-store-1",
        )
        else -> ProviderCartHandle.Simple(productId = "${platformId.wireName}-$canonicalId")
    }
}

class DemoMatchServiceClient : MatchServiceClient {
    override suspend fun cluster(
        query: String,
        itemsByPlatform: Map<PlatformId, List<AnonymizedMatchItem>>,
    ): MatchClusterOutcome {
        val grouped = linkedMapOf<String, MutableList<Pair<PlatformId, AnonymizedMatchItem>>>()
        itemsByPlatform.forEach { (platformId, items) ->
            items.forEach { item ->
                val canonicalKey = item.catalogId.substringAfter(":", item.rawTitle.lowercase())
                grouped.getOrPut(canonicalKey) { mutableListOf() }.add(platformId to item)
            }
        }

        val clusters = grouped.map { (canonicalKey, entries) ->
            val first = entries.first().second
            val basePack = first.rawPackText
            val offers = entries.map { (platformId, item) ->
                val matchType = if (item.rawPackText.equals(basePack, ignoreCase = true)) {
                    MatchType.EXACT
                } else {
                    MatchType.PACK_VARIANCE
                }
                MatchClusterOffer(
                    platformId = platformId,
                    catalogId = item.catalogId,
                    matchType = matchType,
                )
            }
            UnifiedCluster(
                canonicalSkuId = canonicalKey,
                displayTitle = first.rawTitle,
                packSummary = basePack,
                offers = offers,
            )
        }

        return MatchClusterOutcome(
            clusters = clusters,
            matchFreshness = MatchFreshness.CANONICAL,
        )
    }

    override suspend fun resolve(
        targetPlatforms: List<PlatformId>,
        items: List<ResolveItemRequest>,
    ): List<ResolveItemOutcome> = items.map { item ->
        val canonicalKey = item.catalogId.substringAfter(":", item.rawTitle)
        ResolveItemOutcome(
            sourcePlatformId = item.platformId,
            sourceCatalogId = item.catalogId,
            resolvedCatalogIds = targetPlatforms.associateWith { "${it.wireName}:$canonicalKey" },
            needsSearchPlatforms = emptyList(),
            normalizedSearchQuery = item.rawTitle,
            canonicalSkuId = canonicalKey,
        )
    }
}
