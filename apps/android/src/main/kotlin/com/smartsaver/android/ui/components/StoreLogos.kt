package com.smartsaver.android.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartsaver.android.R
import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.android.ui.theme.SmartSaverTheme
import com.smartsaver.core.model.PlatformId

enum class StoreBadgeMode {
    LOGO_AND_NAME,
    LOGO_ONLY,
    ADAPTIVE,
}

@DrawableRes
private fun providerDrawableRes(platformId: PlatformId): Int? = when (platformId) {
    PlatformId.BLINKIT -> R.drawable.store_blinkit
    PlatformId.ZEPTO -> R.drawable.store_zepto
    PlatformId.INSTAMART -> R.drawable.store_instamart
    PlatformId.BBNOW -> R.drawable.store_bbnow
    PlatformId.AMAZON_NOW -> R.drawable.store_amazon_now
    PlatformId.FLIPKART_MINUTES -> null
    PlatformId.JIOMART -> null
}

/**
 * Crisp provider app emblem using the bundled official provider artwork with
 * clean squircle clipping and light/dark-safe hairline contrast border.
 */
@Composable
fun StoreLogo(
    platformId: PlatformId,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
) {
    val meta = StoreCatalog.metadata(platformId)
    val colors = SmartSaverTheme.colors
    val radius = (size.value * 0.26f).dp
    val shape = RoundedCornerShape(radius)
    val borderColor = if (colors.isDark) {
        Color.White.copy(alpha = 0.16f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }
    val drawableRes = providerDrawableRes(platformId)

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .border(0.6.dp, borderColor, shape)
            .semantics { contentDescription = meta.displayName },
        contentAlignment = Alignment.Center,
    ) {
        if (drawableRes != null) {
            Image(
                painter = painterResource(id = drawableRes),
                contentDescription = meta.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            when (platformId) {
                PlatformId.FLIPKART_MINUTES -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF2563EB), Color(0xFF1D4ED8)),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "f⚡",
                            style = TextStyle(
                                color = Color(0xFFFDE047),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = (size.value * 0.44f).sp,
                                lineHeight = (size.value * 0.48f).sp,
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                            ),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFFEF4444), Color(0xFFB91C1C)),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = meta.shortName.take(1),
                            style = TextStyle(
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = (size.value * 0.52f).sp,
                                lineHeight = (size.value * 0.54f).sp,
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                            ),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Displays a provider's crisp logo alongside its name, automatically collapsing to logo-only
 * when horizontal space is tight (or explicitly requested via [StoreBadgeMode.LOGO_ONLY]).
 */
@Composable
fun StoreIdentityChip(
    platformId: PlatformId,
    modifier: Modifier = Modifier,
    mode: StoreBadgeMode = StoreBadgeMode.LOGO_AND_NAME,
    logoSize: Dp = 20.dp,
    showContainer: Boolean = true,
    onDarkSurface: Boolean = false,
) {
    val meta = StoreCatalog.metadata(platformId)
    val colors = SmartSaverTheme.colors
    val scheme = MaterialTheme.colorScheme

    val containerColor = when {
        !showContainer -> Color.Transparent
        onDarkSurface -> Color.White.copy(alpha = 0.16f)
        colors.isDark -> scheme.surfaceContainerHigh
        else -> colors.nestedSurface
    }
    val textColor = when {
        onDarkSurface -> Color.White
        else -> scheme.onSurface
    }
    val borderStroke = when {
        !showContainer -> null
        onDarkSurface -> BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
        else -> BorderStroke(1.dp, colors.subtleBorder)
    }

    val renderContent: @Composable (showText: Boolean) -> Unit = { showText ->
        if (showContainer) {
            Surface(
                color = containerColor,
                border = borderStroke,
                shape = RoundedCornerShape(999.dp),
            ) {
                Row(
                    modifier = Modifier.padding(
                        start = 4.dp,
                        end = if (showText) 9.dp else 4.dp,
                        top = 3.dp,
                        bottom = 3.dp,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StoreLogo(platformId = platformId, size = logoSize)
                    if (showText) {
                        Text(
                            text = meta.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = textColor,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StoreLogo(platformId = platformId, size = logoSize)
                if (showText) {
                    Text(
                        text = meta.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        color = textColor,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    when (mode) {
        StoreBadgeMode.LOGO_ONLY -> Box(modifier = modifier) { renderContent(false) }
        StoreBadgeMode.LOGO_AND_NAME -> Box(modifier = modifier) { renderContent(true) }
        StoreBadgeMode.ADAPTIVE -> {
            BoxWithConstraints(modifier = modifier) {
                val minWidthForLabel = logoSize + 68.dp
                renderContent(maxWidth >= minWidthForLabel)
            }
        }
    }
}
