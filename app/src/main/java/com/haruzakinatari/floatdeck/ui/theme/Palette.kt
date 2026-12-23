package com.haruzakinatari.floatdeck.ui.theme

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.haruzakinatari.floatdeck.R

/** Every colour a theme decides, for the app's screens and for the windows drawn over other apps. */
@Immutable
data class DeckPalette(
    val isLight: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    /** Title bars and toolbars of floating windows. */
    val titleBar: Color,
    val outline: Color,
    val primary: Color,
    val accent: Color,
    val success: Color,
    val warning: Color,
    val onSurface: Color,
    val muted: Color,
    /** The gradient of the bubble, the brand mark and the big buttons; white text sits on it. */
    val brand: List<Color>,
)

enum class DeckThemeId(@param:StringRes val label: Int) {
    NEBULA(R.string.theme_nebula),
    OCEAN(R.string.theme_ocean),
    SUNSET(R.string.theme_sunset),
    FOREST(R.string.theme_forest),
    SAKURA(R.string.theme_sakura),
    MIDNIGHT(R.string.theme_midnight),
    DAYLIGHT(R.string.theme_daylight),
    GALAXY(R.string.theme_galaxy),
    MOONLIGHT(R.string.theme_moonlight),
    AURORA(R.string.theme_aurora),
    STARFALL(R.string.theme_starfall),
    ECLIPSE(R.string.theme_eclipse),
    CLOUD(R.string.theme_cloud),
    ;

