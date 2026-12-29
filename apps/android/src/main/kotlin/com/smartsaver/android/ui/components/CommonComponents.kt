package com.smartsaver.android.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smartsaver.android.data.PricingFormatter
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.android.ui.theme.tabularNums
import com.smartsaver.core.model.PlatformId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private object ProductImageCache {
    private val cache = LruCache<String, ImageBitmap>(80)

    fun get(url: String): ImageBitmap? = synchronized(cache) { cache.get(url) }

    fun put(url: String, bitmap: ImageBitmap) {
        synchronized(cache) { cache.put(url, bitmap) }
    }
}

/**
 * Tactile spring press scale modifier — lightweight micro-feedback for cards, chips, and CTAs.
 */
fun Modifier.bouncyClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.965f,
    onClick: () -> Unit,
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "bouncy_scale",
    )
    this
        .scale(scale)
        .clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick,
        )
}

/**
 * Quiet breathing pulse indicator for live-synced store status.
 */
@Composable
fun LivePulseDot(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 8.dp,
    animate: Boolean = true,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "live_pulse")
    val haloScale by infiniteTransition.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.9f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse_scale",
    )
    val haloAlpha by infiniteTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse_alpha",
    )

    Box(
        modifier = modifier.size(size * 2f),
        contentAlignment = Alignment.Center,
    ) {
        if (animate) {
            Box(
                modifier = Modifier
                    .size(size)
                    .scale(haloScale)
                    .background(color.copy(alpha = haloAlpha), CircleShape),
            )
        }
        Box(
            modifier = Modifier
                .size(size)
                .background(color, CircleShape),
        )
    }
}

/**
 * Smooth rolling numeric text for ₹ prices and savings counters.
 */
