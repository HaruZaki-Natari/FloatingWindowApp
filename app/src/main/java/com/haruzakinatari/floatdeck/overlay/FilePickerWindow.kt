package com.haruzakinatari.floatdeck.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.view.WindowManager
import android.webkit.ValueCallback
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.engine.Bounds
import com.haruzakinatari.floatdeck.ui.theme.DeckColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * FloatDeck's own file chooser: a floating window over the page that asked for a file, so uploads
 * never leave the window for a full-screen file manager. The chosen file goes straight back to
 * the page through [FileChoice].
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class FilePickerWindow(
    context: Context,
    windowManager: WindowManager,
    initial: Bounds,
    host: OverlayFrame.Host,
    private val scope: CoroutineScope,
    private val accept: Array<String>,
) : OverlayFrame(context, windowManager, KEY, initial, host, "FloatDeck:$KEY") {

    override val minWidth = context.dp(220)
    override val minHeight = context.dp(240)

    override val label: String get() = context.getString(R.string.pick_title)
    override val icon: Bitmap = MediaTiles.badge(context, R.drawable.ic_open_in_new)

    /** The upload this window exists for; a newer request would make this one obsolete. */
    private val token: ValueCallback<Array<Uri>>? = FileChoice.pending

    private val grid = MediaTiles.grid(context, ::choose)
    private val empty = TextView(context)
    private var normalBounds: Bounds? = null
    private var focusable = true

    init {
        // A picker is a short-lived question: it takes the back key from the moment it opens.
        params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        root.onTouchStart = { event ->
            if (event.y > shadow + titleHeight) setFocusable(true)
            host.onInteraction()
        }
        root.onTouchOutside = { setFocusable(false) }
        root.onBack = ::back
    }

    override fun createTitleButtons(): List<View> = listOf(
        button(R.drawable.ic_minimize, R.string.action_minimize) { minimize() },
        button(R.drawable.ic_maximize, R.string.action_maximize) { toggleMaximize() },
        button(R.drawable.ic_close, R.string.action_close) { close() },
    )

    override fun createContent(width: Int, height: Int): View {
        val frame = FrameLayout(context)
        empty.text = context.getString(R.string.pick_empty)
        empty.setTextColor(DeckColors.palette.muted.toArgb())
        empty.gravity = android.view.Gravity.CENTER
        empty.useDeckFont(500)
        empty.textSize = 14f
        frame.addView(empty, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.addView(grid, FrameLayout.LayoutParams(MATCH, MATCH))
        grid.setEmptyView(empty)
        return frame
    }

    override fun onShown() {
        if (token == null) {
            close()
            return
        }
        val wanted = accept
        scope.launch {
            val tiles = withContext(Dispatchers.IO) { MediaTiles.queryForPick(context, wanted) }
            if (closed) return@launch
            (grid.adapter as MediaAdapter).submit(tiles)
        }
    }

    override fun restyle() {
        super.restyle()
        grid.setBackgroundColor(DeckColors.palette.surface.toArgb())
        empty.setTextColor(DeckColors.palette.muted.toArgb())
        (grid.adapter as? MediaAdapter)?.notifyDataSetChanged()
    }

    private fun choose(tile: MediaTile) {
        FileChoice.take(token, tile.uri)
        close()
    }

    private fun back() {
        FileChoice.drop(token)
        close()
    }

    private fun setFocusable(value: Boolean) {
        if (focusable == value || closed) return
        focusable = value
        params.flags = if (value) {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        update()
    }

    override fun minimize() {
        setFocusable(false)
        super.minimize()
    }

    private fun toggleMaximize() {
        val screen = windowManager.screenInfo(context)
        val full = Bounds(0, screen.topInset, screen.width, screen.height - screen.topInset - screen.bottomInset)
        val previous = normalBounds
        beforeKeyboard = null
        if (previous != null && bounds == full) {
            normalBounds = null
            setBounds(previous)
        } else {
            normalBounds = bounds
            setBounds(full)
        }
    }

    override fun release() {
        FileChoice.drop(token)
    }

    companion object {
        const val KEY = "filepick"

        /**
         * True when [accept] is something this window's grid can show: photos, videos, audio, any
         * document the phone lists, or "anything". Requests for other types (PDFs, text files, …)
         * go to Android's document picker, which lists every provider.
         */
        fun handles(accept: Array<String>): Boolean {
            val rules = accept.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            if (rules.isEmpty()) return true
            return rules.all { rule ->
                rule == "*/*" ||
                    rule.startsWith("video/") ||
                    rule.startsWith("audio/") ||
                    (rule.startsWith("image/") && rule != "image/svg+xml") ||
                    rule in FLOATING_EXTS
            }
        }

        private val FLOATING_EXTS = setOf(
            ".jpg", ".jpeg", ".png", ".gif", ".webp", ".avif", ".heic", ".heif", ".bmp", ".tif", ".tiff",
            ".mp4", ".webm", ".mkv", ".mov", ".m4v", ".3gp", ".avi", ".mpeg", ".mpg",
            ".mp3", ".ogg", ".wav", ".m4a", ".aac", ".amr", ".flac", ".opus",
        )
    }
}
