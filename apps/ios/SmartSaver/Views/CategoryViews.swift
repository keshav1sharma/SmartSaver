import SwiftUI

struct BrowseSubcategory: Identifiable, Hashable {
    let id: String
    let label: String
    let query: String
    let iconName: String
}

struct BrowseCategory: Identifiable, Hashable {
    let id: String
    let title: String
    let aisle: String
    let savingsTag: String
    let assetName: String
    let subcategories: [BrowseSubcategory]
}

enum CategoryCatalog {
    static let all: [BrowseCategory] = [
        BrowseCategory(
            id: "produce",
            title: "Vegetables & Fruits",
            aisle: "Grocery & Kitchen",
            savingsTag: "Save 24%",
            assetName: "cat_produce",
            subcategories: [
                BrowseSubcategory(id: "all", label: "All", query: "fresh vegetables", iconName: "square.grid.2x2.fill"),
                BrowseSubcategory(id: "veggies", label: "Fresh Veggies", query: "tomato onion", iconName: "leaf.fill"),
                BrowseSubcategory(id: "fruits", label: "Fresh Fruits", query: "banana apple", iconName: "applelogo"),
                BrowseSubcategory(id: "herbs", label: "Herbs & Ginger", query: "coriander ginger", iconName: "sparkles"),
                BrowseSubcategory(id: "exotics", label: "Exotics", query: "capsicum broccoli", iconName: "carrot.fill")
            ]
        ),
        BrowseCategory(
            id: "dairy",
            title: "Dairy, Bread & Eggs",
            aisle: "Grocery & Kitchen",
            savingsTag: "Save 18%",
            assetName: "cat_dairy",
            subcategories: [
                BrowseSubcategory(id: "all", label: "All", query: "milk", iconName: "square.grid.2x2.fill"),
                BrowseSubcategory(id: "milk", label: "Milk", query: "amul milk", iconName: "drop.fill"),
                BrowseSubcategory(id: "paneer", label: "Paneer & Curd", query: "paneer", iconName: "cube.fill"),
                BrowseSubcategory(id: "eggs", label: "Eggs", query: "eggs", iconName: "oval.portrait.fill"),
                BrowseSubcategory(id: "butter", label: "Butter & Cheese", query: "butter", iconName: "takeoutbag.and.cup.and.straw.fill")
            ]
        ),
        BrowseCategory(
            id: "staples",
            title: "Atta, Rice & Dal",
            aisle: "Grocery & Kitchen",
            savingsTag: "Save 22%",
            assetName: "cat_staples",
            subcategories: [
                BrowseSubcategory(id: "all", label: "All", query: "atta", iconName: "square.grid.2x2.fill"),
                BrowseSubcategory(id: "atta", label: "Atta & Flour", query: "aashirvaad atta", iconName: "bag.fill"),
                BrowseSubcategory(id: "rice", label: "Basmati Rice", query: "basmati rice", iconName: "bowl.fill"),
                BrowseSubcategory(id: "dal", label: "Dal & Pulses", query: "toor dal", iconName: "circle.grid.3x3.fill")
            ]
        ),
        BrowseCategory(
            id: "oil_masala",
            title: "Oil, Ghee & Masala",
            aisle: "Grocery & Kitchen",
            savingsTag: "Save 16%",
            assetName: "cat_oil_masala",
            subcategories: [
                BrowseSubcategory(id: "all", label: "All", query: "oil", iconName: "square.grid.2x2.fill"),
                BrowseSubcategory(id: "oil", label: "Cooking Oil", query: "fortune oil", iconName: "drop.triangle.fill"),
                BrowseSubcategory(id: "ghee", label: "Pure Ghee", query: "ghee", iconName: "sun.max.fill"),
                BrowseSubcategory(id: "salt", label: "Salt & Spices", query: "tata salt", iconName: "flame.fill")
            ]
        ),
        BrowseCategory(
            id: "snacks",
            title: "Munchies & Snacks",
            aisle: "Snacks, Bakery & Drinks",
            savingsTag: "Save 20%",
            assetName: "cat_snacks",
            subcategories: [
                BrowseSubcategory(id: "all", label: "All", query: "maggi", iconName: "square.grid.2x2.fill"),
                BrowseSubcategory(id: "noodles", label: "Instant Noodles", query: "maggi noodles", iconName: "fork.knife"),
                BrowseSubcategory(id: "chips", label: "Chips & Crisps", query: "chips", iconName: "flame.fill"),
                BrowseSubcategory(id: "namkeen", label: "Namkeen", query: "bhujia", iconName: "star.fill")
            ]
        ),
        BrowseCategory(
            id: "beverages",
            title: "Cold Drinks & Tea",
            aisle: "Snacks, Bakery & Drinks",
            savingsTag: "Save 15%",
            assetName: "cat_beverages",
            subcategories: [
                BrowseSubcategory(id: "all", label: "All", query: "tea", iconName: "square.grid.2x2.fill"),
                BrowseSubcategory(id: "tea", label: "Tea & Chai", query: "red label tea", iconName: "cup.and.saucer.fill"),
                BrowseSubcategory(id: "coffee", label: "Coffee", query: "coffee", iconName: "mug.fill"),
                BrowseSubcategory(id: "juices", label: "Fruit Juices", query: "mango juice", iconName: "wineglass.fill")
            ]
        ),
        BrowseCategory(
            id: "dry_fruits",
            title: "Dry Fruits & Cereals",
            aisle: "Grocery & Kitchen",
            savingsTag: "Save 25%",
            assetName: "cat_dry_fruits",
            subcategories: [
                BrowseSubcategory(id: "all", label: "All", query: "almonds", iconName: "square.grid.2x2.fill"),
                BrowseSubcategory(id: "nuts", label: "Almonds & Cashews", query: "almonds cashews", iconName: "leaf.circle.fill"),
                BrowseSubcategory(id: "oats", label: "Oats & Cereals", query: "oats", iconName: "sun.horizon.fill")
            ]
        ),
        BrowseCategory(
            id: "bakery",
            title: "Bakery & Biscuits",
            aisle: "Snacks, Bakery & Drinks",
            savingsTag: "Save 19%",
            assetName: "cat_bakery",
            subcategories: [
                BrowseSubcategory(id: "all", label: "All", query: "biscuits", iconName: "square.grid.2x2.fill"),
                BrowseSubcategory(id: "biscuits", label: "Biscuits", query: "biscuits", iconName: "birthday.cake.fill"),
                BrowseSubcategory(id: "cookies", label: "Cookies", query: "cookies", iconName: "star.circle.fill")
            ]
        )
    ]

