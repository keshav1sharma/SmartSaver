package com.smartsaver.android.webview

import com.smartsaver.core.config.CompiledAllowlists
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.WebViewRules

sealed interface NavigationDecision {
    data object AllowInWebView : NavigationDecision
    data class LaunchExternalUpi(val uri: String) : NavigationDecision
    data class Block(val reason: String) : NavigationDecision
}

class StoreAppLinksInterceptor(
    private val platformId: PlatformId,
    webviewRules: WebViewRules,
) {
    private val allowedSchemes: Set<String> = webviewRules.allowNavigationSchemes
        .map(CompiledAllowlists::normalizeScheme)
        .filter { it in CompiledAllowlists.ALLOWED_NAVIGATION_SCHEMES }
        .toSet()

    private val blockedSchemes: Set<String> = buildSet {
        addAll(ALWAYS_BLOCKED_SCHEMES)
        addAll(CompiledAllowlists.BLOCKED_NAVIGATION_SCHEMES)
        webviewRules.blockNavigationSchemes
            .map(CompiledAllowlists::normalizeScheme)
            .forEach(::add)
    }

    fun decide(rawUrl: String?): NavigationDecision {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return NavigationDecision.Block("Empty navigation URL")
        }

        val colonIndex = trimmed.indexOf(':')
        if (colonIndex <= 0) {
            return NavigationDecision.Block("Missing URL scheme: $trimmed")
        }

        val scheme = trimmed.substring(0, colonIndex).lowercase()

        if (scheme in blockedSchemes) {
            return NavigationDecision.Block("Blocked navigation scheme: $scheme")
        }

        if (scheme !in allowedSchemes) {
            return NavigationDecision.Block("Scheme is not allowed: $scheme")
        }

        if (scheme in UPI_SCHEMES) {
            return NavigationDecision.LaunchExternalUpi(trimmed)
        }

        if (scheme == "https") {
            val isStoreOriginAllowed = CompiledAllowlists.isOriginAllowed(platformId, trimmed)
            val isPaymentOriginAllowed = isPaymentGatewayOriginAllowed(trimmed)
            return if (isStoreOriginAllowed || isPaymentOriginAllowed) {
                NavigationDecision.AllowInWebView
            } else {
                NavigationDecision.Block("Origin is not allowlisted for ${platformId.wireName}: $trimmed")
            }
        }

        return NavigationDecision.Block("Unsupported navigation scheme: $scheme")
    }

    companion object {
        val UPI_SCHEMES: Set<String> = setOf(
            "upi",
            "tez",
            "gpay",
            "phonepe",
            "paytmmp",
            "credpay",
            "bhim",
        )

        private val ALWAYS_BLOCKED_SCHEMES: Set<String> = setOf(
            "intent",
            "android-app",
            "javascript",
            "file",
            "data",
            "content",
            "about",
            "blob",
            "http",
        )

        val PAYMENT_GATEWAY_ORIGINS: Set<String> = setOf(
            "https://api.razorpay.com",
            "https://checkout.razorpay.com",
            "https://payments.cashfree.com",
            "https://api.cashfree.com",
            "https://securegw.paytm.in",
            "https://secure.paytmpayments.com",
            "https://mercury-t2.phonepe.com",
            "https://api.phonepe.com",
            "https://api.juspay.in",
            "https://secure.payu.in",
            "https://pgi.billdesk.com",
        )

        fun isPaymentGatewayOriginAllowed(rawUrl: String): Boolean {
            val origin = CompiledAllowlists.extractHttpsOrigin(rawUrl) ?: return false
            return origin in PAYMENT_GATEWAY_ORIGINS
        }
    }
}
