import Foundation

enum StoreID: String, CaseIterable, Identifiable, Codable, Hashable {
    case blinkit
    case zepto
    case instamart
    case bbnow

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .blinkit: return "Blinkit"
        case .zepto: return "Zepto"
        case .instamart: return "Instamart"
        case .bbnow: return "BB Now"
        }
    }

    var shortCode: String {
        switch self {
        case .blinkit: return "BL"
        case .zepto: return "ZP"
        case .instamart: return "IM"
        case .bbnow: return "BB"
        }
    }

    var supportsLiveBill: Bool {
        switch self {
        case .blinkit, .zepto: return true
        case .instamart, .bbnow: return false
        }
    }
}

enum UnitKind: String, Codable, Hashable {
    case gram = "g"
    case milliliter = "ml"
    case piece = "pc"
}

enum MatchType: String, Codable, Hashable {
    case exact
    case packVariance = "pack_variance"
}

enum MatchFreshness: String, Codable, Hashable {
    case canonical
    case provisional
    case offlineFallback = "offline_fallback"
}

enum QuoteFreshness: String, Codable, Hashable {
    case liveCartBill = "live_cart_bill"
    case liveItemsEst = "live_items_est"
}

struct FeeSlabs: Codable, Hashable {
    let minOrderPaise: Int
    let freeDeliveryThresholdPaise: Int
    let baseDeliveryFeePaise: Int
    let smallCartThresholdPaise: Int
    let smallCartFeePaise: Int
    let handlingFeePaise: Int

    enum CodingKeys: String, CodingKey {
        case minOrderPaise = "min_order_paise"
        case freeDeliveryThresholdPaise = "free_delivery_threshold_paise"
        case baseDeliveryFeePaise = "base_delivery_fee_paise"
        case smallCartThresholdPaise = "small_cart_threshold_paise"
        case smallCartFeePaise = "small_cart_fee_paise"
        case handlingFeePaise = "handling_fee_paise"
    }
}

struct StoreCapabilities: Codable, Hashable {
    let guestSearch: Bool
    let cartTransferMode: String
    let appHandoffSupport: String
    let appHandoffNote: String
    let supportsReadOnlyCartPoll: Bool
    let supportsOrderHistory: Bool

    enum CodingKeys: String, CodingKey {
        case guestSearch = "guest_search"
        case cartTransferMode = "cart_transfer_mode"
        case appHandoffSupport = "app_handoff_support"
        case appHandoffNote = "app_handoff_note"
        case supportsReadOnlyCartPoll = "supports_read_only_cart_poll"
        case supportsOrderHistory = "supports_order_history"
    }
}

struct WebViewRules: Codable, Hashable {
    let allowNavigationSchemes: [String]
    let blockNavigationSchemes: [String]

    enum CodingKeys: String, CodingKey {
        case allowNavigationSchemes = "allow_navigation_schemes"
        case blockNavigationSchemes = "block_navigation_schemes"
    }
}

struct DeepLinks: Codable, Hashable {
    let checkoutCandidates: [String]
    let appHomeURL: String
    let fallbackWebURL: String

    enum CodingKeys: String, CodingKey {
        case checkoutCandidates = "checkout_candidates"
        case appHomeURL = "app_home_url"
        case fallbackWebURL = "fallback_web_url"
    }
}

struct LocalProviderConfig: Codable, Identifiable, Hashable {
    var id: String { platformID }
    let schemaVersion: Int
    let platformID: String
    let publishSeq: Int
    let enabled: Bool
    let allowedOrigins: [String]
    let capabilities: StoreCapabilities
    let feeSlabs: FeeSlabs
    let webviewRules: WebViewRules
    let deepLinks: DeepLinks

    enum CodingKeys: String, CodingKey {
        case schemaVersion = "schema_version"
        case platformID = "platform_id"
        case publishSeq = "publish_seq"
        case enabled
        case allowedOrigins = "allowed_origins"
        case capabilities
        case feeSlabs = "fee_slabs"
        case webviewRules = "webview_rules"
        case deepLinks = "deep_links"
    }
}

struct StoreOffer: Identifiable, Hashable {
    let id: String
    let store: StoreID
    let catalogID: String
    let rawTitle: String
    let rawPackText: String
    let brand: String
    let pricePaise: Int
    let mrpPaise: Int
    let unitValue: Double
    let unitKind: UnitKind
    let inStock: Bool
    let matchType: MatchType
    let etaMinutes: Int
}