    static let homePrimarySix: [BrowseCategory] = Array(all.prefix(6))
    static let aisleOrder: [String] = ["Grocery & Kitchen", "Snacks, Bakery & Drinks"]
}

struct CategoryPhotoTile: View {
    let category: BrowseCategory
    let onTap: () -> Void

    var body: some View {
        Button(action: onTap) {
            VStack(spacing: 6) {
                ZStack(alignment: .topLeading) {
                    Image(category.assetName)
                        .resizable()
                        .scaledToFill()
                        .frame(maxWidth: .infinity)
                        .aspectRatio(1, contentMode: .fill)
                        .clipped()
                        .clipShape(RoundedRectangle(cornerRadius: 13, style: .continuous))

                    Text(category.savingsTag)
                        .font(.system(size: 9.5, weight: .bold))
                        .foregroundStyle(AppTheme.savingsText)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(AppTheme.emeraldSoft.opacity(0.95), in: Capsule())
                        .padding(5)
                }

                Text(category.title)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(AppTheme.slate)
                    .multilineTextAlignment(.center)
                    .lineLimit(2)
                    .frame(maxWidth: .infinity, minHeight: 30, alignment: .top)
            }
            .padding(6)
            .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .strokeBorder(AppTheme.subtleBorder, lineWidth: 1)
            )
        }
        .buttonStyle(BouncyButtonStyle())
    }
}

struct CategoriesDirectoryView: View {
    @Environment(AppState.self) private var appState
    @Environment(\.dismiss) private var dismiss
    let onSelectCategory: (BrowseCategory) -> Void

    private let columns = [
        GridItem(.flexible(), spacing: 10),
        GridItem(.flexible(), spacing: 10),
        GridItem(.flexible(), spacing: 10)
    ]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    ForEach(CategoryCatalog.aisleOrder, id: \.self) { aisle in
                        let items = CategoryCatalog.all.filter { $0.aisle == aisle }
                        VStack(alignment: .leading, spacing: 12) {
                            Text(aisle)
                                .font(.title3.weight(.bold))
                                .foregroundStyle(AppTheme.slate)
                            LazyVGrid(columns: columns, spacing: 10) {
                                ForEach(items) { cat in
                                    CategoryPhotoTile(category: cat) {
                                        onSelectCategory(cat)
                                    }
                                }
                            }
                        }
                    }
                }
                .padding(16)
            }
            .background(AppTheme.groupedBackground)
            .navigationTitle("All Categories")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("Close") { dismiss() }
                        .foregroundStyle(AppTheme.emerald)
                }
            }
        }
    }
}

