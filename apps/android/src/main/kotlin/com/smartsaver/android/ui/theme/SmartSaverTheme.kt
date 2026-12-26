package com.smartsaver.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object SmartSaverColors {
    val EmeraldPrimary = Color(0xFF0B875B)
    val EmeraldDark = Color(0xFF065F46)
    val EmeraldContainer = Color(0xFFD1FAE5)
    val SlateInk = Color(0xFF0F172A)
    val SlateMuted = Color(0xFF475569)
    val SlateSubtle = Color(0xFF64748B)
    val CanvasWarm = Color(0xFFF8FAFC)
    val SurfaceWhite = Color(0xFFFFFFFF)
    val BorderLight = Color(0xFFE2E8F0)
    val SavingsGreen = Color(0xFF047857)
    val SavingsBg = Color(0xFFECFDF5)
    val AmberText = Color(0xFF92400E)
    val AmberBg = Color(0xFFFEF3C7)
    val DangerRed = Color(0xFFDC2626)
    val DangerBg = Color(0xFFFEE2E2)
}

private val LightColors = lightColorScheme(
    primary = SmartSaverColors.EmeraldPrimary,
    onPrimary = Color.White,
    primaryContainer = SmartSaverColors.EmeraldContainer,
    onPrimaryContainer = SmartSaverColors.EmeraldDark,
    secondary = SmartSaverColors.SlateInk,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDFF5EB),
    onSecondaryContainer = Color(0xFF065F46),
    background = SmartSaverColors.CanvasWarm,
    onBackground = SmartSaverColors.SlateInk,
    surface = SmartSaverColors.SurfaceWhite,
    onSurface = SmartSaverColors.SlateInk,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF1F5F9),
    surfaceContainerHighest = Color(0xFFE2E8F0),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = SmartSaverColors.SlateMuted,
    outline = SmartSaverColors.BorderLight,
    error = SmartSaverColors.DangerRed,
    errorContainer = SmartSaverColors.DangerBg,
)

private val SmartSaverTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        color = SmartSaverColors.SlateInk,
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Bold,
        color = SmartSaverColors.SlateInk,
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        color = SmartSaverColors.SlateInk,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = SmartSaverColors.SlateInk,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = SmartSaverColors.SlateSubtle,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
    ),
)

@Composable
fun SmartSaverTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = SmartSaverTypography,
        content = content,
    )
}
