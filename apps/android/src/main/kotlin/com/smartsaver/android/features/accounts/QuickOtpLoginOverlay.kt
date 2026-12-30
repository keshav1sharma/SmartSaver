package com.smartsaver.android.features.accounts

import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.ui.components.StoreLogo
import com.smartsaver.android.ui.theme.BotanicalMonoStyle
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.core.config.CompiledAllowlists
import com.smartsaver.core.connectors.BlinkitConnector
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.InstamartConnector
import com.smartsaver.core.model.PlatformId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONTokener

private enum class QuickOtpStep {
    PREPARING,
    ENTER_PHONE,
    SUBMITTING_PHONE,
    ENTER_OTP,
    VERIFYING_OTP,
    ERROR,
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun QuickOtpLoginOverlay(
    platformId: PlatformId,
    initialPhoneNumber: String,
    selectedPin: DeliveryPin?,
    onDismiss: () -> Unit,
    onFallbackToWebView: () -> Unit,
    onSignedIn: (savedPhone10: String?) -> Unit,
) {
    val spec = remember(platformId) { StoreLoginScripts.specFor(platformId) }
    if (spec == null) {
        LaunchedEffect(platformId) {
            onFallbackToWebView()
        }
        return
    }

    val meta = remember(platformId) { StoreCatalog.metadata(platformId) }
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    val scope = rememberCoroutineScope()

    var step by remember(platformId) { mutableStateOf(QuickOtpStep.PREPARING) }
    var phoneInput by remember(platformId, initialPhoneNumber) {
        mutableStateOf(initialPhoneNumber.filter(Char::isDigit).takeLast(10))
    }
    var otpInput by remember(platformId) { mutableStateOf("") }
    var inlineError by remember(platformId) { mutableStateOf<String?>(null) }
    var fatalError by remember(platformId) { mutableStateOf<String?>(null) }
    var webViewRef by remember(platformId) { mutableStateOf<WebView?>(null) }
    var pageLoadedCount by remember(platformId) { mutableIntStateOf(0) }
    var retryEpoch by remember(platformId) { mutableIntStateOf(0) }
    var completed by remember(platformId) { mutableStateOf(false) }

    BackHandler {
        onDismiss()
    }

    fun finishSignedIn(savedPhone: String?) {
        if (completed) return
        completed = true
        CookieManager.getInstance().flush()
        onSignedIn(savedPhone?.filter(Char::isDigit)?.takeLast(10)?.takeIf { it.length == 10 })
    }

    fun hasFastCookieSession(): Boolean = when (platformId) {
        PlatformId.INSTAMART -> {
            val raw = CookieManager.getInstance().getCookie(InstamartConnector.ORIGIN)
            val deviceLimitHit = raw?.contains("_swiggy_one_abuse_breach=true", ignoreCase = true) == true
            !deviceLimitHit && StoreSessionParsers.parseInstamartSignedInFromCookieHeader(raw) == true
        }
        PlatformId.BBNOW -> {
            val raw = CookieManager.getInstance().getCookie("https://www.bigbasket.com")
            StoreSessionParsers.parseBbNowSignedInFromCookieHeader(raw)
        }
        PlatformId.ZEPTO -> {
            val raw = CookieManager.getInstance().getCookie("https://www.zepto.com")
            StoreSessionParsers.parseZeptoSignedInFromCookieHeader(raw) == true
        }
        PlatformId.BLINKIT -> {
            val raw = CookieManager.getInstance().getCookie(BlinkitConnector.BASE_URL)
            StoreSessionParsers.hasBlinkitSignedInCookieHint(raw)
        }
        else -> false
    }

    // Step 1: Prepare hidden WebView until phone screen is visible (or already signed in).
    LaunchedEffect(platformId, webViewRef, retryEpoch) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (step != QuickOtpStep.PREPARING) return@LaunchedEffect

        if (hasFastCookieSession()) {
            finishSignedIn(null)
            return@LaunchedEffect
        }

        val deadline = System.currentTimeMillis() + spec.prepareTimeoutMs
        while (System.currentTimeMillis() < deadline && step == QuickOtpStep.PREPARING && !completed) {
            if (hasFastCookieSession()) {
                finishSignedIn(null)
                return@LaunchedEffect
            }
            if (pageLoadedCount > 0) {
                val probe = evalJsString(wv, StoreLoginScripts.probeAndPrepareJs(platformId))
                when {
                    probe == "ALREADY_SIGNED_IN" -> {
                        finishSignedIn(null)
                        return@LaunchedEffect
                    }
                    probe == "PHONE_SCREEN" -> {
                        inlineError = null
                        step = QuickOtpStep.ENTER_PHONE
                        return@LaunchedEffect
                    }
                    probe == "BOT_BLOCKED" -> {
                        fatalError = "${meta.displayName} requested a quick verification check. Continue on ${meta.displayName}'s site instead."
                        step = QuickOtpStep.ERROR
                        return@LaunchedEffect
                    }
                }
            }
            delay(400L)
        }
        if (step == QuickOtpStep.PREPARING && !completed) {
            fatalError = "Taking longer than expected to open ${meta.displayName}'s login form. You can retry or sign in directly on ${meta.displayName}'s website."
            step = QuickOtpStep.ERROR
        }
    }

