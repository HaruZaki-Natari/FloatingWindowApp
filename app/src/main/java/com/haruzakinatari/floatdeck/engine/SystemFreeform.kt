package com.haruzakinatari.floatdeck.engine

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.provider.Settings

/** Uses the phone's own freeform / pop-up window support. */
object SystemFreeform {

    /** `WindowConfiguration.WINDOWING_MODE_FREEFORM`; hidden in the SDK but stable since Android 7. */
    private const val WINDOWING_MODE_FREEFORM = 5
    private const val KEY_WINDOWING_MODE = "android.activity.windowingMode"

    fun isSupported(context: Context): Boolean {
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)) return true
        if (Settings.Global.getInt(context.contentResolver, "enable_freeform_support", 0) != 0) return true
        // One UI ships "pop-up view", which honours freeform launches out of the box.
        return Build.MANUFACTURER.equals("samsung", ignoreCase = true)
    }

    fun launch(context: Context, component: ComponentName, bounds: Rect) {
        val options = ActivityOptions.makeBasic().setLaunchBounds(bounds).toBundle()
        options.putInt(KEY_WINDOWING_MODE, WINDOWING_MODE_FREEFORM)
        context.startActivity(launcherIntent(component), options)
    }
}

fun launcherIntent(component: ComponentName): Intent =
    Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
