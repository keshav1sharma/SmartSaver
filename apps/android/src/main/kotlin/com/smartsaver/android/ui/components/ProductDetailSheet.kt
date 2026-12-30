package com.smartsaver.android.ui.components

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AssignmentReturn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.smartsaver.android.data.PricingFormatter
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.features.search.resolveCardOfferBadges
import com.smartsaver.android.features.search.resolveOfferEtaMinutes
import com.smartsaver.android.features.search.sortCardOffers
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.android.ui.theme.tabularNums
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.connectors.StoreOffer
import com.smartsaver.core.connectors.StoreProductDetails
import com.smartsaver.core.domain.BasketItemSpec
import com.smartsaver.core.domain.UnifiedProductCard
import com.smartsaver.core.domain.UnifiedProductOffer
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.MatchType
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderCartHandle
import kotlinx.coroutines.launch

/**
 * Unified, provider-selectable product detail bottom sheet used across Home, Categories,
 * Search/Compare, and Basket screens.
 *
 * Selecting any store under **Compare Across Stores** updates all store-specific fields
 * (images, title, pack size, pricing, returns policy, description, and product highlights).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductDetailSheet(
    baseTitle: String,
    basePackText: String,
    quantity: Int,
    mergedOffers: List<UnifiedProductOffer>,
    selectedPlatformId: PlatformId?,
    fetchedDetails: StoreProductDetails?,
    isLoadingDetails: Boolean,
    storeContexts: Map<PlatformId, StoreContext>,
    onSelectPlatform: (PlatformId) -> Unit,
    onDismiss: () -> Unit,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit,
    sourcePlatformId: PlatformId? = null,
    fallbackUnitPricePaise: Long = 0L,
    fallbackMrpPaise: Long = 0L,
    fallbackBrand: String? = null,
    fallbackImageUrls: List<String> = emptyList(),
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    val scope = rememberCoroutineScope()

    val sortedOffers = remember(mergedOffers, storeContexts) {
        sortCardOffers(mergedOffers, storeContexts)
    }
    val inStockOffers = sortedOffers.filter { it.offer.inStock }
    val bestOffer = inStockOffers.firstOrNull()?.offer
    val worstOffer = inStockOffers.lastOrNull()?.offer
    val spreadPaise = if (bestOffer != null && worstOffer != null) {
        (worstOffer.pricePaise - bestOffer.pricePaise).coerceAtLeast(0L)
    } else {
        0L
    }
    val offerBadges = resolveCardOfferBadges(sortedOffers, storeContexts)

    val activePlatform = selectedPlatformId?.takeIf { id -> sortedOffers.any { it.offer.platformId == id } }
        ?: bestOffer?.platformId
        ?: sourcePlatformId
        ?: sortedOffers.firstOrNull()?.offer?.platformId
    val selectedOffer = activePlatform?.let { platform ->
        sortedOffers.firstOrNull { it.offer.platformId == platform }?.offer
    }
    val activeStoreName = activePlatform?.let { StoreCatalog.metadata(it).displayName } ?: "Store"
    val sourceDisplayName = sourcePlatformId?.let { StoreCatalog.metadata(it).displayName }

    val galleryImages = remember(selectedOffer, fetchedDetails, fallbackImageUrls) {
        val selectedList = buildList {
            fetchedDetails?.imageUrls.orEmpty().forEach { url ->
                if (url.isNotBlank()) add(url.trim())
            }
            selectedOffer?.imageUrls.orEmpty().forEach { url ->
                if (url.isNotBlank()) add(url.trim())
            }
            selectedOffer?.imageUrl?.takeIf(String::isNotBlank)?.let { add(it.trim()) }
        }.distinct()
        if (selectedList.isNotEmpty()) {
            selectedList
        } else {
            // Fallback to another store's photo only when the selected provider has none.
            fallbackImageUrls.mapNotNull { it.takeIf(String::isNotBlank)?.trim() }.distinct()
        }
    }
    val displayTitle = selectedOffer?.title?.takeIf(String::isNotBlank) ?: baseTitle
    val displayPackText = selectedOffer?.packText?.takeIf(String::isNotBlank) ?: basePackText
    val brand = selectedOffer?.brand?.trim()?.takeIf(String::isNotEmpty)
        ?: fallbackBrand?.trim()?.takeIf(String::isNotEmpty)
    val fullDescription = remember(selectedOffer, fetchedDetails) {
        fetchedDetails?.description?.takeIf(String::isNotBlank)
            ?: selectedOffer?.description?.trim()?.takeIf(String::isNotEmpty)
    }
    val returnPolicy = remember(selectedOffer, fetchedDetails) {
        fetchedDetails?.returnPolicy?.takeIf(String::isNotBlank)
            ?: selectedOffer?.returnPolicy?.trim()?.takeIf(String::isNotEmpty)
    }
    val extraHighlights = remember(selectedOffer, fetchedDetails) {
        buildMap<String, String> {
            selectedOffer?.highlights.orEmpty().forEach { (k, v) ->
                val key = k.trim()
                val value = v.trim()
                if (key.isNotEmpty() && value.isNotEmpty() && !key.equals("brand", ignoreCase = true)) {
                    putIfAbsent(key, value)
                }
            }
            fetchedDetails?.highlights.orEmpty().forEach { (k, v) ->
                val key = k.trim()
                val value = v.trim()
                if (key.isNotEmpty() && value.isNotEmpty() && !key.equals("brand", ignoreCase = true)) {
                    put(key, value)
                }
            }
        }
    }

    val displayUnitPrice = selectedOffer?.pricePaise ?: bestOffer?.pricePaise ?: fallbackUnitPricePaise
    val displayMrp = selectedOffer?.mrpPaise ?: maxOf(bestOffer?.mrpPaise ?: fallbackMrpPaise, fallbackMrpPaise)
    val discountPct = if (displayMrp > displayUnitPrice && displayMrp > 0L) {
        (((displayMrp - displayUnitPrice) * 100) / displayMrp).toInt()
    } else {
        0
    }
    val lineSubtotalPaise = displayUnitPrice * quantity

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.cardSurface,
        contentColor = scheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Product Image Gallery (swipeable when multiple images are available for selected provider)
            if (galleryImages.size > 1) {
                val pagerState = rememberPagerState(pageCount = { galleryImages.size })
                LaunchedEffect(activePlatform) {
                    if (pagerState.currentPage != 0) {
                        pagerState.scrollToPage(0)
                    }
                }
                LaunchedEffect(galleryImages.size) {
                    if (pagerState.currentPage >= galleryImages.size) {
                        pagerState.scrollToPage(0)
                    }
                }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp),
                        pageSpacing = 12.dp,
                    ) { page ->
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            ProductThumbnail(
                                imageUrl = galleryImages[page],
                                contentDescription = "$displayTitle image ${page + 1}",
                                size = 204.dp,
                                cornerRadius = 20.dp,
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        repeat(galleryImages.size) { idx ->
                            val selected = pagerState.currentPage == idx
                            Box(
                                modifier = Modifier
                                    .size(if (selected) 8.dp else 6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) scheme.primary else scheme.outlineVariant,
                                    ),
                            )
                        }
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp),
                    ) {
                        itemsIndexed(galleryImages) { idx, imgUrl ->
                            val selected = pagerState.currentPage == idx
                            Surface(
                                modifier = Modifier.clickable {
                                    scope.launch { pagerState.animateScrollToPage(idx) }
                                },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) scheme.primary else colors.subtleBorder,
                                ),
                                color = colors.nestedSurface,
                            ) {
                                ProductThumbnail(
                                    imageUrl = imgUrl,
                                    contentDescription = "Thumbnail ${idx + 1}",
                                    size = 52.dp,
                                    cornerRadius = 10.dp,
                                    showPlaceholderLabel = false,
                                )
                            }
                        }
                    }
                }
            }

            // Product Hero Row with full untruncated title for selected provider
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (galleryImages.size <= 1) {
                    ProductThumbnail(
                        imageUrl = galleryImages.firstOrNull(),
                        contentDescription = displayTitle,
                        size = 84.dp,
                        cornerRadius = 18.dp,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!brand.isNullOrBlank()) {
                            Surface(
                                color = colors.nestedSurface,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, colors.subtleBorder),
                            ) {
                                Text(
                                    text = brand,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                        if (activePlatform != null) {
                            Surface(
                                color = colors.savingsBg,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = activeStoreName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.savingsText,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSurface,
                    )
                    if (displayPackText.isNotBlank()) {
                        Text(
                            text = displayPackText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    if (spreadPaise > 0L) {
                        SavingsPill(text = "Save ${PricingFormatter.formatInr(spreadPaise)} across stores")
                    }
                }
            }

            // Compare Across Stores (selectable — switches provider-specific details below)
            if (sortedOffers.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Compare Across Stores",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.onSurfaceVariant,
                        )
                        if (sortedOffers.size > 1) {
                            Text(
                                text = "Tap a store to view its details",
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    sortedOffers.forEach { unifiedOffer ->
                        val offer = unifiedOffer.offer
                        val badge = offerBadges[offer.platformId]
                        val isSelected = offer.platformId == activePlatform
                        val isBest = badge != null || (inStockOffers.size == 1 && offer.inStock)
                        val eta = resolveOfferEtaMinutes(offer.platformId, storeContexts)
                        val showStoreTitle = offer.title.isNotBlank() &&
                            !offer.title.equals(baseTitle, ignoreCase = true)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSelectPlatform(offer.platformId) },
                            color = if (isSelected) colors.savingsBg else colors.nestedSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                width = if (isSelected) 1.6.dp else 1.dp,
                                color = when {
                                    isSelected -> scheme.primary
                                    isBest -> scheme.primary.copy(alpha = 0.45f)
                                    else -> colors.subtleBorder
                                },
                            ),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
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
                                                color = if (isSelected || isBest) colors.savingsText else scheme.onSurface,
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
                                if (showStoreTitle) {
                                    Text(
                                        text = buildString {
                                            append(offer.title)
                                            if (offer.packText.isNotBlank()) {
                                                append(" · ")
                                                append(offer.packText)
                                            }
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Pricing & Quantity Strip (for selected provider)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.nestedSurface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, colors.subtleBorder),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = PricingFormatter.formatInr(displayUnitPrice),
                                style = MaterialTheme.typography.headlineSmall.tabularNums(),
                                color = scheme.onSurface,
                                fontWeight = FontWeight.Bold,
                            )
                            if (displayMrp > displayUnitPrice) {
                                Text(
                                    text = PricingFormatter.formatInr(displayMrp),
                                    style = MaterialTheme.typography.bodyMedium.tabularNums(),
                                    color = scheme.onSurfaceVariant,
                                    textDecoration = TextDecoration.LineThrough,
                                )
                            }
                            if (discountPct > 0) {
                                StatusPill(
                                    text = "$discountPct% off",
                                    containerColor = colors.savingsBg,
                                    contentColor = colors.savingsText,
                                    roundedPill = true,
                                )
                            }
                        }
                        Text(
                            text = if (quantity > 0) {
                                "Line total (${quantity}× on $activeStoreName): ${PricingFormatter.formatInr(lineSubtotalPaise)}"
                            } else {
                                "Unit price on $activeStoreName"
                            },
                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    QuantityStepper(
                        quantity = quantity,
                        onIncrement = onIncrement,
                        onDecrement = onDecrement,
                        filledWhenZero = true,
                    )
                }
            }

            // Returns & Replacement Policy (scoped to selected provider)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = if (!returnPolicy.isNullOrBlank()) colors.infoBg else colors.nestedSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, colors.subtleBorder),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.AssignmentReturn,
                        contentDescription = null,
                        tint = if (!returnPolicy.isNullOrBlank()) colors.infoText else scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Returns & Replacement · $activeStoreName",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (!returnPolicy.isNullOrBlank()) colors.infoText else scheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = returnPolicy
                                ?: if (isLoadingDetails) {
                                    "Checking policy from $activeStoreName…"
                                } else {
                                    "Not provided by $activeStoreName in this listing — check return/replacement eligibility on $activeStoreName checkout."
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (!returnPolicy.isNullOrBlank()) colors.infoText else scheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Full Product Description (scoped to selected provider)
            if (!fullDescription.isNullOrBlank() || isLoadingDetails) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Description · $activeStoreName",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.onSurfaceVariant,
                        )
                        if (isLoadingDetails) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = scheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    if (!fullDescription.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.nestedSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, colors.subtleBorder),
                        ) {
                            Text(
                                text = fullDescription,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            )
                        }
                    }
                }
            }

            // Product Details & Highlights (scoped to selected provider)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Product Details · $activeStoreName",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurfaceVariant,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.nestedSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.subtleBorder),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ProductDetailRow(label = "Product", value = displayTitle)
                        if (!brand.isNullOrBlank()) {
                            HorizontalDivider(color = colors.subtleBorder)
                            ProductDetailRow(label = "Brand", value = brand)
                        }
                        if (displayPackText.isNotBlank()) {
                            HorizontalDivider(color = colors.subtleBorder)
                            ProductDetailRow(label = "Pack size", value = displayPackText)
                        }
                        if (activePlatform != null) {
                            HorizontalDivider(color = colors.subtleBorder)
                            ProductDetailRow(label = "Viewing store", value = activeStoreName)
                        }
                        if (sourceDisplayName != null) {
                            HorizontalDivider(color = colors.subtleBorder)
                            ProductDetailRow(label = "Added from", value = sourceDisplayName)
                        }
                        if (quantity > 0) {
                            HorizontalDivider(color = colors.subtleBorder)
                            ProductDetailRow(label = "Quantity in basket", value = "$quantity")
                        }
                        extraHighlights.forEach { (label, value) ->
                            HorizontalDivider(color = colors.subtleBorder)
                            ProductDetailRow(label = label, value = value)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun ProductDetailRow(
    label: String,
    value: String,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.width(116.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurface,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Convenience overload for rendering a [BasketItemSpec] with live cart quote overlays.
 */
