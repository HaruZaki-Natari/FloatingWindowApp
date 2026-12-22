package com.haruzakinatari.floatdeck.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Point
import android.graphics.SurfaceTexture
import android.graphics.drawable.Drawable
import android.os.RemoteException
import android.os.SystemClock
import android.text.TextUtils
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.data.AppEntry
import com.haruzakinatari.floatdeck.engine.Bounds
import com.haruzakinatari.floatdeck.engine.ShizukuManager
import com.haruzakinatari.floatdeck.engine.WindowGeometry
import com.haruzakinatari.floatdeck.shell.IShellService
import com.haruzakinatari.floatdeck.shell.RootTask
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One floating app: a title bar and a [TextureView] that shows a virtual display on which the app
 * runs. Touches on the view are forwarded to that display through Shizuku.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class FloatingWindow(
    private val context: Context,
    private val windowManager: WindowManager,
    val app: AppEntry,
    contentScale: Float,
    initial: Bounds,
    private val shizuku: ShizukuManager,
    private val scope: CoroutineScope,
    private val host: Host,
) {
    interface Host {
        fun isTopWindow(window: FloatingWindow): Boolean
        fun onRaised(window: FloatingWindow)
        fun onClosed(window: FloatingWindow)
        fun minimizedSlot(window: FloatingWindow): Int

        /** The user did something in a window. */
        fun onInteraction()
    }

    private val shadow = context.dp(10)
    private val titleHeight = context.dp(44)
    private val radius = context.dpF(18f)
    private val minWidth = context.dp(200)
    private val minHeight = context.dp(260)
    private val densityDpi = (context.resources.displayMetrics.densityDpi * contentScale).roundToInt()

    private var cardWidth = initial.width
    private var cardHeight = initial.height

    private val params = overlayParams(
        cardWidth + shadow * 2,
        cardHeight + shadow * 2,
        FLAGS_FLOATING,
        "FloatDeck:window:${app.packageName}",
    ).apply {
        x = initial.x - shadow
        y = initial.y - shadow
    }

    private val texture = TextureView(context)
    private val status = TextView(context)
    private val card = LinearLayout(context)
    private val root = FrameLayout(context)

    private var chip: BubbleView? = null
    private var chipParams: WindowManager.LayoutParams? = null

    private var surface: Surface? = null
    private var retainedTexture: SurfaceTexture? = null
    private var reattaching = false
    private var displayId = Display.INVALID_DISPLAY
    private var displayWidth = 0
    private var displayHeight = 0
    private var session: Job? = null
    private var awaitingReturn: Job? = null
    private var movingTasks = false
    private var keyboardTop = 0

    /** Whether the app has made it into the window, and for how many polls it has been missing since. */
    private var appShown = false
    private var missingPolls = 0

    /** Where and how big the user wants the window. A turned screen only gets an adapted copy. */
    private var chosen = initial
    private var screen = windowManager.screenInfo(context)

    /** When the app was last started from scratch for this window, or 0. */
    private var startedAt = 0L

    /** Where the window was before it stepped aside for the keyboard. */
    private var beforeKeyboard: Point? = null

    /** Uniform scale of the whole window, below 1 only while it makes room for the keyboard. */
    private var fit = 1f
    private var hasFrame = false
    private var closed = false

    /** The virtual display the app runs on, or [Display.INVALID_DISPLAY] before it exists. */
    val virtualDisplayId: Int get() = displayId

    var minimized = false
        private set

    fun show() {
        buildViews()
        card.alpha = 0f
        card.scaleX = 0.9f
        card.scaleY = 0.9f
        windowManager.addView(root, params)
        card.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(240).setInterpolator(DecelerateInterpolator(1.8f)).start()
    }

    // region layout

    private fun buildViews() {
        root.setPadding(shadow, shadow, shadow, shadow)
        root.clipChildren = false
        root.clipToPadding = false

        card.orientation = LinearLayout.VERTICAL
        card.background = roundRect(COLOR_SURFACE, radius)
        card.foreground = roundRect(Color.TRANSPARENT, radius, 0x33FFFFFF, context.dp(1))
        card.clipToOutline = true
        card.elevation = context.dpF(8f)

        card.addView(buildTitleBar(), LinearLayout.LayoutParams(MATCH, titleHeight))

        val content = FrameLayout(context)
        content.setBackgroundColor(Color.BLACK)
        content.addView(texture, FrameLayout.LayoutParams(cardWidth, cardHeight - titleHeight))
        setUpStatus(content)
        content.addView(buildResizeGrip(), FrameLayout.LayoutParams(context.dp(30), context.dp(30), Gravity.BOTTOM or Gravity.END))
        card.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))

        root.addView(card, FrameLayout.LayoutParams(MATCH, MATCH))

        // Where the display has nothing to show, show black instead of what is behind the window.
        texture.isOpaque = false
        texture.surfaceTextureListener = textureListener
        texture.setOnTouchListener { view, event ->
            forwardTouch(view, event)
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                view.post { bringToFront() }
                host.onInteraction()
            }
            true
        }
    }

    private fun buildTitleBar(): View {
        val bar = LinearLayout(context)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(context.dp(12), 0, context.dp(4), 0)
        bar.setBackgroundColor(COLOR_TITLE)

        val icon = ImageView(context)
        icon.setImageBitmap(app.icon)
        bar.addView(icon, LinearLayout.LayoutParams(context.dp(20), context.dp(20)))

        val title = TextView(context)
        title.text = app.label
        title.setTextColor(COLOR_ON_SURFACE)
        title.textSize = 13f
        title.maxLines = 1
        title.ellipsize = TextUtils.TruncateAt.END
        title.useDeckFont(600)
        title.setPadding(context.dp(8), 0, context.dp(4), 0)
        bar.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))

        bar.addView(titleButton(R.drawable.ic_back, R.string.action_back) { pressBack() })
        bar.addView(titleButton(R.drawable.ic_minimize, R.string.action_minimize) { minimize() })
        bar.addView(titleButton(R.drawable.ic_maximize, R.string.action_maximize) { maximize() })
        bar.addView(titleButton(R.drawable.ic_close, R.string.action_close) { close() })

        var startX = 0
        var startY = 0
        bar.setOnTouchListener(
            DragListener(
                context,
                onStart = {
                    startX = params.x
                    startY = params.y
                },
                onDrag = { dx, dy ->
                    // Where the user puts it wins over where it was before the keyboard.
                    beforeKeyboard = null
                    moveTo(startX + dx, startY + dy)
                    chosen = chosen.copy(x = params.x + shadow, y = params.y + shadow)
                },
                onEnd = { bar.post { bringToFront() } },
            ),
        )
        return bar
    }

    private fun titleButton(iconRes: Int, labelRes: Int, onClick: () -> Unit): ImageView {
        val button = ImageView(context)
        button.setImageResource(iconRes)
        button.imageTintList = ColorStateList.valueOf(COLOR_ON_SURFACE)
        button.scaleType = ImageView.ScaleType.CENTER_INSIDE
        button.setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
        button.background = circleRipple()
        button.contentDescription = context.getString(labelRes)
        button.layoutParams = LinearLayout.LayoutParams(context.dp(34), context.dp(34))
        button.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onClick()
        }
        return button
    }

    private fun setUpStatus(content: FrameLayout) {
        status.text = context.getString(R.string.window_loading)
        status.setTextColor(COLOR_MUTED)
        status.textSize = 13f
        status.gravity = Gravity.CENTER
        status.useDeckFont(500)
        status.setPadding(context.dp(20), context.dp(20), context.dp(20), context.dp(20))
        content.addView(status, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun buildResizeGrip(): View {
        val grip = ImageView(context)
        grip.setImageDrawable(ResizeGripDrawable(context))
        grip.contentDescription = context.getString(R.string.action_resize)
        var startWidth = 0
        var startHeight = 0
        grip.setOnTouchListener(
            DragListener(
                context,
                onStart = {
                    startWidth = cardWidth
                    startHeight = cardHeight
                },
                onDrag = { dx, dy ->
                    beforeKeyboard = null
                    applyFit(1f)
                    previewResize(startWidth + dx, startHeight + dy)
                },
                onEnd = { dragged ->
                    if (dragged) {
                        commitResize()
                        chosen = Bounds(params.x + shadow, params.y + shadow, cardWidth, cardHeight)
                    }
                },
            ),
        )
        return grip
    }

    // endregion

    // region window management

    private fun moveTo(x: Int, y: Int) {
        val screen = windowManager.screenInfo(context)
        val clamped = WindowGeometry.clampPosition(
            Bounds(x + shadow, y + shadow, cardWidth, cardHeight),
            screen.width,
            screen.height,
            screen.topInset,
            context.dp(96),
        )
        params.x = clamped.x - shadow
        params.y = clamped.y - shadow
        update()
    }

    private fun previewResize(width: Int, height: Int) {
        val screen = windowManager.screenInfo(context)
        val (w, h) = WindowGeometry.clampSize(width, height, screen.width, screen.height, minWidth, minHeight, screen.topInset)
        cardWidth = w
        cardHeight = h
        params.width = w + shadow * 2
        params.height = h + shadow * 2
        // Stretch the current frame while dragging; the app is re-laid out once on release.
        texture.pivotX = 0f
        texture.pivotY = 0f
        texture.scaleX = w / texture.width.coerceAtLeast(1).toFloat()
        texture.scaleY = (h - titleHeight) / texture.height.coerceAtLeast(1).toFloat()
        update()
    }

    private fun commitResize() {
        texture.scaleX = 1f
        texture.scaleY = 1f
        texture.layoutParams = FrameLayout.LayoutParams(cardWidth, cardHeight - titleHeight)
    }

    fun bringToFront() {
        if (closed || minimized || host.isTopWindow(this)) return
        reattaching = true
        windowManager.removeViewImmediate(root)
        windowManager.addView(root, params)
        retainedTexture?.let { texture.setSurfaceTexture(it) }
        retainedTexture = null
        reattaching = false
        host.onRaised(this)
    }

    /** Hides the window but keeps the app running; a small chip brings it back. */
    fun minimize() {
        if (minimized || closed) return
        endKeyboardFit()
        keyboardTop = 0
        minimized = true
        card.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(180)
            .withEndAction {
                if (!minimized || closed) return@withEndAction
                params.alpha = 0f
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                update()
                showChip()
            }
            .start()
    }

    fun restore() {
        if (!minimized || closed) return
        minimized = false
        removeChip()
        params.alpha = 1f
        params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        update()
        card.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(220).setInterpolator(DecelerateInterpolator(1.8f)).start()
        bringToFront()
    }

    /**
     * Overlays are drawn above the keyboard, so make room while it is open: move up, and shrink if
     * that is not enough. The virtual display keeps its size, because resizing it could restart the
     * app and close the keyboard.
     */
    fun onKeyboard(top: Int) {
        if (top == keyboardTop || closed || minimized) return
        keyboardTop = top
        if (top > 0) fitAbove(top) else endKeyboardFit()
    }

    private fun fitAbove(limit: Int) {
        val home = beforeKeyboard ?: Point(params.x, params.y)
        val topInset = windowManager.screenInfo(context).topInset
        val scale = ((limit - topInset) / cardHeight.toFloat()).coerceIn(MIN_FIT, 1f)
        val y = (home.y + shadow).coerceAtMost(limit - (cardHeight * scale).roundToInt()).coerceAtLeast(topInset)
        if (scale == 1f && y == home.y + shadow) {
            endKeyboardFit()
            return
        }
        beforeKeyboard = home
        applyFit(scale)
        params.x = home.x + (cardWidth - (cardWidth * scale).roundToInt()) / 2
        params.y = y - shadow
        update()
    }

    /** Puts the window back the way it was before the keyboard opened. */
    private fun endKeyboardFit() {
        applyFit(1f)
        beforeKeyboard?.let {
            params.x = it.x
            params.y = it.y
        }
        beforeKeyboard = null
        update()
    }

    private fun applyFit(scale: Float) {
        if (scale == fit) return
        fit = scale
        card.animate().cancel()
        card.alpha = 1f
        // The card keeps its layout size, so the app is not resized, and is only drawn smaller.
        card.layoutParams = if (scale < 1f) {
            FrameLayout.LayoutParams(cardWidth, cardHeight)
        } else {
            FrameLayout.LayoutParams(MATCH, MATCH)
        }
        card.pivotX = 0f
        card.pivotY = 0f
        card.scaleX = scale
        card.scaleY = scale
        if (scale == 1f) card.resetPivot()
        params.width = (cardWidth * scale).roundToInt() + shadow * 2
        params.height = (cardHeight * scale).roundToInt() + shadow * 2
    }

    /** Keeps the whole window on a turned screen, and puts it back when the screen turns back. */
    fun onScreenChanged() {
        val now = windowManager.screenInfo(context)
        if (now == screen) return
        screen = now
        Log.i(TAG, "Fitting ${app.packageName} to a ${now.width}x${now.height} screen")
        endKeyboardFit()
        keyboardTop = 0
        val bottom = now.height - now.bottomInset
        val (w, h) = WindowGeometry.clampSize(chosen.width, chosen.height, now.width, bottom, minWidth, minHeight, now.topInset)
        if (w != cardWidth || h != cardHeight) {
            previewResize(w, h)
            commitResize()
        }
        val placed = WindowGeometry.fitOnScreen(Bounds(chosen.x, chosen.y, w, h), now.width, bottom, now.topInset)
        params.x = placed.x - shadow
        params.y = placed.y - shadow
        update()
        chipParams?.let { positionChip(it) }
    }

    fun raiseChip() {
        val view = chip ?: return
        windowManager.removeViewImmediate(view)
        windowManager.addView(view, chipParams)
    }

    private fun showChip() {
        if (chip != null) return
        val view = BubbleView(context, app.icon)
        view.diameter = context.dp(46)
        view.contentDescription = app.label
        val viewParams = overlayParams(view.viewSize, view.viewSize, FLAGS_FLOATING, "FloatDeck:chip:${app.packageName}")
        chip = view
        chipParams = viewParams
        positionChip(viewParams)
        view.setOnClickListener { restore() }
        var startX = 0
        var startY = 0
        val drag = DragListener(
            context,
            onStart = {
                startX = viewParams.x
                startY = viewParams.y
            },
            onDrag = { dx, dy ->
                viewParams.x = startX + dx
                viewParams.y = startY + dy
                windowManager.updateViewLayout(view, viewParams)
            },
            onEnd = {},
            onLongPress = { view.post { close() } },
        )
        view.setOnTouchListener(drag)
        view.scaleX = 0.3f
        view.scaleY = 0.3f
        windowManager.addView(view, viewParams)
        view.animate().scaleX(1f).scaleY(1f).setDuration(200).start()
    }

    private fun positionChip(viewParams: WindowManager.LayoutParams) {
        val screen = windowManager.screenInfo(context)
        val size = viewParams.width
        viewParams.x = screen.width - size + context.dp(4)
        viewParams.y = (screen.height * 0.42f).roundToInt() + host.minimizedSlot(this) * (size - context.dp(4))
        if (chip?.isAttachedToWindow == true) windowManager.updateViewLayout(chip, viewParams)
    }

    private fun removeChip() {
        chip?.let { runCatching { windowManager.removeView(it) } }
        chip = null
        chipParams = null
    }

    private fun update() {
        if (root.isAttachedToWindow) windowManager.updateViewLayout(root, params)
    }

    fun close() {
        if (closed) return
        Log.i(TAG, "Closing ${app.packageName} on display $displayId")
        closed = true
        awaitingReturn?.cancel()
        removeChip()
        val finish = Runnable {
            releaseSession()
            runCatching { windowManager.removeViewImmediate(root) }
            host.onClosed(this)
        }
        if (minimized || !root.isAttachedToWindow) {
            finish.run()
        } else {
            card.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(150).withEndAction(finish).start()
        }
    }

    /** Synchronous teardown, used when the service is destroyed. */
    fun dispose() {
        closed = true
        awaitingReturn?.cancel()
        removeChip()
        releaseSession()
        runCatching { windowManager.removeViewImmediate(root) }
    }

    // endregion

    // region virtual display

    private val textureListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
            if (closed || surface != null) return
            surfaceTexture.setDefaultBufferSize(width, height)
            val created = Surface(surfaceTexture)
            surface = created
            startSession(created, width, height)
        }

        override fun onSurfaceTextureSizeChanged(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
            resizeSession(width, height)
        }

        override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
            if (reattaching) {
                retainedTexture = surfaceTexture
                return false
            }
            Log.i(TAG, "Surface of ${app.packageName} destroyed")
            releaseSession()
            return true
        }

        override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {
            if (!hasFrame && displayId != Display.INVALID_DISPLAY) {
                hasFrame = true
                if (status.text == context.getString(R.string.window_loading)) status.visibility = View.GONE
            }
        }
    }

    private fun startSession(target: Surface, width: Int, height: Int) {
        // Not cancellable: a display whose id we never received could not be released.
        scope.launch {
            try {
                val shell = shizuku.shell()
                val id = withContext(Dispatchers.IO) {
                    shell.createDisplay("FloatDeck:${app.packageName}", width, height, densityDpi, target)
                }
                if (closed || surface !== target) {
                    withContext(Dispatchers.IO) { shell.releaseDisplay(id) }
                    return@launch
                }
                displayId = id
                displayWidth = width
                displayHeight = height
                launchApp()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not open ${app.packageName}", e)
                showFailure()
            }
        }
    }

    private fun launchApp() {
        session?.cancel()
        session = scope.launch {
            try {
                // A plain start keeps the app's state. If its existing task stays on another
                // screen, restart the app inside the window.
                if (adoptRunningTask() || startOnDisplay(restart = false) || startOnDisplay(restart = true)) {
                    status.visibility = View.GONE
                    appShown = true
                } else {
                    showFailure()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not launch ${app.packageName}", e)
                showFailure()
            }
        }
    }

    /** Moves a task of this app that is already running elsewhere into the window, keeping its state. */
    private suspend fun adoptRunningTask(): Boolean {
        val shell = shizuku.shellOrNull() ?: return false
        val id = displayId
        if (id == Display.INVALID_DISPLAY) return false
        val moved = withContext(Dispatchers.IO) {
            val task = currentTasks().orEmpty()
                .firstOrNull { it.topPackage == app.packageName && it.displayId != id }
            task != null && runCatching { shell.moveTask(task.id, id).isEmpty() }.getOrDefault(false)
        }
        if (moved) startedAt = 0
        return moved && awaitActivity(shell, id)
    }

    /** Starts the app on our display and waits until one of its screens shows up there. */
    private suspend fun startOnDisplay(restart: Boolean): Boolean {
        val shell = shizuku.shellOrNull() ?: return false
        val id = displayId
        if (id == Display.INVALID_DISPLAY) return false
        startedAt = SystemClock.elapsedRealtime()
        val error = withContext(Dispatchers.IO) {
            shell.startActivityOnDisplay(app.component.flattenToString(), id, restart)
        }
        if (error.isNotEmpty()) {
            Log.w(TAG, "Launch failed: $error")
            return false
        }
        return awaitActivity(shell, id)
    }

    private suspend fun awaitActivity(shell: IShellService, id: Int): Boolean {
        repeat(LAUNCH_POLLS) {
            delay(LAUNCH_POLL_MS)
            if (withContext(Dispatchers.IO) { shell.hasActivityOnDisplay(id) }) return true
        }
        return false
    }

    private fun showFailure() {
        status.text = context.getString(R.string.window_failed)
        status.setBackgroundColor(0xF0141722.toInt())
        status.visibility = View.VISIBLE
        status.setOnClickListener {
            status.setOnClickListener(null)
            status.isClickable = false
            status.background = null
            status.text = context.getString(R.string.window_loading)
            val target = surface ?: return@setOnClickListener
            if (displayId == Display.INVALID_DISPLAY) {
                startSession(target, texture.width, texture.height)
            } else {
                launchApp()
            }
        }
    }

    private fun resizeSession(width: Int, height: Int) {
        val id = displayId
        val shell = shizuku.shellOrNull() ?: return
        if (id == Display.INVALID_DISPLAY || (width == displayWidth && height == displayHeight)) return
        displayWidth = width
        displayHeight = height
        scope.launch(Dispatchers.IO) {
            runCatching { shell.resizeDisplay(id, width, height, densityDpi) }
        }
    }

    private fun releaseSession() {
        session?.cancel()
        val id = displayId
        displayId = Display.INVALID_DISPLAY
        if (id != Display.INVALID_DISPLAY) {
            runCatching { shizuku.shellOrNull()?.releaseDisplay(id) }
        }
        surface?.release()
        surface = null
    }

    private fun forwardTouch(view: View, event: MotionEvent) {
        val id = displayId
        if (id == Display.INVALID_DISPLAY || view.width == 0 || view.height == 0) return
        val shell = shizuku.shellOrNull() ?: return
        val copy = event.scaledTouchCopy(displayWidth / view.width.toFloat(), displayHeight / view.height.toFloat())
        try {
            shell.injectMotionEvent(copy, id)
        } catch (e: RemoteException) {
            Log.w(TAG, "Lost the shell service", e)
        } finally {
            copy.recycle()
        }
    }

    private fun pressBack() {
        val id = displayId
        val shell = shizuku.shellOrNull() ?: return
        if (id == Display.INVALID_DISPLAY) return
        host.onInteraction()
        scope.launch {
            val empty = withContext(Dispatchers.IO) {
                runCatching {
                    shell.injectKey(KeyEvent.KEYCODE_BACK, id)
                    Thread.sleep(800)
                    !shell.hasActivityOnDisplay(id)
                }.getOrDefault(false)
            }
            // Backing out of the last screen closes the window, like it would close the app.
            if (empty) close()
        }
    }

    private fun maximize() {
        val shell = shizuku.shellOrNull() ?: return
        if (movingTasks) return
        session?.cancel()
        movingTasks = true
        scope.launch {
            try {
                // Moving the task keeps the current screen and back stack.
                if (moveTasks(tasksOn(displayId), Display.DEFAULT_DISPLAY).isEmpty()) {
                    val error = withContext(Dispatchers.IO) {
                        runCatching {
                            shell.startActivityOnDisplay(app.component.flattenToString(), Display.DEFAULT_DISPLAY, false)
                        }.getOrElse { it.message ?: "failed" }
                    }
                    if (error.isNotEmpty()) {
                        Log.w(TAG, "Maximize failed: $error")
                        return@launch
                    }
                }
                delay(450)
                close()
            } finally {
                movingTasks = false
            }
        }
    }

    // endregion

    /** Closes the window once its app has left it, for example because it quit or crashed. */
    fun onTasks(tasks: List<RootTask>) {
        val settled = appShown && !closed && !movingTasks && awaitingReturn == null && session?.isActive != true
        if (!settled || tasks.any { it.displayId == displayId && it.topPackage.isNotEmpty() }) {
            missingPolls = 0
        } else if (++missingPolls == MISSING_POLLS) {
            Log.i(TAG, "${app.packageName} is gone from display $displayId")
            close()
        }
    }

    // region screens that hide overlays

    /**
     * Android hides every app overlay while certain screens are visible, such as Settings pages and
     * permission prompts, even when they are on a virtual display. Nothing of ours could be seen or
     * touched then, so move those screens to the phone's screen. A prompt returns to the window once
     * the app itself is in front again. Returns false if this window is busy and did nothing.
     */
    fun onOverlaysBlocked(blockerPackage: String): Boolean {
        if (closed || movingTasks || awaitingReturn != null) return false
        Log.i(TAG, "$blockerPackage hides overlays on display $displayId (${app.packageName})")
        val firstRunPrompt = blockerPackage.endsWith(PERMISSION_CONTROLLER) &&
            startedAt > 0 && SystemClock.elapsedRealtime() - startedAt < FIRST_RUN_MS
        session?.cancel()
        movingTasks = true
        scope.launch {
            var found = emptyList<RootTask>()
            var moved = emptyList<RootTask>()
            try {
                found = tasksOn(displayId)
                moved = if (firstRunPrompt && found.isNotEmpty()) {
                    startOver(found)
                } else {
                    moveTasks(found, Display.DEFAULT_DISPLAY)
                }
            } finally {
                movingTasks = false
            }
            // With nothing on the display, the screen in question has already gone.
            if (closed || found.isEmpty()) return@launch
            when {
                moved.isEmpty() -> {
                    toast(R.string.toast_floating_closed)
                    close()
                }
                blockerPackage == app.packageName -> {
                    toast(R.string.toast_floating_not_allowed)
                    close()
                }
                else -> {
                    toast(R.string.toast_floating_paused)
                    awaitReturn(moved.map { it.id }.toSet())
                }
            }
        }
        return true
    }

    /**
     * Moving a permission prompt restarts the screen that asked for it, and some apps take that as
     * "no". So when an app asks as soon as it opens, drop it and start it again on the phone's
     * screen, where the prompt can be answered normally. Returns the app's new task.
     */
    private suspend fun startOver(tasks: List<RootTask>): List<RootTask> = withContext(Dispatchers.IO) {
        val shell = shizuku.shellOrNull() ?: return@withContext emptyList()
        startedAt = 0
        try {
            tasks.forEach { shell.removeTask(it.id) }
            val error = shell.startActivityOnDisplay(app.component.flattenToString(), Display.DEFAULT_DISPLAY, false)
            Log.i(TAG, "Started ${app.packageName} again on the screen: ${error.ifEmpty { "ok" }}")
        } catch (e: Exception) {
            Log.w(TAG, "Could not start ${app.packageName} again", e)
        }
        delay(LAUNCH_POLL_MS)
        currentTasks().orEmpty()
            .filter { it.displayId == Display.DEFAULT_DISPLAY }
            .filter { it.topPackage == app.packageName || it.topPackage.endsWith(PERMISSION_CONTROLLER) }
            .take(1)
    }

    private fun awaitReturn(taskIds: Set<Int>) {
        status.text = context.getString(R.string.window_away, app.label)
        status.setBackgroundColor(COLOR_SURFACE)
        status.visibility = View.VISIBLE
        status.setOnClickListener { returnTasks(taskIds) }
        awaitingReturn = scope.launch {
            var settled = 0
            while (settled < 2) {
                delay(RETURN_POLL_MS)
                val alive = withContext(Dispatchers.IO) { currentTasks() }?.filter { it.id in taskIds }
                    ?: continue
                if (alive.isEmpty()) {
                    close()
                    return@launch
                }
                // The app's own screen is in front again once the prompt has been dealt with.
                settled = if (alive.first().topPackage == app.packageName) settled + 1 else 0
            }
            returnTasks(taskIds)
        }
    }

    private fun returnTasks(taskIds: Set<Int>) {
        awaitingReturn?.cancel()
        awaitingReturn = null
        status.setOnClickListener(null)
        status.isClickable = false
        val target = displayId
        val shell = shizuku.shellOrNull()
        if (closed || movingTasks || shell == null || target == Display.INVALID_DISPLAY) return
        movingTasks = true
        scope.launch {
            try {
                val tasks = withContext(Dispatchers.IO) { currentTasks() }.orEmpty().filter { it.id in taskIds }
                if (moveTasks(tasks, target).isEmpty()) {
                    close()
                } else {
                    status.visibility = View.GONE
                    status.background = null
                }
            } finally {
                movingTasks = false
            }
        }
    }

    /** Root tasks front to back, or null if the shell service can't be asked. Call off the main thread. */
    private fun currentTasks(): List<RootTask>? {
        val shell = shizuku.shellOrNull() ?: return null
        return runCatching { shell.rootTasks().map { RootTask.decode(it) } }
            .onFailure { Log.w(TAG, "Could not list tasks", it) }
            .getOrNull()
    }

    /** The tasks with a screen on [display], front to back. */
    private suspend fun tasksOn(display: Int): List<RootTask> = withContext(Dispatchers.IO) {
        if (display == Display.INVALID_DISPLAY) return@withContext emptyList()
        currentTasks().orEmpty().filter { it.displayId == display && it.topPackage.isNotEmpty() }
    }

    /**
     * Moves [tasks], given front to back, to display [to], keeping their order. Returns the ones that
     * are there afterwards.
     */
    private suspend fun moveTasks(tasks: List<RootTask>, to: Int): List<RootTask> = withContext(Dispatchers.IO) {
        val shell = shizuku.shellOrNull()
        if (shell == null || tasks.isEmpty()) return@withContext emptyList()
        for (task in tasks.asReversed()) {
            if (task.displayId == to) continue
            val error = runCatching { shell.moveTask(task.id, to) }.getOrElse { it.toString() }
            Log.i(TAG, "Moved $task to display $to: ${error.ifEmpty { "ok" }}")
        }
        val there = currentTasks().orEmpty().filter { it.displayId == to }.map { it.id }.toSet()
        tasks.filter { it.id in there }
    }

    private fun toast(message: Int) {
        Toast.makeText(context.applicationContext, context.getString(message, app.label), Toast.LENGTH_LONG).show()
    }

    // endregion

    private companion object {
        const val TAG = "FloatDeck"
        const val MATCH = FrameLayout.LayoutParams.MATCH_PARENT
        const val WRAP = FrameLayout.LayoutParams.WRAP_CONTENT
        const val COLOR_SURFACE = 0xFF141722.toInt()
        const val COLOR_TITLE = 0xFF1A1E2C.toInt()
        const val COLOR_ON_SURFACE = 0xFFF1F2F8.toInt()
        const val COLOR_MUTED = 0xFF9DA3B8.toInt()
        const val MIN_FIT = 0.25f
        const val PERMISSION_CONTROLLER = ".permissioncontroller"
        const val FIRST_RUN_MS = 10_000L
        const val MISSING_POLLS = 3
        const val LAUNCH_POLLS = 8
        const val LAUNCH_POLL_MS = 400L
        const val RETURN_POLL_MS = 700L
    }
}

/** Two short diagonal strokes in the bottom-right corner. */
internal class ResizeGripDrawable(context: Context) : Drawable() {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = context.dpF(2f)
        strokeCap = android.graphics.Paint.Cap.ROUND
        color = 0xCCFFFFFF.toInt()
        setShadowLayer(context.dpF(2f), 0f, 0f, 0x99000000.toInt())
    }
    private val inset = context.dpF(8f)
    private val step = context.dpF(5f)

    override fun draw(canvas: android.graphics.Canvas) {
        val right = bounds.right - inset
        val bottom = bounds.bottom - inset
        canvas.drawLine(right, bottom - step * 2, right - step * 2, bottom, paint)
        canvas.drawLine(right, bottom - step, right - step, bottom, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}
