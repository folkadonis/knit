package com.knit.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Knit design system — Jetpack Compose theme
 * Drop into: app/src/main/java/com/knit/app/ui/theme/Theme.kt
 *
 * Usage:
 *   KnitTheme {
 *       // Your app content
 *   }
 *
 * Access tokens via:
 *   KnitTheme.colors.plum900
 *   KnitTheme.typography.h1
 *   KnitTheme.spacing.md
 */

// ============================================================================
// COLORS
// ============================================================================

data class KnitColors(
    val plum50: Color,
    val plum200: Color,
    val plum500: Color,
    val plum700: Color,
    val plum900: Color,

    val peach50: Color,
    val peach200: Color,
    val peach500: Color,
    val peach700: Color,
    val peach900: Color,

    val ink: Color,
    val smoke: Color,
    val mist: Color,
    val linen: Color,
    val cream: Color,
    val surfaceWhite: Color,

    val success: Color,
    val successBg: Color,
    val warning: Color,
    val warningBg: Color,
    val danger: Color,
    val dangerBg: Color,
    val info: Color,
    val infoBg: Color,

    // Role tokens
    val brandPrimary: Color,
    val brandAccent: Color,
    val backgroundApp: Color,
    val backgroundSurface: Color,
    val backgroundSubtle: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textDisabled: Color,
    val borderDefault: Color,
    val borderEmphasized: Color,
    val borderFocused: Color,

    val isDark: Boolean,
)

private val LightColors = KnitColors(
    plum50 = Color(0xFFF4E6F0),
    plum200 = Color(0xFFD9B8D2),
    plum500 = Color(0xFF8E3F80),
    plum700 = Color(0xFF6B2A60),
    plum900 = Color(0xFF4A1942),

    peach50 = Color(0xFFFBF1E8),
    peach200 = Color(0xFFF4D4BE),
    peach500 = Color(0xFFE8A87C),
    peach700 = Color(0xFFD97757),
    peach900 = Color(0xFFB85831),

    ink = Color(0xFF1F1A1D),
    smoke = Color(0xFF5C5358),
    mist = Color(0xFFB8AFB3),
    linen = Color(0xFFEFEAEC),
    cream = Color(0xFFFAF6F4),
    surfaceWhite = Color(0xFFFFFFFF),

    success = Color(0xFF6B8E5A),
    successBg = Color(0xFFF0E8DD),
    warning = Color(0xFFC28B2E),
    warningBg = Color(0xFFF5E6D3),
    danger = Color(0xFFA8463A),
    dangerBg = Color(0xFFF4DDD8),
    info = Color(0xFF3E6478),
    infoBg = Color(0xFFDDE5E8),

    brandPrimary = Color(0xFF4A1942),
    brandAccent = Color(0xFFD97757),
    backgroundApp = Color(0xFFFAF6F4),
    backgroundSurface = Color(0xFFFFFFFF),
    backgroundSubtle = Color(0xFFEFEAEC),
    textPrimary = Color(0xFF1F1A1D),
    textSecondary = Color(0xFF5C5358),
    textDisabled = Color(0xFFB8AFB3),
    borderDefault = Color(0xFFEFEAEC),
    borderEmphasized = Color(0xFFB8AFB3),
    borderFocused = Color(0xFF4A1942),

    isDark = false,
)

private val DarkColors = KnitColors(
    plum50 = Color(0xFF2A1923),
    plum200 = Color(0xFF4A1942),
    plum500 = Color(0xFF8E3F80),
    plum700 = Color(0xFFB07AA8),
    plum900 = Color(0xFFD9B8D2),

    peach50 = Color(0xFF3A1F12),
    peach200 = Color(0xFF5C2F1C),
    peach500 = Color(0xFFD97757),
    peach700 = Color(0xFFE8A87C),
    peach900 = Color(0xFFF4D4BE),

    ink = Color(0xFFEFEAEC),
    smoke = Color(0xFFB8AFB3),
    mist = Color(0xFF5C5358),
    linen = Color(0xFF3A2D34),
    cream = Color(0xFF1A0F18),
    surfaceWhite = Color(0xFF2A1E26),

    success = Color(0xFF8AAA75),
    successBg = Color(0xFF2C2A1F),
    warning = Color(0xFFD9A547),
    warningBg = Color(0xFF332817),
    danger = Color(0xFFC56558),
    dangerBg = Color(0xFF33201E),
    info = Color(0xFF5D87A0),
    infoBg = Color(0xFF1E2A34),

    brandPrimary = Color(0xFFD9B8D2),
    brandAccent = Color(0xFFE8A87C),
    backgroundApp = Color(0xFF1A0F18),
    backgroundSurface = Color(0xFF2A1E26),
    backgroundSubtle = Color(0xFF3A2D34),
    textPrimary = Color(0xFFEFEAEC),
    textSecondary = Color(0xFFB8AFB3),
    textDisabled = Color(0xFF5C5358),
    borderDefault = Color(0xFF3A2D34),
    borderEmphasized = Color(0xFF5C5358),
    borderFocused = Color(0xFFD9B8D2),

    isDark = true,
)

// ============================================================================
// TYPOGRAPHY
// ============================================================================

