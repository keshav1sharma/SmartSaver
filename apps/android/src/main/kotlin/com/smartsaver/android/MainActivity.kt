package com.smartsaver.android

import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ShoppingBasket
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.smartsaver.android.data.AppContainer
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.features.accounts.AccountSessionStore
import com.smartsaver.android.features.accounts.AccountsScreen
import com.smartsaver.android.features.accounts.AccountsViewModel
import com.smartsaver.android.features.accounts.FullScreenStoreSignInOverlay
import com.smartsaver.android.features.address.PinPickerScreen
import com.smartsaver.android.features.address.PinPickerViewModel
import com.smartsaver.android.features.basket.BasketScreen
import com.smartsaver.android.features.basket.BasketViewModel
import com.smartsaver.android.features.search.SearchScreen
import com.smartsaver.android.features.search.SearchViewModel
import com.smartsaver.android.share.ShareTitleParser
import com.smartsaver.android.ui.theme.AppThemeMode
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.android.ui.theme.tabularNums
import com.smartsaver.android.webview.CheckoutWebViewActivity
import com.smartsaver.core.connectors.DesiredCartItem
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.domain.CheckoutHandoffMode
import com.smartsaver.core.domain.CheckoutHandoffResult
import com.smartsaver.core.domain.CheckoutSyncOutcome
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderCartHandle
import kotlinx.coroutines.launch

private enum class AppTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    SEARCH("Search", Icons.Rounded.Search, Icons.Outlined.Search),
    BASKET("Basket", Icons.Rounded.ShoppingBasket, Icons.Outlined.ShoppingBasket),
    ACCOUNTS("Accounts", Icons.Rounded.Person, Icons.Outlined.Person),
}

