package com.smartsaver.core.session

import com.smartsaver.core.model.PlatformId

data class WebViewFetchResponse(
    val statusCode: Int,
    val body: String,
)

interface HiddenWebViewWarmer {
    suspend fun warm(platformId: PlatformId, origin: String, timeoutMs: Long)

    suspend fun fetchInPage(
        platformId: PlatformId,
        origin: String,
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        timeoutMs: Long = 10_000L,
    ): WebViewFetchResponse? = null

    suspend fun evaluateInPage(
        platformId: PlatformId,
        origin: String,
        script: String,
        timeoutMs: Long = 10_000L,
    ): String? = null

    suspend fun dispose(platformId: PlatformId)

    suspend fun disposeAll()

    companion object {
        val BLOCKED_MIME_PREFIXES: List<String> = listOf(
            "image/",
            "font/",
            "video/",
            "audio/",
        )

        val BLOCKED_EXTENSIONS: List<String> = listOf(
            ".png", ".jpg", ".jpeg", ".gif", ".webp", ".svg", ".ico", ".avif",
            ".woff", ".woff2", ".ttf", ".otf", ".eot",
            ".mp4", ".webm", ".ogg", ".mp3", ".wav", ".m4a",
        )

        val BLOCKED_URL_SUBSTRINGS: List<String> = listOf(
            "/sw.js",
        )

        fun shouldBlockUrl(rawUrl: String): Boolean {
            val lower = rawUrl.lowercase().substringBefore('?').substringBefore('#')
            if (BLOCKED_URL_SUBSTRINGS.any { lower.contains(it) }) return true
            return BLOCKED_EXTENSIONS.any { lower.endsWith(it) }
        }
    }
}