// Add font files to res/font/: fraunces.ttf, inter.ttf, jetbrainsmono.ttf
private val FrauncesFamily = FontFamily.Default // Replace with: FontFamily(Font(R.font.fraunces))
private val InterFamily = FontFamily.Default    // Replace with: FontFamily(Font(R.font.inter))
private val MonoFamily = FontFamily.Monospace   // Replace with: FontFamily(Font(R.font.jetbrainsmono))

data class KnitTypography(
    val display: TextStyle,
    val h1: TextStyle,
    val h2: TextStyle,
    val h3: TextStyle,
    val body: TextStyle,
    val caption: TextStyle,
    val overline: TextStyle,
    val code: TextStyle,
)

val knitTypography = KnitTypography(
    display = TextStyle(
        fontFamily = FrauncesFamily,
        fontSize = 44.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 48.sp,
        letterSpacing = (-1.5).sp,
    ),
    h1 = TextStyle(
        fontFamily = InterFamily,
        fontSize = 28.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
    ),
    h2 = TextStyle(
        fontFamily = InterFamily,
        fontSize = 20.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 26.sp,
    ),
    h3 = TextStyle(
        fontFamily = InterFamily,
        fontSize = 16.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 22.sp,
    ),
    body = TextStyle(
        fontFamily = InterFamily,
        fontSize = 15.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 22.sp,
    ),
    caption = TextStyle(
        fontFamily = InterFamily,
        fontSize = 13.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 19.sp,
    ),
    overline = TextStyle(
        fontFamily = InterFamily,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 13.sp,
        letterSpacing = 1.5.sp,
    ),
    code = TextStyle(
        fontFamily = MonoFamily,
        fontSize = 13.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 19.sp,
    ),
)

// ============================================================================
// SPACING
// ============================================================================

data class KnitSpacing(
    val xs: androidx.compose.ui.unit.Dp = 4.dp,
    val sm: androidx.compose.ui.unit.Dp = 8.dp,
    val md: androidx.compose.ui.unit.Dp = 12.dp,
    val lg: androidx.compose.ui.unit.Dp = 16.dp,
    val xl: androidx.compose.ui.unit.Dp = 20.dp,
    val xxl: androidx.compose.ui.unit.Dp = 24.dp,
    val xxxl: androidx.compose.ui.unit.Dp = 32.dp,
    val huge: androidx.compose.ui.unit.Dp = 48.dp,
)

val knitSpacing = KnitSpacing()

// ============================================================================
// SHAPES / RADIUS
// ============================================================================

data class KnitRadius(
    val sm: androidx.compose.ui.unit.Dp = 6.dp,
    val md: androidx.compose.ui.unit.Dp = 10.dp,
    val lg: androidx.compose.ui.unit.Dp = 14.dp,
    val xl: androidx.compose.ui.unit.Dp = 16.dp,
    val xxl: androidx.compose.ui.unit.Dp = 24.dp,
)

val knitRadius = KnitRadius()

// ============================================================================
// LOCAL PROVIDERS
// ============================================================================

private val LocalKnitColors = staticCompositionLocalOf { LightColors }
private val LocalKnitTypography = staticCompositionLocalOf { knitTypography }
private val LocalKnitSpacing = staticCompositionLocalOf { knitSpacing }
private val LocalKnitRadius = staticCompositionLocalOf { knitRadius }

object KnitTheme {
    val colors: KnitColors
        @Composable get() = LocalKnitColors.current
    val typography: KnitTypography
        @Composable get() = LocalKnitTypography.current
    val spacing: KnitSpacing
        @Composable get() = LocalKnitSpacing.current
    val radius: KnitRadius
        @Composable get() = LocalKnitRadius.current
}

// ============================================================================
// THEME COMPOSABLE
// ============================================================================

@Composable
fun KnitTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) DarkColors else LightColors

    val materialColorScheme = if (darkTheme) {
        darkColorScheme(
            primary = colors.brandPrimary,
            secondary = colors.brandAccent,
            background = colors.backgroundApp,
            surface = colors.backgroundSurface,
            onPrimary = colors.cream,
            onBackground = colors.textPrimary,
            onSurface = colors.textPrimary,
            error = colors.danger,
        )
    } else {
        lightColorScheme(
            primary = colors.brandPrimary,
            secondary = colors.brandAccent,
            background = colors.backgroundApp,
            surface = colors.backgroundSurface,
            onPrimary = colors.cream,
            onBackground = colors.textPrimary,
            onSurface = colors.textPrimary,
            error = colors.danger,
        )
    }

    val materialTypography = Typography(
        displayLarge = knitTypography.display,
        headlineLarge = knitTypography.h1,
        headlineMedium = knitTypography.h2,
        headlineSmall = knitTypography.h3,
        bodyLarge = knitTypography.body,
        bodyMedium = knitTypography.body,
        bodySmall = knitTypography.caption,
        labelSmall = knitTypography.overline,
    )

    CompositionLocalProvider(
        LocalKnitColors provides colors,
        LocalKnitTypography provides knitTypography,
        LocalKnitSpacing provides knitSpacing,
        LocalKnitRadius provides knitRadius,
    ) {
        MaterialTheme(
            colorScheme = materialColorScheme,
            typography = materialTypography,
            content = content,
        )
    }
}
