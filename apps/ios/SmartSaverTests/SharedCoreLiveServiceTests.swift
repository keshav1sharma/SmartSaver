import XCTest
@testable import SmartSaver

@MainActor
final class SharedCoreLiveServiceTests: XCTestCase {
    func testSharedCoreFrameworkIsLinkedAndUpdatesBackendURL() {
        let service = SharedCoreLiveService()
        XCTAssertTrue(service.isSharedCoreLinked)

        let original = service.backendBaseURL
        defer { service.updateBackendBaseURL(original) }

        service.updateBackendBaseURL("http://192.168.1.50:8000/")
        XCTAssertEqual(service.backendBaseURL, "http://192.168.1.50:8000")

        service.updateBackendBaseURL("not-a-url")
        XCTAssertEqual(service.backendBaseURL, "http://192.168.1.50:8000")
    }
}
