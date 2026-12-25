package com.smartsaver.core

import com.smartsaver.core.http.CookieBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.NSHTTPCookie
import platform.Foundation.NSURL
import platform.WebKit.WKHTTPCookieStore
import platform.WebKit.WKWebsiteDataStore
import kotlin.coroutines.resume

class IosCookieBridge(
    private val cookieStore: WKHTTPCookieStore = WKWebsiteDataStore.defaultDataStore().httpCookieStore,
) : CookieBridge {
    override suspend fun getCookieHeader(url: String): String? = withContext(Dispatchers.Main) {
        val nsUrl = NSURL.URLWithString(url) ?: return@withContext null
        val host = nsUrl.host?.lowercase() ?: return@withContext null
        val cookies = getAllCookies()
        val matching = cookies.filter { cookie ->
            val domain = cookie.domain.lowercase().removePrefix(".")
            host == domain || host.endsWith(".$domain")
        }
        if (matching.isEmpty()) {
            null
        } else {
            matching.joinToString("; ") { "${it.name}=${it.value}" }
        }
    }

    override suspend fun persistSetCookies(url: String, setCookieHeaders: List<String>) {
        if (setCookieHeaders.isEmpty()) return
        val nsUrl = NSURL.URLWithString(url) ?: return
        val parsed = setCookieHeaders.flatMap { header ->
            NSHTTPCookie.cookiesWithResponseHeaderFields(
                mapOf<Any?, Any?>("Set-Cookie" to header),
                forURL = nsUrl,
            ).filterIsInstance<NSHTTPCookie>()
        }
        withContext(Dispatchers.Main) {
            parsed.forEach { cookie ->
                setCookieSuspending(cookie)
            }
        }
    }

    override suspend fun snapshot(origin: String): String = withContext(Dispatchers.Main) {
        val nsUrl = NSURL.URLWithString(origin) ?: return@withContext ""
        val host = nsUrl.host?.lowercase() ?: return@withContext ""
        getAllCookies()
            .filter { cookie ->
                val domain = cookie.domain.lowercase().removePrefix(".")
                host == domain || host.endsWith(".$domain")
            }
            .map { "${it.name}=${it.value}" }
            .sorted()
            .joinToString(";")
    }

    private suspend fun getAllCookies(): List<NSHTTPCookie> = suspendCancellableCoroutine { cont ->
        cookieStore.getAllCookies { list ->
            val cookies = list?.filterIsInstance<NSHTTPCookie>().orEmpty()
            if (cont.isActive) {
                cont.resume(cookies)
            }
        }
    }

    private suspend fun setCookieSuspending(cookie: NSHTTPCookie) = suspendCancellableCoroutine { cont ->
        cookieStore.setCookie(cookie) {
            if (cont.isActive) {
                cont.resume(Unit)
            }
        }
    }
}
