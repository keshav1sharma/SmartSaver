import Foundation

struct HealthResponse: Decodable {
    let status: String
    let db: String
}

struct ConfigsListResponse: Decodable {
    let configs: [LocalProviderConfig]
    let pollIntervalSec: Int

    enum CodingKeys: String, CodingKey {
        case configs
        case pollIntervalSec = "poll_interval_sec"
    }
}

struct RawPlatformItemPayload: Encodable {
    let catalogID: String
    let rawTitle: String
    let rawPackText: String
    let brand: String?

    enum CodingKeys: String, CodingKey {
        case catalogID = "catalog_id"
        case rawTitle = "raw_title"
        case rawPackText = "raw_pack_text"
        case brand
    }
}

struct MatchClusterRequestPayload: Encodable {
    let query: String
    let resultsByPlatform: [String: [RawPlatformItemPayload]]

    enum CodingKeys: String, CodingKey {
        case query
        case resultsByPlatform = "results_by_platform"
    }
}

struct ClusterOfferDTO: Decodable {
    let platformID: String
    let catalogID: String
    let matchType: String

    enum CodingKeys: String, CodingKey {
        case platformID = "platform_id"
        case catalogID = "catalog_id"
        case matchType = "match_type"
    }
}

struct MatchClusterDTO: Decodable {
    let canonicalSKUID: String?
    let displayTitle: String
    let packSummary: String
    let offers: [ClusterOfferDTO]

    enum CodingKeys: String, CodingKey {
        case canonicalSKUID = "canonical_sku_id"
        case displayTitle = "display_title"
        case packSummary = "pack_summary"
        case offers
    }
}

struct MatchClusterResponseDTO: Decodable {
    let clusters: [MatchClusterDTO]
    let matchFreshness: String

    enum CodingKeys: String, CodingKey {
        case clusters
        case matchFreshness = "match_freshness"
    }
}

actor SmartSaverAPIClient {
    private var baseURL: URL
    private let session: URLSession

    init(baseURL: URL = URL(string: "http://127.0.0.1:8000")!) {
        self.baseURL = baseURL
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 15.0
        config.timeoutIntervalForResource = 20.0
        self.session = URLSession(configuration: config)
    }

    func updateBaseURL(_ raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        if let url = URL(string: trimmed), url.scheme == "http" || url.scheme == "https" {
            baseURL = url
        }
    }

    func currentBaseURLString() -> String {
        baseURL.absoluteString
    }

    func fetchHealth() async throws -> HealthResponse {
        let primaryURL = baseURL.appendingPathComponent("health")
        let (data, response) = try await session.data(from: primaryURL)
        if let http = response as? HTTPURLResponse, http.statusCode == 200 {
            return try JSONDecoder().decode(HealthResponse.self, from: data)
        }
        let fallbackURL = baseURL.appendingPathComponent("healthz")
        let (fallbackData, fallbackResponse) = try await session.data(from: fallbackURL)
        guard let fallbackHTTP = fallbackResponse as? HTTPURLResponse, fallbackHTTP.statusCode == 200 else {
            throw URLError(.badServerResponse)
        }
        return try JSONDecoder().decode(HealthResponse.self, from: fallbackData)
    }

    func fetchConfigs() async throws -> [LocalProviderConfig] {
        let url = baseURL.appendingPathComponent("v1/configs")
        let (data, response) = try await session.data(from: url)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200 else {
            throw URLError(.badServerResponse)
        }
        return try JSONDecoder().decode(ConfigsListResponse.self, from: data).configs
    }

    func clusterProducts(query: String, pin: LocalityPin) async throws -> [ProductCluster] {
        let matched = SearchClusterEngine.matchingSeedProducts(for: query)
        guard !matched.isEmpty else { return [] }

        var resultsByPlatform: [String: [RawPlatformItemPayload]] = [:]
        var offerIndex: [String: (seed: CatalogData.SeedProduct, offer: StoreOffer)] = [:]

        for seed in matched {
            for offer in seed.offers {
                let payload = RawPlatformItemPayload(
                    catalogID: offer.catalogID,
                    rawTitle: offer.rawTitle,
                    rawPackText: offer.rawPackText,
                    brand: offer.brand
                )
                resultsByPlatform[offer.store.rawValue, default: []].append(payload)
                offerIndex["\(offer.store.rawValue):\(offer.catalogID)"] = (seed, offer)
            }
        }

        let url = baseURL.appendingPathComponent("v1/match/cluster")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(
            MatchClusterRequestPayload(query: query, resultsByPlatform: resultsByPlatform)
        )

        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200 else {
            throw URLError(.badServerResponse)
        }

        let decoded = try JSONDecoder().decode(MatchClusterResponseDTO.self, from: data)
        let freshness: MatchFreshness = decoded.matchFreshness == "canonical" ? .canonical : .provisional

        return decoded.clusters.enumerated().compactMap { idx, dto in
            var resolvedOffers: [StoreOffer] = []
            var seedMeta: CatalogData.SeedProduct?

            for offerDTO in dto.offers {
                guard let hit = offerIndex["\(offerDTO.platformID):\(offerDTO.catalogID)"] else { continue }
                if seedMeta == nil { seedMeta = hit.seed }
                let mType: MatchType = offerDTO.matchType == "pack_variance" ? .packVariance : .exact
                let o = hit.offer
                resolvedOffers.append(
                    StoreOffer(
                        id: o.id,
                        store: o.store,
                        catalogID: o.catalogID,
                        rawTitle: o.rawTitle,
                        rawPackText: o.rawPackText,
                        brand: o.brand,
                        pricePaise: o.pricePaise,
                        mrpPaise: o.mrpPaise,
                        unitValue: o.unitValue,
                        unitKind: o.unitKind,
                        inStock: o.inStock,
                        matchType: mType,
                        etaMinutes: pin.eta(for: o.store, baseMinutes: o.etaMinutes)
                    )
                )
            }

            guard let meta = seedMeta, !resolvedOffers.isEmpty else { return nil }
            return ProductCluster(
                id: dto.canonicalSKUID ?? "\(meta.id)-\(idx)",
                displayTitle: dto.displayTitle.isEmpty ? meta.displayTitle : dto.displayTitle,
                brand: meta.brand,
                packSummary: dto.packSummary.isEmpty ? meta.packSummary : dto.packSummary,
                category: meta.category,
                unitValue: meta.unitValue,
                unitKind: meta.unitKind,
                offers: resolvedOffers.sorted(by: { $0.pricePaise < $1.pricePaise }),
                matchFreshness: freshness
            )
        }
    }
}
