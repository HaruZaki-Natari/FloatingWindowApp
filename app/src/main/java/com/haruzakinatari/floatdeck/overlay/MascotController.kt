package com.haruzakinatari.floatdeck.overlay

import android.content.Context
import android.os.PowerManager
import android.view.WindowManager
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.data.SettingsStore

/** A separate, draggable companion. It walks horizontally, not over other windows' contents. */
internal class MascotController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val settings: SettingsStore,
    private val onClick: () -> Unit,
) {
    private val view = MascotView(context)
    private val params = overlayParams(1, 1, FLAGS_FLOATING, "FloatDeck:companion")
    private var attached = false
    private var dragging = false
    private var startX = 0
    private var startY = 0
    private var direction = 1
    private var tickCount = 0
    private val power = context.getSystemService(PowerManager::class.java)
    private val walk = object : Runnable {
        override fun run() {
            if (!attached || !settings.current.mascotWalk || settings.current.reducedMotion) return
            if (!power.isInteractive) {
                view.postDelayed(this, 1000)
                return
            }
            if (!dragging) {
                val screen = windowManager.screenInfo(context)
                val maxX = (screen.width - params.width).coerceAtLeast(0)
                params.x = (params.x + direction * context.dp(1)).coerceIn(0, maxX)
                if (params.x == 0) direction = 1
                if (params.x == maxX) direction = -1
                view.phase = (tickCount++ % 30) * 0.32f
                windowManager.updateViewLayout(view, params)
            }
            view.postDelayed(this, 80)
        }
    }

    fun show() {
        if (attached) return
        view.contentDescription = context.getString(R.string.mascot_description)
        view.setOnClickListener { onClick() }
        view.setOnTouchListener(DragListener(context, onStart = {
            dragging = true
            startX = params.x
            startY = params.y
        }, onDrag = { dx, dy ->
            params.x = startX + dx
            params.y = startY + dy
            fitOnScreen()
            if (attached) windowManager.updateViewLayout(view, params)
        }, onEnd = { dragging = false }))
        setSize()
        val screen = windowManager.screenInfo(context)
        params.x = (screen.width / 2 - params.width / 2).coerceAtLeast(0)
        params.y = (screen.height - screen.bottomInset - params.height - context.dp(16)).coerceAtLeast(screen.topInset)
        windowManager.addView(view, params)
        attached = true
        applySettings()
    }

    fun applySettings() {
        setSize()
        view.style = settings.current.mascotStyle
        fitOnScreen()
        if (attached) windowManager.updateViewLayout(view, params)
        view.removeCallbacks(walk)
        if (attached && settings.current.mascotWalk && !settings.current.reducedMotion) view.postDelayed(walk, 80)
        else view.phase = 0f
    }

    fun setPickerHidden(hidden: Boolean) {
        if (!attached) return
        params.alpha = if (hidden) 0f else 1f
        params.flags = if (hidden) params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            else params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        windowManager.updateViewLayout(view, params)
    }

    fun onScreenChanged() {
        if (!attached) return
        fitOnScreen()
        windowManager.updateViewLayout(view, params)
    }

    fun raise() {
        if (!attached || dragging) return
        windowManager.removeViewImmediate(view)
        windowManager.addView(view, params)
    }

    fun remove() {
        view.removeCallbacks(walk)
        if (!attached) return
        attached = false
        windowManager.removeViewImmediate(view)
    }

    private fun setSize() {
        val size = context.dp(settings.current.mascotSize.dp + 20)
        params.width = size
        params.height = size
    }

    private fun fitOnScreen() {
        val screen = windowManager.screenInfo(context)
        params.x = params.x.coerceIn(0, (screen.width - params.width).coerceAtLeast(0))
        val top = screen.topInset
        val bottom = (screen.height - screen.bottomInset - params.height).coerceAtLeast(top)
        params.y = params.y.coerceIn(top, bottom)
    }
}
