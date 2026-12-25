package com.smartsaver.core.config

import com.smartsaver.core.model.PlatformId

object CompiledAllowlists {
    val ALLOWED_ORIGINS: Map<PlatformId, Set<String>> = mapOf(
        PlatformId.BLINKIT to setOf("https://blinkit.com"),
        PlatformId.ZEPTO to setOf(
            "https://www.zepto.com",
            "https://bff-gateway.zepto.com",
        ),
        PlatformId.INSTAMART to setOf("https://www.swiggy.com"),
        PlatformId.BBNOW to setOf("https://www.bigbasket.com"),
        PlatformId.FLIPKART_MINUTES to setOf(
            "https://1.rome.api.flipkart.com",
            "https://2.rome.api.flipkart.com",
            "https://www.flipkart.com",
        ),
        PlatformId.AMAZON_NOW to setOf("https://www.amazon.in"),
        PlatformId.JIOMART to setOf("https://www.jiomart.com"),
    )

    val ALLOWED_NAVIGATION_SCHEMES: Set<String> = setOf(
        "https",
        "upi",
        "tez",
        "gpay",
        "phonepe",
        "paytmmp",
        "credpay",
        "bhim",
    )

    val BLOCKED_NAVIGATION_SCHEMES: Set<String> = setOf(
        "intent",
        "android-app",
        "blinkit",
        "zepto",
        "swiggy",
        "instamart",
        "bigbasket",
        "bbnow",
        "flipkart",
        "amazon",
        "jiomart",
    )

    val MIN_KNOB_FLOORS: Map<PlatformId, Map<String, String>> = mapOf(
        PlatformId.ZEPTO to mapOf("appVersion" to "18.3.0"),
    )

    fun normalizeScheme(rawScheme: String): String =
        rawScheme.trim().removeSuffix("://").removeSuffix(":").lowercase()

    fun extractHttpsOrigin(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        val schemeSep = trimmed.indexOf("://")
        if (schemeSep <= 0) return null
        val scheme = trimmed.substring(0, schemeSep).lowercase()
        if (scheme != "https") return null

        val rest = trimmed.substring(schemeSep + 3)
        val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
            .let { if (it == -1) rest.length else it }
        val authority = rest.substring(0, authorityEnd)
        if (authority.isEmpty() || authority.contains('@') || authority.any { it.isWhitespace() }) {
            return null
        }

        val normalizedAuthority = authority.removeSuffix(":443").lowercase()
        return if (normalizedAuthority.isNotEmpty() && !normalizedAuthority.contains(':')) {
            "https://$normalizedAuthority"
        } else {
            null
        }
    }

    fun isOriginAllowed(platformId: PlatformId, rawUrlOrOrigin: String): Boolean {
        val origin = extractHttpsOrigin(rawUrlOrOrigin) ?: return false
        return ALLOWED_ORIGINS[platformId]?.contains(origin) == true
    }

    fun isNavigationSchemeAllowed(rawScheme: String): Boolean {
        val scheme = normalizeScheme(rawScheme)
        return scheme.isNotEmpty() &&
            scheme in ALLOWED_NAVIGATION_SCHEMES &&
            scheme !in BLOCKED_NAVIGATION_SCHEMES
    }
}
