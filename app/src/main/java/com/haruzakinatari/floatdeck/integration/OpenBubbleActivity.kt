package com.haruzakinatari.floatdeck.integration

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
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
        val since = System.currentTimeMillis()
        try {
            AppBubbles.post(this, component)
        } catch (e: Exception) {
            Log.w("FloatDeck", "Couldn't post a bubble for $component", e)
            openNormally(component)
            return
        }
        confirm(component, since, attempt = 0)
    }

    /**
     * Android silently turns down some apps (those that can't be resized, for one). Stay until it
     * has decided, so that such an app can still be opened the ordinary way.
     */
    private fun confirm(component: ComponentName, since: Long, attempt: Int) {
        when (AppBubbles.becameBubble(this, component, since)) {
            true -> finish()
            false -> openNormally(component)
            null ->
                if (attempt < CONFIRM_ATTEMPTS) {
                    handler.postDelayed({ confirm(component, since, attempt + 1) }, CONFIRM_INTERVAL_MS)
                } else {
                    openNormally(component)
                }
        }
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
        private const val CONFIRM_INTERVAL_MS = 30L
        private const val CONFIRM_ATTEMPTS = 60

        fun intent(context: Context, component: ComponentName): Intent =
            Intent(context, OpenBubbleActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_APP, component.flattenToString())
    }
}
