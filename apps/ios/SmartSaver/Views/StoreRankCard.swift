import SwiftUI

struct StoreRankCard: View {
    let quote: StoreQuote
    var rank: Int = 2
    var deltaFromBestPaise: Int = 0
    var barRatio: Double = 0.6
    let isWinner: Bool
    let isExpanded: Bool
    let onToggleExpand: () -> Void
    let onCheckout: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Text("#\(rank)")
                    .font(.caption2.weight(.bold))
                    .monospacedDigit()
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, 7)
                    .padding(.vertical, 4)
                    .background(AppTheme.nestedSurface, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                    .overlay(RoundedRectangle(cornerRadius: 8, style: .continuous).strokeBorder(AppTheme.subtleBorder, lineWidth: 1))

                StoreBadge(store: quote.store, mode: .adaptive, logoSize: 22, showContainer: false)

                Text("\(quote.etaMinutes)m")
                    .font(.caption2.weight(.semibold))
                    .monospacedDigit()
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, 7)
                    .padding(.vertical, 3)
                    .background(AppTheme.nestedSurface, in: Capsule())

                Spacer(minLength: 4)

                HStack(spacing: 6) {
                    Text(Currency.formatPaise(quote.breakdown.netPayablePaise))
                        .font(.subheadline.weight(.bold))
                        .monospacedDigit()
                        .foregroundStyle(isWinner ? AppTheme.emerald : AppTheme.slate)
                    if deltaFromBestPaise > 0 {
                        Text("+\(Currency.formatPaiseCompact(deltaFromBestPaise))")
                            .font(.caption2.weight(.bold))
                            .monospacedDigit()
                            .foregroundStyle(AppTheme.savingsText)
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2)
                            .background(AppTheme.emeraldSoft, in: Capsule())
                    }
                }
                .fixedSize()
            }

            // Comparative price bar meter
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule()
                        .fill(AppTheme.nestedSurface)
                    Capsule()
                        .fill(AppTheme.emerald.opacity(0.65))
                        .frame(width: max(24, geo.size.width * barRatio))
                }
            }
            .frame(height: 5)

            HStack {
                Button(action: onToggleExpand) {
                    HStack(spacing: 5) {
                        PillTag(
                            text: quote.freshness == .liveCartBill ? "Live Bill" : "Estimated",
                            icon: quote.freshness == .liveCartBill ? "checkmark.seal.fill" : "clock",
                            foreground: quote.freshness == .liveCartBill ? AppTheme.savingsText : AppTheme.amber,
                            background: quote.freshness == .liveCartBill ? AppTheme.emeraldSoft : AppTheme.amberSoft
                        )
                        Text(isExpanded ? "Hide fees" : "Fees")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(.secondary)
                        Image(systemName: isExpanded ? "chevron.up" : "chevron.down")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(.secondary)
                    }
                }
                .buttonStyle(.plain)

                Spacer()

                Button(action: onCheckout) {
                    Text("Checkout")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(AppTheme.slate)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(AppTheme.nestedSurface, in: Capsule())
                        .overlay(Capsule().strokeBorder(AppTheme.subtleBorder, lineWidth: 1))
                }
                .buttonStyle(BouncyButtonStyle())
            }

            if quote.missingCount > 0 {
                Text("\(quote.missingCount) item\(quote.missingCount == 1 ? "" : "s") out of stock")
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(AppTheme.danger)
            }

            if isExpanded {
                VStack(spacing: 6) {
                    Divider().overlay(AppTheme.subtleBorder)
                    feeRow("Items subtotal", quote.breakdown.itemsSubtotalPaise)
                    feeRow("Delivery fee", quote.breakdown.deliveryFeePaise, freeWhenZero: true)
                    feeRow("Handling fee", quote.breakdown.handlingFeePaise)
                    if quote.breakdown.smallCartFeePaise > 0 {
                        feeRow("Small-cart fee", quote.breakdown.smallCartFeePaise)
                    }
                    if quote.breakdown.walletDiscountPaise > 0 {
                        feeRow("Wallet credit", -quote.breakdown.walletDiscountPaise, isCredit: true)
                    }
                }
                .padding(10)
                .background(AppTheme.nestedSurface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            }
        }
        .padding(14)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .strokeBorder(isWinner ? AppTheme.emerald : AppTheme.subtleBorder, lineWidth: isWinner ? 1.5 : 1)
        )
    }

    private func feeRow(_ label: String, _ paise: Int, freeWhenZero: Bool = false, isCredit: Bool = false) -> some View {
        HStack {
            Text(label)
                .font(.caption)
                .foregroundStyle(.secondary)
            Spacer()
            if freeWhenZero && paise == 0 {
                Text("FREE")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(AppTheme.savingsText)
            } else {
                Text(Currency.formatPaise(paise))
                    .font(.caption.weight(.medium))
                    .monospacedDigit()
                    .foregroundStyle(isCredit ? AppTheme.savingsText : AppTheme.slate)
            }
        }
    }
}
