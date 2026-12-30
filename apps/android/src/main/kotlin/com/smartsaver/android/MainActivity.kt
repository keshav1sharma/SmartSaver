package com.smartsaver.android

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.ShoppingBasket
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartsaver.android.data.AppContainer
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.features.accounts.AccountSessionStore
import com.smartsaver.android.features.accounts.AccountsScreen
import com.smartsaver.android.features.accounts.AccountsViewModel
import com.smartsaver.android.features.accounts.AndroidStoreSessionChecker
import com.smartsaver.android.features.accounts.FullScreenStoreSignInOverlay
import com.smartsaver.android.features.accounts.QuickOtpLoginOverlay
import com.smartsaver.android.features.accounts.StoreSessionCleaner
import com.smartsaver.android.features.accounts.StoreSignInChooserSheet
import com.smartsaver.android.features.address.PinPickerScreen
import com.smartsaver.android.features.address.PinPickerViewModel
import com.smartsaver.android.features.basket.BasketScreen
import com.smartsaver.android.features.basket.BasketViewModel
import com.smartsaver.android.features.home.BrowseCategory
import com.smartsaver.android.features.home.CategoriesDirectoryScreen
import com.smartsaver.android.features.home.CategoryCatalog
import com.smartsaver.android.features.home.CategoryDetailScreen
import com.smartsaver.android.features.home.HomeScreen
import com.smartsaver.android.features.home.HomeViewModel
import com.smartsaver.android.features.search.SearchScreen
import com.smartsaver.android.features.search.SearchViewModel
import com.smartsaver.android.share.ShareTitleParser
import com.smartsaver.android.ui.components.FloatingBasketBar
import com.smartsaver.android.ui.components.ProductDetailSheet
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
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.PreExistingCartPolicy
import com.smartsaver.core.model.ProviderCartHandle
import kotlinx.coroutines.launch

