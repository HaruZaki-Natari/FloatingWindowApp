package com.haruzakinatari.floatdeck.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.drawable.Drawable
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.compose.ui.graphics.toArgb
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.data.AppEntry
import com.haruzakinatari.floatdeck.engine.Bounds
import com.haruzakinatari.floatdeck.engine.ShizukuManager
import com.haruzakinatari.floatdeck.engine.SystemFreeform
import com.haruzakinatari.floatdeck.engine.WindowGeometry
import com.haruzakinatari.floatdeck.floatDeck
import com.haruzakinatari.floatdeck.shell.IShellService
import com.haruzakinatari.floatdeck.shell.RootTask
import com.haruzakinatari.floatdeck.ui.theme.DeckColors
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
    context: Context,
    windowManager: WindowManager,
    val app: AppEntry,
    contentScale: Float,
    initial: Bounds,
    private val shizuku: ShizukuManager,
    private val scope: CoroutineScope,
    host: OverlayFrame.Host,
) : OverlayFrame(context, windowManager, app.packageName, initial, host, "FloatDeck:window:${app.packageName}") {

    private val densityDpi = (context.resources.displayMetrics.densityDpi * contentScale).roundToInt()

    private val texture = TextureView(context)
    private val status = TextView(context)

    private var surface: Surface? = null
    private var retainedTexture: SurfaceTexture? = null
    private var reattaching = false
    private var displayId = Display.INVALID_DISPLAY
    private var displayWidth = 0
    private var displayHeight = 0
    private var session: Job? = null
    private var awaitingReturn: Job? = null
    private var movingTasks = false

    /** Whether the app has made it into the window, and for how many polls it has been missing since. */
    private var appShown = false
    private var missingPolls = 0

    /** When the app was last started from scratch for this window, or 0. */
    private var startedAt = 0L

    private var hasFrame = false

    /** Whether the screens moved out of the window were resized into floating windows. */
    private var floated = false

    /** The virtual display the app runs on, or [Display.INVALID_DISPLAY] before it exists. */
    val virtualDisplayId: Int get() = displayId

    override val label: String get() = app.label
    override val icon: Bitmap get() = app.icon

    // region layout

    override fun createTitleButtons(): List<View> = listOf(
        button(R.drawable.ic_back, R.string.action_back) { pressBack() },
        button(R.drawable.ic_minimize, R.string.action_minimize) { minimize() },
        button(R.drawable.ic_maximize, R.string.action_maximize) { maximize() },
        button(R.drawable.ic_close, R.string.action_close) { close() },
    )

    override fun createContent(width: Int, height: Int): View {
        val content = FrameLayout(context)
        content.setBackgroundColor(Color.BLACK)
        content.addView(texture, FrameLayout.LayoutParams(width, height))
        setUpStatus(content)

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
        return content
    }

    private fun setUpStatus(content: FrameLayout) {
        status.text = context.getString(R.string.window_loading)
        status.setTextColor(DeckColors.palette.muted.toArgb())
        status.textSize = 13f
        status.gravity = Gravity.CENTER
        status.useDeckFont(500)
        status.setPadding(context.dp(20), context.dp(20), context.dp(20), context.dp(20))
        content.addView(status, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    override fun restyle() {
        super.restyle()
        status.setTextColor(DeckColors.palette.muted.toArgb())
        if (status.background != null) status.setBackgroundColor(statusColor())
    }

    private fun statusColor(): Int = DeckColors.palette.surface.copy(alpha = 0.94f).toArgb()

    override fun previewContentSize(width: Int, height: Int) {
        // Stretch the current frame while dragging; the app is re-laid out once on release.
        texture.pivotX = 0f
        texture.pivotY = 0f
        texture.scaleX = width / texture.width.coerceAtLeast(1).toFloat()
        texture.scaleY = height / texture.height.coerceAtLeast(1).toFloat()
    }

    override fun commitContentSize(width: Int, height: Int) {
        texture.scaleX = 1f
        texture.scaleY = 1f
        texture.layoutParams = FrameLayout.LayoutParams(width, height)
    }

    override fun beforeReattach() {
        reattaching = true
    }

    override fun afterReattach() {
        retainedTexture?.let { texture.setSurfaceTexture(it) }
        retainedTexture = null
        reattaching = false
    }

    override fun onClosing() {
        Log.i(TAG, "Closing ${app.packageName} on display $displayId")
        awaitingReturn?.cancel()
    }

    override fun release() {
        releaseSession()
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
        status.setBackgroundColor(statusColor())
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
                    var placed = emptyList<RootTask>()
                    repeat(MOVE_TRIES) {
                        placed = moveTasks(found, Display.DEFAULT_DISPLAY)
                        if (placed.isNotEmpty()) return@repeat
                        delay(MOVE_RETRY_MS)
                    }
                    placed
                }
                if (moved.isNotEmpty() && !firstRunPrompt) floatTasks(moved)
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
        status.setBackgroundColor(statusColor())
        status.visibility = View.VISIBLE
        status.setOnClickListener { returnTasks(taskIds) }
        awaitingReturn = scope.launch {
            var settled = 0
            var gone = 0
            while (settled < 2) {
                delay(RETURN_POLL_MS)
                val alive = withContext(Dispatchers.IO) { currentTasks() }?.filter { it.id in taskIds }
                    ?: continue
                if (alive.isEmpty()) {
                    // A task can be missing for a moment while screens move; only close for keeps.
                    if (++gone < GONE_POLLS) continue
                    close()
                    return@launch
                }
                gone = 0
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
                    unfloatTasks(tasks)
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

    /**
     * Best effort at keeping the moved screens floating: where pop-up view / freeform is on, the
     * tasks are resized into windows instead of covering the screen.
     */
    private suspend fun floatTasks(tasks: List<RootTask>) {
        if (!SystemFreeform.isSupported(context)) return
        val shell = shizuku.shellOrNull() ?: return
        val metrics = context.resources.displayMetrics
        val bounds = WindowGeometry.defaultBounds(
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
            widthFraction = context.floatDeck.settings.current.windowSize.widthFraction,
            index = 0,
            topInset = context.dp(32),
            cascadeStep = context.dp(24),
        )
        val done = withContext(Dispatchers.IO) {
            tasks.count { task ->
                runCatching {
                    shell.resizeTask(task.id, bounds.x, bounds.y, bounds.x + bounds.width, bounds.y + bounds.height)
                }.getOrNull()?.isEmpty() == true
            }
        }
        floated = done > 0
    }

    /** Puts tasks back at full size inside the window's display once they return to it. */
    private suspend fun unfloatTasks(tasks: List<RootTask>) {
        if (!floated) return
        floated = false
        val shell = shizuku.shellOrNull() ?: return
        withContext(Dispatchers.IO) {
            tasks.forEach { task ->
                runCatching { shell.resizeTask(task.id, 0, 0, displayWidth, displayHeight) }
            }
        }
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
        const val PERMISSION_CONTROLLER = ".permissioncontroller"
        const val FIRST_RUN_MS = 10_000L
        const val MISSING_POLLS = 3
        const val LAUNCH_POLLS = 8
        const val LAUNCH_POLL_MS = 400L
        const val RETURN_POLL_MS = 700L
        const val MOVE_TRIES = 3
        const val MOVE_RETRY_MS = 350L
        const val GONE_POLLS = 2
    }
}

/** Two short diagonal strokes in the bottom-right corner. */
internal class ResizeGripDrawable(context: Context) : Drawable() {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = context.dpF(2f)
        strokeCap = android.graphics.Paint.Cap.ROUND
        setShadowLayer(context.dpF(2f), 0f, 0f, 0x99000000.toInt())
    }
    var color: Int
        get() = paint.color
        set(value) {
            paint.color = value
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
