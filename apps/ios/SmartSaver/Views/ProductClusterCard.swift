import SwiftUI

struct ProductClusterCard: View {
    let cluster: ProductCluster
    let quantity: Int
    let onIncrement: () -> Void
    let onDecrement: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .top, spacing: 10) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(cluster.displayTitle)
                        .font(.headline)
                        .foregroundStyle(.primary)

                    HStack(spacing: 6) {
                        Text(cluster.brand)
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                        Text("·")
                            .foregroundStyle(.secondary)
                        Text(cluster.packSummary)
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                    }
                    .lineLimit(1)

                    if cluster.hasPackVariance {
                        PillTag(
                            text: "pack_variance ±10%",
                            icon: "arrow.left.arrow.right",
                            foreground: AppTheme.amber,
                            background: AppTheme.amberSoft
                        )
                    }
                }

                Spacer()

                if cluster.maxSavingsPaise > 0 {
                    PillTag(text: "Save \(Currency.formatPaiseCompact(cluster.maxSavingsPaise))")
                }
            }

            Divider()

            VStack(spacing: 8) {
                ForEach(cluster.offers.sorted(by: { lhs, rhs in
                    if lhs.inStock != rhs.inStock { return lhs.inStock }
                    return lhs.pricePaise < rhs.pricePaise
                })) { offer in
                    offerRow(offer: offer, isCheapest: offer.id == cluster.bestOffer?.id)
                }
            }

            HStack {
                if let best = cluster.bestOffer {
                    VStack(alignment: .leading, spacing: 1) {
                        Text("Best: \(Currency.formatPaiseCompact(best.pricePaise))")
                            .font(.subheadline.weight(.bold))
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                            .foregroundStyle(AppTheme.emerald)
                        Text(Currency.unitPriceLabel(pricePaise: best.pricePaise, unitValue: best.unitValue, unitKind: best.unitKind))
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                }

                Spacer()

                QuantityStepper(quantity: quantity, onIncrement: onIncrement, onDecrement: onDecrement)
            }
            .padding(.top, 2)
        }
        .padding(14)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private func offerRow(offer: StoreOffer, isCheapest: Bool) -> some View {
        HStack(spacing: 8) {
            StoreBadge(store: offer.store, compact: true)

            VStack(alignment: .leading, spacing: 1) {
                HStack(spacing: 4) {
                    Text(offer.store.displayName)
                        .font(.subheadline.weight(isCheapest ? .semibold : .regular))
                        .lineLimit(1)
                    if offer.matchType == .packVariance {
                        Text("(\(offer.rawPackText))")
                            .font(.caption2.weight(.medium))
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                            .foregroundStyle(AppTheme.amber)
                    }
                }
                Text("\(offer.etaMinutes) min · \(Currency.unitPriceLabel(pricePaise: offer.pricePaise, unitValue: offer.unitValue, unitKind: offer.unitKind))")
                    .font(.caption2)
                    .lineLimit(1)
                    .foregroundStyle(.secondary)
            }

            Spacer(minLength: 8)

            if offer.inStock {
                VStack(alignment: .trailing, spacing: 1) {
                    Text(Currency.formatPaiseCompact(offer.pricePaise))
                        .font(.subheadline.weight(.bold))
                        .monospacedDigit()
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .foregroundStyle(isCheapest ? AppTheme.emerald : .primary)
                    if offer.mrpPaise > offer.pricePaise {
                        Text(Currency.formatPaiseCompact(offer.mrpPaise))
                            .font(.caption2)
                            .strikethrough()
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                            .foregroundStyle(.secondary)
                    }
                }
                .fixedSize(horizontal: true, vertical: false)
            } else {
                Text("Out of stock")
                    .font(.caption.weight(.semibold))
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                    .foregroundStyle(AppTheme.danger)
            }
        }
        .padding(.vertical, 4)
        .padding(.horizontal, 8)
        .background(
            isCheapest && offer.inStock ? AppTheme.emeraldSoft.opacity(0.6) : Color.clear,
            in: RoundedRectangle(cornerRadius: 10, style: .continuous)
        )
    }
}
