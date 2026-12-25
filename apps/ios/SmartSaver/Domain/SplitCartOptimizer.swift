import Foundation

enum SplitCartOptimizer {
    static let minimumSavingsPaise = 1000

    static func optimize(
        basket: [BasketItem],
        rankedQuotes: [StoreQuote],
        configs: [StoreID: LocalProviderConfig],
        accounts: [StoreID: StoreAccountState],
        pin: LocalityPin
    ) -> SplitCartPlan? {
        guard basket.count >= 2, let bestSingle = rankedQuotes.first else {
            return nil
        }

        let stores = StoreID.allCases
        var bestPlan: SplitCartPlan?

        for i in 0..<stores.count {
            for j in (i + 1)..<stores.count {
                let storeA = stores[i]
                let storeB = stores[j]

                var itemsA: [(title: String, subtotalPaise: Int, baseETA: Int)] = []
                var itemsB: [(title: String, subtotalPaise: Int, baseETA: Int)] = []
                var missingCount = 0

                for item in basket {
                    let offerA = item.cluster.offers.first(where: { $0.store == storeA && $0.inStock })
                    let offerB = item.cluster.offers.first(where: { $0.store == storeB && $0.inStock })

                    switch (offerA, offerB) {
                    case let (a?, b?):
                        if a.pricePaise <= b.pricePaise {
                            itemsA.append((item.cluster.displayTitle, a.pricePaise * item.quantity, a.etaMinutes))
                        } else {
                            itemsB.append((item.cluster.displayTitle, b.pricePaise * item.quantity, b.etaMinutes))
                        }
                    case let (a?, nil):
                        itemsA.append((item.cluster.displayTitle, a.pricePaise * item.quantity, a.etaMinutes))
                    case let (nil, b?):
                        itemsB.append((item.cluster.displayTitle, b.pricePaise * item.quantity, b.etaMinutes))
                    case (nil, nil):
                        missingCount += 1
                    }
                }

                if itemsA.isEmpty || itemsB.isEmpty { continue }
                if missingCount > bestSingle.missingCount { continue }

                let configA = configs[storeA] ?? ProviderConfigData.config(for: storeA)
                let configB = configs[storeB] ?? ProviderConfigData.config(for: storeB)
                let accountA = accounts[storeA] ?? StoreAccountState(store: storeA)
                let accountB = accounts[storeB] ?? StoreAccountState(store: storeB)

                let breakdownA = FeeCalculator.calculate(
                    itemsSubtotalPaise: itemsA.reduce(0) { $0 + $1.subtotalPaise },
                    slabs: configA.feeSlabs,
                    membershipActive: accountA.membershipActive,
                    walletCreditPaise: accountA.walletCreditPaise
                )
                let breakdownB = FeeCalculator.calculate(
                    itemsSubtotalPaise: itemsB.reduce(0) { $0 + $1.subtotalPaise },
                    slabs: configB.feeSlabs,
                    membershipActive: accountB.membershipActive,
                    walletCreditPaise: accountB.walletCreditPaise
                )

                let splitTotal = breakdownA.netPayablePaise + breakdownB.netPayablePaise
                let savings = bestSingle.breakdown.netPayablePaise - splitTotal

                guard savings >= minimumSavingsPaise else { continue }

                if bestPlan == nil || savings > bestPlan!.netSavingsPaise {
                    let legA = SplitCartLeg(
                        store: storeA,
                        itemCount: itemsA.count,
                        itemTitles: itemsA.map(\.title),
                        breakdown: breakdownA,
                        etaMinutes: pin.eta(for: storeA, baseMinutes: itemsA.map(\.baseETA).max() ?? 10)
                    )
                    let legB = SplitCartLeg(
                        store: storeB,
                        itemCount: itemsB.count,
                        itemTitles: itemsB.map(\.title),
                        breakdown: breakdownB,
                        etaMinutes: pin.eta(for: storeB, baseMinutes: itemsB.map(\.baseETA).max() ?? 10)
                    )
                    let ordered = legA.breakdown.itemsSubtotalPaise >= legB.breakdown.itemsSubtotalPaise ? (legA, legB) : (legB, legA)
                    bestPlan = SplitCartPlan(
                        primaryLeg: ordered.0,
                        secondaryLeg: ordered.1,
                        bestSingleStore: bestSingle.store,
                        singleStoreTotalPaise: bestSingle.breakdown.netPayablePaise,
                        splitTotalPaise: splitTotal,
                        netSavingsPaise: savings
                    )
                }
            }
        }

        return bestPlan
    }
}