    val palette: DeckPalette
        get() = when (this) {
            NEBULA -> dark(
                background = 0xFF0B0D13, surface = 0xFF141722, surfaceHigh = 0xFF1C2030, titleBar = 0xFF1A1E2C,
                primary = 0xFF8B7CFF, accent = 0xFF4FD8EB, onSurface = 0xFFF1F2F8, muted = 0xFF9DA3B8,
                brand = listOf(0xFF8B5CF6, 0xFF5B7CFA, 0xFF22C7E8),
            )

            OCEAN -> dark(
                background = 0xFF06121A, surface = 0xFF0D1E29, surfaceHigh = 0xFF152A38, titleBar = 0xFF112634,
                primary = 0xFF1FA8C9, accent = 0xFF5EEAD4, onSurface = 0xFFEAF6FA, muted = 0xFF8EAEC0,
                brand = listOf(0xFF2563EB, 0xFF0891B2, 0xFF0D9488),
            )

            SUNSET -> dark(
                background = 0xFF140B11, surface = 0xFF20131B, surfaceHigh = 0xFF2D1B26, titleBar = 0xFF2A1822,
                primary = 0xFFF4694A, accent = 0xFFFF8FB1, onSurface = 0xFFFFF0EB, muted = 0xFFC5A2A8,
                brand = listOf(0xFFF97316, 0xFFF43F5E, 0xFFC026D3),
            )

            FOREST -> dark(
                background = 0xFF08110C, surface = 0xFF111D16, surfaceHigh = 0xFF1A2A20, titleBar = 0xFF15251B,
                primary = 0xFF22A35A, accent = 0xFFA3E635, onSurface = 0xFFEDF8F0, muted = 0xFF92AD9B,
                brand = listOf(0xFF047857, 0xFF15803D, 0xFF4D7C0F),
            )

            SAKURA -> dark(
                background = 0xFF150D13, surface = 0xFF211620, surfaceHigh = 0xFF2E1F2C, titleBar = 0xFF2B1B28,
                primary = 0xFFE4559F, accent = 0xFFFDA4AF, onSurface = 0xFFFCEFF6, muted = 0xFFC0A3B5,
                brand = listOf(0xFFDB2777, 0xFFEC4899, 0xFFFB7185),
            )

            MIDNIGHT -> dark(
                background = 0xFF000000, surface = 0xFF0D0D0F, surfaceHigh = 0xFF18181B, titleBar = 0xFF000000,
                primary = 0xFF4F7DF3, accent = 0xFF93C5FD, onSurface = 0xFFF4F4F5, muted = 0xFF9A9AA3,
                brand = listOf(0xFF27272A, 0xFF3F3F46, 0xFF64646E),
            )

            GALAXY -> dark(
                background = 0xFF09051B, surface = 0xFF17102C, surfaceHigh = 0xFF251A40, titleBar = 0xFF1E1536,
                primary = 0xFFB399FF, accent = 0xFF70DAFF, onSurface = 0xFFF6F0FF, muted = 0xFFB7A9CB,
                brand = listOf(0xFF713DE0, 0xFFB547B3, 0xFF428EEA),
            )
            MOONLIGHT -> dark(
                background = 0xFF080F1C, surface = 0xFF141E30, surfaceHigh = 0xFF202D43, titleBar = 0xFF19263A,
                primary = 0xFFA6BFFA, accent = 0xFFE3D8AE, onSurface = 0xFFF2F5FF, muted = 0xFFA6B5CA,
                brand = listOf(0xFF4D609B, 0xFF718BC0, 0xFFB6C5DD),
            )
            AURORA -> dark(
                background = 0xFF061415, surface = 0xFF102526, surfaceHigh = 0xFF1A3738, titleBar = 0xFF142E30,
                primary = 0xFF73E2C1, accent = 0xFFA6ACFF, onSurface = 0xFFE8FFF7, muted = 0xFF9ABEB4,
                brand = listOf(0xFF087F8C, 0xFF32AB83, 0xFF6D63C8),
            )
            STARFALL -> dark(
                background = 0xFF0A1029, surface = 0xFF151D3A, surfaceHigh = 0xFF222B4C, titleBar = 0xFF1A2444,
                primary = 0xFF92ADFF, accent = 0xFFFFC6EB, onSurface = 0xFFF2F4FF, muted = 0xFFABB8D7,
                brand = listOf(0xFF4762C4, 0xFF8958C9, 0xFFE77AAF),
            )
            ECLIPSE -> dark(
                background = 0xFF120A0D, surface = 0xFF211419, surfaceHigh = 0xFF332027, titleBar = 0xFF291920,
                primary = 0xFFF4A16E, accent = 0xFFFFD5A6, onSurface = 0xFFFFF0E8, muted = 0xFFC8A7A2,
                brand = listOf(0xFF922F40, 0xFFCE5F41, 0xFFE99C56),
            )
            CLOUD -> DeckPalette(
                isLight = true, background = Color(0xFFF1F6FA), surface = Color(0xFFFFFFFF),
                surfaceHigh = Color(0xFFE3EEF5), titleBar = Color(0xFFFFFFFF), outline = Color(0x1F102535),
                primary = Color(0xFF386C91), accent = Color(0xFF367E83), success = Color(0xFF15803D),
                warning = Color(0xFF9A510B), onSurface = Color(0xFF172A38), muted = Color(0xFF526B7D),
                brand = listOf(Color(0xFF486FB5), Color(0xFF568CA7), Color(0xFF5C9F9D)),
            )
            DAYLIGHT -> DeckPalette(
                isLight = true,
                background = Color(0xFFF3F4F9),
                surface = Color(0xFFFFFFFF),
                surfaceHigh = Color(0xFFE9EBF4),
                titleBar = Color(0xFFFFFFFF),
                outline = Color(0x1F101322),
                primary = Color(0xFF5B55D6),
                accent = Color(0xFF0E7490),
                success = Color(0xFF15803D),
                warning = Color(0xFFB45309),
                onSurface = Color(0xFF171A26),
                muted = Color(0xFF5C6277),
                brand = listOf(Color(0xFF7C5CF0), Color(0xFF4F6FF0), Color(0xFF0C95C4)),
            )
        }
}

private fun dark(
    background: Long,
    surface: Long,
    surfaceHigh: Long,
    titleBar: Long,
    primary: Long,
    accent: Long,
    onSurface: Long,
    muted: Long,
    brand: List<Long>,
) = DeckPalette(
    isLight = false,
    background = Color(background),
    surface = Color(surface),
    surfaceHigh = Color(surfaceHigh),
    titleBar = Color(titleBar),
    outline = Color(0x1AFFFFFF),
    primary = Color(primary),
    accent = Color(accent),
    success = Color(0xFF5EE6A8),
    warning = Color(0xFFFFC46B),
    onSurface = Color(onSurface),
    muted = Color(muted),
    brand = brand.map { Color(it) },
)
