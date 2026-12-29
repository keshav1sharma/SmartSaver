package com.smartsaver.android.features.basket

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material.icons.rounded.Verified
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartsaver.android.data.PricingFormatter
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.ui.components.EmptyStateCard
import com.smartsaver.android.ui.components.EtaPill
import com.smartsaver.android.ui.components.ProductThumbnail
import com.smartsaver.android.ui.components.QuantityStepper
import com.smartsaver.android.ui.components.SavingsPill
import com.smartsaver.android.ui.components.StatusPill
import com.smartsaver.android.ui.components.StoreChip
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.android.ui.theme.tabularNums
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.QuoteFreshness
import com.smartsaver.core.model.SplitCartPlan

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BasketScreen(
    viewModel: BasketViewModel,
    onLaunchWebViewCheckout: (CartQuote) -> Unit = {},
    onLaunchNativeCheckout: (CartQuote) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsState()
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    var collapsedWinner by remember { mutableStateOf<PlatformId?>(null) }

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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Basket Comparison",
                            style = MaterialTheme.typography.headlineLarge,
                            color = scheme.onSurface,
                        )
                        Text(
                            text = "${state.totalItemCount} item${if (state.totalItemCount == 1) "" else "s"} compared across 4 stores",
                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    if (state.items.isNotEmpty()) {
                        OutlinedButton(
                            onClick = viewModel::clearBasket,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, scheme.outlineVariant),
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
                HorizontalDivider(color = scheme.outlineVariant)
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(scheme.background),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            state.statusBanner?.let { banner ->
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.savingsBg,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, scheme.outlineVariant),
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
                    EmptyStateCard(
                        icon = Icons.Rounded.ShoppingBasket,
                        title = "Your basket is empty",
                        subtitle = "Add items from Search to compare full cart totals, fees, and free-delivery gaps.",
                    )
                }
            } else {
                // Items in Basket Card
                item {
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
                            Text(
                                text = "Items in basket",
                                style = MaterialTheme.typography.titleMedium,
                                color = scheme.onSurface,
                            )
                            state.items.forEachIndexed { idx, item ->
                                if (idx > 0) HorizontalDivider(color = scheme.outlineVariant)
                                val thumbUrl = item.knownOffersByPlatform.values
                                    .firstNotNullOfOrNull { it.imageUrl?.takeIf(String::isNotBlank) }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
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
                                            style = MaterialTheme.typography.titleMedium,
                                            color = scheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${item.packText} · ${PricingFormatter.formatInr(item.unitPricePaise)} each",
                                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                                            color = scheme.onSurfaceVariant,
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

                // Split-Cart Recommendation Card
                state.splitCartPlan
                    ?.takeIf { it.savingsVsBestSinglePaise >= 1_000L && it.legs.size == 2 }
                    ?.let { plan ->
                        item {
                            SplitCartRecommendationCard(
                                plan = plan,
                                onCheckoutLeg = viewModel::openCheckoutSheet,
                            )
                        }
                    }

                // Ranked Store Totals
                if (state.rankedQuotes.isNotEmpty()) {
                    item {
                        Text(
                            text = "Store totals (ranked lowest first)",
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                        )
                    }

                    val highestPayable = state.rankedQuotes.maxOfOrNull { it.netPayablePaise } ?: 0L
                    items(state.rankedQuotes, key = { it.platformId.wireName }) { quote ->
                        val isBest = quote.platformId == state.bestQuote?.platformId
                        val savingsVsWorst = (highestPayable - quote.netPayablePaise).coerceAtLeast(0L)
                        val isExpanded = if (isBest && state.expandedQuoteStore == null) {
                            collapsedWinner != quote.platformId
                        } else {
                            state.expandedQuoteStore == quote.platformId
                        }
                        StoreQuoteCard(
                            quote = quote,
                            isBest = isBest,
                            savingsVsWorstPaise = if (isBest) savingsVsWorst else 0L,
                            isExpanded = isExpanded,
                            onToggleExpand = {
                                if (isBest && state.expandedQuoteStore == null) {
                                    collapsedWinner = if (collapsedWinner == quote.platformId) null else quote.platformId
                                } else {
                                    viewModel.toggleQuoteExpanded(quote.platformId)
                                }
                            },
                            onCheckout = { viewModel.openCheckoutSheet(quote) },
                        )
                    }
                }

                item {
                    OutlinedButton(
                        onClick = viewModel::markOrderedAndClear,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, scheme.outlineVariant),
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
                    Text(
                        text = "Checkout with ${meta.displayName}",
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSurface,
                    )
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
                    shape = RoundedCornerShape(12.dp),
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
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, scheme.outlineVariant),
                    ) {
                        Text(
                            text = "Open Native App (${meta.displayName})",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.primary,
                        )
                    }
                }
                OutlinedButton(
                    onClick = {
                        viewModel.dismissCheckoutSheet()
                        viewModel.markOrderedAndClear()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, scheme.outlineVariant),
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
private fun SplitCartRecommendationCard(
    plan: SplitCartPlan,
    onCheckoutLeg: (CartQuote) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.savingsBg,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(2.dp, scheme.primary),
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Split across 2 stores",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.savingsText,
                    )
                    Text(
                        text = "Combined total ${PricingFormatter.formatInr(plan.combinedPayablePaise)}",
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                        color = scheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                SavingsPill(
                    text = "Save ${PricingFormatter.formatInr(plan.savingsVsBestSinglePaise)}",
                    icon = Icons.Rounded.Verified,
                )
            }

            plan.legs.forEach { leg ->
                val meta = StoreCatalog.metadata(leg.platformId)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.cardSurface, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StoreChip(platformId = leg.platformId)
                        Text(
                            text = "${leg.lineItems.size} item${if (leg.lineItems.size == 1) "" else "s"} · ${PricingFormatter.formatInr(leg.netPayablePaise)}",
                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                            color = scheme.onSurface,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    OutlinedButton(
                        onClick = { onCheckoutLeg(leg) },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, scheme.primary),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(meta.displayName, style = MaterialTheme.typography.labelSmall, color = scheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun StoreQuoteCard(
    quote: CartQuote,
    isBest: Boolean,
    savingsVsWorstPaise: Long,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onCheckout: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    val isLiveBill = quote.quoteFreshness == QuoteFreshness.LIVE_CART_BILL
    val gapPaise = quote.amountToFreeDeliveryPaise ?: 0L
    val thresholdPaise = quote.freeDeliveryThresholdPaise ?: 19_900L

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.cardSurface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            width = if (isBest) 2.dp else 1.dp,
            color = if (isBest) scheme.primary else scheme.outlineVariant,
        ),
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
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StoreChip(platformId = quote.platformId)
                    StatusPill(
                        text = if (isLiveBill) "Live Bill" else "Estimated",
                        containerColor = if (isLiveBill) colors.savingsBg else colors.infoBg,
                        contentColor = if (isLiveBill) colors.savingsText else colors.infoText,
                        roundedPill = false,
                    )
                    quote.etaMinutes?.let { EtaPill(etaMinutes = it) }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = PricingFormatter.formatInr(quote.netPayablePaise),
                    style = MaterialTheme.typography.headlineMedium.tabularNums(),
                    color = if (isBest) colors.savingsText else scheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            if (isBest && savingsVsWorstPaise > 0L) {
                SavingsPill(
                    text = "Best total · Save ${PricingFormatter.formatInr(savingsVsWorstPaise)}",
                    icon = Icons.Rounded.Verified,
                )
            }

            if (gapPaise > 0L && thresholdPaise > 0L) {
                val progress = (quote.itemSubtotalPaise.toFloat() / thresholdPaise.toFloat()).coerceIn(0f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Add ${PricingFormatter.formatInr(gapPaise)} more for free delivery",
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        color = colors.amberText,
                    )
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = scheme.primary,
                        trackColor = scheme.surfaceContainerHighest,
                    )
                }
            }

            if (!isBest || !isExpanded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleExpand)
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isExpanded) "Hide fee breakdown" else "Show fee breakdown",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                    )
                    Icon(
                        imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FeeBreakdownTable(quote = quote)
                    if (isBest) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onToggleExpand),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Hide fee breakdown",
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                            )
                            Icon(
                                imageVector = Icons.Rounded.ExpandLess,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            Button(
                onClick = onCheckout,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isBest) scheme.primary else colors.runnerUpButtonBg,
                    contentColor = if (isBest) scheme.onPrimary else colors.runnerUpButtonContent,
                ),
            ) {
                Text("Proceed to Checkout", style = MaterialTheme.typography.labelLarge)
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
            .background(colors.nestedSurface, RoundedCornerShape(12.dp))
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
        HorizontalDivider(color = scheme.outlineVariant, modifier = Modifier.padding(vertical = 2.dp))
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
