package com.smartsaver.android.share

import com.smartsaver.core.model.PlatformId

data class ParsedShare(
    val query: String,
    val sourcePlatform: PlatformId?,
)

object ShareTitleParser {
    const val EXTRA_SHARED_QUERY = "com.smartsaver.android.extra.SHARED_QUERY"
    const val EXTRA_SOURCE_PLATFORM = "com.smartsaver.android.extra.SOURCE_PLATFORM"

    private val urlRegex = Regex("""(?:https?://\S+|www\.\S+)""", RegexOption.IGNORE_CASE)

    private val shortLinkHostRegex = Regex(
        """\b(?:[a-z0-9-]+\.)*(?:onelink\.me|app\.link|swig\.gy|bb\.bz|amzn\.in|amzn\.to|fkrt\.it|bit\.ly|tinyurl\.com)/\S+""",
        RegexOption.IGNORE_CASE,
    )

    private val leadingBoilerplatePatterns = listOf(
        Regex("""^(?:hey[!,.]?\s*)?check\s+(?:this\s+)?out(?:\s+this(?:\s+product)?)?\s*:?\s*""", RegexOption.IGNORE_CASE),
        Regex("""^(?:hey[!,.]?\s*)?take\s+a\s+look\s+at\s+""", RegexOption.IGNORE_CASE),
        Regex("""^(?:found|buy|order|shop|get)\s+(?:this\s+)?(?:on\s+(?:blinkit|zepto|swiggy\s+instamart|instamart|swiggy|bigbasket|bb\s*now|flipkart(?:\s+minutes)?|amazon(?:\s+now)?|jiomart)\s*:?\s*)?""", RegexOption.IGNORE_CASE),
    )

    private val storeSuffixRegex = Regex(
        """\s*(?:[-|,:]|\bon\b|\bonly\s+on\b|\bavailable\s+on\b|\bfrom\b|\bat\b)\s*(?:blinkit|zepto|swiggy\s+instamart|instamart|swiggy|bigbasket(?:\s*now)?|bb\s*now|flipkart(?:\s+minutes)?|amazon(?:\s+now)?\.in|amazon(?:\s+now)?|jiomart)(?:\s+app)?\b.*$""",
        RegexOption.IGNORE_CASE,
    )

    private val trailingPriceOrPromoRegex = Regex(
        """\s*(?:[-|•,:]\s*)?(?:at\s+just|for\s+just|just|only|now\s+at|price|starting\s+at)?\s*(?:₹|rs\.?|inr)\s*\d[\d,]*(?:\.\d{1,2})?(?:\s*(?:/-|only|mrp.*|off.*))?$""",
        RegexOption.IGNORE_CASE,
    )

    private val trailingDeliveryOrCtaRegex = Regex(
        """\s*(?:[-|•,.!]\s*)?(?:delivered\s+in\s+\d+\s*(?:min|mins|minutes?)|in\s+\d+\s*(?:min|mins|minutes?)|get\s+it\s+now|tap\s+to\s+buy|click\s+here|download\s+the\s+app)\b.*$""",
        RegexOption.IGNORE_CASE,
    )

    private val trailingSeparatorRegex = Regex("""[\s\-|,:;•"']+$""")
    private val leadingSeparatorRegex = Regex("""^[\s\-|,:;•"']+""")
    private val multiSpaceRegex = Regex("""\s+""")

    private val packageToPlatform: Map<String, PlatformId> = mapOf(
        "com.grofers.customerapp" to PlatformId.BLINKIT,
        "com.zeptoconsumerapp" to PlatformId.ZEPTO,
        "in.swiggy.android.instamart" to PlatformId.INSTAMART,
        "in.swiggy.android" to PlatformId.INSTAMART,
        "com.bigbasket.mobileapp" to PlatformId.BBNOW,
        "com.flipkart.minutes.android" to PlatformId.FLIPKART_MINUTES,
        "com.flipkart.android" to PlatformId.FLIPKART_MINUTES,
        "in.amazon.mshop.android.shopping" to PlatformId.AMAZON_NOW,
        "com.jpl.jiomart" to PlatformId.JIOMART,
    )

    fun parse(sharedText: String?, referrerUri: String? = null): ParsedShare? {
        val query = extractTitle(sharedText) ?: return null
        return ParsedShare(
            query = query,
            sourcePlatform = platformFromReferrer(referrerUri),
        )
    }

    fun platformFromReferrer(referrerUri: String?): PlatformId? {
        if (referrerUri.isNullOrBlank()) return null
        val trimmed = referrerUri.trim()
        val packageName = if (trimmed.startsWith("android-app://", ignoreCase = true)) {
            trimmed.substring("android-app://".length)
                .substringBefore('/')
                .substringBefore('?')
                .trim()
                .lowercase()
        } else {
            return null
        }
        return packageToPlatform[packageName]
    }

    fun extractTitle(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null

        var text = rawText
            .replace('\n', ' ')
            .replace('\r', ' ')
            .replace(urlRegex, " ")
            .replace(shortLinkHostRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()

        leadingBoilerplatePatterns.forEach { pattern ->
            text = text.replace(pattern, "").trim()
        }

        // Repeat suffix stripping in case a share string has both price and store tails.
        repeat(3) {
            val previous = text
            text = text
                .replace(storeSuffixRegex, "")
                .replace(trailingDeliveryOrCtaRegex, "")
                .replace(trailingPriceOrPromoRegex, "")
                .replace(trailingSeparatorRegex, "")
                .replace(leadingSeparatorRegex, "")
                .trim()
            if (text == previous) return@repeat
        }

        if (text.startsWith("\"") && text.endsWith("\"") && text.length > 2) {
            text = text.substring(1, text.length - 1).trim()
        }

        text = text.replace(multiSpaceRegex, " ").trim()
        return text.ifBlank { null }
    }
}
