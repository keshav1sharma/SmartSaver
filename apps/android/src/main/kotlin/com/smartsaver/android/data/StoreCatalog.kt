package com.smartsaver.android.data

import com.smartsaver.core.model.AddressSyncMode
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.AuthSignals
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.DeepLinks
import com.smartsaver.core.model.FeeSlabs
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderCapabilities
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.RateLimits
import com.smartsaver.core.model.StoreListingIds
import com.smartsaver.core.model.WarmMode
import com.smartsaver.core.model.WebViewRules

data class StoreMetadata(
    val platformId: PlatformId,
    val displayName: String,
    val shortName: String,
    val loginUrl: String,
    val accentColorHex: Long,
    val containerColorHex: Long,
    val membershipOptions: List<String>,
    val defaultEtaMinutes: Int,
)

object StoreCatalog {
    val activeM1Platforms: List<PlatformId> = listOf(
        PlatformId.BLINKIT,
        PlatformId.ZEPTO,
        PlatformId.INSTAMART,
        PlatformId.BBNOW,
    )

    val metadataByPlatform: Map<PlatformId, StoreMetadata> = mapOf(
        PlatformId.BLINKIT to StoreMetadata(
            platformId = PlatformId.BLINKIT,
            displayName = "Blinkit",
            shortName = "BLK",
            loginUrl = "https://blinkit.com/",
            accentColorHex = 0xFFCA8A04,
            containerColorHex = 0xFFFEF9C3,
            membershipOptions = listOf("None", "Blinkit Gold"),
            defaultEtaMinutes = 9,
        ),
        PlatformId.ZEPTO to StoreMetadata(
            platformId = PlatformId.ZEPTO,
            displayName = "Zepto",
            shortName = "ZEP",
            loginUrl = "https://www.zepto.com/",
            accentColorHex = 0xFF7C3AED,
            containerColorHex = 0xFFF3E8FF,
            membershipOptions = listOf("None", "Zepto Pass"),
            defaultEtaMinutes = 11,
        ),
        PlatformId.INSTAMART to StoreMetadata(
            platformId = PlatformId.INSTAMART,
            displayName = "Instamart",
            shortName = "INS",
            loginUrl = "https://www.swiggy.com/instamart",
            accentColorHex = 0xFFEA580C,
            containerColorHex = 0xFFFFEDD5,
            membershipOptions = listOf("None", "Swiggy One", "Swiggy One BLCK"),
            defaultEtaMinutes = 14,
        ),
        PlatformId.BBNOW to StoreMetadata(
            platformId = PlatformId.BBNOW,
            displayName = "BB Now",
            shortName = "BBN",
            loginUrl = "https://www.bigbasket.com/",
            accentColorHex = 0xFF15803D,
            containerColorHex = 0xFFDCFCE7,
            membershipOptions = listOf("None", "BB Star"),
            defaultEtaMinutes = 17,
        ),
    )

