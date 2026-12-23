package com.haruzakinatari.floatdeck.overlay

import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.haruzakinatari.floatdeck.FloatDeckApp
import com.haruzakinatari.floatdeck.MainActivity
import com.haruzakinatari.floatdeck.data.AppEntry
import com.haruzakinatari.floatdeck.engine.Launcher
import com.haruzakinatari.floatdeck.translation.ScreenTranslateActivity
import com.haruzakinatari.floatdeck.ui.LaunchPanel
import com.haruzakinatari.floatdeck.ui.OpenWindow
import com.haruzakinatari.floatdeck.ui.theme.FloatDeckTheme

/** The quick launch sheet that opens from the bubble. */
internal class PanelController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val deck: FloatDeckApp,
    private val openWindows: List<OpenWindow>,
    private val onOpenWindow: (String) -> Unit,
    private val onMinimizeAll: () -> Unit,
    private val onRestoreAll: () -> Unit,
    private val onCloseAll: () -> Unit,
    private val onClosed: () -> Unit,
) {
    private val owner = OverlayOwner()
    private var dismissing by mutableStateOf(false)
    private var attached = false
    private val root = PanelRootView(context) { dismiss() }

    fun show() {
        owner.start()
        root.setViewTreeLifecycleOwner(owner)
        root.setViewTreeSavedStateRegistryOwner(owner)
        val compose = ComposeView(context)
        compose.setContent {
            FloatDeckTheme {
                LaunchPanel(
                    deck = deck,
                    dismissing = dismissing,
                    onDismiss = ::dismiss,
                    onLaunch = ::launch,
                    onOpenWeb = ::openWeb,
                    onOpenDeck = ::openDeck,
                    onScreenTranslate = ::screenTranslate,
                    openWindows = openWindows,
                    onOpenWindow = { key -> dismiss(); onOpenWindow(key) },
                    onMinimizeAll = { dismiss(); onMinimizeAll() },
                    onRestoreAll = { dismiss(); onRestoreAll() },
                    onCloseAll = { dismiss(); onCloseAll() },
                )
            }
        }
        root.addView(compose)

        val params = overlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            "FloatDeck:panel",
        )
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && windowManager.isCrossWindowBlurEnabled) {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            params.blurBehindRadius = context.dp(24)
        }
        windowManager.addView(root, params)
        attached = true
        root.requestFocus()
    }

    fun dismiss() {
        if (dismissing || !attached) return
        dismissing = true
        root.postDelayed(::remove, EXIT_MS)
    }

    fun remove() {
        if (!attached) return
        attached = false
        windowManager.removeView(root)
        owner.destroy()
        onClosed()
    }

    private fun launch(app: AppEntry) {
        dismiss()
        Launcher.openFloating(context, app)
    }

    private fun openWeb(url: String) {
        dismiss()
        FloatingService.openWeb(context, url)
    }

    private fun screenTranslate() {
        dismiss()
        context.startActivity(Intent(context, ScreenTranslateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun openDeck() {
        dismiss()
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private companion object {
        const val EXIT_MS = 170L
    }
}

private class PanelRootView(context: Context, private val onBack: () -> Unit) : FrameLayout(context) {

    private var backRegistration: Any? = null

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backRegistration = BackRegistration.register(this, onBack)
        }
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backRegistration?.let { BackRegistration.unregister(this, it) }
        }
        super.onDetachedFromWindow()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) onBack()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
