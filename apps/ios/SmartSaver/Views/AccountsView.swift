import SwiftUI

struct AccountsView: View {
    @Environment(AppState.self) private var appState
    @State private var draftBackendURL: String = ""

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    privacyBanner
                    backendStatusCard

                    Text("Connected Stores")
                        .font(.headline)
                        .padding(.top, 4)

                    ForEach(StoreID.allCases) { store in
                        storeAccountCard(store)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
            }
            .background(AppTheme.groupedBackground)
            .navigationTitle("Accounts")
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
                    }
                }
            }
        }
    }

    private var privacyBanner: some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: "lock.shield.fill")
                .font(.title3)
                .foregroundStyle(AppTheme.emerald)
            VStack(alignment: .leading, spacing: 3) {
                Text("On-Device Credential Isolation")
                    .font(.subheadline.weight(.semibold))
                Text("Store cookies, auth tokens, delivery addresses, and cart quotes stay strictly on this iPhone. Only public catalog match requests reach SmartSaver.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.emeraldSoft, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private var backendStatusCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Backend Control Plane")
                    .font(.subheadline.weight(.semibold))
                Spacer()
                switch appState.backendState {
                case .checking:
                    PillTag(text: "Checking...", foreground: .secondary, background: Color(.tertiarySystemFill))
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
                    .background(AppTheme.groupedBackground, in: RoundedRectangle(cornerRadius: 10, style: .continuous))

                Button("Save") {
                    Task { await appState.updateBackendBaseURL(draftBackendURL) }
                }
                .font(.caption.weight(.semibold))
                .foregroundStyle(.white)
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(AppTheme.emerald, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            }

            HStack(spacing: 16) {
                metricColumn(title: "Engine", value: appState.sharedCore.isSharedCoreLinked ? "KMP Live" : "Swift")
                metricColumn(title: "Configs", value: appState.remoteConfigCount > 0 ? "\(appState.remoteConfigCount) remote" : "\(appState.configs.count) bundled")
                metricColumn(title: "Mode", value: appState.liveStoresMode ? "Live Stores" : "Demo")
            }
        }
        .padding(14)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private func metricColumn(title: String, value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text(value)
                .font(.caption.weight(.semibold))
                .monospacedDigit()
                .lineLimit(1)
                .minimumScaleFactor(0.85)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func storeAccountCard(_ store: StoreID) -> some View {
        let account = appState.accounts[store] ?? StoreAccountState(store: store)
        let config = appState.configs[store] ?? ProviderConfigData.config(for: store)

        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                StoreBadge(store: store)
                VStack(alignment: .leading, spacing: 1) {
                    Text(account.isConnected ? "Connected on-device" : "Guest mode")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(account.isConnected ? AppTheme.emerald : .secondary)
                    Text("Transfer: \(config.capabilities.cartTransferMode.replacingOccurrences(of: "_", with: " "))")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
                Spacer()
                Button {
                    appState.toggleConnection(for: store)
                } label: {
                    Text(account.isConnected ? "Disconnect" : "Connect")
                        .font(.caption.weight(.semibold))
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .foregroundStyle(account.isConnected ? AppTheme.danger : AppTheme.emerald)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(
                            account.isConnected ? AppTheme.danger.opacity(0.12) : AppTheme.emeraldSoft,
                            in: Capsule()
                        )
                }
                .buttonStyle(.plain)
            }

            Divider()

            Toggle(isOn: Binding(
                get: { appState.accounts[store]?.membershipActive ?? false },
                set: { _ in appState.toggleMembership(for: store) }
            )) {
                VStack(alignment: .leading, spacing: 1) {
                    Text("Free Delivery Membership")
                        .font(.subheadline)
                    Text("Waives delivery and small-cart fees")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
            }

            Toggle(isOn: Binding(
                get: { (appState.accounts[store]?.walletCreditPaise ?? 0) > 0 },
                set: { _ in appState.toggleWalletCredit(for: store) }
            )) {
                VStack(alignment: .leading, spacing: 1) {
                    Text("Apply ₹25 Wallet Credit")
                        .font(.subheadline)
                    Text("Simulated on-device wallet balance")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
            }
        }
        .padding(14)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}
