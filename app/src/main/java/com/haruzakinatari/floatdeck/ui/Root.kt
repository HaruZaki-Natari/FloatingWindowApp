package com.haruzakinatari.floatdeck.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import com.haruzakinatari.floatdeck.FloatDeckApp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.haruzakinatari.floatdeck.ui.theme.DeckThemeId
import com.haruzakinatari.floatdeck.ui.theme.DeckColors

private enum class Screen { HOME, SETTINGS, ENGINE }

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FloatDeckRoot(deck: FloatDeckApp) {
    val settings by deck.settings.state.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var engineReturnsTo by rememberSaveable { mutableStateOf(Screen.HOME) }

    fun openEngine(from: Screen) {
        engineReturnsTo = from
        screen = Screen.ENGINE
    }

    fun back() {
        screen = if (screen == Screen.ENGINE) engineReturnsTo else Screen.HOME
    }

    BackHandler(enabled = screen != Screen.HOME, onBack = ::back)

    Box(
        Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .background(DeckColors.Background)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(DeckColors.Primary.copy(alpha = 0.2f), Color.Transparent),
                        center = Offset(size.width * 0.15f, 0f),
                        radius = size.width * 0.95f,
                    ),
                )
                drawRect(
                    Brush.radialGradient(
                        listOf(DeckColors.Accent.copy(alpha = 0.1f), Color.Transparent),
                        center = Offset(size.width, size.height * 0.18f),
                        radius = size.width * 0.7f,
                    ),
                )
                if (settings.celestialBackground && settings.theme in setOf(
                        DeckThemeId.GALAXY, DeckThemeId.MOONLIGHT, DeckThemeId.NEBULA, DeckThemeId.STARFALL, DeckThemeId.ECLIPSE,
                    )
                ) {
                    // Deterministic, static stars avoid a permanent animation and battery cost.
                    repeat(45) { i ->
                        val x = ((i * 73 + 17) % 101) / 101f * size.width
                        val y = ((i * 53 + 11) % 103) / 103f * size.height
                        drawCircle(Color.White.copy(alpha = if (i % 7 == 0) 0.55f else 0.22f),
                            radius = if (i % 7 == 0) 1.8.dp.toPx() else 0.8.dp.toPx(), center = Offset(x, y))
                    }
                    if (settings.theme == DeckThemeId.MOONLIGHT) {
                        val center = Offset(size.width * 0.83f, size.height * 0.12f)
                        val radius = size.width * 0.075f
                        drawCircle(Color(0xFFEAE4D3).copy(alpha = 0.7f), radius, center)
                        drawCircle(DeckColors.Background, radius * 0.85f, center + Offset(radius * 0.4f, -radius * 0.25f))
                    }
                }
            },
    ) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val duration = if (settings.reducedMotion) 0 else 220
                val enter = slideInHorizontally(tween(duration)) {
                    if (forward) it / 5 else -it / 5
                } + fadeIn(tween(duration))
                enter togetherWith fadeOut(tween(if (settings.reducedMotion) 0 else 120))
            },
            label = "screen",
        ) { current ->
            when (current) {
                Screen.HOME -> HomeScreen(
                    deck = deck,
                    onOpenSettings = { screen = Screen.SETTINGS },
                    onOpenEngine = { openEngine(Screen.HOME) },
                )

                Screen.SETTINGS -> SettingsScreen(deck, onBack = ::back, onOpenEngine = { openEngine(Screen.SETTINGS) })
                Screen.ENGINE -> EngineScreen(deck, onBack = ::back)
            }
        }
    }
}
