import Foundation
import WebKit
#if canImport(SharedCore)
@preconcurrency import SharedCore

private final class SendableBridgeBox: @unchecked Sendable {
    private let bridge: IosSharedCoreBridge

    init(_ bridge: IosSharedCoreBridge) {
        self.bridge = bridge
    }

    func updateBackendBaseUrl(_ url: String) {
        bridge.updateBackendBaseUrl(url: url)
    }

    func currentConfigsJson() -> String {
        bridge.getCurrentConfigsJson()
    }

    func refreshRemoteConfigsJson() async throws -> String {
        try await bridge.refreshRemoteConfigsJson()
    }

    func checkServiceabilityJson(pinJson: String, platformIds: [String]) async throws -> String {
        try await bridge.checkServiceabilityJson(pinJson: pinJson, platformIds: platformIds)
    }

    func searchLiveJson(
        query: String,
        pinJson: String,
        contextsJson: String,
        sessionGenerationsJson: String,
        platformIds: [String]
    ) async throws -> String {
        try await bridge.searchLiveJson(
            query: query,
            pinJson: pinJson,
            contextsJson: contextsJson,
            sessionGenerationsJson: sessionGenerationsJson,
            platformIds: platformIds
        )
    }

    func syncAndBuildCheckoutHandoffJson(
        basketId: String,
        platformId: String,
        itemsJson: String,
        contextJson: String,
        pinJson: String,
        mode: String,
        policy: String?
    ) async throws -> String {
        try await bridge.syncAndBuildCheckoutHandoffJson(
            basketId: basketId,
            platformId: platformId,
            itemsJson: itemsJson,
            contextJson: contextJson,
            pinJson: pinJson,
            mode: mode,
            policy: policy
        )
    }

    func signOutStore(platformId: String) async throws {
        try await bridge.signOutStore(platformId: platformId)
    }
}
#endif

struct LiveSearchOutcome: Sendable {
    let clusters: [ProductCluster]
    let storeErrors: [StoreID: String]
    let matchFreshness: MatchFreshness
    let usedSharedCore: Bool
}

struct LiveConfigSyncOutcome: Sendable {
    let backendOnline: Bool
    let dbStatus: String
    let fetchedCount: Int
    let configs: [LocalProviderConfig]
}

struct LiveCheckoutHandoff: Sendable {
    let status: String
    let checkoutURL: URL?
    let localStoragePreload: [String: String]
    let clearIndexedDBBeforeLoad: Bool
    let appHandoffNote: String?
    let errorMessage: String?
}

private struct KmpDeliveryPinPayload: Encodable {
    let addressId: String
    let label: String
    let lat: Double
    let lng: Double
    let pincode: String
    let formattedAddress: String
    let city: String
}

private struct KmpStoreOfferDTO: Decodable {
    let platformId: String
    let catalogId: String
    let title: String
    let brand: String?
    let packText: String?
    let pricePaise: Int64
    let mrpPaise: Int64
    let inStock: Bool
}

private struct KmpUnifiedProductOfferDTO: Decodable {
    let offer: KmpStoreOfferDTO
    let matchType: String
}

private struct KmpUnifiedProductCardDTO: Decodable {
    let canonicalSkuId: String?
    let displayTitle: String
    let packSummary: String
    let offers: [KmpUnifiedProductOfferDTO]
}

private struct KmpUnifiedSearchStateDTO: Decodable {
    let storeErrors: [String: String]?
    let clusters: [KmpUnifiedProductCardDTO]
    let matchFreshness: String
}

private struct KmpRemoteConfigSyncDTO: Decodable {
    let backendOnline: Bool
    let dbStatus: String
    let fetchedCount: Int
}

private struct KmpCheckoutHandoffDTO: Decodable {
    let status: String
    let checkoutUrl: String?
    let localStoragePreload: [String: String]?
    let clearIndexedDbBeforeLoad: Bool?
    let appHandoffNote: String?
    let errorMessage: String?
}

@MainActor
final class SharedCoreLiveService {
    private static let backendURLDefaultsKey = "smartsaver_backend_base_url"
    private static let defaultBackendURL = "https://smartsaver-api-tpsif4bbjq-el.a.run.app"

