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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ShoppingBasket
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartsaver.android.data.PricingFormatter
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.ui.components.EmptyStateCard
import com.smartsaver.android.ui.components.EtaPill
import com.smartsaver.android.ui.components.QuantityStepper
import com.smartsaver.android.ui.components.SavingsPill
import com.smartsaver.android.ui.components.StatusPill
import com.smartsaver.android.ui.components.StoreChip
import com.smartsaver.android.ui.theme.SmartSaverColors
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.CartQuote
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

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SmartSaverColors.CanvasWarm),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Basket Comparison", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "${state.totalItemCount} item${if (state.totalItemCount == 1) "" else "s"} across 4 stores",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (state.items.isNotEmpty()) {
                    OutlinedButton(
                        onClick = viewModel::clearBasket,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("Clear", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        state.statusBanner?.let { banner ->
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = SmartSaverColors.SavingsBg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SmartSaverColors.EmeraldContainer),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = SmartSaverColors.SavingsGreen,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(banner, style = MaterialTheme.typography.bodySmall, color = SmartSaverColors.EmeraldDark)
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
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = SmartSaverColors.SurfaceWhite,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, SmartSaverColors.BorderLight),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Items in basket", style = MaterialTheme.typography.titleMedium)
                        state.items.forEachIndexed { idx, item ->
                            if (idx > 0) HorizontalDivider(color = SmartSaverColors.BorderLight)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        "${item.packText} · ${PricingFormatter.formatInr(item.unitPricePaise)} each",
                                        style = MaterialTheme.typography.bodySmall,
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

            if (state.rankedQuotes.isNotEmpty()) {
                item {
                    Text("Store totals (ranked lowest first)", style = MaterialTheme.typography.titleMedium)
                }

                val highestPayable = state.rankedQuotes.maxOfOrNull { it.netPayablePaise } ?: 0L
                items(state.rankedQuotes, key = { it.platformId.wireName }) { quote ->
                    val isBest = quote.platformId == state.bestQuote?.platformId
                    val savingsVsWorst = (highestPayable - quote.netPayablePaise).coerceAtLeast(0L)
                    StoreQuoteCard(
                        quote = quote,
                        isBest = isBest,
                        savingsVsWorstPaise = if (isBest) savingsVsWorst else 0L,
                        isExpanded = state.expandedQuoteStore == quote.platformId,
                        onToggleExpand = { viewModel.toggleQuoteExpanded(quote.platformId) },
                        onCheckout = { viewModel.openCheckoutSheet(quote) },
                    )
                }
            }

            item {
                OutlinedButton(
                    onClick = viewModel::markOrderedAndClear,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Mark Ordered / Clear Basket")
                }
            }
        }
    }

    state.checkoutQuote?.let { quote ->
        val meta = StoreCatalog.metadata(quote.platformId)
        ModalBottomSheet(onDismissRequest = viewModel::dismissCheckoutSheet) {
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
                    Text("Checkout with ${meta.displayName}", style = MaterialTheme.typography.titleLarge)
                    Text(
                        PricingFormatter.formatInr(quote.netPayablePaise),
                        style = MaterialTheme.typography.titleLarge,
                        color = SmartSaverColors.EmeraldPrimary,
                    )
                }
                Text(
                    quote.checkout.appHandoffNote ?: "Cart handoff ready for ${meta.displayName}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SmartSaverColors.SlateMuted,
                )
                FeeBreakdownTable(quote = quote)
                Button(
                    onClick = {
                        viewModel.dismissCheckoutSheet()
                        onLaunchWebViewCheckout(quote)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = SmartSaverColors.EmeraldPrimary),
                ) {
                    Text("Open In-App Checkout")
                }
                if (quote.checkout.appHandoffSupport != AppHandoffSupport.UNSUPPORTED) {
                    OutlinedButton(
                        onClick = {
                            viewModel.dismissCheckoutSheet()
                            onLaunchNativeCheckout(quote)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Open Native App (${meta.displayName})")
                    }
                }
                OutlinedButton(
                    onClick = {
                        viewModel.dismissCheckoutSheet()
                        viewModel.markOrderedAndClear()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("Confirm & Mark Ordered")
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
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SmartSaverColors.SavingsBg,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.5.dp, SmartSaverColors.EmeraldPrimary),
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
                Column {
                    Text(
                        text = "Split across 2 stores",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = SmartSaverColors.EmeraldDark,
                    )
                    Text(
                        text = "Combined total ${PricingFormatter.formatInr(plan.combinedPayablePaise)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SmartSaverColors.SlateMuted,
                    )
                }
                SavingsPill(text = "Save ${PricingFormatter.formatInr(plan.savingsVsBestSinglePaise)}")
            }

            plan.legs.forEach { leg ->
                val meta = StoreCatalog.metadata(leg.platformId)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SmartSaverColors.SurfaceWhite, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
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
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    OutlinedButton(
                        onClick = { onCheckoutLeg(leg) },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(meta.displayName, style = MaterialTheme.typography.labelSmall)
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
    val isLiveBill = quote.quoteFreshness == QuoteFreshness.LIVE_CART_BILL
    val gapPaise = quote.amountToFreeDeliveryPaise ?: 0L
    val thresholdPaise = quote.freeDeliveryThresholdPaise ?: 19_900L

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SmartSaverColors.SurfaceWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (isBest) 1.5.dp else 1.dp,
            color = if (isBest) SmartSaverColors.EmeraldPrimary else SmartSaverColors.BorderLight,
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StoreChip(platformId = quote.platformId)
                    StatusPill(
                        text = if (isLiveBill) "Live Bill" else "Estimated",
                        containerColor = if (isLiveBill) SmartSaverColors.SavingsBg else Color(0xFFE0F2FE),
                        contentColor = if (isLiveBill) SmartSaverColors.SavingsGreen else Color(0xFF0369A1),
                    )
                    quote.etaMinutes?.let { EtaPill(etaMinutes = it) }
                }
                Text(
                    text = PricingFormatter.formatInr(quote.netPayablePaise),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (isBest) SmartSaverColors.SavingsGreen else SmartSaverColors.SlateInk,
                )
            }

            if (isBest && savingsVsWorstPaise > 0L) {
                SavingsPill(text = "Best total · Save ${PricingFormatter.formatInr(savingsVsWorstPaise)}")
            }

            if (gapPaise > 0L && thresholdPaise > 0L) {
                val progress = (quote.itemSubtotalPaise.toFloat() / thresholdPaise.toFloat()).coerceIn(0f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Add ${PricingFormatter.formatInr(gapPaise)} more for free delivery",
                        style = MaterialTheme.typography.labelSmall,
                        color = SmartSaverColors.AmberText,
                    )
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = SmartSaverColors.EmeraldPrimary,
                        trackColor = Color(0xFFE2E8F0),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (isExpanded) "Hide fee breakdown" else "Show fee breakdown",
                    style = MaterialTheme.typography.labelMedium,
                    color = SmartSaverColors.SlateMuted,
                )
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = SmartSaverColors.SlateMuted,
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                FeeBreakdownTable(quote = quote)
            }

            Button(
                onClick = onCheckout,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isBest) SmartSaverColors.EmeraldPrimary else SmartSaverColors.SlateInk,
                ),
            ) {
                Text("Proceed to Checkout")
            }
        }
    }
}

