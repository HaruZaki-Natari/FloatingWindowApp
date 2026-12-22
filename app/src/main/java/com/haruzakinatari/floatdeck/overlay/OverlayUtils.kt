package com.haruzakinatari.floatdeck.overlay

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi
import com.haruzakinatari.floatdeck.R
import kotlin.math.roundToInt

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

internal fun Context.dpF(value: Float): Float = value * resources.displayMetrics.density

internal data class ScreenInfo(val width: Int, val height: Int, val topInset: Int, val bottomInset: Int)

internal fun WindowManager.screenInfo(context: Context): ScreenInfo =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val metrics = maximumWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        ScreenInfo(metrics.bounds.width(), metrics.bounds.height(), insets.top, insets.bottom)
    } else {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        defaultDisplay.getRealMetrics(metrics)
        ScreenInfo(metrics.widthPixels, metrics.heightPixels, context.dp(28), context.dp(48))
    }

/** Layout params for an overlay window positioned in absolute screen coordinates. */
internal fun overlayParams(width: Int, height: Int, flags: Int, title: String): WindowManager.LayoutParams =
    WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT,
    ).also { params ->
        params.gravity = Gravity.TOP or Gravity.START
        params.title = title
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            params.fitInsetsTypes = 0
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

internal const val FLAGS_FLOATING = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED

internal fun roundRect(color: Int, radius: Float, strokeColor: Int = Color.TRANSPARENT, strokeWidth: Int = 0) =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (strokeWidth > 0) setStroke(strokeWidth, strokeColor)
    }

internal fun circleRipple(): RippleDrawable {
    val mask = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.WHITE)
    }
    return RippleDrawable(ColorStateList.valueOf(0x40808080), null, mask)
}

internal fun TextView.useDeckFont(weight: Int) {
    val font: Typeface = resources.getFont(R.font.plus_jakarta_sans)
    typeface = font
    fontVariationSettings = "'wght' $weight"
}

/** Registers for the back gesture on Android 13 and newer, where the key event no longer comes. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object BackRegistration {
    fun register(view: View, onBack: () -> Unit): Any {
        val callback = OnBackInvokedCallback { onBack() }
        view.findOnBackInvokedDispatcher()
            ?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        return callback
    }

    fun unregister(view: View, callback: Any) {
        view.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(callback as OnBackInvokedCallback)
    }
}
