package com.smartsaver.android.features.accounts

import com.smartsaver.core.model.PlatformId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StoreSessionCleanerTest {

    @Test
    fun domainScopesCoverHostSubdomainAndRegistrableDomain() {
        val swiggyScopes = StoreSessionCleaner.domainScopesForHost("www.swiggy.com")
        assertTrue(null in swiggyScopes)
        assertTrue("www.swiggy.com" in swiggyScopes)
        assertTrue(".www.swiggy.com" in swiggyScopes)
        assertTrue("swiggy.com" in swiggyScopes)
        assertTrue(".swiggy.com" in swiggyScopes)

        val bbScopes = StoreSessionCleaner.domainScopesForHost("www.bigbasket.com")
        assertTrue(".bigbasket.com" in bbScopes)
        assertTrue(".www.bigbasket.com" in bbScopes)

        val blinkitScopes = StoreSessionCleaner.domainScopesForHost("blinkit.com")
        assertTrue(null in blinkitScopes)
        assertTrue(".blinkit.com" in blinkitScopes)
        assertTrue(".www.blinkit.com" in blinkitScopes)
    }

    @Test
    fun expirationHeadersIncludeDomainAndSecureSameSiteVariants() {
        val headers = StoreSessionCleaner.buildExpirationHeaders(
            cookieName = "BBAUTHTOKEN",
            domainScopes = listOf(null, ".bigbasket.com"),
        )
        assertTrue(headers.any { it.startsWith("BBAUTHTOKEN=; Max-Age=0;") && !it.contains("Domain=") })
        assertTrue(headers.any { it.contains("Domain=.bigbasket.com") && it.contains("; Secure") })
        assertTrue(headers.any { it.contains("Domain=.bigbasket.com") && it.contains("SameSite=None") })
    }

    @Test
    fun targetOriginsIncludeRelatedDomainsAndExtractCookieNamesTrimsSafely() {
        val zeptoOrigins = StoreSessionCleaner.targetOrigins(
            PlatformId.ZEPTO,
            listOf("https://www.zepto.com/"),
        )
        assertTrue("https://www.zepto.com" in zeptoOrigins)
        assertTrue("https://zepto.com" in zeptoOrigins)
        assertTrue("https://bff-gateway.zepto.com" in zeptoOrigins)
        assertTrue("https://www.zeptonow.com" in zeptoOrigins)

        assertEquals(
            setOf("tid", "_session_tid", "token"),
            StoreSessionCleaner.extractCookieNames("tid=abc; _session_tid=def=ghi; token=xyz"),
        )
    }
}
