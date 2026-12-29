package com.smartsaver.android.features.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartsaver.android.data.PricingFormatter
import com.smartsaver.android.features.basket.BasketViewModel
import com.smartsaver.android.features.search.resolveCardOfferBadges
import com.smartsaver.android.features.search.resolveOfferEtaMinutes
import com.smartsaver.android.features.search.sortCardOffers
import com.smartsaver.android.ui.components.EmptyStateCard
import com.smartsaver.android.ui.components.EtaPill
import com.smartsaver.android.ui.components.LivePulseDot
import com.smartsaver.android.ui.components.ProductThumbnail
import com.smartsaver.android.ui.components.QuantityStepper
import com.smartsaver.android.ui.components.SavingsPill
import com.smartsaver.android.ui.components.SkeletonShimmerCard
import com.smartsaver.android.ui.components.StatusPill
import com.smartsaver.android.ui.components.StoreBadgeMode
import com.smartsaver.android.ui.components.StoreIdentityChip
import com.smartsaver.android.ui.components.StoreLogo
import com.smartsaver.android.ui.components.bouncyClickable
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.android.ui.theme.tabularNums
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.domain.UnifiedProductCard
import com.smartsaver.core.model.PlatformId

/**
 * Full-screen visual Categories Directory grouped by aisle, using studio product photography.
 */
