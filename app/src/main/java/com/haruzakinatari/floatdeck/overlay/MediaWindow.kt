package com.haruzakinatari.floatdeck.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.VideoView
import android.widget.Toast
import androidx.core.graphics.drawable.toBitmap
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.engine.Bounds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/** A document chosen by the user, displayed locally in a draggable floating window. */
internal class MediaWindow(
    context: Context,
    windowManager: WindowManager,
    key: String,
    initial: Bounds,
    host: Host,
    private val uri: Uri,
    private val video: Boolean,
    private val grantOwner: Any,
    private val scope: CoroutineScope,
) : OverlayFrame(context, windowManager, key, initial, host, "FloatDeck:$key") {
    override val label: String get() = context.getString(if (video) R.string.media_video else R.string.media_image)
    override val icon: Bitmap = context.getDrawable(R.drawable.ic_play)!!.toBitmap(context.dp(48), context.dp(48))
    private var player: VideoView? = null
    private var image: ImageView? = null
    private var bitmap: Bitmap? = null
    private var job: Job? = null

    override fun createTitleButtons(): List<View> = listOf(
        button(R.drawable.ic_minimize, R.string.action_minimize) { minimize() },
        button(R.drawable.ic_close, R.string.action_close) { close() },
    )

    override fun createContent(width: Int, height: Int): View {
        val frame = FrameLayout(context).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        if (video) {
            val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val v = VideoView(context)
            player = v
            content.addView(v, LinearLayout.LayoutParams(MATCH, 0, 1f))
            val controls = LinearLayout(context).apply { gravity = Gravity.CENTER }
            fun control(label: Int, action: () -> Unit) = TextView(context).apply {
                setText(label)
                setTextColor(android.graphics.Color.WHITE)
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
                setOnClickListener { action() }
            }
            controls.addView(control(R.string.media_back_ten) { v.seekTo((v.currentPosition - 10_000).coerceAtLeast(0)) })
            controls.addView(control(R.string.media_play_pause) { if (v.isPlaying) v.pause() else v.start() })
            controls.addView(control(R.string.media_forward_ten) { v.seekTo((v.currentPosition + 10_000).coerceAtMost(v.duration.coerceAtLeast(0))) })
            content.addView(controls, LinearLayout.LayoutParams(MATCH, WRAP))
            frame.addView(content, FrameLayout.LayoutParams(MATCH, MATCH))
            v.setOnErrorListener { _, _, _ ->
                Toast.makeText(context, R.string.media_error, Toast.LENGTH_LONG).show()
                true
            }
            v.setOnPreparedListener { it.isLooping = false; v.start() }
            v.setVideoURI(uri)
        } else {
            image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            frame.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
            job = scope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    runCatching {
                        val source = ImageDecoder.createSource(context.contentResolver, uri)
                        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                            val dimension = maxOf(info.size.width, info.size.height)
                            decoder.setTargetSampleSize(ceil(dimension / 2048.0).toInt().coerceAtLeast(1))
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        }
                    }.getOrNull()
                }
                if (closed) { decoded?.recycle(); return@launch }
                if (decoded == null) Toast.makeText(context, R.string.media_error, Toast.LENGTH_LONG).show()
                else { bitmap = decoded; image?.setImageBitmap(decoded) }
            }
        }
        return frame
    }

    override fun onClosing() {
        job?.cancel()
        job = null
    }

    override fun release() {
        player?.stopPlayback()
        player = null
        image?.setImageDrawable(null)
        image = null
        bitmap?.recycle()
        bitmap = null
        FilePickerBroker.release(context, grantOwner)
    }
}
