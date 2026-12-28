import SwiftUI

struct SearchView: View {
    @Environment(AppState.self) private var appState

    var body: some View {
        @Bindable var state = appState

        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    pinBanner

                    searchBar(text: $state.searchQuery)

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
                        .background(AppTheme.amberSoft, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }

                    if state.clusters.isEmpty {
                        emptySearchView
                    } else {
                        LazyVStack(spacing: 12) {
                            ForEach(state.clusters) { cluster in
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
                .padding(.vertical, 12)
            }
            .background(AppTheme.groupedBackground)
            .navigationTitle("SmartSaver")
            .navigationBarTitleDisplayMode(.large)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        state.toggleLiveStoresMode()
                    } label: {
                        if state.liveStoresMode {
                            PillTag(text: "Live Stores", icon: "bolt.fill")
                        } else {
                            PillTag(
                                text: "Demo Data",
                                icon: "internaldrive",
                                foreground: AppTheme.amber,
                                background: AppTheme.amberSoft
                            )
                        }
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private var pinBanner: some View {
        Button {
            appState.selectedTab = .pin
        } label: {
            HStack(spacing: 8) {
                Image(systemName: "mappin.circle.fill")
                    .font(.title3)
                    .foregroundStyle(AppTheme.emerald)
                VStack(alignment: .leading, spacing: 1) {
                    Text("Delivering to \(appState.activePin.area)")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.primary)
                    Text("\(appState.activePin.city) · \(appState.activePin.pincode) · Comparing 4 stores")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
            .padding(12)
            .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private func searchBar(text: Binding<String>) -> some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass")
                .foregroundStyle(.secondary)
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
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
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
                            .padding(.vertical, 8)
                            .background(
                                isSelected ? AppTheme.emerald : AppTheme.cardBackground,
                                in: Capsule()
                            )
                            .overlay(
                                Capsule()
                                    .strokeBorder(isSelected ? AppTheme.emerald : Color.primary.opacity(0.08), lineWidth: 1)
                            )
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private var statusHeader: some View {
        HStack {
            Text(appState.activeQuery.isEmpty ? "Daily Staples" : "Results for \"\(appState.activeQuery)\"")
                .font(.headline)
            Spacer()
            if appState.isSearching {
                ProgressView()
                    .controlSize(.small)
            } else {
                Text("\(appState.clusters.count) items")
                    .font(.caption)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(.top, 2)
    }

    private var emptySearchView: some View {
        VStack(spacing: 10) {
            Image(systemName: "basket")
                .font(.system(size: 34))
                .foregroundStyle(.secondary)
            Text("No matching staples found")
                .font(.headline)
            Text("Try one of the quick-search chips above.")
                .font(.subheadline)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 36)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}
