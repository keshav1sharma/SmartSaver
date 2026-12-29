import Foundation
import Observation

enum AppTab: Hashable {
    case home
    case search
    case basket
    case accounts
    case pin
}

enum BackendConnectionState: Equatable {
    case checking
    case online(dbStatus: String)
    case offline
}

@MainActor
@Observable
final class AppState {
    var selectedTab: AppTab = .home
    var showPinSheet: Bool = false
    var colorSchemePreference: AppColorScheme = {
        let raw = UserDefaults.standard.string(forKey: "smartsaver.color_scheme") ?? AppColorScheme.system.rawValue
        return AppColorScheme(rawValue: raw) ?? .system
    }() {
        didSet {
            UserDefaults.standard.set(colorSchemePreference.rawValue, forKey: "smartsaver.color_scheme")
        }
    }

    var searchQuery: String = ""
    var activeQuery: String = ""
    var clusters: [ProductCluster] = []
    var isSearching: Bool = false
    var usingLiveBackend: Bool = false
    var liveStoresMode: Bool = false
    var liveStoreErrors: [StoreID: String] = [:]

    var basket: [BasketItem] = []
    var activePin: LocalityPin = ProviderConfigData.localities[0]
    var configs: [StoreID: LocalProviderConfig] = ProviderConfigData.bundledConfigs
    var accounts: [StoreID: StoreAccountState] = Dictionary(
        uniqueKeysWithValues: StoreID.allCases.map { ($0, StoreAccountState(store: $0)) }
    )

    var backendBaseURL: String
    var backendState: BackendConnectionState = .checking
    var remoteConfigCount: Int = 0
    var activeCheckoutStore: StoreID?
    var toastMessage: String?

    private let api: SmartSaverAPIClient
    let sharedCore = SharedCoreLiveService()

    init() {
        let initialURL = sharedCore.backendBaseURL
        self.backendBaseURL = initialURL
        self.api = SmartSaverAPIClient(baseURL: URL(string: initialURL) ?? URL(string: "http://127.0.0.1:8000")!)
        clusters = SearchClusterEngine.offlineClusters(for: "", pin: activePin)
    }

    var totalBasketItemCount: Int {
        basket.reduce(0) { $0 + $1.quantity }
    }

    var rankedQuotes: [StoreQuote] {
        FeeCalculator.quoteStores(basket: basket, configs: configs, accounts: accounts, pin: activePin)
    }

    var bestQuote: StoreQuote? {
        rankedQuotes.first
    }

    var bestSavingsVsHighestPaise: Int {
        guard let best = rankedQuotes.first,
              let highest = rankedQuotes.map(\.breakdown.netPayablePaise).max() else {
            return 0
        }
        return max(0, highest - best.breakdown.netPayablePaise)
    }

    var homeDealClusters: [ProductCluster] {
        SearchClusterEngine.offlineClusters(for: "", pin: activePin)
            .sorted { $0.maxSavingsPaise > $1.maxSavingsPaise }
    }

    var splitCartPlan: SplitCartPlan? {
        SplitCartOptimizer.optimize(
            basket: basket,
            rankedQuotes: rankedQuotes,
            configs: configs,
            accounts: accounts,
            pin: activePin
        )
    }

    func openCompare(query: String) {
        selectedTab = .search
        Task {
            await performSearch(query: query)
        }
    }

    func quantity(for clusterID: String) -> Int {
        basket.first(where: { $0.id == clusterID })?.quantity ?? 0
    }

    func addToBasket(_ cluster: ProductCluster) {
        if let idx = basket.firstIndex(where: { $0.id == cluster.id }) {
            basket[idx].quantity += 1
        } else {
            basket.append(BasketItem(cluster: cluster, quantity: 1))
        }
    }

    func updateQuantity(for clusterID: String, delta: Int) {
        guard let idx = basket.firstIndex(where: { $0.id == clusterID }) else { return }
        let next = basket[idx].quantity + delta
        if next <= 0 {
            basket.remove(at: idx)
        } else {
            basket[idx].quantity = next
        }
    }

    func markOrderedAndClearBasket(store: StoreID? = nil) {
        basket.removeAll()
        if let store {
            showToast("Order recorded for \(store.displayName). Basket cleared.")
        } else {
            showToast("Basket cleared.")
        }
    }

    func toggleLiveStoresMode() {
        liveStoresMode.toggle()
        liveStoreErrors = [:]
        if liveStoresMode {
            showToast("Live Stores enabled — calling real store connectors on-device")
            Task {
                await sharedCore.refreshServiceability(pin: activePin)
                if !activeQuery.isEmpty {
                    await performSearch(query: activeQuery)
                }
            }
        } else {
            showToast("Demo Data mode active")
            clusters = SearchClusterEngine.offlineClusters(for: activeQuery, pin: activePin)
            usingLiveBackend = false
        }
    }

    func updateBackendBaseURL(_ raw: String) async {
        let normalized = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard normalized.hasPrefix("http://") || normalized.hasPrefix("https://") else {
            showToast("Enter a valid http:// or https:// URL")
            return
        }
        backendBaseURL = normalized
        sharedCore.updateBackendBaseURL(normalized)
        await api.updateBaseURL(normalized)
        await refreshBackendStatus()
    }

