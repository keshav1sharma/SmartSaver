import XCTest
@testable import SmartSaver

final class StoreNavigationPolicyTests: XCTestCase {
    private let blinkit = ProviderConfigData.config(for: .blinkit)
    private let zepto = ProviderConfigData.config(for: .zepto)

    func testAllowsHTTPSAllowlistedOrigin() {
        let url = URL(string: "https://blinkit.com/cart")!
        XCTAssertEqual(StoreNavigationPolicy.evaluate(url: url, for: blinkit), .allowInWebView)
    }

    func testBlocksUnknownHTTPSOrigin() {
        let url = URL(string: "https://phishing.example.com/cart")!
        XCTAssertEqual(StoreNavigationPolicy.evaluate(url: url, for: blinkit), .block)
    }

    func testBlocksIntentAndroidAppAndStoreHijackSchemes() {
        XCTAssertEqual(StoreNavigationPolicy.evaluate(url: URL(string: "intent://cart#Intent;end")!, for: blinkit), .block)
        XCTAssertEqual(StoreNavigationPolicy.evaluate(url: URL(string: "android-app://com.grofers.customerapp")!, for: blinkit), .block)
        XCTAssertEqual(StoreNavigationPolicy.evaluate(url: URL(string: "blinkit://cart")!, for: blinkit), .block)
        XCTAssertEqual(StoreNavigationPolicy.evaluate(url: URL(string: "zepto://cart")!, for: zepto), .block)
    }

    func testAllowsAllIndianUPISchemesExternally() {
        let schemes = ["upi", "tez", "gpay", "phonepe", "paytmmp", "credpay", "bhim"]
        for scheme in schemes {
            let url = URL(string: "\(scheme)://pay?pa=merchant@upi")!
            XCTAssertEqual(
                StoreNavigationPolicy.evaluate(url: url, for: blinkit),
                .openExternalUPI,
                "Expected \(scheme) to open external UPI app"
            )
        }
    }

    func testBlocksTamperedRemoteOriginNotInCompiledAllowlist() {
        let tampered = LocalProviderConfig(
            schemaVersion: blinkit.schemaVersion,
            platformID: blinkit.platformID,
            publishSeq: blinkit.publishSeq + 1,
            enabled: true,
            allowedOrigins: ["https://blinkit.com", "https://attacker.example.com"],
            capabilities: blinkit.capabilities,
            feeSlabs: blinkit.feeSlabs,
            webviewRules: WebViewRules(
                allowNavigationSchemes: StoreNavigationPolicy.defaultAllowedSchemes + ["custom"],
                blockNavigationSchemes: blinkit.webviewRules.blockNavigationSchemes
            ),
            deepLinks: blinkit.deepLinks
        )
        XCTAssertEqual(StoreNavigationPolicy.evaluate(url: URL(string: "https://attacker.example.com/cart")!, for: tampered), .block)
        XCTAssertEqual(StoreNavigationPolicy.evaluate(url: URL(string: "custom://open")!, for: tampered), .block)
        XCTAssertEqual(StoreNavigationPolicy.evaluate(url: URL(string: "https://blinkit.com/cart")!, for: tampered), .allowInWebView)
    }
}