    #if canImport(SharedCore)
    private let bridgeBox: SendableBridgeBox
    #endif

    private var cachedContextsJsonByPin: [String: String] = [:]
    private var cachedHandlesByOfferKey: [String: [String: Any]] = [:]

    var backendBaseURL: String {
        didSet {
            UserDefaults.standard.set(backendBaseURL, forKey: Self.backendURLDefaultsKey)
            #if canImport(SharedCore)
            bridgeBox.updateBackendBaseUrl(backendBaseURL)
            #endif
        }
    }

    var isSharedCoreLinked: Bool {
        #if canImport(SharedCore)
        return true
        #else
        return false
        #endif
    }

    init() {
        let saved = UserDefaults.standard.string(forKey: Self.backendURLDefaultsKey)?
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let initialURL = (saved?.isEmpty == false) ? saved! : Self.defaultBackendURL
        self.backendBaseURL = initialURL
        #if canImport(SharedCore)
        self.bridgeBox = SendableBridgeBox(
            IosSharedCoreBridge(
                initialBackendBaseUrl: initialURL,
                databaseName: "smartsaver.db"
            )
        )
        #endif
    }

    func updateBackendBaseURL(_ raw: String) {
        let normalized = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard normalized.hasPrefix("http://") || normalized.hasPrefix("https://") else { return }
        backendBaseURL = normalized
    }

    func refreshRemoteConfigs() async -> LiveConfigSyncOutcome? {
        #if canImport(SharedCore)
        do {
            let syncJson = try await bridgeBox.refreshRemoteConfigsJson()
            let configsJson = bridgeBox.currentConfigsJson()
            let syncDTO = try JSONDecoder().decode(KmpRemoteConfigSyncDTO.self, from: Data(syncJson.utf8))
            let decodedConfigs = (try? JSONDecoder().decode([LocalProviderConfig].self, from: Data(configsJson.utf8))) ?? []
            return LiveConfigSyncOutcome(
                backendOnline: syncDTO.backendOnline,
                dbStatus: syncDTO.dbStatus,
                fetchedCount: syncDTO.fetchedCount,
                configs: decodedConfigs
            )
        } catch {
            return nil
        }
        #else
        return nil
        #endif
    }

    func refreshServiceability(pin: LocalityPin) async {
        #if canImport(SharedCore)
        guard let pinJson = encodePinJson(pin) else { return }
        let platforms = StoreID.allCases.map(\.rawValue)
        if let contextsJson = try? await bridgeBox.checkServiceabilityJson(pinJson: pinJson, platformIds: platforms) {
            cachedContextsJsonByPin[pin.pincode] = contextsJson
        }
        #endif
    }

