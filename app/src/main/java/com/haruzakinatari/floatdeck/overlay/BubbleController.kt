package com.haruzakinatari.floatdeck.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.data.BubblePosition
import com.haruzakinatari.floatdeck.data.BubbleLongPress
import com.haruzakinatari.floatdeck.data.SettingsStore
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The draggable launcher bubble: snaps to an edge, fades when idle, drag to the X to dismiss. */
internal class BubbleController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val settings: SettingsStore,
    private val onClick: () -> Unit,
    private val onTranslate: () -> Unit,
    private val onDismiss: () -> Unit,
) {
    private val view = BubbleView(context)
    private val params = overlayParams(view.viewSize, view.viewSize, FLAGS_FLOATING, "FloatDeck:bubble")
    private val dismissTarget = DismissTargetView(context)
    private val dismissParams = overlayParams(
        context.dp(84),
        context.dp(84),
        FLAGS_FLOATING or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        "FloatDeck:dismiss",
    )
    private var snapAnimator: ValueAnimator? = null
    private var attached = false
    private var dragging = false
    private var overDismiss = false
    private var startX = 0
    private var startY = 0

    /** The screen the bubble was last placed on. */
    private var placedOn: ScreenInfo? = null

    private val fade = Runnable {
        view.animate().alpha(settings.current.bubbleIdleAlpha).setDuration(400).start()
    }

    fun show() {
        if (attached) return
        applySize()
        view.style = settings.current.bubbleStyle
        val screen = windowManager.screenInfo(context)
        placedOn = screen
        val position = settings.bubblePosition
        params.x = edgeX(position.onRight, screen)
        params.y = clampY((position.yFraction * screen.height).roundToInt(), screen)
        view.contentDescription = context.getString(R.string.bubble_description)
        view.setOnClickListener {
            wake()
            onClick()
        }
        installTouchListener()
        view.scaleX = 0.4f
        view.scaleY = 0.4f
        view.alpha = 0f
        // Added first so it stays underneath the bubble. While GONE it has no surface, so it
        // never blocks touches.
        dismissTarget.visibility = View.GONE
        windowManager.addView(dismissTarget, dismissParams)
        windowManager.addView(view, params)
        attached = true
        view.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(280).setInterpolator(OvershootInterpolator(2f)).start()
        scheduleFade()
    }

    private fun installTouchListener() {
        view.setOnTouchListener(
            DragListener(
                context,
                onStart = {
                    snapAnimator?.cancel()
                    wake()
                    startX = params.x
                    startY = params.y
                    view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
                },
                onDrag = ::drag,
                onEnd = ::release,
                onLongPress = if (settings.current.bubbleLongPress == BubbleLongPress.TRANSLATE) {
                    {
                        view.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                        scheduleFade()
                        onTranslate()
                    }
                } else null,
            ),
        )
    }

    fun remove() {
        view.removeCallbacks(fade)
        snapAnimator?.cancel()
        dismissTarget.animate().cancel()
        if (attached) {
            windowManager.removeView(view)
            windowManager.removeView(dismissTarget)
            attached = false
        }
    }

    /** Re-adds the bubble so it stays above windows that were opened after it. */
    fun raise() {
        if (!attached || dragging) return
        windowManager.removeViewImmediate(view)
        windowManager.removeViewImmediate(dismissTarget)
        windowManager.addView(dismissTarget, dismissParams)
        windowManager.addView(view, params)
    }

    fun setPickerHidden(hidden: Boolean) {
        if (!attached) return
        params.alpha = if (hidden) 0f else 1f
        params.flags = if (hidden) params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            else params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        update()
    }

    fun restyle() = view.restyle()

    fun applySettings() {
        applySize()
        view.style = settings.current.bubbleStyle
        installTouchListener()
        if (attached) {
            val screen = windowManager.screenInfo(context)
            params.x = edgeX(settings.bubblePosition.onRight, screen)
            update()
            scheduleFade()
        }
    }

    fun onScreenChanged() {
        if (!attached || dragging) return
        val screen = windowManager.screenInfo(context)
        if (screen == placedOn) return
        placedOn = screen
        snapAnimator?.cancel()
        val position = settings.bubblePosition
        params.x = edgeX(position.onRight, screen)
        params.y = clampY((position.yFraction * screen.height).roundToInt(), screen)
        update()
    }

    private fun applySize() {
        view.diameter = context.dp(settings.current.bubbleSize.dp)
        params.width = view.viewSize
        params.height = view.viewSize
    }

    private fun wake() {
        view.removeCallbacks(fade)
        view.animate().cancel()
        view.alpha = 1f
        scheduleFade()
    }

    private fun scheduleFade() {
        view.removeCallbacks(fade)
        view.postDelayed(fade, IDLE_DELAY_MS)
    }

    private fun drag(dx: Int, dy: Int) {
        view.removeCallbacks(fade)
        if (!dragging) {
            dragging = true
            showDismissTarget()
        }
        val x = startX + dx
        val y = startY + dy
        val targetX = dismissParams.x + dismissParams.width / 2
        val targetY = dismissParams.y + dismissParams.height / 2
        val near = hypot(
            (x + view.viewSize / 2 - targetX).toFloat(),
            (y + view.viewSize / 2 - targetY).toFloat(),
        ) < context.dp(84)
        if (near != overDismiss) {
            overDismiss = near
            dismissTarget.setActive(near)
            if (near) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
        if (near) {
            params.x = targetX - view.viewSize / 2
            params.y = targetY - view.viewSize / 2
        } else {
            params.x = x
            params.y = y
        }
        update()
    }

    private fun release(dragged: Boolean) {
        view.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
        dragging = false
        if (dragged) hideDismissTarget()
        if (!dragged) {
            scheduleFade()
            return
        }
        if (overDismiss) {
            overDismiss = false
            onDismiss()
            return
        }
        snapToEdge()
    }

    private fun snapToEdge() {
        val screen = windowManager.screenInfo(context)
        val onRight = params.x + view.viewSize / 2 > screen.width / 2
        val fromX = params.x
        val toX = edgeX(onRight, screen)
        val y = clampY(params.y, screen)
        settings.bubblePosition = BubblePosition(onRight, y.toFloat() / screen.height)
        params.y = y
        snapAnimator = ValueAnimator.ofInt(fromX, toX).apply {
            duration = 360
            interpolator = OvershootInterpolator(1.4f)
            addUpdateListener {
                params.x = it.animatedValue as Int
                update()
            }
            start()
        }
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        scheduleFade()
    }

    private fun edgeX(onRight: Boolean, screen: ScreenInfo): Int {
        val margin = context.dp(4)
        return if (onRight) screen.width - view.viewSize + view.shadowInset - margin else margin - view.shadowInset
    }

    private fun clampY(y: Int, screen: ScreenInfo): Int =
        y.coerceIn(screen.topInset, maxOf(screen.topInset, screen.height - screen.bottomInset - view.viewSize))

    private fun update() {
        if (attached) windowManager.updateViewLayout(view, params)
    }

    private fun showDismissTarget() {
        val screen = windowManager.screenInfo(context)
        dismissParams.x = (screen.width - dismissParams.width) / 2
        dismissParams.y = screen.height - screen.bottomInset - dismissParams.height - context.dp(28)
        windowManager.updateViewLayout(dismissTarget, dismissParams)
        dismissTarget.animate().cancel()
        dismissTarget.setActive(false)
        dismissTarget.visibility = View.VISIBLE
        dismissTarget.alpha = 0f
        dismissTarget.translationY = context.dpF(40f)
        dismissTarget.animate().alpha(1f).translationY(0f)
            .setDuration(200).setInterpolator(DecelerateInterpolator()).start()
    }

    private fun hideDismissTarget() {
        dismissTarget.animate().alpha(0f).translationY(context.dpF(30f)).setDuration(160)
            .withEndAction { if (!dragging) dismissTarget.visibility = View.GONE }
            .start()
    }

    private companion object {
        const val IDLE_DELAY_MS = 2800L
    }
}

private class DismissTargetView(context: Context) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC11131C.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dpF(1.5f)
        color = 0x55FFFFFF
    }
    private val icon = context.getDrawable(R.drawable.ic_close)!!.mutate()
    private var active = false

    fun setActive(value: Boolean) {
        active = value
        fill.color = if (value) 0xE6E5484D.toInt() else 0xCC11131C.toInt()
        animate().scaleX(if (value) 1.15f else 1f).scaleY(if (value) 1.15f else 1f).setDuration(140).start()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val c = width / 2f
        val radius = width * 0.36f
        canvas.drawCircle(c, c, radius, fill)
        if (!active) canvas.drawCircle(c, c, radius, ring)
        val half = context.dp(13)
        icon.setBounds((c - half).toInt(), (c - half).toInt(), (c + half).toInt(), (c + half).toInt())
        icon.draw(canvas)
    }
}
