package com.haruzakinatari.floatdeck.integration

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import com.haruzakinatari.floatdeck.floatDeck
import com.haruzakinatari.floatdeck.overlay.FloatingService

/** Brings the bubble back after a reboot (if enabled) or after an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val booted = intent.action == Intent.ACTION_BOOT_COMPLETED
        if (!booted && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val settings = context.floatDeck.settings
        Log.i(
            "FloatDeck",
            "${intent.action}: start after reboot=${settings.current.startOnBoot}, bubble=${settings.current.bubbleEnabled}",
        )
        if (booted && !settings.current.startOnBoot) {
            settings.update { it.copy(bubbleEnabled = false, mascotEnabled = false) }
            return
        }
        if ((settings.current.bubbleEnabled || settings.current.mascotEnabled) && Settings.canDrawOverlays(context)) {
            FloatingService.sync(context)
        }
    }
}
