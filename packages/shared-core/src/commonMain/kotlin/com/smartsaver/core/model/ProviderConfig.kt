package com.smartsaver.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class ProviderConfig(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("platform_id") val platformId: PlatformId,
    @SerialName("publish_seq") val publishSeq: Long,
    @SerialName("min_client_version") val minClientVersion: String,
    val enabled: Boolean,
    @SerialName("allowed_origins") val allowedOrigins: List<String>,
    val capabilities: ProviderCapabilities,
    @SerialName("fee_slabs") val feeSlabs: FeeSlabs,
    val knobs: Map<String, KnobSpec> = emptyMap(),
    @SerialName("rate_limits") val rateLimits: RateLimits,
    @SerialName("auth_signals") val authSignals: AuthSignals,
    val failover: FailoverConfig = FailoverConfig(),
    @SerialName("webview_rules") val webviewRules: WebViewRules = WebViewRules(),
    @SerialName("deep_links") val deepLinks: DeepLinks,
)

@Serializable
data class ProviderCapabilities(
    @SerialName("guest_search") val guestSearch: Boolean,
    @SerialName("warm_mode") val warmMode: WarmMode,
    @SerialName("address_sync_mode") val addressSyncMode: AddressSyncMode,
    @SerialName("cart_transfer_mode") val cartTransferMode: CartTransferMode,
    @SerialName("app_handoff_support") val appHandoffSupport: AppHandoffSupport,
    @SerialName("app_handoff_note") val appHandoffNote: String? = null,
    @SerialName("supports_read_only_cart_poll") val supportsReadOnlyCartPoll: Boolean = false,
    @SerialName("supports_order_history") val supportsOrderHistory: Boolean = false,
    @SerialName("supports_coupons") val supportsCoupons: Boolean = false,
    @SerialName("supports_direct_cod") val supportsDirectCod: Boolean = false,
)

@Serializable
data class FeeSlabs(
    @SerialName("min_order_paise") val minOrderPaise: Long,
    @SerialName("free_delivery_threshold_paise") val freeDeliveryThresholdPaise: Long,
    @SerialName("base_delivery_fee_paise") val baseDeliveryFeePaise: Long,
    @SerialName("small_cart_threshold_paise") val smallCartThresholdPaise: Long,
    @SerialName("small_cart_fee_paise") val smallCartFeePaise: Long,
    @SerialName("handling_fee_paise") val handlingFeePaise: Long,
)

@Serializable
data class KnobSpec(
    val value: JsonElement,
    val type: String,
    val min: Long? = null,
    val max: Long? = null,
    val pattern: String? = null,
    @SerialName("min_floor") val minFloor: String? = null,
)

@Serializable
data class RateLimits(
    @SerialName("max_concurrent_requests") val maxConcurrentRequests: Int,
    @SerialName("search_cooldown_ms") val searchCooldownMs: Long,
    @SerialName("challenge_cooldown_ms") val challengeCooldownMs: Long,
)

@Serializable
data class AuthSignals(
    @SerialName("expired_http_statuses") val expiredHttpStatuses: List<Int> = emptyList(),
    @SerialName("expired_body_substrings") val expiredBodySubstrings: List<String> = emptyList(),
    @SerialName("detect_html_on_json") val detectHtmlOnJson: Boolean = false,
    @SerialName("challenged_http_statuses") val challengedHttpStatuses: List<Int> = emptyList(),
    @SerialName("upgrade_required_statuses") val upgradeRequiredStatuses: List<Int> = emptyList(),
)

@Serializable
data class FailoverConfig(
    @SerialName("trigger_statuses") val triggerStatuses: List<Int> = emptyList(),
    @SerialName("trigger_body_substrings") val triggerBodySubstrings: List<String> = emptyList(),
    @SerialName("retry_origins") val retryOrigins: List<String> = emptyList(),
)

@Serializable
data class WebViewRules(
    @SerialName("block_subresource_types") val blockSubresourceTypes: List<String> = emptyList(),
    @SerialName("block_url_patterns") val blockUrlPatterns: List<String> = emptyList(),
    @SerialName("allow_navigation_schemes") val allowNavigationSchemes: List<String> = emptyList(),
    @SerialName("block_navigation_schemes") val blockNavigationSchemes: List<String> = emptyList(),
)

@Serializable
data class StoreListingIds(
    val android: String? = null,
    val ios: String? = null,
)

@Serializable
data class DeepLinks(
    @SerialName("android_packages") val androidPackages: List<String> = emptyList(),
    @SerialName("ios_url_schemes") val iosUrlSchemes: List<String> = emptyList(),
    @SerialName("checkout_candidates") val checkoutCandidates: List<String> = emptyList(),
    @SerialName("app_home_url") val appHomeUrl: String? = null,
    @SerialName("store_listing_ids") val storeListingIds: StoreListingIds = StoreListingIds(),
    @SerialName("fallback_web_url") val fallbackWebUrl: String? = null,
)