    fun submitPhoneNumber() {
        val cleanPhone = phoneInput.filter(Char::isDigit).takeLast(10)
        if (cleanPhone.length != 10) {
            inlineError = "Enter a valid 10-digit mobile number."
            return
        }
        val wv = webViewRef ?: return
        inlineError = null
        step = QuickOtpStep.SUBMITTING_PHONE

        scope.launch {
            var submitted = false
            val submitBudgetMs = if (platformId == PlatformId.BBNOW) 16_000L else 8_000L
            val submitDeadline = System.currentTimeMillis() + submitBudgetMs
            while (System.currentTimeMillis() < submitDeadline && !submitted && !completed) {
                val res = evalJsString(wv, StoreLoginScripts.submitPhoneJs(platformId, cleanPhone))
                when {
                    res == "SUBMITTED" -> submitted = true
                    res.startsWith("ERROR:") -> {
                        inlineError = res.removePrefix("ERROR:").ifBlank { "Unable to submit phone number." }
                        step = QuickOtpStep.ENTER_PHONE
                        return@launch
                    }
                    else -> delay(350L)
                }
            }

            if (!submitted) {
                fatalError = "Could not reach ${meta.displayName}'s continue button. Sign in directly on ${meta.displayName}'s website instead."
                step = QuickOtpStep.ERROR
                return@launch
            }

            val otpDeadline = System.currentTimeMillis() + spec.otpScreenTimeoutMs
            while (System.currentTimeMillis() < otpDeadline && !completed) {
                val otpProbe = evalJsString(wv, StoreLoginScripts.probeOtpScreenJs(platformId))
                when {
                    otpProbe == "OTP_SCREEN" -> {
                        otpInput = ""
                        inlineError = null
                        step = QuickOtpStep.ENTER_OTP
                        return@launch
                    }
                    otpProbe.startsWith("ERROR:") -> {
                        inlineError = otpProbe.removePrefix("ERROR:").ifBlank { "Invalid mobile number." }
                        step = QuickOtpStep.ENTER_PHONE
                        return@launch
                    }
                    else -> delay(350L)
                }
            }

            if (!completed) {
                fatalError = "${meta.displayName} didn't show the OTP screen in time. Try signing in directly on ${meta.displayName}'s website."
                step = QuickOtpStep.ERROR
            }
        }
    }

