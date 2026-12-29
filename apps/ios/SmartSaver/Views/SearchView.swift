import SwiftUI

struct SearchView: View {
    @Environment(AppState.self) private var appState
    @State private var selectedStoreFilter: StoreID? = nil
    @State private var inStockOnly: Bool = false

    private var filteredClusters: [ProductCluster] {
        appState.clusters.filter { cluster in
            if let store = selectedStoreFilter {
                guard let offer = cluster.offers.first(where: { $0.store == store }) else { return false }
                if inStockOnly && !offer.inStock { return false }
                return true
            }
            if inStockOnly {
                return cluster.offers.contains(where: \.inStock)
            }
            return true
        }
    }

    var body: some View {
        @Bindable var state = appState

        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    pinAndModeRow

                    searchBar(text: $state.searchQuery)

                    storeFilterRow

                    quickChipsRow

                    statusHeader

                    if !state.liveStoreErrors.isEmpty {
                        VStack(alignment: .leading, spacing: 4) {
                            ForEach(Array(state.liveStoreErrors.keys.sorted(by: { $0.rawValue < $1.rawValue })), id: \.self) { store in
                                if let message = state.liveStoreErrors[store] {
                                    Text("\(store.displayName): \(message)")
                                        .font(.caption2)
                                        .foregroundStyle(AppTheme.amber)
                                        .lineLimit(2)
                                }
                            }
                        }
                        .padding(10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AppTheme.amberSoft, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    if filteredClusters.isEmpty {
                        emptySearchView
                    } else {
                        LazyVStack(spacing: 12) {
                            ForEach(filteredClusters) { cluster in
                                ProductClusterCard(
                                    cluster: cluster,
                                    quantity: state.quantity(for: cluster.id),
                                    onIncrement: { state.addToBasket(cluster) },
                                    onDecrement: { state.updateQuantity(for: cluster.id, delta: -1) }
                                )
                            }
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 10)
                .padding(.bottom, state.totalBasketItemCount > 0 ? 168 : 108)
            }
            .background(AppTheme.groupedBackground)
            .navigationTitle("Compare")
            .navigationBarTitleDisplayMode(.inline)
        }
    }

    private var pinAndModeRow: some View {
        HStack(spacing: 8) {
            Button {
                appState.showPinSheet = true
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "mappin.circle.fill")
                        .font(.subheadline)
                        .foregroundStyle(AppTheme.emerald)
                    Text("\(appState.activePin.area) · 4 stores")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(AppTheme.slate)
                        .lineLimit(1)
                    Image(systemName: "chevron.down")
                        .font(.system(size: 9, weight: .bold))
                        .foregroundStyle(.secondary)
                }
                .padding(.horizontal, 11)
                .padding(.vertical, 7)
                .background(AppTheme.emeraldSoft, in: Capsule())
            }
            .buttonStyle(BouncyButtonStyle())

            Spacer()

            Button {
                appState.toggleLiveStoresMode()
            } label: {
                HStack(spacing: 5) {
                    LivePulseDot(
                        color: appState.liveStoresMode ? AppTheme.emerald : AppTheme.marigold,
                        size: 6,
                        animate: appState.liveStoresMode
                    )
                    Text(appState.liveStoresMode ? "Synced Live" : "Demo Mode")
                        .font(.caption2.weight(.bold))
                        .foregroundStyle(appState.liveStoresMode ? AppTheme.savingsText : AppTheme.amber)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .background(AppTheme.cardBackground, in: Capsule())
                .overlay(Capsule().strokeBorder(AppTheme.subtleBorder, lineWidth: 1))
            }
            .buttonStyle(BouncyButtonStyle())
        }
    }

    private func searchBar(text: Binding<String>) -> some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass")
                .foregroundStyle(AppTheme.emerald)
            TextField("Search milk, atta, oil, eggs, paneer...", text: text)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
                .onSubmit {
                    Task { await appState.performSearch(query: text.wrappedValue) }
                }
            if !text.wrappedValue.isEmpty {
                Button {
                    text.wrappedValue = ""
                    Task { await appState.performSearch(query: "") }
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundStyle(.secondary)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 11)
        .background(AppTheme.cardBackground, in: Capsule())
        .overlay(Capsule().strokeBorder(AppTheme.subtleBorder, lineWidth: 1))
    }

