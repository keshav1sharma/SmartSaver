package com.smartsaver.android.features.accounts

import android.webkit.CookieManager
import com.smartsaver.core.connectors.BlinkitConnector
import com.smartsaver.core.connectors.InstamartConnector
import com.smartsaver.core.connectors.ZeptoConnector
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.runtime.LiveStoreRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.util.Base64

interface StoreSessionChecker {
    suspend fun isSignedIn(platformId: PlatformId, allowWebViewProbe: Boolean = false): Boolean
}

class AndroidStoreSessionChecker(
    private val liveRuntime: LiveStoreRuntime,
) : StoreSessionChecker {

    override suspend fun isSignedIn(platformId: PlatformId, allowWebViewProbe: Boolean): Boolean =
        when (platformId) {
            PlatformId.INSTAMART -> checkInstamartSignedIn(allowWebViewProbe)
            PlatformId.BBNOW -> checkBbNowSignedIn()
            PlatformId.BLINKIT -> checkBlinkitSignedIn(allowWebViewProbe)
            PlatformId.ZEPTO -> checkZeptoSignedIn(allowWebViewProbe)
            else -> false
        }

    private suspend fun checkInstamartSignedIn(allowWebViewProbe: Boolean): Boolean {
        val cookieHeader = readCookiesFor(InstamartConnector.ORIGIN)
        val fromCookie = StoreSessionParsers.parseInstamartSignedInFromCookieHeader(cookieHeader)
        if (fromCookie != null) return fromCookie
        if (!allowWebViewProbe) return false
        val raw = runCatching {
            liveRuntime.sessionGate.evaluateInPage(
                platformId = PlatformId.INSTAMART,
                origin = InstamartConnector.ORIGIN,
                script = INSTAMART_DOM_SESSION_JS,
                timeoutMs = 5_000L,
            )
        }.getOrNull()
        return StoreSessionParsers.parseInstamartDomSession(raw)
    }

    private suspend fun checkBbNowSignedIn(): Boolean {
        val cookieHeader = readCookiesFor(BIGBASKET_ORIGIN)
        return StoreSessionParsers.parseBbNowSignedInFromCookieHeader(cookieHeader)
    }

    private suspend fun checkBlinkitSignedIn(allowWebViewProbe: Boolean): Boolean {
        if (!allowWebViewProbe) {
            val cookieHeader = readCookiesFor(BlinkitConnector.BASE_URL)
            if (StoreSessionParsers.hasBlinkitSignedInCookieHint(cookieHeader)) {
                return true
            }
            return false
        }
        val tokens = runCatching { liveRuntime.refreshBlinkitTokens() }.getOrNull()
        if (tokens != null && tokens.accessToken.isNotBlank() && tokens.authKey.isNotBlank()) {
            return true
        }
        val raw = runCatching {
            liveRuntime.sessionGate.evaluateInPage(
                platformId = PlatformId.BLINKIT,
                origin = BlinkitConnector.BASE_URL,
                script = BLINKIT_USER_STORAGE_JS,
                timeoutMs = 5_000L,
            )
        }.getOrNull()
        return StoreSessionParsers.parseBlinkitUserSignedIn(raw)
    }

    private suspend fun checkZeptoSignedIn(allowWebViewProbe: Boolean): Boolean {
        val cookieHeader = readCookiesFor(ZeptoConnector.WEB_ORIGIN)
        val fromCookie = StoreSessionParsers.parseZeptoSignedInFromCookieHeader(cookieHeader)
        if (fromCookie != null) return fromCookie
        if (!allowWebViewProbe) return false
        val raw = runCatching {
            liveRuntime.sessionGate.evaluateInPage(
                platformId = PlatformId.ZEPTO,
                origin = ZeptoConnector.WEB_ORIGIN,
                script = ZEPTO_USER_STORAGE_JS,
                timeoutMs = 5_000L,
            )
        }.getOrNull()
        return StoreSessionParsers.parseZeptoUserSignedIn(raw)
    }

    private suspend fun readCookiesFor(origin: String): String? = withContext(Dispatchers.Main) {
        runCatching { CookieManager.getInstance().getCookie(origin) }.getOrNull()
    }

    companion object {
        private const val BIGBASKET_ORIGIN = "https://www.bigbasket.com"

        private const val INSTAMART_DOM_SESSION_JS = """
            (function() {
              try {
                var u = window.___INITIAL_STATE___ && window.___INITIAL_STATE___.user;
                if (u && Number(u.customer_id) > 0 && String(u.mobile || '').replace(/\D/g, '').length >= 10) {
                  return 'SIGNED_IN';
                }
                if (window.App && Number(window.App.userId) > 0) {
                  return 'SIGNED_IN';
                }
                return 'GUEST';
              } catch (e) {
                return 'UNKNOWN';
              }
            })();
        """

        private const val BLINKIT_USER_STORAGE_JS = """
            (function() {
              try {
                return window.localStorage.getItem('user') || '';
              } catch (e) {
                return '';
              }
            })();
        """

        private const val ZEPTO_USER_STORAGE_JS = """
            (function() {
              try {
                return window.localStorage.getItem('user') || '';
              } catch (e) {
                return '';
              }
            })();
        """
    }
}

