import XCTest
@testable import SmartSaver

final class ShareTitleParserTests: XCTestCase {
    func testExtractsCleanTitleFromSharedStoreText() {
        let raw = "Check out Amul Taaza Toned Milk 500ml ₹28 https://example.com/p/123 | Delivered in 10 mins"
        XCTAssertEqual(ShareTitleParser.extractQuery(from: raw), "Amul Taaza Toned Milk 500ml")
    }

    func testBuildsDeepLinkURL() {
        let url = ShareTitleParser.deepLinkURL(for: "Aashirvaad Shudh Chakki Atta 5kg Rs. 249")
        XCTAssertNotNil(url)
        XCTAssertEqual(url?.scheme, "smartsaver")
        XCTAssertEqual(url?.host, "search")
        let components = URLComponents(url: url!, resolvingAgainstBaseURL: false)
        XCTAssertEqual(components?.queryItems?.first(where: { $0.name == "q" })?.value, "Aashirvaad Shudh Chakki Atta 5kg")
    }

    func testReturnsNilForEmptyOrURLOnlyText() {
        XCTAssertNil(ShareTitleParser.extractQuery(from: "   "))
        XCTAssertNil(ShareTitleParser.extractQuery(from: "https://example.com/only-url"))
    }
}