    val defaultConfigs: Map<PlatformId, ProviderConfig> = mapOf(
        PlatformId.BLINKIT to ProviderConfig(
            schemaVersion = 1,
            platformId = PlatformId.BLINKIT,
            publishSeq = 1,
            minClientVersion = "1.0.0",
            enabled = true,
            allowedOrigins = listOf("https://blinkit.com"),
            capabilities = ProviderCapabilities(
                guestSearch = true,
                warmMode = WarmMode.NONE,
                addressSyncMode = AddressSyncMode.HEADER,
                cartTransferMode = CartTransferMode.SHARE_CART_DEEPLINK,
                appHandoffSupport = AppHandoffSupport.DIRECT_CART,
                appHandoffNote = "Opens Blinkit directly with your synced cart via share-cart link.",
                supportsOrderHistory = true,
            ),
            feeSlabs = FeeSlabs(
                minOrderPaise = 9_900,
                freeDeliveryThresholdPaise = 19_900,
                baseDeliveryFeePaise = 2_500,
                smallCartThresholdPaise = 9_900,
                smallCartFeePaise = 2_000,
                handlingFeePaise = 900,
            ),
            rateLimits = RateLimits(2, 60_000, 600_000),
            authSignals = AuthSignals(
                expiredHttpStatuses = listOf(401, 403),
                detectHtmlOnJson = true,
                challengedHttpStatuses = listOf(202, 429),
                upgradeRequiredStatuses = listOf(426),
            ),
            webviewRules = WebViewRules(
                blockSubresourceTypes = listOf("image", "font", "video", "audio"),
                allowNavigationSchemes = listOf("https", "upi", "tez", "gpay", "phonepe", "paytmmp", "credpay", "bhim"),
                blockNavigationSchemes = listOf("intent", "android-app", "blinkit"),
            ),
            deepLinks = DeepLinks(
                androidPackages = listOf("com.grofers.customerapp"),
                iosUrlSchemes = listOf("blinkit://"),
                checkoutCandidates = listOf("https://blinkit.com/cart"),
                appHomeUrl = "https://blinkit.com/",
                storeListingIds = StoreListingIds(android = "com.grofers.customerapp", ios = "960335206"),
                fallbackWebUrl = "https://blinkit.com/cart",
            ),
        ),
        PlatformId.ZEPTO to ProviderConfig(
            schemaVersion = 1,
            platformId = PlatformId.ZEPTO,
            publishSeq = 1,
            minClientVersion = "1.0.0",
            enabled = true,
            allowedOrigins = listOf("https://www.zepto.com", "https://bff-gateway.zepto.com"),
            capabilities = ProviderCapabilities(
                guestSearch = true,
                warmMode = WarmMode.HIDDEN_WEBVIEW,
                addressSyncMode = AddressSyncMode.COOKIE,
                cartTransferMode = CartTransferMode.LOCAL_STORAGE_PRELOAD,
                appHandoffSupport = AppHandoffSupport.UNSUPPORTED,
                appHandoffNote = "Zepto app cannot import external carts. Complete checkout in the embedded browser.",
                supportsOrderHistory = true,
            ),
            feeSlabs = FeeSlabs(
                minOrderPaise = 9_900,
                freeDeliveryThresholdPaise = 19_900,
                baseDeliveryFeePaise = 2_500,
                smallCartThresholdPaise = 9_900,
                smallCartFeePaise = 2_000,
                handlingFeePaise = 990,
            ),
            rateLimits = RateLimits(2, 60_000, 600_000),
            authSignals = AuthSignals(
                expiredHttpStatuses = listOf(401),
                expiredBodySubstrings = listOf("LOGIN_REQUIRED"),
                detectHtmlOnJson = true,
                challengedHttpStatuses = listOf(202, 403, 429, 299),
                upgradeRequiredStatuses = listOf(426),
            ),
            webviewRules = WebViewRules(
                blockSubresourceTypes = listOf("image", "font", "video", "audio"),
                allowNavigationSchemes = listOf("https", "upi", "tez", "gpay", "phonepe", "paytmmp", "credpay", "bhim"),
                blockNavigationSchemes = listOf("intent", "android-app", "zepto"),
            ),
            deepLinks = DeepLinks(
                androidPackages = listOf("com.zeptoconsumerapp"),
                iosUrlSchemes = listOf("zepto://"),
                checkoutCandidates = listOf("https://www.zepto.com/cart"),
                appHomeUrl = "https://www.zepto.com/",
                storeListingIds = StoreListingIds(android = "com.zeptoconsumerapp", ios = "1575323645"),
                fallbackWebUrl = "https://www.zepto.com/cart",
            ),
        ),
        PlatformId.INSTAMART to ProviderConfig(
            schemaVersion = 1,
            platformId = PlatformId.INSTAMART,
            publishSeq = 1,
            minClientVersion = "1.0.0",
            enabled = true,
            allowedOrigins = listOf("https://www.swiggy.com"),
            capabilities = ProviderCapabilities(
                guestSearch = true,
                warmMode = WarmMode.HIDDEN_WEBVIEW,
                addressSyncMode = AddressSyncMode.COOKIE,
                cartTransferMode = CartTransferMode.SERVER_REST,
                appHandoffSupport = AppHandoffSupport.CLEAR_FIRST_TIP,
                appHandoffNote = "Clear any old items in Swiggy Instamart before opening the synced cart.",
                supportsOrderHistory = true,
            ),
            feeSlabs = FeeSlabs(
                minOrderPaise = 9_900,
                freeDeliveryThresholdPaise = 19_900,
                baseDeliveryFeePaise = 2_500,
                smallCartThresholdPaise = 9_900,
                smallCartFeePaise = 2_000,
                handlingFeePaise = 900,
            ),
            rateLimits = RateLimits(2, 60_000, 600_000),
            authSignals = AuthSignals(
                expiredHttpStatuses = listOf(401),
                detectHtmlOnJson = true,
                challengedHttpStatuses = listOf(202, 403, 429),
                upgradeRequiredStatuses = listOf(426),
            ),
            webviewRules = WebViewRules(
                blockSubresourceTypes = listOf("image", "font", "video", "audio"),
                allowNavigationSchemes = listOf("https", "upi", "tez", "gpay", "phonepe", "paytmmp", "credpay", "bhim"),
                blockNavigationSchemes = listOf("intent", "android-app", "swiggy"),
            ),
            deepLinks = DeepLinks(
                androidPackages = listOf("in.swiggy.android.instamart", "in.swiggy.android"),
                iosUrlSchemes = listOf("swiggy://"),
                checkoutCandidates = listOf(
                    "https://www.swiggy.com/instamart/checkout",
                    "https://www.swiggy.com/instamart",
                ),
                appHomeUrl = "https://www.swiggy.com/instamart",
                storeListingIds = StoreListingIds(android = "in.swiggy.android", ios = "989540920"),
                fallbackWebUrl = "https://www.swiggy.com/instamart/checkout",
            ),
        ),
        PlatformId.BBNOW to ProviderConfig(
            schemaVersion = 1,
            platformId = PlatformId.BBNOW,
            publishSeq = 1,
            minClientVersion = "1.0.0",
            enabled = true,
            allowedOrigins = listOf("https://www.bigbasket.com"),
            capabilities = ProviderCapabilities(
                guestSearch = true,
                warmMode = WarmMode.NATIVE_HTTP_SEED,
                addressSyncMode = AddressSyncMode.API,
                cartTransferMode = CartTransferMode.SERVER_REST,
                appHandoffSupport = AppHandoffSupport.HOME_WITH_TIP,
                appHandoffNote = "Open BB Now to review your synced basket and complete payment.",
                supportsReadOnlyCartPoll = true,
            ),
            feeSlabs = FeeSlabs(
                minOrderPaise = 9_900,
                freeDeliveryThresholdPaise = 19_900,
                baseDeliveryFeePaise = 2_500,
                smallCartThresholdPaise = 9_900,
                smallCartFeePaise = 2_000,
                handlingFeePaise = 900,
            ),
            rateLimits = RateLimits(2, 60_000, 600_000),
            authSignals = AuthSignals(
                expiredHttpStatuses = listOf(401),
                detectHtmlOnJson = true,
                challengedHttpStatuses = listOf(202, 403, 429),
                upgradeRequiredStatuses = listOf(426),
            ),
            webviewRules = WebViewRules(
                blockSubresourceTypes = listOf("image", "font", "video", "audio"),
                allowNavigationSchemes = listOf("https", "upi", "tez", "gpay", "phonepe", "paytmmp", "credpay", "bhim"),
                blockNavigationSchemes = listOf("intent", "android-app", "bigbasket"),
            ),
            deepLinks = DeepLinks(
                androidPackages = listOf("com.bigbasket.mobileapp"),
                iosUrlSchemes = listOf("bigbasket://"),
                checkoutCandidates = listOf("https://www.bigbasket.com/basket/"),
                appHomeUrl = "https://www.bigbasket.com/",
                storeListingIds = StoreListingIds(android = "com.bigbasket.mobileapp", ios = "660683603"),
                fallbackWebUrl = "https://www.bigbasket.com/basket/",
            ),
        ),
    )

    fun metadata(platformId: PlatformId): StoreMetadata =
        metadataByPlatform.getValue(platformId)
}
