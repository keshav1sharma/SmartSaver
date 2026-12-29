import SwiftUI
import UIKit

enum StoreBadgeMode {
    case logoAndName
    case logoOnly
    case adaptive
}

/// Crisp provider app emblem using the bundled official provider artwork with light/dark hairline border.
struct StoreLogo: View {
    let store: StoreID
    var size: CGFloat = 22
    @Environment(\.colorScheme) private var colorScheme

    private var assetName: String {
        switch store {
        case .blinkit: return "store_blinkit"
        case .zepto: return "store_zepto"
        case .instamart: return "store_instamart"
        case .bbnow: return "store_bbnow"
        }
    }

    var body: some View {
        let corner = size * 0.26
        Image(assetName)
            .resizable()
            .scaledToFill()
            .frame(width: size, height: size)
            .clipShape(RoundedRectangle(cornerRadius: corner, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: corner, style: .continuous)
                    .strokeBorder(
                        colorScheme == .dark ? Color.white.opacity(0.16) : Color.black.opacity(0.08),
                        lineWidth: 0.6
                    )
            )
            .accessibilityLabel(store.displayName)
    }
}

/// Shows provider logo + name, or collapses gracefully to logo-only when space is tight.
struct StoreBadge: View {
    let store: StoreID
    var compact: Bool = false
    var mode: StoreBadgeMode? = nil
    var logoSize: CGFloat = 19
    var showContainer: Bool = true
    var onDarkSurface: Bool = false

    private var resolvedMode: StoreBadgeMode {
        if let mode { return mode }
        return compact ? .logoOnly : .logoAndName
    }

    var body: some View {
        Group {
            switch resolvedMode {
            case .logoOnly:
                badgeContent(showText: false)
            case .logoAndName:
                badgeContent(showText: true)
            case .adaptive:
                ViewThatFits(in: .horizontal) {
                    badgeContent(showText: true)
                    badgeContent(showText: false)
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(store.displayName)
    }

    @ViewBuilder
    private func badgeContent(showText: Bool) -> some View {
        let fg: Color = onDarkSurface ? .white : AppTheme.slate
        let row = HStack(spacing: 6) {
            StoreLogo(store: store, size: logoSize)
            if showText {
                Text(store.displayName)
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(fg)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
            }
        }

        if showContainer {
            row
                .padding(.leading, 4)
                .padding(.trailing, showText ? 9 : 4)
                .padding(.vertical, 3)
                .background(
                    onDarkSurface ? Color.white.opacity(0.16) : AppTheme.nestedSurface,
                    in: Capsule()
                )
                .overlay(
                    Capsule()
                        .strokeBorder(onDarkSurface ? Color.white.opacity(0.22) : AppTheme.subtleBorder, lineWidth: 1)
                )
        } else {
            row
        }
    }
}

struct PillTag: View {
    let text: String
    var icon: String? = nil
    var foreground: Color = AppTheme.savingsText
    var background: Color = AppTheme.emeraldSoft

    var body: some View {
        HStack(spacing: 4) {
            if let icon {
                Image(systemName: icon)
                    .font(.system(size: 10, weight: .bold))
            }
            Text(text)
                .font(.caption2.weight(.bold))
                .lineLimit(1)
        }
        .foregroundStyle(foreground)
        .padding(.horizontal, 9)
        .padding(.vertical, 4)
        .background(background, in: Capsule())
        .fixedSize(horizontal: true, vertical: false)
    }
}

/// Subtle breathing dot for live store sync status.
struct LivePulseDot: View {
    let color: Color
    var size: CGFloat = 7
    var animate: Bool = true
    @State private var pulse = false

    var body: some View {
        ZStack {
            if animate {
                Circle()
                    .fill(color.opacity(pulse ? 0 : 0.5))
                    .frame(width: size, height: size)
                    .scaleEffect(pulse ? 2.1 : 0.9)
                    .animation(.easeOut(duration: 1.45).repeatForever(autoreverses: false), value: pulse)
            }
            Circle()
                .fill(color)
                .frame(width: size, height: size)
        }
        .frame(width: size * 2, height: size * 2)
        .onAppear { pulse = animate }
        .onChange(of: animate) { _, newValue in pulse = newValue }
    }
}

/// Lightweight tactile spring press style for cards and CTAs.
struct BouncyButtonStyle: ButtonStyle {
    var scale: CGFloat = 0.965

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? scale : 1)
            .animation(.spring(response: 0.24, dampingFraction: 0.72), value: configuration.isPressed)
    }
}

/// Morphing "+ Add" <-> "− N +" quantity stepper with spring animation & light haptic tick.
struct QuantityStepper: View {
    let quantity: Int
    let onIncrement: () -> Void
    let onDecrement: () -> Void
    var filledWhenZero: Bool = true

