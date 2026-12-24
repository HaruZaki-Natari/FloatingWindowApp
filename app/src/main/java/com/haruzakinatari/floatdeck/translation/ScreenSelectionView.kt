package com.haruzakinatari.floatdeck.translation

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.haruzakinatari.floatdeck.R

internal data class ScreenWord(val bounds: Rect, val text: String)

/** Displays a single captured image and allows the user to select an OCR word or line. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class ScreenSelectionView(
    context: Context,
    private val image: Bitmap,
    private val words: List<ScreenWord>,
    private val lines: List<ScreenWord>,
    private val onSelected: (String) -> Unit,
) : View(context) {
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xBB76D9FF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
    }
    private val destination = RectF()
    var useLines: Boolean = false
        set(value) { field = value; invalidate() }

    init {
        contentDescription = context.getString(R.string.screen_translate_hint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (image.isRecycled) return
        destination.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(image, null, destination, imagePaint)
        val xScale = width.toFloat() / image.width
        val yScale = height.toFloat() / image.height
        canvas.save()
        canvas.scale(xScale, yScale)
        (if (useLines) lines else words).forEach { word -> canvas.drawRect(word.bounds, boxPaint) }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP && width > 0 && height > 0) {
            val x = (event.x * image.width / width).toInt()
            val y = (event.y * image.height / height).toInt()
            val selected = (if (useLines) lines else words)
                .filter { it.text.isNotBlank() && it.bounds.contains(x, y) }
                .minByOrNull { it.bounds.width().toLong() * it.bounds.height() }
            if (selected != null) onSelected(selected.text)
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
