import Foundation

enum ShareTitleParser {
    static func extractQuery(from rawText: String) -> String? {
        var text = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return nil }

        let urlPattern = #"https?://\S+"#
        text = text.replacingOccurrences(of: urlPattern, with: " ", options: .regularExpression)

        let pricePattern = #"(?:₹|Rs\.?|INR)\s*\d[\d,]*(?:\.\d{1,2})?"#
        text = text.replacingOccurrences(of: pricePattern, with: " ", options: [.regularExpression, .caseInsensitive])

        let noisePhrases = [
            "check out", "buy now", "available on", "delivered in", "mins", "minutes",
            "order now", "shared from"
        ]
        for phrase in noisePhrases {
            text = text.replacingOccurrences(of: phrase, with: " ", options: .caseInsensitive)
        }

        text = text.components(separatedBy: CharacterSet(charactersIn: "|•—–\n\r\t"))
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first(where: { !$0.isEmpty }) ?? ""

        let collapsed = text
            .replacingOccurrences(of: #"[^\p{L}\p{N}\s\.\-]"#, with: " ", options: .regularExpression)
            .replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)

        guard !collapsed.isEmpty else { return nil }
        return String(collapsed.prefix(80))
    }

    static func deepLinkURL(for rawText: String) -> URL? {
        guard let query = extractQuery(from: rawText) else { return nil }
        var components = URLComponents()
        components.scheme = "smartsaver"
        components.host = "search"
        components.queryItems = [URLQueryItem(name: "q", value: query)]
        return components.url
    }
}
