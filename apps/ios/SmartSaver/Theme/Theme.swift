import SwiftUI

enum AppTheme {
    static let emerald = Color(red: 11 / 255, green: 135 / 255, blue: 91 / 255)
    static let emeraldSoft = Color(red: 11 / 255, green: 135 / 255, blue: 91 / 255).opacity(0.12)
    static let slate = Color(red: 15 / 255, green: 23 / 255, blue: 42 / 255)
    static let amber = Color(red: 217 / 255, green: 119 / 255, blue: 6 / 255)
    static let amberSoft = Color(red: 217 / 255, green: 119 / 255, blue: 6 / 255).opacity(0.14)
    static let danger = Color(red: 220 / 255, green: 38 / 255, blue: 38 / 255)
    static let groupedBackground = Color(.systemGroupedBackground)
    static let cardBackground = Color(.secondarySystemGroupedBackground)

    static func storeColor(_ store: StoreID) -> Color {
        switch store {
        case .blinkit:
            return Color(red: 245 / 255, green: 158 / 255, blue: 11 / 255)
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
            return slate
        case .zepto, .instamart, .bbnow:
            return .white
        }
    }
}
