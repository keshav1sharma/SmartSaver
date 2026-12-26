import SwiftUI

struct StoreRankCard: View {
    let quote: StoreQuote
    let isWinner: Bool
    let isExpanded: Bool
    let onToggleExpand: () -> Void
    let onCheckout: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                StoreBadge(store: quote.store)

                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        Text("\(quote.etaMinutes) min")
                            .font(.caption.weight(.semibold))
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                            .foregroundStyle(.secondary)

                        PillTag(
                            text: quote.freshness == .liveCartBill ? "Live Bill" : "Estimated",
                            icon: quote.freshness == .liveCartBill ? "checkmark.seal.fill" : "clock",
                            foreground: quote.freshness == .liveCartBill ? AppTheme.emerald : AppTheme.amber,
                            background: quote.freshness == .liveCartBill ? AppTheme.emeraldSoft : AppTheme.amberSoft
                        )
                    }

                    if quote.missingCount > 0 {
                        Text("\(quote.missingCount) item\(quote.missingCount == 1 ? "" : "s") out of stock")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(AppTheme.danger)
                    } else if isWinner {
                        Text("Best single-store total")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(AppTheme.emerald)
                    }
                }

                Spacer(minLength: 8)

                VStack(alignment: .trailing, spacing: 2) {
                    Text(Currency.formatPaise(quote.breakdown.netPayablePaise))
                        .font(.title3.weight(.bold))
                        .monospacedDigit()
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .foregroundStyle(isWinner ? AppTheme.emerald : .primary)
                    Button(action: onToggleExpand) {
                        HStack(spacing: 2) {
                            Text(isExpanded ? "Hide fees" : "Fee details")
                            Image(systemName: isExpanded ? "chevron.up" : "chevron.down")
                        }
                        .font(.caption2.weight(.semibold))
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .foregroundStyle(.secondary)
                    }
                    .buttonStyle(.plain)
                }
                .fixedSize(horizontal: true, vertical: false)
            }

            if quote.breakdown.freeDeliveryGapPaise > 0 && quote.breakdown.itemsSubtotalPaise > 0 {
                VStack(alignment: .leading, spacing: 4) {
                    ProgressView(value: quote.breakdown.freeDeliveryProgress)
                        .tint(AppTheme.emerald)
                    Text("Add \(Currency.formatPaiseCompact(quote.breakdown.freeDeliveryGapPaise)) more for free delivery")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
            }

            if isExpanded {
                VStack(spacing: 6) {
                    Divider()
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
            }

            Button(action: onCheckout) {
                HStack {
                    Text("Checkout on \(quote.store.displayName)")
                    Spacer()
                    Image(systemName: "arrow.up.right")
                }
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(isWinner ? .white : AppTheme.emerald)
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .background(
                    isWinner ? AppTheme.emerald : AppTheme.emeraldSoft,
                    in: RoundedRectangle(cornerRadius: 10, style: .continuous)
                )
            }
            .buttonStyle(.plain)
        }
        .padding(14)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(isWinner ? AppTheme.emerald.opacity(0.6) : .clear, lineWidth: 1.5)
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
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                    .foregroundStyle(AppTheme.emerald)
            } else {
                Text(Currency.formatPaise(paise))
                    .font(.caption.weight(.medium))
                    .monospacedDigit()
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                    .foregroundStyle(isCredit ? AppTheme.emerald : .primary)
            }
        }
    }
}
