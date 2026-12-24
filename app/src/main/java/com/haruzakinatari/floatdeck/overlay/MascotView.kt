package com.haruzakinatari.floatdeck.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.haruzakinatari.floatdeck.data.MascotStyle
import kotlin.math.sin

/** Lightweight local drawing; does not read screen content or use a network service. */
internal class MascotPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    fun draw(canvas: Canvas, left: Float, top: Float, size: Float, style: MascotStyle, phase: Float) {
        val save = canvas.save()
        canvas.translate(left, top)
        canvas.scale(size / 100f, size / 100f)
        val bounce = sin(phase.toDouble()).toFloat() * 1.5f
        canvas.translate(0f, bounce)
        val fur = if (style == MascotStyle.CAT) 0xFFFFD5AD.toInt() else 0xFFF8F2FF.toInt()
        val inner = if (style == MascotStyle.CAT) 0xFFF7A6A6.toInt() else 0xFFF5B5D4.toInt()
        paint.style = Paint.Style.FILL
        paint.color = 0x33000000
        canvas.drawOval(16f, 88f, 84f, 97f, paint)
        paint.color = fur
        canvas.drawCircle(78f, 73f, 13f, paint)
        canvas.drawOval(19f, 40f, 81f, 91f, paint)
        if (style == MascotStyle.CAT) {
            path.reset(); path.moveTo(23f, 36f); path.lineTo(25f, 8f); path.lineTo(43f, 25f); path.close()
            canvas.drawPath(path, paint)
            path.reset(); path.moveTo(57f, 25f); path.lineTo(75f, 8f); path.lineTo(77f, 36f); path.close()
            canvas.drawPath(path, paint)
            paint.color = inner
            path.reset(); path.moveTo(28f, 29f); path.lineTo(29f, 17f); path.lineTo(37f, 27f); path.close()
            canvas.drawPath(path, paint)
            path.reset(); path.moveTo(63f, 27f); path.lineTo(71f, 17f); path.lineTo(72f, 29f); path.close()
            canvas.drawPath(path, paint)
        } else {
            canvas.drawOval(24f, 0f, 40f, 45f, paint)
            canvas.drawOval(60f, 0f, 76f, 45f, paint)
            paint.color = inner
            canvas.drawOval(29f, 6f, 35f, 33f, paint)
            canvas.drawOval(65f, 6f, 71f, 33f, paint)
        }
        paint.color = fur
        canvas.drawOval(15f, 24f, 85f, 75f, paint)
        canvas.drawOval(22f, 77f, 42f, 91f, paint)
        canvas.drawOval(58f, 77f, 78f, 91f, paint)
        paint.color = 0xFF403039.toInt()
        canvas.drawCircle(38f, 48f, 3.2f, paint)
        canvas.drawCircle(62f, 48f, 3.2f, paint)
        paint.color = 0xFFE38F9A.toInt()
        canvas.drawCircle(28f, 57f, 4.5f, paint)
        canvas.drawCircle(72f, 57f, 4.5f, paint)
        canvas.drawCircle(50f, 56f, 2.3f, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(37f, 47f, 1f, paint)
        canvas.drawCircle(61f, 47f, 1f, paint)
        canvas.restoreToCount(save)
    }
}

@SuppressLint("ViewConstructor")
internal class MascotView(context: Context) : View(context) {
    var style = MascotStyle.CAT
        set(value) { field = value; invalidate() }
    var phase = 0f
        set(value) { field = value; invalidate() }
    private val painter = MascotPainter()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        painter.draw(canvas, (width - size) / 2, (height - size) / 2, size, style, phase)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
