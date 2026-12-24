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
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.WindowManager
import android.webkit.WebSettings
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.haruzakinatari.floatdeck.FloatDeckApp
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.data.WebAddress
import com.haruzakinatari.floatdeck.data.WebShortcut
import com.haruzakinatari.floatdeck.engine.Bounds
import com.haruzakinatari.floatdeck.engine.AppBubbles
import com.haruzakinatari.floatdeck.engine.WindowGeometry
import com.haruzakinatari.floatdeck.shell.RootTask
import com.haruzakinatari.floatdeck.ui.theme.DeckColors
import com.haruzakinatari.floatdeck.ui.OpenWindow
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
    private var mascot: MascotController? = null
    private var panel: PanelController? = null

    /** Floating windows by [OverlayFrame.key], in z-order (last is on top). */
    private val windows = LinkedHashMap<String, OverlayFrame>()
    private var theme = DeckColors.theme
    private var pendingOpens = 0
    private var latestStartId = 0
    private var screenMonitor: Job? = null
    private val screenPokes = Channel<Unit>(Channel.CONFLATED)

    private val appWindows get() = windows.values.filterIsInstance<FloatingWindow>()

    private val pickerState: (Boolean) -> Unit = { hidden ->
        if (hidden) panel?.remove()
        windows.values.toList().forEach { it.setPickerHidden(hidden) }
        bubble?.setPickerHidden(hidden)
        mascot?.setPickerHidden(hidden)
    }

    private val serviceLost: () -> Unit = {
        if (appWindows.isNotEmpty()) {
            appWindows.forEach { it.close() }
            Toast.makeText(this, R.string.toast_shizuku_stopped, Toast.LENGTH_LONG).show()
            stopIfIdle()
        }
    }

    private val windowHost = object : OverlayFrame.Host {
        override fun isTopWindow(window: OverlayFrame): Boolean =
            windows.values.lastOrNull { !it.minimized } === window

        override fun onRaised(window: OverlayFrame) {
            windows.remove(window.key)
            windows[window.key] = window
            raiseChrome()
        }

        override fun onClosed(window: OverlayFrame) {
            if (windows[window.key] === window) windows.remove(window.key)
            handler.post(::stopIfIdle)
        }

        override fun minimizedSlot(window: OverlayFrame): Int =
            windows.values.filter { it.minimized }.indexOf(window).coerceAtLeast(0)

        override fun onInteraction() {
            screenPokes.trySend(Unit)
        }

        override fun onBoundsChosen(window: OverlayFrame, bounds: Bounds) {
            if (window is WebWindow && floatDeck.settings.current.rememberWebBounds) floatDeck.settings.webBounds = bounds
            if (window is FloatingWindow && floatDeck.settings.current.rememberAppBounds) {
                floatDeck.settings.saveAppWindowBounds(window.key, bounds)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        overlayContext = createOverlayContext()
        windowManager = overlayContext.getSystemService(WindowManager::class.java)
        floatDeck.shizuku.onServiceLost = serviceLost
        FilePickerBroker.onPickerState = pickerState
        // Loading the web engine takes the longest part of opening the first web window, so do it
        // before one is asked for, but after whatever started the service.
        handler.postDelayed({ runCatching { WebSettings.getDefaultUserAgent(overlayContext) } }, WARM_UP_MS)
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
            ACTION_WEB -> intent.getStringExtra(EXTRA_URL)?.let { openWebWindow(it) }
            ACTION_MEDIA_PICK -> pickMedia()
            ACTION_GALLERY -> openGalleryWindow()
            ACTION_PICK -> openFilePickerWindow(intent.getStringArrayExtra(EXTRA_ACCEPT))
            ACTION_SHOW_PANEL -> showPanel()
            ACTION_STOP -> {
                floatDeck.settings.update { it.copy(bubbleEnabled = false, mascotEnabled = false) }
                panel?.remove()
                closeAllWindows()
                AppBubbles.cancelAll(this)
            }
        }
        syncTheme()
        syncBubble()
        syncMascot()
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
        mascot?.onScreenChanged()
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
        mascot?.remove()
        mascot = null
        if (FilePickerBroker.onPickerState === pickerState) FilePickerBroker.onPickerState = null
        if (floatDeck.shizuku.onServiceLost === serviceLost) floatDeck.shizuku.onServiceLost = null
        scope.cancel()
        super.onDestroy()
    }

    private fun syncTheme() {
        if (theme == DeckColors.theme) return
        theme = DeckColors.theme
        windows.values.forEach { it.restyle() }
        bubble?.restyle()
    }

    /** The Media shortcut opens the gallery of every photo and video instead of a picker dialog. */
    private fun pickMedia() = openGalleryWindow()

    private fun openWebWindow(url: String) {
        val site = WebAddress.siteOf(url)
        val isBrowser = url == WebShortcut.BROWSER.url
        val key = if (isBrowser) "browser" else "web:$site"
        val shortcut = if (isBrowser) WebShortcut.BROWSER else WebShortcut.forSite(site)
        (windows[key] as? WebWindow)?.let { existing ->
            existing.restore()
            existing.bringToFront()
            // Asking for a site's shortcut again only brings its window back, where it was left.
            if (url != shortcut?.url) existing.load(url)
            return
        }
        if (windows.size >= MAX_WINDOWS) {
            Toast.makeText(this, R.string.toast_max_windows, Toast.LENGTH_SHORT).show()
            return
        }
        val window = WebWindow(overlayContext, windowManager, key, webWindowBounds(), windowHost, url, shortcut)
        windows[key] = window
        try {
            window.show()
        } catch (e: Exception) {
            // Thrown while Android System WebView is missing or being updated.
            Log.w("FloatDeck", "Could not create a web window", e)
            windows.remove(key)
            Toast.makeText(this, R.string.toast_web_unavailable, Toast.LENGTH_LONG).show()
            return
        }
        raiseChrome()
    }

    /** The size the user last gave a web window, or the default; each further window a step down. */
    private fun webWindowBounds(): Bounds {
        val screen = windowManager.screenInfo(overlayContext)
        val step = overlayContext.dp(26)
        val index = windows.size
        val remembered = (if (floatDeck.settings.current.rememberWebBounds) floatDeck.settings.webBounds else null)
            ?: return WindowGeometry.defaultBounds(
                screenWidth = screen.width,
                screenHeight = screen.height,
                widthFraction = floatDeck.settings.current.windowSize.widthFraction,
                index = index,
                topInset = screen.topInset,
                cascadeStep = step,
            )
        val (width, height) = WindowGeometry.clampSize(
            remembered.width, remembered.height, screen.width, screen.height,
            overlayContext.dp(220), overlayContext.dp(220), screen.topInset,
        )
        val shifted = Bounds(remembered.x + index * step, remembered.y + index * step, width, height)
        return WindowGeometry.fitOnScreen(shifted, screen.width, screen.height - screen.bottomInset, screen.topInset)
    }

    /** Every photo and video on the phone, newest first. Needs only "Display over other apps". */
    private fun openGalleryWindow() {
        (windows[GalleryWindow.KEY] as? GalleryWindow)?.let { existing ->
            existing.restore()
            existing.bringToFront()
            return
        }
        if (windows.size >= MAX_WINDOWS) {
            Toast.makeText(this, R.string.toast_max_windows, Toast.LENGTH_SHORT).show()
            return
        }
        val window = GalleryWindow(overlayContext, windowManager, mediaWindowBounds(), windowHost, scope)
        windows[GalleryWindow.KEY] = window
        window.show()
        raiseChrome()
    }

    /** The floating chooser for a page's file request; there is only ever one of these. */
    private fun openFilePickerWindow(accept: Array<String>?) {
        windows.remove(FilePickerWindow.KEY)?.dispose()
        if (windows.size >= MAX_WINDOWS) {
            FileChoice.cancelAny()
            Toast.makeText(this, R.string.toast_max_windows, Toast.LENGTH_SHORT).show()
            return
        }
        val window = FilePickerWindow(
            overlayContext,
            windowManager,
            mediaWindowBounds(),
            windowHost,
            scope,
            accept ?: emptyArray(),
        )
        windows[FilePickerWindow.KEY] = window
        window.show()
        raiseChrome()
    }

    /** Where a gallery or picker window starts: the default size, a step from the open ones. */
    private fun mediaWindowBounds(): Bounds {
        val screen = windowManager.screenInfo(overlayContext)
        return WindowGeometry.defaultBounds(
            screenWidth = screen.width,
            screenHeight = screen.height,
            widthFraction = floatDeck.settings.current.windowSize.widthFraction,
            index = windows.size,
            topInset = screen.topInset,
            cascadeStep = overlayContext.dp(26),
        )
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
            onTranslate = { openWebWindow(WebShortcut.TRANSLATE.url) },
            onDismiss = {
                floatDeck.settings.update { it.copy(bubbleEnabled = false) }
                handler.post {
                    syncBubble()
                    stopIfIdle()
                }
            },
        ).also { it.show() }
    }

    private fun syncMascot() {
        if (!floatDeck.settings.current.mascotEnabled) {
            mascot?.remove()
            mascot = null
            return
        }
        val existing = mascot
        if (existing != null) existing.applySettings()
        else mascot = MascotController(overlayContext, windowManager, floatDeck.settings, ::togglePanel).also { it.show() }
    }

    private fun togglePanel() {
        val open = panel
        if (open != null) open.dismiss() else showPanel()
    }

    private fun showPanel() {
        if (panel != null) return
        panel = PanelController(
            overlayContext, windowManager, floatDeck,
            openWindows = windows.values.map { OpenWindow(it.key, it.displayName, it.minimized) },
            onOpenWindow = { key -> windows[key]?.let { it.restore(); it.bringToFront() } },
            onMinimizeAll = { windows.values.toList().forEach { it.minimize() } },
            onRestoreAll = { windows.values.toList().forEach { it.restore() } },
            onCloseAll = ::closeAllWindows,
            onClosed = {
                panel = null
                handler.post(::stopIfIdle)
            },
        ).also { it.show() }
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
            val saved = if (settings.rememberAppBounds) floatDeck.settings.appWindowBounds(app.packageName) else null
            val bounds = if (saved == null) {
                WindowGeometry.defaultBounds(
                    screenWidth = screen.width,
                    screenHeight = screen.height,
                    widthFraction = settings.windowSize.widthFraction,
                    index = windows.size,
                    topInset = screen.topInset,
                    cascadeStep = overlayContext.dp(26),
                )
            } else {
                val (width, height) = WindowGeometry.clampSize(
                    saved.width, saved.height, screen.width, screen.height,
                    overlayContext.dp(200), overlayContext.dp(260), screen.topInset,
                )
                WindowGeometry.fitOnScreen(saved.copy(width = width, height = height),
                    screen.width, screen.height - screen.bottomInset, screen.topInset)
            }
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
            while (appWindows.isNotEmpty()) {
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
                            handled = appWindows.firstOrNull { it.virtualDisplayId == parts[1].toInt() }
                                ?.onOverlaysBlocked(parts[2]) == true
                        }
                        "keyboard" -> appWindows.forEach { it.onKeyboard(parts[1].toInt()) }
                    }
                }
                val tasks = withContext(Dispatchers.IO) {
                    runCatching { shell.rootTasks().map { RootTask.decode(it) } }.getOrNull()
                } ?: continue
                // A copy, because a window may remove itself.
                appWindows.forEach { it.onTasks(tasks) }
            }
        }
    }

    /** Keeps the minimized chips and the bubble above windows that were just (re)added. */
    private fun raiseChrome() {
        windows.values.forEach { it.raiseChip() }
        bubble?.raise()
        mascot?.raise()
    }

    private fun closeAllWindows() {
        windows.values.toList().forEach { it.close() }
    }

    private fun stopIfIdle() {
        val idle = !floatDeck.settings.current.bubbleEnabled && !floatDeck.settings.current.mascotEnabled &&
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
        private const val ACTION_WEB = "com.haruzakinatari.floatdeck.action.WEB"
        private const val ACTION_MEDIA_PICK = "com.haruzakinatari.floatdeck.action.MEDIA_PICK"
        private const val ACTION_GALLERY = "com.haruzakinatari.floatdeck.action.GALLERY"
        private const val ACTION_PICK = "com.haruzakinatari.floatdeck.action.PICK"
        private const val EXTRA_APP = "app"
        private const val EXTRA_URL = "url"
        private const val EXTRA_ACCEPT = "accept"
        private const val NOTIFICATION_ID = 1
        private const val MAX_WINDOWS = 4
        private const val SCREEN_POLL_MS = 1000L
        private const val WARM_UP_MS = 1_200L
        private const val TOUCH_SETTLE_MS = 400L

        var isRunning = false
            private set

        /** Applies the current settings: shows, updates or removes the bubble. */
        fun sync(context: Context) {
            if (!isRunning && !context.floatDeck.settings.current.bubbleEnabled && !context.floatDeck.settings.current.mascotEnabled) return
            start(context, Intent(context, FloatingService::class.java).setAction(ACTION_SYNC))
        }

        fun openWindow(context: Context, key: String) {
            start(context, Intent(context, FloatingService::class.java).setAction(ACTION_OPEN).putExtra(EXTRA_APP, key))
        }

        /** Opens [url] in a web window; needs only "Display over other apps". */
        fun openWeb(context: Context, url: String) {
            val action = if (url == WebShortcut.MEDIA.url) ACTION_MEDIA_PICK else ACTION_WEB
            start(context, Intent(context, FloatingService::class.java).setAction(action).putExtra(EXTRA_URL, url))
        }

        /** Opens the quick-launch panel; needs only "Display over other apps". */
        fun showPanel(context: Context) {
            start(context, Intent(context, FloatingService::class.java).setAction(ACTION_SHOW_PANEL))
        }

        /** Opens the gallery window with every photo and video on the phone. */
        fun openGallery(context: Context) {
            start(context, Intent(context, FloatingService::class.java).setAction(ACTION_GALLERY))
        }

        /** Opens the floating file picker; the page's upload callback is already in FileChoice. */
        fun openFilePick(context: Context, accept: Array<String>?) {
            start(
                context,
                Intent(context, FloatingService::class.java)
                    .setAction(ACTION_PICK)
                    .putExtra(EXTRA_ACCEPT, accept),
            )
        }

        private fun start(context: Context, intent: Intent) {
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
