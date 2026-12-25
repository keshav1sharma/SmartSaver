package com.smartsaver.android.webview

import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.WebViewRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class StoreAppLinksInterceptorTest {
    private val blinkitInterceptor = StoreAppLinksInterceptor(
        platformId = PlatformId.BLINKIT,
        webviewRules = StoreCatalog.defaultConfigs.getValue(PlatformId.BLINKIT).webviewRules,
    )

    private val zeptoInterceptor = StoreAppLinksInterceptor(
        platformId = PlatformId.ZEPTO,
        webviewRules = StoreCatalog.defaultConfigs.getValue(PlatformId.ZEPTO).webviewRules,
    )

    @Test
    fun blocksAppHijackAndUnsafeSchemes() {
        val blockedUrls = listOf(
            "intent://blinkit.com/cart#Intent;scheme=https;package=com.grofers.customerapp;end",
            "android-app://com.zeptoconsumerapp/cart",
            "zepto://cart",
            "blinkit://checkout",
            "swiggy://instamart",
            "bigbasket://basket",
            "flipkart://minutes",
            "amazon://cart",
            "jiomart://checkout",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "http://blinkit.com/cart",
            "data:text/html,<script>alert(1)</script>",
        )

        blockedUrls.forEach { url ->
            assertIs<NavigationDecision.Block>(
                zeptoInterceptor.decide(url),
                message = "Expected URL to be blocked: $url",
            )
        }
    }

    @Test
    fun allowsIndianUpiSchemesAsExternalLaunch() {
        val upiUrls = listOf(
            "upi://pay?pa=merchant@icici&pn=Blinkit&am=299.00",
            "tez://upi/pay?pa=merchant@okaxis&am=299.00",
            "gpay://upi/pay?pa=merchant@okhdfcbank&am=150.00",
            "phonepe://pay?pa=merchant@ybl&am=199.00",
            "paytmmp://pay?pa=merchant@paytm&am=199.00",
            "credpay://upi/pay?pa=merchant@axisbank&am=199.00",
            "bhim://upi/pay?pa=merchant@upi&am=199.00",
        )

        upiUrls.forEach { url ->
            val decision = blinkitInterceptor.decide(url)
            assertIs<NavigationDecision.LaunchExternalUpi>(decision, message = "Expected UPI pass-through: $url")
            assertEquals(url, decision.uri)
        }
    }

    @Test
    fun allowsOnlyAllowlistedStoreAndPaymentHttpsOrigins() {
        assertEquals(
            NavigationDecision.AllowInWebView,
            blinkitInterceptor.decide("https://blinkit.com/cart"),
        )
        assertEquals(
            NavigationDecision.AllowInWebView,
            zeptoInterceptor.decide("https://www.zepto.com/cart"),
        )
        assertEquals(
            NavigationDecision.AllowInWebView,
            blinkitInterceptor.decide("https://checkout.razorpay.com/v1/checkout.js"),
        )

        assertIs<NavigationDecision.Block>(
            blinkitInterceptor.decide("https://evil.example/blinkit.com/cart"),
        )
        assertIs<NavigationDecision.Block>(
            blinkitInterceptor.decide("https://www.zepto.com/cart"),
        )
    }

    @Test
    fun intersectsProviderRulesWithCompiledAllowlists() {
        val overlyPermissiveRules = WebViewRules(
            allowNavigationSchemes = listOf("https", "upi", "intent", "javascript", "zepto"),
            blockNavigationSchemes = emptyList(),
        )
        val interceptor = StoreAppLinksInterceptor(PlatformId.ZEPTO, overlyPermissiveRules)

        assertIs<NavigationDecision.Block>(interceptor.decide("intent://zepto.com/cart"))
        assertIs<NavigationDecision.Block>(interceptor.decide("javascript:void(0)"))
        assertIs<NavigationDecision.Block>(interceptor.decide("zepto://cart"))
        assertIs<NavigationDecision.LaunchExternalUpi>(interceptor.decide("upi://pay?pa=shop@upi"))
    }
}