class MainActivity : ComponentActivity() {
    private var incomingSharedQuery by mutableStateOf<String?>(null)
    private var incomingShareToken by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        captureSharedQuery(intent)
        val container = (application as SmartSaverApp).container
        setContent {
            val themeMode by container.securePreferences
                .observeThemeMode()
                .collectAsState(initial = AppThemeMode.SYSTEM)
            val scope = rememberCoroutineScope()
            SmartSaverTheme(themeMode = themeMode) {
                SmartSaverRoot(
                    container = container,
                    sharedQuery = incomingSharedQuery,
                    sharedQueryToken = incomingShareToken,
                    themeMode = themeMode,
                    onThemeModeChange = { nextMode ->
                        scope.launch {
                            runCatching { container.securePreferences.setThemeMode(nextMode) }
                        }
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureSharedQuery(intent)
    }

    private fun captureSharedQuery(intent: Intent?) {
        val query = intent?.getStringExtra(ShareTitleParser.EXTRA_SHARED_QUERY)?.trim()
        if (!query.isNullOrEmpty()) {
            incomingSharedQuery = query
            incomingShareToken += 1L
        }
    }
}

@Composable
private fun SmartSaverRoot(
    container: AppContainer,
    sharedQuery: String?,
    sharedQueryToken: Long,
    themeMode: AppThemeMode,
    onThemeModeChange: (AppThemeMode) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableStateOf(AppTab.SEARCH) }
    var showPinPicker by remember { mutableStateOf(false) }
    var demoModeRef by remember { mutableStateOf(BuildConfig.DEFAULT_DEMO_MODE) }

    val pinViewModel = remember {
        PinPickerViewModel(
            placesClient = container.placesClient,
            connectorsProvider = { container.connectorsFor(demoModeRef) },
            activePlatformsProvider = { container.activePlatformsFor(demoModeRef) },
            scope = scope,
            initialPin = container.defaultPin,
        )
    }

    val accountsViewModel = remember {
        AccountsViewModel(
            sessionStore = object : AccountSessionStore {
                override suspend fun getSessionGeneration(platformId: PlatformId): Long =
                    container.securePreferences.getSessionGeneration(platformId)

                override suspend fun incrementSessionGeneration(platformId: PlatformId): Long =
                    container.securePreferences.incrementSessionGeneration(platformId)

                override suspend fun clearCookies(platformId: PlatformId) {
                    container.signOutLiveStore(platformId)
                    val cookieManager = CookieManager.getInstance()
                    val origins = container.liveRuntime.currentConfig(platformId).allowedOrigins
                    origins.forEach { origin ->
                        val rawCookies = cookieManager.getCookie(origin).orEmpty()
                        rawCookies.split(";").forEach { entry ->
                            val name = entry.substringBefore("=").trim()
                            if (name.isNotEmpty()) {
                                cookieManager.setCookie(
                                    origin,
                                    "$name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/",
                                )
                            }
                        }
                    }
                    cookieManager.flush()
                }
            },
            scope = scope,
        )
    }

    val searchViewModel = remember {
        SearchViewModel(
            searchUseCaseFactory = container::createSearchUseCase,
            pinProvider = { pinViewModel.uiState.value.selectedPin },
            storeContextsProvider = { pinViewModel.uiState.value.storeContexts },
            sessionGenerationsProvider = { accountsViewModel.uiState.value.sessionGenerations() },
            scope = scope,
            initialDemoMode = BuildConfig.DEFAULT_DEMO_MODE,
        )
    }

    val searchState by searchViewModel.uiState.collectAsState()
    val pinState by pinViewModel.uiState.collectAsState()
    val basketViewModel = remember {
        BasketViewModel(
            comparisonUseCaseFactory = container::createBasketComparisonUseCase,
            pinProvider = { pinViewModel.uiState.value.selectedPin },
            storeContextsProvider = { pinViewModel.uiState.value.storeContexts },
            accountPreferencesProvider = { accountsViewModel.uiState.value.preferencesByPlatform() },
            demoModeProvider = { searchViewModel.uiState.value.demoMode },
            scope = scope,
            splitCartOptimizer = container.createSplitCartOptimizer(BuildConfig.DEFAULT_DEMO_MODE),
        )
    }
    val basketState by basketViewModel.uiState.collectAsState()
    val accountsState by accountsViewModel.uiState.collectAsState()
    val backendState by container.backendState.collectAsState()

    LaunchedEffect(Unit) {
        container.hydrateBackendUrlFromPrefs()
        runCatching { container.securePreferences.getSavedDeliveryPin() }
            .getOrNull()
            ?.let { savedPin -> pinViewModel.selectPin(savedPin) }
        container.refreshRemoteConfigs()
    }

    LaunchedEffect(pinState.selectedPin) {
        container.updatePlacesBias(pinState.selectedPin)
    }

    LaunchedEffect(searchState.demoMode) {
        if (!searchState.demoMode) {
            scope.launch {
                container.liveRuntime.warmLiveStores(container.activePlatformsFor(false))
            }
        }
        if (demoModeRef != searchState.demoMode) {
            demoModeRef = searchState.demoMode
            pinViewModel.refreshCurrentPin()
            basketViewModel.refreshComparison()
        }
    }

    LaunchedEffect(sharedQueryToken) {
        if (sharedQueryToken > 0L && !sharedQuery.isNullOrBlank()) {
            showPinPicker = false
            activeTab = AppTab.SEARCH
            searchViewModel.submitSearch(sharedQuery)
        }
    }

    BackHandler(enabled = showPinPicker) {
        showPinPicker = false
    }

    fun buildDesiredItemsForQuote(quote: CartQuote): List<DesiredCartItem> {
        val basketByKey = basketViewModel.uiState.value.items
        return quote.lineItems.map { line ->
            val matchedOffer = basketByKey.firstNotNullOfOrNull { spec ->
                spec.knownOffersByPlatform[quote.platformId]
                    ?.takeIf { it.catalogId == line.catalogId }
            }
            val knownHandle = matchedOffer?.cartHandle
                ?: basketByKey.firstNotNullOfOrNull { spec ->
                    spec.knownHandlesByPlatform[quote.platformId]
                        ?.takeIf { spec.knownOffersByPlatform[quote.platformId]?.catalogId == line.catalogId }
                }
                ?: ProviderCartHandle.Simple(productId = line.catalogId)
            DesiredCartItem(
                catalogId = line.catalogId,
                title = line.title,
                quantity = line.quantity,
                unitPricePaise = line.unitPricePaise,
                mrpPaise = line.mrpPaise,
                cartHandle = knownHandle,
                imageUrl = matchedOffer?.imageUrl,
                packText = matchedOffer?.packText.orEmpty(),
            )
        }
    }

    val launchInAppCheckout: (CartQuote) -> Unit = { quote ->
        val isDemo = searchViewModel.uiState.value.demoMode
        val config = container.configsFor(isDemo)[quote.platformId]
        val fallbackUrl = config?.deepLinks?.checkoutCandidates?.firstOrNull()
            ?: config?.deepLinks?.fallbackWebUrl
        if (config != null && fallbackUrl != null) {
            scope.launch {
                val pin = pinViewModel.uiState.value.selectedPin
                val storeContext = pinViewModel.uiState.value.storeContexts[quote.platformId]
                    ?: StoreContext(platformId = quote.platformId, addressId = pin.addressId)
                val desiredItems = buildDesiredItemsForQuote(quote)
                val syncOutcome = if (!isDemo && desiredItems.isNotEmpty()) {
                    container.createCheckoutSyncUseCase(false).syncSingleLane(
                        basketId = "active-${pin.pincode}",
                        platformId = quote.platformId,
                        items = desiredItems,
                        context = storeContext,
                        pin = pin,
                    )
                } else {
                    null
                }
                val handoff = (syncOutcome as? CheckoutSyncOutcome.Synced)?.let { synced ->
                    container.createCheckoutHandoffCoordinator(false).buildHandoff(
                        platformId = quote.platformId,
                        syncResult = synced.result,
                        context = storeContext,
                        mode = CheckoutHandoffMode.MODE_A_WEBVIEW,
                    )
                }
                val webViewPayload = (handoff as? CheckoutHandoffResult.WebViewReady)?.payload
                val intent = CheckoutWebViewActivity.createIntent(
                    context = context,
                    platformId = quote.platformId,
                    checkoutUrl = webViewPayload?.checkoutUrl ?: fallbackUrl,
                    localStoragePreload = webViewPayload?.localStoragePreload.orEmpty(),
                    clearIndexedDbBeforeLoad = webViewPayload?.clearIndexedDbBeforeLoad
                        ?: (quote.platformId == PlatformId.INSTAMART),
                    appHandoffNote = null,
                    shareCartUrl = (syncOutcome as? CheckoutSyncOutcome.Synced)?.result?.shareCartUrl
                        ?: fallbackUrl,
                )
                context.startActivity(intent)
            }
        }
    }

    val launchNativeCheckout: (CartQuote) -> Unit = { quote ->
        val isDemo = searchViewModel.uiState.value.demoMode
        val config = container.configsFor(isDemo)[quote.platformId]
        if (config != null) {
            scope.launch {
                val pin = pinViewModel.uiState.value.selectedPin
                val storeContext = pinViewModel.uiState.value.storeContexts[quote.platformId]
                    ?: StoreContext(platformId = quote.platformId, addressId = pin.addressId)
                val desiredItems = buildDesiredItemsForQuote(quote)
                var shareCartError: String? = null
                val shareCartUrl = if (!isDemo && desiredItems.isNotEmpty()) {
                    val outcome = container.createCheckoutSyncUseCase(false).syncSingleLane(
                        basketId = "active-${pin.pincode}",
                        platformId = quote.platformId,
                        items = desiredItems,
                        context = storeContext,
                        pin = pin,
                    )
                    when (outcome) {
                        is CheckoutSyncOutcome.Synced -> {
                            shareCartError = outcome.result.errorMessage
                            outcome.result.shareCartUrl
                        }
                        is CheckoutSyncOutcome.Failed -> {
                            shareCartError = outcome.reason
                            null
                        }
                        else -> null
                    }
                } else {
                    null
                }
                if (!isDemo && quote.platformId == PlatformId.BLINKIT && shareCartUrl.isNullOrBlank()) {
                    Toast.makeText(
                        context,
                        shareCartError ?: "Could not create Blinkit share-cart link — opening Blinkit",
                        Toast.LENGTH_LONG,
                    ).show()
                }
                val finalShareUrl = shareCartUrl ?: config.deepLinks.checkoutCandidates.firstOrNull()

                CheckoutWebViewActivity.launchNativeHandoff(
                    context = context,
                    platformId = quote.platformId,
                    config = config,
                    shareCartUrl = finalShareUrl,
                )
            }
        }
    }

    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
        containerColor = scheme.background,
        bottomBar = {
            if (!showPinPicker) {
                Column {
                    HorizontalDivider(color = scheme.outlineVariant)
                    NavigationBar(
                        containerColor = colors.navBarSurface,
                        contentColor = scheme.onSurface,
                    ) {
                        AppTab.entries.forEach { tab ->
                            val isSelected = activeTab == tab
                            val icon = if (isSelected) tab.selectedIcon else tab.unselectedIcon
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = { activeTab = tab },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = scheme.onSecondaryContainer,
                                    selectedTextColor = scheme.primary,
                                    indicatorColor = scheme.secondaryContainer,
                                    unselectedIconColor = scheme.onSurfaceVariant,
                                    unselectedTextColor = scheme.onSurfaceVariant,
                                ),
                                icon = {
                                    if (tab == AppTab.BASKET && basketState.totalItemCount > 0) {
                                        BadgedBox(
                                            badge = {
                                                Badge(
                                                    containerColor = scheme.error,
                                                    contentColor = scheme.onError,
                                                ) {
                                                    Text(
                                                        text = basketState.totalItemCount.toString(),
                                                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                                                    )
                                                }
                                            },
                                        ) {
                                            Icon(icon, contentDescription = tab.label)
                                        }
                                    } else {
                                        Icon(icon, contentDescription = tab.label)
                                    }
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            if (showPinPicker) {
                PinPickerScreen(
                    viewModel = pinViewModel,
                    onBack = { showPinPicker = false },
                    onPinConfirmed = {
                        val selectedPin = pinViewModel.uiState.value.selectedPin
                        scope.launch {
                            runCatching { container.securePreferences.setSavedDeliveryPin(selectedPin) }
                        }
                        basketViewModel.refreshComparison()
                        showPinPicker = false
                    },
                )
            } else {
                when (activeTab) {
                    AppTab.SEARCH -> SearchScreen(
                        viewModel = searchViewModel,
                        basketViewModel = basketViewModel,
                        selectedPin = pinState.selectedPin,
                        storeContexts = pinState.storeContexts,
                        onOpenPinPicker = { showPinPicker = true },
                    )
                    AppTab.BASKET -> BasketScreen(
                        viewModel = basketViewModel,
                        onLaunchWebViewCheckout = launchInAppCheckout,
                        onLaunchNativeCheckout = launchNativeCheckout,
                    )
                    AppTab.ACCOUNTS -> AccountsScreen(
                        viewModel = accountsViewModel,
                        themeMode = themeMode,
                        onThemeModeChange = onThemeModeChange,
                        backendState = backendState,
                        onSaveBackendUrl = { url ->
                            scope.launch { container.updateBackendBaseUrl(url) }
                        },
                        onRefreshBackend = {
                            scope.launch { container.refreshRemoteConfigs() }
                        },
                        onPreferencesChanged = basketViewModel::refreshComparison,
                    )
                }
            }
        }
        }

        accountsState.signInStore?.let { platformId ->
            val meta = StoreCatalog.metadata(platformId)
            FullScreenStoreSignInOverlay(
                platformId = platformId,
                displayName = meta.displayName,
                loginUrl = meta.loginUrl,
                selectedPin = pinState.selectedPin,
                onDismiss = accountsViewModel::dismissSignInSheet,
                onConfirmSignedIn = {
                    CookieManager.getInstance().flush()
                    accountsViewModel.confirmSignedIn(platformId)
                    if (platformId == PlatformId.BLINKIT) {
                        scope.launch {
                            runCatching { container.liveRuntime.refreshBlinkitTokens() }
                            basketViewModel.refreshComparison()
                        }
                    } else {
                        basketViewModel.refreshComparison()
                    }
                },
            )
        }
    }
}
