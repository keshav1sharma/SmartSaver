import SwiftUI

struct MainTabView: View {
    @Environment(AppState.self) private var appState

    var body: some View {
        @Bindable var state = appState

        ZStack(alignment: .bottom) {
            TabView(selection: $state.selectedTab) {
                SearchView()
                    .tabItem {
                        Label("Search", systemImage: "magnifyingglass")
                    }
                    .tag(AppTab.search)

                BasketView()
                    .tabItem {
                        Label("Basket", systemImage: "basket.fill")
                    }
                    .badge(state.totalBasketItemCount)
                    .tag(AppTab.basket)

                AccountsView()
                    .tabItem {
                        Label("Accounts", systemImage: "person.2.fill")
                    }
                    .tag(AppTab.accounts)

                PinView()
                    .tabItem {
                        Label("Pin", systemImage: "mappin.and.ellipse")
                    }
                    .tag(AppTab.pin)
            }

            if let toast = state.toastMessage {
                Text(toast)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background(AppTheme.slate.opacity(0.94), in: Capsule())
                    .padding(.bottom, 64)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .animation(.spring(duration: 0.28), value: state.toastMessage)
        .sheet(item: $state.activeCheckoutStore) { store in
            CheckoutWebViewSheet(store: store)
                .environment(state)
        }
    }
}
