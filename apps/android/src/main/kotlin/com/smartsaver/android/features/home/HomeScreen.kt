package com.smartsaver.android.features.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RiceBowl
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartsaver.android.R
import com.smartsaver.android.data.PricingFormatter
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.features.basket.BasketViewModel
import com.smartsaver.android.features.search.resolveOfferEtaMinutes
import com.smartsaver.android.features.search.sortCardOffers
import com.smartsaver.android.ui.components.LivePulseDot
import com.smartsaver.android.ui.components.ProductThumbnail
import com.smartsaver.android.ui.components.QuantityStepper
import com.smartsaver.android.ui.components.SkeletonShimmerCard
import com.smartsaver.android.ui.components.StoreBadgeMode
import com.smartsaver.android.ui.components.StoreIdentityChip
import com.smartsaver.android.ui.components.StoreLogo
import com.smartsaver.android.ui.components.bouncyClickable
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.android.ui.theme.tabularNums
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.domain.UnifiedProductCard
import com.smartsaver.core.model.PlatformId
import kotlinx.coroutines.delay

private data class HomeFilterChip(
    val id: String,
    val label: String,
    val icon: ImageVector,
)

private val HomeQuickFilters = listOf(
    HomeFilterChip("all", "All", Icons.Rounded.GridView),
    HomeFilterChip("steals", "Steals", Icons.Rounded.LocalFireDepartment),
    HomeFilterChip("fresh", "Fresh", Icons.Rounded.Eco),
    HomeFilterChip("dairy", "Dairy", Icons.Rounded.LocalDrink),
    HomeFilterChip("staples", "Staples", Icons.Rounded.RiceBowl),
    HomeFilterChip("snacks", "Snacks", Icons.Rounded.Cookie),
)

private val RotatingSearchHints = listOf(
    "\"Amul milk\"",
    "\"Aashirvaad atta\"",
    "\"Fortune oil\"",
    "\"farm eggs\"",
    "\"Basmati rice\"",
)