    func selectPin(_ pin: LocalityPin) {
        activePin = pin
        if liveStoresMode {
            Task {
                await sharedCore.refreshServiceability(pin: pin)
                if !activeQuery.isEmpty {
                    await performSearch(query: activeQuery)
                }
            }
        } else {
            clusters = SearchClusterEngine.offlineClusters(for: activeQuery, pin: activePin)
        }
        basket = basket.map { item in
            let updatedOffers = item.cluster.offers.map { offer in
                let baseETA = CatalogData.catalog
                    .flatMap(\.offers)
                    .first(where: { $0.id == offer.id })?.etaMinutes ?? offer.etaMinutes
                return StoreOffer(
                    id: offer.id,
                    store: offer.store,
                    catalogID: offer.catalogID,
                    rawTitle: offer.rawTitle,
                    rawPackText: offer.rawPackText,
                    brand: offer.brand,
                    pricePaise: offer.pricePaise,
                    mrpPaise: offer.mrpPaise,
                    unitValue: offer.unitValue,
                    unitKind: offer.unitKind,
                    inStock: offer.inStock,
                    matchType: offer.matchType,
                    etaMinutes: pin.eta(for: offer.store, baseMinutes: baseETA)
                )
            }
            let updatedCluster = ProductCluster(
                id: item.cluster.id,
                displayTitle: item.cluster.displayTitle,
                brand: item.cluster.brand,
                packSummary: item.cluster.packSummary,
                category: item.cluster.category,
                unitValue: item.cluster.unitValue,
                unitKind: item.cluster.unitKind,
                offers: updatedOffers,
                matchFreshness: item.cluster.matchFreshness
            )
            return BasketItem(cluster: updatedCluster, quantity: item.quantity)
        }
    }

    func applyCustomPincode(_ raw: String) -> Bool {
        let digits = raw.filter(\.isNumber)
        guard digits.count == 6 else { return false }
        let seed = Int(digits.suffix(2)) ?? 0
        let custom = LocalityPin(
            city: "India",
            area: "PIN \(digits)",
            pincode: digits,
            etaOffsets: [
                .blinkit: (seed % 5) - 1,
                .zepto: (seed % 4),
                .instamart: (seed % 5),
                .bbnow: (seed % 6) + 1
            ]
        )
        selectPin(custom)
        showToast("Delivery pin updated to \(digits)")
        return true
    }

    func toggleConnection(for store: StoreID) {
        let wasConnected = accounts[store]?.isConnected ?? false
        accounts[store, default: StoreAccountState(store: store)].isConnected.toggle()
        if wasConnected {
            let origins = (configs[store] ?? ProviderConfigData.config(for: store)).allowedOrigins
            Task {
                await sharedCore.signOut(store: store, allowedOrigins: origins)
            }
        }
    }

    func toggleMembership(for store: StoreID) {
        accounts[store, default: StoreAccountState(store: store)].membershipActive.toggle()
    }

    func toggleWalletCredit(for store: StoreID) {
        let current = accounts[store, default: StoreAccountState(store: store)].walletCreditPaise
        accounts[store, default: StoreAccountState(store: store)].walletCreditPaise = current > 0 ? 0 : 2500
    }

    func bootstrapBackend() async {
        await refreshBackendStatus()
        await performSearch(query: activeQuery)
    }

    func refreshBackendStatus() async {
        backendState = .checking
        if let synced = await sharedCore.refreshRemoteConfigs() {
            if synced.backendOnline {
                backendState = .online(dbStatus: synced.dbStatus)
                remoteConfigCount = synced.fetchedCount
                for cfg in synced.configs {
                    if let store = StoreID(rawValue: cfg.platformID) {
                        configs[store] = cfg
                    }
                }
                return
            }
        }

        do {
            let health = try await api.fetchHealth()
            backendState = .online(dbStatus: health.db)
            let remoteConfigs = try await api.fetchConfigs()
            remoteConfigCount = remoteConfigs.count
            for cfg in remoteConfigs {
                if let store = StoreID(rawValue: cfg.platformID) {
                    configs[store] = cfg
                }
            }
        } catch {
            backendState = .offline
            remoteConfigCount = 0
        }
    }

    func performSearch(query: String) async {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        activeQuery = trimmed
        searchQuery = trimmed
        isSearching = true
        liveStoreErrors = [:]
        defer { isSearching = false }

        if liveStoresMode && !trimmed.isEmpty {
            let outcome = await sharedCore.searchLive(query: trimmed, pin: activePin)
            if outcome.usedSharedCore {
                clusters = outcome.clusters
                liveStoreErrors = outcome.storeErrors
                usingLiveBackend = outcome.matchFreshness != .offlineFallback
                return
            }
        }

        if !trimmed.isEmpty {
            do {
                let liveClusters = try await api.clusterProducts(query: trimmed, pin: activePin)
                if !liveClusters.isEmpty {
                    clusters = liveClusters
                    usingLiveBackend = true
                    return
                }
            } catch {
                usingLiveBackend = false
            }
        }

        clusters = SearchClusterEngine.offlineClusters(for: trimmed, pin: activePin)
        usingLiveBackend = false
    }

    func syncLiveCheckoutHandoff(for store: StoreID) async -> LiveCheckoutHandoff? {
        guard liveStoresMode,
              let quote = rankedQuotes.first(where: { $0.store == store }) else {
            return nil
        }
        return await sharedCore.syncCheckoutHandoff(store: store, quote: quote, pin: activePin)
    }

    func handleDeepLink(_ url: URL) {
        guard url.scheme?.lowercased() == "smartsaver",
              url.host?.lowercased() == "search" else {
            return
        }
        let components = URLComponents(url: url, resolvingAgainstBaseURL: false)
        let rawQuery = components?.queryItems?.first(where: { $0.name == "q" })?.value ?? ""
        let parsed = ShareTitleParser.extractQuery(from: rawQuery) ?? rawQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        selectedTab = .search
        Task {
            await performSearch(query: parsed)
        }
    }

    func showToast(_ message: String) {
        toastMessage = message
        Task {
            try? await Task.sleep(for: .seconds(2.4))
            if toastMessage == message {
                toastMessage = nil
            }
        }
    }
}
