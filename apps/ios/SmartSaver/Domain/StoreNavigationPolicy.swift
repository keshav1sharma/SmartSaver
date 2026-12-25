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

        let compiledConfig = StoreID(rawValue: config.platformID).flatMap { ProviderConfigData.bundledConfigs[$0] }
        let compiledBlocked = Set(compiledConfig?.webviewRules.blockNavigationSchemes.map { $0.lowercased() } ?? [])
        let blockedSchemes = alwaysBlockedSchemes
            .union(compiledBlocked)
            .union(config.webviewRules.blockNavigationSchemes.map { $0.lowercased() })
        if blockedSchemes.contains(scheme) {
            return .block
        }

        let compiledAllowedSchemes = Set(
            (compiledConfig?.webviewRules.allowNavigationSchemes ?? defaultAllowedSchemes).map { $0.lowercased() }
        )
        let remoteAllowedSchemes = Set(config.webviewRules.allowNavigationSchemes.map { $0.lowercased() })
        let allowedSchemes = compiledAllowedSchemes.intersection(remoteAllowedSchemes)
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

        guard let compiled = compiledConfig else {
            return .block
        }

        let compiledHosts = Set(compiled.allowedOrigins.compactMap { URL(string: $0)?.host?.lowercased() })
        let remoteHosts = Set(config.allowedOrigins.compactMap { URL(string: $0)?.host?.lowercased() })
        let allowedHosts = compiledHosts.intersection(remoteHosts)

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
