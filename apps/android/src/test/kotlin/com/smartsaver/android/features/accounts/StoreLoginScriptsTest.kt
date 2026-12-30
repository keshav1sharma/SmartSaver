package com.smartsaver.android.features.accounts

import com.smartsaver.core.model.PlatformId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class StoreLoginScriptsTest {

    @Test
    fun allFourActiveStoresHaveExpectedOtpLengthsAndBlockedSchemes() {
        val instamart = assertNotNull(StoreLoginScripts.specFor(PlatformId.INSTAMART))
        assertEquals(6, instamart.otpLength)
        assertTrue("truecallersdk" in instamart.blockedSchemes)

        val blinkit = assertNotNull(StoreLoginScripts.specFor(PlatformId.BLINKIT))
        assertEquals(4, blinkit.otpLength)
        assertTrue("blinkit" in blinkit.blockedSchemes)

        val zepto = assertNotNull(StoreLoginScripts.specFor(PlatformId.ZEPTO))
        assertEquals(6, zepto.otpLength)
        assertTrue("truecallersdk" in zepto.blockedSchemes)

        val bbNow = assertNotNull(StoreLoginScripts.specFor(PlatformId.BBNOW))
        assertEquals(6, bbNow.otpLength)
        assertTrue("bigbasket" in bbNow.blockedSchemes)
    }

    @Test
    fun submitPhoneNormalizesDigitsAndBlinkitAvoidsDuplicateSyntheticClicks() {
        val instamartScript = StoreLoginScripts.submitPhoneJs(PlatformId.INSTAMART, "+91 98765-43210")
        assertTrue(instamartScript.contains("\"9876543210\""))
        assertTrue(instamartScript.contains(StoreLoginScripts.BRIDGE_NAME))

        val blinkitScript = StoreLoginScripts.submitPhoneJs(PlatformId.BLINKIT, "9876543210")
        assertTrue(blinkitScript.contains("\"9876543210\""))
        assertTrue(blinkitScript.contains("btn.click();"))
        assertFalse(blinkitScript.contains("pointerClick(btn)"))
    }

    @Test
    fun submitOtpQuotesDigitsCleanlyAcrossAllActiveStores() {
        listOf(
            PlatformId.INSTAMART to "123456",
            PlatformId.BLINKIT to "4321",
            PlatformId.ZEPTO to "654321",
            PlatformId.BBNOW to "112233",
        ).forEach { (platformId, otp) ->
            val script = StoreLoginScripts.submitOtpJs(platformId, otp)
            assertTrue(script.contains("\"$otp\""), "Expected quoted OTP for $platformId")
            assertTrue(script.contains(StoreLoginScripts.BRIDGE_NAME))
        }
    }

    @Test
    fun zeptoOtpAndBlinkitPrepareHandleOverlayInputsAndEmptyAccessToken() {
        val zeptoOtpProbe = StoreLoginScripts.probeOtpScreenJs(PlatformId.ZEPTO)
        assertTrue(zeptoOtpProbe.contains("firstAccessibleInput"))

        val zeptoOtpSubmit = StoreLoginScripts.submitOtpJs(PlatformId.ZEPTO, "123456")
        assertTrue(zeptoOtpSubmit.contains("firstAccessibleInput"))

        val blinkitPrepare = StoreLoginScripts.probeAndPrepareJs(PlatformId.BLINKIT)
        assertTrue(blinkitPrepare.contains("accessToken.length > 0"))

        val instamartPrepare = StoreLoginScripts.probeAndPrepareJs(PlatformId.INSTAMART)
        assertTrue(instamartPrepare.contains("""[data-testid="login-button"]"""))

        val instamartVerify = StoreLoginScripts.probeVerifyOtpJs(PlatformId.INSTAMART)
        assertTrue(instamartVerify.contains("DEVICE_LIMIT"))

        val bbSubmitPhone = StoreLoginScripts.submitPhoneJs(PlatformId.BBNOW, "9876543210")
        assertTrue(bbSubmitPhone.contains("#input_mobile_num"))
        assertTrue(bbSubmitPhone.contains("#input_mob_no"))
        assertTrue(bbSubmitPhone.contains("ACTIVATING_INPUT"))
        assertTrue(bbSubmitPhone.contains("DISMISSING_MODAL"))
        assertTrue(bbSubmitPhone.contains("WAIT_RECAPTCHA"))
        assertTrue(bbSubmitPhone.contains("grecaptcha.enterprise.execute"))

        val blinkitSubmitOtp = StoreLoginScripts.submitOtpJs(PlatformId.BLINKIT, "5954")
        assertTrue(blinkitSubmitOtp.contains("ALREADY_SIGNED_IN"))
        assertFalse(blinkitSubmitOtp.contains("KeyboardEvent('keyup'"))

        val blinkitVerify = StoreLoginScripts.probeVerifyOtpJs(PlatformId.BLINKIT)
        assertTrue(blinkitVerify.indexOf("accessToken.length > 0") < blinkitVerify.indexOf("return 'INVALID_OTP';"))
    }
}
