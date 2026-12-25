import XCTest
@testable import SmartSaver

final class FeeCalculatorTests: XCTestCase {
    private let slabs = FeeSlabs(
        minOrderPaise: 9900,
        freeDeliveryThresholdPaise: 19900,
        baseDeliveryFeePaise: 2500,
        smallCartThresholdPaise: 9900,
        smallCartFeePaise: 2000,
        handlingFeePaise: 900
    )

    func testSmallCartAddsDeliveryHandlingAndSmallCartFee() {
        let breakdown = FeeCalculator.calculate(itemsSubtotalPaise: 5000, slabs: slabs)
        XCTAssertEqual(breakdown.deliveryFeePaise, 2500)
        XCTAssertEqual(breakdown.smallCartFeePaise, 2000)
        XCTAssertEqual(breakdown.handlingFeePaise, 900)
        XCTAssertEqual(breakdown.freeDeliveryGapPaise, 14900)
        XCTAssertTrue(breakdown.belowMinOrder)
        XCTAssertEqual(breakdown.netPayablePaise, 10400)
    }

    func testAboveSmallCartBelowFreeDelivery() {
        let breakdown = FeeCalculator.calculate(itemsSubtotalPaise: 15000, slabs: slabs)
        XCTAssertEqual(breakdown.deliveryFeePaise, 2500)
        XCTAssertEqual(breakdown.smallCartFeePaise, 0)
        XCTAssertEqual(breakdown.handlingFeePaise, 900)
        XCTAssertEqual(breakdown.freeDeliveryGapPaise, 4900)
        XCTAssertFalse(breakdown.belowMinOrder)
        XCTAssertEqual(breakdown.netPayablePaise, 18400)
    }

    func testFreeDeliveryThresholdWaivesDeliveryFee() {
        let breakdown = FeeCalculator.calculate(itemsSubtotalPaise: 19900, slabs: slabs)
        XCTAssertEqual(breakdown.deliveryFeePaise, 0)
        XCTAssertEqual(breakdown.smallCartFeePaise, 0)
        XCTAssertEqual(breakdown.freeDeliveryGapPaise, 0)
        XCTAssertEqual(breakdown.netPayablePaise, 20800)
    }

    func testMembershipAndWalletCreditApplyInIntegerPaise() {
        let breakdown = FeeCalculator.calculate(
            itemsSubtotalPaise: 8000,
            slabs: slabs,
            membershipActive: true,
            walletCreditPaise: 2500
        )
        XCTAssertEqual(breakdown.deliveryFeePaise, 0)
        XCTAssertEqual(breakdown.smallCartFeePaise, 0)
        XCTAssertEqual(breakdown.walletDiscountPaise, 2500)
        XCTAssertEqual(breakdown.netPayablePaise, 6400)
    }

    func testCurrencyFormattingUsesIntegerPaise() {
        XCTAssertEqual(Currency.formatPaise(19900), "₹199")
        XCTAssertEqual(Currency.formatPaise(990), "₹9.90")
        XCTAssertEqual(Currency.formatPaise(123450), "₹1,234.50")
        XCTAssertEqual(Currency.unitPriceLabel(pricePaise: 2800, unitValue: 500, unitKind: .milliliter), "₹5.6/100ml")
    }
}
