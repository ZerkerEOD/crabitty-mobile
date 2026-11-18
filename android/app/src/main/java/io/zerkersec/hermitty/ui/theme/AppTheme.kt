package io.zerkersec.hermitty.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import io.zerkersec.hermitty.brand.Brand

/**
 * The brand palette (mobile.md 5.1), read from the brand constants. The app's chrome uses it
 * whatever the system theme is; the terminal surface uses the terminal theme (5.8).
 */
object Palette {
    val Crimson = Color(Brand.PALETTE_CRIMSON)
    val CrimsonBright = Color(Brand.PALETTE_CRIMSON_BRIGHT)
    val CrimsonDeep = Color(Brand.PALETTE_CRIMSON_DEEP)
    val Ink = Color(Brand.PALETTE_INK)
    val Ink1 = Color(Brand.PALETTE_INK1)
    val Ink2 = Color(Brand.PALETTE_INK2)
    val Ink3 = Color(Brand.PALETTE_INK3)
    val Ink4 = Color(Brand.PALETTE_INK4)
    val Chalk = Color(Brand.PALETTE_CHALK)
    val ChalkDim = Color(Brand.PALETTE_CHALK_DIM)
}

/*
 * Contrast (WCAG AA, 14.4), relative luminance computed from the palette:
 *   chalk on ink 17.9:1, chalkDim on ink 8.3:1, crimsonBright on ink 4.6:1 (text and controls),
 *   ink on crimsonBright 4.6:1 (filled buttons), chalk on crimsonDeep 9.7:1 (containers).
 * Plain crimson on black is 2.9:1, so it is used only for non-text marks (borders, glow).
 */
private val AppColors = darkColorScheme(
    primary = Palette.CrimsonBright,
    onPrimary = Palette.Ink,
    primaryContainer = Palette.CrimsonDeep,
    onPrimaryContainer = Palette.Chalk,
    inversePrimary = Palette.Crimson,
    secondary = Palette.CrimsonBright,
    onSecondary = Palette.Ink,
    secondaryContainer = Palette.Ink4,
    onSecondaryContainer = Palette.Chalk,
    tertiary = Palette.ChalkDim,
    onTertiary = Palette.Ink,
    background = Palette.Ink,
    onBackground = Palette.Chalk,
    surface = Palette.Ink,
    onSurface = Palette.Chalk,
    surfaceVariant = Palette.Ink3,
    onSurfaceVariant = Palette.ChalkDim,
    surfaceTint = Palette.Ink,
    inverseSurface = Palette.Chalk,
    inverseOnSurface = Palette.Ink,
    error = Palette.CrimsonBright,
    onError = Palette.Ink,
    errorContainer = Palette.CrimsonDeep,
    onErrorContainer = Palette.Chalk,
    outline = Palette.ChalkDim,
    outlineVariant = Palette.Ink4,
    scrim = Palette.Ink,
    surfaceBright = Palette.Ink3,
    surfaceDim = Palette.Ink,
    surfaceContainerLowest = Palette.Ink,
    surfaceContainerLow = Palette.Ink1,
    surfaceContainer = Palette.Ink2,
    surfaceContainerHigh = Palette.Ink3,
    surfaceContainerHighest = Palette.Ink4,
)

/**
 * The app's theme: always the dark brand palette. Text sizes are the Material defaults in
 * `sp`, so they follow the system font size (14.4).
 */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AppColors, typography = Typography(), content = content)
}
