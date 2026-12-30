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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.smartsaver.android.ui.components.LivePulseDot
import com.smartsaver.android.ui.components.ProductThumbnail
import com.smartsaver.android.ui.components.QuantityStepper
import com.smartsaver.android.ui.components.SavingsPill
import com.smartsaver.android.ui.components.SkeletonShimmerCard
import com.smartsaver.android.ui.components.StatusPill
import com.smartsaver.android.ui.components.StoreBadgeMode
import com.smartsaver.android.ui.components.StoreChip
import com.smartsaver.android.ui.components.StoreIdentityChip
import com.smartsaver.android.ui.components.StoreLogo
import com.smartsaver.android.ui.components.bouncyClickable
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.android.ui.theme.tabularNums
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.domain.MatchFreshness
import com.smartsaver.core.domain.UnifiedProductCard
import com.smartsaver.core.model.PlatformId

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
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
    var showFiltersSheet by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    val availableProviders = remember(state.rawCards) {
        (StoreCatalog.activeM1Platforms + state.rawCards.flatMap { card ->
            card.offers.map { it.offer.platformId }
        }).distinct()
    }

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
                        modifier = Modifier.bouncyClickable(onClick = viewModel::toggleDemoMode),
                        color = if (isLive) colors.savingsBg else colors.amberBg,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, colors.subtleBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            LivePulseDot(
                                color = if (isLive) {
                                    if (colors.isDark) scheme.primary else scheme.primaryContainer
                                } else {
                                    colors.amberText
                                },
                                size = 6.dp,
                                animate = isLive,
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
                HorizontalDivider(color = colors.subtleBorder)
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(scheme.background),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 14.dp,
                bottom = if (basketState.totalItemCount > 0) 160.dp else 100.dp,
            ),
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
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        StoreLogo(platformId = platformId, size = 15.dp)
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
                            if (!state.isLoading && state.rawCards.isNotEmpty()) {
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

                        if (!state.isLoading && state.storeErrors.isNotEmpty() && state.rawCards.isNotEmpty()) {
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

            // Filter & Sort Bar
            if (!state.isLoading && (state.rawCards.isNotEmpty() || !state.filters.isDefault)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Filters Sheet Button
                            val hasFilters = state.filters.hasFilters
                            Surface(
                                modifier = Modifier.clickable { showFiltersSheet = true },
                                color = if (hasFilters) colors.savingsBg else colors.cardSurface,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (hasFilters) scheme.primary else scheme.outlineVariant,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = null,
                                        tint = if (hasFilters) scheme.primary else scheme.onSurface,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "Filters",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (hasFilters) colors.savingsText else scheme.onSurface,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    if (state.filters.activeFilterCount > 0) {
                                        Surface(
                                            color = scheme.primary,
                                            shape = CircleShape,
                                        ) {
                                            Text(
                                                text = state.filters.activeFilterCount.toString(),
                                                style = MaterialTheme.typography.labelSmall.tabularNums(),
                                                color = scheme.onPrimary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            // Sort Dropdown Pill
                            Box {
                                val isSorted = state.filters.sortOption != SearchSortOption.RELEVANCE
                                Surface(
                                    modifier = Modifier.clickable { showSortMenu = true },
                                    color = if (isSorted) colors.savingsBg else colors.cardSurface,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = if (isSorted) scheme.primary else scheme.outlineVariant,
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Sort,
                                            contentDescription = null,
                                            tint = if (isSorted) scheme.primary else scheme.onSurface,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = state.filters.sortOption.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (isSorted) colors.savingsText else scheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            tint = if (isSorted) scheme.primary else scheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                    containerColor = colors.cardSurface,
                                ) {
                                    SearchSortOption.entries.forEach { option ->
                                        val selected = state.filters.sortOption == option
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = option.label,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = if (selected) scheme.primary else scheme.onSurface,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                )
                                            },
                                            trailingIcon = if (selected) {
                                                {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = null,
                                                        tint = scheme.primary,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                            } else {
                                                null
                                            },
                                            onClick = {
                                                viewModel.setSortOption(option)
                                                showSortMenu = false
                                            },
                                        )
                                    }
                                }
                            }

                            // Quick Provider Chips with provider logo
                            availableProviders.forEach { platformId ->
                                val selected = platformId in state.filters.selectedProviders
                                Surface(
                                    modifier = Modifier.bouncyClickable { viewModel.toggleProviderFilter(platformId) },
                                    color = if (selected) colors.savingsBg else colors.cardSurface,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = if (selected) scheme.primary else colors.subtleBorder,
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 6.dp, end = 11.dp, top = 5.dp, bottom = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        StoreLogo(platformId = platformId, size = 18.dp)
                                        Text(
                                            text = StoreCatalog.metadata(platformId).displayName,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) colors.savingsText else scheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }

                            // Active Price Bracket Pills
                            state.filters.selectedPriceBrackets.forEach { bracket ->
                                Surface(
                                    modifier = Modifier.clickable { viewModel.togglePriceBracket(bracket) },
                                    color = colors.savingsBg,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, scheme.primary),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = bracket.label,
                                            style = MaterialTheme.typography.labelMedium.tabularNums(),
                                            color = colors.savingsText,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove ${bracket.label}",
                                            tint = colors.savingsText,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }

                            if (!state.filters.isDefault) {
                                Text(
                                    text = "Reset",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.primary,
                                    modifier = Modifier
                                        .clickable(onClick = viewModel::resetFilters)
                                        .padding(horizontal = 6.dp, vertical = 7.dp),
                                )
                            }
                        }

                        if (state.rawCards.isNotEmpty()) {
                            val countText = if (state.cards.size == state.rawCards.size) {
                                "${state.cards.size} item${if (state.cards.size == 1) "" else "s"}"
                            } else {
                                "${state.cards.size} of ${state.rawCards.size} items"
                            }
                            Text(
                                text = countText,
                                style = MaterialTheme.typography.bodySmall.tabularNums(),
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 2.dp),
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
                items(3) {
                    SkeletonShimmerCard()
                }
            } else if (!state.isLoading && state.rawCards.isEmpty()) {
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
            } else if (!state.isLoading && state.cards.isEmpty()) {
                item {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        EmptyStateCard(
                            icon = Icons.Rounded.Tune,
                            title = "No items match your filters",
                            subtitle = "Try clearing a provider or price bracket filter to see all ${state.rawCards.size} results.",
                        )
                        OutlinedButton(
                            onClick = viewModel::resetFilters,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, scheme.primary),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = colors.chipSurface,
                                contentColor = scheme.primary,
                            ),
                        ) {
                            Text("Reset filters", style = MaterialTheme.typography.labelLarge)
                        }
                    }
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
                        onInspect = { platformId -> basketViewModel.openCardDetail(card, initialPlatformId = platformId) },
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

    if (showFiltersSheet) {
        SearchFiltersBottomSheet(
            initialFilters = state.filters,
            rawCards = state.rawCards,
            availableProviders = availableProviders,
            onDismiss = { showFiltersSheet = false },
            onApply = { nextFilters ->
                viewModel.applyFilters(nextFilters)
                showFiltersSheet = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SearchFiltersBottomSheet(
    initialFilters: SearchFilterState,
    rawCards: List<UnifiedProductCard>,
    availableProviders: List<PlatformId>,
    onDismiss: () -> Unit,
    onApply: (SearchFilterState) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    var draft by remember(initialFilters) { mutableStateOf(initialFilters) }
    val previewCount = remember(rawCards, draft) {
        applySearchFiltersAndSort(rawCards, draft).size
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.cardSurface,
        contentColor = scheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Filters & Sort",
                    style = MaterialTheme.typography.titleLarge,
                    color = scheme.onSurface,
                )
                TextButton(
                    onClick = { draft = SearchFilterState() },
                    enabled = !draft.isDefault,
                ) {
                    Text(
                        text = "Reset",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            // Sort by
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Sort by",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SearchSortOption.entries.forEach { option ->
                        FilterOptionChip(
                            label = option.label,
                            selected = draft.sortOption == option,
                            onClick = { draft = draft.copy(sortOption = option) },
                        )
                    }
                }
            }

            HorizontalDivider(color = scheme.outlineVariant)

            // Providers
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Providers",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    availableProviders.forEach { platformId ->
                        val selected = platformId in draft.selectedProviders
                        FilterOptionChip(
                            label = StoreCatalog.metadata(platformId).displayName,
                            selected = selected,
                            onClick = {
                                val next = if (selected) {
                                    draft.selectedProviders - platformId
                                } else {
                                    draft.selectedProviders + platformId
                                }
                                draft = draft.copy(selectedProviders = next)
                            },
                        )
                    }
                }
            }

            HorizontalDivider(color = scheme.outlineVariant)

            // Price brackets
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Price bracket",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PriceBracket.entries.forEach { bracket ->
                        val selected = bracket in draft.selectedPriceBrackets
                        FilterOptionChip(
                            label = bracket.label,
                            selected = selected,
                            onClick = {
                                val next = if (selected) {
                                    draft.selectedPriceBrackets - bracket
                                } else {
                                    draft.selectedPriceBrackets + bracket
                                }
                                draft = draft.copy(selectedPriceBrackets = next)
                            },
                        )
                    }
                }
            }

            Button(
                onClick = { onApply(draft) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 13.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = scheme.primary,
                    contentColor = scheme.onPrimary,
                ),
            ) {
                val label = if (rawCards.isEmpty()) {
                    "Apply"
                } else {
                    "Show $previewCount result${if (previewCount == 1) "" else "s"}"
                }
                Text(text = label, style = MaterialTheme.typography.labelLarge.tabularNums())
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun FilterOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        color = if (selected) colors.savingsBg else colors.chipSurface,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) scheme.primary else scheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.tabularNums(),
                color = if (selected) colors.savingsText else scheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnifiedProductCardItem(
    card: UnifiedProductCard,
    quantity: Int,
    storeContexts: Map<PlatformId, StoreContext>,
    onInspect: (PlatformId?) -> Unit,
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
    val allSamePrice = inStockOffers.size > 1 && spreadPaise == 0L
    val offerBadges = resolveCardOfferBadges(displayOffers, storeContexts)
    val imageUrl = displayOffers.firstNotNullOfOrNull { it.offer.imageUrl?.takeIf(String::isNotBlank) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable { onInspect(null) },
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
                    } else if (allSamePrice) {
                        StatusPill(
                            text = "Same price",
                            containerColor = colors.infoBg,
                            contentColor = colors.infoText,
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.subtleBorder)

            // 2-column compact store comparison matrix with adaptive logo-first provider badges
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                displayOffers.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { unifiedOffer ->
                            val offer = unifiedOffer.offer
                            val badge = offerBadges[offer.platformId]
                            val isHighlighted = badge != null || (inStockOffers.size == 1 && offer.inStock)
                            val eta = resolveOfferEtaMinutes(offer.platformId, storeContexts)
                            val hasPackDiff = offer.packText.isNotBlank() &&
                                !offer.packText.equals(card.packSummary, ignoreCase = true) &&
                                !PricingFormatter.areEquivalentPacks(offer.packText, card.packSummary)

                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onInspect(offer.platformId) },
                                color = if (isHighlighted) colors.savingsBg else colors.nestedSurface,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    width = if (isHighlighted) 1.3.dp else 1.dp,
                                    color = if (isHighlighted) scheme.primary else colors.subtleBorder,
                                ),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        // Adaptive: shows logo + name when room permits, or crisp logo directly when tight
                                        StoreIdentityChip(
                                            platformId = offer.platformId,
                                            mode = StoreBadgeMode.ADAPTIVE,
                                            logoSize = 19.dp,
                                            showContainer = false,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "${eta}m",
                                            style = MaterialTheme.typography.labelSmall.tabularNums(),
                                            color = scheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        if (offer.inStock) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Text(
                                                    text = PricingFormatter.formatInr(offer.pricePaise),
                                                    style = MaterialTheme.typography.titleMedium.tabularNums(),
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isHighlighted) colors.savingsText else scheme.onSurface,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                                if (offer.mrpPaise > offer.pricePaise) {
                                                    Text(
                                                        text = PricingFormatter.formatInr(offer.mrpPaise),
                                                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                                                        color = scheme.onSurfaceVariant,
                                                        textDecoration = TextDecoration.LineThrough,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                }
                                            }
                                            if (badge != null) {
                                                Surface(
                                                    color = scheme.primary,
                                                    shape = RoundedCornerShape(999.dp),
                                                ) {
                                                    Text(
                                                        text = badge.label,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = scheme.onPrimary,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                    )
                                                }
                                            }
                                        } else {
                                            Text(
                                                text = "Out of stock",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = scheme.error,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                            )
                                        }
                                    }

                                    if (hasPackDiff) {
                                        Text(
                                            text = offer.packText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.amberText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}
