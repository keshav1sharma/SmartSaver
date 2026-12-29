import SwiftUI

struct MainTabView: View {
    @Environment(AppState.self) private var appState
    @Namespace private var navNamespace

    private var primaryTab: AppTab {
        appState.selectedTab == .pin ? .home : appState.selectedTab
    }

    var body: some View {
        @Bindable var state = appState

        ZStack(alignment: .bottom) {
            Group {
                switch primaryTab {
                case .home:
                    HomeView()
                case .search:
                    SearchView()
                case .basket:
                    BasketView()
                case .accounts:
                    AccountsView()
                case .pin:
                    HomeView()
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .transition(.opacity)
            .animation(.easeInOut(duration: 0.18), value: primaryTab)

            VStack(spacing: 10) {
                if let toast = state.toastMessage {
                    Text(toast)
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .background(Color(red: 17 / 255, green: 27 / 255, blue: 21 / 255).opacity(0.94), in: Capsule())
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }

                if (primaryTab == .home || primaryTab == .search) && state.totalBasketItemCount > 0 {
                    FloatingBasketBar(
                        itemCount: state.totalBasketItemCount,
                        bestTotalPaise: state.bestQuote?.breakdown.netPayablePaise ?? 0,
                        savingsPaise: state.bestSavingsVsHighestPaise,
                        bestStore: state.bestQuote?.store,
                        onTap: {
                            withAnimation(.spring(response: 0.3, dampingFraction: 0.8)) {
                                state.selectedTab = .basket
                            }
                        }
                    )
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }

                floatingDock
            }
            .padding(.bottom, 8)
            .animation(.spring(response: 0.32, dampingFraction: 0.78), value: state.totalBasketItemCount)
            .animation(.spring(response: 0.28, dampingFraction: 0.8), value: state.toastMessage)
        }
        .preferredColorScheme(state.colorSchemePreference.preferredColorScheme)
        .sheet(item: $state.activeCheckoutStore) { store in
            CheckoutWebViewSheet(store: store)
                .environment(state)
        }
        .sheet(isPresented: $state.showPinSheet) {
            PinView()
                .environment(state)
        }
        .onChange(of: state.selectedTab) { _, next in
            if next == .pin {
                state.showPinSheet = true
                state.selectedTab = .home
            }
        }
    }

    private var floatingDock: some View {
        let items: [(tab: AppTab, label: String, icon: String, activeIcon: String)] = [
            (.home, "Home", "house", "house.fill"),
            (.search, "Compare", "arrow.left.arrow.right", "arrow.left.arrow.right.circle.fill"),
            (.basket, "Basket", "basket", "basket.fill"),
            (.accounts, "Accounts", "person", "person.fill")
        ]

        return HStack(spacing: 4) {
            ForEach(items, id: \.tab) { item in
                let isSelected = primaryTab == item.tab
                Button {
                    withAnimation(.spring(response: 0.28, dampingFraction: 0.78)) {
                        appState.selectedTab = item.tab
                    }
                } label: {
                    VStack(spacing: 3) {
                        ZStack(alignment: .topTrailing) {
                            Image(systemName: isSelected ? item.activeIcon : item.icon)
                                .font(.system(size: 18, weight: isSelected ? .bold : .medium))
                            if item.tab == .basket && appState.totalBasketItemCount > 0 {
                                Text(appState.totalBasketItemCount > 9 ? "9+" : "\(appState.totalBasketItemCount)")
                                    .font(.system(size: 9, weight: .heavy))
                                    .monospacedDigit()
                                    .foregroundStyle(.white)
                                    .padding(.horizontal, 4.5)
                                    .padding(.vertical, 1)
                                    .background(AppTheme.emeraldStrong, in: Capsule())
                                    .offset(x: 10, y: -5)
                            }
                        }
                        Text(item.label)
                            .font(.system(size: 10.5, weight: isSelected ? .bold : .medium))
                    }
                    .foregroundStyle(isSelected ? AppTheme.emerald : .secondary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .background {
                        if isSelected {
                            Capsule()
                                .fill(AppTheme.emeraldSoft)
                                .matchedGeometryEffect(id: "nav_pill", in: navNamespace)
                        }
                    }
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 6)
        .padding(.vertical, 6)
        .background(AppTheme.navDockSurface, in: Capsule())
        .overlay(
            Capsule()
                .strokeBorder(AppTheme.subtleBorder, lineWidth: 1)
        )
        .shadow(color: Color.black.opacity(0.12), radius: 14, y: 6)
        .padding(.horizontal, 14)
    }
}
