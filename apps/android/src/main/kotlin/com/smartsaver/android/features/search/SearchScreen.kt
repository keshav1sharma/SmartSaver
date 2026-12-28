package com.smartsaver.android.features.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartsaver.android.R
import com.smartsaver.android.data.PricingFormatter
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.features.basket.BasketViewModel
import com.smartsaver.android.ui.components.EmptyStateCard
import com.smartsaver.android.ui.components.EtaPill
import com.smartsaver.android.ui.components.ProductThumbnail
import com.smartsaver.android.ui.components.QuantityStepper
import com.smartsaver.android.ui.components.SavingsPill
import com.smartsaver.android.ui.components.StatusPill
import com.smartsaver.android.ui.components.StoreChip
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.android.ui.theme.tabularNums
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
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background),
    ) {
        // Sticky Top Context Bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = scheme.surface,
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.smartsaver_logo),
                            contentDescription = "SmartSaver logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, scheme.outlineVariant, RoundedCornerShape(10.dp)),
                        )
                        Surface(
                            modifier = Modifier.clickable(onClick = onOpenPinPicker),
                            color = colors.chipSurface,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, scheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    tint = scheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "${selectedPin.label} · ${selectedPin.pincode}",
                                    style = MaterialTheme.typography.labelMedium.tabularNums(),
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // Live / Demo mode toggle pill
                    val isLive = !state.demoMode
                    Surface(
                        modifier = Modifier.clickable(onClick = viewModel::toggleDemoMode),
                        color = if (isLive) colors.savingsBg else colors.amberBg,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, scheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(
                                        color = if (isLive) {
                                            if (colors.isDark) scheme.primary else scheme.primaryContainer
                                        } else {
                                            colors.amberText
                                        },
                                        shape = CircleShape,
                                    ),
                            )
                            Text(
                                text = if (isLive) "Live Stores" else "Demo Data",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isLive) colors.savingsText else colors.amberText,
                                maxLines = 1,
                                softWrap = false,
                            )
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Search Input
            item {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::onQueryChanged,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            text = "Search milk, atta, oil...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                        )
                    },
                    trailingIcon = {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onQueryChanged("") }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear search",
                                    tint = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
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
                        focusedContainerColor = colors.cardSurface,
                        unfocusedContainerColor = colors.cardSurface,
                        focusedBorderColor = scheme.primary,
                        unfocusedBorderColor = scheme.outlineVariant,
                        cursorColor = scheme.primary,
                    ),
                )
            }

            // Quick Staple Chips
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.quickChips.forEach { chip ->
                        Surface(
                            modifier = Modifier.clickable {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                viewModel.selectQuickChip(chip)
                            },
                            color = colors.cardSurface,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, scheme.outlineVariant),
                        ) {
                            Text(
                                text = chip,
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }

            // Store Status Strip + Calm Rate-Limit Notice
            if (state.isLoading || state.completedStores.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StoreCatalog.activeM1Platforms.forEach { platformId ->
                                val isDone = platformId in state.completedStores
                                val isPending = platformId in state.pendingStores
                                val hasError = platformId in state.storeErrors
                                Surface(
                                    color = when {
                                        hasError -> colors.amberBg
                                        isDone -> colors.savingsBg
                                        else -> colors.cardSurface
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, scheme.outlineVariant),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = StoreCatalog.metadata(platformId).displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when {
                                                hasError -> colors.amberText
                                                isDone -> colors.savingsText
                                                else -> scheme.onSurfaceVariant
                                            },
                                        )
                                        when {
                                            isPending -> CircularProgressIndicator(
                                                modifier = Modifier.size(11.dp),
                                                strokeWidth = 1.5.dp,
                                                color = scheme.primary,
                                            )
                                            hasError -> Icon(
                                                imageVector = Icons.Rounded.Schedule,
                                                contentDescription = null,
                                                tint = colors.amberText,
                                                modifier = Modifier.size(13.dp),
                                            )
                                            isDone -> Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = colors.savingsText,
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
                                    containerColor = colors.infoBg,
                                    contentColor = colors.infoText,
                                )
                            }
                        }

                        if (!state.isLoading && state.storeErrors.isNotEmpty() && state.cards.isNotEmpty()) {
                            val okCount = StoreCatalog.activeM1Platforms.size - state.storeErrors.size
                            val summary = if (state.storeErrors.size == 1) {
                                val (platform, msg) = state.storeErrors.entries.first()
                                "${StoreCatalog.metadata(platform).displayName}: $msg — showing $okCount stores"
                            } else {
                                state.storeErrors.entries.joinToString(" · ") { (platform, msg) ->
                                    "${StoreCatalog.metadata(platform).displayName}: $msg"
                                }
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = colors.amberBg,
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Info,
                                            contentDescription = null,
                                            tint = colors.amberText,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Text(
                                            text = summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.amberText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Retry",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.amberText,
                                        textDecoration = TextDecoration.Underline,
                                        modifier = Modifier.clickable { viewModel.submitSearch() },
                                    )
                                }
                            }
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
                        color = colors.cardSurface,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, scheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier.padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = scheme.primary,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Comparing prices across stores...",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = scheme.onSurface,
                                )
                                Text(
                                    text = "Waiting for all stores to respond so common items appear grouped together.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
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
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    val bestOffer = card.offers.firstOrNull { it.offer.inStock }?.offer
    val worstOffer = card.offers.lastOrNull { it.offer.inStock }?.offer
    val spreadPaise = if (bestOffer != null && worstOffer != null) {
        (worstOffer.pricePaise - bestOffer.pricePaise).coerceAtLeast(0L)
    } else {
        0L
    }
    val imageUrl = card.offers.firstNotNullOfOrNull { it.offer.imageUrl?.takeIf(String::isNotBlank) }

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
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                ProductThumbnail(
                    imageUrl = imageUrl,
                    contentDescription = card.displayTitle,
                    size = 64.dp,
                    cornerRadius = 14.dp,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = card.displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        QuantityStepper(
                            quantity = quantity,
                            onIncrement = onIncrement,
                            onDecrement = onDecrement,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (card.packSummary.isNotBlank()) {
                            Text(
                                text = card.packSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.align(Alignment.CenterVertically),
                            )
                        }
                        if (bestOffer != null) {
                            PricingFormatter.formatUnitPrice(bestOffer.pricePaise, bestOffer.packText)?.let { unit ->
                                Text(
                                    text = unit,
                                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                                    color = scheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                            }
                        }
                        if (card.hasPackVariance) {
                            StatusPill(
                                text = "Pack variance",
                                containerColor = colors.amberBg,
                                contentColor = colors.amberText,
                                modifier = Modifier.align(Alignment.CenterVertically),
                            )
                        }
                    }

                    if (spreadPaise > 0L) {
                        SavingsPill(
                            text = "Save up to ${PricingFormatter.formatInr(spreadPaise)} across stores",
                            icon = Icons.Rounded.Savings,
                        )
                    }
                }
            }

            HorizontalDivider(color = scheme.outlineVariant)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                card.offers.forEachIndexed { index, unifiedOffer ->
                    val offer = unifiedOffer.offer
                    val isBest = index == 0 && offer.inStock
                    val eta = storeContexts[offer.platformId]?.etaMinutes
                        ?: StoreCatalog.metadata(offer.platformId).defaultEtaMinutes

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                color = if (isBest) colors.savingsBg else Color.Transparent,
                                shape = RoundedCornerShape(12.dp),
                            )
                            .padding(horizontal = 12.dp, vertical = if (isBest) 8.dp else 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                StoreChip(platformId = offer.platformId)
                                EtaPill(etaMinutes = eta, tintedBackground = false)
                            }
                            if (
                                offer.packText.isNotBlank() &&
                                !offer.packText.equals(card.packSummary, ignoreCase = true) &&
                                !PricingFormatter.areEquivalentPacks(offer.packText, card.packSummary)
                            ) {
                                Text(
                                    text = offer.packText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.amberText,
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
                                if (isBest && card.offers.count { it.offer.inStock } > 1) {
                                    Text(
                                        text = "Lowest",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.savingsText,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                if (offer.mrpPaise > offer.pricePaise) {
                                    Text(
                                        text = PricingFormatter.formatInr(offer.mrpPaise),
                                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                                        color = scheme.onSurfaceVariant,
                                        textDecoration = TextDecoration.LineThrough,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                Text(
                                    text = PricingFormatter.formatInr(offer.pricePaise),
                                    style = MaterialTheme.typography.titleMedium.tabularNums(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isBest) colors.savingsText else scheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        } else {
                            StatusPill(
                                text = "Out of stock",
                                containerColor = scheme.errorContainer,
                                contentColor = scheme.onErrorContainer,
                            )
                        }
                    }
                }
            }
        }
    }
}