    func searchLive(query: String, pin: LocalityPin) async -> LiveSearchOutcome {
        #if canImport(SharedCore)
        guard let pinJson = encodePinJson(pin) else {
            return LiveSearchOutcome(clusters: [], storeErrors: [:], matchFreshness: .offlineFallback, usedSharedCore: false)
        }
        let platforms = StoreID.allCases.map(\.rawValue)
        if cachedContextsJsonByPin[pin.pincode] == nil {
            if let fetched = try? await bridgeBox.checkServiceabilityJson(pinJson: pinJson, platformIds: platforms) {
                cachedContextsJsonByPin[pin.pincode] = fetched
            }
        }
        let contextsJson = cachedContextsJsonByPin[pin.pincode] ?? fallbackContextsJson(pin: pin)
        do {
            let rawJson = try await bridgeBox.searchLiveJson(
                query: query,
                pinJson: pinJson,
                contextsJson: contextsJson,
                sessionGenerationsJson: "{}",
                platformIds: platforms
            )
            let state = try JSONDecoder().decode(KmpUnifiedSearchStateDTO.self, from: Data(rawJson.utf8))
            cacheRawCartHandles(from: rawJson)
            let freshness: MatchFreshness = switch state.matchFreshness.uppercased() {
            case "CANONICAL": .canonical
            case "PROVISIONAL": .provisional
            default: .offlineFallback
            }

            let clusters: [ProductCluster] = state.clusters.enumerated().compactMap { idx, card in
                let offers: [StoreOffer] = card.offers.compactMap { unified in
                    let dto = unified.offer
                    guard let store = StoreID(rawValue: dto.platformId.lowercased()) else { return nil }
                    let pack = parsePackSummary(dto.packText ?? card.packSummary)
                    let mType: MatchType = unified.matchType.lowercased() == "pack_variance" ? .packVariance : .exact
                    return StoreOffer(
                        id: "\(store.rawValue)-\(dto.catalogId)",
                        store: store,
                        catalogID: dto.catalogId,
                        rawTitle: dto.title,
                        rawPackText: dto.packText ?? card.packSummary,
                        brand: dto.brand ?? "",
                        pricePaise: Int(dto.pricePaise),
                        mrpPaise: Int(dto.mrpPaise),
                        unitValue: pack.value,
                        unitKind: pack.kind,
                        inStock: dto.inStock,
                        matchType: mType,
                        etaMinutes: pin.eta(for: store, baseMinutes: 12)
                    )
                }.sorted { $0.pricePaise < $1.pricePaise }

                guard !offers.isEmpty else { return nil }
                let first = offers[0]
                return ProductCluster(
                    id: card.canonicalSkuId ?? "live-\(first.store.rawValue)-\(first.catalogID)-\(idx)",
                    displayTitle: card.displayTitle,
                    brand: first.brand,
                    packSummary: card.packSummary.isEmpty ? first.rawPackText : card.packSummary,
                    category: "Live",
                    unitValue: first.unitValue,
                    unitKind: first.unitKind,
                    offers: offers,
                    matchFreshness: freshness
                )
            }

            var errors: [StoreID: String] = [:]
            state.storeErrors?.forEach { key, message in
                if let store = StoreID(rawValue: key.lowercased()) {
                    errors[store] = message
                }
            }

            return LiveSearchOutcome(
                clusters: clusters,
                storeErrors: errors,
                matchFreshness: freshness,
                usedSharedCore: true
            )
        } catch {
            return LiveSearchOutcome(
                clusters: [],
                storeErrors: [.blinkit: error.localizedDescription],
                matchFreshness: .offlineFallback,
                usedSharedCore: true
            )
        }
        #else
        return LiveSearchOutcome(clusters: [], storeErrors: [:], matchFreshness: .offlineFallback, usedSharedCore: false)
        #endif
    }

    func syncCheckoutHandoff(
        store: StoreID,
        quote: StoreQuote,
        pin: LocalityPin,
        mode: String = "webview"
    ) async -> LiveCheckoutHandoff? {
        #if canImport(SharedCore)
        guard let pinJson = encodePinJson(pin) else { return nil }
        let itemsPayload: [[String: Any]] = quote.matchedItems.map { item in
            let handle = cachedHandlesByOfferKey["\(store.rawValue):\(item.offer.catalogID)"]
                ?? [
                    "type": "simple",
                    "product_id": item.offer.catalogID
                ]
            return [
                "catalogId": item.offer.catalogID,
                "title": item.offer.rawTitle,
                "quantity": item.quantity,
                "unitPricePaise": Int64(item.offer.pricePaise),
                "mrpPaise": Int64(item.offer.mrpPaise),
                "cartHandle": handle
            ]
        }
        guard !itemsPayload.isEmpty,
              let itemsData = try? JSONSerialization.data(withJSONObject: itemsPayload),
              let itemsJson = String(data: itemsData, encoding: .utf8) else {
            return nil
        }

        let contextJson = extractSingleStoreContextJson(store: store, pin: pin)
        do {
            let raw = try await bridgeBox.syncAndBuildCheckoutHandoffJson(
                basketId: "ios-\(pin.pincode)",
                platformId: store.rawValue,
                itemsJson: itemsJson,
                contextJson: contextJson,
                pinJson: pinJson,
                mode: mode,
                policy: nil
            )
            let dto = try JSONDecoder().decode(KmpCheckoutHandoffDTO.self, from: Data(raw.utf8))
            return LiveCheckoutHandoff(
                status: dto.status,
                checkoutURL: dto.checkoutUrl.flatMap(URL.init(string:)),
                localStoragePreload: dto.localStoragePreload ?? [:],
                clearIndexedDBBeforeLoad: dto.clearIndexedDbBeforeLoad ?? false,
                appHandoffNote: dto.appHandoffNote,
                errorMessage: dto.errorMessage
            )
        } catch {
            return nil
        }
        #else
        return nil
        #endif
    }

