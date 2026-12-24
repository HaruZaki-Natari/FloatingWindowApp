package com.haruzakinatari.floatdeck

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.webkit.WebSettings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.toArgb
import com.haruzakinatari.floatdeck.overlay.FloatingService
import com.haruzakinatari.floatdeck.ui.FloatDeckRoot
import com.haruzakinatari.floatdeck.ui.theme.DeckColors
import com.haruzakinatari.floatdeck.ui.theme.FloatDeckTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        applySystemBars(DeckColors.palette.isLight)
        super.onCreate(savedInstanceState)
        // Holding the Quick Settings tile reaches us as "tile preferences"; ours is the panel.
        if (intent?.action == "android.service.quicksettings.action.QS_TILE_PREFERENCES" &&
            Settings.canDrawOverlays(this)
        ) {
            FloatingService.showPanel(this)
            finish()
            return
        }
        setContent {
            val light = DeckColors.palette.isLight
            val background = DeckColors.Background
            DisposableEffect(light, background) {
                applySystemBars(light)
                window.setBackgroundDrawable(ColorDrawable(background.toArgb()))
                onDispose { }
            }
            FloatDeckTheme {
                FloatDeckRoot(floatDeck)
            }
        }
        // Loading the web engine takes the longest part of opening the first web window.
        Looper.myQueue().addIdleHandler {
            runCatching { WebSettings.getDefaultUserAgent(applicationContext) }
            false
        }
    }

    private fun applySystemBars(light: Boolean) {
        val bars = if (light) {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        } else {
            SystemBarStyle.dark(Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
    }
}
