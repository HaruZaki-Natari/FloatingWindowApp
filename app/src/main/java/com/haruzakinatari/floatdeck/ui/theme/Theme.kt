package com.haruzakinatari.floatdeck.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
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

object DeckColors {
    val Background = Color(0xFF0B0D13)
    val Surface = Color(0xFF141722)
    val SurfaceHigh = Color(0xFF1C2030)
    val Outline = Color(0x1AFFFFFF)
    val Primary = Color(0xFF8B7CFF)
    val Accent = Color(0xFF4FD8EB)
    val Success = Color(0xFF5EE6A8)
    val Warning = Color(0xFFFFC46B)
    val OnSurface = Color(0xFFF1F2F8)
    val Muted = Color(0xFF9DA3B8)

    val BrandStops = listOf(Color(0xFF8B5CF6), Color(0xFF5B7CFA), Color(0xFF22C7E8))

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

private val DeckColorScheme = darkColorScheme(
    primary = DeckColors.Primary,
    onPrimary = Color.White,
    secondary = DeckColors.Accent,
    background = DeckColors.Background,
    onBackground = DeckColors.OnSurface,
    surface = DeckColors.Surface,
    onSurface = DeckColors.OnSurface,
    surfaceVariant = DeckColors.SurfaceHigh,
    onSurfaceVariant = DeckColors.Muted,
    surfaceContainer = DeckColors.SurfaceHigh,
    surfaceContainerHigh = DeckColors.SurfaceHigh,
    surfaceContainerHighest = DeckColors.SurfaceHigh,
    outline = Color(0xFF3A4054),
    outlineVariant = Color(0xFF2A2F3F),
)

@Composable
fun FloatDeckTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DeckColorScheme, typography = DeckTypography, content = content)
}
