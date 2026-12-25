import Foundation

enum SearchClusterEngine {
    static func normalizeTokens(_ text: String) -> [String] {
        let lower = text.lowercased()
            .replacingOccurrences(of: #"(\d+)\s*(ml|g|kg|l|pc|pcs)"#, with: "$1$2", options: .regularExpression)
            .replacingOccurrences(of: #"(\d+)pcs\b"#, with: "$1pc", options: .regularExpression)
            .replacingOccurrences(of: #"[^\p{L}\p{N}\s]"#, with: " ", options: .regularExpression)
        return lower
            .split(whereSeparator: { $0.isWhitespace })
            .map(String.init)
            .filter { !$0.isEmpty }
    }

    static func isPackVarianceAllowed(
        baseValue: Double,
        baseUnit: UnitKind,
        candidateValue: Double,
        candidateUnit: UnitKind,
        isEdibleOil: Bool = false
    ) -> Bool {
        guard baseValue > 0, candidateValue > 0 else { return false }

        if isEdibleOil && baseUnit != candidateUnit {
            let pair = Set([(baseUnit, baseValue), (candidateUnit, candidateValue)].map { "\($0.0.rawValue):\(Int($0.1.rounded()))" })
            if pair == Set(["ml:1000", "g:910"]) {
                return true
            }
        }

        guard baseUnit == candidateUnit else { return false }
        let ratio = candidateValue / baseValue
        return ratio >= 0.90 && ratio <= 1.10
    }

    static func matchingSeedProducts(for query: String) -> [CatalogData.SeedProduct] {
        let tokens = normalizeTokens(query)
        guard !tokens.isEmpty else {
            return CatalogData.catalog
        }

        let scored: [(product: CatalogData.SeedProduct, score: Int)] = CatalogData.catalog.compactMap { product in
            let haystackTokens = Set(
                normalizeTokens(product.displayTitle + " " + product.brand + " " + product.packSummary + " " + product.category + " " + product.keywords.joined(separator: " "))
            )
            let haystackString = (product.displayTitle + " " + product.keywords.joined(separator: " ")).lowercased()

            var hits = 0
            for token in tokens {
                if haystackTokens.contains(token) || haystackString.contains(token) {
                    hits += 1
                }
            }
            guard hits > 0 else { return nil }
            let exactAll = hits == tokens.count ? 10 : 0
            return (product, hits + exactAll)
        }

        return scored
            .sorted { lhs, rhs in
                if lhs.score != rhs.score { return lhs.score > rhs.score }
                return lhs.product.displayTitle < rhs.product.displayTitle
            }
            .map(\.product)
    }

    static func offlineClusters(for query: String, pin: LocalityPin) -> [ProductCluster] {
        matchingSeedProducts(for: query).map { seed in
            let adjustedOffers = seed.offers.map { offer in
                StoreOffer(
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
                    etaMinutes: pin.eta(for: offer.store, baseMinutes: offer.etaMinutes)
                )
            }
            return ProductCluster(
                id: seed.id,
                displayTitle: seed.displayTitle,
                brand: seed.brand,
                packSummary: seed.packSummary,
                category: seed.category,
                unitValue: seed.unitValue,
                unitKind: seed.unitKind,
                offers: adjustedOffers,
                matchFreshness: .offlineFallback
            )
        }
    }
}
