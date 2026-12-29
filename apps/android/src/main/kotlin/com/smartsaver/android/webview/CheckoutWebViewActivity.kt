package com.smartsaver.android.webview

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.core.config.CompiledAllowlists
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderConfig
import org.json.JSONObject

class CheckoutWebViewActivity : ComponentActivity() {
    private var webView: WebView? = null
    private var isLoading by mutableStateOf(true)
    private var loadProgress by mutableIntStateOf(0)
    private var mainFrameError by mutableStateOf<String?>(null)
    private var statusMessage by mutableStateOf<String?>(null)
    private var preloadInjected = false
    private var indexedDbCleared = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val platformWireName = intent.getStringExtra(EXTRA_PLATFORM_ID).orEmpty()
        val platformId = PlatformId.entries.firstOrNull { it.wireName == platformWireName }
            ?: run {
                finish()
                return
            }

        val config = StoreCatalog.defaultConfigs[platformId]
            ?: run {
                finish()
                return
            }

        val checkoutUrl = intent.getStringExtra(EXTRA_CHECKOUT_URL)
            ?.takeIf { CompiledAllowlists.isOriginAllowed(platformId, it) }
            ?: config.deepLinks.checkoutCandidates.firstOrNull()
            ?: run {
                finish()
                return
            }

        val preloadMap = parsePreloadJson(intent.getStringExtra(EXTRA_LOCAL_STORAGE_PRELOAD_JSON))
        val clearIndexedDb = intent.getBooleanExtra(EXTRA_CLEAR_INDEXED_DB, false)
        val handoffNote = intent.getStringExtra(EXTRA_APP_HANDOFF_NOTE)
            ?: config.capabilities.appHandoffNote
        val shareCartUrl = intent.getStringExtra(EXTRA_SHARE_CART_URL)
        val storeMeta = StoreCatalog.metadata(platformId)
        val interceptor = StoreAppLinksInterceptor(platformId, config.webviewRules)

        CookieManager.getInstance().flush()

        val initialOrigin = CompiledAllowlists.extractHttpsOrigin(checkoutUrl)
        val initialUrl = if (preloadMap.isNotEmpty() && initialOrigin != null) {
            "$initialOrigin/"
        } else {
            checkoutUrl
        }

