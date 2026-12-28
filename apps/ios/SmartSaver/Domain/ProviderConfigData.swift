import Foundation

enum ProviderConfigData {
    static let bundledConfigs: [StoreID: LocalProviderConfig] = [
        .blinkit: LocalProviderConfig(
            schemaVersion: 1,
            platformID: "blinkit",
            publishSeq: 2,
            enabled: true,
            allowedOrigins: ["https://blinkit.com"],
            capabilities: StoreCapabilities(
                guestSearch: true,
                cartTransferMode: "share_cart_deeplink",
                appHandoffSupport: "direct_cart",
                appHandoffNote: "Opens Blinkit directly with your synced cart via share-cart link.",
                supportsReadOnlyCartPoll: false,
                supportsOrderHistory: true
            ),
            feeSlabs: FeeSlabs(
                minOrderPaise: 9900,
                freeDeliveryThresholdPaise: 19900,
                baseDeliveryFeePaise: 2500,
                smallCartThresholdPaise: 9900,
                smallCartFeePaise: 2000,
                handlingFeePaise: 900
            ),
            webviewRules: WebViewRules(
                allowNavigationSchemes: StoreNavigationPolicy.defaultAllowedSchemes,
                blockNavigationSchemes: ["intent", "android-app", "blinkit"]
            ),
            deepLinks: DeepLinks(
                checkoutCandidates: ["https://blinkit.com/cart"],
                appHomeURL: "https://blinkit.com/",
                fallbackWebURL: "https://blinkit.com/cart"
            )
        ),
        .zepto: LocalProviderConfig(
            schemaVersion: 1,
            platformID: "zepto",
            publishSeq: 1,
            enabled: true,
            allowedOrigins: ["https://www.zepto.com", "https://bff-gateway.zepto.com"],
            capabilities: StoreCapabilities(
                guestSearch: true,
                cartTransferMode: "local_storage_preload",
                appHandoffSupport: "unsupported",
                appHandoffNote: "Complete checkout in the embedded browser with preloaded cart storage.",
                supportsReadOnlyCartPoll: false,
                supportsOrderHistory: true
            ),
            feeSlabs: FeeSlabs(
                minOrderPaise: 9900,
                freeDeliveryThresholdPaise: 19900,
                baseDeliveryFeePaise: 2500,
                smallCartThresholdPaise: 9900,
                smallCartFeePaise: 2000,
                handlingFeePaise: 990
            ),
            webviewRules: WebViewRules(
                allowNavigationSchemes: StoreNavigationPolicy.defaultAllowedSchemes,
                blockNavigationSchemes: ["intent", "android-app", "zepto"]
            ),
            deepLinks: DeepLinks(
                checkoutCandidates: ["https://www.zepto.com/cart"],
                appHomeURL: "https://www.zepto.com/",
                fallbackWebURL: "https://www.zepto.com/cart"
            )
        ),
        .instamart: LocalProviderConfig(
            schemaVersion: 1,
            platformID: "instamart",
            publishSeq: 1,
            enabled: true,
            allowedOrigins: ["https://www.swiggy.com"],
            capabilities: StoreCapabilities(
                guestSearch: true,
                cartTransferMode: "server_rest",
                appHandoffSupport: "clear_first_tip",
                appHandoffNote: "Clear any old items in Swiggy Instamart before opening the synced cart.",
                supportsReadOnlyCartPoll: false,
                supportsOrderHistory: true
            ),
            feeSlabs: FeeSlabs(
                minOrderPaise: 9900,
                freeDeliveryThresholdPaise: 19900,
                baseDeliveryFeePaise: 2500,
                smallCartThresholdPaise: 9900,
                smallCartFeePaise: 2000,
                handlingFeePaise: 900
            ),
            webviewRules: WebViewRules(
                allowNavigationSchemes: StoreNavigationPolicy.defaultAllowedSchemes,
                blockNavigationSchemes: ["intent", "android-app", "swiggy"]
            ),
            deepLinks: DeepLinks(
                checkoutCandidates: [
                    "https://www.swiggy.com/instamart/checkout",
                    "https://www.swiggy.com/instamart"
                ],
                appHomeURL: "https://www.swiggy.com/instamart",
                fallbackWebURL: "https://www.swiggy.com/instamart/checkout"
            )
        ),
        .bbnow: LocalProviderConfig(
            schemaVersion: 1,
            platformID: "bbnow",
            publishSeq: 2,
            enabled: true,
            allowedOrigins: ["https://www.bigbasket.com"],
            capabilities: StoreCapabilities(
                guestSearch: true,
                cartTransferMode: "server_rest",
                appHandoffSupport: "home_with_tip",
                appHandoffNote: "Open BB Now to review your synced basket and complete payment.",
                supportsReadOnlyCartPoll: true,
                supportsOrderHistory: false
            ),
            feeSlabs: FeeSlabs(
                minOrderPaise: 9900,
                freeDeliveryThresholdPaise: 19900,
                baseDeliveryFeePaise: 2500,
                smallCartThresholdPaise: 9900,
                smallCartFeePaise: 2000,
                handlingFeePaise: 900
            ),
            webviewRules: WebViewRules(
                allowNavigationSchemes: StoreNavigationPolicy.defaultAllowedSchemes,
                blockNavigationSchemes: ["intent", "android-app", "bigbasket"]
            ),
            deepLinks: DeepLinks(
                checkoutCandidates: ["https://www.bigbasket.com/basket/"],
                appHomeURL: "https://www.bigbasket.com/",
                fallbackWebURL: "https://www.bigbasket.com/basket/"
            )
        )
    ]

    static func config(for store: StoreID) -> LocalProviderConfig {
        bundledConfigs[store]!
    }

    static let localities: [LocalityPin] = [
        LocalityPin(
            city: "Bengaluru",
            area: "Indiranagar",
            pincode: "560038",
            etaOffsets: [.blinkit: 0, .zepto: 0, .instamart: 0, .bbnow: 0],
            lat: 12.9784,
            lng: 77.6408
        ),
        LocalityPin(
            city: "Bengaluru",
            area: "Koramangala",
            pincode: "560034",
            etaOffsets: [.blinkit: 1, .zepto: -1, .instamart: 1, .bbnow: 2],
            lat: 12.9352,
            lng: 77.6245
        ),
        LocalityPin(
            city: "Mumbai",
            area: "Bandra West",
            pincode: "400050",
            etaOffsets: [.blinkit: 2, .zepto: 0, .instamart: 2, .bbnow: 3],
            lat: 19.0596,
            lng: 72.8295
        ),
        LocalityPin(
            city: "Delhi",
            area: "Saket",
            pincode: "110017",
            etaOffsets: [.blinkit: -1, .zepto: 2, .instamart: 1, .bbnow: 4],
            lat: 28.5245,
            lng: 77.2066
        ),
        LocalityPin(
            city: "Gurugram",
            area: "DLF Phase 4",
            pincode: "122009",
            etaOffsets: [.blinkit: -2, .zepto: 1, .instamart: 2, .bbnow: 3],
            lat: 28.4679,
            lng: 77.0825
        )
    ]
}
