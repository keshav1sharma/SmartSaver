package com.smartsaver.android.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.smartsaver.android.R

/**
 * Legacy light-mode color constants retained for compatibility with non-Compose
 * activities (for example CheckoutWebViewActivity). New UI code should read
 * [MaterialTheme.colorScheme] and [SmartSaverTheme.colors] for automatic light/dark support.
 */
object SmartSaverColors {
    val EmeraldPrimary = Color(0xFF006B47)
    val EmeraldDark = Color(0xFF003823)
    val EmeraldContainer = Color(0xFFC0E9D0)
    val PrimaryContainerBrand = Color(0xFF0B875B)
    val SlateInk = Color(0xFF171D19)
    val SlateMuted = Color(0xFF3E4942)
    val SlateSubtle = Color(0xFF6E7A71)
    val CanvasWarm = Color(0xFFF6FBF4)
    val SurfaceWhite = Color(0xFFFFFFFF)
    val BorderLight = Color(0xFFBDCAC0)
    val SavingsGreen = Color(0xFF047857)
    val SavingsBg = Color(0xFFECFDF5)
    val AmberText = Color(0xFF92400E)
    val AmberBg = Color(0xFFFEF3C7)
    val InfoText = Color(0xFF0369A1)
    val InfoBg = Color(0xFFE0F2FE)
    val DangerRed = Color(0xFFBA1A1A)
    val DangerBg = Color(0xFFFFDAD6)
}

@Immutable
data class BotanicalColors(
    val isDark: Boolean,
    val savingsBg: Color,
    val savingsText: Color,
    val amberBg: Color,
    val amberText: Color,
    val infoBg: Color,
    val infoText: Color,
    val cardSurface: Color,
    val nestedSurface: Color,
    val chipSurface: Color,
    val navBarSurface: Color,
    val pinHeroSurface: Color,
    val pinHeroIconBg: Color,
    val pinHeroContent: Color,
    val mapBackground: Color,
    val mapGrid: Color,
    val mapRoad: Color,
    val mapCoordBg: Color,
    val mapCoordText: Color,
    val runnerUpButtonBg: Color,
    val runnerUpButtonContent: Color,
    val switchUncheckedTrack: Color,
    val switchUncheckedThumb: Color,
)

private val LightBotanicalColors = BotanicalColors(
    isDark = false,
    savingsBg = Color(0xFFECFDF5),
    savingsText = Color(0xFF047857),
    amberBg = Color(0xFFFEF3C7),
    amberText = Color(0xFF92400E),
    infoBg = Color(0xFFE0F2FE),
    infoText = Color(0xFF0369A1),
    cardSurface = Color(0xFFFFFFFF),
    nestedSurface = Color(0xFFF0F5EF),
    chipSurface = Color(0xFFFFFFFF),
    navBarSurface = Color(0xFFFFFFFF),
    pinHeroSurface = Color(0xFF006B47),
    pinHeroIconBg = Color(0xFF0B875B),
    pinHeroContent = Color(0xFFFFFFFF),
    mapBackground = Color(0xFFD9E6DB),
    mapGrid = Color(0xFFC0E9D0),
    mapRoad = Color(0xFFFFFFFF),
    mapCoordBg = Color(0xFF2C322E),
    mapCoordText = Color(0xFFEDF2EC),
    runnerUpButtonBg = Color(0xFF2C322E),
    runnerUpButtonContent = Color(0xFFEDF2EC),
    switchUncheckedTrack = Color(0xFFDFE4DE),
    switchUncheckedThumb = Color(0xFFFFFFFF),
)