@Composable
fun ProductDetailSheet(
    item: BasketItemSpec,
    availableQuotes: List<CartQuote>,
    selectedPlatformId: PlatformId?,
    fetchedDetails: StoreProductDetails?,
    isLoadingDetails: Boolean,
    storeContexts: Map<PlatformId, StoreContext>,
    onSelectPlatform: (PlatformId) -> Unit,
    onDismiss: () -> Unit,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit,
) {
    val mergedOffers = remember(item, availableQuotes) {
        val byPlatform = linkedMapOf<PlatformId, UnifiedProductOffer>()
        item.knownOffersByPlatform.forEach { (platformId, offer) ->
            byPlatform[platformId] = UnifiedProductOffer(offer = offer, matchType = MatchType.EXACT)
        }
        availableQuotes.forEach { quote ->
            val knownOffer = item.knownOffersByPlatform[quote.platformId]
            val matchedLine = quote.lineItems.firstOrNull { line ->
                (knownOffer != null && line.catalogId == knownOffer.catalogId) ||
                    (line.canonicalSkuId != null && line.canonicalSkuId == item.catalogId) ||
                    line.catalogId == item.catalogId
            } ?: return@forEach
            val merged = StoreOffer(
                platformId = quote.platformId,
                catalogId = matchedLine.catalogId,
                title = matchedLine.title.ifBlank { knownOffer?.title ?: item.title },
                brand = knownOffer?.brand,
                packText = knownOffer?.packText?.ifBlank { item.packText } ?: item.packText,
                pricePaise = matchedLine.unitPricePaise,
                mrpPaise = maxOf(matchedLine.mrpPaise, matchedLine.unitPricePaise),
                inStock = true,
                imageUrl = knownOffer?.imageUrl,
                cartHandle = knownOffer?.cartHandle
                    ?: item.knownHandlesByPlatform[quote.platformId]
                    ?: ProviderCartHandle.Simple(matchedLine.catalogId),
                imageUrls = knownOffer?.imageUrls.orEmpty(),
                description = knownOffer?.description,
                returnPolicy = knownOffer?.returnPolicy,
                highlights = knownOffer?.highlights.orEmpty(),
            )
            byPlatform[quote.platformId] = UnifiedProductOffer(
                offer = merged,
                matchType = matchedLine.matchType,
            )
        }
        byPlatform.values.toList()
    }
    val fallbackBrand = remember(item) {
        item.knownOffersByPlatform.values.firstNotNullOfOrNull { it.brand?.trim()?.takeIf(String::isNotEmpty) }
    }
    val fallbackImages = remember(item) {
        item.knownOffersByPlatform.values.mapNotNull { it.imageUrl?.takeIf(String::isNotBlank)?.trim() }.distinct()
    }

    ProductDetailSheet(
        baseTitle = item.title,
        basePackText = item.packText,
        quantity = item.quantity,
        mergedOffers = mergedOffers,
        selectedPlatformId = selectedPlatformId,
        fetchedDetails = fetchedDetails,
        isLoadingDetails = isLoadingDetails,
        storeContexts = storeContexts,
        onSelectPlatform = onSelectPlatform,
        onDismiss = onDismiss,
        onIncrement = onIncrement,
        onDecrement = onDecrement,
        sourcePlatformId = item.sourcePlatformId,
        fallbackUnitPricePaise = item.unitPricePaise,
        fallbackMrpPaise = item.mrpPaise,
        fallbackBrand = fallbackBrand,
        fallbackImageUrls = fallbackImages,
    )
}

