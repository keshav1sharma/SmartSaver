package com.smartsaver.core.config

import com.smartsaver.core.model.AddressSyncMode
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.AuthSignals
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.DeepLinks
import com.smartsaver.core.model.FailoverConfig
import com.smartsaver.core.model.FeeSlabs
import com.smartsaver.core.model.KnobSpec
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderCapabilities
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.RateLimits
import com.smartsaver.core.model.StoreListingIds
import com.smartsaver.core.model.WarmMode
import com.smartsaver.core.model.WebViewRules
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ProviderConfigVerifierTest {
    private fun validZeptoConfig(publishSeq: Long = 12L): ProviderConfig = ProviderConfig(
        schemaVersion = 1,
        platformId = PlatformId.ZEPTO,
        publishSeq = publishSeq,
        minClientVersion = "1.0.0",
        enabled = true,
        allowedOrigins = listOf(
            "https://www.zepto.com",
            "https://bff-gateway.zepto.com",
        ),
        capabilities = ProviderCapabilities(
            guestSearch = true,
            warmMode = WarmMode.HIDDEN_WEBVIEW,
            addressSyncMode = AddressSyncMode.COOKIE,
            cartTransferMode = CartTransferMode.LOCAL_STORAGE_PRELOAD,
            appHandoffSupport = AppHandoffSupport.UNSUPPORTED,
            appHandoffNote = "Complete checkout in the embedded browser.",
            supportsOrderHistory = true,
        ),
        feeSlabs = FeeSlabs(
            minOrderPaise = 9900,
            freeDeliveryThresholdPaise = 19900,
            baseDeliveryFeePaise = 2500,
            smallCartThresholdPaise = 9900,
            smallCartFeePaise = 2000,
            handlingFeePaise = 990,
        ),
        knobs = mapOf(
            "appVersion" to KnobSpec(
                value = JsonPrimitive("18.3.0"),
                type = "regex",
                pattern = "^\\d+(\\.\\d+){1,3}$",
                minFloor = "18.3.0",
            ),
            "searchPageCount" to KnobSpec(
                value = JsonPrimitive(5),
                type = "int",
                min = 1,
                max = 10,
            ),
            "cartMutationDelayMs" to KnobSpec(
                value = JsonPrimitive(350),
                type = "int",
                min = 0,
                max = 5000,
            ),
        ),
        rateLimits = RateLimits(
            maxConcurrentRequests = 2,
            searchCooldownMs = 60_000,
            challengeCooldownMs = 600_000,
        ),
        authSignals = AuthSignals(
            expiredHttpStatuses = listOf(401),
            expiredBodySubstrings = listOf("LOGIN_REQUIRED"),
            detectHtmlOnJson = true,
            challengedHttpStatuses = listOf(202, 403, 429, 299),
            upgradeRequiredStatuses = listOf(426),
        ),
        failover = FailoverConfig(
            triggerStatuses = listOf(406),
            triggerBodySubstrings = listOf("dc change"),
        ),
        webviewRules = WebViewRules(
            blockSubresourceTypes = listOf("image", "font", "video", "audio"),
            allowNavigationSchemes = listOf(
                "https",
                "upi",
                "tez",
                "gpay",
                "phonepe",
                "paytmmp",
                "credpay",
                "bhim",
            ),
            blockNavigationSchemes = listOf("intent", "android-app", "zepto"),
        ),
        deepLinks = DeepLinks(
            androidPackages = listOf("com.zeptoconsumerapp"),
            iosUrlSchemes = listOf("zepto://"),
            checkoutCandidates = listOf("https://www.zepto.com/cart"),
            appHomeUrl = "https://www.zepto.com/",
            storeListingIds = StoreListingIds(android = "com.zeptoconsumerapp", ios = "1575323645"),
            fallbackWebUrl = "https://www.zepto.com/cart",
        ),
    )

    @Test
    fun acceptsValidFullConfig() {
        val result = ProviderConfigVerifier.verify(validZeptoConfig(publishSeq = 12), storedPublishSeq = 11)
        val accepted = assertIs<VerificationResult.Accepted>(result)
        assertEquals(PlatformId.ZEPTO, accepted.config.platformId)
        assertEquals(12L, accepted.config.publishSeq)
    }

    @Test
    fun rejectsRollbackPublishSeq() {
        val equalResult = ProviderConfigVerifier.verify(validZeptoConfig(publishSeq = 12), storedPublishSeq = 12)
        assertIs<VerificationResult.Rejected>(equalResult)

        val lowerResult = ProviderConfigVerifier.verify(validZeptoConfig(publishSeq = 11), storedPublishSeq = 12)
        val rejected = assertIs<VerificationResult.Rejected>(lowerResult)
        assertTrue(rejected.reason.contains("Rollback rejected"))
    }

    @Test
    fun rejectsZeptoAppVersionBelowFloor() {
        val base = validZeptoConfig()
        val downgraded = base.copy(
            knobs = base.knobs + (
                "appVersion" to KnobSpec(
                    value = JsonPrimitive("18.2.9"),
                    type = "regex",
                    pattern = "^\\d+(\\.\\d+){1,3}$",
                    minFloor = "18.3.0",
                )
            ),
        )
        val rejected = assertIs<VerificationResult.Rejected>(ProviderConfigVerifier.verify(downgraded))
        assertTrue(rejected.reason.contains("min_floor"))

        val tamperedOmittedFloor = base.copy(
            knobs = base.knobs + (
                "appVersion" to KnobSpec(
                    value = JsonPrimitive("17.9.0"),
                    type = "regex",
                    pattern = "^\\d+(\\.\\d+){1,3}$",
                    minFloor = null,
                )
            ),
        )
        val tamperedRejected = assertIs<VerificationResult.Rejected>(
            ProviderConfigVerifier.verify(tamperedOmittedFloor),
        )
        assertTrue(tamperedRejected.reason.contains("18.3.0"))

        val tamperedLoweredFloor = base.copy(
            knobs = base.knobs + (
                "appVersion" to KnobSpec(
                    value = JsonPrimitive("17.9.0"),
                    type = "regex",
                    pattern = "^\\d+(\\.\\d+){1,3}$",
                    minFloor = "17.0.0",
                )
            ),
        )
        assertIs<VerificationResult.Rejected>(ProviderConfigVerifier.verify(tamperedLoweredFloor))
    }

    @Test
    fun rejectsInvalidPublishSeqFeeSlabsRateLimitsAndRetryOrigins() {
        val base = validZeptoConfig()
        assertIs<VerificationResult.Rejected>(ProviderConfigVerifier.verify(base.copy(publishSeq = 0)))
        assertIs<VerificationResult.Rejected>(
            ProviderConfigVerifier.verify(base.copy(feeSlabs = base.feeSlabs.copy(handlingFeePaise = -1))),
        )
        assertIs<VerificationResult.Rejected>(
            ProviderConfigVerifier.verify(base.copy(rateLimits = base.rateLimits.copy(maxConcurrentRequests = 0))),
        )
        assertIs<VerificationResult.Rejected>(
            ProviderConfigVerifier.verify(
                base.copy(failover = FailoverConfig(retryOrigins = listOf("https://www.zepto.com/api"))),
            ),
        )
    }

    @Test
    fun rejectsTamperedPhishingCheckoutUrl() {
        val base = validZeptoConfig()
        val tampered = base.copy(
            deepLinks = base.deepLinks.copy(
                checkoutCandidates = listOf("https://evil.example/zepto-login"),
            ),
        )
        val rejected = assertIs<VerificationResult.Rejected>(ProviderConfigVerifier.verify(tampered))
        assertTrue(rejected.reason.contains("Checkout candidate URL rejected"))
    }

    @Test
    fun rejectsNonAllowlistedOriginAndDisallowedScheme() {
        val base = validZeptoConfig()
        val badOrigin = base.copy(allowedOrigins = listOf("https://evil.example"))
        assertIs<VerificationResult.Rejected>(ProviderConfigVerifier.verify(badOrigin))

        val badFallback = base.copy(
            deepLinks = base.deepLinks.copy(fallbackWebUrl = "https://www.swiggy.com/instamart"),
        )
        assertIs<VerificationResult.Rejected>(ProviderConfigVerifier.verify(badFallback))

        val hijackScheme = base.copy(
            webviewRules = base.webviewRules.copy(allowNavigationSchemes = listOf("https", "intent")),
        )
        assertIs<VerificationResult.Rejected>(ProviderConfigVerifier.verify(hijackScheme))
    }

    @Test
    fun rejectsIntKnobOutsideBoundsAndInvalidRegexValue() {
        val base = validZeptoConfig()
        val tooHigh = base.copy(
            knobs = base.knobs + (
                "searchPageCount" to KnobSpec(value = JsonPrimitive(99), type = "int", min = 1, max = 10)
            ),
        )
        assertIs<VerificationResult.Rejected>(ProviderConfigVerifier.verify(tooHigh))

        val badVersionSyntax = base.copy(
            knobs = base.knobs + (
                "appVersion" to KnobSpec(
                    value = JsonPrimitive("18.3.0-beta"),
                    type = "regex",
                    pattern = "^\\d+(\\.\\d+){1,3}$",
                    minFloor = "18.3.0",
                )
            ),
        )
        assertIs<VerificationResult.Rejected>(ProviderConfigVerifier.verify(badVersionSyntax))
    }
}
