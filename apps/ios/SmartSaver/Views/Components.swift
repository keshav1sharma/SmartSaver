import SwiftUI

struct StoreBadge: View {
    let store: StoreID
    var compact: Bool = false

    var body: some View {
        Text(compact ? store.shortCode : store.displayName)
            .font(.system(size: compact ? 11 : 12, weight: .bold))
            .lineLimit(1)
            .foregroundStyle(AppTheme.storeForeground(store))
            .padding(.horizontal, compact ? 7 : 9)
            .padding(.vertical, 4)
            .background(AppTheme.storeColor(store), in: Capsule())
            .fixedSize(horizontal: true, vertical: false)
    }
}

struct PillTag: View {
    let text: String
    var icon: String? = nil
    var foreground: Color = AppTheme.emerald
    var background: Color = AppTheme.emeraldSoft

    var body: some View {
        HStack(spacing: 4) {
            if let icon {
                Image(systemName: icon)
                    .font(.system(size: 10, weight: .semibold))
            }
            Text(text)
                .font(.caption2.weight(.semibold))
                .lineLimit(1)
        }
        .foregroundStyle(foreground)
        .padding(.horizontal, 8)
        .padding(.vertical, 4)
        .background(background, in: Capsule())
        .fixedSize(horizontal: true, vertical: false)
    }
}

struct QuantityStepper: View {
    let quantity: Int
    let onIncrement: () -> Void
    let onDecrement: () -> Void

    var body: some View {
        if quantity <= 0 {
            Button(action: onIncrement) {
                HStack(spacing: 4) {
                    Image(systemName: "plus")
                        .font(.caption.weight(.bold))
                    Text("Add")
                        .font(.subheadline.weight(.semibold))
                }
                .foregroundStyle(.white)
                .padding(.horizontal, 14)
                .padding(.vertical, 7)
                .background(AppTheme.emerald, in: Capsule())
            }
            .buttonStyle(.plain)
        } else {
            HStack(spacing: 10) {
                Button(action: onDecrement) {
                    Image(systemName: "minus")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(AppTheme.emerald)
                        .frame(width: 26, height: 26)
                        .background(AppTheme.emeraldSoft, in: Circle())
                }
                .buttonStyle(.plain)

                Text("\(quantity)")
                    .font(.subheadline.weight(.bold))
                    .monospacedDigit()
                    .frame(minWidth: 16)

                Button(action: onIncrement) {
                    Image(systemName: "plus")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(.white)
                        .frame(width: 26, height: 26)
                        .background(AppTheme.emerald, in: Circle())
                }
                .buttonStyle(.plain)
            }
        }
    }
}