/**
 * Convenience overload for rendering a [UnifiedProductCard] from Home, Categories, or Search/Compare.
 */
@Composable
fun ProductDetailSheet(
    card: UnifiedProductCard,
    quantity: Int,
    selectedPlatformId: PlatformId?,
    fetchedDetails: StoreProductDetails?,
    isLoadingDetails: Boolean,
    storeContexts: Map<PlatformId, StoreContext>,
    onSelectPlatform: (PlatformId) -> Unit,
    onDismiss: () -> Unit,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit,
) {
    val fallbackBrand = remember(card) {
        card.offers.firstNotNullOfOrNull { it.offer.brand?.trim()?.takeIf(String::isNotEmpty) }
    }
    val fallbackImages = remember(card) {
        card.offers.mapNotNull { it.offer.imageUrl?.takeIf(String::isNotBlank)?.trim() }.distinct()
    }
    val bestOffer = remember(card) {
        card.offers.map { it.offer }.filter { it.inStock }.minByOrNull { it.pricePaise }
            ?: card.offers.firstOrNull()?.offer
    }

    ProductDetailSheet(
        baseTitle = card.displayTitle,
        basePackText = card.packSummary,
        quantity = quantity,
        mergedOffers = card.offers,
        selectedPlatformId = selectedPlatformId,
        fetchedDetails = fetchedDetails,
        isLoadingDetails = isLoadingDetails,
        storeContexts = storeContexts,
        onSelectPlatform = onSelectPlatform,
        onDismiss = onDismiss,
        onIncrement = onIncrement,
        onDecrement = onDecrement,
        fallbackUnitPricePaise = bestOffer?.pricePaise ?: 0L,
        fallbackMrpPaise = bestOffer?.mrpPaise ?: 0L,
        fallbackBrand = fallbackBrand,
        fallbackImageUrls = fallbackImages,
    )
}
