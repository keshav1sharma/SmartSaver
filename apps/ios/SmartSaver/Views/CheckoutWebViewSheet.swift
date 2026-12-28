import SwiftUI
import WebKit

struct CheckoutWebViewSheet: View {
    @Environment(AppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let store: StoreID

    @State private var isLoading: Bool = true
    @State private var blockedAttempt: String?
    @State private var currentURLString: String = ""
    @State private var liveHandoff: LiveCheckoutHandoff?
    @State private var isSyncingLiveCart: Bool = false

    private var config: LocalProviderConfig {
        appState.configs[store] ?? ProviderConfigData.config(for: store)
    }

    private var targetURL: URL? {
        if let syncedURL = liveHandoff?.checkoutURL,
           StoreNavigationPolicy.evaluate(url: syncedURL, for: config) == .allowInWebView {
            return syncedURL
        }
        return StoreNavigationPolicy.checkoutURL(for: config)
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if let blockedAttempt {
                    HStack(spacing: 8) {
                        Image(systemName: "shield.lefthalf.filled")
                            .foregroundStyle(AppTheme.amber)
                        Text("Blocked unsafe redirect: \(blockedAttempt)")
                            .font(.caption)
                            .lineLimit(1)
                        Spacer()
                        Button("Dismiss") {
                            self.blockedAttempt = nil
                        }
                        .font(.caption.weight(.semibold))
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .background(AppTheme.amberSoft)
                }

                if isSyncingLiveCart {
                    ProgressView("Syncing live cart to \(store.displayName)...")
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else if let url = targetURL {
                    StoreCheckoutWebView(
                        url: url,
                        config: config,
                        preloadPayload: preloadDictionary,
                        isLoading: $isLoading,
                        currentURLString: $currentURLString,
                        onBlockedScheme: { scheme in
                            blockedAttempt = scheme
                        }
                    )
                    .id(url.absoluteString)
                } else {
                    ContentUnavailableView("Checkout URL unavailable", systemImage: "safari")
                }

                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(config.capabilities.appHandoffNote)
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                            .lineLimit(2)
                    }
                    Spacer()
                    Button("Mark Ordered") {
                        appState.markOrderedAndClearBasket(store: store)
                        dismiss()
                    }
                    .font(.caption.weight(.bold))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 7)
                    .background(AppTheme.emerald, in: Capsule())
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .background(AppTheme.cardBackground)
            }
            .navigationTitle("\(store.displayName) Checkout")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("Close") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    if isLoading {
                        ProgressView().controlSize(.small)
                    } else {
                        Image(systemName: "lock.shield.fill")
                            .foregroundStyle(AppTheme.emerald)
                    }
                }
            }
            .task {
                guard appState.liveStoresMode else { return }
                isSyncingLiveCart = true
                liveHandoff = await appState.syncLiveCheckoutHandoff(for: store)
                isSyncingLiveCart = false
            }
        }
    }

    private var preloadDictionary: [String: String] {
        var entries: [String: String] = [
            "smartsaver_pin": appState.activePin.pincode,
            "smartsaver_store": store.rawValue
        ]
        if let quote = appState.rankedQuotes.first(where: { $0.store == store }) {
            let ids = quote.matchedItems.map { "\($0.offer.catalogID):\($0.quantity)" }.joined(separator: ",")
            entries["smartsaver_cart_preview"] = ids
        }
        if let livePreload = liveHandoff?.localStoragePreload {
            for (k, v) in livePreload {
                entries[k] = v
            }
        }
        return entries
    }
}

private struct StoreCheckoutWebView: UIViewRepresentable {
    let url: URL
    let config: LocalProviderConfig
    let preloadPayload: [String: String]
    @Binding var isLoading: Bool
    @Binding var currentURLString: String
    let onBlockedScheme: (String) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(parent: self)
    }

    func makeUIView(context: Context) -> WKWebView {
        let controller = WKUserContentController()
        if let data = try? JSONSerialization.data(withJSONObject: preloadPayload),
           let json = String(data: data, encoding: .utf8) {
            let scriptSource = """
            (function() {
              try {
                var data = \(json);
                Object.keys(data).forEach(function(k) {
                  window.localStorage.setItem(k, data[k]);
                });
              } catch (e) {}
            })();
            """
            let script = WKUserScript(source: scriptSource, injectionTime: .atDocumentStart, forMainFrameOnly: true)
            controller.addUserScript(script)
        }

        let webConfig = WKWebViewConfiguration()
        webConfig.userContentController = controller
        webConfig.websiteDataStore = .default()

        let webView = WKWebView(frame: .zero, configuration: webConfig)
        webView.navigationDelegate = context.coordinator
        webView.allowsBackForwardNavigationGestures = true
        webView.load(URLRequest(url: url))
        return webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {}

    final class Coordinator: NSObject, WKNavigationDelegate {
        let parent: StoreCheckoutWebView

        init(parent: StoreCheckoutWebView) {
            self.parent = parent
        }

        func webView(
            _ webView: WKWebView,
            decidePolicyFor navigationAction: WKNavigationAction,
            decisionHandler: @escaping @MainActor @Sendable (WKNavigationActionPolicy) -> Void
        ) {
            guard let url = navigationAction.request.url else {
                decisionHandler(.cancel)
                return
            }

            switch StoreNavigationPolicy.evaluate(url: url, for: parent.config) {
            case .allowInWebView:
                decisionHandler(.allow)
            case .openExternalUPI:
                UIApplication.shared.open(url)
                decisionHandler(.cancel)
            case .block:
                let scheme = url.scheme ?? url.host ?? "unknown"
                parent.onBlockedScheme(scheme)
                decisionHandler(.cancel)
            }
        }

        func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
            parent.isLoading = true
            parent.currentURLString = webView.url?.absoluteString ?? ""
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            parent.isLoading = false
            parent.currentURLString = webView.url?.absoluteString ?? ""
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
            parent.isLoading = false
        }

        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
            parent.isLoading = false
        }
    }
}
