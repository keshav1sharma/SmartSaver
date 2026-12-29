package com.smartsaver.core

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.smartsaver.core.config.CompiledAllowlists
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.session.HiddenWebViewWarmer
import com.smartsaver.core.session.WebViewFetchResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicLong

class AndroidHiddenWebViewWarmer(
    private val context: Context,
) : HiddenWebViewWarmer {
    private val mutex = Mutex()
    private val webViews = mutableMapOf<PlatformId, WebView>()
    private val fetchIdCounter = AtomicLong(0L)

    override suspend fun fetchInPage(
        platformId: PlatformId,
        origin: String,
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String?,
        timeoutMs: Long,
    ): WebViewFetchResponse? {
        require(CompiledAllowlists.isOriginAllowed(platformId, origin)) {
            "Origin not allowed for ${platformId.wireName}: $origin"
        }
        require(CompiledAllowlists.isOriginAllowed(platformId, url)) {
            "URL origin not allowed for ${platformId.wireName}: $url"
        }

        val currentUrl = withContext(Dispatchers.Main) {
            mutex.withLock { webViews[platformId] }?.url
        }
        if (currentUrl.isNullOrBlank() || !currentUrl.startsWith("https://")) {
            warm(platformId, origin, timeoutMs.coerceAtLeast(6_000L))
        }

        val webView = withContext(Dispatchers.Main) {
            getOrCreateWebView(platformId, origin)
        }
        val reqId = "ss_${fetchIdCounter.incrementAndGet()}"
        val safeHeaders = headers.filterKeys { key ->
            val lower = key.lowercase()
            lower != "user-agent" &&
                lower != "origin" &&
                lower != "referer" &&
                lower != "cookie" &&
                lower != "content-length" &&
                lower != "accept-charset" &&
                lower != "alt-used" &&
                lower != "priority"
        }
        val headersJson = JSONObject(safeHeaders).toString()
        val urlLiteral = JSONObject.quote(url)
        val methodLiteral = JSONObject.quote(method.uppercase())
        val reqIdLiteral = JSONObject.quote(reqId)
        val bodyExpr = if (body != null) JSONObject.quote(body) else "undefined"

        val originBase = CompiledAllowlists.extractHttpsOrigin(origin)
        val urlBase = CompiledAllowlists.extractHttpsOrigin(url)
        val credentialsMode = if (isSameOriginOrSameSite(originBase, urlBase)) "include" else "omit"

        val startJs = """
            (function() {
              window.__ssFetch = window.__ssFetch || {};
              var key = $reqIdLiteral;
              window.__ssFetch[key] = "__PENDING__";
              var opts = { method: $methodLiteral, credentials: '$credentialsMode', headers: $headersJson };
              var bodyVal = $bodyExpr;
              if (bodyVal !== undefined) { opts.body = bodyVal; }
              fetch($urlLiteral, opts)
                .then(function(r) {
                  return r.text().then(function(t) {
                    window.__ssFetch[key] = JSON.stringify({ status: r.status, body: t });
                  });
                })
                .catch(function(e) {
                  window.__ssFetch[key] = JSON.stringify({ status: -1, body: String(e && e.message ? e.message : e) });
                });
            })();
        """.trimIndent()

        return withTimeout(timeoutMs) {
            withContext(Dispatchers.Main) {
                webView.evaluateJavascript(startJs, null)
            }
            var result: WebViewFetchResponse? = null
            var missingPolls = 0
            while (result == null) {
                delay(70L)
                val pollDeferred = CompletableDeferred<String?>()
                withContext(Dispatchers.Main) {
                    webView.evaluateJavascript(
                        "(function(){ if(!window.__ssFetch || !($reqIdLiteral in window.__ssFetch)) return '__GONE__'; var v = window.__ssFetch[$reqIdLiteral]; if (v === '__PENDING__') return null; delete window.__ssFetch[$reqIdLiteral]; return v; })()",
                    ) { value ->
                        pollDeferred.complete(value)
                    }
                }
                val raw = pollDeferred.await()
                if (raw == "\"__GONE__\"") {
                    missingPolls += 1
                    if (missingPolls >= 2) {
                        break
                    }
                    continue
                }
                if (!raw.isNullOrBlank() && raw != "null") {
                    val decoded = runCatching {
                        JSONTokener(raw).nextValue() as? String
                    }.getOrNull()
                    if (!decoded.isNullOrBlank()) {
                        val obj = JSONObject(decoded)
                        val status = obj.optInt("status", -1)
                        val respBody = obj.optString("body", "")
                        result = if (status > 0) WebViewFetchResponse(status, respBody) else null
                        if (status <= 0) break
                    }
                }
            }
            result
        }
    }

    override suspend fun evaluateInPage(
        platformId: PlatformId,
        origin: String,
        script: String,
        timeoutMs: Long,
    ): String? {
        require(CompiledAllowlists.isOriginAllowed(platformId, origin)) {
            "Origin not allowed for ${platformId.wireName}: $origin"
        }

        val currentUrl = withContext(Dispatchers.Main) {
            mutex.withLock { webViews[platformId] }?.url
        }
        if (currentUrl.isNullOrBlank() || !currentUrl.startsWith("https://")) {
            warm(platformId, origin, timeoutMs.coerceAtLeast(6_000L))
        }

        val webView = withContext(Dispatchers.Main) {
            getOrCreateWebView(platformId, origin)
        }

        return withTimeout(timeoutMs) {
            val resultDeferred = CompletableDeferred<String?>()
            withContext(Dispatchers.Main) {
                webView.evaluateJavascript(script) { value ->
                    resultDeferred.complete(value)
                }
            }
            val raw = resultDeferred.await()
            if (raw.isNullOrBlank() || raw == "null") {
                null
            } else {
                runCatching {
                    JSONTokener(raw).nextValue() as? String
                }.getOrNull() ?: raw
            }
        }
    }

    override suspend fun warm(platformId: PlatformId, origin: String, timeoutMs: Long) {
        require(CompiledAllowlists.isOriginAllowed(platformId, origin)) {
            "Origin not allowed for ${platformId.wireName}: $origin"
        }
        val finished = CompletableDeferred<Unit>()

        withTimeout(timeoutMs) {
            withContext(Dispatchers.Main) {
                val webView = getOrCreateWebView(platformId, origin)
                webView.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val url = request?.url?.toString() ?: return null
                        val accept = request.requestHeaders["Accept"]?.lowercase().orEmpty()
                        val blockedByMime = HiddenWebViewWarmer.BLOCKED_MIME_PREFIXES.any { prefix ->
                            accept.startsWith(prefix)
                        }
                        return if (blockedByMime || HiddenWebViewWarmer.shouldBlockUrl(url)) {
                            WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                        } else {
                            super.shouldInterceptRequest(view, request)
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        CookieManager.getInstance().flush()
                        if (!finished.isCompleted) {
                            finished.complete(Unit)
                        }
                    }
                }
                webView.loadUrl(origin)
            }
            finished.await()
            awaitExpectedCookies(platformId, origin)
        }
    }

    private suspend fun awaitExpectedCookies(platformId: PlatformId, origin: String) {
        val expected = EXPECTED_COOKIES[platformId] ?: return
        val cm = CookieManager.getInstance()
        val deadlineAttempts = MAX_COOKIE_POLL_ATTEMPTS
        repeat(deadlineAttempts) {
            val raw = cm.getCookie(origin).orEmpty()
            if (expected.any { key -> raw.contains("$key=") }) {
                cm.flush()
                return
            }
            delay(COOKIE_POLL_INTERVAL_MS)
        }
        cm.flush()
    }

    suspend fun clearLoadedPageStorage(platformId: PlatformId) {
        val existing = mutex.withLock { webViews[platformId] } ?: return
        val deferred = CompletableDeferred<Unit>()
        withContext(Dispatchers.Main) {
            val url = existing.url.orEmpty()
            if (!url.startsWith("https://")) {
                deferred.complete(Unit)
                return@withContext
            }
            existing.evaluateJavascript(CLEAR_ORIGIN_STORAGE_JS) {
                deferred.complete(Unit)
            }
        }
        runCatching { withTimeout(1_500L) { deferred.await() } }
    }

    override suspend fun dispose(platformId: PlatformId) {
        val removed = mutex.withLock {
            webViews.remove(platformId)
        } ?: return
        withContext(Dispatchers.Main) {
            removed.stopLoading()
            removed.destroy()
        }
    }

    override suspend fun disposeAll() {
        val removed = mutex.withLock {
            val all = webViews.values.toList()
            webViews.clear()
            all
        }
        withContext(Dispatchers.Main) {
            removed.forEach { webView ->
                webView.stopLoading()
                webView.destroy()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun getOrCreateWebView(platformId: PlatformId, origin: String): WebView {
        mutex.withLock {
            webViews[platformId]?.let { return it }
        }
        val created = WebView(context.applicationContext).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = false
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                val allowedOrigin = CompiledAllowlists.extractHttpsOrigin(origin)
                if (allowedOrigin != null) {
                    WebViewCompat.addWebMessageListener(
                        this,
                        BRIDGE_NAME,
                        setOf(allowedOrigin),
                    ) { _, _, _, _, _ -> }
                }
            }
        }
        val existing = mutex.withLock {
            webViews.putIfAbsent(platformId, created)
        }
        if (existing != null) {
            created.destroy()
            return existing
        }
        return created
    }

    private fun isSameOriginOrSameSite(originBase: String?, urlBase: String?): Boolean {
        if (originBase == null || urlBase == null) return false
        if (originBase.equals(urlBase, ignoreCase = true)) return true
        val originSite = extractSiteDomain(originBase) ?: return false
        val urlSite = extractSiteDomain(urlBase) ?: return false
        return originSite.equals(urlSite, ignoreCase = true)
    }

    private fun extractSiteDomain(origin: String): String? {
        val host = origin
            .substringAfter("://", "")
            .substringBefore('/')
            .substringBefore(':')
            .trim()
            .lowercase()
        if (host.isEmpty()) return null
        val labels = host.split('.').filter { it.isNotEmpty() }
        if (labels.size < 2) return host
        val secondLevelSuffix = setOf("co", "com", "org", "net", "gov", "edu", "ac")
        val takeCount = if (labels.size >= 3 && labels.last().length == 2 && labels[labels.size - 2] in secondLevelSuffix) {
            3
        } else {
            2
        }
        return labels.takeLast(takeCount).joinToString(".")
    }

    companion object {
        private const val BRIDGE_NAME = "SmartSaverWarmBridge"
        private const val COOKIE_POLL_INTERVAL_MS = 250L
        private const val MAX_COOKIE_POLL_ATTEMPTS = 12
        private const val CLEAR_ORIGIN_STORAGE_JS = """
            (function() {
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
              return 'CLEARED';
            })();
        """
        private val EXPECTED_COOKIES: Map<PlatformId, List<String>> = mapOf(
            PlatformId.ZEPTO to listOf("aws-waf-token", "XSRF-TOKEN", "device_id", "session_id"),
            PlatformId.INSTAMART to listOf("aws-waf-token", "__SW", "_device_id"),
            PlatformId.BLINKIT to listOf("gr_1_deviceId"),
            PlatformId.BBNOW to listOf("csurftoken", "_bb_vid"),
        )
    }
}
