package com.haruzakinatari.floatdeck.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.haruzakinatari.floatdeck.R

/**
 * The current theme's colours. Compose screens redraw when the theme changes; the windows drawn
 * over other apps are restyled by the service.
 */
object DeckColors {
    var theme by mutableStateOf(DeckThemeId.NEBULA)
        private set
    var palette by mutableStateOf(DeckThemeId.NEBULA.palette)
        private set

    fun select(id: DeckThemeId) {
        if (id == theme) return
        theme = id
        palette = id.palette
    }

    val Background get() = palette.background
    val Surface get() = palette.surface
    val SurfaceHigh get() = palette.surfaceHigh
    val Outline get() = palette.outline
    val Primary get() = palette.primary
    val Accent get() = palette.accent
    val Success get() = palette.success
    val Warning get() = palette.warning
    val OnSurface get() = palette.onSurface
    val Muted get() = palette.muted
    val BrandStops get() = palette.brand

    fun brandBrush(start: Offset = Offset.Zero, end: Offset = Offset.Infinite) =
        Brush.linearGradient(BrandStops, start = start, end = end)
}

@OptIn(ExperimentalTextApi::class)
private fun jakarta(weight: FontWeight) = Font(
    resId = R.font.plus_jakarta_sans,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

val DeckFont = FontFamily(
    jakarta(FontWeight.Normal),
    jakarta(FontWeight.Medium),
    jakarta(FontWeight.SemiBold),
    jakarta(FontWeight.Bold),
    jakarta(FontWeight.ExtraBold),
)

private fun TextStyle.deck(weight: FontWeight? = null) =
    copy(fontFamily = DeckFont, fontWeight = weight ?: fontWeight)

private val DeckTypography = Typography().let { base ->
    Typography(
        displayLarge = base.displayLarge.deck(),
        displayMedium = base.displayMedium.deck(),
        displaySmall = base.displaySmall.deck(FontWeight.ExtraBold),
        headlineLarge = base.headlineLarge.deck(FontWeight.Bold),
        headlineMedium = base.headlineMedium.deck(FontWeight.Bold),
        headlineSmall = base.headlineSmall.deck(FontWeight.Bold),
        titleLarge = base.titleLarge.deck(FontWeight.Bold),
        titleMedium = base.titleMedium.deck(FontWeight.SemiBold),
        titleSmall = base.titleSmall.deck(FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.deck(),
        bodyMedium = base.bodyMedium.deck(),
        bodySmall = base.bodySmall.deck(),
        labelLarge = base.labelLarge.deck(FontWeight.SemiBold),
        labelMedium = base.labelMedium.deck(FontWeight.SemiBold),
        labelSmall = base.labelSmall.deck(FontWeight.Medium),
    )
}

private fun colorScheme(palette: DeckPalette): ColorScheme =
    (if (palette.isLight) lightColorScheme() else darkColorScheme()).copy(
        primary = palette.primary,
        onPrimary = Color.White,
        secondary = palette.accent,
        background = palette.background,
        onBackground = palette.onSurface,
        surface = palette.surface,
        onSurface = palette.onSurface,
        surfaceVariant = palette.surfaceHigh,
        onSurfaceVariant = palette.muted,
        surfaceContainer = palette.surfaceHigh,
        surfaceContainerHigh = palette.surfaceHigh,
        surfaceContainerHighest = palette.surfaceHigh,
        outline = palette.muted.copy(alpha = 0.55f),
        outlineVariant = palette.outline,
    )

@Composable
fun FloatDeckTheme(content: @Composable () -> Unit) {
    val palette = DeckColors.palette
    val scheme = remember(palette) { colorScheme(palette) }
    MaterialTheme(colorScheme = scheme, typography = DeckTypography, content = content)
}