    fun submitOtpCode() {
        val cleanOtp = otpInput.filter(Char::isDigit)
        if (cleanOtp.length != spec.otpLength) {
            inlineError = "Enter the ${spec.otpLength}-digit OTP sent to +91 $phoneInput."
            return
        }
        val wv = webViewRef ?: return
        inlineError = null
        step = QuickOtpStep.VERIFYING_OTP

        scope.launch {
            var submitted = false
            val submitDeadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < submitDeadline && !submitted && !completed) {
                CookieManager.getInstance().flush()
                if (hasFastCookieSession()) {
                    finishSignedIn(phoneInput)
                    return@launch
                }
                val res = evalJsString(wv, StoreLoginScripts.submitOtpJs(platformId, cleanOtp))
                when {
                    res == "ALREADY_SIGNED_IN" -> {
                        finishSignedIn(phoneInput)
                        return@launch
                    }
                    res == "SUBMITTED" -> submitted = true
                    res.startsWith("ERROR:") -> {
                        inlineError = res.removePrefix("ERROR:").ifBlank { "Could not submit OTP." }
                        step = QuickOtpStep.ENTER_OTP
                        return@launch
                    }
                    else -> delay(350L)
                }
            }

            if (!submitted) {
                inlineError = "Could not submit OTP. Please try again or use ${meta.displayName}'s website."
                step = QuickOtpStep.ENTER_OTP
                return@launch
            }

            val verifyDeadline = System.currentTimeMillis() + spec.verifyTimeoutMs
            while (System.currentTimeMillis() < verifyDeadline && !completed) {
                CookieManager.getInstance().flush()
                if (hasFastCookieSession()) {
                    finishSignedIn(phoneInput)
                    return@launch
                }
                val verifyProbe = evalJsString(wv, StoreLoginScripts.probeVerifyOtpJs(platformId))
                when (verifyProbe) {
                    "VERIFIED" -> {
                        delay(450L)
                        finishSignedIn(phoneInput)
                        return@launch
                    }
                    "DEVICE_LIMIT" -> {
                        fatalError = "${meta.displayName} reached its 2-device login limit. Open ${meta.displayName}'s site to sign out from an old device, then try again."
                        step = QuickOtpStep.ERROR
                        return@launch
                    }
                    "INVALID_OTP" -> {
                        CookieManager.getInstance().flush()
                        if (hasFastCookieSession()) {
                            finishSignedIn(phoneInput)
                            return@launch
                        }
                        otpInput = ""
                        inlineError = "Incorrect OTP. Please double-check the SMS and try again."
                        step = QuickOtpStep.ENTER_OTP
                        return@launch
                    }
                    else -> delay(400L)
                }
            }

            if (!completed) {
                fatalError = "Verification timed out. Try signing in directly on ${meta.displayName}'s website."
                step = QuickOtpStep.ERROR
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Hidden WebView kept at full viewport dimensions (alpha = 0f) underneath the opaque UI
        // so React layouts and getBoundingClientRect() visibility checks evaluate normally.
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .alpha(0f),
            factory = { ctx ->
                val allowedOrigins = CompiledAllowlists.ALLOWED_ORIGINS[platformId].orEmpty()
                val allowedHosts = allowedOrigins.mapNotNull { Uri.parse(it).host?.lowercase() }.toSet()
                WebView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    @Suppress("DEPRECATION")
                    settings.databaseEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.loadsImagesAutomatically = true
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    settings.userAgentString = settings.userAgentString
                        .replace("; wv", "")
                        .replace("Version/4.0 ", "")

                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) &&
                        allowedOrigins.isNotEmpty()
                    ) {
                        WebViewCompat.addWebMessageListener(
                            this,
                            StoreLoginScripts.BRIDGE_NAME,
                            allowedOrigins,
                        ) { _, _, _, _, _ -> }
                    }

                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val targetUri = request?.url ?: return true
                            val schemeName = targetUri.scheme?.lowercase().orEmpty()
                            if (schemeName != "https" || schemeName in spec.blockedSchemes) {
                                return true
                            }
                            if (request.isForMainFrame) {
                                val host = targetUri.host?.lowercase().orEmpty()
                                if (allowedHosts.isNotEmpty() &&
                                    allowedHosts.none { host == it || host.endsWith(".$it") }
                                ) {
                                    return true
                                }
                            }
                            return false
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            CookieManager.getInstance().flush()
                            pageLoadedCount += 1
                        }
                    }

                    webViewRef = this
                    if (platformId == PlatformId.BLINKIT && selectedPin != null) {
                        val locLiteral = StoreLoginScripts.quoteJs(buildBlinkitLocationJson(selectedPin))
                        val urlLiteral = StoreLoginScripts.quoteJs(spec.loginUrl)
                        val bootstrapHtml = """
                            <!doctype html><html><head><meta charset="utf-8"/><script>
                            try { localStorage.setItem('location', $locLiteral); } catch (e) {}
                            window.location.replace($urlLiteral);
                            </script></head><body></body></html>
                        """.trimIndent()
                        loadDataWithBaseURL(spec.loginUrl, bootstrapHtml, "text/html", "utf-8", null)
                    } else {
                        loadUrl(spec.loginUrl)
                    }
                }
            },
            onRelease = { wv ->
                webViewRef = null
                wv.stopLoading()
                wv.destroy()
            },
        )

        // Foreground native Botanical sign-in experience
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(scheme.background)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = scheme.surface,
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close quick sign-in",
                                tint = scheme.onSurface,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Quick Sign-In · ${meta.displayName}",
                                style = MaterialTheme.typography.titleMedium,
                                color = scheme.onSurface,
                            )
                            Text(
                                text = "On-device only · never leaves your phone",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.savingsText,
                            )
                        }
                    }
                    HorizontalDivider(color = scheme.outlineVariant)
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                StoreLogo(platformId = platformId, size = 56.dp)

                when (step) {
                    QuickOtpStep.PREPARING -> {
                        Text(
                            text = "Connecting to ${meta.displayName}…",
                            style = MaterialTheme.typography.titleLarge,
                            color = scheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "Opening ${meta.displayName}'s secure on-device login session.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        CircularProgressIndicator(
                            color = scheme.primary,
                            modifier = Modifier.size(36.dp),
                        )
                    }

                    QuickOtpStep.ENTER_PHONE, QuickOtpStep.SUBMITTING_PHONE -> {
                        Text(
                            text = "Enter your ${meta.displayName} number",
                            style = MaterialTheme.typography.titleLarge,
                            color = scheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "We'll request a ${spec.otpLength}-digit OTP directly from ${meta.displayName} on this device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )

                        OutlinedTextField(
                            value = phoneInput,
                            onValueChange = { raw ->
                                phoneInput = raw.filter(Char::isDigit).take(10)
                                inlineError = null
                            },
                            enabled = step == QuickOtpStep.ENTER_PHONE,
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.PhoneAndroid,
                                    contentDescription = null,
                                    tint = scheme.primary,
                                )
                            },
                            prefix = {
                                Text(
                                    text = "+91 ",
                                    style = BotanicalMonoStyle,
                                    color = scheme.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            },
                            placeholder = {
                                Text(
                                    text = "10-digit mobile number",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurfaceVariant,
                                )
                            },
                            textStyle = BotanicalMonoStyle.copy(color = scheme.onSurface),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = { if (phoneInput.length == 10) submitPhoneNumber() },
                            ),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = colors.cardSurface,
                                unfocusedContainerColor = colors.cardSurface,
                                focusedBorderColor = scheme.primary,
                                unfocusedBorderColor = scheme.outlineVariant,
                                cursorColor = scheme.primary,
                            ),
                        )

                        if (!inlineError.isNullOrBlank()) {
                            Text(
                                text = inlineError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.error,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        Button(
                            onClick = ::submitPhoneNumber,
                            enabled = step == QuickOtpStep.ENTER_PHONE && phoneInput.length == 10,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = scheme.primary,
                                contentColor = scheme.onPrimary,
                            ),
                        ) {
                            if (step == QuickOtpStep.SUBMITTING_PHONE) {
                                CircularProgressIndicator(
                                    color = scheme.onPrimary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.size(10.dp))
                                Text("Sending OTP…", style = MaterialTheme.typography.labelLarge)
                            } else {
                                Text("Send OTP", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    QuickOtpStep.ENTER_OTP, QuickOtpStep.VERIFYING_OTP -> {
                        Text(
                            text = "Enter ${spec.otpLength}-digit OTP",
                            style = MaterialTheme.typography.titleLarge,
                            color = scheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "Sent by ${meta.displayName} to +91 $phoneInput",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )

                        OutlinedTextField(
                            value = otpInput,
                            onValueChange = { raw ->
                                otpInput = raw.filter(Char::isDigit).take(spec.otpLength)
                                inlineError = null
                            },
                            enabled = step == QuickOtpStep.ENTER_OTP,
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Pin,
                                    contentDescription = null,
                                    tint = scheme.primary,
                                )
                            },
                            placeholder = {
                                Text(
                                    text = "${spec.otpLength}-digit OTP",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurfaceVariant,
                                )
                            },
                            textStyle = BotanicalMonoStyle.copy(
                                color = scheme.onSurface,
                                textAlign = TextAlign.Start,
                            ),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = { if (otpInput.length == spec.otpLength) submitOtpCode() },
                            ),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = colors.cardSurface,
                                unfocusedContainerColor = colors.cardSurface,
                                focusedBorderColor = scheme.primary,
                                unfocusedBorderColor = scheme.outlineVariant,
                                cursorColor = scheme.primary,
                            ),
                        )

                        if (!inlineError.isNullOrBlank()) {
                            Text(
                                text = inlineError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.error,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        Button(
                            onClick = ::submitOtpCode,
                            enabled = step == QuickOtpStep.ENTER_OTP && otpInput.length == spec.otpLength,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = scheme.primary,
                                contentColor = scheme.onPrimary,
                            ),
                        ) {
                            if (step == QuickOtpStep.VERIFYING_OTP) {
                                CircularProgressIndicator(
                                    color = scheme.onPrimary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.size(10.dp))
                                Text("Verifying…", style = MaterialTheme.typography.labelLarge)
                            } else {
                                Text("Verify & Connect", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    QuickOtpStep.ERROR -> {
                        Text(
                            text = "Couldn't complete quick sign-in",
                            style = MaterialTheme.typography.titleLarge,
                            color = scheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = fatalError ?: "Please sign in directly on ${meta.displayName}'s website.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Button(
                            onClick = onFallbackToWebView,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = scheme.primary,
                                contentColor = scheme.onPrimary,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Language,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("Sign in on ${meta.displayName}'s site", style = MaterialTheme.typography.labelLarge)
                        }
                        OutlinedButton(
                            onClick = {
                                fatalError = null
                                inlineError = null
                                pageLoadedCount = 0
                                step = QuickOtpStep.PREPARING
                                val wv = webViewRef
                                if (wv != null && platformId == PlatformId.BLINKIT && selectedPin != null) {
                                    val locLiteral = StoreLoginScripts.quoteJs(buildBlinkitLocationJson(selectedPin))
                                    val urlLiteral = StoreLoginScripts.quoteJs(spec.loginUrl)
                                    val bootstrapHtml = """
                                        <!doctype html><html><head><meta charset="utf-8"/><script>
                                        try { localStorage.setItem('location', $locLiteral); } catch (e) {}
                                        window.location.replace($urlLiteral);
                                        </script></head><body></body></html>
                                    """.trimIndent()
                                    wv.loadDataWithBaseURL(spec.loginUrl, bootstrapHtml, "text/html", "utf-8", null)
                                } else {
                                    wv?.loadUrl(spec.loginUrl)
                                }
                                retryEpoch += 1
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, scheme.outlineVariant),
                        ) {
                            Text("Retry quick sign-in", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.savingsBg,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Your phone number and OTP go straight to ${meta.displayName} on this device — SmartSaver servers never see them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.savingsText,
                        )
                    }
                }

                if (step != QuickOtpStep.ERROR) {
                    TextButton(onClick = onFallbackToWebView) {
                        Text(
                            text = "Use ${meta.displayName}'s website sign-in instead",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.primary,
                        )
                    }
                }
            }
        }
    }
}

private suspend fun evalJsString(webView: WebView, script: String): String =
    withContext(Dispatchers.Main) {
        val deferred = CompletableDeferred<String>()
        webView.evaluateJavascript(script) { raw ->
            val decoded = if (raw.isNullOrBlank() || raw == "null") {
                ""
            } else {
                runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
                    ?: raw.trim().removeSurrounding("\"")
            }
            deferred.complete(decoded)
        }
        deferred.await()
    }
