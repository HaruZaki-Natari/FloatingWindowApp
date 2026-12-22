package com.haruzakinatari.floatdeck.overlay

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.haruzakinatari.floatdeck.FloatDeckApp
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.engine.AppBubbles
import com.haruzakinatari.floatdeck.engine.WindowGeometry
import com.haruzakinatari.floatdeck.shell.RootTask
import com.haruzakinatari.floatdeck.floatDeck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Foreground service that owns every overlay: the bubble, the quick launch panel and the floating
 * windows. It stops itself once nothing is on screen.
 */
class FloatingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var overlayContext: Context
    private lateinit var windowManager: WindowManager

    private var bubble: BubbleController? = null
    private var panel: PanelController? = null

    /** Floating windows by package, in z-order (last is on top). */
    private val windows = LinkedHashMap<String, FloatingWindow>()
    private var pendingOpens = 0
    private var latestStartId = 0
    private var screenMonitor: Job? = null
    private val screenPokes = Channel<Unit>(Channel.CONFLATED)

    private val serviceLost: () -> Unit = {
        if (windows.isNotEmpty()) {
            closeAllWindows()
            Toast.makeText(this, R.string.toast_shizuku_stopped, Toast.LENGTH_LONG).show()
            stopIfIdle()
        }
    }

    private val windowHost = object : FloatingWindow.Host {
        override fun isTopWindow(window: FloatingWindow): Boolean =
            windows.values.lastOrNull { !it.minimized } === window

        override fun onRaised(window: FloatingWindow) {
            windows.remove(window.app.packageName)
            windows[window.app.packageName] = window
            raiseChrome()
        }

        override fun onClosed(window: FloatingWindow) {
            if (windows[window.app.packageName] === window) windows.remove(window.app.packageName)
            handler.post(::stopIfIdle)
        }

        override fun minimizedSlot(window: FloatingWindow): Int =
            windows.values.filter { it.minimized }.indexOf(window).coerceAtLeast(0)

        override fun onInteraction() {
            screenPokes.trySend(Unit)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        overlayContext = createOverlayContext()
        windowManager = overlayContext.getSystemService(WindowManager::class.java)
        floatDeck.shizuku.onServiceLost = serviceLost
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        promoteToForeground()
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, R.string.toast_need_overlay, Toast.LENGTH_LONG).show()
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_OPEN -> intent.getStringExtra(EXTRA_APP)?.let { openFloatingWindow(it) }
            ACTION_SHOW_PANEL -> showPanel()
            ACTION_STOP -> {
                floatDeck.settings.update { it.copy(bubbleEnabled = false) }
                panel?.remove()
                closeAllWindows()
                AppBubbles.cancelAll(this)
            }
        }
        syncBubble()
        stopIfIdle()
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // The window context that screenInfo() reads hears about a turned screen separately, and
        // possibly later than the service does, so look more than once.
        SCREEN_SETTLE_MS.forEach { handler.postDelayed(::adaptToScreen, it) }
    }

    /** Fits the bubble and windows to the screen. Does nothing while the screen keeps its shape. */
    private fun adaptToScreen() {
        bubble?.onScreenChanged()
        windows.values.forEach { it.onScreenChanged() }
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        panel?.remove()
        windows.values.toList().forEach { it.dispose() }
        windows.clear()
        bubble?.remove()
        bubble = null
        if (floatDeck.shizuku.onServiceLost === serviceLost) floatDeck.shizuku.onServiceLost = null
        scope.cancel()
        super.onDestroy()
    }

    private fun syncBubble() {
        val settings = floatDeck.settings.current
        if (!settings.bubbleEnabled) {
            bubble?.remove()
            bubble = null
            return
        }
        val existing = bubble
        if (existing != null) {
            existing.applySettings()
            return
        }
        bubble = BubbleController(
            overlayContext,
            windowManager,
            floatDeck.settings,
            onClick = ::togglePanel,
            onDismiss = {
                floatDeck.settings.update { it.copy(bubbleEnabled = false) }
                handler.post {
                    syncBubble()
                    stopIfIdle()
                }
            },
        ).also { it.show() }
    }

    private fun togglePanel() {
        val open = panel
        if (open != null) open.dismiss() else showPanel()
    }

    private fun showPanel() {
        if (panel != null) return
        panel = PanelController(overlayContext, windowManager, floatDeck) {
            panel = null
            handler.post(::stopIfIdle)
        }.also { it.show() }
    }

    private fun openFloatingWindow(key: String) {
        pendingOpens++
        scope.launch {
            val app = floatDeck.apps.awaitApp(key)
            pendingOpens--
            if (app == null) {
                stopIfIdle()
                return@launch
            }
            windows[app.packageName]?.let { existing ->
                existing.restore()
                existing.bringToFront()
                return@launch
            }
            if (windows.size >= MAX_WINDOWS) {
                Toast.makeText(this@FloatingService, R.string.toast_max_windows, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val settings = floatDeck.settings.current
            val screen = windowManager.screenInfo(overlayContext)
            val bounds = WindowGeometry.defaultBounds(
                screenWidth = screen.width,
                screenHeight = screen.height,
                widthFraction = settings.windowSize.widthFraction,
                index = windows.size,
                topInset = screen.topInset,
                cascadeStep = overlayContext.dp(26),
            )
            val window = FloatingWindow(
                overlayContext,
                windowManager,
                app,
                settings.contentScale,
                bounds,
                floatDeck.shizuku,
                scope,
                windowHost,
            )
            windows[app.packageName] = window
            window.show()
            raiseChrome()
            watchScreen()
        }
    }

    /**
     * Watches for what only the shell can see while windows are open: screens that make Android hide
     * every overlay, the on-screen keyboard, and apps that have quit.
     */
    private fun watchScreen() {
        if (screenMonitor?.isActive == true) return
        screenMonitor = scope.launch {
            val power = getSystemService(PowerManager::class.java)
            while (windows.isNotEmpty()) {
                // A touch is what usually opens the keyboard or a new screen, so look soon after one.
                if (withTimeoutOrNull(SCREEN_POLL_MS) { screenPokes.receive() } != null) delay(TOUCH_SETTLE_MS)
                val shell = floatDeck.shizuku.shellOrNull() ?: continue
                if (!power.isInteractive) continue
                adaptToScreen()
                val state = withContext(Dispatchers.IO) { runCatching { shell.screenState() }.getOrNull() }
                    ?: continue
                var handled = false
                for (line in state) {
                    val parts = line.split(' ', limit = 3)
                    when (parts[0]) {
                        // One screen at a time: moving it changes what the others are reported as.
                        "blocked" -> if (!handled) {
                            handled = windows.values.firstOrNull { it.virtualDisplayId == parts[1].toInt() }
                                ?.onOverlaysBlocked(parts[2]) == true
                        }
                        "keyboard" -> windows.values.forEach { it.onKeyboard(parts[1].toInt()) }
                    }
                }
                val tasks = withContext(Dispatchers.IO) {
                    runCatching { shell.rootTasks().map { RootTask.decode(it) } }.getOrNull()
                } ?: continue
                // A copy, because a window may remove itself.
                windows.values.toList().forEach { it.onTasks(tasks) }
            }
        }
    }

    /** Keeps the minimized chips and the bubble above windows that were just (re)added. */
    private fun raiseChrome() {
        windows.values.forEach { it.raiseChip() }
        bubble?.raise()
    }

    private fun closeAllWindows() {
        windows.values.toList().forEach { it.close() }
    }

    private fun stopIfIdle() {
        val idle = !floatDeck.settings.current.bubbleEnabled &&
            windows.isEmpty() && panel == null && pendingOpens == 0
        if (idle) stopSelf(latestStartId)
    }

    private fun promoteToForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        fun command(requestCode: Int, action: String) = PendingIntent.getService(
            this,
            requestCode,
            Intent(this, FloatingService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, FloatDeckApp.CHANNEL_FLOATING)
            .setSmallIcon(R.drawable.ic_logo)
            .setColor(getColor(R.color.primary))
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(command(1, ACTION_SHOW_PANEL))
            .setOngoing(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.notification_action_stop), command(2, ACTION_STOP))
            .build()
    }

    private fun createOverlayContext(): Context {
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val displayContext = createDisplayContext(display)
        val base = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            displayContext.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else {
            displayContext
        }
        return ContextThemeWrapper(base, R.style.Theme_FloatDeck)
    }

    companion object {
        private val SCREEN_SETTLE_MS = longArrayOf(0, 300, 1_000, 3_000)
        private const val ACTION_SYNC = "com.haruzakinatari.floatdeck.action.SYNC"
        private const val ACTION_OPEN = "com.haruzakinatari.floatdeck.action.OPEN"
        private const val ACTION_SHOW_PANEL = "com.haruzakinatari.floatdeck.action.SHOW_PANEL"
        private const val ACTION_STOP = "com.haruzakinatari.floatdeck.action.STOP"
        private const val EXTRA_APP = "app"
        private const val NOTIFICATION_ID = 1
        private const val MAX_WINDOWS = 4
        private const val SCREEN_POLL_MS = 1000L
        private const val TOUCH_SETTLE_MS = 400L

        var isRunning = false
            private set

        /** Applies the current settings: shows, updates or removes the bubble. */
        fun sync(context: Context) {
            if (!isRunning && !context.floatDeck.settings.current.bubbleEnabled) return
            start(context, Intent(context, FloatingService::class.java).setAction(ACTION_SYNC))
        }

        fun openWindow(context: Context, key: String) {
            start(context, Intent(context, FloatingService::class.java).setAction(ACTION_OPEN).putExtra(EXTRA_APP, key))
        }

        private fun start(context: Context, intent: Intent) {
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