@Composable
fun CategoriesDirectoryScreen(
    onBack: () -> Unit,
    onOpenSearch: () -> Unit,
    onSelectCategory: (BrowseCategory) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding(),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = scheme.surface,
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = scheme.onSurface,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "All Categories",
                            style = MaterialTheme.typography.headlineSmall,
                            color = scheme.onSurface,
                        )
                        Text(
                            text = "${CategoryCatalog.all.size} aisles · Live multi-store prices",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onOpenSearch) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search",
                            tint = scheme.primary,
                        )
                    }
                }
                HorizontalDivider(color = colors.subtleBorder)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            CategoryCatalog.byAisle.forEach { (aisleName, categories) ->
                item(key = aisleName) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = aisleName,
                            style = MaterialTheme.typography.titleLarge,
                            color = scheme.onSurface,
                        )
                        categories.chunked(3).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowItems.forEach { category ->
                                    CategoryPhotoCard(
                                        category = category,
                                        onClick = { onSelectCategory(category) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(3 - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Reusable studio-photography category tile used on both Home and Categories Directory.
 */
@Composable
fun CategoryPhotoCard(
    category: BrowseCategory,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors

    Surface(
        modifier = modifier.bouncyClickable(onClick = onClick),
        color = colors.cardSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, colors.subtleBorder),
        shadowElevation = if (colors.isDark) 0.dp else 1.5.dp,
    ) {
        Column(
            modifier = Modifier.padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(13.dp))
                    .background(colors.nestedSurface),
            ) {
                Image(
                    painter = painterResource(id = category.imageRes),
                    contentDescription = category.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Surface(
                    color = colors.savingsBg.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp),
                ) {
                    Text(
                        text = category.savingsTag,
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        color = colors.savingsText,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = category.title,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 15.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 2.dp),
            )
        }
    }
}

/**
 * Full-featured Category Detail screen with left subcategory rail and 2-column live product grid.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryDetailScreen(
    category: BrowseCategory,
    homeViewModel: HomeViewModel,
    basketViewModel: BasketViewModel,
    storeContexts: Map<PlatformId, StoreContext>,
    demoMode: Boolean,
    onBack: () -> Unit,
    onOpenSearch: (String) -> Unit,
) {
    val homeState by homeViewModel.uiState.collectAsState()
    val basketState by basketViewModel.uiState.collectAsState()
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors

    val activeSub = category.subcategories.firstOrNull { it.id == homeState.activeSubcategoryId }
        ?: category.subcategories.first()
    var inspectedCard by remember { mutableStateOf<UnifiedProductCard?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding(),
    ) {
        // Sticky Category Header
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = scheme.surface,
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = scheme.onSurface,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = category.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = activeSub.label,
                                style = MaterialTheme.typography.titleLarge,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Surface(
                                color = if (!demoMode) colors.savingsBg else colors.amberBg,
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    LivePulseDot(
                                        color = if (!demoMode) scheme.primary else colors.amberText,
                                        size = 5.dp,
                                        animate = !demoMode,
                                    )
                                    Text(
                                        text = if (!demoMode) "Live" else "Demo",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (!demoMode) colors.savingsText else colors.amberText,
                                    )
                                }
                            }
                        }
                    }
                    IconButton(onClick = { onOpenSearch(activeSub.query) }) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search in ${category.title}",
                            tint = scheme.primary,
                        )
                    }
                }
                HorizontalDivider(color = colors.subtleBorder)
            }
        }

        // Split Pane: Left Subcategory Rail + Right 2-Column Product Grid
        Row(modifier = Modifier.fillMaxSize()) {
            // Left Vertical Subcategory Rail
            LazyColumn(
                modifier = Modifier
                    .width(86.dp)
                    .fillMaxHeight()
                    .background(colors.cardSurface),
                contentPadding = PaddingValues(top = 8.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(category.subcategories, key = { it.id }) { sub ->
                    val selected = sub.id == activeSub.id
                    val bg by animateColorAsState(
                        targetValue = if (selected) colors.savingsBg else Color.Transparent,
                        animationSpec = tween(180),
                        label = "sub_rail_bg",
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { homeViewModel.selectSubcategory(sub) }
                            .background(bg)
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(
                                        if (sub.id == "all") {
                                            colors.nestedSurface
                                        } else if (colors.isDark) {
                                            sub.darkBg
                                        } else {
                                            sub.lightBg
                                        },
                                    )
                                    .border(
                                        width = if (selected) 1.6.dp else 1.dp,
                                        color = if (selected) scheme.primary else colors.subtleBorder,
                                        shape = RoundedCornerShape(13.dp),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (sub.id == "all") {
                                    Image(
                                        painter = painterResource(id = category.imageRes),
                                        contentDescription = sub.label,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(
                                        imageVector = sub.icon,
                                        contentDescription = sub.label,
                                        tint = if (colors.isDark) sub.iconTintDark else sub.iconTintLight,
                                        modifier = Modifier.size(23.dp),
                                    )
                                }
                            }
                            Text(
                                text = sub.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) colors.savingsText else scheme.onSurfaceVariant,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 13.sp,
                            )
                        }
                        if (selected) {
                            Box(
                                modifier = Modifier
                                    .width(3.5.dp)
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp))
                                    .background(scheme.primary),
                            )
                        }
                    }
                }
            }

            VerticalDivider(color = colors.subtleBorder)

            // Right Product Grid Area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(scheme.background),
            ) {
                if (homeState.isLoadingCategory) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(6) {
                            SkeletonShimmerCard(height = 210.dp)
                        }
                    }
                } else if (homeState.categoryCards.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        EmptyStateCard(
                            icon = Icons.Rounded.ShoppingBasket,
                            title = "No live offers right now",
                            subtitle = homeState.categoryStoreErrors.values.firstOrNull()
                                ?: "Try refreshing or picking another aisle.",
                        )
                        OutlinedButton(
                            onClick = { homeViewModel.selectSubcategory(activeSub, forceRefresh = true) },
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, scheme.primary),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retry Live Stores")
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(
                            start = 10.dp,
                            end = 10.dp,
                            top = 10.dp,
                            bottom = if (basketState.totalItemCount > 0) 150.dp else 96.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        itemsIndexed(
                            items = homeState.categoryCards,
                            key = { idx, card -> "${card.canonicalSkuId ?: card.displayTitle}:$idx" },
                        ) { _, card ->
                            val itemKey = basketViewModel.itemKey(card)
                            val qty = basketState.items.firstOrNull { it.catalogId == itemKey }?.quantity ?: 0
                            CategoryProductGridCard(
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
    }

    // Multi-Store Price Comparison Bottom Sheet when tapping a grid card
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
private fun CategoryProductGridCard(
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
    val bestPrice = best?.pricePaise ?: 0L
    val mrp = best?.mrpPaise ?: bestPrice
    val pctOff = if (mrp > bestPrice && mrp > 0L) (((mrp - bestPrice) * 100) / mrp).toInt() else 0
    val unitPrice = best?.let { PricingFormatter.formatUnitPrice(it.pricePaise, it.packText) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .bouncyClickable(pressedScale = 0.98f, onClick = onInspect),
        color = colors.cardSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, colors.subtleBorder),
        shadowElevation = if (colors.isDark) 0.dp else 1.5.dp,
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            // Square real-photo hero box with % OFF pill + overlapping provider logos + Add stepper
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(13.dp))
                    .background(colors.nestedSurface),
            ) {
                ProductThumbnail(
                    imageUrl = imageUrl,
                    contentDescription = card.displayTitle,
                    size = 160.dp,
                    cornerRadius = 13.dp,
                    showPlaceholderLabel = true,
                    modifier = Modifier.fillMaxSize(),
                )

                if (pctOff >= 5) {
                    Surface(
                        color = scheme.primary,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                    ) {
                        Text(
                            text = "$pctOff% OFF",
                            style = MaterialTheme.typography.labelSmall.tabularNums(),
                            color = scheme.onPrimary,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }

                // Compact overlapping provider app logos (logo-only for tight grid space!)
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.cardSurface.copy(alpha = 0.94f))
                        .padding(horizontal = 4.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy((-4).dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    inStock.take(4).forEach { offer ->
                        StoreLogo(
                            platformId = offer.offer.platformId,
                            size = 18.dp,
                            modifier = Modifier.border(1.dp, colors.cardSurface, RoundedCornerShape(6.dp)),
                        )
                    }
                }
            }

            // Price row + morphing stepper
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
                        maxLines = 1,
                    )
                    if (mrp > bestPrice) {
                        Text(
                            text = PricingFormatter.formatInr(mrp),
                            style = MaterialTheme.typography.labelSmall.tabularNums(),
                            color = scheme.onSurfaceVariant,
                            textDecoration = TextDecoration.LineThrough,
                            maxLines = 1,
                        )
                    }
                }
                QuantityStepper(
                    quantity = quantity,
                    onIncrement = onIncrement,
                    onDecrement = onDecrement,
                    filledWhenZero = false,
                )
            }

            Text(
                text = card.displayTitle,
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 16.sp,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = card.packSummary.ifBlank { best?.packText.orEmpty() },
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (unitPrice != null) {
                    Text(
                        text = unitPrice,
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        color = scheme.primary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductComparisonSheet(
    card: UnifiedProductCard,
    quantity: Int,
    storeContexts: Map<PlatformId, StoreContext>,
    onDismiss: () -> Unit,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    val displayOffers = sortCardOffers(card.offers, storeContexts)
    val inStockOffers = displayOffers.filter { it.offer.inStock }
    val bestOffer = inStockOffers.firstOrNull()?.offer
    val worstOffer = inStockOffers.lastOrNull()?.offer
    val spreadPaise = if (bestOffer != null && worstOffer != null) {
        (worstOffer.pricePaise - bestOffer.pricePaise).coerceAtLeast(0L)
    } else {
        0L
    }
    val offerBadges = resolveCardOfferBadges(displayOffers, storeContexts)
    val imageUrl = displayOffers.firstNotNullOfOrNull { it.offer.imageUrl?.takeIf(String::isNotBlank) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.cardSurface,
        contentColor = scheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProductThumbnail(
                    imageUrl = imageUrl,
                    contentDescription = card.displayTitle,
                    size = 68.dp,
                    cornerRadius = 16.dp,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = card.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = card.packSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    if (spreadPaise > 0L) {
                        SavingsPill(text = "Save ${PricingFormatter.formatInr(spreadPaise)} across stores")
                    }
                }
                QuantityStepper(
                    quantity = quantity,
                    onIncrement = onIncrement,
                    onDecrement = onDecrement,
                    filledWhenZero = true,
                )
            }

            HorizontalDivider(color = colors.subtleBorder)

            Text(
                text = "Compare Across Stores",
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant,
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                displayOffers.forEach { unifiedOffer ->
                    val offer = unifiedOffer.offer
                    val badge = offerBadges[offer.platformId]
                    val isBest = badge != null || (inStockOffers.size == 1 && offer.inStock)
                    val eta = resolveOfferEtaMinutes(offer.platformId, storeContexts)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = if (isBest) colors.savingsBg else colors.nestedSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = if (isBest) 1.3.dp else 1.dp,
                            color = if (isBest) scheme.primary else colors.subtleBorder,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                StoreIdentityChip(
                                    platformId = offer.platformId,
                                    mode = StoreBadgeMode.LOGO_AND_NAME,
                                    logoSize = 22.dp,
                                    showContainer = false,
                                )
                                EtaPill(etaMinutes = eta)
                            }
                            if (offer.inStock) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (badge != null) {
                                        StatusPill(
                                            text = badge.label,
                                            containerColor = scheme.primary,
                                            contentColor = scheme.onPrimary,
                                        )
                                    }
                                    if (offer.mrpPaise > offer.pricePaise) {
                                        Text(
                                            text = PricingFormatter.formatInr(offer.mrpPaise),
                                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                                            color = scheme.onSurfaceVariant,
                                            textDecoration = TextDecoration.LineThrough,
                                        )
                                    }
                                    Text(
                                        text = PricingFormatter.formatInr(offer.pricePaise),
                                        style = MaterialTheme.typography.titleMedium.tabularNums(),
                                        color = if (isBest) colors.savingsText else scheme.onSurface,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            } else {
                                Text(
                                    text = "Out of stock",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.error,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}
