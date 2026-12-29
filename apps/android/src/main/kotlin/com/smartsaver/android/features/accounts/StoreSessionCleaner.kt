package com.smartsaver.android.features.accounts

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import com.smartsaver.core.AndroidHiddenWebViewWarmer
import com.smartsaver.core.model.PlatformId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

object StoreSessionCleaner {

    private val EXTRA_ORIGINS_BY_PLATFORM: Map<PlatformId, Set<String>> = mapOf(
        PlatformId.BLINKIT to setOf(
            "https://blinkit.com",
            "https://www.blinkit.com",
            "https://grofers.com",
            "https://www.grofers.com",
        ),
        PlatformId.ZEPTO to setOf(
            "https://www.zepto.com",
            "https://zepto.com",
            "https://bff-gateway.zepto.com",
            "https://www.zeptonow.com",
            "https://zeptonow.com",
        ),
        PlatformId.INSTAMART to setOf(
            "https://www.swiggy.com",
            "https://swiggy.com",
        ),
        PlatformId.BBNOW to setOf(
            "https://www.bigbasket.com",
            "https://bigbasket.com",
        ),
    )

    private val KNOWN_AUTH_COOKIES_BY_PLATFORM: Map<PlatformId, Set<String>> = mapOf(
        PlatformId.BLINKIT to setOf(
            "gr_1_accessToken",
            "gr_1_deviceId",
            "gr_1_authKey",
            "access_token",
            "auth_key",
            "sessionid",
        ),
        PlatformId.ZEPTO to setOf(
            "accessToken",
            "refreshToken",
            "isAuth",
            "user_id",
            "session_id",
            "device_id",
            "ssi",
            "XSRF-TOKEN",
            "csrfSecret",
        ),
        PlatformId.INSTAMART to setOf(
            "tid",
            "_session_tid",
            "_guest_tid",
            "token",
            "_is_logged_in",
            "_swiggy_one_abuse_breach",
            "_swiggy_one_device_limit",
            "__SW",
            "_sid",
            "_cid",
            "_device_id",
            "_swuid",
            "userLocation",
            "dadl",
        ),
        PlatformId.BBNOW to setOf(
            "BBAUTHTOKEN",
            "access_token",
            "sessionid",
            "customer_hash",
            "_bb_mid",
            "_bb_vid",
            "_bb_cid",
            "_bb_aid",
            "_bb_member_class",
            "csurftoken",
            "csrftoken",
            "_bb_addressinfo",
            "_bb_pin_code",
        ),
    )

    private val SECOND_LEVEL_PUBLIC_SUFFIXES = setOf("co", "com", "org", "net", "gov", "edu", "ac")

    suspend fun clearStoreSession(
        context: Context,
        platformId: PlatformId,
        configuredOrigins: Collection<String>,
        hiddenWebViewWarmer: AndroidHiddenWebViewWarmer,
        signOutRuntime: suspend () -> Unit,
    ) {
        val origins = targetOrigins(platformId, configuredOrigins)

        // 1. Clear in-page localStorage / sessionStorage / IndexedDB / CacheStorage if already loaded.
        runCatching { hiddenWebViewWarmer.clearLoadedPageStorage(platformId) }

        // 2. Evict connector state, reset tokens, and dispose the hidden WebView so stale RAM state is gone.
        runCatching { signOutRuntime() }

        // 3. Synchronously wipe localStorage / sessionStorage via offline inline HTML (works even after cold restart
        //    when no WebView for this store is currently loaded), delete WebStorage origins, and expire all cookies.
        runCatching { clearOriginStorageOffline(context, origins) }

        withContext(Dispatchers.Main) {
            val webStorage = WebStorage.getInstance()
            origins.forEach { origin ->
                val normalized = origin.trimEnd('/')
                runCatching { webStorage.deleteOrigin(normalized) }
                runCatching { webStorage.deleteOrigin("$normalized/") }
            }

            val cookieManager = CookieManager.getInstance()
            val extraNames = KNOWN_AUTH_COOKIES_BY_PLATFORM[platformId].orEmpty()
            origins.forEach { origin ->
                val existingNames = extractCookieNames(cookieManager.getCookie(origin))
                val namesToClear = existingNames + extraNames
                if (namesToClear.isEmpty()) return@forEach
                val host = runCatching { Uri.parse(origin).host?.lowercase() }.getOrNull().orEmpty()
                val domainScopes = domainScopesForHost(host)
                namesToClear.forEach { name ->
                    buildExpirationHeaders(name, domainScopes).forEach { header ->
                        cookieManager.setCookie(origin, header)
                    }
                }
            }
            cookieManager.flush()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun clearOriginStorageOffline(context: Context, origins: Collection<String>) {
        withContext(Dispatchers.Main) {
            val webView = WebView(context.applicationContext)
            try {
                webView.settings.javaScriptEnabled = true
                webView.settings.domStorageEnabled = true
                @Suppress("DEPRECATION")
                webView.settings.databaseEnabled = true
                webView.settings.allowFileAccess = false
                webView.settings.allowContentAccess = false
                for (origin in origins) {
                    val done = CompletableDeferred<Unit>()
                    webView.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (!done.isCompleted) done.complete(Unit)
                        }
                    }
                    webView.loadDataWithBaseURL(
                        origin,
                        CLEAR_STORAGE_HTML,
                        "text/html",
                        "utf-8",
                        null,
                    )
                    runCatching { withTimeout(1_200L) { done.await() } }
                }
            } finally {
                webView.stopLoading()
                webView.destroy()
            }
        }
    }

