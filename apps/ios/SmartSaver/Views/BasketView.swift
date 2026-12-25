import SwiftUI

struct BasketView: View {
    @Environment(AppState.self) private var appState
    @State private var expandedStore: StoreID?

    var body: some View {
        NavigationStack {
            Group {
                if appState.basket.isEmpty {
                    emptyBasketView
                } else {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 14) {
                            basketItemsCard

                            if let plan = appState.splitCartPlan {
                                SplitCartCard(plan: plan) { store in
                                    appState.activeCheckoutStore = store
                                }
                            }

                            Text("Store Comparison")
                                .font(.headline)
                                .padding(.top, 4)

                            ForEach(Array(appState.rankedQuotes.enumerated()), id: \.element.id) { index, quote in
                                StoreRankCard(
                                    quote: quote,
                                    isWinner: index == 0,
                                    isExpanded: expandedStore == quote.store,
                                    onToggleExpand: {
                                        withAnimation(.easeInOut(duration: 0.2)) {
                                            expandedStore = expandedStore == quote.store ? nil : quote.store
                                        }
                                    },
                                    onCheckout: {
                                        appState.activeCheckoutStore = quote.store
                                    }
                                )
                            }

                            Button(role: .destructive) {
                                appState.markOrderedAndClearBasket()
                            } label: {
                                Label("Mark Ordered / Clear Basket", systemImage: "checkmark.circle")
                                    .font(.subheadline.weight(.semibold))
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 12)
                                    .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                            }
                            .padding(.top, 4)
                        }
                        .padding(.horizontal, 16)
                        .padding(.vertical, 12)
                    }
                    .background(AppTheme.groupedBackground)
                }
            }
            .navigationTitle("Basket")
            .toolbar {
                if !appState.basket.isEmpty {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("Clear") {
                            appState.markOrderedAndClearBasket()
                        }
                        .foregroundStyle(AppTheme.danger)
                    }
                }
            }
        }
    }

    private var basketItemsCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Your Items (\(appState.totalBasketItemCount))")
                    .font(.headline)
                Spacer()
                Text(appState.activePin.area)
                    .font(.caption.weight(.medium))
                    .foregroundStyle(.secondary)
            }

            ForEach(appState.basket) { item in
                HStack(spacing: 10) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(item.cluster.displayTitle)
                            .font(.subheadline.weight(.medium))
                            .lineLimit(1)
                        Text(item.cluster.packSummary)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                    QuantityStepper(
                        quantity: item.quantity,
                        onIncrement: { appState.updateQuantity(for: item.id, delta: 1) },
                        onDecrement: { appState.updateQuantity(for: item.id, delta: -1) }
                    )
                }
                if item.id != appState.basket.last?.id {
                    Divider()
                }
            }
        }
        .padding(14)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private var emptyBasketView: some View {
        VStack(spacing: 12) {
            Image(systemName: "basket")
                .font(.system(size: 44))
                .foregroundStyle(AppTheme.emerald.opacity(0.7))
            Text("Your basket is empty")
                .font(.title3.weight(.semibold))
            Text("Add Indian grocery staples from Search to compare live totals, fees, and 2-store split savings.")
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 28)

            Button {
                appState.selectedTab = .search
            } label: {
                Text("Browse Staples")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 20)
                    .padding(.vertical, 10)
                    .background(AppTheme.emerald, in: Capsule())
            }
            .padding(.top, 4)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AppTheme.groupedBackground)
    }
}
