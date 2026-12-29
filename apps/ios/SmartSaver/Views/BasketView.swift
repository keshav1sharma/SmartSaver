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
                    let quotes = appState.rankedQuotes
                    let bestQuote = quotes.first
                    let highestPayable = quotes.map(\.breakdown.netPayablePaise).max() ?? 0
                    let runnerUps = Array(quotes.dropFirst())

                    ScrollView {
                        VStack(alignment: .leading, spacing: 16) {
                            if let bestQuote {
                                winnerHeroCard(
                                    quote: bestQuote,
                                    savingsVsHighestPaise: max(0, highestPayable - bestQuote.breakdown.netPayablePaise)
                                )
                            }

                            if let plan = appState.splitCartPlan {
                                SplitCartCard(plan: plan) { store in
                                    appState.activeCheckoutStore = store
                                }
                            }

                            if !runnerUps.isEmpty {
                                Text("All \(quotes.count) Stores Ranked")
                                    .font(.headline.weight(.bold))
                                    .foregroundStyle(AppTheme.slate)
                                    .padding(.top, 2)

                                let minPayable = bestQuote?.breakdown.netPayablePaise ?? 0
                                ForEach(Array(runnerUps.enumerated()), id: \.element.id) { index, quote in
                                    let delta = max(0, quote.breakdown.netPayablePaise - minPayable)
                                    let ratio = highestPayable > 0
                                        ? min(1.0, max(0.25, Double(quote.breakdown.netPayablePaise) / Double(highestPayable)))
                                        : 0.5
                                    StoreRankCard(
                                        quote: quote,
                                        rank: index + 2,
                                        deltaFromBestPaise: delta,
                                        barRatio: ratio,
                                        isWinner: false,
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
                            }

                            basketItemsCard

                            Button(role: .destructive) {
                                appState.markOrderedAndClearBasket()
                            } label: {
                                Label("Mark Ordered / Clear Basket", systemImage: "checkmark.circle")
                                    .font(.subheadline.weight(.semibold))
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 13)
                                    .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                                    .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(AppTheme.subtleBorder, lineWidth: 1))
                            }
                            .padding(.top, 2)
                        }
                        .padding(.horizontal, 16)
                        .padding(.top, 12)
                        .padding(.bottom, 112)
                    }
                    .background(AppTheme.groupedBackground)
                }
            }
            .navigationTitle("Smart Basket")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if !appState.basket.isEmpty {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("Clear") {
                            appState.markOrderedAndClearBasket()
                        }
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(AppTheme.danger)
                    }
                }
            }
        }
    }

    private func winnerHeroCard(quote: StoreQuote, savingsVsHighestPaise: Int) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                HStack(spacing: 4) {
                    Image(systemName: "star.fill")
                        .font(.caption2)
                        .foregroundStyle(Color(red: 253 / 255, green: 224 / 255, blue: 71 / 255))
                    Text("BEST SINGLE STORE")
                        .font(.caption2.weight(.heavy))
                        .foregroundStyle(.white)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 4)
                .background(Color.white.opacity(0.16), in: Capsule())

                Spacer()

                HStack(spacing: 3) {
                    Image(systemName: "bolt.fill")
                        .font(.caption2)
                        .foregroundStyle(Color(red: 167 / 255, green: 243 / 255, blue: 208 / 255))
                    Text("\(quote.etaMinutes) min")
                        .font(.caption2.weight(.bold))
                        .monospacedDigit()
                        .foregroundStyle(.white)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 4)
                .background(Color.white.opacity(0.16), in: Capsule())
            }

            HStack(alignment: .center) {
                HStack(spacing: 8) {
                    StoreLogo(store: quote.store, size: 24)
                    Text(quote.store.displayName)
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(Color(red: 17 / 255, green: 27 / 255, blue: 21 / 255))
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 7)
                .background(.white, in: RoundedRectangle(cornerRadius: 12, style: .continuous))

                Spacer()

                VStack(alignment: .trailing, spacing: 4) {
                    Text(Currency.formatPaise(quote.breakdown.netPayablePaise))
                        .font(.title.weight(.bold))
                        .monospacedDigit()
                        .contentTransition(.numericText())
                        .foregroundStyle(.white)
                    if savingsVsHighestPaise > 0 {
                        Text("You save \(Currency.formatPaiseCompact(savingsVsHighestPaise)) vs highest")
                            .font(.caption2.weight(.heavy))
                            .monospacedDigit()
                            .foregroundStyle(Color(red: 6 / 255, green: 95 / 255, blue: 70 / 255))
                            .padding(.horizontal, 9)
                            .padding(.vertical, 3)
                            .background(Color(red: 220 / 255, green: 252 / 255, blue: 231 / 255), in: Capsule())
                    }
                }
            }

            HStack(spacing: 0) {
                heroFeeStat(title: "Items", value: Currency.formatPaiseCompact(quote.breakdown.itemsSubtotalPaise))
                Divider().frame(height: 24).overlay(Color.white.opacity(0.2))
                heroFeeStat(
                    title: "Delivery",
                    value: quote.breakdown.deliveryFeePaise == 0 ? "FREE" : Currency.formatPaiseCompact(quote.breakdown.deliveryFeePaise),
                    highlight: quote.breakdown.deliveryFeePaise == 0
                )
                Divider().frame(height: 24).overlay(Color.white.opacity(0.2))
                let extraFees = quote.breakdown.handlingFeePaise + quote.breakdown.smallCartFeePaise
                heroFeeStat(title: "Handling", value: extraFees == 0 ? "₹0" : Currency.formatPaiseCompact(extraFees))
            }
            .padding(.vertical, 10)
            .background(Color.white.opacity(0.12), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Color.white.opacity(0.18), lineWidth: 1))

            if quote.breakdown.freeDeliveryGapPaise > 0 && quote.breakdown.itemsSubtotalPaise > 0 {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Add \(Currency.formatPaiseCompact(quote.breakdown.freeDeliveryGapPaise)) more to unlock free delivery")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(Color(red: 254 / 255, green: 243 / 255, blue: 199 / 255))
                    ProgressView(value: quote.breakdown.freeDeliveryProgress)
                        .tint(Color(red: 94 / 255, green: 234 / 255, blue: 212 / 255))
                }
            }

            Button {
                appState.activeCheckoutStore = quote.store
            } label: {
                HStack(spacing: 8) {
                    StoreLogo(store: quote.store, size: 20)
                    Text("Checkout on \(quote.store.displayName)")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(Color(red: 0 / 255, green: 91 / 255, blue: 60 / 255))
                    Image(systemName: "arrow.right")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(Color(red: 0 / 255, green: 91 / 255, blue: 60 / 255))
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 12)
                .background(.white, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
            .buttonStyle(BouncyButtonStyle(scale: 0.98))
        }
        .padding(16)
        .background(
            LinearGradient(
                colors: [AppTheme.heroStart, AppTheme.heroMid, AppTheme.heroEnd],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            ),
            in: RoundedRectangle(cornerRadius: 24, style: .continuous)
        )
        .shadow(color: AppTheme.heroStart.opacity(0.28), radius: 14, y: 6)
    }

    private func heroFeeStat(title: String, value: String, highlight: Bool = false) -> some View {
        VStack(spacing: 2) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(.white.opacity(0.75))
            Text(value)
                .font(.subheadline.weight(.bold))
                .monospacedDigit()
                .foregroundStyle(highlight ? Color(red: 134 / 255, green: 239 / 255, blue: 172 / 255) : .white)
        }
        .frame(maxWidth: .infinity)
    }

    private var basketItemsCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Your Basket Items (\(appState.totalBasketItemCount))")
                    .font(.headline.weight(.bold))
                    .foregroundStyle(AppTheme.slate)
                Spacer()
                Text(appState.activePin.area)
                    .font(.caption.weight(.medium))
                    .foregroundStyle(.secondary)
            }

            ForEach(appState.basket) { item in
                HStack(spacing: 10) {
                    Text(String(item.cluster.brand.prefix(2)).uppercased())
                        .font(.caption.weight(.bold))
                        .foregroundStyle(AppTheme.emerald)
                        .frame(width: 40, height: 40)
                        .background(AppTheme.emeraldSoft, in: RoundedRectangle(cornerRadius: 10, style: .continuous))

                    VStack(alignment: .leading, spacing: 2) {
                        Text(item.cluster.displayTitle)
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(AppTheme.slate)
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
                    Divider().overlay(AppTheme.subtleBorder)
                }
            }
        }
        .padding(14)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(AppTheme.subtleBorder, lineWidth: 1))
    }

    private var emptyBasketView: some View {
        VStack(spacing: 14) {
            Image(systemName: "basket.fill")
                .font(.system(size: 40))
                .foregroundStyle(AppTheme.emerald)
                .frame(width: 72, height: 72)
                .background(AppTheme.emeraldSoft, in: Circle())
            Text("Your smart basket is empty")
                .font(.title3.weight(.bold))
                .foregroundStyle(AppTheme.slate)
            Text("Add Indian grocery staples from Home or Compare to see live store totals, fees, and 2-store split savings.")
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 28)

            Button {
                appState.selectedTab = .home
            } label: {
                Text("Explore Deals & Categories")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 22)
                    .padding(.vertical, 12)
                    .background(AppTheme.emeraldStrong, in: Capsule())
            }
            .buttonStyle(BouncyButtonStyle())
            .padding(.top, 4)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AppTheme.groupedBackground)
    }
}