private val DarkBotanicalColors = BotanicalColors(
    isDark = true,
    savingsBg = Color(0xFF0B3524),
    savingsText = Color(0xFF73DAA7),
    amberBg = Color(0xFF3B2809),
    amberText = Color(0xFFFCD34D),
    infoBg = Color(0xFF0D2F45),
    infoText = Color(0xFF7DD3FC),
    cardSurface = Color(0xFF1B211D),
    nestedSurface = Color(0xFF171D19),
    chipSurface = Color(0xFF262B27),
    navBarSurface = Color(0xFF171D19),
    pinHeroSurface = Color(0xFF0B875B),
    pinHeroIconBg = Color(0xFF2C503D),
    pinHeroContent = Color(0xFFFFFFFF),
    mapBackground = Color(0xFF262B27),
    mapGrid = Color(0xFF3E4942),
    mapRoad = Color(0xFF171D19),
    mapCoordBg = Color(0xFF0A0F0C),
    mapCoordText = Color(0xFFDFE4DE),
    runnerUpButtonBg = Color(0xFF303632),
    runnerUpButtonContent = Color(0xFFDFE4DE),
    switchUncheckedTrack = Color(0xFF303632),
    switchUncheckedThumb = Color(0xFFDFE4DE),
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF006B47),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF0B875B),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFF416652),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC0E9D0),
    onSecondaryContainer = Color(0xFF131E18),
    tertiary = Color(0xFF9B4141),
    onTertiary = Color(0xFFFFFFFF),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    background = Color(0xFFF6FBF4),
    onBackground = Color(0xFF171D19),
    surface = Color(0xFFF6FBF4),
    onSurface = Color(0xFF171D19),
    surfaceVariant = Color(0xFFD9E6DB),
    onSurfaceVariant = Color(0xFF3E4942),
    outline = Color(0xFF6E7A71),
    outlineVariant = Color(0xFFBDCAC0),
    inverseSurface = Color(0xFF2C322E),
    inverseOnSurface = Color(0xFFEDF2EC),
    inversePrimary = Color(0xFF73DAA7),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F5EF),
    surfaceContainer = Color(0xFFEAEFE9),
    surfaceContainerHigh = Color(0xFFE4EAE3),
    surfaceContainerHighest = Color(0xFFDFE4DE),
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF73DAA7),
    onPrimary = Color(0xFF003823),
    primaryContainer = Color(0xFF0B875B),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFA7D0B7),
    onSecondary = Color(0xFF123726),
    secondaryContainer = Color(0xFF2C503D),
    onSecondaryContainer = Color(0xFFC0E9D0),
    tertiary = Color(0xFFFFB3B0),
    onTertiary = Color(0xFF5F1418),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0F1511),
    onBackground = Color(0xFFDFE4DE),
    surface = Color(0xFF0F1511),
    onSurface = Color(0xFFDFE4DE),
    surfaceVariant = Color(0xFF3E4942),
    onSurfaceVariant = Color(0xFFBDCAC0),
    outline = Color(0xFF87948B),
    outlineVariant = Color(0xFF3E4942),
    inverseSurface = Color(0xFFDFE4DE),
    inverseOnSurface = Color(0xFF2C322E),
    inversePrimary = Color(0xFF006C48),
    surfaceContainerLowest = Color(0xFF0A0F0C),
    surfaceContainerLow = Color(0xFF171D19),
    surfaceContainer = Color(0xFF1B211D),
    surfaceContainerHigh = Color(0xFF262B27),
    surfaceContainerHighest = Color(0xFF303632),
)

val AlataFontFamily = FontFamily(
    Font(R.font.alata_regular, FontWeight.Normal),
)

val InstrumentSansFontFamily = FontFamily(
    Font(R.font.instrument_sans_regular, FontWeight.Normal),
    Font(R.font.instrument_sans_semibold, FontWeight.SemiBold),
    Font(R.font.instrument_sans_semibold, FontWeight.Bold),
)

val SourceCodeProFontFamily = FontFamily(
    Font(R.font.source_code_pro_medium, FontWeight.Medium),
)

val BotanicalMonoStyle = TextStyle(
    fontFamily = SourceCodeProFontFamily,
    fontSize = 13.sp,
    lineHeight = 18.sp,
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum",
)

private val BotanicalTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = AlataFontFamily,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = (-0.5).sp,
        fontWeight = FontWeight.Normal,
    ),
    displayMedium = TextStyle(
        fontFamily = AlataFontFamily,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.25).sp,
        fontWeight = FontWeight.Normal,
    ),
    headlineLarge = TextStyle(
        fontFamily = AlataFontFamily,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.25).sp,
        fontWeight = FontWeight.Normal,
    ),
    headlineSmall = TextStyle(
        fontFamily = AlataFontFamily,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.25).sp,
        fontWeight = FontWeight.Normal,
    ),
    headlineMedium = TextStyle(
        fontFamily = AlataFontFamily,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = 0.sp,
        fontWeight = FontWeight.Normal,
    ),
    titleLarge = TextStyle(
        fontFamily = InstrumentSansFontFamily,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontFamily = InstrumentSansFontFamily,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleSmall = TextStyle(
        fontFamily = InstrumentSansFontFamily,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyMedium = TextStyle(
        fontFamily = InstrumentSansFontFamily,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontFamily = InstrumentSansFontFamily,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontFamily = InstrumentSansFontFamily,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = TextStyle(
        fontFamily = InstrumentSansFontFamily,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelSmall = TextStyle(
        fontFamily = InstrumentSansFontFamily,
        fontSize = 12.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.15.sp,
        fontWeight = FontWeight.SemiBold,
    ),
)

private val BotanicalShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

private val LocalBotanicalColors = staticCompositionLocalOf { LightBotanicalColors }

object SmartSaverTheme {
    val colors: BotanicalColors
        @Composable
        @ReadOnlyComposable
        get() = LocalBotanicalColors.current
}

enum class AppThemeMode(
    val wireName: String,
    val label: String,
) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
    ;

    companion object {
        fun fromWireName(raw: String?): AppThemeMode =
            entries.firstOrNull { it.wireName.equals(raw, ignoreCase = true) } ?: SYSTEM
    }
}

fun TextStyle.tabularNums(): TextStyle = copy(fontFeatureSettings = "tnum")

@Composable
fun SmartSaverTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    darkTheme: Boolean = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    },
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val botanicalColors = if (darkTheme) DarkBotanicalColors else LightBotanicalColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalBotanicalColors provides botanicalColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = BotanicalTypography,
            shapes = BotanicalShapes,
            content = content,
        )
    }
}
