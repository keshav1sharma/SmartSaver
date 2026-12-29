package com.smartsaver.android.features.accounts

import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.runtime.SideEffect
import com.smartsaver.android.data.BackendSyncUiState
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.ui.components.StatusPill
import com.smartsaver.android.ui.components.StoreChip
import com.smartsaver.android.ui.theme.AppThemeMode
import com.smartsaver.android.ui.theme.BotanicalMonoStyle
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.core.model.PlatformId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    viewModel: AccountsViewModel,
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    onThemeModeChange: (AppThemeMode) -> Unit = {},
    backendState: BackendSyncUiState? = null,
    onSaveBackendUrl: (String) -> Unit = {},
    onRefreshBackend: () -> Unit = {},
    onPreferencesChanged: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsState()
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background),
    ) {
        // Header
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = scheme.surface,
        ) {
            Column {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Store Accounts",
                        style = MaterialTheme.typography.headlineLarge,
                        color = scheme.onSurface,
                    )
                    Text(
                        text = "Connect optional accounts for membership pricing and live cart sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(color = scheme.outlineVariant)
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(scheme.background),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                AppearanceCard(
                    themeMode = themeMode,
                    onSelectThemeMode = onThemeModeChange,
                )
            }

            if (backendState != null) {
                item {
                    BackendServerCard(
                        backendState = backendState,
                        onSaveUrl = onSaveBackendUrl,
                        onSync = onRefreshBackend,
                    )
                }
            }

            // On-Device Privacy Banner
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.savingsBg,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Your login stays on your phone — cookies and tokens are never sent to SmartSaver servers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.savingsText,
                        )
                    }
                }
            }

            items(StoreCatalog.activeM1Platforms, key = { it.wireName }) { platformId ->
                val account = state.accounts[platformId] ?: StoreAccountState(platformId)
                StoreAccountCard(
                    account = account,
                    onConnect = { viewModel.openCoachingSheet(platformId) },
                    onDisconnect = {
                        viewModel.disconnect(platformId, onCompleted = onPreferencesChanged)
                    },
                    onSelectMembership = { tier ->
                        viewModel.setMembershipTier(platformId, tier)
                        onPreferencesChanged()
                    },
                    onToggleWallet = { enabled ->
                        viewModel.toggleWalletCredit(platformId, enabled)
                        onPreferencesChanged()
                    },
                )
            }
        }
    }

    state.coachingStore?.let { platformId ->
        val meta = StoreCatalog.metadata(platformId)
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissCoachingSheet,
            containerColor = colors.cardSurface,
            contentColor = scheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = scheme.primary,
                    )
                    Text(
                        text = "Sign in to ${meta.displayName}",
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSurface,
                    )
                }
                Text(
                    text = "Your login stays on your phone. SmartSaver opens ${meta.displayName} directly in a local WebView so cookies stay isolated on-device and are never uploaded.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = viewModel::proceedToWebViewSignIn,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.primary,
                        contentColor = scheme.onPrimary,
                    ),
                ) {
                    Text("Continue to ${meta.displayName} sign-in", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    state.signInStore?.let { platformId ->
        val meta = StoreCatalog.metadata(platformId)
        FullScreenStoreSignInDialog(
            platformId = platformId,
            displayName = meta.displayName,
            loginUrl = meta.loginUrl,
            onDismiss = viewModel::dismissSignInSheet,
            onConfirmSignedIn = {
                CookieManager.getInstance().flush()
                viewModel.confirmSignedIn(platformId)
                onPreferencesChanged()
            },
        )
    }
}

@Composable
private fun AppearanceCard(
    themeMode: AppThemeMode,
    onSelectThemeMode: (AppThemeMode) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.cardSurface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, scheme.outlineVariant),
        shadowElevation = if (colors.isDark) 0.dp else 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Appearance",
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface,
                )
                Text(
                    text = "Choose how SmartSaver looks on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.nestedSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, scheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        val selected = themeMode == mode
                        val icon = when (mode) {
                            AppThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
                            AppThemeMode.LIGHT -> Icons.Rounded.LightMode
                            AppThemeMode.DARK -> Icons.Rounded.DarkMode
                        }
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onSelectThemeMode(mode) },
                            color = if (selected) colors.savingsBg else androidx.compose.ui.graphics.Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                            border = if (selected) BorderStroke(1.dp, scheme.primary) else null,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (selected) scheme.primary else scheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) colors.savingsText else scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackendServerCard(
    backendState: BackendSyncUiState,
    onSaveUrl: (String) -> Unit,
    onSync: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    var draftUrl by remember { mutableStateOf(backendState.baseUrl) }
    LaunchedEffect(backendState.baseUrl) {
        draftUrl = backendState.baseUrl
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.cardSurface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, scheme.outlineVariant),
        shadowElevation = if (colors.isDark) 0.dp else 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Match & Config Server",
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface,
                )
                StatusPill(
                    text = when {
                        backendState.isSyncing -> "Syncing..."
                        backendState.isOnline -> "Online"
                        else -> "Offline"
                    },
                    containerColor = if (backendState.isOnline) colors.savingsBg else colors.amberBg,
                    contentColor = if (backendState.isOnline) colors.savingsText else colors.amberText,
                )
            }

            Text(
                text = backendState.statusSummary,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Backend URL",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = draftUrl,
                    onValueChange = { draftUrl = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = BotanicalMonoStyle.copy(color = scheme.onSurface),
                    placeholder = {
                        Text(
                            text = "http://127.0.0.1:8000",
                            style = BotanicalMonoStyle,
                            color = scheme.onSurfaceVariant,
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.nestedSurface,
                        unfocusedContainerColor = colors.nestedSurface,
                        focusedBorderColor = scheme.primary,
                        unfocusedBorderColor = scheme.outlineVariant,
                        cursorColor = scheme.primary,
                    ),
                )
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    "USB (127.0.0.1)" to "http://127.0.0.1:8000",
                    "Emulator (10.0.2.2)" to "http://10.0.2.2:8000",
                ).forEach { (label, url) ->
                    Surface(
                        modifier = Modifier.clickable { draftUrl = url },
                        color = colors.chipSurface,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, scheme.outlineVariant),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onSaveUrl(draftUrl) },
                    enabled = !backendState.isSyncing,
                    modifier = Modifier.weight(2f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.primary,
                        contentColor = scheme.onPrimary,
                    ),
                ) {
                    Text("Save & Sync", style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(
                    onClick = onSync,
                    enabled = !backendState.isSyncing,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.chipSurface,
                        contentColor = scheme.primary,
                    ),
                ) {
                    Text("Test", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun StoreAccountCard(
    account: StoreAccountState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSelectMembership: (String) -> Unit,
    onToggleWallet: (Boolean) -> Unit,
) {
    val meta = StoreCatalog.metadata(account.platformId)
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.cardSurface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, scheme.outlineVariant),
        shadowElevation = if (colors.isDark) 0.dp else 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StoreChip(platformId = account.platformId)
                    Column {
                        Text(
                            text = meta.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                        )
                        Text(
                            text = "${account.lastSyncedLabel} · gen #${account.sessionGeneration}",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                StatusPill(
                    text = if (account.isConnected) "Connected" else "Guest",
                    containerColor = if (account.isConnected) {
                        colors.savingsBg
                    } else {
                        if (colors.isDark) scheme.surfaceContainerHigh else colors.nestedSurface
                    },
                    contentColor = if (account.isConnected) colors.savingsText else scheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(color = scheme.outlineVariant)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Membership tier",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    meta.membershipOptions.forEach { tier ->
                        val selected = account.membershipTier == tier
                        Surface(
                            modifier = Modifier.clickable { onSelectMembership(tier) },
                            color = if (selected) colors.savingsBg else colors.chipSurface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (selected) scheme.primary else scheme.outlineVariant,
                            ),
                        ) {
                            Text(
                                text = tier,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) colors.savingsText else scheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Include wallet credit",
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.onSurface,
                    )
                    Text(
                        text = "Apply available store cash in quotes",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = account.includeWalletCredit,
                    onCheckedChange = onToggleWallet,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = scheme.onPrimary,
                        checkedTrackColor = scheme.primary,
                        uncheckedThumbColor = colors.switchUncheckedThumb,
                        uncheckedTrackColor = colors.switchUncheckedTrack,
                        uncheckedBorderColor = scheme.outlineVariant,
                    ),
                )
            }

            if (account.isConnected) {
                OutlinedButton(
                    onClick = onDisconnect,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, scheme.error),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.chipSurface,
                        contentColor = scheme.error,
                    ),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    Text("Disconnect & clear cookies", style = MaterialTheme.typography.labelLarge)
                }
            } else {
                Button(
                    onClick = onConnect,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.primary,
                        contentColor = scheme.onPrimary,
                    ),
                ) {
                    Text("Connect ${meta.displayName}", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun FullScreenStoreSignInDialog(
    platformId: PlatformId,
    displayName: String,
    loginUrl: String,
    onDismiss: () -> Unit,
    onConfirmSignedIn: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    var loadProgress by remember(platformId) { mutableIntStateOf(0) }
    var webViewRef by remember(platformId) { mutableStateOf<WebView?>(null) }

    Dialog(
        onDismissRequest = {
            val wv = webViewRef
            if (wv != null && wv.canGoBack()) {
                wv.goBack()
            } else {
                onDismiss()
            }
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.let { window ->
                window.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                @Suppress("DEPRECATION")
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
        }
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
                                contentDescription = "Close sign-in",
                                tint = scheme.onSurface,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "$displayName Sign-In",
                                style = MaterialTheme.typography.titleMedium,
                                color = scheme.onSurface,
                            )
                            Text(
                                text = "On-device only · cookies never leave your phone",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.savingsText,
                            )
                        }
                        IconButton(onClick = { webViewRef?.reload() }) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Reload page",
                                tint = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (loadProgress in 1..99) {
                        LinearProgressIndicator(
                            progress = { loadProgress / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = scheme.primary,
                            trackColor = scheme.surfaceVariant,
                        )
                    }
                    HorizontalDivider(color = scheme.outlineVariant)
                }
            }

            SignInWebViewBox(
                platformId = platformId,
                url = loginUrl,
                onProgressChanged = { progress -> loadProgress = progress },
                onWebViewReady = { wv -> webViewRef = wv },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = scheme.surface,
            ) {
                Column {
                    HorizontalDivider(color = scheme.outlineVariant)
                    Button(
                        onClick = onConfirmSignedIn,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = scheme.primary,
                            contentColor = scheme.onPrimary,
                        ),
                    ) {
                        Text("I've signed in", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SignInWebViewBox(
    platformId: PlatformId,
    url: String,
    onProgressChanged: (Int) -> Unit = {},
    onWebViewReady: (WebView?) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val config = StoreCatalog.defaultConfigs[platformId]
    val allowedHosts = config?.allowedOrigins.orEmpty().mapNotNull { Uri.parse(it).host?.lowercase() }.toSet()
    val blockedSchemes = config?.webviewRules?.blockNavigationSchemes.orEmpty().map(String::lowercase).toSet()

    AndroidView(
        modifier = modifier,
        factory = { context ->
            var healedCorruptCart = false
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.cacheMode = WebSettings.LOAD_DEFAULT
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.setSupportMultipleWindows(false)
                settings.userAgentString = settings.userAgentString.replace("; wv", "")

                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        onProgressChanged(newProgress.coerceIn(0, 100))
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val targetUri = request?.url ?: return true
                        val schemeName = targetUri.scheme?.lowercase().orEmpty()
                        if (schemeName != "https" || schemeName in blockedSchemes) {
                            return true
                        }
                        if (request.isForMainFrame) {
                            val host = targetUri.host?.lowercase().orEmpty()
                            if (allowedHosts.isNotEmpty() && allowedHosts.none { host == it || host.endsWith(".$it") }) {
                                return true
                            }
                        }
                        return false
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        CookieManager.getInstance().flush()
                        if (platformId == PlatformId.BLINKIT && !healedCorruptCart && view != null) {
                            view.evaluateJavascript(HEAL_CORRUPT_BLINKIT_CART_JS) { result ->
                                if (result == "\"HEALED\"") {
                                    healedCorruptCart = true
                                    view.reload()
                                }
                            }
                        }
                    }
                }
                onWebViewReady(this)
                loadUrl(url)
            }
        },
        onRelease = { webView ->
            onWebViewReady(null)
            webView.stopLoading()
            webView.destroy()
        },
    )
}

private const val HEAL_CORRUPT_BLINKIT_CART_JS = """
(function() {
  try {
    var raw = localStorage.getItem('cart');
    if (!raw) return 'OK';
    var parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed.items) || !parsed.cartItems) {
      localStorage.removeItem('cart');
      return 'HEALED';
    }
    return 'OK';
  } catch (e) {
    try { localStorage.removeItem('cart'); return 'HEALED'; } catch (_) { return 'ERR'; }
  }
})();
"""