private enum class AppTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    HOME("Home", Icons.Rounded.Home, Icons.Outlined.Home),
    SEARCH("Compare", Icons.AutoMirrored.Rounded.CompareArrows, Icons.AutoMirrored.Outlined.CompareArrows),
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
    var activeTab by remember { mutableStateOf(AppTab.HOME) }
    var showPinPicker by remember { mutableStateOf(false) }
    var showCategoriesDirectory by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf<BrowseCategory?>(null) }
    var demoModeRef by remember { mutableStateOf(BuildConfig.DEFAULT_DEMO_MODE) }
    var pendingNativeCheckoutQuote by remember { mutableStateOf<CartQuote?>(null) }

    val storeSessionChecker = remember {
        AndroidStoreSessionChecker(container.liveRuntime)
    }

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
                    val origins = container.liveRuntime.currentConfig(platformId).allowedOrigins
                    StoreSessionCleaner.clearStoreSession(
                        context = context,
                        platformId = platformId,
                        configuredOrigins = origins,
                        hiddenWebViewWarmer = container.hiddenWebViewWarmer,
                        signOutRuntime = { container.signOutLiveStore(platformId) },
                    )
                    val displayName = StoreCatalog.metadata(platformId).displayName
                    Toast.makeText(
                        context,
                        "$displayName disconnected & cookies cleared",
                        Toast.LENGTH_SHORT,
                    ).show()
                }

                override suspend fun isSignedIn(platformId: PlatformId): Boolean =
                    storeSessionChecker.isSignedIn(platformId, allowWebViewProbe = false)

                override suspend fun getSavedPhoneNumber(): String? =
                    container.securePreferences.getSavedLoginPhoneNumber()

                override suspend fun savePhoneNumber(phone: String) {
                    container.securePreferences.setSavedLoginPhoneNumber(phone)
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
            connectorsProvider = { container.connectorsFor(searchViewModel.uiState.value.demoMode) },
        )
    }
    val basketState by basketViewModel.uiState.collectAsState()
    val accountsState by accountsViewModel.uiState.collectAsState()
    val backendState by container.backendState.collectAsState()

    val homeViewModel = remember {
        HomeViewModel(
            searchUseCaseFactory = container::createSearchUseCase,
            pinProvider = { pinViewModel.uiState.value.selectedPin },
            storeContextsProvider = { pinViewModel.uiState.value.storeContexts },
            sessionGenerationsProvider = { accountsViewModel.uiState.value.sessionGenerations() },
            demoModeProvider = { searchViewModel.uiState.value.demoMode },
            scope = scope,
        )
    }

    LaunchedEffect(Unit) {
        container.hydrateBackendUrlFromPrefs()
        runCatching { container.securePreferences.getSavedDeliveryPin() }
            .getOrNull()
            ?.let { savedPin -> pinViewModel.selectPin(savedPin) }
        container.refreshRemoteConfigs()
        homeViewModel.refreshForContextChange()
    }

    LaunchedEffect(pinState.selectedPin) {
        container.updatePlacesBias(pinState.selectedPin)
        homeViewModel.refreshForContextChange()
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
        homeViewModel.refreshForContextChange()
    }

    LaunchedEffect(searchState.isLoading, searchState.cards, searchState.query) {
        if (!searchState.isLoading && searchState.query.isNotBlank() && searchState.cards.isNotEmpty()) {
            homeViewModel.recordRecentSearch(searchState.query, searchState.cards)
        }
    }

    LaunchedEffect(activeTab) {
        if (activeTab == AppTab.ACCOUNTS) {
            accountsViewModel.refreshSessionStatus()
        }
    }

    LaunchedEffect(sharedQueryToken) {
        if (sharedQueryToken > 0L && !sharedQuery.isNullOrBlank()) {
            showPinPicker = false
            selectedCategory = null
            showCategoriesDirectory = false
            activeTab = AppTab.SEARCH
            searchViewModel.submitSearch(sharedQuery)
        }
    }

    BackHandler(enabled = showPinPicker || selectedCategory != null || showCategoriesDirectory) {
        when {
            showPinPicker -> showPinPicker = false
            selectedCategory != null -> {
                selectedCategory = null
                homeViewModel.closeCategory()
            }
            showCategoriesDirectory -> showCategoriesDirectory = false
        }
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
                val syncPolicy = if (config.capabilities.cartTransferMode == CartTransferMode.SERVER_REST) {
                    PreExistingCartPolicy.REPLACED
                } else {
                    null
                }
                val syncOutcome = if (!isDemo && desiredItems.isNotEmpty()) {
                    container.createCheckoutSyncUseCase(false).syncSingleLane(
                        basketId = "active-${pin.pincode}",
                        platformId = quote.platformId,
                        items = desiredItems,
                        context = storeContext,
                        pin = pin,
                        policy = syncPolicy,
                    )
                } else {
                    null
                }
                if (syncOutcome is CheckoutSyncOutcome.Failed) {
                    val displayName = StoreCatalog.metadata(quote.platformId).displayName
                    Toast.makeText(
                        context,
                        "Couldn't fully sync $displayName cart: ${syncOutcome.reason}",
                        Toast.LENGTH_LONG,
                    ).show()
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
                    shareCartUrl = (syncOutcome as? CheckoutSyncOutcome.Synced)?.result?.shareCartUrl,
                )
                context.startActivity(intent)
            }
        }
    }

    fun executeNativeCheckout(quote: CartQuote, skipAuthCheck: Boolean = false) {
        val isDemo = searchViewModel.uiState.value.demoMode
        val config = container.configsFor(isDemo)[quote.platformId] ?: return
        val meta = StoreCatalog.metadata(quote.platformId)
        scope.launch {
            val isServerRest = config.capabilities.cartTransferMode == CartTransferMode.SERVER_REST
            if (!isDemo && isServerRest && !skipAuthCheck) {
                val signedIn = storeSessionChecker.isSignedIn(quote.platformId, allowWebViewProbe = true)
                if (!signedIn) {
                    pendingNativeCheckoutQuote = quote
                    accountsViewModel.openCoachingSheet(quote.platformId)
                    return@launch
                } else {
                    accountsViewModel.confirmSignedIn(quote.platformId)
                }
            }

            val pin = pinViewModel.uiState.value.selectedPin
            val storeContext = pinViewModel.uiState.value.storeContexts[quote.platformId]
                ?: StoreContext(platformId = quote.platformId, addressId = pin.addressId)
            val desiredItems = buildDesiredItemsForQuote(quote)
            var syncError: String? = null
            var syncedSuccessfully = false
            val shareCartUrl = if (!isDemo && desiredItems.isNotEmpty()) {
                if (isServerRest) {
                    Toast.makeText(
                        context,
                        "Syncing cart to ${meta.displayName}…",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                val syncPolicy = if (isServerRest) PreExistingCartPolicy.REPLACED else null
                val outcome = container.createCheckoutSyncUseCase(false).syncSingleLane(
                    basketId = "active-${pin.pincode}",
                    platformId = quote.platformId,
                    items = desiredItems,
                    context = storeContext,
                    pin = pin,
                    policy = syncPolicy,
                )
                when (outcome) {
                    is CheckoutSyncOutcome.Synced -> {
                        syncedSuccessfully = outcome.result.synced
                        syncError = outcome.result.errorMessage
                        outcome.result.shareCartUrl
                    }
                    is CheckoutSyncOutcome.Failed -> {
                        syncError = outcome.reason
                        null
                    }
                    else -> null
                }
            } else {
                null
            }

            if (!isDemo) {
                when {
                    quote.platformId == PlatformId.BLINKIT && shareCartUrl.isNullOrBlank() -> {
                        Toast.makeText(
                            context,
                            syncError ?: "Could not create Blinkit share-cart link — opening Blinkit",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    isServerRest && syncedSuccessfully -> {
                        val tip = if (quote.platformId == PlatformId.INSTAMART) {
                            "Synced to Instamart — open Cart in the app to checkout"
                        } else {
                            "Cart synced to ${meta.displayName}"
                        }
                        Toast.makeText(context, tip, Toast.LENGTH_LONG).show()
                    }
                    isServerRest && !syncError.isNullOrBlank() -> {
                        Toast.makeText(
                            context,
                            "Cart sync issue (${meta.displayName}): $syncError",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            }

            CheckoutWebViewActivity.launchNativeHandoff(
                context = context,
                platformId = quote.platformId,
                config = config,
                shareCartUrl = shareCartUrl,
            )
        }
    }

    val launchNativeCheckout: (CartQuote) -> Unit = { quote ->
        executeNativeCheckout(quote, skipAuthCheck = false)
    }

    fun handleStoreSignInSuccess(platformId: PlatformId, savedPhone10: String? = null) {
        CookieManager.getInstance().flush()
        if (!savedPhone10.isNullOrBlank()) {
            accountsViewModel.savePhoneNumber(savedPhone10)
        }
        accountsViewModel.confirmSignedIn(platformId)
        val pending = pendingNativeCheckoutQuote?.takeIf { it.platformId == platformId }
        if (pending != null) {
            pendingNativeCheckoutQuote = null
        }
        scope.launch {
            if (platformId == PlatformId.BLINKIT) {
                runCatching { container.liveRuntime.refreshBlinkitTokens() }
            }
            basketViewModel.refreshComparison()
            if (pending != null) {
                executeNativeCheckout(pending, skipAuthCheck = true)
            }
        }
    }

    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    val view = LocalView.current
    val isOverlayOpen = showPinPicker ||
        selectedCategory != null ||
        showCategoriesDirectory ||
        accountsState.signInStore != null ||
        accountsState.quickOtpSignInStore != null
    val useDarkStatusBarIcons = !colors.isDark && (isOverlayOpen || activeTab != AppTab.HOME)
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = useDarkStatusBarIcons
        }
    }

    val highestPayable = basketState.availableQuotes.maxOfOrNull { it.netPayablePaise } ?: 0L
    val bestQuote = basketState.bestQuote
    val liveSavingsPaise = if (bestQuote != null && highestPayable > bestQuote.netPayablePaise) {
        highestPayable - bestQuote.netPayablePaise
    } else {
        0L
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background),
    ) {
        if (showPinPicker) {
            Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                PinPickerScreen(
                    viewModel = pinViewModel,
                    onBack = { showPinPicker = false },
                    onPinConfirmed = {
                        val selectedPin = pinViewModel.uiState.value.selectedPin
                        scope.launch {
                            runCatching { container.securePreferences.setSavedDeliveryPin(selectedPin) }
                        }
                        basketViewModel.refreshComparison()
                        homeViewModel.refreshForContextChange()
                        showPinPicker = false
                    },
                )
            }
        } else if (selectedCategory != null) {
            val activeCat = selectedCategory!!
            CategoryDetailScreen(
                category = activeCat,
                homeViewModel = homeViewModel,
                basketViewModel = basketViewModel,
                storeContexts = pinState.storeContexts,
                demoMode = searchState.demoMode,
                onBack = {
                    selectedCategory = null
                    homeViewModel.closeCategory()
                },
                onOpenSearch = { initialQuery ->
                    selectedCategory = null
                    showCategoriesDirectory = false
                    homeViewModel.closeCategory()
                    activeTab = AppTab.SEARCH
                    searchViewModel.submitSearch(initialQuery)
                },
            )
            // Keep Floating Smart Basket bar accessible while shopping a category
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 14.dp),
            ) {
                FloatingBasketBar(
                    visible = basketState.totalItemCount > 0,
                    itemCount = basketState.totalItemCount,
                    bestTotalPaise = bestQuote?.netPayablePaise ?: 0L,
                    savingsPaise = liveSavingsPaise,
                    bestPlatformId = bestQuote?.platformId,
                    onOpenBasket = {
                        selectedCategory = null
                        showCategoriesDirectory = false
                        homeViewModel.closeCategory()
                        activeTab = AppTab.BASKET
                    },
                )
            }
        } else if (showCategoriesDirectory) {
            CategoriesDirectoryScreen(
                onBack = { showCategoriesDirectory = false },
                onOpenSearch = {
                    showCategoriesDirectory = false
                    activeTab = AppTab.SEARCH
                },
                onSelectCategory = { cat ->
                    selectedCategory = cat
                    homeViewModel.openCategory(cat)
                },
            )
        } else {
            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                },
                label = "main_tab_crossfade",
                modifier = Modifier.fillMaxSize(),
            ) { tab ->
                when (tab) {
                    AppTab.HOME -> HomeScreen(
                        selectedPin = pinState.selectedPin,
                        storeContexts = pinState.storeContexts,
                        demoMode = searchState.demoMode,
                        homeViewModel = homeViewModel,
                        basketViewModel = basketViewModel,
                        onToggleDemoMode = searchViewModel::toggleDemoMode,
                        onOpenPinPicker = { showPinPicker = true },
                        onOpenAccounts = { activeTab = AppTab.ACCOUNTS },
                        onOpenAllCategories = { showCategoriesDirectory = true },
                        onOpenCategory = { cat ->
                            selectedCategory = cat
                            homeViewModel.openCategory(cat)
                        },
                        onNavigateToSearch = { initialQuery ->
                            activeTab = AppTab.SEARCH
                            if (initialQuery.isNotBlank()) {
                                searchViewModel.submitSearch(initialQuery)
                            } else if (!searchState.hasSearched) {
                                searchViewModel.submitSearch("")
                            }
                        },
                    )
                    AppTab.SEARCH -> Box(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                        SearchScreen(
                            viewModel = searchViewModel,
                            basketViewModel = basketViewModel,
                            selectedPin = pinState.selectedPin,
                            storeContexts = pinState.storeContexts,
                            onOpenPinPicker = { showPinPicker = true },
                        )
                    }
                    AppTab.BASKET -> Box(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                        BasketScreen(
                            viewModel = basketViewModel,
                            storeContexts = pinState.storeContexts,
                            onLaunchWebViewCheckout = launchInAppCheckout,
                            onLaunchNativeCheckout = launchNativeCheckout,
                            onBrowseGroceries = { activeTab = AppTab.HOME },
                        )
                    }
                    AppTab.ACCOUNTS -> Box(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                        AccountsScreen(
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
                            selectedPin = pinState.selectedPin,
                            onOpenPinPicker = { showPinPicker = true },
                        )
                    }
                }
            }

            // Floating Basket Bar + Frosted Pill Navigation Dock with clean bottom fade scrim
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                scheme.background.copy(alpha = 0.88f),
                                scheme.background,
                            ),
                        ),
                    )
                    .padding(top = 18.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FloatingBasketBar(
                    visible = activeTab == AppTab.HOME || activeTab == AppTab.SEARCH,
                    itemCount = basketState.totalItemCount,
                    bestTotalPaise = bestQuote?.netPayablePaise ?: 0L,
                    savingsPaise = liveSavingsPaise,
                    bestPlatformId = bestQuote?.platformId,
                    onOpenBasket = { activeTab = AppTab.BASKET },
                )

                FloatingBotanicalNavBar(
                    activeTab = activeTab,
                    basketCount = basketState.totalItemCount,
                    onSelectTab = { activeTab = it },
                )
            }
        }

        accountsState.coachingStore?.let { platformId ->
            StoreSignInChooserSheet(
                platformId = platformId,
                onDismiss = {
                    pendingNativeCheckoutQuote = null
                    accountsViewModel.dismissCoachingSheet()
                },
                onSelectQuickOtp = accountsViewModel::proceedToQuickOtpSignIn,
                onSelectWebView = accountsViewModel::proceedToWebViewSignIn,
            )
        }

        accountsState.quickOtpSignInStore?.let { platformId ->
            QuickOtpLoginOverlay(
                platformId = platformId,
                initialPhoneNumber = accountsState.savedPhoneNumber,
                selectedPin = pinState.selectedPin,
                onDismiss = {
                    pendingNativeCheckoutQuote = null
                    accountsViewModel.dismissQuickOtpSignIn()
                },
                onFallbackToWebView = accountsViewModel::switchQuickOtpToWebViewSignIn,
                onSignedIn = { savedPhone ->
                    handleStoreSignInSuccess(platformId, savedPhone10 = savedPhone)
                },
            )
        }

        accountsState.signInStore?.let { platformId ->
            val meta = StoreCatalog.metadata(platformId)
            FullScreenStoreSignInOverlay(
                platformId = platformId,
                displayName = meta.displayName,
                loginUrl = meta.loginUrl,
                selectedPin = pinState.selectedPin,
                onDismiss = {
                    pendingNativeCheckoutQuote = null
                    accountsViewModel.dismissSignInSheet()
                },
                onConfirmSignedIn = {
                    handleStoreSignInSuccess(platformId)
                },
            )
        }

        basketState.selectedItem?.let { selectedItem ->
            ProductDetailSheet(
                item = selectedItem,
                availableQuotes = basketState.availableQuotes,
                selectedPlatformId = basketState.selectedItemPlatformId,
                fetchedDetails = basketState.selectedItemDetails,
                isLoadingDetails = basketState.isLoadingItemDetails,
                storeContexts = pinState.storeContexts,
                onSelectPlatform = basketViewModel::selectItemDetailPlatform,
                onDismiss = basketViewModel::dismissItemDetail,
                onIncrement = { basketViewModel.incrementItem(selectedItem.catalogId) },
                onDecrement = { basketViewModel.decrementItem(selectedItem.catalogId) },
            )
        } ?: basketState.selectedCard?.let { selectedCard ->
            val itemKey = basketViewModel.itemKey(selectedCard)
            val qty = basketState.items.firstOrNull { it.catalogId == itemKey }?.quantity ?: 0
            ProductDetailSheet(
                card = selectedCard,
                quantity = qty,
                selectedPlatformId = basketState.selectedItemPlatformId,
                fetchedDetails = basketState.selectedItemDetails,
                isLoadingDetails = basketState.isLoadingItemDetails,
                storeContexts = pinState.storeContexts,
                onSelectPlatform = basketViewModel::selectItemDetailPlatform,
                onDismiss = basketViewModel::dismissItemDetail,
                onIncrement = {
                    if (qty == 0) basketViewModel.addProduct(selectedCard)
                    else basketViewModel.incrementItem(itemKey)
                },
                onDecrement = { basketViewModel.decrementItem(itemKey) },
            )
        }
    }
}

