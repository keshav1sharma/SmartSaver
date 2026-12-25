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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayInputStream

class AndroidHiddenWebViewWarmer(
    private val context: Context,
) : HiddenWebViewWarmer {
    private val mutex = Mutex()
    private val webViews = mutableMapOf<PlatformId, WebView>()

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
        }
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

    companion object {
        private const val BRIDGE_NAME = "SmartSaverWarmBridge"
    }
}