    func signOut(store: StoreID, allowedOrigins: [String]) async {
        #if canImport(SharedCore)
        try? await bridgeBox.signOutStore(platformId: store.rawValue)
        #endif
        let cookieStore = WKWebsiteDataStore.default().httpCookieStore
        let hosts = Set(allowedOrigins.compactMap { URL(string: $0)?.host?.lowercased() })
        let allCookies = await cookieStore.allCookies()
        for cookie in allCookies {
            let domain = cookie.domain.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: "."))
            if hosts.contains(where: { $0 == domain || $0.hasSuffix(".\(domain)") }) {
                await cookieStore.deleteCookie(cookie)
            }
        }
    }

    private func encodePinJson(_ pin: LocalityPin) -> String? {
        let payload = KmpDeliveryPinPayload(
            addressId: "pin-\(pin.pincode)",
            label: pin.label,
            lat: pin.lat,
            lng: pin.lng,
            pincode: pin.pincode,
            formattedAddress: "\(pin.area), \(pin.city) \(pin.pincode)",
            city: pin.city
        )
        guard let data = try? JSONEncoder().encode(payload) else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private func fallbackContextsJson(pin: LocalityPin) -> String {
        let entries = StoreID.allCases.map { store in
            """
            "\(store.rawValue)":{"platformId":"\(store.rawValue)","addressId":"pin-\(pin.pincode)","isServiceable":true}
            """
        }
        return "{\(entries.joined(separator: ","))}"
    }

    private func extractSingleStoreContextJson(store: StoreID, pin: LocalityPin) -> String {
        if let allJson = cachedContextsJsonByPin[pin.pincode],
           let data = allJson.data(using: .utf8),
           let dict = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
           let entry = dict[store.rawValue],
           let entryData = try? JSONSerialization.data(withJSONObject: entry),
           let entryStr = String(data: entryData, encoding: .utf8) {
            return entryStr
        }
        return """
        {"platformId":"\(store.rawValue)","addressId":"pin-\(pin.pincode)","isServiceable":true}
        """
    }

    private func cacheRawCartHandles(from rawSearchJson: String) {
        guard let data = rawSearchJson.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let clusters = root["clusters"] as? [[String: Any]] else {
            return
        }
        for cluster in clusters {
            guard let offers = cluster["offers"] as? [[String: Any]] else { continue }
            for entry in offers {
                guard let offer = entry["offer"] as? [String: Any],
                      let platformId = offer["platformId"] as? String,
                      let catalogId = offer["catalogId"] as? String,
                      let handle = offer["cartHandle"] as? [String: Any] else {
                    continue
                }
                cachedHandlesByOfferKey["\(platformId.lowercased()):\(catalogId)"] = handle
            }
        }
    }

    private func parsePackSummary(_ raw: String) -> (value: Double, kind: UnitKind) {
        let lower = raw.lowercased()
        let pattern = #"(\d+(?:\.\d+)?)\s*(kg|g|gm|gms|ml|l|ltr|pc|pcs|pack|units?)"#
        guard let regex = try? NSRegularExpression(pattern: pattern),
              let match = regex.firstMatch(in: lower, range: NSRange(lower.startIndex..., in: lower)),
              let numRange = Range(match.range(at: 1), in: lower),
              let unitRange = Range(match.range(at: 2), in: lower),
              let number = Double(lower[numRange]) else {
            return (1, .piece)
        }
        switch String(lower[unitRange]) {
        case "kg": return (number * 1000, .gram)
        case "g", "gm", "gms": return (number, .gram)
        case "l", "ltr": return (number * 1000, .milliliter)
        case "ml": return (number, .milliliter)
        default: return (number, .piece)
        }
    }
}