    private var storeFilterRow: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                Button {
                    withAnimation(.spring(response: 0.25, dampingFraction: 0.8)) {
                        selectedStoreFilter = nil
                        inStockOnly = false
                    }
                } label: {
                    Text("Best Price")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(selectedStoreFilter == nil && !inStockOnly ? .white : AppTheme.slate)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(
                            selectedStoreFilter == nil && !inStockOnly ? AppTheme.emeraldStrong : AppTheme.cardBackground,
                            in: Capsule()
                        )
                        .overlay(
                            Capsule().strokeBorder(
                                selectedStoreFilter == nil && !inStockOnly ? AppTheme.emeraldStrong : AppTheme.subtleBorder,
                                lineWidth: 1
                            )
                        )
                }
                .buttonStyle(BouncyButtonStyle())

                Button {
                    withAnimation(.spring(response: 0.25, dampingFraction: 0.8)) {
                        inStockOnly.toggle()
                    }
                } label: {
                    Text("In Stock Only")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(inStockOnly ? AppTheme.savingsText : AppTheme.slate)
                        .padding(.horizontal, 11)
                        .padding(.vertical, 7)
                        .background(inStockOnly ? AppTheme.emeraldSoft : AppTheme.cardBackground, in: Capsule())
                        .overlay(Capsule().strokeBorder(inStockOnly ? AppTheme.emerald : AppTheme.subtleBorder, lineWidth: 1))
                }
                .buttonStyle(BouncyButtonStyle())

                ForEach(StoreID.allCases) { store in
                    let isSelected = selectedStoreFilter == store
                    Button {
                        withAnimation(.spring(response: 0.25, dampingFraction: 0.8)) {
                            selectedStoreFilter = isSelected ? nil : store
                        }
                    } label: {
                        HStack(spacing: 5) {
                            StoreLogo(store: store, size: 17)
                            Text(store.displayName)
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(isSelected ? AppTheme.savingsText : AppTheme.slate)
                        }
                        .padding(.leading, 5)
                        .padding(.trailing, 10)
                        .padding(.vertical, 5)
                        .background(isSelected ? AppTheme.emeraldSoft : AppTheme.cardBackground, in: Capsule())
                        .overlay(Capsule().strokeBorder(isSelected ? AppTheme.emerald : AppTheme.subtleBorder, lineWidth: 1))
                    }
                    .buttonStyle(BouncyButtonStyle())
                }
            }
        }
    }

    private var quickChipsRow: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(CatalogData.quickSearchChips, id: \.self) { chip in
                    let isSelected = appState.activeQuery.caseInsensitiveCompare(chip) == .orderedSame
                    Button {
                        Task {
                            await appState.performSearch(query: isSelected ? "" : chip)
                        }
                    } label: {
                        Text(chip)
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(isSelected ? .white : AppTheme.slate)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 7)
                            .background(
                                isSelected ? AppTheme.emeraldStrong : AppTheme.cardBackground,
                                in: Capsule()
                            )
                            .overlay(
                                Capsule().strokeBorder(isSelected ? AppTheme.emeraldStrong : AppTheme.subtleBorder, lineWidth: 1)
                            )
                    }
                    .buttonStyle(BouncyButtonStyle())
                }
            }
        }
    }

    private var statusHeader: some View {
        HStack(spacing: 6) {
            LivePulseDot(color: AppTheme.emerald, size: 5, animate: !appState.isSearching)
            Text(appState.activeQuery.isEmpty ? "Showing \(filteredClusters.count) matched staples" : "\(filteredClusters.count) matches for \"\(appState.activeQuery)\"")
                .font(.caption.weight(.medium))
                .foregroundStyle(.secondary)
            Spacer()
            if appState.isSearching {
                ProgressView()
                    .controlSize(.small)
            }
        }
    }

    private var emptySearchView: some View {
        VStack(spacing: 10) {
            Image(systemName: "basket")
                .font(.system(size: 34))
                .foregroundStyle(AppTheme.emerald)
            Text("No matching staples found")
                .font(.headline)
            Text("Try clearing your filter or tapping a quick search chip above.")
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 36)
        .padding(.horizontal, 20)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(AppTheme.subtleBorder, lineWidth: 1))
    }
}
