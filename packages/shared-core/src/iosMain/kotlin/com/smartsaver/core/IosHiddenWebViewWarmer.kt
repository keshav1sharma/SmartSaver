package com.smartsaver.core

import com.smartsaver.core.config.CompiledAllowlists
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.session.HiddenWebViewWarmer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.WebKit.WKContentRuleList
import platform.WebKit.WKContentRuleListStore
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore
import platform.darwin.NSObject
import kotlin.coroutines.resume

@OptIn(ExperimentalForeignApi::class)
class IosHiddenWebViewWarmer : HiddenWebViewWarmer {
    private val mutex = Mutex()
    private val webViews = mutableMapOf<PlatformId, WKWebView>()
    private var compiledRuleList: WKContentRuleList? = null

    override suspend fun warm(platformId: PlatformId, origin: String, timeoutMs: Long) {
        require(CompiledAllowlists.isOriginAllowed(platformId, origin)) {
            "Origin not allowed for ${platformId.wireName}: $origin"
        }
        val url = NSURL.URLWithString(origin) ?: error("Invalid origin URL: $origin")
        val finished = CompletableDeferred<Unit>()

        withTimeout(timeoutMs) {
            withContext(Dispatchers.Main) {
                val webView = getOrCreateWebView(platformId)
                webView.navigationDelegate = object : NSObject(), WKNavigationDelegateProtocol {
                    override fun webView(webView: WKWebView, didFinishNavigation: WKNavigation?) {
                        if (!finished.isCompleted) {
                            finished.complete(Unit)
                        }
                    }
                }
                webView.loadRequest(NSURLRequest.requestWithURL(url))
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
            removed.navigationDelegate = null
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
                webView.navigationDelegate = null
            }
        }
    }

    private suspend fun getOrCreateWebView(platformId: PlatformId): WKWebView {
        mutex.withLock {
            webViews[platformId]?.let { return it }
        }
        val config = WKWebViewConfiguration().apply {
            websiteDataStore = WKWebsiteDataStore.defaultDataStore()
            loadOrCompileRuleList()?.let { ruleList ->
                userContentController.addContentRuleList(ruleList)
            }
        }
        val created = WKWebView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0), configuration = config)
        return mutex.withLock {
            webViews[platformId] ?: created.also { webViews[platformId] = it }
        }
    }

    private suspend fun loadOrCompileRuleList(): WKContentRuleList? {
        compiledRuleList?.let { return it }
        val store = WKContentRuleListStore.defaultStore() ?: return null
        return suspendCancellableCoroutine { cont ->
            store.compileContentRuleListForIdentifier(
                identifier = RULE_LIST_ID,
                encodedContentRuleList = BLOCK_RULES_JSON,
            ) { list, _ ->
                if (list != null) {
                    compiledRuleList = list
                }
                if (cont.isActive) {
                    cont.resume(list)
                }
            }
        }
    }

    companion object {
        private const val RULE_LIST_ID = "smartsaver-warm-block-rules"
        private const val BLOCK_RULES_JSON = """
            [
              {
                "trigger": { "url-filter": ".*", "resource-type": ["image", "font", "media"] },
                "action": { "type": "block" }
              },
              {
                "trigger": { "url-filter": ".*/sw\\.js.*" },
                "action": { "type": "block" }
              }
            ]
        """
    }
}
