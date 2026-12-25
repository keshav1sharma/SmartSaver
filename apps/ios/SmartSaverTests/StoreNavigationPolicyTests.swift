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
}
