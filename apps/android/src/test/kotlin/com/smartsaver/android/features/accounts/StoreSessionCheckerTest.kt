package com.smartsaver.android.features.accounts

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StoreSessionCheckerTest {

    private fun makeJwt(payloadJson: String): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        val header = enc.encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray(Charsets.UTF_8))
        val payload = enc.encodeToString(payloadJson.toByteArray(Charsets.UTF_8))
        return "$header.$payload.sig"
    }

    @Test
    fun instamartCookieParserDetectsGuestVsSignedInAndPicksNewestIat() {
        assertNull(StoreSessionParsers.parseInstamartSignedInFromCookieHeader(null))
        assertNull(StoreSessionParsers.parseInstamartSignedInFromCookieHeader("foo=bar; _sid=123"))

        val guestTid = makeJwt("""{"user_id":"0","iat":1700000100}""")
        assertEquals(
            false,
            StoreSessionParsers.parseInstamartSignedInFromCookieHeader("tid=$guestTid; _sid=abc"),
        )

        val signedInTid = makeJwt("""{"user_id":"98765432","iat":1700000200}""")
        assertEquals(
            true,
            StoreSessionParsers.parseInstamartSignedInFromCookieHeader("tid=$guestTid; tid=$signedInTid"),
        )

        val newerGuestTid = makeJwt("""{"user_id":0,"iat":1700000500}""")
        assertEquals(
            false,
            StoreSessionParsers.parseInstamartSignedInFromCookieHeader("tid=$signedInTid; tid=$newerGuestTid"),
        )
    }

    @Test
    fun bbNowCookieParserChecksBbAuthToken() {
        assertFalse(StoreSessionParsers.parseBbNowSignedInFromCookieHeader(null))
        assertFalse(StoreSessionParsers.parseBbNowSignedInFromCookieHeader("_bb_vid=123; BBAUTHTOKEN="))
        assertTrue(StoreSessionParsers.parseBbNowSignedInFromCookieHeader("_bb_vid=123; BBAUTHTOKEN=tok_abc"))
    }

    @Test
    fun zeptoCookieParserChecksIsAuthAndSessionIdentifiers() {
        assertNull(StoreSessionParsers.parseZeptoSignedInFromCookieHeader(null))
        assertNull(StoreSessionParsers.parseZeptoSignedInFromCookieHeader("device_id=abc"))
        assertEquals(false, StoreSessionParsers.parseZeptoSignedInFromCookieHeader("isAuth=false; user_id=u1"))
        assertEquals(false, StoreSessionParsers.parseZeptoSignedInFromCookieHeader("isAuth=true"))
        assertEquals(true, StoreSessionParsers.parseZeptoSignedInFromCookieHeader("isAuth=true; accessToken=tok_123"))
        assertEquals(true, StoreSessionParsers.parseZeptoSignedInFromCookieHeader("isAuth=true; user_id=u_123"))
    }

    @Test
    fun blinkitAndZeptoLocalStorageParsersValidateRequiredFields() {
        assertFalse(StoreSessionParsers.parseBlinkitUserSignedIn(null))
        assertFalse(StoreSessionParsers.parseBlinkitUserSignedIn("""{"id":0,"phone":"9876543210"}"""))
        assertTrue(StoreSessionParsers.parseBlinkitUserSignedIn("""{"id":12345,"phone":"9876543210"}"""))

        assertFalse(StoreSessionParsers.parseZeptoUserSignedIn("""{"state":{"isAuth":false,"user":{"id":"u1","mobileNumber":"9876543210"}}}"""))
        assertTrue(StoreSessionParsers.parseZeptoUserSignedIn("""{"state":{"isAuth":true,"user":{"id":"u1","mobileNumber":"9876543210"}}}"""))
    }
}
