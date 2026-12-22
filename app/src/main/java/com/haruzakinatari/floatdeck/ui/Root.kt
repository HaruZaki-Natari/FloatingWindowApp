package com.haruzakinatari.floatdeck.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import com.haruzakinatari.floatdeck.FloatDeckApp
import com.haruzakinatari.floatdeck.ui.theme.DeckColors

private enum class Screen { HOME, SETTINGS, ENGINE }

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FloatDeckRoot(deck: FloatDeckApp) {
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
            },
    ) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val enter = slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = 500f)) {
                    if (forward) it / 5 else -it / 5
                } + fadeIn(tween(200))
                enter togetherWith fadeOut(tween(100))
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