    var body: some View {
        Group {
            if quantity <= 0 {
                Button {
                    triggerHaptic()
                    withAnimation(.spring(response: 0.28, dampingFraction: 0.74)) {
                        onIncrement()
                    }
                } label: {
                    HStack(spacing: 4) {
                        Image(systemName: "plus")
                            .font(.caption.weight(.bold))
                        Text("Add")
                            .font(.subheadline.weight(.semibold))
                    }
                    .foregroundStyle(filledWhenZero ? .white : AppTheme.emerald)
                    .padding(.horizontal, 13)
                    .padding(.vertical, 7)
                    .background(
                        filledWhenZero ? AppTheme.emeraldStrong : AppTheme.cardBackground,
                        in: Capsule()
                    )
                    .overlay(
                        Capsule()
                            .strokeBorder(filledWhenZero ? Color.clear : AppTheme.emerald, lineWidth: 1.2)
                    )
                }
                .buttonStyle(BouncyButtonStyle())
                .transition(.scale(scale: 0.88).combined(with: .opacity))
            } else {
                HStack(spacing: 8) {
                    Button {
                        triggerHaptic()
                        withAnimation(.spring(response: 0.28, dampingFraction: 0.74)) {
                            onDecrement()
                        }
                    } label: {
                        Image(systemName: "minus")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(.white)
                            .frame(width: 26, height: 26)
                    }
                    .buttonStyle(.plain)

                    Text("\(quantity)")
                        .font(.subheadline.weight(.bold))
                        .monospacedDigit()
                        .foregroundStyle(.white)
                        .contentTransition(.numericText())
                        .frame(minWidth: 16)

                    Button {
                        triggerHaptic()
                        withAnimation(.spring(response: 0.28, dampingFraction: 0.74)) {
                            onIncrement()
                        }
                    } label: {
                        Image(systemName: "plus")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(.white)
                            .frame(width: 26, height: 26)
                    }
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 5)
                .padding(.vertical, 3)
                .background(AppTheme.emeraldStrong, in: Capsule())
                .transition(.scale(scale: 0.88).combined(with: .opacity))
            }
        }
        .animation(.spring(response: 0.28, dampingFraction: 0.75), value: quantity > 0)
    }

    private func triggerHaptic() {
        let generator = UIImpactFeedbackGenerator(style: .light)
        generator.impactOccurred()
    }
}

/// Floating Smart Basket summary bar hovering above the bottom dock.
struct FloatingBasketBar: View {
    let itemCount: Int
    let bestTotalPaise: Int
    let savingsPaise: Int
    let bestStore: StoreID?
    let onTap: () -> Void

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 10) {
                if let bestStore {
                    StoreLogo(store: bestStore, size: 26)
                        .padding(4)
                        .background(Color.white.opacity(0.16), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                } else {
                    Image(systemName: "basket.fill")
                        .foregroundStyle(.white)
                        .frame(width: 32, height: 32)
                        .background(Color.white.opacity(0.18), in: Circle())
                }

                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 5) {
                        Text("\(itemCount) item\(itemCount == 1 ? "" : "s")")
                            .font(.subheadline.weight(.bold))
                            .monospacedDigit()
                        if bestTotalPaise > 0 {
                            Text("·")
                                .opacity(0.75)
                            Text("Best \(Currency.formatPaiseCompact(bestTotalPaise))")
                                .font(.subheadline.weight(.bold))
                                .monospacedDigit()
                                .contentTransition(.numericText())
                        }
                    }
                    .foregroundStyle(.white)

                    if savingsPaise > 0 {
                        Text("Save \(Currency.formatPaiseCompact(savingsPaise))")
                            .font(.caption2.weight(.heavy))
                            .monospacedDigit()
                            .foregroundStyle(Color(red: 6 / 255, green: 95 / 255, blue: 70 / 255))
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2)
                            .background(Color(red: 220 / 255, green: 252 / 255, blue: 231 / 255), in: Capsule())
                    }
                }

                Spacer()

                HStack(spacing: 4) {
                    Text("Basket")
                        .font(.caption.weight(.bold))
                    Image(systemName: "arrow.right")
                        .font(.caption2.weight(.bold))
                }
                .foregroundStyle(Color(red: 0 / 255, green: 91 / 255, blue: 60 / 255))
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(.white, in: Capsule())
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .background(
                LinearGradient(
                    colors: [AppTheme.heroStart, AppTheme.heroEnd],
                    startPoint: .leading,
                    endPoint: .trailing
                ),
                in: Capsule()
            )
            .shadow(color: Color.black.opacity(0.18), radius: 14, y: 6)
        }
        .buttonStyle(BouncyButtonStyle(scale: 0.98))
        .padding(.horizontal, 16)
    }
}
