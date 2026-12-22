package com.haruzakinatari.floatdeck.engine

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Position and size of a floating window in screen pixels. */
data class Bounds(val x: Int, val y: Int, val width: Int, val height: Int)

object WindowGeometry {

    /** Height / width of the default, phone shaped window in portrait. */
    private const val PORTRAIT_ASPECT = 1.7f
    private const val LANDSCAPE_ASPECT = 1.45f

    fun defaultBounds(
        screenWidth: Int,
        screenHeight: Int,
        widthFraction: Float,
        index: Int,
        topInset: Int,
        cascadeStep: Int,
    ): Bounds {
        val portrait = screenHeight >= screenWidth
        val width: Int
        val height: Int
        if (portrait) {
            width = (screenWidth * widthFraction).roundToInt()
            height = min((width * PORTRAIT_ASPECT).roundToInt(), (screenHeight * 0.72f).roundToInt())
        } else {
            height = (screenHeight * min(widthFraction + 0.1f, 0.9f)).roundToInt()
            width = min((height / LANDSCAPE_ASPECT).roundToInt(), screenWidth / 2)
        }
        val offset = (index % 4) * cascadeStep
        val x = if (portrait) (screenWidth - width) / 2 + offset else screenWidth - width - cascadeStep * 2 - offset
        val y = max(topInset, (screenHeight - height) / 2 - cascadeStep) + offset
        return clampPosition(Bounds(x, y, width, height), screenWidth, screenHeight, topInset, width / 3)
    }

    /** Keeps enough of the window on screen that its title bar can always be grabbed. */
    fun clampPosition(
        bounds: Bounds,
        screenWidth: Int,
        screenHeight: Int,
        topInset: Int,
        minVisible: Int,
    ): Bounds {
        val visible = min(minVisible, bounds.width)
        val minX = visible - bounds.width
        val maxX = max(minX, screenWidth - visible)
        val maxY = max(topInset, screenHeight - minVisible)
        return bounds.copy(x = bounds.x.coerceIn(minX, maxX), y = bounds.y.coerceIn(topInset, maxY))
    }

    /** Moves a window entirely onto the screen, as far as its size allows. */
    fun fitOnScreen(bounds: Bounds, screenWidth: Int, screenHeight: Int, topInset: Int): Bounds = bounds.copy(
        x = bounds.x.coerceIn(0, max(0, screenWidth - bounds.width)),
        y = bounds.y.coerceIn(topInset, max(topInset, screenHeight - bounds.height)),
    )

    fun clampSize(
        width: Int,
        height: Int,
        screenWidth: Int,
        screenHeight: Int,
        minWidth: Int,
        minHeight: Int,
        topInset: Int,
    ): Pair<Int, Int> {
        val maxWidth = max(minWidth, screenWidth)
        val maxHeight = max(minHeight, screenHeight - topInset)
        return width.coerceIn(minWidth, maxWidth) to height.coerceIn(minHeight, maxHeight)
    }
}
