package com.smartsaver.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class PlatformId(val wireName: String) {
    @SerialName("blinkit")
    BLINKIT("blinkit"),

    @SerialName("zepto")
    ZEPTO("zepto"),

    @SerialName("instamart")
    INSTAMART("instamart"),

    @SerialName("bbnow")
    BBNOW("bbnow"),

    @SerialName("flipkart_minutes")
    FLIPKART_MINUTES("flipkart_minutes"),

    @SerialName("amazon_now")
    AMAZON_NOW("amazon_now"),

    @SerialName("jiomart")
    JIOMART("jiomart");

    companion object {
        fun fromWireName(value: String): PlatformId? = entries.firstOrNull { it.wireName == value }
    }
}

@Serializable
enum class WarmMode {
    @SerialName("none")
    NONE,

    @SerialName("native_http_seed")
    NATIVE_HTTP_SEED,

    @SerialName("hidden_webview")
    HIDDEN_WEBVIEW,
}

@Serializable
enum class AddressSyncMode {
    @SerialName("header")
    HEADER,

    @SerialName("cookie")
    COOKIE,

    @SerialName("api")
    API,

    @SerialName("glow_saved_address")
    GLOW_SAVED_ADDRESS,

    @SerialName("guided_webview")
    GUIDED_WEBVIEW,
}

@Serializable
enum class CartTransferMode {
    @SerialName("server_rest")
    SERVER_REST,

    @SerialName("local_storage_preload")
    LOCAL_STORAGE_PRELOAD,

    @SerialName("share_cart_deeplink")
    SHARE_CART_DEEPLINK,
}

@Serializable
enum class AppHandoffSupport {
    @SerialName("direct_cart")
    DIRECT_CART,

    @SerialName("home_with_tip")
    HOME_WITH_TIP,

    @SerialName("clear_first_tip")
    CLEAR_FIRST_TIP,

    @SerialName("unsupported")
    UNSUPPORTED,
}

@Serializable
enum class QuoteStatus {
    @SerialName("ready")
    READY,

    @SerialName("partial_oos")
    PARTIAL_OOS,

    @SerialName("auth_required")
    AUTH_REQUIRED,

    @SerialName("expired_session")
    EXPIRED_SESSION,

    @SerialName("unavailable")
    UNAVAILABLE,

    @SerialName("error")
    ERROR,
}

@Serializable
enum class QuoteFreshness {
    @SerialName("cached_est")
    CACHED_EST,

    @SerialName("live_items_est")
    LIVE_ITEMS_EST,

    @SerialName("live_cart_bill")
    LIVE_CART_BILL,
}

@Serializable
enum class MatchType {
    @SerialName("exact")
    EXACT,

    @SerialName("pack_variance")
    PACK_VARIANCE,

    @SerialName("variant")
    VARIANT,

    @SerialName("substitute")
    SUBSTITUTE,

    @SerialName("oos")
    OOS,
}

@Serializable
enum class LaneStatus {
    @SerialName("building")
    BUILDING,

    @SerialName("syncing")
    SYNCING,

    @SerialName("synced")
    SYNCED,

    @SerialName("handoff_in_progress")
    HANDOFF_IN_PROGRESS,

    @SerialName("ordered")
    ORDERED,

    @SerialName("cleared")
    CLEARED,
}

@Serializable
enum class PreExistingCartPolicy {
    @SerialName("untouched")
    UNTOUCHED,

    @SerialName("merged")
    MERGED,

    @SerialName("replaced")
    REPLACED,

    @SerialName("skipped")
    SKIPPED,
}

@Serializable
enum class ShadowCartState {
    @SerialName("clean")
    CLEAN,

    @SerialName("syncing")
    SYNCING,

    @SerialName("synced")
    SYNCED,

    @SerialName("pending_revert")
    PENDING_REVERT,

    @SerialName("reverted")
    REVERTED,
}

@Serializable
enum class HandoffStatus {
    @SerialName("polling")
    POLLING,

    @SerialName("resolved")
    RESOLVED,

    @SerialName("expired")
    EXPIRED,
}

@Serializable
sealed interface ProviderCartHandle {
    @Serializable
    @SerialName("simple")
    data class Simple(
        @SerialName("product_id") val productId: String,
    ) : ProviderCartHandle

    @Serializable
    @SerialName("zepto")
    data class Zepto(
        val productVariantId: String,
        val storeProductId: String,
        val storeId: String,
    ) : ProviderCartHandle

    @Serializable
    @SerialName("instamart")
    data class Instamart(
        val productId: String,
        val itemId: String,
        val spin: String,
        val storeId: String,
    ) : ProviderCartHandle

    @Serializable
    @SerialName("flipkart_minutes")
    data class FlipkartMinutes(
        val productId: String,
        val listingId: String,
    ) : ProviderCartHandle

    @Serializable
    @SerialName("amazon_now")
    data class AmazonNow(
        val asin: String,
        val offerId: String,
        val storeId: String,
    ) : ProviderCartHandle

