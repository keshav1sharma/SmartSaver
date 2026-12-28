package com.smartsaver.android.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smartsaver.android.data.StoreCatalog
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

@Composable
fun StoreChip(
    platformId: PlatformId,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val meta = StoreCatalog.metadata(platformId)
    val colors = SmartSaverTheme.colors
    val scheme = MaterialTheme.colorScheme
    val (bg, fg, border) = when (platformId) {
        PlatformId.BLINKIT -> Triple(colors.amberBg, colors.amberText, null)
        PlatformId.ZEPTO -> Triple(scheme.surfaceContainerHigh, scheme.onSurface, null)
        PlatformId.INSTAMART -> Triple(scheme.errorContainer, scheme.onErrorContainer, null)
        PlatformId.BBNOW -> Triple(colors.savingsBg, colors.savingsText, BorderStroke(1.dp, scheme.outlineVariant))
        else -> {
            if (colors.isDark) {
                Triple(scheme.surfaceContainerHigh, scheme.onSurface, BorderStroke(1.dp, scheme.outlineVariant))
            } else {
                Triple(Color(meta.containerColorHex), Color(meta.accentColorHex), null)
            }
        }
    }
    Surface(
        modifier = modifier,
        color = bg,
        border = border,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = if (compact) meta.shortName else meta.displayName,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = if (compact) 6.dp else 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun SavingsPill(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val colors = SmartSaverTheme.colors
    Surface(
        modifier = modifier,
        color = colors.savingsBg,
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
                    tint = colors.savingsText,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                color = colors.savingsText,
                fontWeight = FontWeight.SemiBold,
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
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = if (tintedBackground) 8.dp else 0.dp, vertical = if (tintedBackground) 4.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = "$etaMinutes min",
                style = MaterialTheme.typography.bodySmall.tabularNums(),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
    if (tintedBackground) {
        Surface(
            modifier = modifier,
            color = if (colors.isDark) scheme.surfaceContainerHigh else colors.nestedSurface,
            shape = RoundedCornerShape(6.dp),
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
        shape = RoundedCornerShape(if (roundedPill) 999.dp else 6.dp),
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

@Composable
fun QuantityStepper(
    quantity: Int,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = SmartSaverTheme.colors
    if (quantity <= 0) {
        OutlinedButton(
            onClick = onIncrement,
            modifier = modifier.height(32.dp),
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, scheme.primary),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = colors.chipSurface,
                contentColor = scheme.primary,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(3.dp))
            Text("Add", style = MaterialTheme.typography.labelMedium)
        }
    } else {
        Surface(
            modifier = modifier.height(32.dp),
            color = scheme.primary,
            shape = RoundedCornerShape(999.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(horizontal = 2.dp),
            ) {
                IconButton(
                    onClick = onDecrement,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        Icons.Rounded.Remove,
                        contentDescription = "Decrease quantity",
                        tint = scheme.onPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = quantity.toString(),
                    style = MaterialTheme.typography.labelMedium.tabularNums(),
                    color = scheme.onPrimary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                IconButton(
                    onClick = onIncrement,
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
    val borderColor = scheme.outlineVariant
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
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(placeholderBg)
                .drawBehind {
                    val strokePx = 1.dp.toPx()
                    val dashPx = 4.dp.toPx()
                    val radiusPx = cornerRadius.toPx()
                    drawRoundRect(
                        color = borderColor,
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(
                            width = strokePx,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashPx, dashPx)),
                        ),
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
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(if (size >= 56.dp) 20.dp else 18.dp),
                )
                if (showPlaceholderLabel && size >= 56.dp) {
                    Text(
                        text = "Photo",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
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
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, scheme.outlineVariant),
        shadowElevation = if (colors.isDark) 0.dp else 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .background(colors.savingsBg, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(26.dp),
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}
