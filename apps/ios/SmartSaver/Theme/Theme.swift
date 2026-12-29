import SwiftUI
import UIKit

enum AppColorScheme: String, CaseIterable, Identifiable {
    case system
    case light
    case dark

    var id: String { rawValue }

    var label: String {
        switch self {
        case .system: return "System"
        case .light: return "Light"
        case .dark: return "Dark"
        }
    }

    var iconName: String {
        switch self {
        case .system: return "circle.lefthalf.filled"
        case .light: return "sun.max.fill"
        case .dark: return "moon.fill"
        }
    }

    var preferredColorScheme: ColorScheme? {
        switch self {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }
}

private func adaptiveColor(light: UIColor, dark: UIColor) -> Color {
    Color(UIColor { traits in
        traits.userInterfaceStyle == .dark ? dark : light
    })
}

enum AppTheme {
    // Primary botanical emerald tokens
    static let emerald = adaptiveColor(
        light: UIColor(red: 0 / 255, green: 107 / 255, blue: 71 / 255, alpha: 1),
        dark: UIColor(red: 52 / 255, green: 211 / 255, blue: 153 / 255, alpha: 1)
    )
    static let emeraldStrong = Color(red: 0 / 255, green: 107 / 255, blue: 71 / 255)
    static let emeraldSoft = adaptiveColor(
        light: UIColor(red: 233 / 255, green: 251 / 255, blue: 242 / 255, alpha: 1),
        dark: UIColor(red: 14 / 255, green: 53 / 255, blue: 36 / 255, alpha: 1)
    )
    static let savingsText = adaptiveColor(
        light: UIColor(red: 4 / 255, green: 120 / 255, blue: 87 / 255, alpha: 1),
        dark: UIColor(red: 94 / 255, green: 234 / 255, blue: 212 / 255, alpha: 1)
    )

    // Hero atmospheric botanical gradients
    static let heroStart = adaptiveColor(
        light: UIColor(red: 0 / 255, green: 91 / 255, blue: 60 / 255, alpha: 1),
        dark: UIColor(red: 8 / 255, green: 45 / 255, blue: 30 / 255, alpha: 1)
    )
    static let heroMid = adaptiveColor(
        light: UIColor(red: 5 / 255, green: 117 / 255, blue: 79 / 255, alpha: 1),
        dark: UIColor(red: 13 / 255, green: 68 / 255, blue: 46 / 255, alpha: 1)
    )
    static let heroEnd = adaptiveColor(
        light: UIColor(red: 20 / 255, green: 148 / 255, blue: 103 / 255, alpha: 1),
        dark: UIColor(red: 17 / 255, green: 94 / 255, blue: 63 / 255, alpha: 1)
    )

    // Surfaces & borders
    static let groupedBackground = adaptiveColor(
        light: UIColor(red: 245 / 255, green: 250 / 255, blue: 246 / 255, alpha: 1),
        dark: UIColor(red: 11 / 255, green: 18 / 255, blue: 14 / 255, alpha: 1)
    )
    static let cardBackground = adaptiveColor(
        light: UIColor.white,
        dark: UIColor(red: 20 / 255, green: 31 / 255, blue: 25 / 255, alpha: 1)
    )
    static let nestedSurface = adaptiveColor(
        light: UIColor(red: 241 / 255, green: 247 / 255, blue: 242 / 255, alpha: 1),
        dark: UIColor(red: 16 / 255, green: 25 / 255, blue: 20 / 255, alpha: 1)
    )
    static let subtleBorder = adaptiveColor(
        light: UIColor(red: 225 / 255, green: 236 / 255, blue: 228 / 255, alpha: 1),
        dark: UIColor(red: 34 / 255, green: 53 / 255, blue: 43 / 255, alpha: 1)
    )
    static let navDockSurface = adaptiveColor(
        light: UIColor.white.withAlphaComponent(0.95),
        dark: UIColor(red: 18 / 255, green: 29 / 255, blue: 23 / 255, alpha: 0.94)
    )

    // Accents
    static let slate = adaptiveColor(
        light: UIColor(red: 17 / 255, green: 27 / 255, blue: 21 / 255, alpha: 1),
        dark: UIColor(red: 236 / 255, green: 244 / 255, blue: 238 / 255, alpha: 1)
    )
    static let marigold = Color(red: 245 / 255, green: 158 / 255, blue: 11 / 255)
    static let marigoldInk = Color(red: 31 / 255, green: 22 / 255, blue: 3 / 255)
    static let amber = adaptiveColor(
        light: UIColor(red: 146 / 255, green: 64 / 255, blue: 14 / 255, alpha: 1),
        dark: UIColor(red: 252 / 255, green: 211 / 255, blue: 77 / 255, alpha: 1)
    )
    static let amberSoft = adaptiveColor(
        light: UIColor(red: 254 / 255, green: 243 / 255, blue: 199 / 255, alpha: 1),
        dark: UIColor(red: 58 / 255, green: 40 / 255, blue: 10 / 255, alpha: 1)
    )
    static let splitCardBg = adaptiveColor(
        light: UIColor(red: 255 / 255, green: 251 / 255, blue: 235 / 255, alpha: 1),
        dark: UIColor(red: 41 / 255, green: 32 / 255, blue: 12 / 255, alpha: 1)
    )
    static let splitCardBorder = adaptiveColor(
        light: UIColor(red: 252 / 255, green: 211 / 255, blue: 77 / 255, alpha: 1),
        dark: UIColor(red: 120 / 255, green: 87 / 255, blue: 18 / 255, alpha: 1)
    )
    static let danger = Color(red: 220 / 255, green: 38 / 255, blue: 38 / 255)

    static func storeColor(_ store: StoreID) -> Color {
        switch store {
        case .blinkit:
            return Color(red: 248 / 255, green: 203 / 255, blue: 70 / 255)
        case .zepto:
            return Color(red: 124 / 255, green: 58 / 255, blue: 237 / 255)
        case .instamart:
            return Color(red: 234 / 255, green: 88 / 255, blue: 12 / 255)
        case .bbnow:
            return Color(red: 22 / 255, green: 163 / 255, blue: 74 / 255)
        }
    }

    static func storeForeground(_ store: StoreID) -> Color {
        switch store {
        case .blinkit:
            return Color(red: 20 / 255, green: 24 / 255, blue: 21 / 255)
        case .zepto, .instamart, .bbnow:
            return .white
        }
    }
}