    @Serializable
    @SerialName("jiomart")
    data class JioMart(
        @SerialName("item_id") val itemId: String,
        @SerialName("item_size") val itemSize: String,
        @SerialName("seller_id") val sellerId: String,
        val slug: String,
        @SerialName("article_id") val articleId: String,
    ) : ProviderCartHandle
}

@Serializable
data class CartLineItem(
    @SerialName("catalog_id") val catalogId: String,
    @SerialName("canonical_sku_id") val canonicalSkuId: String? = null,
    val title: String,
    val quantity: Int,
    @SerialName("unit_price_paise") val unitPricePaise: Long,
    @SerialName("mrp_paise") val mrpPaise: Long,
    @SerialName("match_type") val matchType: MatchType,
)

@Serializable
data class CartFees(
    @SerialName("delivery_paise") val deliveryPaise: Long = 0L,
    @SerialName("handling_paise") val handlingPaise: Long = 0L,
    @SerialName("small_cart_paise") val smallCartPaise: Long = 0L,
    @SerialName("surge_paise") val surgePaise: Long = 0L,
    @SerialName("slot_paise") val slotPaise: Long = 0L,
    @SerialName("tax_on_charges_paise") val taxOnChargesPaise: Long = 0L,
    @SerialName("other_paise") val otherPaise: Long = 0L,
)

@Serializable
data class CartCheckoutInfo(
    @SerialName("in_app_webview_ready") val inAppWebviewReady: Boolean,
    @SerialName("app_handoff_support") val appHandoffSupport: AppHandoffSupport,
    @SerialName("app_handoff_note") val appHandoffNote: String? = null,
)

@Serializable
data class CartQuote(
    @SerialName("platform_id") val platformId: PlatformId,
    val status: QuoteStatus,
    @SerialName("quote_freshness") val quoteFreshness: QuoteFreshness,
    @SerialName("line_items") val lineItems: List<CartLineItem> = emptyList(),
    @SerialName("item_subtotal_paise") val itemSubtotalPaise: Long = 0L,
    @SerialName("mrp_total_paise") val mrpTotalPaise: Long = 0L,
    @SerialName("missing_items_count") val missingItemsCount: Int = 0,
    val fees: CartFees = CartFees(),
    @SerialName("free_delivery_threshold_paise") val freeDeliveryThresholdPaise: Long? = null,
    @SerialName("amount_to_free_delivery_paise") val amountToFreeDeliveryPaise: Long? = null,
    @SerialName("best_universal_coupon") val bestUniversalCoupon: String? = null,
    @SerialName("payment_specific_offers") val paymentSpecificOffers: List<String> = emptyList(),
    @SerialName("wallet_credit_applied_paise") val walletCreditAppliedPaise: Long = 0L,
    @SerialName("net_payable_paise") val netPayablePaise: Long = 0L,
    @SerialName("eta_minutes") val etaMinutes: Int? = null,
    val checkout: CartCheckoutInfo,
)

@Serializable
data class SplitCartPlan(
    val legs: List<CartQuote>,
    @SerialName("verified_live") val verifiedLive: Boolean,
    @SerialName("combined_payable_paise") val combinedPayablePaise: Long,
    @SerialName("savings_vs_best_single_paise") val savingsVsBestSinglePaise: Long,
    @SerialName("blocker_substitutes") val blockerSubstitutes: List<String> = emptyList(),
    @SerialName("max_eta_minutes") val maxEtaMinutes: Int? = null,
)

@Serializable
data class Basket(
    @SerialName("basket_id") val basketId: String,
    @SerialName("source_platform") val sourcePlatform: PlatformId? = null,
    @SerialName("source_cart_hash") val sourceCartHash: String? = null,
    @SerialName("prior_assignment_snapshot_json") val priorAssignmentSnapshotJson: String? = null,
)

@Serializable
data class CartLane(
    @SerialName("basket_id") val basketId: String,
    @SerialName("platform_id") val platformId: PlatformId,
    @SerialName("lane_status") val laneStatus: LaneStatus = LaneStatus.BUILDING,
    @SerialName("last_quote_json") val lastQuoteJson: String? = null,
    @SerialName("cart_swaps_json") val cartSwapsJson: String? = null,
)

@Serializable
data class ShadowCartLedger(
    @SerialName("basket_id") val basketId: String,
    @SerialName("platform_id") val platformId: PlatformId,
    @SerialName("pre_existing_cart_policy") val preExistingCartPolicy: PreExistingCartPolicy,
    @SerialName("pre_existing_items_snapshot") val preExistingItemsSnapshot: String? = null,
    @SerialName("mirrored_mutations") val mirroredMutations: String? = null,
    val state: ShadowCartState = ShadowCartState.CLEAN,
)

@Serializable
data class OrderDetectionHandoff(
    @SerialName("handoff_id") val handoffId: String,
    @SerialName("platform_id") val platformId: PlatformId,
    @SerialName("basket_id") val basketId: String,
    @SerialName("baseline_order_id") val baselineOrderId: String? = null,
    @SerialName("handoff_started_at") val handoffStartedAt: Long,
    @SerialName("handoff_lane_snapshot_json") val handoffLaneSnapshotJson: String,
    val status: HandoffStatus = HandoffStatus.POLLING,
)