@Composable
private fun FloatingBotanicalNavBar(
    activeTab: AppTab,
    basketCount: Int,
    onSelectTab: (AppTab) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        shape = RoundedCornerShape(999.dp),
        color = colors.navBarSurface,
        border = BorderStroke(1.dp, colors.navDockBorder),
        shadowElevation = if (colors.isDark) 8.dp else 10.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppTab.entries.forEach { tab ->
                val isSelected = activeTab == tab
                val pillBg by animateColorAsState(
                    targetValue = if (isSelected) {
                        if (colors.isDark) scheme.secondaryContainer else colors.savingsBg
                    } else {
                        Color.Transparent
                    },
                    animationSpec = tween(200),
                    label = "nav_pill_bg",
                )
                val contentTint by animateColorAsState(
                    targetValue = if (isSelected) scheme.primary else scheme.onSurfaceVariant,
                    animationSpec = tween(200),
                    label = "nav_tint",
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(pillBg)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelectTab(tab) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Box {
                            Icon(
                                imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                contentDescription = tab.label,
                                tint = contentTint,
                                modifier = Modifier.size(21.dp),
                            )
                            if (tab == AppTab.BASKET && basketCount > 0) {
                                Surface(
                                    color = scheme.primary,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(start = 12.dp),
                                ) {
                                    Text(
                                        text = if (basketCount > 9) "9+" else basketCount.toString(),
                                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                                        color = scheme.onPrimary,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 0.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = contentTint,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
