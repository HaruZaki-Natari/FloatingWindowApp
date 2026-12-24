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
import androidx.compose.ui.graphics.toArgb
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.data.BubbleStyle
import com.haruzakinatari.floatdeck.data.MascotStyle
import com.haruzakinatari.floatdeck.ui.theme.DeckColors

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

    var style: BubbleStyle = BubbleStyle.CLASSIC
        set(value) { field = value; invalidate() }
    private val mascotPainter = MascotPainter()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG)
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
        val palette = DeckColors.palette
        fill.shader = LinearGradient(
            start, start, end, end,
            palette.brand.map { it.toArgb() }.toIntArray(),
            null,
            Shader.TileMode.CLAMP,
        )
        plate.color = palette.surface.toArgb()
        fill.setShadowLayer(context.dpF(6f), 0f, context.dpF(2.5f), 0x66000000)
    }

    /** Picks up a changed theme. */
    fun restyle() {
        updateShader()
        invalidate()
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
            if (style == BubbleStyle.CLASSIC) {
                val half = (diameter * 0.26f).toInt()
                glyph.setBounds((c - half).toInt(), (c - half).toInt(), (c + half).toInt(), (c + half).toInt())
                glyph.draw(canvas)
            } else {
                val mascotSize = diameter * 0.78f
                mascotPainter.draw(canvas, c - mascotSize / 2, c - mascotSize / 2, mascotSize,
                    if (style == BubbleStyle.CAT) MascotStyle.CAT else MascotStyle.BUNNY, 0f)
            }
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
