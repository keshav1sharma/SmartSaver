import SwiftUI

struct ProductClusterCard: View {
    let cluster: ProductCluster
    let quantity: Int
    let onIncrement: () -> Void
    let onDecrement: () -> Void

    private let offerGridColumns = [
        GridItem(.flexible(), spacing: 8),
        GridItem(.flexible(), spacing: 8)
    ]

    private var sortedOffers: [StoreOffer] {
        cluster.offers.sorted { lhs, rhs in
            if lhs.inStock != rhs.inStock { return lhs.inStock }
            return lhs.pricePaise < rhs.pricePaise
        }
    }

    private var fastestInStockID: String? {
        cluster.offers.filter(\.inStock).min(by: { $0.etaMinutes < $1.etaMinutes })?.id
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .top, spacing: 12) {
                // Soft botanical monogram thumbnail podium
                ZStack {
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .fill(
                            LinearGradient(
                                colors: [AppTheme.emeraldSoft, AppTheme.nestedSurface],
                                startPoint: .top,
                                endPoint: .bottom
                            )
                        )
                        .frame(width: 56, height: 56)
                        .overlay(
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .strokeBorder(AppTheme.subtleBorder, lineWidth: 1)
                        )
                    Text(String(cluster.brand.prefix(2)).uppercased())
                        .font(.headline.weight(.bold))
                        .foregroundStyle(AppTheme.emerald)
                }

                VStack(alignment: .leading, spacing: 4) {
                    Text(cluster.displayTitle)
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(AppTheme.slate)
                        .lineLimit(2)

                    HStack(spacing: 6) {
                        Text(cluster.packSummary)
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                        if let best = cluster.bestOffer {
                            Text("·")
                                .foregroundStyle(.secondary)
                            Text(Currency.unitPriceLabel(pricePaise: best.pricePaise, unitValue: best.unitValue, unitKind: best.unitKind))
                                .font(.caption2.weight(.semibold))
                                .foregroundStyle(AppTheme.emerald)
                        }
                    }
                    .lineLimit(1)

                    HStack(spacing: 6) {
                        if cluster.maxSavingsPaise > 0 {
                            PillTag(text: "Save \(Currency.formatPaiseCompact(cluster.maxSavingsPaise))")
                        }
                        if cluster.hasPackVariance {
                            PillTag(
                                text: "Pack variance",
                                icon: "arrow.left.arrow.right",
                                foreground: AppTheme.amber,
                                background: AppTheme.amberSoft
                            )
                        }
                    }
                }

                Spacer(minLength: 4)

                VStack(alignment: .trailing, spacing: 6) {
                    if let best = cluster.bestOffer {
                        VStack(alignment: .trailing, spacing: 0) {
                            Text(Currency.formatPaiseCompact(best.pricePaise))
                                .font(.headline.weight(.bold))
                                .monospacedDigit()
                                .foregroundStyle(AppTheme.slate)
                            if best.mrpPaise > best.pricePaise {
                                Text(Currency.formatPaiseCompact(best.mrpPaise))
                                    .font(.caption2)
                                    .strikethrough()
                                    .monospacedDigit()
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }
                    QuantityStepper(quantity: quantity, onIncrement: onIncrement, onDecrement: onDecrement)
                }
            }

            Divider()
                .overlay(AppTheme.subtleBorder)

            // 2-column compact store comparison matrix with adaptive logo-first provider badges
            LazyVGrid(columns: offerGridColumns, spacing: 8) {
                ForEach(sortedOffers) { offer in
                    offerTile(
                        offer: offer,
                        isCheapest: offer.id == cluster.bestOffer?.id && offer.inStock,
                        isFastest: offer.id == fastestInStockID && offer.id != cluster.bestOffer?.id
                    )
                }
            }
        }
        .padding(14)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .strokeBorder(AppTheme.subtleBorder, lineWidth: 1)
        )
    }

    private func offerTile(offer: StoreOffer, isCheapest: Bool, isFastest: Bool) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            HStack(spacing: 4) {
                // Adaptive: shows logo + name when wide enough, or crisp logo directly when tight
                StoreBadge(
                    store: offer.store,
                    mode: .adaptive,
                    logoSize: 18,
                    showContainer: false
                )
                Spacer(minLength: 2)
                Text("\(offer.etaMinutes)m")
                    .font(.caption2.weight(.semibold))
                    .monospacedDigit()
                    .foregroundStyle(.secondary)
                    .fixedSize()
            }

            HStack(spacing: 4) {
                if offer.inStock {
                    Text(Currency.formatPaiseCompact(offer.pricePaise))
                        .font(.subheadline.weight(.bold))
                        .monospacedDigit()
                        .foregroundStyle(isCheapest ? AppTheme.savingsText : AppTheme.slate)
                    if offer.mrpPaise > offer.pricePaise {
                        Text(Currency.formatPaiseCompact(offer.mrpPaise))
                            .font(.caption2)
                            .strikethrough()
                            .monospacedDigit()
                            .foregroundStyle(.secondary)
                    }
                    Spacer(minLength: 2)
                    if isCheapest {
                        Text("BEST")
                            .font(.system(size: 9, weight: .heavy))
                            .foregroundStyle(.white)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(AppTheme.emeraldStrong, in: Capsule())
                    } else if isFastest {
                        Text("FAST")
                            .font(.system(size: 9, weight: .bold))
                            .foregroundStyle(AppTheme.amber)
                            .padding(.horizontal, 5)
                            .padding(.vertical, 2)
                            .background(AppTheme.amberSoft, in: Capsule())
                    }
                } else {
                    Text("Out of stock")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(AppTheme.danger)
                }
            }

            if offer.matchType == .packVariance {
                Text(offer.rawPackText)
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(AppTheme.amber)
                    .lineLimit(1)
            }
        }
        .padding(.horizontal, 9)
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            isCheapest ? AppTheme.emeraldSoft : AppTheme.nestedSurface,
            in: RoundedRectangle(cornerRadius: 13, style: .continuous)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 13, style: .continuous)
                .strokeBorder(isCheapest ? AppTheme.emerald : AppTheme.subtleBorder, lineWidth: isCheapest ? 1.2 : 1)
        )
    }
}
