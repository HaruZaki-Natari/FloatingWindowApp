package com.haruzakinatari.floatdeck.engine

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.net.Uri
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.widget.Toast
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.data.AppEntry
import com.haruzakinatari.floatdeck.floatDeck
import com.haruzakinatari.floatdeck.integration.OpenBubbleActivity
import com.haruzakinatari.floatdeck.overlay.FloatingService

enum class LaunchResult { OPENED, NEEDS_OVERLAY, NEEDS_ENGINE, FAILED }

/** Single entry point for "open this app in a floating window". */
object Launcher {

    private var systemCascade = 0

    fun currentEngine(context: Context): Engine? {
        val deck = context.floatDeck
        deck.shizuku.refresh()
        return resolveEngine(
            choice = deck.settings.current.engine,
            shizukuReady = deck.shizuku.state.value == ShizukuState.READY,
            systemSupported = SystemFreeform.isSupported(context),
            bubblesReady = AppBubbles.state(context) == BubbleState.READY,
        )
    }

    fun openFloating(context: Context, app: AppEntry): LaunchResult {
        val result = when (currentEngine(context)) {
            Engine.SHIZUKU ->
                if (Settings.canDrawOverlays(context)) {
                    FloatingService.openWindow(context, app.key)
                    LaunchResult.OPENED
                } else {
                    LaunchResult.NEEDS_OVERLAY
                }

            Engine.SYSTEM -> openSystemWindow(context, app)
            Engine.BUBBLES -> {
                context.startActivity(OpenBubbleActivity.intent(context, app.component))
                LaunchResult.OPENED
            }

            null -> LaunchResult.NEEDS_ENGINE
        }
        when (result) {
            LaunchResult.NEEDS_OVERLAY -> toast(context, context.getString(R.string.toast_need_overlay))
            LaunchResult.NEEDS_ENGINE -> toast(context, context.getString(R.string.toast_need_engine))
            LaunchResult.FAILED -> toast(context, context.getString(R.string.toast_launch_failed, app.label))
            LaunchResult.OPENED -> Unit
        }
        return result
    }

    fun openNormally(context: Context, component: ComponentName) {
        try {
            context.startActivity(launcherIntent(component))
        } catch (e: ActivityNotFoundException) {
            Log.w("FloatDeck", "Activity not found: $component", e)
        } catch (e: SecurityException) {
            Log.w("FloatDeck", "Not allowed to start: $component", e)
        }
    }

    fun openAppInfo(context: Context, packageName: String) {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun openSystemWindow(context: Context, app: AppEntry): LaunchResult {
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        val density = metrics.density
        val bounds = WindowGeometry.defaultBounds(
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
            widthFraction = context.floatDeck.settings.current.windowSize.widthFraction,
            index = systemCascade++,
            topInset = (32 * density).toInt(),
            cascadeStep = (24 * density).toInt(),
        )
        return try {
            SystemFreeform.launch(
                context,
                app.component,
                Rect(bounds.x, bounds.y, bounds.x + bounds.width, bounds.y + bounds.height),
            )
            LaunchResult.OPENED
        } catch (e: ActivityNotFoundException) {
            Log.w("FloatDeck", "Activity not found: ${app.component}", e)
            LaunchResult.FAILED
        } catch (e: SecurityException) {
            Log.w("FloatDeck", "Not allowed to start: ${app.component}", e)
            LaunchResult.FAILED
        }
    }

    private fun toast(context: Context, text: String) {
        Toast.makeText(context.applicationContext, text, Toast.LENGTH_SHORT).show()
    }
}
