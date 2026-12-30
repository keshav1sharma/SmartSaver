package com.smartsaver.android.features.basket

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartsaver.android.data.PricingFormatter
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.ui.components.EmptyStateCard
import com.smartsaver.android.ui.components.EtaPill
import com.smartsaver.android.ui.components.ProductThumbnail
import com.smartsaver.android.ui.components.QuantityStepper
import com.smartsaver.android.ui.components.RollingRupeeText
import com.smartsaver.android.ui.components.SavingsPill
import com.smartsaver.android.ui.components.StatusPill
import com.smartsaver.android.ui.components.StoreBadgeMode
import com.smartsaver.android.ui.components.StoreIdentityChip
import com.smartsaver.android.ui.components.StoreLogo
import com.smartsaver.android.ui.components.bouncyClickable
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.android.ui.theme.tabularNums
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.domain.BasketItemSpec
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.QuoteFreshness
import com.smartsaver.core.model.QuoteStatus
import com.smartsaver.core.model.SplitCartPlan

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BasketScreen(
    viewModel: BasketViewModel,
    storeContexts: Map<PlatformId, StoreContext> = emptyMap(),
    onLaunchWebViewCheckout: (CartQuote) -> Unit = {},
    onLaunchNativeCheckout: (CartQuote) -> Unit = {},
    onBrowseGroceries: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsState()
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background),
    ) {
        // Crisp Top Header
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = scheme.surface,
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Smart Basket",
                            style = MaterialTheme.typography.headlineLarge,
                            color = scheme.onSurface,
                        )
                        val availableCount = state.availableQuotes.size
                        val subtitleText = when {
                            state.items.isEmpty() -> "Add groceries to compare store totals"
                            state.isComparing && availableCount == 0 ->
                                "Comparing ${state.totalItemCount} item${if (state.totalItemCount == 1) "" else "s"} across stores…"
                            availableCount == 0 ->
                                "No store currently has these items available"
                            else ->
                                "${state.totalItemCount} item${if (state.totalItemCount == 1) "" else "s"} compared across $availableCount store${if (availableCount == 1) "" else "s"}"
                        }
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    if (state.items.isNotEmpty()) {
                        OutlinedButton(
                            onClick = viewModel::clearBasket,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, colors.subtleBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = colors.cardSurface,
                                contentColor = scheme.onSurface,
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text("Clear", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                HorizontalDivider(color = colors.subtleBorder)
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(scheme.background),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            state.statusBanner?.let { banner ->
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.savingsBg,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.subtleBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = colors.savingsText,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = banner,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.savingsText,
                            )
                        }
                    }
                }
            }

            if (state.items.isEmpty()) {
                item {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        EmptyStateCard(
                            icon = Icons.Rounded.ShoppingBasket,
                            title = "Your smart basket is empty",
                            subtitle = "Add groceries from Home or Compare to see exact store totals, live fees, and split-cart savings.",
                        )
                        Button(
                            onClick = onBrowseGroceries,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = scheme.primary,
                                contentColor = scheme.onPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                        ) {
                            Text("Explore Deals & Categories", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            } else {
                val availableQuotes = state.availableQuotes
                val highestPayable = availableQuotes.maxOfOrNull { it.netPayablePaise } ?: 0L
                val bestQuote = availableQuotes.firstOrNull()

                // 1. Celebratory Best Single-Store Winner Hero Card
                if (bestQuote != null) {
                    val savingsVsWorst = (highestPayable - bestQuote.netPayablePaise).coerceAtLeast(0L)
                    item(key = "winner_${bestQuote.platformId.wireName}") {
                        WinnerHeroCard(
                            quote = bestQuote,
                            savingsVsWorstPaise = savingsVsWorst,
                            onCheckout = { viewModel.openCheckoutSheet(bestQuote) },
                        )
                    }
                }

                // 2. Smart Split-Cart Bonus Optimizer Card
                state.splitCartPlan
                    ?.takeIf { plan ->
                        plan.savingsVsBestSinglePaise >= 1_000L &&
                            plan.legs.size == 2 &&
                            plan.legs.all { leg -> leg.status != QuoteStatus.UNAVAILABLE && leg.lineItems.isNotEmpty() }
                    }
                    ?.let { plan ->
                        item(key = "split_plan") {
                            SplitCartRecommendationCard(
                                plan = plan,
                                onCheckoutLeg = viewModel::openCheckoutSheet,
                            )
                        }
                    }

                // 3. Runner-up Ranked Stores (only stores with at least one basket item available)
                val runnerUps = availableQuotes.filter { it.platformId != bestQuote?.platformId }
                if (runnerUps.isNotEmpty()) {
                    item {
                        Text(
                            text = "All ${availableQuotes.size} Stores Ranked",
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                        )
                    }

                    val minPayable = bestQuote?.netPayablePaise ?: 0L
                    itemsIndexed(runnerUps, key = { _, q -> q.platformId.wireName }) { idx, quote ->
                        val deltaPaise = (quote.netPayablePaise - minPayable).coerceAtLeast(0L)
                        val ratio = if (highestPayable > 0L) {
                            (quote.netPayablePaise.toFloat() / highestPayable.toFloat()).coerceIn(0.25f, 1f)
                        } else {
                            0.5f
                        }
                        val isExpanded = state.expandedQuoteStore == quote.platformId
                        RunnerUpStoreCard(
                            rank = idx + 2,
                            quote = quote,
                            deltaFromBestPaise = deltaPaise,
                            barRatio = ratio,
                            isExpanded = isExpanded,
                            onToggleExpand = { viewModel.toggleQuoteExpanded(quote.platformId) },
                            onCheckout = { viewModel.openCheckoutSheet(quote) },
                        )
                    }
                }

                // 4. Your Basket Items
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.cardSurface,
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(1.dp, colors.subtleBorder),
                        shadowElevation = if (colors.isDark) 0.dp else 1.5.dp,
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "Your Basket Items (${state.totalItemCount})",
                                style = MaterialTheme.typography.titleMedium,
                                color = scheme.onSurface,
                            )
                            state.items.forEachIndexed { idx, item ->
                                if (idx > 0) HorizontalDivider(color = colors.subtleBorder)
                                val thumbUrl = item.knownOffersByPlatform.values
                                    .firstNotNullOfOrNull { it.imageUrl?.takeIf(String::isNotBlank) }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { viewModel.openItemDetail(item.catalogId) }
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        ProductThumbnail(
                                            imageUrl = thumbUrl,
                                            contentDescription = item.title,
                                            size = 48.dp,
                                            cornerRadius = 12.dp,
                                            showPlaceholderLabel = false,
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = scheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${item.packText} · ${PricingFormatter.formatInr(item.unitPricePaise)} each",
                                                style = MaterialTheme.typography.bodySmall.tabularNums(),
                                                color = scheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = "View full product details",
                                            tint = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    QuantityStepper(
                                        quantity = item.quantity,
                                        onIncrement = { viewModel.incrementItem(item.catalogId) },
                                        onDecrement = { viewModel.decrementItem(item.catalogId) },
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    OutlinedButton(
                        onClick = viewModel::markOrderedAndClear,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.subtleBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = colors.cardSurface,
                            contentColor = scheme.onSurface,
                        ),
                    ) {
                        Text("Mark Ordered / Clear Basket", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }

    state.checkoutQuote?.let { quote ->
        val meta = StoreCatalog.metadata(quote.platformId)
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissCheckoutSheet,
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
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StoreLogo(platformId = quote.platformId, size = 30.dp)
                        Text(
                            text = "Checkout on ${meta.displayName}",
                            style = MaterialTheme.typography.titleLarge,
                            color = scheme.onSurface,
                        )
                    }
                    Text(
                        text = PricingFormatter.formatInr(quote.netPayablePaise),
                        style = MaterialTheme.typography.headlineMedium.tabularNums(),
                        color = colors.savingsText,
                    )
                }
                Text(
                    text = quote.checkout.appHandoffNote ?: "Cart handoff ready for ${meta.displayName}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
                FeeBreakdownTable(quote = quote)
                Button(
                    onClick = {
                        viewModel.dismissCheckoutSheet()
                        onLaunchWebViewCheckout(quote)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.primary,
                        contentColor = scheme.onPrimary,
                    ),
                ) {
                    Text("Open In-App Checkout", style = MaterialTheme.typography.labelLarge)
                }
                if (quote.checkout.appHandoffSupport != AppHandoffSupport.UNSUPPORTED) {
                    OutlinedButton(
                        onClick = {
                            viewModel.dismissCheckoutSheet()
                            onLaunchNativeCheckout(quote)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.subtleBorder),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StoreLogo(platformId = quote.platformId, size = 18.dp)
                            Text(
                                text = "Open ${meta.displayName} App",
                                style = MaterialTheme.typography.labelLarge,
                                color = scheme.primary,
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        viewModel.dismissCheckoutSheet()
                        viewModel.markOrderedAndClear()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.subtleBorder),
                ) {
                    Text(
                        text = "Confirm & Mark Ordered",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurface,
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun WinnerHeroCard(
    quote: CartQuote,
    savingsVsWorstPaise: Long,
    onCheckout: () -> Unit,
) {
    val colors = SmartSaverTheme.colors
    val meta = StoreCatalog.metadata(quote.platformId)
    val gapPaise = quote.amountToFreeDeliveryPaise ?: 0L
    val thresholdPaise = quote.freeDeliveryThresholdPaise ?: 19_900L

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        shadowElevation = if (colors.isDark) 4.dp else 8.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(
                            colors.heroGradientStart,
                            colors.heroGradientMid,
                            colors.heroGradientEnd,
                        ),
                    ),
                    shape = RoundedCornerShape(24.dp),
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Top badges row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = Color.White.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = Color(0xFFFDE047),
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = "BEST SINGLE STORE",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                quote.etaMinutes?.let { eta ->
                    Surface(
                        color = Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = Color(0xFFA7F3D0),
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "$eta min",
                                style = MaterialTheme.typography.labelSmall.tabularNums(),
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            // Store Logo + Name Pill vs Grand Total + Savings Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StoreLogo(platformId = quote.platformId, size = 24.dp)
                        Text(
                            text = meta.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color(0xFF111B15),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    RollingRupeeText(
                        amountPaise = quote.netPayablePaise,
                        style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                    if (savingsVsWorstPaise > 0L) {
                        SavingsPill(
                            text = "You save ${PricingFormatter.formatInr(savingsVsWorstPaise)} vs highest",
                            onDarkHero = true,
                        )
                    }
                }
            }

            // Clean 3-column Fee Summary Strip
            Surface(
                color = Color.White.copy(alpha = 0.12f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp, horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    HeroFeeStat(
                        label = "Items",
                        value = PricingFormatter.formatInr(quote.itemSubtotalPaise),
                        modifier = Modifier.weight(1f),
                    )
                    HeroFeeStat(
                        label = "Delivery",
                        value = if (quote.fees.deliveryPaise == 0L) "FREE" else PricingFormatter.formatInr(quote.fees.deliveryPaise),
                        highlight = quote.fees.deliveryPaise == 0L,
                        modifier = Modifier.weight(1f),
                    )
                    val extraFees = quote.fees.handlingPaise + quote.fees.smallCartPaise
                    HeroFeeStat(
                        label = "Handling",
                        value = if (extraFees == 0L) "₹0" else PricingFormatter.formatInr(extraFees),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (gapPaise > 0L && thresholdPaise > 0L) {
                val progress = (quote.itemSubtotalPaise.toFloat() / thresholdPaise.toFloat()).coerceIn(0f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = "Add ${PricingFormatter.formatInr(gapPaise)} more to unlock free delivery",
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        color = Color(0xFFFEF3C7),
                    )
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = Color(0xFF5EEAD4),
                        trackColor = Color.White.copy(alpha = 0.2f),
                    )
                }
            }

            // Primary High-Contrast White CTA
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .bouncyClickable(pressedScale = 0.98f, onClick = onCheckout),
                color = Color.White,
                shape = RoundedCornerShape(14.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 13.dp, horizontal = 16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StoreLogo(platformId = quote.platformId, size = 20.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Checkout on ${meta.displayName}",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color(0xFF005B3C),
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = Color(0xFF005B3C),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroFeeStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.72f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.tabularNums(),
            color = if (highlight) Color(0xFF86EFAC) else Color.White,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun SplitCartRecommendationCard(
    plan: SplitCartPlan,
    onCheckoutLeg: (CartQuote) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.splitCardBg,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.2.dp, colors.splitCardBorder),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = colors.marigoldAccent,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = "Split-Cart Optimizer · Save ${PricingFormatter.formatInr(plan.savingsVsBestSinglePaise)} more",
                            style = MaterialTheme.typography.titleSmall.tabularNums(),
                            color = colors.amberText,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Combined total ${PricingFormatter.formatInr(plan.combinedPayablePaise)} across 2 stores",
                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }

            plan.legs.forEach { leg ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.cardSurface)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StoreIdentityChip(
                            platformId = leg.platformId,
                            mode = StoreBadgeMode.ADAPTIVE,
                            logoSize = 20.dp,
                            showContainer = false,
                        )
                        Text(
                            text = "${leg.lineItems.size} item${if (leg.lineItems.size == 1) "" else "s"} · ${PricingFormatter.formatInr(leg.netPayablePaise)}",
                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                            color = scheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                    Surface(
                        modifier = Modifier.bouncyClickable { onCheckoutLeg(leg) },
                        shape = RoundedCornerShape(999.dp),
                        color = colors.savingsBg,
                        border = BorderStroke(1.dp, scheme.primary.copy(alpha = 0.4f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Checkout",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.savingsText,
                                fontWeight = FontWeight.Bold,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = colors.savingsText,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RunnerUpStoreCard(
    rank: Int,
    quote: CartQuote,
    deltaFromBestPaise: Long,
    barRatio: Float,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onCheckout: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    val isLiveBill = quote.quoteFreshness == QuoteFreshness.LIVE_CART_BILL

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.cardSurface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, colors.subtleBorder),
        shadowElevation = if (colors.isDark) 0.dp else 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        color = colors.nestedSurface,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, colors.subtleBorder),
                    ) {
                        Text(
                            text = "#$rank",
                            style = MaterialTheme.typography.labelSmall.tabularNums(),
                            color = scheme.onSurfaceVariant,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                        )
                    }
                    StoreIdentityChip(
                        platformId = quote.platformId,
                        mode = StoreBadgeMode.ADAPTIVE,
                        logoSize = 22.dp,
                        showContainer = false,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    quote.etaMinutes?.let { EtaPill(etaMinutes = it) }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = PricingFormatter.formatInr(quote.netPayablePaise),
                        style = MaterialTheme.typography.titleMedium.tabularNums(),
                        color = scheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    if (deltaFromBestPaise > 0L) {
                        Surface(
                            color = colors.savingsBg,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = "+${PricingFormatter.formatInr(deltaFromBestPaise)}",
                                style = MaterialTheme.typography.labelSmall.tabularNums(),
                                color = colors.savingsText,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }

            // Comparative bar meter
            LinearProgressIndicator(
                progress = { barRatio },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = scheme.primary.copy(alpha = 0.65f),
                trackColor = scheme.surfaceContainerHighest,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.clickable(onClick = onToggleExpand),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusPill(
                        text = if (isLiveBill) "Live Bill" else "Estimated",
                        containerColor = if (isLiveBill) colors.savingsBg else colors.infoBg,
                        contentColor = if (isLiveBill) colors.savingsText else colors.infoText,
                        roundedPill = true,
                    )
                    Text(
                        text = if (isExpanded) "Hide fees" else "Fees",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                    Icon(
                        imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }

                OutlinedButton(
                    onClick = onCheckout,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, colors.subtleBorder),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = "Checkout",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                FeeBreakdownTable(quote = quote)
            }
        }
    }
}

@Composable
private fun FeeBreakdownTable(quote: CartQuote) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.nestedSurface, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FeeRow("Items subtotal", quote.itemSubtotalPaise)
        FeeRow("Delivery fee", quote.fees.deliveryPaise)
        FeeRow("Handling fee", quote.fees.handlingPaise)
        if (quote.fees.smallCartPaise > 0L) {
            FeeRow("Small cart fee", quote.fees.smallCartPaise)
        }
        if (quote.fees.surgePaise > 0L) {
            FeeRow("Surge fee", quote.fees.surgePaise)
        }
        if (quote.fees.slotPaise > 0L) {
            FeeRow("Slot fee", quote.fees.slotPaise)
        }
        if (quote.fees.taxOnChargesPaise > 0L) {
            FeeRow("Taxes on charges", quote.fees.taxOnChargesPaise)
        }
        if (quote.fees.otherPaise != 0L) {
            FeeRow("Other charges", quote.fees.otherPaise)
        }
        if (quote.walletCreditAppliedPaise > 0L) {
            FeeRow("Wallet credit", -quote.walletCreditAppliedPaise)
        }
        HorizontalDivider(color = colors.subtleBorder, modifier = Modifier.padding(vertical = 2.dp))
        FeeRow("Net payable", quote.netPayablePaise, bold = true)
    }
}

@Composable
private fun FeeRow(label: String, amountPaise: Long, bold: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall,
            color = if (bold) scheme.onSurface else scheme.onSurfaceVariant,
        )
        Text(
            text = if (amountPaise == 0L && !bold) "FREE" else PricingFormatter.formatInr(amountPaise),
            style = (if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall).tabularNums(),
            color = when {
                amountPaise < 0L -> colors.savingsText
                amountPaise == 0L && !bold -> colors.savingsText
                else -> scheme.onSurface
            },
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}
