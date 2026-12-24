package com.haruzakinatari.floatdeck.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.MediaController
import android.widget.TextView
import android.widget.VideoView
import androidx.compose.ui.graphics.toArgb
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.engine.Bounds
import com.haruzakinatari.floatdeck.ui.theme.DeckColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Every photo and video on the phone, newest first, in a floating window. Tapping one plays or
 * shows it right there, so opening media never jumps out to a full-screen app.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class GalleryWindow(
    context: Context,
    windowManager: WindowManager,
    initial: Bounds,
    host: OverlayFrame.Host,
    private val scope: CoroutineScope,
) : OverlayFrame(context, windowManager, KEY, initial, host, "FloatDeck:$KEY") {

    override val minWidth = context.dp(240)
    override val minHeight = context.dp(260)

    override val label: String get() = context.getString(R.string.gallery_title)
    override val icon: Bitmap = MediaTiles.badge(context, R.drawable.ic_gallery)

    private val grid = MediaTiles.grid(context, ::openTile)
    private val empty = TextView(context)
    private val viewer = FrameLayout(context)
    private var video: VideoView? = null
    private var controller: MediaController? = null
    private var normalBounds: Bounds? = null
    private var focusable = false

    init {
        root.onTouchStart = { event ->
            if (event.y > shadow + titleHeight) setFocusable(true)
            host.onInteraction()
        }
        root.onTouchOutside = { setFocusable(false) }
        root.onBack = ::back
        viewer.visibility = View.GONE
        viewer.setBackgroundColor(0xFF000000.toInt())
    }

    override fun createTitleButtons(): List<View> = listOf(
        button(R.drawable.ic_minimize, R.string.action_minimize) { minimize() },
        button(R.drawable.ic_maximize, R.string.action_maximize) { toggleMaximize() },
        button(R.drawable.ic_close, R.string.action_close) { close() },
    )

    override fun createContent(width: Int, height: Int): View {
        val frame = FrameLayout(context)
        empty.text = context.getString(R.string.gallery_empty)
        empty.setTextColor(DeckColors.palette.muted.toArgb())
        empty.gravity = Gravity.CENTER
        empty.useDeckFont(500)
        empty.textSize = 14f
        frame.addView(empty, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.addView(grid, FrameLayout.LayoutParams(MATCH, MATCH))
        grid.setEmptyView(empty)
        frame.addView(viewer, FrameLayout.LayoutParams(MATCH, MATCH))
        return frame
    }

    override fun onShown() {
        scope.launch {
            val tiles = withContext(Dispatchers.IO) { MediaTiles.queryGallery(context) }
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

    private fun back() {
        if (viewer.visibility == View.VISIBLE) hideViewer() else minimize()
    }

    private fun openTile(tile: MediaTile) {
        when (tile.kind) {
            MediaTile.Kind.VIDEO -> openVideo(tile)
            MediaTile.Kind.IMAGE -> openImage(tile)
            MediaTile.Kind.DOCUMENT -> Unit
        }
    }

    private fun openVideo(tile: MediaTile) {
        hideViewer()
        val player = VideoView(context)
        video = player
        val controls = MediaController(context)
        controls.setAnchorView(player)
        player.setMediaController(controls)
        controller = controls
        player.setVideoURI(tile.uri)
        player.contentDescription = "viewing " + tile.name
        player.setOnCompletionListener { hideViewer() }
        viewer.addView(player, FrameLayout.LayoutParams(MATCH, MATCH))
        viewer.visibility = View.VISIBLE
        player.start()
    }

    private fun openImage(tile: MediaTile) {
        hideViewer()
        val picture = ImageView(context)
        picture.scaleType = ImageView.ScaleType.FIT_CENTER
        picture.contentDescription = "viewing " + tile.name
        viewer.addView(picture, FrameLayout.LayoutParams(MATCH, MATCH))
        viewer.visibility = View.VISIBLE
        scope.launch(Dispatchers.IO) {
            val bit = MediaTiles.fullImage(context, tile.uri)
            picture.post {
                if (bit != null && viewer.indexOfChild(picture) >= 0) picture.setImageBitmap(bit)
            }
        }
    }

    private fun hideViewer() {
        controller?.hide()
        controller = null
        video?.stopPlayback()
        video = null
        viewer.removeAllViews()
        viewer.visibility = View.GONE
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
        hideViewer()
    }

    companion object {
        const val KEY = "gallery"
    }
}
