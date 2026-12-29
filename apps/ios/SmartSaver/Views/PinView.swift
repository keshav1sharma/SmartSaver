import SwiftUI

struct PinView: View {
    @Environment(AppState.self) private var appState
    @Environment(\.dismiss) private var dismiss
    @State private var customPincode: String = ""
    @State private var showError: Bool = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    activePinCard

                    customPincodeCard

                    Text("Popular Indian Localities")
                        .font(.headline)
                        .padding(.top, 4)

                    ForEach(ProviderConfigData.localities) { locality in
                        localityRow(locality)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
            }
            .background(AppTheme.groupedBackground)
            .navigationTitle("Delivery Pin")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") {
                        dismiss()
                    }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(AppTheme.emerald)
                }
            }
        }
    }

    private var activePinCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Image(systemName: "location.circle.fill")
                    .font(.title2)
                    .foregroundStyle(AppTheme.emerald)
                VStack(alignment: .leading, spacing: 2) {
                    Text(appState.activePin.area)
                        .font(.headline)
                    Text("\(appState.activePin.city) · \(appState.activePin.pincode)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer()
                PillTag(text: "Active", icon: "checkmark")
            }

            HStack(spacing: 8) {
                ForEach(StoreID.allCases) { store in
                    VStack(spacing: 4) {
                        StoreLogo(store: store, size: 22)
                        Text("\(appState.activePin.eta(for: store, baseMinutes: 11))m")
                            .font(.caption.weight(.bold))
                            .monospacedDigit()
                            .foregroundStyle(AppTheme.slate)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .background(AppTheme.nestedSurface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
            }
        }
        .padding(14)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private var customPincodeCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Custom Pincode")
                .font(.subheadline.weight(.semibold))
            HStack(spacing: 10) {
                TextField("Enter 6-digit Indian pincode", text: $customPincode)
                    .keyboardType(.numberPad)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 10)
                    .background(AppTheme.groupedBackground, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                    .onChange(of: customPincode) { _, newValue in
                        showError = false
                        let filtered = newValue.filter(\.isNumber)
                        if filtered.count > 6 {
                            customPincode = String(filtered.prefix(6))
                        } else if filtered != newValue {
                            customPincode = filtered
                        }
                    }

                Button("Apply") {
                    if appState.applyCustomPincode(customPincode) {
                        showError = false
                        customPincode = ""
                    } else {
                        showError = true
                    }
                }
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(.white)
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
                .background(AppTheme.emerald, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            }

            if showError {
                Text("Please enter a valid 6-digit pincode.")
                    .font(.caption)
                    .foregroundStyle(AppTheme.danger)
            }
        }
        .padding(14)
        .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private func localityRow(_ locality: LocalityPin) -> some View {
        let isSelected = appState.activePin.pincode == locality.pincode
        return Button {
            appState.selectPin(locality)
            appState.showToast("Switched to \(locality.area) (\(locality.pincode))")
        } label: {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(locality.area)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.primary)
                    Text("\(locality.city) · \(locality.pincode)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer()
                if isSelected {
                    Image(systemName: "checkmark.circle.fill")
                        .foregroundStyle(AppTheme.emerald)
                } else {
                    Text("Select")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(AppTheme.emerald)
                }
            }
            .padding(14)
            .background(AppTheme.cardBackground, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .strokeBorder(isSelected ? AppTheme.emerald.opacity(0.6) : .clear, lineWidth: 1.5)
            )
        }
        .buttonStyle(.plain)
    }
}
