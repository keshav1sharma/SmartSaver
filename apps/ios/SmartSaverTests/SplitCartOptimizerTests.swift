import XCTest
@testable import SmartSaver

final class SplitCartOptimizerTests: XCTestCase {
    private let pin = ProviderConfigData.localities[0]
    private let configs = ProviderConfigData.bundledConfigs
    private let accounts = Dictionary(
        uniqueKeysWithValues: StoreID.allCases.map { ($0, StoreAccountState(store: $0)) }
    )

    private func makeCluster(id: String, prices: [StoreID: Int], inStock: Set<StoreID> = Set(StoreID.allCases)) -> ProductCluster {
        let offers = StoreID.allCases.map { store in
            StoreOffer(
                id: "\(id)-\(store.rawValue)",
                store: store,
                catalogID: "\(store.rawValue)_\(id)",
                rawTitle: id,
                rawPackText: "1 kg",
                brand: "Brand",
                pricePaise: prices[store] ?? 25000,
                mrpPaise: 35000,
                unitValue: 1000,
                unitKind: .gram,
                inStock: inStock.contains(store),
                matchType: .exact,
                etaMinutes: 10
            )
        }
        return ProductCluster(
            id: id,
            displayTitle: id,
            brand: "Brand",
            packSummary: "1 kg",
            category: "Staples",
            unitValue: 1000,
            unitKind: .gram,
            offers: offers,
            matchFreshness: .canonical
        )
    }

    func testFindsSplitWhenNetSavingsAtLeastTenRupees() {
        let itemA = makeCluster(id: "item-a", prices: [.blinkit: 22000, .zepto: 29000, .instamart: 29000, .bbnow: 29000])
        let itemB = makeCluster(id: "item-b", prices: [.blinkit: 29000, .zepto: 22000, .instamart: 29000, .bbnow: 29000])
        let basket = [BasketItem(cluster: itemA, quantity: 1), BasketItem(cluster: itemB, quantity: 1)]

        let ranked = FeeCalculator.quoteStores(basket: basket, configs: configs, accounts: accounts, pin: pin)
        let plan = SplitCartOptimizer.optimize(basket: basket, rankedQuotes: ranked, configs: configs, accounts: accounts, pin: pin)

        XCTAssertNotNil(plan)
        XCTAssertGreaterThanOrEqual(plan?.netSavingsPaise ?? 0, 1000)
    }

    func testSuppressesSplitWhenSavingsBelowTenRupees() {
        let itemA = makeCluster(id: "item-a", prices: [.blinkit: 22000, .zepto: 22500, .instamart: 22800, .bbnow: 23000])
        let itemB = makeCluster(id: "item-b", prices: [.blinkit: 22500, .zepto: 22000, .instamart: 22800, .bbnow: 23000])
        let basket = [BasketItem(cluster: itemA, quantity: 1), BasketItem(cluster: itemB, quantity: 1)]

        let ranked = FeeCalculator.quoteStores(basket: basket, configs: configs, accounts: accounts, pin: pin)
        let plan = SplitCartOptimizer.optimize(basket: basket, rankedQuotes: ranked, configs: configs, accounts: accounts, pin: pin)

        XCTAssertNil(plan)
    }

    func testSuppressesSplitWhenSingleItemBasket() {
        let itemA = makeCluster(id: "item-a", prices: [.blinkit: 20000, .zepto: 25000, .instamart: 25000, .bbnow: 25000])
        let basket = [BasketItem(cluster: itemA, quantity: 1)]
        let ranked = FeeCalculator.quoteStores(basket: basket, configs: configs, accounts: accounts, pin: pin)
        let plan = SplitCartOptimizer.optimize(basket: basket, rankedQuotes: ranked, configs: configs, accounts: accounts, pin: pin)
        XCTAssertNil(plan)
    }
}
