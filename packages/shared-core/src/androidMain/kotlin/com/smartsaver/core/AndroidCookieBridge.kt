package com.smartsaver.core

import android.webkit.CookieManager
import com.smartsaver.core.http.CookieBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidCookieBridge(
    private val cookieManager: CookieManager = CookieManager.getInstance(),
) : CookieBridge {
    override suspend fun getCookieHeader(url: String): String? = withContext(Dispatchers.IO) {
        cookieManager.getCookie(url)?.takeIf { it.isNotBlank() }
    }

    override suspend fun persistSetCookies(url: String, setCookieHeaders: List<String>) {
        if (setCookieHeaders.isEmpty()) return
        withContext(Dispatchers.IO) {
            setCookieHeaders.forEach { header ->
                cookieManager.setCookie(url, header)
            }
        }
    }

    override suspend fun snapshot(origin: String): String = withContext(Dispatchers.IO) {
        cookieManager.getCookie(origin)
            ?.split(';')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.sorted()
            ?.joinToString(";")
            .orEmpty()
    }

    override suspend fun flush() {
        withContext(Dispatchers.IO) {
            cookieManager.flush()
        }
    }
}
