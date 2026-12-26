import SwiftUI

struct SplitCartCard: View {
    let plan: SplitCartPlan
    let onCheckoutStore: (StoreID) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Label("2-Store Split Saves \(Currency.formatPaiseCompact(plan.netSavingsPaise))", systemImage: "sparkles")
                        .font(.headline)
                        .foregroundStyle(.white)
                    Text("\(Currency.formatPaiseCompact(plan.splitTotalPaise)) split vs \(Currency.formatPaiseCompact(plan.singleStoreTotalPaise)) on \(plan.bestSingleStore.displayName)")
                        .font(.caption)
                        .foregroundStyle(.white.opacity(0.85))
                }
                Spacer()
            }

            HStack(spacing: 10) {
                legPill(plan.primaryLeg)
                legPill(plan.secondaryLeg)
            }
        }
        .padding(14)
        .background(
            LinearGradient(
                colors: [AppTheme.emerald, Color(red: 6 / 255, green: 95 / 255, blue: 70 / 255)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            ),
            in: RoundedRectangle(cornerRadius: 16, style: .continuous)
        )
    }

    private func legPill(_ leg: SplitCartLeg) -> some View {
        Button {
            onCheckoutStore(leg.store)
        } label: {
            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Text(leg.store.displayName)
                        .font(.caption.weight(.bold))
                        .lineLimit(1)
                    Spacer()
                    Text("\(leg.etaMinutes)m")
                        .font(.caption2)
                        .lineLimit(1)
                        .opacity(0.85)
                }
                Text("\(leg.itemCount) item\(leg.itemCount == 1 ? "" : "s") · \(Currency.formatPaiseCompact(leg.breakdown.netPayablePaise))")
                    .font(.caption2.weight(.semibold))
                    .monospacedDigit()
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
            }
            .foregroundStyle(.white)
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(.white.opacity(0.16), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
        .buttonStyle(.plain)
    }
}