        setContent {
            SmartSaverTheme {
                CheckoutWebViewScreen(
                    storeName = storeMeta.displayName,
                    canOpenNativeApp = config.capabilities.appHandoffSupport != AppHandoffSupport.UNSUPPORTED,
                    handoffNote = handoffNote,
                    statusMessage = statusMessage,
                    mainFrameError = mainFrameError,
                    isLoading = isLoading,
                    loadProgress = loadProgress,
                    onRetry = {
                        mainFrameError = null
                        isLoading = true
                        loadProgress = 10
                        webView?.reload()
                    },
                    onOpenNativeApp = {
                        launchNativeHandoff(
                            context = this,
                            platformId = platformId,
                            config = config,
                            shareCartUrl = shareCartUrl,
                        )
                    },
                    onDone = ::finish,
                    webViewFactory = { context ->
                        createConfiguredWebView(
                            context = context,
                            platformId = platformId,
                            interceptor = interceptor,
                            targetCheckoutUrl = checkoutUrl,
                            preloadMap = preloadMap,
                            clearIndexedDb = clearIndexedDb,
                        ).also { created ->
                            webView = created
                            created.loadUrl(initialUrl)
                        }
                    },
                )
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(
        context: Context,
        platformId: PlatformId,
        interceptor: StoreAppLinksInterceptor,
        targetCheckoutUrl: String,
        preloadMap: Map<String, String>,
        clearIndexedDb: Boolean,
    ): WebView = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        @Suppress("DEPRECATION")
        settings.databaseEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.loadsImagesAutomatically = true
        settings.blockNetworkImage = false
        settings.blockNetworkLoads = false
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.mediaPlaybackRequiresUserGesture = true
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(true)
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.offscreenPreRaster = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
        }
        settings.userAgentString = settings.userAgentString
            .replace("; wv", "")
            .replace("Version/4.0 ", "")

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                loadProgress = newProgress.coerceIn(0, 100)
                if (newProgress >= 100) {
                    isLoading = false
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean {
                val host = view ?: return false
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val popupWebView = WebView(host.context).apply {
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            popup: WebView,
                            request: WebResourceRequest,
                        ): Boolean {
                            if (!handleNavigation(request.url?.toString(), interceptor)) {
                                host.loadUrl(request.url.toString())
                            }
                            popup.post { popup.destroy() }
                            return true
                        }
                    }
                }
                transport.webView = popupWebView
                resultMsg.sendToTarget()
                return true
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean = handleNavigation(request.url?.toString(), interceptor)

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                isLoading = true
                loadProgress = 10
                mainFrameError = null
                if (clearIndexedDb && !indexedDbCleared && url != null &&
                    CompiledAllowlists.isOriginAllowed(platformId, url)
                ) {
                    indexedDbCleared = true
                    view.evaluateJavascript(CLEAR_INDEXED_DB_SCRIPT, null)
                }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                isLoading = false
                loadProgress = 100
                if (preloadMap.isNotEmpty() && !preloadInjected && url != null &&
                    CompiledAllowlists.isOriginAllowed(platformId, url)
                ) {
                    preloadInjected = true
                    val script = buildLocalStoragePreloadScript(preloadMap)
                    view.evaluateJavascript(script) {
                        if (url.trimEnd('/') != targetCheckoutUrl.trimEnd('/')) {
                            view.loadUrl(targetCheckoutUrl)
                        }
                    }
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                if (request.isForMainFrame) {
                    isLoading = false
                    mainFrameError = error.description?.toString()?.takeIf { it.isNotBlank() }
                        ?: "Unable to load store page."
                }
            }
        }
    }

    private fun handleNavigation(url: String?, interceptor: StoreAppLinksInterceptor): Boolean =
        when (val decision = interceptor.decide(url)) {
            is NavigationDecision.AllowInWebView -> false
            is NavigationDecision.LaunchExternalUpi -> {
                launchExternalUpi(decision.uri)
                true
            }
            is NavigationDecision.Block -> {
                statusMessage = "Blocked external redirect to keep checkout in-app."
                true
            }
        }

    private fun launchExternalUpi(uriString: String) {
        try {
            val upiIntent = Intent(Intent.ACTION_VIEW, Uri.parse(uriString))
            startActivity(upiIntent)
        } catch (_: ActivityNotFoundException) {
            statusMessage = "No UPI app found to handle this payment request."
        }
    }

    override fun onDestroy() {
        webView?.stopLoading()
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PLATFORM_ID = "com.smartsaver.android.extra.CHECKOUT_PLATFORM_ID"
        const val EXTRA_CHECKOUT_URL = "com.smartsaver.android.extra.CHECKOUT_URL"
        const val EXTRA_LOCAL_STORAGE_PRELOAD_JSON = "com.smartsaver.android.extra.LOCAL_STORAGE_PRELOAD_JSON"
        const val EXTRA_CLEAR_INDEXED_DB = "com.smartsaver.android.extra.CLEAR_INDEXED_DB"
        const val EXTRA_APP_HANDOFF_NOTE = "com.smartsaver.android.extra.APP_HANDOFF_NOTE"
        const val EXTRA_SHARE_CART_URL = "com.smartsaver.android.extra.SHARE_CART_URL"

        private const val CLEAR_INDEXED_DB_SCRIPT = """
            (function() {
              if (!window.indexedDB || !window.indexedDB.databases) return;
              window.indexedDB.databases().then(function(dbs) {
                dbs.forEach(function(db) {
                  if (db && db.name) window.indexedDB.deleteDatabase(db.name);
                });
              }).catch(function() {});
            })();
        """

        fun createIntent(
            context: Context,
            platformId: PlatformId,
            checkoutUrl: String,
            localStoragePreload: Map<String, String> = emptyMap(),
            clearIndexedDbBeforeLoad: Boolean = false,
            appHandoffNote: String? = null,
            shareCartUrl: String? = null,
        ): Intent = Intent(context, CheckoutWebViewActivity::class.java).apply {
            putExtra(EXTRA_PLATFORM_ID, platformId.wireName)
            putExtra(EXTRA_CHECKOUT_URL, checkoutUrl)
            if (localStoragePreload.isNotEmpty()) {
                val json = JSONObject(localStoragePreload).toString()
                putExtra(EXTRA_LOCAL_STORAGE_PRELOAD_JSON, json)
            }
            putExtra(EXTRA_CLEAR_INDEXED_DB, clearIndexedDbBeforeLoad)
            appHandoffNote?.let { putExtra(EXTRA_APP_HANDOFF_NOTE, it) }
            shareCartUrl?.let { putExtra(EXTRA_SHARE_CART_URL, it) }
        }

        fun buildLocalStoragePreloadScript(entries: Map<String, String>): String {
            if (entries.isEmpty()) return ""
            val statements = entries.entries.joinToString("\n") { (key, value) ->
                "try { window.localStorage.setItem(${JSONObject.quote(key)}, ${JSONObject.quote(value)}); } catch (e) {}"
            }
            return "(function() {\n$statements\n})();"
        }

        private fun parsePreloadJson(rawJson: String?): Map<String, String> {
            if (rawJson.isNullOrBlank()) return emptyMap()
            return try {
                val obj = JSONObject(rawJson)
                buildMap {
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        put(key, obj.optString(key, ""))
                    }
                }
            } catch (_: Exception) {
                emptyMap()
            }
        }

        fun launchNativeHandoff(
            context: Context,
            platformId: PlatformId,
            config: ProviderConfig,
            shareCartUrl: String? = null,
        ): Boolean {
            val deepLinks = config.deepLinks
            val packages = deepLinks.androidPackages

            val shareCandidate = shareCartUrl?.takeIf {
                it.isNotBlank() && isAllowedShareCartLink(platformId, config, it)
            }
            val checkoutCandidates = buildList {
                shareCandidate?.let(::add)
                deepLinks.checkoutCandidates
                    .filter { CompiledAllowlists.isOriginAllowed(platformId, it) }
                    .forEach(::add)
            }.distinct()

            for (pkg in packages) {
                for (candidate in checkoutCandidates) {
                    if (tryStartViewIntent(context, candidate, pkg)) return true
                }
            }

            for (candidate in checkoutCandidates) {
                if (tryStartViewIntent(context, candidate, null)) return true
            }

            val appHomeUrl = deepLinks.appHomeUrl?.takeIf {
                CompiledAllowlists.isOriginAllowed(platformId, it)
            }
            if (appHomeUrl != null) {
                for (pkg in packages) {
                    if (tryStartViewIntent(context, appHomeUrl, pkg)) return true
                }
            }

            for (pkg in packages) {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
                if (launchIntent != null) {
                    return try {
                        context.startActivity(launchIntent)
                        true
                    } catch (_: ActivityNotFoundException) {
                        false
                    }
                }
            }

            val playStoreId = deepLinks.storeListingIds.android
            if (!playStoreId.isNullOrBlank()) {
                if (tryStartViewIntent(context, "market://details?id=$playStoreId", null)) return true
                if (tryStartViewIntent(context, "https://play.google.com/store/apps/details?id=$playStoreId", null)) {
                    return true
                }
            }

            val fallbackWebUrl = deepLinks.fallbackWebUrl?.takeIf {
                CompiledAllowlists.isOriginAllowed(platformId, it)
            }
            if (fallbackWebUrl != null) {
                return tryStartViewIntent(context, fallbackWebUrl, null)
            }

            return false
        }

        private fun isAllowedShareCartLink(
            platformId: PlatformId,
            config: ProviderConfig,
            url: String,
        ): Boolean {
            if (CompiledAllowlists.isOriginAllowed(platformId, url)) return true
            if (config.deepLinks.iosUrlSchemes.any { scheme -> url.startsWith(scheme, ignoreCase = true) }) {
                return true
            }
            val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return false
            val scheme = parsed.scheme?.lowercase().orEmpty()
            val host = parsed.host?.lowercase().orEmpty()
            return when (platformId) {
                PlatformId.BLINKIT -> {
                    scheme == "grofers" ||
                        scheme == "blinkit" ||
                        (scheme == "https" && (
                            host == "link.blinkit.com" ||
                                host == "blinkit.onelink.me" ||
                                host.endsWith(".blinkit.com") ||
                                host == "grofers.com" ||
                                host.endsWith(".grofers.com")
                            ))
                }
                else -> false
            }
        }

        private fun tryStartViewIntent(context: Context, uriString: String, packageName: String?): Boolean =
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).apply {
                    packageName?.let { setPackage(it) }
                }
                context.startActivity(intent)
                true
            } catch (_: ActivityNotFoundException) {
                false
            }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CheckoutWebViewScreen(
    storeName: String,
    canOpenNativeApp: Boolean,
    handoffNote: String?,
    statusMessage: String?,
    mainFrameError: String?,
    isLoading: Boolean,
    loadProgress: Int,
    onRetry: () -> Unit,
    onOpenNativeApp: () -> Unit,
    onDone: () -> Unit,
    webViewFactory: (Context) -> WebView,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors

    Scaffold(
        containerColor = scheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = storeName,
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "In-App Checkout",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    if (canOpenNativeApp) {
                        TextButton(
                            onClick = onOpenNativeApp,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurfaceVariant),
                        ) {
                            Text("Open Native App", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    TextButton(
                        onClick = onDone,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = scheme.primary,
                        ),
                    ) {
                        Text("Done", style = MaterialTheme.typography.labelLarge)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = scheme.surface,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(scheme.background)
                .padding(innerPadding),
        ) {
            if (isLoading) {
                LinearProgressIndicator(
                    progress = { (loadProgress / 100f).coerceIn(0.05f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = scheme.primary,
                    trackColor = scheme.secondaryContainer,
                )
            }

            if (!mainFrameError.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    color = scheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = mainFrameError,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onErrorContainer,
                        )
                        TextButton(
                            onClick = onRetry,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = scheme.onErrorContainer,
                            ),
                        ) {
                            Text("Retry", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            if (!handoffNote.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    color = colors.savingsBg,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = handoffNote,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.savingsText,
                    )
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    color = colors.amberBg,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.amberText,
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.cardSurface),
            ) {
                AndroidView(
                    factory = webViewFactory,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