@Composable
fun HomeScreen(
    selectedPin: DeliveryPin,
    storeContexts: Map<PlatformId, StoreContext>,
    demoMode: Boolean,
    homeViewModel: HomeViewModel,
    basketViewModel: BasketViewModel,
    onToggleDemoMode: () -> Unit,
    onOpenPinPicker: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenAllCategories: () -> Unit,
    onOpenCategory: (BrowseCategory) -> Unit,
    onNavigateToSearch: (String) -> Unit,
) {
    val homeState by homeViewModel.uiState.collectAsState()
    val basketState by basketViewModel.uiState.collectAsState()
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    var hintIndex by remember { mutableIntStateOf(0) }
    var inspectedCard by remember { mutableStateOf<UnifiedProductCard?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(2_800L)
            hintIndex = (hintIndex + 1) % RotatingSearchHints.size
        }
    }

    val totalSpotlightSavingsPaise = remember(homeState.homeDeals) {
        homeState.homeDeals.take(5).sumOf { card ->
            val inStock = card.offers.map { it.offer }.filter { it.inStock }
            val minP = inStock.minOfOrNull { it.pricePaise } ?: 0L
            val maxMrp = inStock.maxOfOrNull { it.mrpPaise } ?: minP
            (maxMrp - minP).coerceAtLeast(0L)
        }
    }

    val fastestEtaMinutes = remember(storeContexts) {
        StoreCatalog.activeM1Platforms.minOf { platform ->
            storeContexts[platform]?.etaMinutes ?: StoreCatalog.metadata(platform).defaultEtaMinutes
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background),
        contentPadding = PaddingValues(bottom = if (basketState.totalItemCount > 0) 166.dp else 106.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // Atmospheric Edge-to-Edge Botanical Header
        item {
            BotanicalHomeHeader(
                selectedPin = selectedPin,
                fastestEtaMinutes = fastestEtaMinutes,
                demoMode = demoMode,
                rotatingHint = RotatingSearchHints[hintIndex],
                selectedFilterId = homeState.selectedFilterId,
                onSelectFilter = { homeViewModel.selectHomeFilter(it) },
                onOpenPinPicker = onOpenPinPicker,
                onToggleDemoMode = onToggleDemoMode,
                onOpenAccounts = onOpenAccounts,
                onTapSearch = { onNavigateToSearch("") },
            )
        }

        // Live Price Drops Spotlight Hero Card
        item {
            LivePriceDropsBanner(
                totalSavingsPaise = totalSpotlightSavingsPaise,
                isLive = !demoMode,
                onExploreSteals = { onOpenCategory(CategoryCatalog.findById("staples")) },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        // Shop by Category — Real Studio Product Photography Cards
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Shop by Category",
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSurface,
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onOpenAllCategories)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "See All",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.primary,
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                CategoryCatalog.homePrimarySix.chunked(3).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rowItems.forEach { category ->
                            CategoryPhotoCard(
                                category = category,
                                onClick = { onOpenCategory(category) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        // Biggest Savings Near You — LIVE Multi-Store Feed (or Demo in Demo Mode)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "Biggest Savings Near You",
                            style = MaterialTheme.typography.titleLarge,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (!demoMode) {
                                Surface(
                                    color = colors.savingsBg,
                                    shape = RoundedCornerShape(999.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        LivePulseDot(color = scheme.primary, size = 5.dp, animate = true)
                                        Text(
                                            text = "LIVE",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.savingsText,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                            Text(
                                text = if (!demoMode) {
                                    "Real-time lowest prices"
                                } else {
                                    "Switch to Live for real-time prices"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable {
                                homeViewModel.selectHomeFilter(homeState.selectedFilterId, forceRefresh = true)
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh deals",
                            tint = scheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Refresh",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.primary,
                        )
                    }
                }

                if (homeState.isLoadingHomeDeals) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(3) {
                            SkeletonShimmerCard(
                                modifier = Modifier.width(178.dp),
                                height = 228.dp,
                            )
                        }
                    }
                } else if (homeState.homeDeals.isEmpty()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        color = colors.cardSurface,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, colors.subtleBorder),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = homeState.homeError ?: "Live stores are warming up...",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = {
                                    homeViewModel.selectHomeFilter(homeState.selectedFilterId, forceRefresh = true)
                                },
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text("Fetch Live Deals")
                            }
                        }
                    }
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(
                            items = homeState.homeDeals,
                            key = { idx, card -> "deal:${card.canonicalSkuId ?: card.displayTitle}:$idx" },
                        ) { _, card ->
                            val itemKey = basketViewModel.itemKey(card)
                            val qty = basketState.items.firstOrNull { it.catalogId == itemKey }?.quantity ?: 0
                            LiveHomeDealCard(
                                card = card,
                                quantity = qty,
                                storeContexts = storeContexts,
                                onInspect = { inspectedCard = card },
                                onIncrement = {
                                    if (qty == 0) basketViewModel.addProduct(card)
                                    else basketViewModel.incrementItem(itemKey)
                                },
                                onDecrement = { basketViewModel.decrementItem(itemKey) },
                            )
                        }
                    }
                }
            }
        }

        // Recent Live Search Picks Shelf (auto-populated from Compare searches!)
        val recentQuery = homeState.recentSearchQuery
        if (!recentQuery.isNullOrBlank() && homeState.recentSearchCards.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Your \"$recentQuery\" picks",
                                style = MaterialTheme.typography.titleLarge,
                                color = scheme.onSurface,
                            )
                            Text(
                                text = "From your last live comparison",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onNavigateToSearch(recentQuery) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "Live prices",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.primary,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(
                            items = homeState.recentSearchCards,
                            key = { idx, card -> "recent:${card.canonicalSkuId ?: card.displayTitle}:$idx" },
                        ) { _, card ->
                            val itemKey = basketViewModel.itemKey(card)
                            val qty = basketState.items.firstOrNull { it.catalogId == itemKey }?.quantity ?: 0
                            LiveHomeDealCard(
                                card = card,
                                quantity = qty,
                                storeContexts = storeContexts,
                                onInspect = { inspectedCard = card },
                                onIncrement = {
                                    if (qty == 0) basketViewModel.addProduct(card)
                                    else basketViewModel.incrementItem(itemKey)
                                },
                                onDecrement = { basketViewModel.decrementItem(itemKey) },
                            )
                        }
                    }
                }
            }
        }

        // Live Store Coverage Strip
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Live Stores at ${selectedPin.label}",
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StoreCatalog.activeM1Platforms.forEach { platformId ->
                        val meta = StoreCatalog.metadata(platformId)
                        val eta = storeContexts[platformId]?.etaMinutes ?: meta.defaultEtaMinutes
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .bouncyClickable { onOpenAllCategories() },
                            color = colors.cardSurface,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, colors.subtleBorder),
                            shadowElevation = if (colors.isDark) 0.dp else 1.dp,
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                StoreLogo(platformId = platformId, size = 28.dp)
                                Text(
                                    text = meta.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${eta} min",
                                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                                    color = colors.savingsText,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Tap any Home deal card -> live multi-store comparison bottom sheet
    inspectedCard?.let { card ->
        val itemKey = basketViewModel.itemKey(card)
        val qty = basketState.items.firstOrNull { it.catalogId == itemKey }?.quantity ?: 0
        ProductComparisonSheet(
            card = card,
            quantity = qty,
            storeContexts = storeContexts,
            onDismiss = { inspectedCard = null },
            onIncrement = {
                if (qty == 0) basketViewModel.addProduct(card)
                else basketViewModel.incrementItem(itemKey)
            },
            onDecrement = { basketViewModel.decrementItem(itemKey) },
        )
    }
}

