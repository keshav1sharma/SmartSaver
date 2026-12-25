import XCTest
@testable import SmartSaver

final class SearchClusterEngineTests: XCTestCase {
    private let pin = ProviderConfigData.localities[0]

    func testEveryQuickSearchChipMatchesAtLeastOneItem() {
        XCTAssertEqual(CatalogData.quickSearchChips.count, 6)
        for chip in CatalogData.quickSearchChips {
            let clusters = SearchClusterEngine.offlineClusters(for: chip, pin: pin)
            XCTAssertFalse(clusters.isEmpty, "Quick chip '\(chip)' must match at least 1 item")
        }
    }

    func testPackVarianceAllowsWithinTenPercentAndEdibleOil910gVs1L() {
        XCTAssertTrue(
            SearchClusterEngine.isPackVarianceAllowed(
                baseValue: 500,
                baseUnit: .gram,
                candidateValue: 450,
                candidateUnit: .gram
            )
        )
        XCTAssertTrue(
            SearchClusterEngine.isPackVarianceAllowed(
                baseValue: 1000,
                baseUnit: .milliliter,
                candidateValue: 910,
                candidateUnit: .gram,
                isEdibleOil: true
            )
        )
    }

    func testPackVarianceRejectsTwoXPackAndNonOilCrossUnit() {
        XCTAssertFalse(
            SearchClusterEngine.isPackVarianceAllowed(
                baseValue: 500,
                baseUnit: .gram,
                candidateValue: 1000,
                candidateUnit: .gram
            )
        )
        XCTAssertFalse(
            SearchClusterEngine.isPackVarianceAllowed(
                baseValue: 1000,
                baseUnit: .milliliter,
                candidateValue: 910,
                candidateUnit: .gram,
                isEdibleOil: false
            )
        )
    }
}
