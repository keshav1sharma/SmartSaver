package com.smartsaver.core.http

interface CookieBridge {
    suspend fun getCookieHeader(url: String): String?

    suspend fun persistSetCookies(url: String, setCookieHeaders: List<String>)

    suspend fun snapshot(origin: String): String

    suspend fun flush() {}
}
