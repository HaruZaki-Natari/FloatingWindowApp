package com.haruzakinatari.floatdeck.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import com.haruzakinatari.floatdeck.R

/**
 * A round floating chip: either the brand bubble (gradient + logo) or a minimized app (its icon
 * inside a gradient ring). Includes its own padding for the drop shadow.
 */
@SuppressLint("ViewConstructor")
internal class BubbleView(context: Context, private val appIcon: Bitmap? = null) : View(context) {

    var diameter: Int = context.dp(56)
        set(value) {
            field = value
            updateShader()
            requestLayout()
            invalidate()
        }

    /** Room around the circle for its drop shadow. */
    val shadowInset: Int = context.dp(8)
    val viewSize: Int get() = diameter + shadowInset * 2

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF171A26.toInt() }
    private val highlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dpF(1f)
        color = 0x40FFFFFF
    }
    private val glyph = context.getDrawable(R.drawable.ic_logo)!!.mutate()
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val iconBounds = RectF()

    init {
        updateShader()
    }

    private fun updateShader() {
        val start = shadowInset.toFloat()
        val end = (shadowInset + diameter).toFloat()
        fill.shader = LinearGradient(
            start, start, end, end,
            intArrayOf(0xFF9B6CFF.toInt(), 0xFF5B7CFA.toInt(), 0xFF22C7E8.toInt()),
            null,
            Shader.TileMode.CLAMP,
        )
        fill.setShadowLayer(context.dpF(6f), 0f, context.dpF(2.5f), 0x66000000)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(viewSize, viewSize)
    }

    override fun onDraw(canvas: Canvas) {
        val c = width / 2f
        val radius = diameter / 2f
        canvas.drawCircle(c, c, radius, fill)
        if (appIcon == null) {
            canvas.drawCircle(c, c, radius - context.dpF(1f), highlight)
            val half = (diameter * 0.26f).toInt()
            glyph.setBounds((c - half).toInt(), (c - half).toInt(), (c + half).toInt(), (c + half).toInt())
            glyph.draw(canvas)
        } else {
            canvas.drawCircle(c, c, radius - context.dpF(2.5f), plate)
            val half = diameter * 0.31f
            iconBounds.set(c - half, c - half, c + half, c + half)
            canvas.drawBitmap(appIcon, null, iconBounds, iconPaint)
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