@Composable
private fun BotanicalHomeHeader(
    selectedPin: DeliveryPin,
    fastestEtaMinutes: Int,
    demoMode: Boolean,
    rotatingHint: String,
    selectedFilterId: String,
    onSelectFilter: (String) -> Unit,
    onOpenPinPicker: () -> Unit,
    onToggleDemoMode: () -> Unit,
    onOpenAccounts: () -> Unit,
    onTapSearch: () -> Unit,
) {
    val colors = SmartSaverTheme.colors
    val headerShape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(headerShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        colors.heroGradientStart,
                        colors.heroGradientMid,
                        colors.heroGradientEnd,
                    ),
                ),
            ),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val leafColor = Color.White.copy(alpha = 0.08f)
            val leafPath = Path().apply {
                moveTo(w * 0.78f, h * 0.02f)
                cubicTo(w * 0.98f, h * 0.12f, w * 1.02f, h * 0.42f, w * 0.80f, h * 0.62f)
                cubicTo(w * 0.68f, h * 0.40f, w * 0.68f, h * 0.16f, w * 0.78f, h * 0.02f)
            }
            drawPath(leafPath, color = leafColor, style = Stroke(width = 2.dp.toPx()))
            drawLine(
                color = leafColor,
                start = Offset(w * 0.78f, h * 0.04f),
                end = Offset(w * 0.80f, h * 0.60f),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = colors.heroGlow.copy(alpha = 0.12f),
                radius = w * 0.34f,
                center = Offset(w * 0.92f, h * 0.15f),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenPinPicker)
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.smartsaver_logo),
                        contentDescription = "SmartSaver",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(12.dp)),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "SmartSaver",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = Color(0xFFA7F3D0),
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "${selectedPin.label} · ${selectedPin.pincode}",
                                style = MaterialTheme.typography.bodySmall.tabularNums(),
                                color = Color.White.copy(alpha = 0.9f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                imageVector = Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val isLive = !demoMode
                    Surface(
                        modifier = Modifier.bouncyClickable(onClick = onToggleDemoMode),
                        color = Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            LivePulseDot(
                                color = if (isLive) Color(0xFF4ADE80) else Color(0xFFFBBF24),
                                size = 6.dp,
                                animate = isLive,
                            )
                            Text(
                                text = if (isLive) "Live" else "Demo",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .size(34.dp)
                            .bouncyClickable(onClick = onOpenAccounts),
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = "Accounts",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // Fastest ETA + live provider logos pill
            Surface(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = Color(0xFFFDE047),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Fastest $fastestEtaMinutes min · Comparing 4 stores",
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        color = Color.White,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        StoreCatalog.activeM1Platforms.forEach { platformId ->
                            StoreLogo(platformId = platformId, size = 15.dp)
                        }
                    }
                }
            }

            // Floating White Pill Search Bar with rotating hints
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .bouncyClickable(pressedScale = 0.985f, onClick = onTapSearch),
                shape = RoundedCornerShape(999.dp),
                color = if (colors.isDark) Color(0xFF141F19) else Color.White,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (colors.isDark) Color.White.copy(alpha = 0.16f) else Color.White,
                ),
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = if (colors.isDark) Color(0xFF5EEAD4) else Color(0xFF006B47),
                        modifier = Modifier.size(20.dp),
                    )
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Search ",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (colors.isDark) Color(0xFFA7BCB0) else Color(0xFF5B6B61),
                        )
                        AnimatedContent(
                            targetState = rotatingHint,
                            transitionSpec = {
                                (slideInVertically { it / 2 } + fadeIn(tween(240))) togetherWith
                                    (slideOutVertically { -it / 2 } + fadeOut(tween(180)))
                            },
                            label = "search_hint_roll",
                        ) { hint ->
                            Text(
                                text = hint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (colors.isDark) Color(0xFFECF4EE) else Color(0xFF111B15),
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Quick Category Filter Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HomeQuickFilters.forEach { chip ->
                    val selected = selectedFilterId == chip.id
                    val bg by animateColorAsState(
                        targetValue = if (selected) Color.White else Color.White.copy(alpha = 0.12f),
                        animationSpec = tween(180),
                        label = "home_chip_bg",
                    )
                    val fg by animateColorAsState(
                        targetValue = if (selected) Color(0xFF005B3C) else Color.White,
                        animationSpec = tween(180),
                        label = "home_chip_fg",
                    )
                    Surface(
                        modifier = Modifier.bouncyClickable { onSelectFilter(chip.id) },
                        shape = RoundedCornerShape(999.dp),
                        color = bg,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = chip.icon,
                                contentDescription = null,
                                tint = fg,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = chip.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = fg,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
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

@Composable
private fun LivePriceDropsBanner(
    totalSavingsPaise: Long,
    isLive: Boolean,
    onExploreSteals: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SmartSaverTheme.colors
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .bouncyClickable(pressedScale = 0.98f, onClick = onExploreSteals),
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        shadowElevation = if (colors.isDark) 0.dp else 4.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            colors.heroGradientStart,
                            colors.heroGradientMid,
                            Color(0xFF10855B),
                        ),
                    ),
                    shape = RoundedCornerShape(22.dp),
                )
                .padding(18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (isLive) "Live Price Drops" else "Today's Top Drops",
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                    )
                    Text(
                        text = if (totalSavingsPaise > 0L) {
                            "Save up to ${PricingFormatter.formatInr(totalSavingsPaise)} on today's essentials across 4 stores"
                        } else {
                            "Real-time multi-store price comparison across 4 stores"
                        },
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                        color = Color.White.copy(alpha = 0.88f),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Surface(
                        color = colors.marigoldAccent,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = "Explore Steals",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.marigoldOnAccent,
                                fontWeight = FontWeight.Bold,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = colors.marigoldOnAccent,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        color = colors.marigoldAccent,
                        shape = RoundedCornerShape(14.dp),
                        shadowElevation = 4.dp,
                    ) {
                        Text(
                            text = "UP TO\n32% OFF",
                            style = MaterialTheme.typography.labelSmall.tabularNums(),
                            color = colors.marigoldOnAccent,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = 13.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        StoreCatalog.activeM1Platforms.take(4).forEach { platformId ->
                            StoreLogo(platformId = platformId, size = 18.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveHomeDealCard(
    card: UnifiedProductCard,
    quantity: Int,
    storeContexts: Map<PlatformId, StoreContext>,
    onInspect: () -> Unit,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    val sorted = sortCardOffers(card.offers, storeContexts)
    val inStock = sorted.filter { it.offer.inStock }
    val best = inStock.firstOrNull()?.offer ?: sorted.firstOrNull()?.offer
    val imageUrl = sorted.firstNotNullOfOrNull { it.offer.imageUrl?.takeIf(String::isNotBlank) }
    val bestStore = best?.platformId ?: PlatformId.BLINKIT
    val bestPrice = best?.pricePaise ?: 0L
    val mrp = best?.mrpPaise ?: bestPrice
    val savingsPaise = (mrp - bestPrice).coerceAtLeast(0L)
    val bestEta = resolveOfferEtaMinutes(bestStore, storeContexts)

    Surface(
        modifier = Modifier
            .width(178.dp)
            .bouncyClickable(pressedScale = 0.98f, onClick = onInspect),
        color = colors.cardSurface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, colors.subtleBorder),
        shadowElevation = if (colors.isDark) 0.dp else 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(106.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.nestedSurface),
            ) {
                ProductThumbnail(
                    imageUrl = imageUrl,
                    contentDescription = card.displayTitle,
                    size = 158.dp,
                    cornerRadius = 14.dp,
                    showPlaceholderLabel = true,
                    modifier = Modifier.fillMaxSize(),
                )
                if (savingsPaise > 0L) {
                    Surface(
                        color = colors.savingsBg.copy(alpha = 0.95f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                    ) {
                        Text(
                            text = "SAVE ${PricingFormatter.formatInr(savingsPaise)}",
                            style = MaterialTheme.typography.labelSmall.tabularNums(),
                            color = colors.savingsText,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                // Compact overlapping provider logos when multiple stores carry the item
                if (inStock.size > 1) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(colors.cardSurface.copy(alpha = 0.94f))
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy((-3).dp),
                    ) {
                        inStock.take(4).forEach { offer ->
                            StoreLogo(platformId = offer.offer.platformId, size = 16.dp)
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = card.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = card.packSummary.ifBlank { best?.packText.orEmpty() },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                StoreIdentityChip(
                    platformId = bestStore,
                    mode = StoreBadgeMode.ADAPTIVE,
                    logoSize = 16.dp,
                    showContainer = false,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${bestEta}m",
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = PricingFormatter.formatInr(bestPrice),
                        style = MaterialTheme.typography.titleMedium.tabularNums(),
                        color = scheme.onSurface,
                        fontWeight = FontWeight.Bold,
                    )
                    if (mrp > bestPrice) {
                        Text(
                            text = PricingFormatter.formatInr(mrp),
                            style = MaterialTheme.typography.labelSmall.tabularNums(),
                            color = scheme.onSurfaceVariant,
                            textDecoration = TextDecoration.LineThrough,
                        )
                    }
                }
                QuantityStepper(
                    quantity = quantity,
                    onIncrement = onIncrement,
                    onDecrement = onDecrement,
                    filledWhenZero = true,
                )
            }
        }
    }
}
