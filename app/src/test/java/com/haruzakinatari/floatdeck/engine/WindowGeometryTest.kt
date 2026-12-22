package com.haruzakinatari.floatdeck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowGeometryTest {

    @Test
    fun portraitWindowIsCenteredAndPhoneShaped() {
        val b = WindowGeometry.defaultBounds(1080, 2400, 0.76f, index = 0, topInset = 100, cascadeStep = 60)
        assertEquals(821, b.width)
        assertEquals(1396, b.height)
        assertEquals((1080 - 821) / 2, b.x)
        assertTrue(b.y >= 100)
    }

    @Test
    fun landscapeWindowStaysWithinHalfTheScreen() {
        val b = WindowGeometry.defaultBounds(2400, 1080, 0.76f, index = 0, topInset = 80, cascadeStep = 60)
        assertTrue(b.width <= 1200)
        assertTrue(b.x + b.width <= 2400)
        assertTrue(b.y >= 80)
    }

    @Test
    fun cascadeOffsetsFollowingWindows() {
        val first = WindowGeometry.defaultBounds(1080, 2400, 0.64f, index = 0, topInset = 100, cascadeStep = 60)
        val second = WindowGeometry.defaultBounds(1080, 2400, 0.64f, index = 1, topInset = 100, cascadeStep = 60)
        assertEquals(first.x + 60, second.x)
        assertEquals(first.y + 60, second.y)
    }

    @Test
    fun titleBarCanAlwaysBeReached() {
        val dragged = Bounds(x = -5000, y = -5000, width = 800, height = 1200)
        val b = WindowGeometry.clampPosition(dragged, 1080, 2400, topInset = 100, minVisible = 250)
        assertEquals(250 - 800, b.x)
        assertEquals(100, b.y)

        val below = WindowGeometry.clampPosition(Bounds(5000, 5000, 800, 1200), 1080, 2400, 100, 250)
        assertEquals(1080 - 250, below.x)
        assertEquals(2400 - 250, below.y)
    }

    @Test
    fun turnedScreenShowsTheWholeWindow() {
        // A window placed in portrait, after the screen turned to landscape.
        val turned = WindowGeometry.fitOnScreen(Bounds(129, 434, 821, 954), 2400, 1017, topInset = 63)
        assertEquals(Bounds(129, 63, 821, 954), turned)

        val offRight = WindowGeometry.fitOnScreen(Bounds(2000, 10, 821, 954), 1080, 2337, topInset = 63)
        assertEquals(Bounds(1080 - 821, 63, 821, 954), offRight)
    }

    @Test
    fun sizeIsLimitedToTheScreen() {
        assertEquals(400 to 500, WindowGeometry.clampSize(10, 10, 1080, 2400, 400, 500, 100))
        assertEquals(1080 to 2300, WindowGeometry.clampSize(9000, 9000, 1080, 2400, 400, 500, 100))
    }
}