    private const val CLEAR_STORAGE_HTML = """
        <!doctype html><html><head><meta charset="utf-8"/><script>
          try { window.localStorage.clear(); } catch (e) {}
          try { window.sessionStorage.clear(); } catch (e) {}
          try {
            if (window.indexedDB && typeof window.indexedDB.databases === 'function') {
              window.indexedDB.databases().then(function(dbs) {
                (dbs || []).forEach(function(d) {
                  if (d && d.name) window.indexedDB.deleteDatabase(d.name);
                });
              });
            }
          } catch (e) {}
          try {
            if (window.caches && typeof window.caches.keys === 'function') {
              window.caches.keys().then(function(keys) {
                (keys || []).forEach(function(k) { window.caches.delete(k); });
              });
            }
          } catch (e) {}
        </script></head><body></body></html>
    """

    internal fun targetOrigins(platformId: PlatformId, configuredOrigins: Collection<String>): Set<String> =
        buildSet {
            configuredOrigins.mapNotNull { normalizeHttpsOrigin(it) }.forEach(::add)
            EXTRA_ORIGINS_BY_PLATFORM[platformId].orEmpty().forEach(::add)
        }

    internal fun extractCookieNames(cookieHeader: String?): Set<String> {
        if (cookieHeader.isNullOrBlank()) return emptySet()
        return cookieHeader.split(";")
            .mapNotNull { entry ->
                val idx = entry.indexOf('=')
                val rawName = if (idx >= 0) entry.substring(0, idx) else entry
                rawName.trim().takeIf { it.isNotEmpty() }
            }
            .toSet()
    }

    /**
     * Returns cookie Domain attribute candidates for [host]. `null` means host-only (no Domain attribute).
     * Chromium requires the Domain attribute to match the cookie's stored domain scope to expire it.
     */
    internal fun domainScopesForHost(host: String): List<String?> {
        val clean = host.trim().trimStart('.').lowercase()
        if (clean.isEmpty()) return listOf(null)
        val scopes = linkedSetOf<String?>(null, clean, ".$clean")
        val base = extractRegistrableDomain(clean)
        if (!base.isNullOrEmpty()) {
            scopes.add(base)
            scopes.add(".$base")
            scopes.add("www.$base")
            scopes.add(".www.$base")
        }
        return scopes.toList()
    }

    internal fun buildExpirationHeaders(cookieName: String, domainScopes: List<String?>): List<String> {
        val suffixVariants = listOf(
            "",
            "; Secure",
            "; Secure; SameSite=None",
            "; Secure; SameSite=Lax",
        )
        return buildList {
            for (domain in domainScopes) {
                val domainPart = if (domain != null) "; Domain=$domain" else ""
                for (attr in suffixVariants) {
                    add("$cookieName=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/$domainPart$attr")
                }
            }
        }
    }

    private fun extractRegistrableDomain(host: String): String? {
        val labels = host.split('.').filter { it.isNotEmpty() }
        if (labels.size < 2) return null
        val takeCount = if (
            labels.size >= 3 &&
            labels.last().length == 2 &&
            labels[labels.size - 2] in SECOND_LEVEL_PUBLIC_SUFFIXES
        ) {
            3
        } else {
            2
        }
        return labels.takeLast(takeCount).joinToString(".")
    }

    private fun normalizeHttpsOrigin(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        return if (trimmed.startsWith("https://")) trimmed else null
    }
}
