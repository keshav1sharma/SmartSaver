import Foundation

enum NavigationDecision: Equatable {
    case allowInWebView
    case openExternalUPI
    case block
}

enum StoreNavigationPolicy {
    static let upiSchemes: Set<String> = [
        "upi", "tez", "gpay", "phonepe", "paytmmp", "credpay", "bhim"
    ]

    static let defaultAllowedSchemes: [String] = [
        "https", "upi", "tez", "gpay", "phonepe", "paytmmp", "credpay", "bhim"
    ]

    static let alwaysBlockedSchemes: Set<String> = [
        "intent", "android-app", "javascript", "data", "file"
    ]

    static func evaluate(url: URL, for config: LocalProviderConfig) -> NavigationDecision {
        guard let scheme = url.scheme?.lowercased(), !scheme.isEmpty else {
            return .block
        }

        let blockedSchemes = alwaysBlockedSchemes.union(config.webviewRules.blockNavigationSchemes.map { $0.lowercased() })
        if blockedSchemes.contains(scheme) {
            return .block
        }

        let allowedSchemes = Set(config.webviewRules.allowNavigationSchemes.map { $0.lowercased() })
        guard allowedSchemes.contains(scheme) else {
            return .block
        }

        if upiSchemes.contains(scheme) {
            return .openExternalUPI
        }

        guard scheme == "https" else {
            return .block
        }

        guard let host = url.host?.lowercased(), !host.isEmpty else {
            return .block
        }

        let allowedHosts = Set(
            config.allowedOrigins.compactMap { URL(string: $0)?.host?.lowercased() }
        )

        if allowedHosts.contains(host) {
            return .allowInWebView
        }

        if allowedHosts.contains(where: { allowedHost in
            let root = allowedHost.hasPrefix("www.") ? String(allowedHost.dropFirst(4)) : allowedHost
            return host == root || host.hasSuffix(".\(root)")
        }) {
            return .allowInWebView
        }

        return .block
    }

    static func checkoutURL(for config: LocalProviderConfig) -> URL? {
        for candidate in config.deepLinks.checkoutCandidates + [config.deepLinks.fallbackWebURL] {
            if let url = URL(string: candidate), evaluate(url: url, for: config) == .allowInWebView {
                return url
            }
        }
        return nil
    }
}
