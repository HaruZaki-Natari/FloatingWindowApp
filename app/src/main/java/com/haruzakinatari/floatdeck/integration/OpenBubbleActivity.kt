package com.haruzakinatari.floatdeck.integration

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.annotation.RequiresApi
import com.haruzakinatari.floatdeck.MainActivity
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.engine.AppBubbles
import com.haruzakinatari.floatdeck.engine.BubbleState
import com.haruzakinatari.floatdeck.engine.Launcher

/**
 * The invisible step between "open this app" and its bubble. Android only opens a new bubble by
 * itself while the app posting it is on screen, and this activity is that moment. Launcher
 * shortcuts for bubbled apps point here too.
 */
class OpenBubbleActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var started = false
    private var retried = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Recreated after the work was already done.
        if (savedInstanceState != null) finish()
    }

    override fun onResume() {
        super.onResume()
        // Normally focus follows at once. Don't hang around invisibly if it never does.
        handler.postDelayed(::postBubble, FOCUS_TIMEOUT_MS)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) postBubble()
    }

    private fun postBubble() {
        if (started || isFinishing) return
        started = true
        val component = intent.getStringExtra(EXTRA_APP)?.let(ComponentName::unflattenFromString)
        if (component == null) {
            finish()
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || AppBubbles.state(this) != BubbleState.READY) {
            // A shortcut outlived the switches it needs: show where to turn them back on.
            Toast.makeText(applicationContext, R.string.toast_need_engine, Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        bubble(component)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun bubble(component: ComponentName) {
        val since = System.currentTimeMillis()
        try {
            AppBubbles.post(this, component)
        } catch (e: Exception) {
            Log.w("FloatDeck", "Couldn't post a bubble for $component", e)
            openNormally(component)
            return
        }
        awaitBubble(component, since, deadline = SystemClock.uptimeMillis() + DECISION_TIMEOUT_MS)
    }

    /**
     * Android silently turns down some apps (those that can't be resized, for one): their bubble
     * just never appears. Stay until it does, and if it hasn't by the deadline, open the app the
     * ordinary way.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun awaitBubble(component: ComponentName, since: Long, deadline: Long) {
        when {
            AppBubbles.hasBubbled(this, component, since) ->
                watchBubble(component, since, until = SystemClock.uptimeMillis() + SETTLE_MS)
            SystemClock.uptimeMillis() < deadline ->
                handler.postDelayed({ awaitBubble(component, since, deadline) }, CHECK_INTERVAL_MS)
            else -> openNormally(component)
        }
    }

    /**
     * On Android 14 and newer, an app that was already open can't move into a bubble: Android
     * closes the app and takes the new bubble away again. With the app closed, a second try works.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun watchBubble(component: ComponentName, since: Long, until: Long) {
        when {
            !AppBubbles.hasBubbled(this, component, since) -> {
                if (retried) {
                    openNormally(component)
                } else {
                    retried = true
                    handler.postDelayed({ bubble(component) }, RETRY_DELAY_MS)
                }
            }
            SystemClock.uptimeMillis() < until ->
                handler.postDelayed({ watchBubble(component, since, until) }, CHECK_INTERVAL_MS)
            else -> finish()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun openNormally(component: ComponentName) {
        AppBubbles.cancel(this, component)
        Toast.makeText(applicationContext, R.string.toast_bubble_refused, Toast.LENGTH_SHORT).show()
        Launcher.openNormally(this, component)
        finish()
    }

    companion object {
        private const val EXTRA_APP = "app"
        private const val FOCUS_TIMEOUT_MS = 700L
        private const val CHECK_INTERVAL_MS = 50L
        /** Android normally decides within a few hundred milliseconds. */
        private const val DECISION_TIMEOUT_MS = 1_500L
        /** How long a new bubble is watched in case Android takes it away again. */
        private const val SETTLE_MS = 2_000L
        private const val RETRY_DELAY_MS = 250L

        fun intent(context: Context, component: ComponentName): Intent =
            Intent(context, OpenBubbleActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_APP, component.flattenToString())
    }
}
