import Foundation

enum FeeCalculator {
    static func calculate(
        itemsSubtotalPaise: Int,
        slabs: FeeSlabs,
        membershipActive: Bool = false,
        walletCreditPaise: Int = 0
    ) -> FeeBreakdown {
        let subtotal = max(0, itemsSubtotalPaise)
        if subtotal == 0 {
            return FeeBreakdown(
                itemsSubtotalPaise: 0,
                deliveryFeePaise: 0,
                handlingFeePaise: 0,
                smallCartFeePaise: 0,
                walletDiscountPaise: 0,
                freeDeliveryGapPaise: slabs.freeDeliveryThresholdPaise,
                freeDeliveryThresholdPaise: slabs.freeDeliveryThresholdPaise,
                belowMinOrder: false,
                minOrderPaise: slabs.minOrderPaise
            )
        }

        let qualifiesForFreeDelivery = membershipActive || subtotal >= slabs.freeDeliveryThresholdPaise
        let deliveryFee = qualifiesForFreeDelivery ? 0 : slabs.baseDeliveryFeePaise
        let smallCartFee = (!membershipActive && subtotal < slabs.smallCartThresholdPaise) ? slabs.smallCartFeePaise : 0
        let handlingFee = slabs.handlingFeePaise
        let freeDeliveryGap = membershipActive ? 0 : max(0, slabs.freeDeliveryThresholdPaise - subtotal)
        let grossTotal = subtotal + deliveryFee + handlingFee + smallCartFee
        let appliedWallet = min(max(0, walletCreditPaise), grossTotal)

        return FeeBreakdown(
            itemsSubtotalPaise: subtotal,
            deliveryFeePaise: deliveryFee,
            handlingFeePaise: handlingFee,
            smallCartFeePaise: smallCartFee,
            walletDiscountPaise: appliedWallet,
            freeDeliveryGapPaise: freeDeliveryGap,
            freeDeliveryThresholdPaise: slabs.freeDeliveryThresholdPaise,
            belowMinOrder: subtotal < slabs.minOrderPaise,
            minOrderPaise: slabs.minOrderPaise
        )
    }

    static func quoteStores(
        basket: [BasketItem],
        configs: [StoreID: LocalProviderConfig],
        accounts: [StoreID: StoreAccountState],
        pin: LocalityPin
    ) -> [StoreQuote] {
        guard !basket.isEmpty else { return [] }

        let quotes: [StoreQuote] = StoreID.allCases.map { store in
            let config = configs[store] ?? ProviderConfigData.config(for: store)
            let account = accounts[store] ?? StoreAccountState(store: store)
            var matched: [(cluster: ProductCluster, offer: StoreOffer, quantity: Int)] = []
            var missingTitles: [String] = []
            var subtotalPaise = 0
            var maxBaseETA = 10

            for item in basket {
                if let offer = item.cluster.offers.first(where: { $0.store == store && $0.inStock }) {
                    matched.append((item.cluster, offer, item.quantity))
                    subtotalPaise += offer.pricePaise * item.quantity
                    maxBaseETA = max(maxBaseETA, offer.etaMinutes)
                } else {
                    missingTitles.append(item.cluster.displayTitle)
                }
            }

            let breakdown = calculate(
                itemsSubtotalPaise: subtotalPaise,
                slabs: config.feeSlabs,
                membershipActive: account.membershipActive,
                walletCreditPaise: account.walletCreditPaise
            )

            return StoreQuote(
                store: store,
                freshness: store.supportsLiveBill ? .liveCartBill : .liveItemsEst,
                availableCount: matched.count,
                missingCount: missingTitles.count,
                missingTitles: missingTitles,
                etaMinutes: pin.eta(for: store, baseMinutes: maxBaseETA),
                breakdown: breakdown,
                matchedItems: matched
            )
        }

        return quotes.sorted { lhs, rhs in
            if lhs.missingCount != rhs.missingCount {
                return lhs.missingCount < rhs.missingCount
            }
            if lhs.breakdown.netPayablePaise != rhs.breakdown.netPayablePaise {
                return lhs.breakdown.netPayablePaise < rhs.breakdown.netPayablePaise
            }
            return lhs.etaMinutes < rhs.etaMinutes
        }
    }
}
