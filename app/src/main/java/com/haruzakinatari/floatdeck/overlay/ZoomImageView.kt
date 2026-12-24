package com.haruzakinatari.floatdeck.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.abs

/**
 * The gallery's photo view: pinch to zoom, drag to pan, double-tap to jump between fit and
 * close-up. A horizontal flick while zoomed out is reported through [onSwipe] so the viewer can
 * step to the neighbouring photo without any visible controls.
 */
@SuppressLint("ClickableViewAccessibility")
internal class ZoomImageView(context: Context) : AppCompatImageView(context) {

    /** -1 steps to the previous photo, +1 to the next; fired on a flick at fit zoom. */
    var onSwipe: ((Int) -> Unit)? = null

    private val base = Matrix()
    private val user = Matrix()
    private val mapping = RectF()
    private var zoom = 1f
    private var lastX = 0f
    private var lastY = 0f
    private var panning = false

    private val scales = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val factor = detector.scaleFactor.coerceIn(0.05f, 20f)
                val after = zoom * factor
                if (after < 1f || after > MAX_ZOOM) return false
                user.postScale(factor, factor, detector.focusX, detector.focusY)
                zoom = after
                apply()
                return true
            }
        },
    )

    private val gestures = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent): Boolean = true

            override fun onDoubleTap(event: MotionEvent): Boolean {
                if (zoom > 1.01f) {
                    user.reset()
                    zoom = 1f
                } else {
                    val factor = 2f / zoom
                    user.postScale(factor, factor, event.x, event.y)
                    zoom = 2f
                }
                apply()
                return true
            }
        },
    )

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f

    init {
        scaleType = ScaleType.MATRIX
    }

    override fun setImageBitmap(bitmap: Bitmap?) {
        super.setImageBitmap(bitmap)
        user.reset()
        zoom = 1f
        fit()
        apply()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        fit()
        apply()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scales.onTouchEvent(event)
        gestures.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                panning = true
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_MOVE -> if (panning && !scales.isInProgress && event.pointerCount == 1) {
                user.postTranslate(event.x - lastX, event.y - lastY)
                lastX = event.x
                lastY = event.y
                apply()
            }
            MotionEvent.ACTION_UP -> {
                val dx = event.x - downX
                val dy = event.y - downY
                val horizontal = zoom <= 1.01f &&
                    kotlin.math.abs(dx) > slop * 3 &&
                    kotlin.math.abs(dx) > kotlin.math.abs(dy) * 2
                panning = false
                if (horizontal) {
                    onSwipe?.invoke(if (dx < 0f) 1 else -1)
                    return true
                }
            }
            MotionEvent.ACTION_CANCEL -> panning = false
        }
        return true
    }

    /** The photo fitted to the view, ready to be zoomed on top of. */
    private fun fit() {
        val picture = drawable ?: return
        base.reset()
        if (picture.intrinsicWidth <= 0 || width == 0 || height == 0) return
        val scale = minOf(
            width.toFloat() / picture.intrinsicWidth,
            height.toFloat() / picture.intrinsicHeight,
        )
        base.setScale(scale, scale)
        base.postTranslate(
            (width - picture.intrinsicWidth * scale) / 2f,
            (height - picture.intrinsicHeight * scale) / 2f,
        )
    }

    /** Applies the zoom, then keeps the photo covering the view without showing empty edges. */
    private fun apply() {
        val picture = drawable ?: return
        val combined = Matrix(base).apply { postConcat(user) }
        mapping.set(0f, 0f, picture.intrinsicWidth.toFloat(), picture.intrinsicHeight.toFloat())
        combined.mapRect(mapping)
        var dx = 0f
        var dy = 0f
        if (mapping.width() <= width) {
            dx = width / 2f - (mapping.left + mapping.right) / 2f
        } else if (mapping.left > 0f) {
            dx = -mapping.left
        } else if (mapping.right < width) {
            dx = width - mapping.right
        }
        if (mapping.height() <= height) {
            dy = height / 2f - (mapping.top + mapping.bottom) / 2f
        } else if (mapping.top > 0f) {
            dy = -mapping.top
        } else if (mapping.bottom < height) {
            dy = height - mapping.bottom
        }
        if (dx != 0f || dy != 0f) user.postTranslate(dx, dy)
        setImageMatrix(Matrix(base).apply { postConcat(user) })
    }

    private companion object {
        const val MAX_ZOOM = 6f
    }
}
