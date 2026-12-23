package com.haruzakinatari.floatdeck.translation

import android.app.Activity
import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.haruzakinatari.floatdeck.FloatDeckApp
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.overlay.dp
import com.haruzakinatari.floatdeck.overlay.dpF
import com.haruzakinatari.floatdeck.overlay.overlayParams
import com.haruzakinatari.floatdeck.overlay.roundRect
import com.haruzakinatari.floatdeck.overlay.screenInfo

/** One-shot, user-consented screenshot. Images and OCR text remain in memory on this device. */
class ScreenTranslateService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var screenshot: Bitmap? = null
    private var resultOverlay: FrameLayout? = null
    private var translator: Translator? = null
    private var active = false
    private var captured = false
    private var sequence = 0

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (active && !captured) fail(R.string.screen_translate_error)
        }
    }
    private val timeout = Runnable { if (active && !captured) fail(R.string.screen_translate_capture_timeout) }
    private val recognitionTimeout = Runnable { if (active && resultOverlay == null) fail(R.string.screen_translate_error) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A projection consent token is single-use. Do not start a second session over the first.
        if (active) return START_NOT_STICKY
        if (!Settings.canDrawOverlays(this) || intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_CAPTURE_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Intent>(EXTRA_CAPTURE_DATA)
        }
        val result = intent.getIntExtra(EXTRA_RESULT, Activity.RESULT_CANCELED)
        if (data == null || result != Activity.RESULT_OK) {
            stopSelf()
            return START_NOT_STICKY
        }
        active = true
        try {
            val notification = notification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else startForeground(NOTIFICATION_ID, notification)
            projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(result, data)
            if (projection == null) throw IllegalStateException("No media projection")
            projection?.registerCallback(projectionCallback, handler)
            // Let the permission activity and quick panel disappear before capturing.
            handler.postDelayed({ if (active && !captured) beginCapture() }, 700)
            handler.postDelayed(timeout, 10_000)
        } catch (_: Exception) {
            fail(R.string.screen_translate_error)
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification = NotificationCompat.Builder(this, FloatDeckApp.CHANNEL_FLOATING)
        .setSmallIcon(R.drawable.ic_logo)
        .setContentTitle(getString(R.string.screen_translate_notification))
        .setContentText(getString(R.string.screen_translate_notification_desc))
        .setOngoing(true).setSilent(true).build()

    private fun beginCapture() {
        try {
            val screen = wm.screenInfo(this)
            require(screen.width > 0 && screen.height > 0 && screen.width.toLong() * screen.height <= 20_000_000L)
            val imageReader = ImageReader.newInstance(screen.width, screen.height, PixelFormat.RGBA_8888, 2)
            reader = imageReader
            imageReader.setOnImageAvailableListener({ source ->
                if (!active || captured) return@setOnImageAvailableListener
                val image = runCatching { source.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                val bitmap = try {
                    val plane = image.planes[0]
                    require(plane.pixelStride == 4)
                    val paddedWidth = image.width + (plane.rowStride - plane.pixelStride * image.width) / plane.pixelStride
                    require(paddedWidth > 0 && paddedWidth.toLong() * image.height <= 24_000_000L)
                    val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
                    try {
                        padded.copyPixelsFromBuffer(plane.buffer)
                        val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
                        if (cropped !== padded) padded.recycle()
                        cropped
                    } catch (error: Throwable) {
                        padded.recycle()
                        throw error
                    }
                } catch (_: Throwable) {
                    null
                } finally {
                    image.close()
                }
                if (bitmap == null) {
                    fail(R.string.screen_translate_error)
                    return@setOnImageAvailableListener
                }
                captured = true
                handler.removeCallbacks(timeout)
                stopProjection()
                screenshot = bitmap
                recognize(bitmap)
            }, handler)
            display = projection?.createVirtualDisplay("FloatDeck screen translation", screen.width, screen.height,
                resources.displayMetrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.surface, null, handler) ?: throw IllegalStateException("No display")
        } catch (_: Exception) {
            fail(R.string.screen_translate_error)
        }
    }

    private fun recognize(bitmap: Bitmap) {
        Toast.makeText(this, R.string.screen_translate_status, Toast.LENGTH_SHORT).show()
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        handler.postDelayed(recognitionTimeout, 30_000)
        val task = try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
        } catch (_: Exception) {
            recognizer.close()
            fail(R.string.screen_translate_error)
            return
        }
        task
            .addOnSuccessListener { result ->
                if (!active) return@addOnSuccessListener
                val lines = mutableListOf<ScreenWord>()
                val words = mutableListOf<ScreenWord>()
                result.textBlocks.forEach { block -> block.lines.forEach { line ->
                    line.boundingBox?.let { lines.add(ScreenWord(Rect(it), line.text)) }
                    line.elements.forEach { word -> word.boundingBox?.let { words.add(ScreenWord(Rect(it), word.text)) } }
                } }
                if (words.isEmpty()) fail(R.string.screen_translate_empty)
                else showResult(bitmap, words, lines)
            }
            .addOnFailureListener { if (active) fail(R.string.screen_translate_error) }
            .addOnCompleteListener {
                handler.removeCallbacks(recognitionTimeout)
                recognizer.close()
            }
    }

    private fun showResult(bitmap: Bitmap, words: List<ScreenWord>, lines: List<ScreenWord>) {
        try {
            val root = FrameLayout(this)
            val resultText = TextView(this).apply {
                setText(R.string.screen_translate_hint)
                setTextColor(Color.WHITE)
                textSize = 16f
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = roundRect(0xEE202838.toInt(), dpF(14f))
            }
            val page = ScreenSelectionView(this, bitmap, words, lines) { text -> translate(text, resultText) }
            root.addView(page, FrameLayout.LayoutParams(-1, -1))
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = roundRect(0xEE202838.toInt(), dpF(14f))
            }
            fun action(label: Int, click: () -> Unit) = TextView(this).apply {
                setText(label)
                setTextColor(Color.WHITE)
                textSize = 14f
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener { click() }
            }
            top.addView(action(R.string.screen_translate_words) { page.useLines = false })
            top.addView(action(R.string.screen_translate_lines) { page.useLines = true })
            top.addView(action(R.string.action_close) { stopSelf() })
            root.addView(top, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = wm.screenInfo(this@ScreenTranslateService).topInset + dp(8)
            })
            root.addView(resultText, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
                setMargins(dp(12), 0, dp(12), wm.screenInfo(this@ScreenTranslateService).bottomInset + dp(12))
            })
            val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
            wm.addView(root, overlayParams(-1, -1, flags, "FloatDeck:screen-translate"))
            resultOverlay = root
        } catch (_: Exception) {
            fail(R.string.screen_translate_error)
        }
    }

    private fun translate(text: String, result: TextView) {
        val request = ++sequence
        result.setText(R.string.screen_translate_loading)
        val client = translator ?: Translation.getClient(TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH).setTargetLanguage(TranslateLanguage.THAI).build()).also { translator = it }
        client.downloadModelIfNeeded().addOnSuccessListener {
            if (!active || request != sequence) return@addOnSuccessListener
            client.translate(text).addOnSuccessListener { translated ->
                if (active && request == sequence) result.text = getString(R.string.screen_translate_result, text, translated)
            }.addOnFailureListener { if (active && request == sequence) result.setText(R.string.screen_translate_download_failed) }
        }.addOnFailureListener { if (active && request == sequence) result.setText(R.string.screen_translate_download_failed) }
    }

    private fun stopProjection() {
        reader?.setOnImageAvailableListener(null, null)
        display?.release()
        display = null
        reader?.close()
        reader = null
        projection?.unregisterCallback(projectionCallback)
        projection?.stop()
        projection = null
    }

    private fun fail(message: Int) {
        if (!active) return
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        stopSelf()
    }

    override fun onDestroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        runCatching { stopProjection() }
        resultOverlay?.let { runCatching { wm.removeViewImmediate(it) } }
        resultOverlay = null
        translator?.close()
        translator = null
        // OCR may still hold the bitmap asynchronously. Drop our reference rather than recycling
        // it while ML Kit could be using it; it is never written to disk.
        screenshot = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RESULT = "result"
        const val EXTRA_CAPTURE_DATA = "capture_data"
        private const val NOTIFICATION_ID = 2402
    }
}
