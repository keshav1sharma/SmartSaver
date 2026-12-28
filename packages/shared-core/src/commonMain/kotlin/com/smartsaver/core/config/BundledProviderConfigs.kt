package com.smartsaver.core.config

import com.smartsaver.core.model.AddressSyncMode
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.AuthSignals
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.DeepLinks
import com.smartsaver.core.model.FailoverConfig
import com.smartsaver.core.model.FeeSlabs
import com.smartsaver.core.model.KnobSpec
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderCapabilities
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.RateLimits
import com.smartsaver.core.model.StoreListingIds
import com.smartsaver.core.model.WarmMode
import com.smartsaver.core.model.WebViewRules
import kotlinx.serialization.json.JsonPrimitive

object BundledProviderConfigs {
    private val defaultAllowedNavSchemes = listOf(
        "https",
        "upi",
        "tez",
        "gpay",
        "phonepe",
        "paytmmp",
        "credpay",
        "bhim",
    )

    private val defaultBlockedSubresources = listOf("image", "font", "video", "audio")

    val all: Map<PlatformId, ProviderConfig> = mapOf(
        PlatformId.BLINKIT to ProviderConfig(
            schemaVersion = 1,
            platformId = PlatformId.BLINKIT,
            publishSeq = 2,
            minClientVersion = "1.0.0",
            enabled = true,
            allowedOrigins = listOf("https://blinkit.com"),
            capabilities = ProviderCapabilities(
                guestSearch = true,
                warmMode = WarmMode.HIDDEN_WEBVIEW,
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
            knobs = mapOf(
                "searchPages" to KnobSpec(JsonPrimitive(3), type = "int", min = 1, max = 6),
                "searchPageSize" to KnobSpec(JsonPrimitive(12), type = "int", min = 1, max = 48),
                "searchResultLimit" to KnobSpec(JsonPrimitive(40), type = "int", min = 1, max = 200),
                "cartMutationDelayMs" to KnobSpec(JsonPrimitive(350), type = "int", min = 0, max = 5_000),
            ),
            rateLimits = RateLimits(2, 60_000, 600_000),
            authSignals = AuthSignals(
                expiredHttpStatuses = listOf(401),
                detectHtmlOnJson = true,
                challengedHttpStatuses = listOf(202, 403, 429),
                upgradeRequiredStatuses = listOf(426),
            ),
            webviewRules = WebViewRules(
                blockSubresourceTypes = defaultBlockedSubresources,
                allowNavigationSchemes = defaultAllowedNavSchemes,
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
            knobs = mapOf(
                "appVersion" to KnobSpec(
                    value = JsonPrimitive("18.3.0"),
                    type = "regex",
                    pattern = "^\\d+(\\.\\d+){1,3}$",
                    minFloor = "18.3.0",
                ),
                "searchPageCount" to KnobSpec(JsonPrimitive(5), type = "int", min = 1, max = 10),
                "billingMaxAttempts" to KnobSpec(JsonPrimitive(5), type = "int", min = 1, max = 10),
                "cartMutationDelayMs" to KnobSpec(JsonPrimitive(350), type = "int", min = 0, max = 5_000),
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
                blockSubresourceTypes = defaultBlockedSubresources,
                allowNavigationSchemes = defaultAllowedNavSchemes,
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
            knobs = mapOf(
                "selectLocationMaxAttempts" to KnobSpec(JsonPrimitive(4), type = "int", min = 1, max = 8),
                "billingMaxAttempts" to KnobSpec(JsonPrimitive(5), type = "int", min = 1, max = 10),
                "cartMutationDelayMs" to KnobSpec(JsonPrimitive(350), type = "int", min = 0, max = 5_000),
            ),
            rateLimits = RateLimits(2, 60_000, 600_000),
            authSignals = AuthSignals(
                expiredHttpStatuses = listOf(401),
                detectHtmlOnJson = true,
                challengedHttpStatuses = listOf(202, 403, 429),
                upgradeRequiredStatuses = listOf(426),
            ),
            webviewRules = WebViewRules(
                blockSubresourceTypes = defaultBlockedSubresources,
                allowNavigationSchemes = defaultAllowedNavSchemes,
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
            publishSeq = 2,
            minClientVersion = "1.0.0",
            enabled = true,
            allowedOrigins = listOf("https://www.bigbasket.com"),
            capabilities = ProviderCapabilities(
                guestSearch = true,
                warmMode = WarmMode.HIDDEN_WEBVIEW,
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
            knobs = mapOf(
                "searchPages" to KnobSpec(JsonPrimitive(2), type = "int", min = 1, max = 5),
                "cartMutationDelayMs" to KnobSpec(JsonPrimitive(350), type = "int", min = 0, max = 5_000),
            ),
            rateLimits = RateLimits(2, 60_000, 600_000),
            authSignals = AuthSignals(
                expiredHttpStatuses = listOf(401),
                detectHtmlOnJson = true,
                challengedHttpStatuses = listOf(202, 403, 429),
                upgradeRequiredStatuses = listOf(426),
            ),
            webviewRules = WebViewRules(
                blockSubresourceTypes = defaultBlockedSubresources,
                allowNavigationSchemes = defaultAllowedNavSchemes,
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
        PlatformId.FLIPKART_MINUTES to ProviderConfig(
            schemaVersion = 1,
            platformId = PlatformId.FLIPKART_MINUTES,
            publishSeq = 1,
            minClientVersion = "1.0.0",
            enabled = false,
            allowedOrigins = listOf(
                "https://www.flipkart.com",
                "https://1.rome.api.flipkart.com",
                "https://2.rome.api.flipkart.com",
            ),
            capabilities = ProviderCapabilities(
                guestSearch = true,
                warmMode = WarmMode.HIDDEN_WEBVIEW,
                addressSyncMode = AddressSyncMode.API,
                cartTransferMode = CartTransferMode.SERVER_REST,
                appHandoffSupport = AppHandoffSupport.HOME_WITH_TIP,
                appHandoffNote = "Open Flipkart and tap Minutes to view your synced basket.",
                supportsReadOnlyCartPoll = true,
                supportsOrderHistory = true,
            ),
            feeSlabs = FeeSlabs(
                minOrderPaise = 9_900,
                freeDeliveryThresholdPaise = 9_900,
                baseDeliveryFeePaise = 2_500,
                smallCartThresholdPaise = 9_900,
                smallCartFeePaise = 0,
                handlingFeePaise = 0,
            ),
            knobs = mapOf(
                "searchMaxPages" to KnobSpec(JsonPrimitive(5), type = "int", min = 1, max = 10),
                "searchResultLimit" to KnobSpec(JsonPrimitive(40), type = "int", min = 1, max = 200),
                "cartMutationDelayMs" to KnobSpec(JsonPrimitive(350), type = "int", min = 0, max = 5_000),
                "maxDcRetries" to KnobSpec(JsonPrimitive(3), type = "int", min = 0, max = 5),
            ),
            rateLimits = RateLimits(2, 60_000, 600_000),
            authSignals = AuthSignals(
                expiredHttpStatuses = listOf(401),
                expiredBodySubstrings = listOf("locationNotSet"),
                detectHtmlOnJson = true,
                challengedHttpStatuses = listOf(202, 403, 429),
                upgradeRequiredStatuses = listOf(426),
            ),
            failover = FailoverConfig(
                triggerStatuses = listOf(406),
                triggerBodySubstrings = listOf("dc change"),
                retryOrigins = listOf(
                    "https://1.rome.api.flipkart.com",
                    "https://2.rome.api.flipkart.com",
                ),
            ),
            webviewRules = WebViewRules(
                blockSubresourceTypes = defaultBlockedSubresources,
                blockUrlPatterns = listOf("/sw.js"),
                allowNavigationSchemes = defaultAllowedNavSchemes,
                blockNavigationSchemes = listOf("intent", "android-app", "flipkart"),
            ),
            deepLinks = DeepLinks(
                androidPackages = listOf("com.flipkart.minutes.android", "com.flipkart.android"),
                iosUrlSchemes = listOf("flipkart://"),
                checkoutCandidates = listOf("https://www.flipkart.com/viewcart?marketplace=HYPERLOCAL"),
                appHomeUrl = "https://www.flipkart.com/flipkart-minutes-store?marketplace=HYPERLOCAL",
                storeListingIds = StoreListingIds(android = "com.flipkart.android", ios = "742044692"),
                fallbackWebUrl = "https://www.flipkart.com/viewcart?marketplace=HYPERLOCAL",
            ),
        ),
        PlatformId.AMAZON_NOW to ProviderConfig(
            schemaVersion = 1,
            platformId = PlatformId.AMAZON_NOW,
            publishSeq = 1,
            minClientVersion = "1.0.0",
            enabled = false,
            allowedOrigins = listOf("https://www.amazon.in"),
            capabilities = ProviderCapabilities(
                guestSearch = false,
                warmMode = WarmMode.HIDDEN_WEBVIEW,
                addressSyncMode = AddressSyncMode.GLOW_SAVED_ADDRESS,
                cartTransferMode = CartTransferMode.SERVER_REST,
                appHandoffSupport = AppHandoffSupport.HOME_WITH_TIP,
                appHandoffNote = "Open Amazon and tap Amazon Now to review your synced cart.",
                supportsReadOnlyCartPoll = true,
            ),
            feeSlabs = FeeSlabs(
                minOrderPaise = 9_900,
                freeDeliveryThresholdPaise = 19_900,
                baseDeliveryFeePaise = 2_500,
                smallCartThresholdPaise = 9_900,
                smallCartFeePaise = 2_000,
                handlingFeePaise = 0,
            ),
            knobs = mapOf(
                "brandId" to KnobSpec(
                    value = JsonPrimitive("qqfsWw9RkO"),
                    type = "regex",
                    pattern = "^[A-Za-z0-9]{4,32}$",
                ),
                "searchPages" to KnobSpec(JsonPrimitive(3), type = "int", min = 1, max = 6),
                "searchResultLimit" to KnobSpec(JsonPrimitive(40), type = "int", min = 1, max = 200),
                "cartMutationDelayMs" to KnobSpec(JsonPrimitive(350), type = "int", min = 0, max = 5_000),
                "glowRetryDelayMs" to KnobSpec(JsonPrimitive(500), type = "int", min = 100, max = 5_000),
            ),
            rateLimits = RateLimits(2, 60_000, 600_000),
            authSignals = AuthSignals(
                expiredHttpStatuses = listOf(401, 403),
                expiredBodySubstrings = listOf("Sign in to Amazon to continue"),
                detectHtmlOnJson = true,
                challengedHttpStatuses = listOf(202, 429),
                upgradeRequiredStatuses = listOf(426),
            ),
            webviewRules = WebViewRules(
                blockSubresourceTypes = defaultBlockedSubresources,
                allowNavigationSchemes = defaultAllowedNavSchemes,
                blockNavigationSchemes = listOf("intent", "android-app", "amazon"),
            ),
            deepLinks = DeepLinks(
                androidPackages = listOf("in.amazon.mShop.android.shopping"),
                iosUrlSchemes = listOf("amazon://"),
                checkoutCandidates = listOf("https://www.amazon.in/tez/browse"),
                appHomeUrl = "https://www.amazon.in/tez/browse",
                storeListingIds = StoreListingIds(android = "in.amazon.mShop.android.shopping", ios = "335187483"),
                fallbackWebUrl = "https://www.amazon.in/tez/browse",
            ),
        ),
        PlatformId.JIOMART to ProviderConfig(
            schemaVersion = 1,
            platformId = PlatformId.JIOMART,
            publishSeq = 1,
            minClientVersion = "1.0.0",
            enabled = false,
            allowedOrigins = listOf("https://www.jiomart.com"),
            capabilities = ProviderCapabilities(
                guestSearch = true,
                warmMode = WarmMode.HIDDEN_WEBVIEW,
                addressSyncMode = AddressSyncMode.HEADER,
                cartTransferMode = CartTransferMode.SERVER_REST,
                appHandoffSupport = AppHandoffSupport.HOME_WITH_TIP,
                appHandoffNote = "Open JioMart to review your synced basket and complete payment.",
                supportsReadOnlyCartPoll = true,
                supportsOrderHistory = true,
            ),
            feeSlabs = FeeSlabs(
                minOrderPaise = 9_900,
                freeDeliveryThresholdPaise = 9_900,
                baseDeliveryFeePaise = 2_500,
                smallCartThresholdPaise = 9_900,
                smallCartFeePaise = 0,
                handlingFeePaise = 0,
            ),
            knobs = mapOf(
                "searchPageSize" to KnobSpec(JsonPrimitive(40), type = "int", min = 1, max = 100),
                "cartMaxAttempts" to KnobSpec(JsonPrimitive(3), type = "int", min = 1, max = 5),
                "cartRetryDelayMs" to KnobSpec(JsonPrimitive(500), type = "int", min = 100, max = 5_000),
            ),
            rateLimits = RateLimits(2, 60_000, 600_000),
            authSignals = AuthSignals(
                expiredHttpStatuses = listOf(401),
                detectHtmlOnJson = true,
                challengedHttpStatuses = listOf(202, 403, 429),
                upgradeRequiredStatuses = listOf(426),
            ),
            webviewRules = WebViewRules(
                blockSubresourceTypes = defaultBlockedSubresources,
                allowNavigationSchemes = defaultAllowedNavSchemes,
                blockNavigationSchemes = listOf("intent", "android-app", "jiomart"),
            ),
            deepLinks = DeepLinks(
                androidPackages = listOf("com.jpl.jiomart"),
                iosUrlSchemes = listOf("jiomart://"),
                checkoutCandidates = listOf("https://www.jiomart.com/checkout/cart"),
                appHomeUrl = "https://www.jiomart.com/?tab=groceries",
                storeListingIds = StoreListingIds(android = "com.jpl.jiomart", ios = "1522085683"),
                fallbackWebUrl = "https://www.jiomart.com/checkout/cart",
            ),
        ),
    )

    fun get(platformId: PlatformId): ProviderConfig = all.getValue(platformId)
}
