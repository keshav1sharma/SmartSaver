import SwiftUI

private struct HomeQuickFilter: Identifiable {
    let id: String
    let label: String
    let icon: String
    let query: String
}

private struct HomeCategoryItem: Identifiable {
    let id: String
    let title: String
    let savingsTag: String
    let query: String
    let lightTint: Color
    let iconColor: Color
    let icons: [String]
}

private let homeQuickFilters: [HomeQuickFilter] = [
    HomeQuickFilter(id: "all", label: "All", icon: "square.grid.2x2.fill", query: ""),
    HomeQuickFilter(id: "steals", label: "Steals", icon: "flame.fill", query: "atta"),
    HomeQuickFilter(id: "fresh", label: "Fresh", icon: "leaf.fill", query: "eggs"),
    HomeQuickFilter(id: "dairy", label: "Dairy", icon: "drop.fill", query: "milk"),
    HomeQuickFilter(id: "staples", label: "Staples", icon: "bag.fill", query: "atta"),
    HomeQuickFilter(id: "snacks", label: "Snacks", icon: "sparkles", query: "maggi")
]

private let homeCategories: [HomeCategoryItem] = [
    HomeCategoryItem(
        id: "produce",
        title: "Vegetables & Fruits",
        savingsTag: "Save 24%",
        query: "eggs",
        lightTint: Color(red: 231 / 255, green: 249 / 255, blue: 238 / 255),
        iconColor: Color(red: 21 / 255, green: 128 / 255, blue: 61 / 255),
        icons: ["leaf.fill", "carrot.fill", "sun.max.fill", "sparkles"]
    ),
    HomeCategoryItem(
        id: "dairy",
        title: "Dairy, Bread & Eggs",
        savingsTag: "Save 18%",
        query: "milk",
        lightTint: Color(red: 230 / 255, green: 244 / 255, blue: 254 / 255),
        iconColor: Color(red: 3 / 255, green: 105 / 255, blue: 161 / 255),
        icons: ["drop.fill", "oval.portrait.fill", "birthday.cake.fill", "takeoutbag.and.cup.and.straw.fill"]
    ),
    HomeCategoryItem(
        id: "staples",
        title: "Atta, Rice & Dal",
        savingsTag: "Save 22%",
        query: "atta",
        lightTint: Color(red: 254 / 255, green: 246 / 255, blue: 228 / 255),
        iconColor: Color(red: 180 / 255, green: 83 / 255, blue: 9 / 255),
        icons: ["bag.fill", "shippingbox.fill", "scalemass.fill", "leaf.circle.fill"]
    ),
    HomeCategoryItem(
        id: "oil",
        title: "Oil, Ghee & Masala",
        savingsTag: "Save 16%",
        query: "oil",
        lightTint: Color(red: 255 / 255, green: 241 / 255, blue: 230 / 255),
        iconColor: Color(red: 194 / 255, green: 65 / 255, blue: 12 / 255),
        icons: ["drop.triangle.fill", "flame.fill", "flask.fill", "sparkles"]
    ),
    HomeCategoryItem(
        id: "snacks",
        title: "Munchies & Snacks",
        savingsTag: "Save 20%",
        query: "maggi",
        lightTint: Color(red: 243 / 255, green: 235 / 255, blue: 255 / 255),
        iconColor: Color(red: 109 / 255, green: 40 / 255, blue: 217 / 255),
        icons: ["fork.knife", "star.fill", "flame.fill", "bolt.fill"]
    ),
    HomeCategoryItem(
        id: "beverages",
        title: "Paneer & Daily Fresh",
        savingsTag: "Save 15%",
        query: "paneer",
        lightTint: Color(red: 230 / 255, green: 250 / 255, blue: 245 / 255),
        iconColor: Color(red: 15 / 255, green: 118 / 255, blue: 110 / 255),
        icons: ["cup.and.saucer.fill", "mug.fill", "snowflake", "bolt.fill"]
    )
]

private let rotatingSearchPrompts: [String] = [
    "\"Amul milk\"",
    "\"Aashirvaad atta\"",
    "\"Fortune oil\"",
    "\"farm eggs\"",
    "\"fresh paneer\""
]

