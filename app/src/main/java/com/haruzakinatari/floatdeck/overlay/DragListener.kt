package com.haruzakinatari.floatdeck.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Distinguishes a tap from a drag using raw screen coordinates, so the window may move under the finger. */
internal class DragListener(
    context: Context,
    private val onStart: () -> Unit,
    private val onDrag: (dx: Int, dy: Int) -> Unit,
    private val onEnd: (dragged: Boolean) -> Unit,
    private val onLongPress: (() -> Unit)? = null,
) : View.OnTouchListener {

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var longPressed = false
    private var pendingLongPress: Runnable? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                dragging = false
                longPressed = false
                view.isPressed = true
                onStart()
                onLongPress?.let { action ->
                    pendingLongPress = Runnable {
                        longPressed = true
                        view.isPressed = false
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        action()
                    }.also { view.postDelayed(it, ViewConfiguration.getLongPressTimeout().toLong()) }
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragging && !longPressed && hypot(dx, dy) > slop) {
                    dragging = true
                    view.isPressed = false
                    pendingLongPress?.let(view::removeCallbacks)
                }
                if (dragging) onDrag(dx.roundToInt(), dy.roundToInt())
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                view.isPressed = false
                pendingLongPress?.let(view::removeCallbacks)
                pendingLongPress = null
                if (longPressed) return true
                onEnd(dragging)
                if (!dragging && event.actionMasked == MotionEvent.ACTION_UP) view.performClick()
            }
        }
        return true
    }
}
