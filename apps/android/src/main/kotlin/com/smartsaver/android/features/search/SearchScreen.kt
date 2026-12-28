package com.smartsaver.android.features.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartsaver.android.data.PricingFormatter
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.features.basket.BasketViewModel
import com.smartsaver.android.ui.components.EmptyStateCard
import com.smartsaver.android.ui.components.EtaPill
import com.smartsaver.android.ui.components.QuantityStepper
import com.smartsaver.android.ui.components.SavingsPill
import com.smartsaver.android.ui.components.StatusPill
import com.smartsaver.android.ui.components.StoreChip
import com.smartsaver.android.ui.theme.SmartSaverColors
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.domain.MatchFreshness
import com.smartsaver.core.domain.UnifiedProductCard
import com.smartsaver.core.model.PlatformId

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    basketViewModel: BasketViewModel,
    selectedPin: DeliveryPin,
    storeContexts: Map<PlatformId, StoreContext>,
    onOpenPinPicker: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val basketState by basketViewModel.uiState.collectAsState()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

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
                Surface(
                    modifier = Modifier.clickable(onClick = onOpenPinPicker),
                    color = SmartSaverColors.SurfaceWhite,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, SmartSaverColors.BorderLight),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = SmartSaverColors.EmeraldPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "${selectedPin.label} · ${selectedPin.pincode}",
                            style = MaterialTheme.typography.labelMedium,
                            color = SmartSaverColors.SlateInk,
                        )
                    }
                }

                FilterChip(
                    selected = !state.demoMode,
                    onClick = viewModel::toggleDemoMode,
                    label = {
                        Text(
                            text = if (state.demoMode) "Demo Data" else "Live Stores",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = SmartSaverColors.AmberBg,
                        labelColor = SmartSaverColors.AmberText,
                        selectedContainerColor = SmartSaverColors.EmeraldContainer,
                        selectedLabelColor = SmartSaverColors.EmeraldDark,
                    ),
                    border = null,
                )
            }
        }

        item {
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::onQueryChanged,
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        text = "Search milk, atta, oil...",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onQueryChanged("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        viewModel.submitSearch()
                    },
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = SmartSaverColors.SurfaceWhite,
                    unfocusedContainerColor = SmartSaverColors.SurfaceWhite,
                    focusedBorderColor = SmartSaverColors.EmeraldPrimary,
                    unfocusedBorderColor = SmartSaverColors.BorderLight,
                ),
            )
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.quickChips.forEach { chip ->
                    SuggestionChip(
                        onClick = {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            viewModel.selectQuickChip(chip)
                        },
                        label = {
                            Text(chip, style = MaterialTheme.typography.labelMedium)
                        },
                        shape = RoundedCornerShape(999.dp),
                    )
                }
            }
        }

        if (state.isLoading || state.completedStores.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StoreCatalog.activeM1Platforms.forEach { platformId ->
                            val isDone = platformId in state.completedStores
                            val isPending = platformId in state.pendingStores
                            val hasError = platformId in state.storeErrors
                            Surface(
                                color = when {
                                    hasError -> SmartSaverColors.AmberBg
                                    isDone -> SmartSaverColors.SavingsBg
                                    else -> SmartSaverColors.SurfaceWhite
                                },
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, SmartSaverColors.BorderLight),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = StoreCatalog.metadata(platformId).displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when {
                                            hasError -> SmartSaverColors.AmberText
                                            isDone -> SmartSaverColors.SavingsGreen
                                            else -> SmartSaverColors.SlateMuted
                                        },
                                    )
                                    if (isPending) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(11.dp),
                                            strokeWidth = 1.5.dp,
                                            color = SmartSaverColors.EmeraldPrimary,
                                        )
                                    } else if (isDone && !hasError) {
                                        Icon(
                                            Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = SmartSaverColors.SavingsGreen,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                            }
                        }
                        if (!state.isLoading && state.cards.isNotEmpty()) {
                            val freshnessLabel = when (state.matchFreshness) {
                                MatchFreshness.CANONICAL -> "Matched"
                                MatchFreshness.PROVISIONAL -> "Provisional"
                                MatchFreshness.UNMERGED_LOCAL -> "Unmerged"
                            }
                            StatusPill(
                                text = freshnessLabel,
                                containerColor = Color(0xFFE0F2FE),
                                contentColor = Color(0xFF0369A1),
                            )
                        }
                    }
                    if (!state.isLoading && state.storeErrors.isNotEmpty() && state.cards.isNotEmpty()) {
                        val summary = state.storeErrors.entries.joinToString(" · ") { (platform, msg) ->
                            "${StoreCatalog.metadata(platform).displayName}: $msg"
                        }
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.labelSmall,
                            color = SmartSaverColors.AmberText,
                        )
                    }
                }
            }
        }

        if (!state.hasSearched) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.Search,
                    title = "Compare groceries in real time",
                    subtitle = "Tap a staple chip above or search across Blinkit, Zepto, Instamart, and BB Now.",
                )
            }
        } else if (state.isLoading && state.cards.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = SmartSaverColors.SurfaceWhite,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, SmartSaverColors.BorderLight),
                ) {
                    Row(
                        modifier = Modifier.padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = SmartSaverColors.EmeraldPrimary,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Comparing prices across stores...",
                                style = MaterialTheme.typography.titleSmall,
                                color = SmartSaverColors.SlateInk,
                            )
                            Text(
                                text = "Waiting for all stores to respond so common items appear grouped together.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SmartSaverColors.SlateMuted,
                            )
                        }
                    }
                }
            }
        } else if (!state.isLoading && state.cards.isEmpty()) {
            item {
                val errorDetails = state.storeErrors.entries
                    .joinToString("\n") { (platform, msg) ->
                        "${StoreCatalog.metadata(platform).displayName}: $msg"
                    }
                EmptyStateCard(
                    icon = Icons.Rounded.Search,
                    title = "No matching items",
                    subtitle = if (errorDetails.isNotBlank()) {
                        errorDetails
                    } else {
                        "Try searching for \"Amul\", \"Atta\", \"Oil\", or \"Eggs\"."
                    },
                )
            }
        } else {
            itemsIndexed(
                items = state.cards,
                key = { index, card ->
                    val cardId = state.cardIds.getOrNull(index) ?: card.canonicalSkuId ?: card.displayTitle
                    "$cardId:$index"
                },
            ) { _, card ->
                val itemKey = basketViewModel.itemKey(card)
                val qty = basketState.items.firstOrNull { it.catalogId == itemKey }?.quantity ?: 0
                UnifiedProductCardItem(
                    card = card,
                    quantity = qty,
                    storeContexts = storeContexts,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnifiedProductCardItem(
    card: UnifiedProductCard,
    quantity: Int,
    storeContexts: Map<PlatformId, StoreContext>,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit,
) {
    val bestOffer = card.offers.firstOrNull { it.offer.inStock }?.offer
    val worstOffer = card.offers.lastOrNull { it.offer.inStock }?.offer
    val spreadPaise = if (bestOffer != null && worstOffer != null) {
        (worstOffer.pricePaise - bestOffer.pricePaise).coerceAtLeast(0L)
    } else {
        0L
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SmartSaverColors.SurfaceWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, SmartSaverColors.BorderLight),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(card.displayTitle, style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(3.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (card.packSummary.isNotBlank()) {
                            Text(
                                text = card.packSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = SmartSaverColors.SlateMuted,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.align(Alignment.CenterVertically),
                            )
                        }
                        if (bestOffer != null) {
                            PricingFormatter.formatUnitPrice(bestOffer.pricePaise, bestOffer.packText)?.let { unit ->
                                Text(
                                    text = unit,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SmartSaverColors.EmeraldDark,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                            }
                        }
                        if (card.hasPackVariance) {
                            StatusPill(
                                text = "Pack variance",
                                containerColor = SmartSaverColors.AmberBg,
                                contentColor = SmartSaverColors.AmberText,
                                modifier = Modifier.align(Alignment.CenterVertically),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                QuantityStepper(
                    quantity = quantity,
                    onIncrement = onIncrement,
                    onDecrement = onDecrement,
                )
            }

            if (spreadPaise > 0L) {
                Spacer(modifier = Modifier.height(8.dp))
                SavingsPill(text = "Save up to ${PricingFormatter.formatInr(spreadPaise)} across stores")
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = SmartSaverColors.BorderLight)
            Spacer(modifier = Modifier.height(8.dp))

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                card.offers.forEachIndexed { index, unifiedOffer ->
                    val offer = unifiedOffer.offer
                    val isBest = index == 0 && offer.inStock
                    val eta = storeContexts[offer.platformId]?.etaMinutes
                        ?: StoreCatalog.metadata(offer.platformId).defaultEtaMinutes

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (isBest) SmartSaverColors.SavingsBg else Color.Transparent,
                                RoundedCornerShape(8.dp),
                            )
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                StoreChip(platformId = offer.platformId)
                                EtaPill(etaMinutes = eta)
                            }
                            if (
                                offer.packText.isNotBlank() &&
                                !offer.packText.equals(card.packSummary, ignoreCase = true) &&
                                !PricingFormatter.areEquivalentPacks(offer.packText, card.packSummary)
                            ) {
                                Text(
                                    text = offer.packText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SmartSaverColors.AmberText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        if (offer.inStock) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (offer.mrpPaise > offer.pricePaise) {
                                    Text(
                                        text = PricingFormatter.formatInr(offer.mrpPaise),
                                        style = MaterialTheme.typography.bodySmall,
                                        textDecoration = TextDecoration.LineThrough,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                Text(
                                    text = PricingFormatter.formatInr(offer.pricePaise),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isBest) SmartSaverColors.SavingsGreen else SmartSaverColors.SlateInk,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        } else {
                            StatusPill(
                                text = "Out of stock",
                                containerColor = SmartSaverColors.DangerBg,
                                contentColor = SmartSaverColors.DangerRed,
                            )
                        }
                    }
                }
            }
        }
    }
}