@Composable
private fun FeeBreakdownTable(quote: CartQuote) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFFF8FAFC), RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FeeRow("Items subtotal", quote.itemSubtotalPaise)
        FeeRow("Delivery fee", quote.fees.deliveryPaise)
        FeeRow("Handling fee", quote.fees.handlingPaise)
        if (quote.fees.smallCartPaise > 0L) {
            FeeRow("Small cart fee", quote.fees.smallCartPaise)
        }
        if (quote.walletCreditAppliedPaise > 0L) {
            FeeRow("Wallet credit", -quote.walletCreditAppliedPaise)
        }
        HorizontalDivider(color = SmartSaverColors.BorderLight, modifier = Modifier.padding(vertical = 4.dp))
        FeeRow("Net payable", quote.netPayablePaise, bold = true)
    }
}

@Composable
private fun FeeRow(label: String, amountPaise: Long, bold: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall,
            color = if (bold) SmartSaverColors.SlateInk else SmartSaverColors.SlateMuted,
        )
        Text(
            text = if (amountPaise == 0L && !bold) "FREE" else PricingFormatter.formatInr(amountPaise),
            style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall,
            color = when {
                amountPaise < 0L -> SmartSaverColors.SavingsGreen
                amountPaise == 0L && !bold -> SmartSaverColors.SavingsGreen
                else -> SmartSaverColors.SlateInk
            },
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
        )
    }
}