object StoreSessionParsers {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * Decodes Swiggy's `tid` JWT cookie(s) from a Cookie header.
     * Picks the newest `iat` token when multiple `tid` entries exist.
     * Returns `true` when `user_id` is non-zero, `false` when `user_id` is `"0"`,
     * or `null` when no parseable `tid` JWT is present.
     */
    fun parseInstamartSignedInFromCookieHeader(cookieHeader: String?): Boolean? {
        if (cookieHeader.isNullOrBlank()) return null
        val tidValues = extractCookieValues(cookieHeader, "tid")
        if (tidValues.isEmpty()) return null

        var bestIat = Long.MIN_VALUE
        var bestUserId: String? = null
        var sawValidJwt = false

        for (rawToken in tidValues) {
            val cleaned = rawToken.trim().removeSurrounding("\"")
            val payload = decodeJwtPayload(cleaned) ?: continue
            val obj = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: continue
            sawValidJwt = true
            val iat = (obj["iat"] as? JsonPrimitive)?.longOrNull ?: 0L
            val userId = (obj["user_id"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?: (obj["userId"] as? JsonPrimitive)?.contentOrNull?.trim()
            if (iat >= bestIat) {
                bestIat = iat
                bestUserId = userId
            }
        }

        if (!sawValidJwt) return null
        return !bestUserId.isNullOrBlank() && bestUserId != "0"
    }

    fun parseInstamartDomSession(raw: String?): Boolean =
        raw?.trim()?.removeSurrounding("\"") == "SIGNED_IN"

    fun parseBbNowSignedInFromCookieHeader(cookieHeader: String?): Boolean {
        if (cookieHeader.isNullOrBlank()) return false
        return extractCookieValues(cookieHeader, "BBAUTHTOKEN")
            .any { it.trim().removeSurrounding("\"").isNotBlank() }
    }

    /**
     * Checks Zepto's `.zepto.com` session cookies (`isAuth`, `accessToken`, `user_id`).
     * Returns `true` when `isAuth=true` and either `accessToken` or `user_id` is non-blank,
     * `false` when `isAuth=false`, or `null` when no `isAuth` cookie is present.
     */
    fun parseZeptoSignedInFromCookieHeader(cookieHeader: String?): Boolean? {
        if (cookieHeader.isNullOrBlank()) return null
        val isAuthValues = extractCookieValues(cookieHeader, "isAuth")
            .map { it.trim().removeSurrounding("\"").lowercase() }
        if (isAuthValues.isEmpty()) return null
        if (isAuthValues.last() == "false") return false
        if (isAuthValues.last() != "true") return null
        val hasAccessToken = extractCookieValues(cookieHeader, "accessToken")
            .any { it.trim().removeSurrounding("\"").isNotBlank() }
        val hasUserId = extractCookieValues(cookieHeader, "user_id")
            .any { it.trim().removeSurrounding("\"").isNotBlank() }
        return hasAccessToken || hasUserId
    }

    fun hasBlinkitSignedInCookieHint(cookieHeader: String?): Boolean {
        if (cookieHeader.isNullOrBlank()) return false
        val access = extractCookieValues(cookieHeader, "gr_1_accessToken")
            .firstOrNull { it.trim().isNotBlank() }
        return !access.isNullOrBlank()
    }

    fun parseBlinkitUserSignedIn(rawJson: String?): Boolean {
        if (rawJson.isNullOrBlank()) return false
        val obj = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return false
        val id = (obj["id"] as? JsonPrimitive)?.longOrNull
            ?: (obj["id"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
            ?: 0L
        val phone = (obj["phone"] as? JsonPrimitive)?.contentOrNull
            ?: (obj["phoneNumber"] as? JsonPrimitive)?.contentOrNull
            ?: (obj["mobile"] as? JsonPrimitive)?.contentOrNull
            ?: ""
        return id > 0L && phone.filter(Char::isDigit).length >= 10
    }

    fun parseZeptoUserSignedIn(rawJson: String?): Boolean {
        if (rawJson.isNullOrBlank()) return false
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return false
        val state = (root["state"] as? JsonObject) ?: root
        val isAuth = (state["isAuth"] as? JsonPrimitive)?.booleanOrNull ?: false
        if (!isAuth) return false
        val user = (state["user"] as? JsonObject) ?: return false
        val id = (user["id"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val mobile = (user["mobileNumber"] as? JsonPrimitive)?.contentOrNull
            ?: (user["phoneNumber"] as? JsonPrimitive)?.contentOrNull
            ?: ""
        return id.isNotBlank() && mobile.filter(Char::isDigit).length >= 10
    }

    private fun extractCookieValues(cookieHeader: String, targetName: String): List<String> =
        cookieHeader.split(";")
            .mapNotNull { entry ->
                val idx = entry.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val name = entry.substring(0, idx).trim()
                if (!name.equals(targetName, ignoreCase = false)) return@mapNotNull null
                entry.substring(idx + 1).trim()
            }

    private fun decodeJwtPayload(token: String): String? {
        val parts = token.split(".")
        if (parts.size < 2) return null
        val encoded = parts[1]
            .replace('-', '+')
            .replace('_', '/')
        val padded = when (encoded.length % 4) {
            2 -> "$encoded=="
            3 -> "$encoded="
            else -> encoded
        }
        return runCatching {
            String(Base64.getDecoder().decode(padded), Charsets.UTF_8)
        }.getOrNull()
    }
}
