package com.haruzakinatari.floatdeck.integration

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import com.haruzakinatari.floatdeck.MainActivity
import com.haruzakinatari.floatdeck.floatDeck
import com.haruzakinatari.floatdeck.overlay.FloatingService

/** Starting the service from a visible activity is allowed on every Android version. */
class ToggleBubbleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(this, MainActivity::class.java))
        } else {
            floatDeck.settings.update { it.copy(bubbleEnabled = !it.bubbleEnabled) }
            FloatingService.sync(this)
        }
        finish()
    }
}
