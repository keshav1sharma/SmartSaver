import SwiftUI

struct SplitCartCard: View {
    let plan: SplitCartPlan
    let onCheckoutStore: (StoreID) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .top, spacing: 8) {
                Image(systemName: "sparkles")
                    .font(.headline)
                    .foregroundStyle(AppTheme.marigold)
                VStack(alignment: .leading, spacing: 2) {
                    Text("Split-Cart Optimizer · Save \(Currency.formatPaiseCompact(plan.netSavingsPaise)) more")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(AppTheme.amber)
                    Text("\(Currency.formatPaiseCompact(plan.splitTotalPaise)) split vs \(Currency.formatPaiseCompact(plan.singleStoreTotalPaise)) on \(plan.bestSingleStore.displayName)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer()
            }

            HStack(spacing: 8) {
                legPill(plan.primaryLeg)
                legPill(plan.secondaryLeg)
            }
        }
        .padding(14)
        .background(AppTheme.splitCardBg, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .strokeBorder(AppTheme.splitCardBorder, lineWidth: 1.2)
        )
    }

    private func legPill(_ leg: SplitCartLeg) -> some View {
        Button {
            onCheckoutStore(leg.store)
        } label: {
            VStack(alignment: .leading, spacing: 5) {
                HStack(spacing: 5) {
                    StoreBadge(store: leg.store, mode: .adaptive, logoSize: 18, showContainer: false)
                    Spacer(minLength: 2)
                    Text("\(leg.etaMinutes)m")
                        .font(.caption2.weight(.semibold))
                        .monospacedDigit()
                        .foregroundStyle(.secondary)
                }
                Text("\(leg.itemCount) item\(leg.itemCount == 1 ? "" : "s") · \(Currency.formatPaiseCompact(leg.breakdown.netPayablePaise))")
                    .font(.caption2.weight(.bold))
                    .monospacedDigit()
                    .foregroundStyle(AppTheme.slate)
                    .lineLimit(1)
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 13, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 13, style: .continuous).strokeBorder(AppTheme.subtleBorder, lineWidth: 1))
        }
        .buttonStyle(BouncyButtonStyle())
    }
}
