package com.smartsaver.android

import android.os.Bundle
import android.webkit.CookieManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.smartsaver.android.data.AppContainer
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.features.accounts.AccountSessionStore
import com.smartsaver.android.features.accounts.AccountsScreen
import com.smartsaver.android.features.accounts.AccountsViewModel
import com.smartsaver.android.features.address.PinPickerScreen
import com.smartsaver.android.features.address.PinPickerViewModel
import com.smartsaver.android.features.basket.BasketScreen
import com.smartsaver.android.features.basket.BasketViewModel
import com.smartsaver.android.features.search.SearchScreen
import com.smartsaver.android.features.search.SearchViewModel
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.core.model.PlatformId

private enum class AppTab(val label: String, val icon: ImageVector) {
    SEARCH("Search", Icons.Rounded.Search),
    BASKET("Basket", Icons.Rounded.ShoppingBasket),
    ACCOUNTS("Accounts", Icons.Rounded.Person),
    PIN("Pin", Icons.Rounded.LocationOn),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as SmartSaverApp).container
        setContent {
            SmartSaverTheme {
                SmartSaverRoot(container = container)
            }
        }
    }
}

@Composable
private fun SmartSaverRoot(container: AppContainer) {
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableStateOf(AppTab.SEARCH) }

    val pinViewModel = remember {
        PinPickerViewModel(
            placesClient = container.placesClient,
            connectors = container.demoConnectors,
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
                    val cookieManager = CookieManager.getInstance()
                    val origins = StoreCatalog.defaultConfigs[platformId]?.allowedOrigins.orEmpty()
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

    val basketViewModel = remember {
        BasketViewModel(
            comparisonUseCaseFactory = container::createBasketComparisonUseCase,
            pinProvider = { pinViewModel.uiState.value.selectedPin },
            storeContextsProvider = { pinViewModel.uiState.value.storeContexts },
            accountPreferencesProvider = { accountsViewModel.uiState.value.preferencesByPlatform() },
            demoModeProvider = { searchViewModel.uiState.value.demoMode },
            scope = scope,
        )
    }

    val pinState by pinViewModel.uiState.collectAsState()
    val basketState by basketViewModel.uiState.collectAsState()

    Scaffold(
        bottomBar = {
            NavigationBar {
                AppTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        icon = {
                            if (tab == AppTab.BASKET && basketState.totalItemCount > 0) {
                                BadgedBox(
                                    badge = {
                                        Badge { Text(basketState.totalItemCount.toString()) }
                                    },
                                ) {
                                    Icon(tab.icon, contentDescription = tab.label)
                                }
                            } else {
                                Icon(tab.icon, contentDescription = tab.label)
                            }
                        },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (activeTab) {
                AppTab.SEARCH -> SearchScreen(
                    viewModel = searchViewModel,
                    basketViewModel = basketViewModel,
                    selectedPin = pinState.selectedPin,
                    storeContexts = pinState.storeContexts,
                    onOpenPinPicker = { activeTab = AppTab.PIN },
                )
                AppTab.BASKET -> BasketScreen(viewModel = basketViewModel)
                AppTab.ACCOUNTS -> AccountsScreen(
                    viewModel = accountsViewModel,
                    onPreferencesChanged = basketViewModel::refreshComparison,
                )
                AppTab.PIN -> PinPickerScreen(
                    viewModel = pinViewModel,
                    onPinConfirmed = {
                        basketViewModel.refreshComparison()
                        activeTab = AppTab.SEARCH
                    },
                )
            }
        }
    }
}