struct ProductCluster: Identifiable, Hashable {
    let id: String
    let displayTitle: String
    let brand: String
    let packSummary: String
    let category: String
    let unitValue: Double
    let unitKind: UnitKind
    let offers: [StoreOffer]
    let matchFreshness: MatchFreshness

    var bestOffer: StoreOffer? {
        offers.filter(\.inStock).min(by: { $0.pricePaise < $1.pricePaise })
    }

    var worstOffer: StoreOffer? {
        offers.filter(\.inStock).max(by: { $0.pricePaise < $1.pricePaise })
    }

    var hasPackVariance: Bool {
        offers.contains(where: { $0.matchType == .packVariance })
    }

    var maxSavingsPaise: Int {
        guard let best = bestOffer, let worst = worstOffer else { return 0 }
        return max(0, worst.pricePaise - best.pricePaise)
    }
}

struct BasketItem: Identifiable, Hashable {
    var id: String { cluster.id }
    let cluster: ProductCluster
    var quantity: Int
}

struct StoreAccountState: Identifiable, Hashable {
    var id: StoreID { store }
    let store: StoreID
    var isConnected: Bool = false
    var membershipActive: Bool = false
    var walletCreditPaise: Int = 0
}

struct LocalityPin: Identifiable, Hashable {
    var id: String { pincode }
    let city: String
    let area: String
    let pincode: String
    let etaOffsets: [StoreID: Int]
    let lat: Double
    let lng: Double

    init(
        city: String,
        area: String,
        pincode: String,
        etaOffsets: [StoreID: Int],
        lat: Double = 12.9784,
        lng: Double = 77.6408
    ) {
        self.city = city
        self.area = area
        self.pincode = pincode
        self.etaOffsets = etaOffsets
        self.lat = lat
        self.lng = lng
    }

    var label: String { "\(area), \(city)" }

    func eta(for store: StoreID, baseMinutes: Int) -> Int {
        max(6, baseMinutes + (etaOffsets[store] ?? 0))
    }
}

struct FeeBreakdown: Hashable {
    let itemsSubtotalPaise: Int
    let deliveryFeePaise: Int
    let handlingFeePaise: Int
    let smallCartFeePaise: Int
    let walletDiscountPaise: Int
    let freeDeliveryGapPaise: Int
    let freeDeliveryThresholdPaise: Int
    let belowMinOrder: Bool
    let minOrderPaise: Int

    var grossTotalPaise: Int {
        itemsSubtotalPaise + deliveryFeePaise + handlingFeePaise + smallCartFeePaise
    }

    var netPayablePaise: Int {
        max(0, grossTotalPaise - walletDiscountPaise)
    }

    var freeDeliveryProgress: Double {
        guard freeDeliveryThresholdPaise > 0 else { return 1.0 }
        return min(1.0, max(0.0, Double(itemsSubtotalPaise) / Double(freeDeliveryThresholdPaise)))
    }
}

struct StoreQuote: Identifiable, Hashable {
    var id: StoreID { store }
    let store: StoreID
    let freshness: QuoteFreshness
    let availableCount: Int
    let missingCount: Int
    let missingTitles: [String]
    let etaMinutes: Int
    let breakdown: FeeBreakdown
    let matchedItems: [(cluster: ProductCluster, offer: StoreOffer, quantity: Int)]

    static func == (lhs: StoreQuote, rhs: StoreQuote) -> Bool {
        lhs.store == rhs.store &&
        lhs.freshness == rhs.freshness &&
        lhs.availableCount == rhs.availableCount &&
        lhs.missingCount == rhs.missingCount &&
        lhs.missingTitles == rhs.missingTitles &&
        lhs.etaMinutes == rhs.etaMinutes &&
        lhs.breakdown == rhs.breakdown
    }

    func hash(into hasher: inout Hasher) {
        hasher.combine(store)
        hasher.combine(freshness)
        hasher.combine(availableCount)
        hasher.combine(missingCount)
        hasher.combine(etaMinutes)
        hasher.combine(breakdown)
    }
}

struct SplitCartLeg: Identifiable, Hashable {
    var id: StoreID { store }
    let store: StoreID
    let itemCount: Int
    let itemTitles: [String]
    let breakdown: FeeBreakdown
    let etaMinutes: Int
}

struct SplitCartPlan: Hashable {
    let primaryLeg: SplitCartLeg
    let secondaryLeg: SplitCartLeg
    let bestSingleStore: StoreID
    let singleStoreTotalPaise: Int
    let splitTotalPaise: Int
    let netSavingsPaise: Int
}