@Composable
fun RollingRupeeText(
    amountPaise: Long,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    prefix: String = "",
    suffix: String = "",
) {
    AnimatedContent(
        targetState = amountPaise,
        transitionSpec = {
            if (targetState >= initialState) {
                (slideInVertically { it / 2 } + fadeIn(tween(180))) togetherWith
                    (slideOutVertically { -it / 2 } + fadeOut(tween(140)))
            } else {
                (slideInVertically { -it / 2 } + fadeIn(tween(180))) togetherWith
                    (slideOutVertically { it / 2 } + fadeOut(tween(140)))
            }
        },
        label = "rolling_rupee",
        modifier = modifier,
    ) { targetPaise ->
        Text(
            text = "$prefix${PricingFormatter.formatInr(targetPaise)}$suffix",
            style = style.tabularNums(),
            color = color,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Lightweight shimmer placeholder card for loading states.
 */
@Composable
fun SkeletonShimmerCard(
    modifier: Modifier = Modifier,
    height: Dp = 136.dp,
) {
    val colors = SmartSaverTheme.colors
    val infiniteTransition = rememberInfiniteTransition(label = "shimmer")
    val shimmerOffset by infiniteTransition.animateFloat(
        initialValue = -300f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmer_x",
    )
    val brush = Brush.linearGradient(
        colors = listOf(colors.shimmerBase, colors.shimmerHighlight, colors.shimmerBase),
        start = Offset(shimmerOffset, 0f),
        end = Offset(shimmerOffset + 320f, 180f),
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
        shape = RoundedCornerShape(20.dp),
        color = colors.cardSurface,
        border = BorderStroke(1.dp, colors.subtleBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(brush),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(16.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(brush),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.45f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(brush),
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(brush),
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(brush),
                    )
                }
            }
        }
    }
}

@Composable
fun StoreChip(
    platformId: PlatformId,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    adaptive: Boolean = false,
    onDarkSurface: Boolean = false,
) {
    val mode = when {
        compact -> StoreBadgeMode.LOGO_ONLY
        adaptive -> StoreBadgeMode.ADAPTIVE
        else -> StoreBadgeMode.LOGO_AND_NAME
    }
    StoreIdentityChip(
        platformId = platformId,
        modifier = modifier,
        mode = mode,
        logoSize = if (compact) 22.dp else 18.dp,
        showContainer = !compact,
        onDarkSurface = onDarkSurface,
    )
}

@Composable
fun SavingsPill(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onDarkHero: Boolean = false,
) {
    val colors = SmartSaverTheme.colors
    val bg = if (onDarkHero) Color(0xFFDCFCE7) else colors.savingsBg
    val fg = if (onDarkHero) Color(0xFF065F46) else colors.savingsText
    Surface(
        modifier = modifier,
        color = bg,
        shape = RoundedCornerShape(999.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                color = fg,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
fun EtaPill(
    etaMinutes: Int,
    modifier: Modifier = Modifier,
    tintedBackground: Boolean = true,
    onDarkSurface: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    val fg = if (onDarkSurface) Color.White.copy(alpha = 0.92f) else scheme.onSurfaceVariant
    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(
                horizontal = if (tintedBackground) 8.dp else 0.dp,
                vertical = if (tintedBackground) 4.dp else 0.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = "${etaMinutes}m",
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                color = fg,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
    if (tintedBackground) {
        Surface(
            modifier = modifier,
            color = when {
                onDarkSurface -> Color.White.copy(alpha = 0.16f)
                colors.isDark -> scheme.surfaceContainerHigh
                else -> colors.nestedSurface
            },
            shape = RoundedCornerShape(999.dp),
        ) {
            content()
        }
    } else {
        Box(modifier = modifier) { content() }
    }
}

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    roundedPill: Boolean = true,
    border: BorderStroke? = null,
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        border = border,
        shape = RoundedCornerShape(if (roundedPill) 999.dp else 8.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/**
 * Morphing "+ Add" <-> "− N +" quantity stepper with spring animation and haptic feedback.
 */
@Composable
fun QuantityStepper(
    quantity: Int,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit,
    modifier: Modifier = Modifier,
    filledWhenZero: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    val haptics = LocalHapticFeedback.current

    val containerColor by animateColorAsState(
        targetValue = when {
            quantity > 0 -> scheme.primary
            filledWhenZero -> scheme.primary
            else -> colors.chipSurface
        },
        animationSpec = tween(200),
        label = "stepper_bg",
    )

    AnimatedContent(
        targetState = quantity > 0,
        transitionSpec = {
            (fadeIn(tween(170)) + scaleIn(initialScale = 0.88f, animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy))) togetherWith
                (fadeOut(tween(120)) + scaleOut(targetScale = 0.9f))
        },
        label = "stepper_morph",
        modifier = modifier,
    ) { hasItems ->
        if (!hasItems) {
            val fg = if (filledWhenZero) scheme.onPrimary else scheme.primary
            Surface(
                modifier = Modifier
                    .height(32.dp)
                    .bouncyClickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onIncrement()
                    },
                color = containerColor,
                shape = RoundedCornerShape(999.dp),
                border = if (filledWhenZero) null else BorderStroke(1.2.dp, scheme.primary),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Add",
                        style = MaterialTheme.typography.labelMedium,
                        color = fg,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        } else {
            Surface(
                modifier = Modifier.height(32.dp),
                color = containerColor,
                shape = RoundedCornerShape(999.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(horizontal = 2.dp),
                ) {
                    IconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onDecrement()
                        },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Remove,
                            contentDescription = "Decrease quantity",
                            tint = scheme.onPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    AnimatedContent(
                        targetState = quantity,
                        transitionSpec = {
                            (slideInVertically { if (targetState > initialState) it / 2 else -it / 2 } + fadeIn(tween(140))) togetherWith
                                (slideOutVertically { if (targetState > initialState) -it / 2 else it / 2 } + fadeOut(tween(100)))
                        },
                        label = "qty_number",
                    ) { count ->
                        Text(
                            text = count.toString(),
                            style = MaterialTheme.typography.labelMedium.tabularNums(),
                            color = scheme.onPrimary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                    IconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onIncrement()
                        },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = "Increase quantity",
                            tint = scheme.onPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Floating Smart Basket summary bar hovering above the bottom dock when items are in the basket.
 */
@Composable
fun FloatingBasketBar(
    visible: Boolean,
    itemCount: Int,
    bestTotalPaise: Long,
    savingsPaise: Long,
    bestPlatformId: PlatformId?,
    onOpenBasket: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SmartSaverTheme.colors
    AnimatedVisibility(
        visible = visible && itemCount > 0,
        enter = slideInVertically(
            initialOffsetY = { it },
            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        ) + fadeIn(tween(200)),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(160)),
        modifier = modifier,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .bouncyClickable(onClick = onOpenBasket),
            shape = RoundedCornerShape(999.dp),
            color = Color.Transparent,
            shadowElevation = 10.dp,
        ) {
            Row(
                modifier = Modifier
                    .background(
                        Brush.horizontalGradient(
                            listOf(colors.heroGradientStart, colors.heroGradientEnd),
                        ),
                        shape = RoundedCornerShape(999.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (bestPlatformId != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.White.copy(alpha = 0.16f),
                        ) {
                            Box(modifier = Modifier.padding(4.dp)) {
                                StoreLogo(platformId = bestPlatformId, size = 24.dp)
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .background(Color.White.copy(alpha = 0.18f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ShoppingBasket,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "$itemCount item${if (itemCount == 1) "" else "s"}",
                                style = MaterialTheme.typography.labelLarge.tabularNums(),
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                            if (bestTotalPaise > 0L) {
                                Text(
                                    text = "·",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White.copy(alpha = 0.7f),
                                )
                                RollingRupeeText(
                                    amountPaise = bestTotalPaise,
                                    prefix = "Best ",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                )
                            }
                        }
                        if (savingsPaise > 0L) {
                            Surface(
                                color = Color(0xFFDCFCE7),
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    text = "Save ${PricingFormatter.formatInr(savingsPaise)}",
                                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                                    color = Color(0xFF065F46),
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                }

                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Basket",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF005B3C),
                            fontWeight = FontWeight.Bold,
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = Color(0xFF005B3C),
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ProductThumbnail(
    imageUrl: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    cornerRadius: Dp = 14.dp,
    showPlaceholderLabel: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    val cleanUrl = imageUrl?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
    var loadedBitmap by remember(cleanUrl) {
        mutableStateOf(cleanUrl?.let(ProductImageCache::get))
    }

    LaunchedEffect(cleanUrl) {
        if (cleanUrl == null || loadedBitmap != null) return@LaunchedEffect
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4_000
                    readTimeout = 4_000
                    instanceFollowRedirects = true
                }
                conn.inputStream.use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()
                }.also { conn.disconnect() }
            }.getOrNull()
        }
        if (fetched != null) {
            ProductImageCache.put(cleanUrl, fetched)
            loadedBitmap = fetched
        }
    }

    val shape = RoundedCornerShape(cornerRadius)
    val placeholderBg = if (colors.isDark) scheme.surfaceContainerHigh else colors.nestedSurface
    val borderColor = colors.subtleBorder
    val bitmap = loadedBitmap

    if (bitmap != null) {
        Surface(
            modifier = modifier.size(size),
            shape = shape,
            color = placeholderBg,
            border = BorderStroke(1.dp, borderColor),
        ) {
            Image(
                bitmap = bitmap,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape),
            )
        }
    } else {
        // Stylized warm-mint podium fallback with crisp botanical monogram/icon
        val initial = contentDescription.trim().firstOrNull()?.uppercaseChar()?.toString()
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            placeholderBg,
                            if (colors.isDark) scheme.surfaceContainerHighest else colors.savingsBg,
                        ),
                    ),
                )
                .drawBehind {
                    val strokePx = 1.dp.toPx()
                    val radiusPx = cornerRadius.toPx()
                    drawRoundRect(
                        color = borderColor,
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = strokePx),
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Image,
                    contentDescription = null,
                    tint = scheme.primary.copy(alpha = 0.72f),
                    modifier = Modifier.size(if (size >= 56.dp) 22.dp else 18.dp),
                )
                if (showPlaceholderLabel && size >= 56.dp && initial != null) {
                    Text(
                        text = contentDescription.trim().split(" ").firstOrNull()?.take(6) ?: initial,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.cardSurface,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, colors.subtleBorder),
        shadowElevation = if (colors.isDark) 0.dp else 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(colors.savingsBg, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(28.dp),
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}
