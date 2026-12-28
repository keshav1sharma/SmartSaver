package com.smartsaver.android.features.accounts

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.smartsaver.android.data.BackendSyncUiState
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.ui.components.StatusPill
import com.smartsaver.android.ui.components.StoreChip
import com.smartsaver.android.ui.theme.SmartSaverColors
import com.smartsaver.core.model.PlatformId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    viewModel: AccountsViewModel,
    backendState: BackendSyncUiState? = null,
    onSaveBackendUrl: (String) -> Unit = {},
    onRefreshBackend: () -> Unit = {},
    onPreferencesChanged: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SmartSaverColors.CanvasWarm),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Store Accounts", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Connect optional accounts for membership pricing and live cart sync.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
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

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = SmartSaverColors.SavingsBg,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, SmartSaverColors.EmeraldContainer),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = SmartSaverColors.EmeraldDark,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Your login stays on your phone — cookies and tokens are never sent to SmartSaver servers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SmartSaverColors.EmeraldDark,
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

    state.coachingStore?.let { platformId ->
        val meta = StoreCatalog.metadata(platformId)
        ModalBottomSheet(onDismissRequest = viewModel::dismissCoachingSheet) {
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
                        Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = SmartSaverColors.EmeraldPrimary,
                    )
                    Text("Sign in to ${meta.displayName}", style = MaterialTheme.typography.titleLarge)
                }
                Text(
                    "Your login stays on your phone. SmartSaver opens ${meta.displayName} directly in a local WebView so cookies stay isolated on-device and are never uploaded.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SmartSaverColors.SlateMuted,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = viewModel::proceedToWebViewSignIn,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = SmartSaverColors.EmeraldPrimary),
                ) {
                    Text("Continue to ${meta.displayName} sign-in")
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    state.signInStore?.let { platformId ->
        val meta = StoreCatalog.metadata(platformId)
        ModalBottomSheet(onDismissRequest = viewModel::dismissSignInSheet) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${meta.displayName} Sign-In", style = MaterialTheme.typography.titleLarge)
                    StatusPill(
                        text = "On-device only",
                        containerColor = SmartSaverColors.SavingsBg,
                        contentColor = SmartSaverColors.SavingsGreen,
                    )
                }
                SignInWebViewBox(
                    platformId = platformId,
                    url = meta.loginUrl,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp),
                )
                Button(
                    onClick = {
                        viewModel.confirmSignedIn(platformId)
                        onPreferencesChanged()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = SmartSaverColors.EmeraldPrimary),
                ) {
                    Text("I've signed in")
                }
                Spacer(modifier = Modifier.height(12.dp))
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
    var draftUrl by remember { mutableStateOf(backendState.baseUrl) }
    LaunchedEffect(backendState.baseUrl) {
        draftUrl = backendState.baseUrl
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SmartSaverColors.SurfaceWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, SmartSaverColors.BorderLight),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Match & Config Server", style = MaterialTheme.typography.titleMedium)
                StatusPill(
                    text = when {
                        backendState.isSyncing -> "Syncing..."
                        backendState.isOnline -> "Online"
                        else -> "Offline"
                    },
                    containerColor = when {
                        backendState.isOnline -> SmartSaverColors.SavingsBg
                        else -> SmartSaverColors.AmberBg
                    },
                    contentColor = when {
                        backendState.isOnline -> SmartSaverColors.SavingsGreen
                        else -> SmartSaverColors.AmberText
                    },
                )
            }

            Text(
                text = backendState.statusSummary,
                style = MaterialTheme.typography.bodySmall,
                color = SmartSaverColors.SlateMuted,
            )

            OutlinedTextField(
                value = draftUrl,
                onValueChange = { draftUrl = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Backend URL") },
                placeholder = { Text("http://127.0.0.1:8000") },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = SmartSaverColors.CanvasWarm,
                    unfocusedContainerColor = SmartSaverColors.CanvasWarm,
                    focusedBorderColor = SmartSaverColors.EmeraldPrimary,
                    unfocusedBorderColor = SmartSaverColors.BorderLight,
                ),
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SuggestionChip(
                    onClick = { draftUrl = "http://127.0.0.1:8000" },
                    label = { Text("USB (127.0.0.1)", style = MaterialTheme.typography.labelSmall) },
                )
                SuggestionChip(
                    onClick = { draftUrl = "http://10.0.2.2:8000" },
                    label = { Text("Emulator (10.0.2.2)", style = MaterialTheme.typography.labelSmall) },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onSaveUrl(draftUrl) },
                    enabled = !backendState.isSyncing,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = SmartSaverColors.EmeraldPrimary),
                ) {
                    Text("Save & Sync")
                }
                OutlinedButton(
                    onClick = onSync,
                    enabled = !backendState.isSyncing,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("Test")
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

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SmartSaverColors.SurfaceWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, SmartSaverColors.BorderLight),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        Text(meta.displayName, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${account.lastSyncedLabel} · gen #${account.sessionGeneration}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                StatusPill(
                    text = if (account.isConnected) "Connected" else "Guest",
                    containerColor = if (account.isConnected) SmartSaverColors.SavingsBg else Color(0xFFF1F5F9),
                    contentColor = if (account.isConnected) SmartSaverColors.SavingsGreen else SmartSaverColors.SlateMuted,
                )
            }

            HorizontalDivider(color = SmartSaverColors.BorderLight)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Membership tier", style = MaterialTheme.typography.labelMedium, color = SmartSaverColors.SlateMuted)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    meta.membershipOptions.forEach { tier ->
                        FilterChip(
                            selected = account.membershipTier == tier,
                            onClick = { onSelectMembership(tier) },
                            label = { Text(tier, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Include wallet credit", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text("Apply available store cash in quotes", style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = account.includeWalletCredit,
                    onCheckedChange = onToggleWallet,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = SmartSaverColors.SurfaceWhite,
                        checkedTrackColor = SmartSaverColors.EmeraldPrimary,
                        uncheckedThumbColor = SmartSaverColors.SurfaceWhite,
                        uncheckedTrackColor = Color(0xFFCBD5E1),
                        uncheckedBorderColor = Color(0xFF94A3B8),
                    ),
                )
            }

            if (account.isConnected) {
                OutlinedButton(
                    onClick = onDisconnect,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SmartSaverColors.DangerRed),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SmartSaverColors.DangerRed),
                ) {
                    Text("Disconnect & clear cookies")
                }
            } else {
                Button(
                    onClick = onConnect,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = SmartSaverColors.EmeraldPrimary),
                ) {
                    Text("Connect ${meta.displayName}")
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
    modifier: Modifier = Modifier,
) {
    val config = StoreCatalog.defaultConfigs[platformId]
    val allowedHosts = config?.allowedOrigins.orEmpty().mapNotNull { Uri.parse(it).host?.lowercase() }.toSet()
    val blockedSchemes = config?.webviewRules?.blockNavigationSchemes.orEmpty().map(String::lowercase).toSet()

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, SmartSaverColors.BorderLight),
    ) {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val targetUri = request?.url ?: return true
                            val scheme = targetUri.scheme?.lowercase().orEmpty()
                            if (scheme != "https" || scheme in blockedSchemes) {
                                return true
                            }
                            val host = targetUri.host?.lowercase().orEmpty()
                            if (allowedHosts.isNotEmpty() && allowedHosts.none { host == it || host.endsWith(".$it") }) {
                                return true
                            }
                            return false
                        }
                    }
                    loadUrl(url)
                }
            },
            onRelease = { webView ->
                webView.stopLoading()
                webView.destroy()
            },
        )
    }
}
