import Foundation

enum Currency {
    static func formatPaise(_ paise: Int) -> String {
        let negative = paise < 0
        let absPaise = abs(paise)
        let rupees = absPaise / 100
        let rem = absPaise % 100
        let prefix = negative ? "-₹" : "₹"
        if rem == 0 {
            return "\(prefix)\(formatIndianInt(rupees))"
        }
        return String(format: "%@%@.%02d", prefix, formatIndianInt(rupees), rem)
    }

    static func formatPaiseCompact(_ paise: Int) -> String {
        let negative = paise < 0
        let absPaise = abs(paise)
        let rupees = absPaise / 100
        let rem = absPaise % 100
        let prefix = negative ? "-₹" : "₹"
        if rem == 0 {
            return "\(prefix)\(formatIndianInt(rupees))"
        }
        if rem % 10 == 0 {
            return String(format: "%@%@.%d", prefix, formatIndianInt(rupees), rem / 10)
        }
        return String(format: "%@%@.%02d", prefix, formatIndianInt(rupees), rem)
    }

    static func unitPriceLabel(pricePaise: Int, unitValue: Double, unitKind: UnitKind) -> String {
        guard unitValue > 0 else { return "" }
        switch unitKind {
        case .gram:
            let per100g = Double(pricePaise) / unitValue * 100.0
            return "\(formatPaiseCompact(Int(per100g.rounded())))/100g"
        case .milliliter:
            let per100ml = Double(pricePaise) / unitValue * 100.0
            return "\(formatPaiseCompact(Int(per100ml.rounded())))/100ml"
        case .piece:
            let perPc = Double(pricePaise) / unitValue
            return "\(formatPaiseCompact(Int(perPc.rounded())))/pc"
        }
    }

    private static func formatIndianInt(_ value: Int) -> String {
        let s = String(value)
        if s.count <= 3 { return s }
        let suffix = String(s.suffix(3))
        var rest = String(s.dropLast(3))
        var parts: [String] = []
        while rest.count > 2 {
            parts.insert(String(rest.suffix(2)), at: 0)
            rest = String(rest.dropLast(2))
        }
        if !rest.isEmpty {
            parts.insert(rest, at: 0)
        }
        return (parts + [suffix]).joined(separator: ",")
    }
}