struct HomeView: View {
    @Environment(AppState.self) private var appState
    @Environment(\.colorScheme) private var colorScheme
    @State private var selectedFilterID: String = "all"
    @State private var hintIndex: Int = 0
    @State private var liveHomeDeals: [ProductCluster] = []
    @State private var isLoadingLiveHome: Bool = false
    @State private var showAllCategories: Bool = false
    @State private var selectedCategory: BrowseCategory? = nil

    private let categoryColumns = [
        GridItem(.flexible(), spacing: 10),
        GridItem(.flexible(), spacing: 10),
        GridItem(.flexible(), spacing: 10)
    ]

    private var filteredDeals: [ProductCluster] {
        if appState.liveStoresMode && !liveHomeDeals.isEmpty {
            return liveHomeDeals
        }
        let all = appState.homeDealClusters
        switch selectedFilterID {
        case "all": return all
        case "steals": return Array(all.prefix(5))
        case "dairy":
            let filtered = all.filter { $0.category.lowercased().contains("dairy") || $0.category.lowercased().contains("egg") }
            return filtered.isEmpty ? all : filtered
        case "staples":
            let filtered = all.filter { $0.category.lowercased().contains("staple") || $0.category.lowercased().contains("oil") }
            return filtered.isEmpty ? all : filtered
        case "snacks":
            let filtered = all.filter { $0.category.lowercased().contains("snack") }
            return filtered.isEmpty ? all : filtered
        default: return all
        }
    }

    private var totalSpotlightSavingsPaise: Int {
        appState.homeDealClusters.prefix(5).reduce(0) { sum, cluster in
            let bestPrice = cluster.bestOffer?.pricePaise ?? 0
            let mrp = cluster.offers.map(\.mrpPaise).max() ?? bestPrice
            return sum + max(0, mrp - bestPrice)
        }
    }

    private var fastestEtaMinutes: Int {
        StoreID.allCases.map { store in
            appState.activePin.eta(for: store, baseMinutes: 10)
        }.min() ?? 9
    }

