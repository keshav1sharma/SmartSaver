import SwiftUI

struct AccountsView: View {
    @Environment(AppState.self) private var appState
    @State private var draftBackendURL: String = ""

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    appearanceCard
                    privacyBanner
                    backendStatusCard

                    Text("Connected Stores")
                        .font(.headline.weight(.bold))
                        .foregroundStyle(AppTheme.slate)
                        .padding(.top, 2)

                    ForEach(StoreID.allCases) { store in
                        storeAccountCard(store)
                    }

                    deliveryPinQuickCard
                }
                .padding(.horizontal, 16)
                .padding(.top, 12)
                .padding(.bottom, 112)
            }
            .background(AppTheme.groupedBackground)
            .navigationTitle("Store Accounts")
            .navigationBarTitleDisplayMode(.inline)
            .onAppear {
                if draftBackendURL.isEmpty {
                    draftBackendURL = appState.backendBaseURL
                }
            }
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        Task { await appState.refreshBackendStatus() }
                    } label: {
                        Image(systemName: "arrow.clockwise")
                            .foregroundStyle(AppTheme.emerald)
                    }
                }
            }
        }
    }

    private var appearanceCard: some View {
        HStack(spacing: 4) {
            ForEach(AppColorScheme.allCases) { scheme in
                let isSelected = appState.colorSchemePreference == scheme
                Button {
                    withAnimation(.spring(response: 0.25, dampingFraction: 0.8)) {
                        appState.colorSchemePreference = scheme
                    }
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: scheme.iconName)
                            .font(.caption.weight(.semibold))
                        Text(scheme.label)
                            .font(.caption.weight(.semibold))
                    }
                    .foregroundStyle(isSelected ? AppTheme.savingsText : .secondary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 9)
                    .background(isSelected ? AppTheme.cardBackground : Color.clear, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 11, style: .continuous)
                            .strokeBorder(isSelected ? AppTheme.emerald : Color.clear, lineWidth: 1)
                    )
                }
                .buttonStyle(.plain)
            }
        }
        .padding(4)
        .background(AppTheme.nestedSurface, in: RoundedRectangle(cornerRadius: 15, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 15, style: .continuous).strokeBorder(AppTheme.subtleBorder, lineWidth: 1))
    }

    private var privacyBanner: some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: "checkmark.shield.fill")
                .font(.title2)
                .foregroundStyle(AppTheme.emerald)
            VStack(alignment: .leading, spacing: 3) {
                Text("100% On-Device Privacy")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(AppTheme.savingsText)
                Text("Store cookies, auth tokens, delivery addresses, and cart quotes stay strictly on your phone.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.emeraldSoft, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(AppTheme.subtleBorder, lineWidth: 1))
    }

    private var backendStatusCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Match & Config Server")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(AppTheme.slate)
                Spacer()
                switch appState.backendState {
                case .checking:
                    PillTag(text: "Checking...", foreground: .secondary, background: AppTheme.nestedSurface)
                case .online(let db):
                    PillTag(text: "Online · DB \(db)", icon: "checkmark.circle.fill")
                case .offline:
                    PillTag(text: "Offline Fallback", icon: "wifi.slash", foreground: AppTheme.amber, background: AppTheme.amberSoft)
                }
            }

            HStack(spacing: 8) {
                TextField("http://127.0.0.1:8000", text: $draftBackendURL)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .keyboardType(.URL)
                    .font(.caption)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 8)
                    .background(AppTheme.nestedSurface, in: RoundedRectangle(cornerRadius: 10, style: .continuous))

                Button("Save") {
                    Task { await appState.updateBackendBaseURL(draftBackendURL) }
                }
                .font(.caption.weight(.bold))
                .foregroundStyle(.white)
                .padding(.horizontal, 13)
                .padding(.vertical, 8)
                .background(AppTheme.emeraldStrong, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                .buttonStyle(BouncyButtonStyle())
            }

            HStack(spacing: 16) {
                metricColumn(title: "Engine", value: appState.sharedCore.isSharedCoreLinked ? "KMP Live" : "Swift")
                metricColumn(title: "Configs", value: appState.remoteConfigCount > 0 ? "\(appState.remoteConfigCount) remote" : "\(appState.configs.count) bundled")
                metricColumn(title: "Mode", value: appState.liveStoresMode ? "Live Stores" : "Demo")
            }
        }
        .padding(14)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(AppTheme.subtleBorder, lineWidth: 1))
    }

    private func metricColumn(title: String, value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text(value)
                .font(.caption.weight(.semibold))
                .monospacedDigit()
                .foregroundStyle(AppTheme.slate)
                .lineLimit(1)
                .minimumScaleFactor(0.85)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func storeAccountCard(_ store: StoreID) -> some View {
        let account = appState.accounts[store] ?? StoreAccountState(store: store)
        let config = appState.configs[store] ?? ProviderConfigData.config(for: store)

        return VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 12) {
                StoreLogo(store: store, size: 38)
                VStack(alignment: .leading, spacing: 2) {
                    Text(store.displayName)
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(AppTheme.slate)
                    HStack(spacing: 6) {
                        Text(account.isConnected ? "Connected" : "Guest mode")
                            .font(.caption2.weight(.bold))
                            .foregroundStyle(account.isConnected ? AppTheme.savingsText : .secondary)
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2)
                            .background(account.isConnected ? AppTheme.emeraldSoft : AppTheme.nestedSurface, in: Capsule())
                        Text(config.capabilities.cartTransferMode.replacingOccurrences(of: "_", with: " "))
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                }
                Spacer()
                Button {
                    appState.toggleConnection(for: store)
                } label: {
                    Text(account.isConnected ? "Disconnect" : "Connect")
                        .font(.caption.weight(.bold))
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .foregroundStyle(account.isConnected ? AppTheme.danger : AppTheme.savingsText)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(
                            account.isConnected ? AppTheme.danger.opacity(0.12) : AppTheme.emeraldSoft,
                            in: Capsule()
                        )
                }
                .buttonStyle(BouncyButtonStyle())
            }

            Divider().overlay(AppTheme.subtleBorder)

            Toggle(isOn: Binding(
                get: { appState.accounts[store]?.membershipActive ?? false },
                set: { _ in appState.toggleMembership(for: store) }
            )) {
                VStack(alignment: .leading, spacing: 1) {
                    Text("Free Delivery Membership")
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(AppTheme.slate)
                    Text("Waives delivery and small-cart fees")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
            }
            .tint(AppTheme.emeraldStrong)

            Toggle(isOn: Binding(
                get: { (appState.accounts[store]?.walletCreditPaise ?? 0) > 0 },
                set: { _ in appState.toggleWalletCredit(for: store) }
            )) {
                VStack(alignment: .leading, spacing: 1) {
                    Text("Apply ₹25 Wallet Credit")
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(AppTheme.slate)
                    Text("Simulated on-device wallet balance")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
            }
            .tint(AppTheme.emeraldStrong)
        }
        .padding(14)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(AppTheme.subtleBorder, lineWidth: 1))
    }

    private var deliveryPinQuickCard: some View {
        Button {
            appState.showPinSheet = true
        } label: {
            HStack(spacing: 12) {
                Image(systemName: "mappin.and.ellipse")
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(AppTheme.emerald)
                    .frame(width: 44, height: 44)
                    .background(AppTheme.emeraldSoft, in: RoundedRectangle(cornerRadius: 13, style: .continuous))

                VStack(alignment: .leading, spacing: 2) {
                    Text("Delivery Pin")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(AppTheme.slate)
                    Text("\(appState.activePin.area), \(appState.activePin.pincode)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer()
                HStack(spacing: 3) {
                    Text("Change Pin")
                        .font(.caption.weight(.bold))
                    Image(systemName: "arrow.right")
                        .font(.caption2.weight(.bold))
                }
                .foregroundStyle(AppTheme.emerald)
            }
            .padding(14)
            .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(AppTheme.subtleBorder, lineWidth: 1))
        }
        .buttonStyle(BouncyButtonStyle())
    }
}
