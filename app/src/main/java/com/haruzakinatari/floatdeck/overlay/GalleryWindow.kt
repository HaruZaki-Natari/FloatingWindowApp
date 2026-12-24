package com.haruzakinatari.floatdeck.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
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
    private var video: VideoView? = null
    private var controller: MediaController? = null
    /** The grid as it was last shown, so a swipe in the viewer knows its neighbours. */
    private var tiles: List<MediaTile> = emptyList()
    /** The photo on screen, found by identity in [tiles] at swipe time so a refreshed grid cannot stale it. */
    private var current: MediaTile? = null
    private var normalBounds: Bounds? = null
    private var focusable = false

    /** Horizontal drags over the open photo are claimed for stepping, pager style. */
    private var dragX = 0f
    private var dragY = 0f
    private var dragging = false

    private val viewer = object : FrameLayout(context) {
        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragX = event.x
                    dragY = event.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> if (!dragging && event.pointerCount == 1) {
                    val dx = kotlin.math.abs(event.x - dragX)
                    val dy = kotlin.math.abs(event.y - dragY)
                    if (dx > ViewConfiguration.get(context).scaledTouchSlop && dx > dy * 2) {
                        dragging = true
                    }
                }
            }
            return dragging
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - dragX
                    val wasDragging = dragging
                    dragging = false
                    if (wasDragging && kotlin.math.abs(dx) > ViewConfiguration.get(context).scaledTouchSlop * 2) {
                        step(if (dx < 0f) 1 else -1)
                    }
                }
                MotionEvent.ACTION_CANCEL -> dragging = false
            }
            return true
        }
    }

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
            val list = withContext(Dispatchers.IO) { MediaTiles.queryGallery(context) }
            if (closed) return@launch
            tiles = list
            (grid.adapter as MediaAdapter).submit(list)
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
        current = tile
        val position = tiles.indexOfFirst { it.uri == tile.uri }
        viewer.contentDescription = "swipe-index ${position + 1}/${tiles.size}"
        when (tile.kind) {
            MediaTile.Kind.VIDEO -> openVideo(tile)
            MediaTile.Kind.IMAGE -> openImage(tile)
            MediaTile.Kind.DOCUMENT -> Unit
        }
    }

    /** Steps to the next (delta 1) or previous (delta -1) photo or video, stopping at either end. */
    private fun step(delta: Int) {
        val list = tiles
        val position = list.indexOfFirst { it.uri == current?.uri }
        if (position < 0) return
        var next = position + delta
        while (next in list.indices) {
            val tile = list[next]
            if (tile.kind != MediaTile.Kind.DOCUMENT) {
                openTile(tile)
                return
            }
            next += delta
        }
    }

    /** A horizontal flick anywhere over the viewer steps the gallery; other touches fall through. */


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
        val picture = ZoomImageView(context)
        picture.contentDescription = "viewing " + tile.name
        picture.onSwipe = ::step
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
