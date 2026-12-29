package com.smartsaver.android.features.accounts

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhoneAndroid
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.smartsaver.android.data.BackendSyncUiState
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.ui.components.StatusPill
import com.smartsaver.android.ui.components.StoreLogo
import com.smartsaver.android.ui.components.bouncyClickable
import com.smartsaver.android.ui.theme.AppThemeMode
import com.smartsaver.android.ui.theme.BotanicalMonoStyle
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.android.ui.theme.tabularNums
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.model.PlatformId
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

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
    selectedPin: DeliveryPin? = null,
    onOpenPinPicker: (() -> Unit)? = null,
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 104.dp),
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

            if (selectedPin != null && onOpenPinPicker != null) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .bouncyClickable(onClick = onOpenPinPicker),
                        color = colors.cardSurface,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, colors.subtleBorder),
                        shadowElevation = if (colors.isDark) 0.dp else 1.5.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(
                                color = colors.savingsBg,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.size(44.dp),
                            ) {
                                androidx.compose.foundation.layout.Box(
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.LocationOn,
                                        contentDescription = null,
                                        tint = scheme.primary,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "Delivery Pin",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = scheme.onSurface,
                                )
                                Text(
                                    text = "${selectedPin.label} · ${selectedPin.pincode}",
                                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = "Change Pin",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.primary,
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = scheme.primary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoreSignInChooserSheet(
    platformId: PlatformId,
    onDismiss: () -> Unit,
    onSelectQuickOtp: () -> Unit,
    onSelectWebView: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    val meta = StoreCatalog.metadata(platformId)
    val supportsQuickOtp = StoreLoginScripts.specFor(platformId) != null

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StoreLogo(platformId = platformId, size = 34.dp)
                Column {
                    Text(
                        text = "Sign in to ${meta.displayName}",
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSurface,
                    )
                    Text(
                        text = "Choose how you want to connect on this device",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            if (supportsQuickOtp) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bouncyClickable(onClick = onSelectQuickOtp),
                    color = colors.savingsBg,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.2.dp, scheme.primary),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            color = scheme.primary,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.size(40.dp),
                        ) {
                            androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.PhoneAndroid,
                                    contentDescription = null,
                                    tint = scheme.onPrimary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Quick Sign-In with Phone & OTP",
                                style = MaterialTheme.typography.titleMedium,
                                color = scheme.onSurface,
                            )
                            Text(
                                text = "Enter your registered mobile number & OTP right here — fastest for one-tap cart sync.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.savingsText,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .bouncyClickable(onClick = onSelectWebView),
                color = colors.nestedSurface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, scheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        color = colors.chipSurface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, scheme.outlineVariant),
                        modifier = Modifier.size(40.dp),
                    ) {
                        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Language,
                                contentDescription = null,
                                tint = scheme.onSurface,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Sign in on ${meta.displayName}'s website",
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                        )
                        Text(
                            text = "Opens ${meta.displayName} directly in an embedded browser. Tap \"Continue on web\" if prompted.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 2.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Your login stays on your phone — cookies and tokens are never uploaded.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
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
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StoreLogo(platformId = account.platformId, size = 38.dp)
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
fun FullScreenStoreSignInOverlay(
    platformId: PlatformId,
    displayName: String,
    loginUrl: String,
    selectedPin: DeliveryPin? = null,
    onDismiss: () -> Unit,
    onConfirmSignedIn: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    var loadProgress by remember(platformId) { mutableIntStateOf(0) }
    var webViewRef by remember(platformId) { mutableStateOf<WebView?>(null) }

    BackHandler {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            onDismiss()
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
                selectedPin = selectedPin,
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

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SignInWebViewBox(
    platformId: PlatformId,
    url: String,
    selectedPin: DeliveryPin? = null,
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
                // Passive HTTP image URLs (e.g. storefront category tiles) must load over HTTPS pages;
                // compatibility mode blocks insecure active scripts/XHR while allowing passive images.
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.setGeolocationEnabled(true)
                settings.offscreenPreRaster = true
                setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
                settings.userAgentString = settings.userAgentString
                    .replace("; wv", "")
                    .replace("Version/4.0 ", "")

                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                val pageClient = object : WebViewClient() {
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
                        if (platformId == PlatformId.BLINKIT && !healedCorruptCart && view != null &&
                            url?.startsWith("https://") == true
                        ) {
                            view.evaluateJavascript(HEAL_CORRUPT_BLINKIT_CART_JS) { result ->
                                if (result == "\"HEALED\"") {
                                    healedCorruptCart = true
                                    view.reload()
                                }
                            }
                        }
                    }
                }

                webViewClient = pageClient
                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        onProgressChanged(newProgress.coerceIn(0, 100))
                    }

                    override fun onGeolocationPermissionsShowPrompt(
                        origin: String?,
                        callback: GeolocationPermissions.Callback?,
                    ) {
                        val originHost = origin?.let { Uri.parse(it).host?.lowercase() }.orEmpty()
                        val allowed = allowedHosts.isEmpty() || allowedHosts.any { originHost == it || originHost.endsWith(".$it") }
                        val hasLocationPermission =
                            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        callback?.invoke(origin, allowed && hasLocationPermission, false)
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
                                    if (!pageClient.shouldOverrideUrlLoading(host, request)) {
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
                onWebViewReady(this)
                if (platformId == PlatformId.BLINKIT) {
                    loadDataWithBaseURL(
                        url,
                        buildBlinkitPreloadHtml(selectedPin, url),
                        "text/html",
                        "utf-8",
                        null,
                    )
                } else {
                    loadUrl(url)
                }
            }
        },
        onRelease = { webView ->
            onWebViewReady(null)
            webView.stopLoading()
            webView.destroy()
        },
    )
}

internal fun buildBlinkitLocationJson(pin: DeliveryPin): String {
    val locality = pin.label.ifBlank { pin.formattedAddress }
    val root = buildJsonObject {
        put(
            "coords",
            buildJsonObject {
                put("isDefault", false)
                put("lat", pin.lat)
                put("lon", pin.lng)
                put("locality", locality)
                put("id", 0)
                put("isTopCity", false)
                put("cityName", pin.city)
                put("landmark", pin.formattedAddress.ifBlank { locality })
                put("addressId", JsonNull)
            },
        )
    }
    return root.toString()
}

internal fun buildBlinkitPreloadHtml(
    pin: DeliveryPin?,
    targetUrl: String,
): String {
    val targetLiteral = quoteForInlineScript(targetUrl)
    val locationStatement = pin?.let {
        val locationLiteral = quoteForInlineScript(buildBlinkitLocationJson(it))
        "localStorage.setItem('location', $locationLiteral);"
    }.orEmpty()
    val locationNote = if (pin != null) {
        val label = escapeHtml(pin.label.ifBlank { pin.formattedAddress }.ifBlank { "Selected pin" })
        "Your delivery location (<strong>$label</strong>) is set on-device before opening the store."
    } else {
        "Choose your delivery location after the store opens."
    }
    return """
        <!doctype html>
        <html>
        <head>
          <meta charset="utf-8"/>
          <meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=no"/>
          <title>Opening Blinkit</title>
          <style>
            * { box-sizing: border-box; margin: 0; padding: 0; }
            body {
              background: #F4F7F4;
              color: #16221A;
              font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
              min-height: 100vh;
              display: flex;
              flex-direction: column;
              align-items: center;
              justify-content: center;
              padding: 24px 18px 32px;
            }
            .title {
              font-size: 22px;
              font-weight: 700;
              margin-bottom: 20px;
              letter-spacing: -0.3px;
            }
            .card {
              background: #FFFFFF;
              border: 1px solid #DCE5DD;
              border-radius: 20px;
              padding: 18px;
              width: 100%;
              max-width: 390px;
              display: flex;
              flex-direction: column;
              gap: 12px;
            }
            .tip {
              background: #E8F5EC;
              border: 1px solid #B7DEC2;
              border-radius: 14px;
              padding: 14px;
            }
            .tip-title {
              font-size: 14px;
              font-weight: 600;
              color: #0F5E36;
              margin-bottom: 4px;
            }
            .tip-body {
              font-size: 13px;
              color: #355040;
              line-height: 1.45;
            }
            .btn {
              margin-top: 20px;
              width: 100%;
              max-width: 390px;
              padding: 15px;
              background: #0B8A44;
              color: #FFFFFF;
              border: none;
              border-radius: 14px;
              font-size: 15px;
              font-weight: 700;
              cursor: pointer;
            }
          </style>
          <script>
            try {
              localStorage.removeItem('cart');
              $locationStatement
            } catch (e) {}
            function proceed() {
              try {
                localStorage.removeItem('cart');
                $locationStatement
              } catch (e) {}
              window.location.replace($targetLiteral);
            }
          </script>
        </head>
        <body>
          <div class="title">Opening Blinkit</div>
          <div class="card">
            <div class="tip">
              <div class="tip-title">Continue on web if asked</div>
              <div class="tip-body">If Blinkit prompts you to install the app, tap "Continue on web" instead.</div>
            </div>
            <div class="tip">
              <div class="tip-title">On-device location ready</div>
              <div class="tip-body">$locationNote</div>
            </div>
          </div>
          <button class="btn" type="button" onclick="proceed()">Continue to Blinkit</button>
        </body>
        </html>
    """.trimIndent()
}

private fun quoteForInlineScript(raw: String): String =
    JsonPrimitive(raw).toString()
        .replace("<", "\\u003c")
        .replace(">", "\\u003e")
        .replace("\u2028", "\\u2028")
        .replace("\u2029", "\\u2029")

private fun escapeHtml(raw: String): String = raw
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("'", "&#39;")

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
