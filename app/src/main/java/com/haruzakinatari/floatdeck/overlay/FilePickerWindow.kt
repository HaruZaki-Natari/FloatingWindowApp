package com.haruzakinatari.floatdeck.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.view.WindowManager
import android.webkit.ValueCallback
import android.widget.FrameLayout
import android.widget.LinearLayout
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

    /** True when the page may receive several files: taps then select, the bar sends them. */
    private val multi = FileChoice.allowMultiple
    private val chosen = LinkedHashSet<MediaTile>()
    private val grid = MediaTiles.grid(context, ::choose) { it in chosen }
    private val empty = TextView(context)
    private var countLabel: TextView? = null
    private var addButton: TextView? = null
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
        if (multi) {
            frame.addView(
                createConfirmBar(),
                FrameLayout.LayoutParams(MATCH, WRAP, android.view.Gravity.BOTTOM),
            )
            grid.setPadding(grid.paddingLeft, grid.paddingTop, grid.paddingRight, context.dp(56))
        }
        return frame
    }

    /** The bottom bar of a multi-file request: how many are ticked and the button that sends them. */
    private fun createConfirmBar(): View {
        val palette = DeckColors.palette
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surfaceHigh.toArgb())
            setPadding(context.dp(16), context.dp(10), context.dp(16), context.dp(10))
        }
        countLabel = TextView(context).apply {
            setTextColor(palette.muted.toArgb())
            textSize = 14f
            useDeckFont(600)
        }
        addButton = TextView(context).apply {
            text = context.getString(R.string.pick_add, 0)
            contentDescription = "confirm-selection"
            setTextColor(palette.onSurface.toArgb())
            textSize = 14f
            useDeckFont(700)
            gravity = android.view.Gravity.CENTER
            setPadding(context.dp(16), context.dp(8), context.dp(16), context.dp(8))
            background = roundRect(palette.primary.toArgb(), context.dpF(18f))
            setOnClickListener { confirmSelection() }
            visibility = View.GONE
        }
        bar.addView(countLabel, LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(addButton, LinearLayout.LayoutParams(WRAP, WRAP))
        updateBar()
        return bar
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
        countLabel?.setTextColor(DeckColors.palette.muted.toArgb())
        addButton?.apply {
            setTextColor(DeckColors.palette.onSurface.toArgb())
            background = roundRect(DeckColors.palette.primary.toArgb(), context.dpF(18f))
        }
        (grid.adapter as? MediaAdapter)?.notifyDataSetChanged()
    }

    private fun choose(tile: MediaTile) {
        if (!multi) {
            FileChoice.take(token, arrayOf(tile.uri))
            close()
            return
        }
        if (!chosen.remove(tile)) chosen.add(tile)
        (grid.adapter as MediaAdapter).notifyDataSetChanged()
        updateBar()
    }

    private fun updateBar() {
        val count = chosen.size
        countLabel?.text = context.getString(R.string.pick_selected, count)
        addButton?.apply {
            text = context.getString(R.string.pick_add, count)
            visibility = if (count > 0) View.VISIBLE else View.GONE
        }
    }

    private fun confirmSelection() {
        if (chosen.isEmpty()) return
        FileChoice.take(token, chosen.map { it.uri }.toTypedArray())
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