    var body: some View {
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 20) {
                botanicalHeader

                livePriceDropsBanner
                    .padding(.horizontal, 16)

                categoriesSection
                    .padding(.horizontal, 16)

                biggestSavingsSection

                liveStoresStrip
                    .padding(.horizontal, 16)
            }
            .padding(.bottom, appState.totalBasketItemCount > 0 ? 168 : 108)
        }
        .background(AppTheme.groupedBackground.ignoresSafeArea())
        .ignoresSafeArea(edges: .top)
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(2.8))
                withAnimation(.easeInOut(duration: 0.25)) {
                    hintIndex = (hintIndex + 1) % rotatingSearchPrompts.count
                }
            }
        }
        .task(id: "\(appState.liveStoresMode)-\(selectedFilterID)-\(appState.activePin.pincode)") {
            await loadLiveHomeDealsIfNeeded()
        }
        .sheet(isPresented: $showAllCategories) {
            CategoriesDirectoryView { category in
                showAllCategories = false
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) {
                    selectedCategory = category
                }
            }
            .environment(appState)
        }
        .fullScreenCover(item: $selectedCategory) { category in
            CategoryDetailView(category: category)
                .environment(appState)
        }
    }

    private func loadLiveHomeDealsIfNeeded() async {
        guard appState.liveStoresMode else {
            liveHomeDeals = []
            return
        }
        isLoadingLiveHome = true
        defer { isLoadingLiveHome = false }
        let query: String
        switch selectedFilterID {
        case "steals": query = "atta"
        case "fresh": query = "tomato onion"
        case "dairy": query = "amul milk"
        case "staples": query = "basmati rice"
        case "snacks": query = "maggi chips"
        default: query = "milk"
        }
        let outcome = await appState.sharedCore.searchLive(query: query, pin: appState.activePin)
        if outcome.usedSharedCore && !outcome.clusters.isEmpty {
            liveHomeDeals = outcome.clusters.sorted { $0.maxSavingsPaise > $1.maxSavingsPaise }
        }
    }

    private var botanicalHeader: some View {
        ZStack(alignment: .topTrailing) {
            LinearGradient(
                colors: [AppTheme.heroStart, AppTheme.heroMid, AppTheme.heroEnd],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )

            // Delicate leaf contour overlay
            Canvas { ctx, size in
                let leafColor = Color.white.opacity(0.08)
                var leaf = Path()
                leaf.move(to: CGPoint(x: size.width * 0.78, y: size.height * 0.04))
                leaf.addCurve(
                    to: CGPoint(x: size.width * 0.80, y: size.height * 0.64),
                    control1: CGPoint(x: size.width * 0.99, y: size.height * 0.18),
                    control2: CGPoint(x: size.width * 1.02, y: size.height * 0.48)
                )
                leaf.addCurve(
                    to: CGPoint(x: size.width * 0.78, y: size.height * 0.04),
                    control1: CGPoint(x: size.width * 0.66, y: size.height * 0.44),
                    control2: CGPoint(x: size.width * 0.67, y: size.height * 0.18)
                )
                ctx.stroke(leaf, with: .color(leafColor), lineWidth: 1.8)
            }
            .allowsHitTesting(false)

            VStack(alignment: .leading, spacing: 12) {
                // Top brand & locality row
                HStack(spacing: 10) {
                    Button {
                        appState.showPinSheet = true
                    } label: {
                        HStack(spacing: 10) {
                            ZStack {
                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                    .fill(Color.white.opacity(0.18))
                                    .frame(width: 38, height: 38)
                                Image(systemName: "basket.fill")
                                    .font(.system(size: 17, weight: .semibold))
                                    .foregroundStyle(.white)
                            }
                            VStack(alignment: .leading, spacing: 1) {
                                Text("SmartSaver")
                                    .font(.headline.weight(.bold))
                                    .foregroundStyle(.white)
                                HStack(spacing: 3) {
                                    Image(systemName: "mappin.and.ellipse")
                                        .font(.caption2)
                                        .foregroundStyle(Color(red: 167 / 255, green: 243 / 255, blue: 208 / 255))
                                    Text("\(appState.activePin.area) · \(appState.activePin.pincode)")
                                        .font(.caption.weight(.medium))
                                        .foregroundStyle(.white.opacity(0.92))
                                        .lineLimit(1)
                                    Image(systemName: "chevron.down")
                                        .font(.system(size: 10, weight: .bold))
                                        .foregroundStyle(.white.opacity(0.85))
                                }
                            }
                        }
                    }
                    .buttonStyle(.plain)

                    Spacer()

                    Button {
                        appState.toggleLiveStoresMode()
                    } label: {
                        HStack(spacing: 5) {
                            LivePulseDot(
                                color: appState.liveStoresMode ? Color(red: 74 / 255, green: 222 / 255, blue: 128 / 255) : Color(red: 251 / 255, green: 191 / 255, blue: 36 / 255),
                                size: 6,
                                animate: appState.liveStoresMode
                            )
                            Text(appState.liveStoresMode ? "Live" : "Demo")
                                .font(.caption2.weight(.bold))
                                .foregroundStyle(.white)
                        }
                        .padding(.horizontal, 9)
                        .padding(.vertical, 5)
                        .background(Color.white.opacity(0.16), in: Capsule())
                        .overlay(Capsule().strokeBorder(Color.white.opacity(0.24), lineWidth: 1))
                    }
                    .buttonStyle(BouncyButtonStyle())

                    Button {
                        appState.selectedTab = .accounts
                    } label: {
                        Image(systemName: "person.fill")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(.white)
                            .frame(width: 34, height: 34)
                            .background(Color.white.opacity(0.16), in: Circle())
                            .overlay(Circle().strokeBorder(Color.white.opacity(0.24), lineWidth: 1))
                    }
                    .buttonStyle(BouncyButtonStyle())
                }

                // Fastest ETA + 4 mini store emblems
                HStack(spacing: 6) {
                    Image(systemName: "bolt.fill")
                        .font(.caption2)
                        .foregroundStyle(Color(red: 253 / 255, green: 224 / 255, blue: 71 / 255))
                    Text("Fastest \(fastestEtaMinutes) min · Comparing 4 stores")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.white)
                    HStack(spacing: 3) {
                        ForEach(StoreID.allCases) { store in
                            StoreLogo(store: store, size: 14)
                        }
                    }
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(Color.white.opacity(0.14), in: Capsule())
                .overlay(Capsule().strokeBorder(Color.white.opacity(0.18), lineWidth: 1))

                // Floating Pill Search Bar with rotating placeholder
                Button {
                    appState.openCompare(query: "")
                } label: {
                    HStack(spacing: 10) {
                        Image(systemName: "magnifyingglass")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(AppTheme.emerald)
                        HStack(spacing: 4) {
                            Text("Search")
                                .foregroundStyle(.secondary)
                            Text(rotatingSearchPrompts[hintIndex])
                                .fontWeight(.medium)
                                .foregroundStyle(AppTheme.slate)
                                .id(hintIndex)
                                .transition(.asymmetric(
                                    insertion: .move(edge: .bottom).combined(with: .opacity),
                                    removal: .move(edge: .top).combined(with: .opacity)
                                ))
                        }
                        .font(.subheadline)
                        Spacer()
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 13)
                    .background(colorScheme == .dark ? AppTheme.cardBackground : .white, in: Capsule())
                    .shadow(color: .black.opacity(0.12), radius: 8, y: 4)
                }
                .buttonStyle(BouncyButtonStyle(scale: 0.985))

                // Horizontal quick-filter strip
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(homeQuickFilters) { filter in
                            let selected = selectedFilterID == filter.id
                            Button {
                                withAnimation(.spring(response: 0.25, dampingFraction: 0.8)) {
                                    selectedFilterID = filter.id
                                }
                            } label: {
                                HStack(spacing: 5) {
                                    Image(systemName: filter.icon)
                                        .font(.caption2.weight(.semibold))
                                    Text(filter.label)
                                        .font(.caption.weight(selected ? .bold : .medium))
                                }
                                .foregroundStyle(selected ? Color(red: 0 / 255, green: 91 / 255, blue: 60 / 255) : .white)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 7)
                                .background(selected ? Color.white : Color.white.opacity(0.14), in: Capsule())
                            }
                            .buttonStyle(BouncyButtonStyle())
                        }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 58)
            .padding(.bottom, 18)
        }
        .clipShape(UnevenRoundedRectangle(bottomLeadingRadius: 28, bottomTrailingRadius: 28))
    }

    private var livePriceDropsBanner: some View {
        Button {
            appState.openCompare(query: "atta")
        } label: {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Live Price Drops")
                        .font(.title3.weight(.bold))
                        .foregroundStyle(.white)
                    Text("Save up to \(Currency.formatPaiseCompact(totalSpotlightSavingsPaise)) on today's essentials across 4 stores")
                        .font(.caption)
                        .foregroundStyle(.white.opacity(0.88))
                        .multilineTextAlignment(.leading)

                    HStack(spacing: 5) {
                        Text("Explore Steals")
                            .font(.caption.weight(.bold))
                        Image(systemName: "arrow.right")
                            .font(.caption2.weight(.bold))
                    }
                    .foregroundStyle(AppTheme.marigoldInk)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 7)
                    .background(AppTheme.marigold, in: Capsule())
                    .padding(.top, 2)
                }

                Spacer(minLength: 4)

                VStack(spacing: 8) {
                    Text("UP TO\n32% OFF")
                        .font(.caption2.weight(.heavy))
                        .multilineTextAlignment(.center)
                        .foregroundStyle(AppTheme.marigoldInk)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 7)
                        .background(AppTheme.marigold, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    HStack(spacing: 4) {
                        ForEach(StoreID.allCases) { store in
                            StoreLogo(store: store, size: 17)
                        }
                    }
                }
            }
            .padding(16)
            .background(
                LinearGradient(
                    colors: [AppTheme.heroStart, AppTheme.heroMid, AppTheme.heroEnd],
                    startPoint: .leading,
                    endPoint: .trailing
                ),
                in: RoundedRectangle(cornerRadius: 22, style: .continuous)
            )
            .shadow(color: AppTheme.heroStart.opacity(0.24), radius: 10, y: 4)
        }
        .buttonStyle(BouncyButtonStyle(scale: 0.98))
    }

    private var categoriesSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Shop by Category")
                    .font(.title3.weight(.bold))
                    .foregroundStyle(AppTheme.slate)
                Spacer()
                Button {
                    showAllCategories = true
                } label: {
                    HStack(spacing: 3) {
                        Text("See All")
                            .font(.caption.weight(.semibold))
                        Image(systemName: "arrow.right")
                            .font(.caption2.weight(.bold))
                    }
                    .foregroundStyle(AppTheme.emerald)
                }
                .buttonStyle(.plain)
            }

            LazyVGrid(columns: categoryColumns, spacing: 10) {
                ForEach(CategoryCatalog.homePrimarySix) { category in
                    CategoryPhotoTile(category: category) {
                        selectedCategory = category
                    }
                }
            }
        }
    }

    private var biggestSavingsSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Biggest Savings Near You")
                        .font(.title3.weight(.bold))
                        .foregroundStyle(AppTheme.slate)
                    Text("Live lowest prices across 4 stores")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer()
                Button {
                    appState.openCompare(query: "")
                } label: {
                    HStack(spacing: 3) {
                        Text("Deals")
                            .font(.caption.weight(.semibold))
                        Image(systemName: "arrow.right")
                            .font(.caption2.weight(.bold))
                    }
                    .foregroundStyle(AppTheme.emerald)
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 16)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 12) {
                    ForEach(filteredDeals) { cluster in
                        dealCard(cluster)
                    }
                }
                .padding(.horizontal, 16)
            }
        }
    }

    private func dealCard(_ cluster: ProductCluster) -> some View {
        let best = cluster.bestOffer
        let bestPrice = best?.pricePaise ?? 0
        let mrp = best?.mrpPaise ?? bestPrice
        let savings = max(0, mrp - bestPrice)
        let qty = appState.quantity(for: cluster.id)

        return VStack(alignment: .leading, spacing: 8) {
            ZStack(alignment: .topLeading) {
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(
                        LinearGradient(
                            colors: [AppTheme.emeraldSoft, AppTheme.nestedSurface],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                    )
                    .frame(height: 80)

                if savings > 0 {
                    Text("SAVE \(Currency.formatPaiseCompact(savings))")
                        .font(.system(size: 10, weight: .heavy))
                        .monospacedDigit()
                        .foregroundStyle(AppTheme.savingsText)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 3)
                        .background(AppTheme.cardBackground.opacity(0.92), in: Capsule())
                        .padding(7)
                }

                Text(String(cluster.brand.prefix(2)).uppercased())
                    .font(.headline.weight(.bold))
                    .foregroundStyle(AppTheme.emerald)
                    .frame(width: 40, height: 40)
                    .background(AppTheme.emerald.opacity(0.14), in: Circle())
                    .frame(maxWidth: .infinity, maxHeight: 80, alignment: .bottom)
                    .padding(.bottom, 8)
            }
            .onTapGesture {
                appState.openCompare(query: cluster.brand)
            }

            VStack(alignment: .leading, spacing: 2) {
                Text(cluster.displayTitle)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(AppTheme.slate)
                    .lineLimit(2)
                    .frame(height: 36, alignment: .topLeading)
                Text(cluster.packSummary)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            if let best {
                HStack(spacing: 5) {
                    StoreBadge(store: best.store, mode: .adaptive, logoSize: 16, showContainer: false)
                    Spacer(minLength: 2)
                    Text("\(best.etaMinutes)m")
                        .font(.caption2.weight(.semibold))
                        .monospacedDigit()
                        .foregroundStyle(.secondary)
                }
            }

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
                Spacer(minLength: 4)
                QuantityStepper(
                    quantity: qty,
                    onIncrement: { appState.addToBasket(cluster) },
                    onDecrement: { appState.updateQuantity(for: cluster.id, delta: -1) }
                )
            }
        }
        .padding(10)
        .frame(width: 174)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .strokeBorder(AppTheme.subtleBorder, lineWidth: 1)
        )
    }

    private var liveStoresStrip: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Live Stores at \(appState.activePin.area)")
                .font(.headline.weight(.bold))
                .foregroundStyle(AppTheme.slate)

            HStack(spacing: 8) {
                ForEach(StoreID.allCases) { store in
                    let eta = appState.activePin.eta(for: store, baseMinutes: 10)
                    Button {
                        appState.openCompare(query: "")
                    } label: {
                        VStack(spacing: 5) {
                            StoreLogo(store: store, size: 28)
                            Text(store.displayName)
                                .font(.caption2.weight(.semibold))
                                .foregroundStyle(AppTheme.slate)
                                .lineLimit(1)
                            Text("\(eta) min")
                                .font(.caption2.weight(.bold))
                                .monospacedDigit()
                                .foregroundStyle(AppTheme.savingsText)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 10)
                        .padding(.horizontal, 4)
                        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                        .overlay(
                            RoundedRectangle(cornerRadius: 16, style: .continuous)
                                .strokeBorder(AppTheme.subtleBorder, lineWidth: 1)
                        )
                    }
                    .buttonStyle(BouncyButtonStyle())
                }
            }
        }
    }
}