struct CategoryDetailView: View {
    @Environment(AppState.self) private var appState
    @Environment(\.dismiss) private var dismiss
    let category: BrowseCategory
    @State private var activeSubID: String = "all"
    @State private var clusters: [ProductCluster] = []
    @State private var isLoading: Bool = false
    @State private var inspectedCluster: ProductCluster? = nil

    private let gridColumns = [
        GridItem(.flexible(), spacing: 10),
        GridItem(.flexible(), spacing: 10)
    ]

    private var activeSub: BrowseSubcategory {
        category.subcategories.first(where: { $0.id == activeSubID }) ?? category.subcategories[0]
    }

    var body: some View {
        NavigationStack {
            HStack(spacing: 0) {
                // Left Subcategory Rail
                ScrollView(showsIndicators: false) {
                    VStack(spacing: 6) {
                        ForEach(category.subcategories) { sub in
                            let selected = sub.id == activeSub.id
                            Button {
                                activeSubID = sub.id
                                Task { await loadSubcategory(sub) }
                            } label: {
                                HStack(spacing: 0) {
                                    VStack(spacing: 5) {
                                        ZStack {
                                            if sub.id == "all" {
                                                Image(category.assetName)
                                                    .resizable()
                                                    .scaledToFill()
                                            } else {
                                                Image(systemName: sub.iconName)
                                                    .font(.system(size: 18, weight: .semibold))
                                                    .foregroundStyle(selected ? AppTheme.emerald : AppTheme.savingsText)
                                            }
                                        }
                                        .frame(width: 44, height: 44)
                                        .background(selected ? AppTheme.cardBackground : AppTheme.emeraldSoft.opacity(0.65))
                                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                                .strokeBorder(selected ? AppTheme.emerald : AppTheme.subtleBorder, lineWidth: selected ? 1.5 : 1)
                                        )

                                        Text(sub.label)
                                            .font(.system(size: 10.5, weight: selected ? .bold : .medium))
                                            .foregroundStyle(selected ? AppTheme.savingsText : .secondary)
                                            .multilineTextAlignment(.center)
                                            .lineLimit(2)
                                    }
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 8)
                                    .padding(.horizontal, 4)

                                    if selected {
                                        RoundedRectangle(cornerRadius: 3)
                                            .fill(AppTheme.emerald)
                                            .frame(width: 3.5, height: 40)
                                    }
                                }
                                .background(selected ? AppTheme.emeraldSoft : Color.clear)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 8)
                }
                .frame(width: 84)
                .background(AppTheme.cardBackground)

                Divider()

                // Right 2-column live product grid
                ScrollView {
                    if isLoading {
                        ProgressView("Fetching live store prices...")
                            .padding(.top, 60)
                            .frame(maxWidth: .infinity)
                    } else if clusters.isEmpty {
                        VStack(spacing: 10) {
                            Image(systemName: "basket")
                                .font(.title)
                                .foregroundStyle(AppTheme.emerald)
                            Text("No items right now")
                                .font(.headline)
                            Button("Retry") {
                                Task { await loadSubcategory(activeSub) }
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(AppTheme.emeraldStrong)
                        }
                        .padding(.top, 60)
                        .frame(maxWidth: .infinity)
                    } else {
                        LazyVGrid(columns: gridColumns, spacing: 10) {
                            ForEach(clusters) { cluster in
                                gridCard(cluster)
                            }
                        }
                        .padding(10)
                        .padding(.bottom, 80)
                    }
                }
                .background(AppTheme.groupedBackground)
            }
            .navigationTitle(category.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("Back") { dismiss() }
                        .foregroundStyle(AppTheme.emerald)
                }
                ToolbarItem(placement: .topBarTrailing) {
                    PillTag(
                        text: appState.liveStoresMode ? "Live" : "Demo",
                        icon: appState.liveStoresMode ? "bolt.fill" : "internaldrive",
                        foreground: appState.liveStoresMode ? AppTheme.savingsText : AppTheme.amber,
                        background: appState.liveStoresMode ? AppTheme.emeraldSoft : AppTheme.amberSoft
                    )
                }
            }
            .task {
                await loadSubcategory(activeSub)
            }
            .sheet(item: $inspectedCluster) { cluster in
                NavigationStack {
                    ScrollView {
                        ProductClusterCard(
                            cluster: cluster,
                            quantity: appState.quantity(for: cluster.id),
                            onIncrement: { appState.addToBasket(cluster) },
                            onDecrement: { appState.updateQuantity(for: cluster.id, delta: -1) }
                        )
                        .padding(16)
                    }
                    .background(AppTheme.groupedBackground)
                    .navigationTitle("Compare Stores")
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .topBarTrailing) {
                            Button("Done") { inspectedCluster = nil }
                                .foregroundStyle(AppTheme.emerald)
                        }
                    }
                }
                .presentationDetents([.medium, .large])
            }
        }
    }

    private func gridCard(_ cluster: ProductCluster) -> some View {
        let best = cluster.bestOffer
        let bestPrice = best?.pricePaise ?? 0
        let mrp = best?.mrpPaise ?? bestPrice
        let pctOff = mrp > bestPrice && mrp > 0 ? Int(((mrp - bestPrice) * 100) / mrp) : 0
        let inStock = cluster.offers.filter(\.inStock)
        let qty = appState.quantity(for: cluster.id)

        return VStack(alignment: .leading, spacing: 7) {
            ZStack(alignment: .topLeading) {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(
                        LinearGradient(
                            colors: [AppTheme.emeraldSoft, AppTheme.nestedSurface],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                    )
                    .aspectRatio(1, contentMode: .fit)

                Text(String(cluster.brand.prefix(2)).uppercased())
                    .font(.title3.weight(.bold))
                    .foregroundStyle(AppTheme.emerald)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)

                if pctOff >= 5 {
                    Text("\(pctOff)% OFF")
                        .font(.system(size: 9.5, weight: .heavy))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(AppTheme.emeraldStrong, in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                        .padding(6)
                }

                // Compact overlapping provider app logos at bottom-left
                HStack(spacing: -4) {
                    ForEach(inStock.prefix(4)) { offer in
                        StoreLogo(store: offer.store, size: 18)
                    }
                }
                .padding(.horizontal, 4)
                .padding(.vertical, 3)
                .background(AppTheme.cardBackground.opacity(0.94), in: Capsule())
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
                .padding(6)
            }
            .onTapGesture { inspectedCluster = cluster }

            HStack {
                VStack(alignment: .leading, spacing: 0) {
                    Text(Currency.formatPaiseCompact(bestPrice))
                        .font(.subheadline.weight(.bold))
                        .monospacedDigit()
                        .foregroundStyle(AppTheme.slate)
                    if mrp > bestPrice {
                        Text(Currency.formatPaiseCompact(mrp))
                            .font(.caption2)
                            .strikethrough()
                            .monospacedDigit()
                            .foregroundStyle(.secondary)
                    }
                }
                Spacer(minLength: 2)
                QuantityStepper(
                    quantity: qty,
                    onIncrement: { appState.addToBasket(cluster) },
                    onDecrement: { appState.updateQuantity(for: cluster.id, delta: -1) },
                    filledWhenZero: false
                )
            }

            Text(cluster.displayTitle)
                .font(.caption.weight(.semibold))
                .foregroundStyle(AppTheme.slate)
                .lineLimit(2)
                .frame(height: 32, alignment: .topLeading)
                .onTapGesture { inspectedCluster = cluster }

            Text(cluster.packSummary)
                .font(.caption2)
                .foregroundStyle(.secondary)
                .lineLimit(1)
        }
        .padding(8)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(AppTheme.subtleBorder, lineWidth: 1)
        )
    }

    private func loadSubcategory(_ sub: BrowseSubcategory) async {
        isLoading = true
        defer { isLoading = false }
        if appState.liveStoresMode {
            let outcome = await appState.sharedCore.searchLive(query: sub.query, pin: appState.activePin)
            if outcome.usedSharedCore && !outcome.clusters.isEmpty {
                clusters = outcome.clusters
                return
            }
        }
        let offline = SearchClusterEngine.offlineClusters(for: sub.query, pin: appState.activePin)
        clusters = offline.isEmpty ? SearchClusterEngine.offlineClusters(for: "", pin: appState.activePin) : offline
    }
}
