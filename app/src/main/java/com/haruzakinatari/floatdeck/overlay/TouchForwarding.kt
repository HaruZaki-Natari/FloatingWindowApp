package com.haruzakinatari.floatdeck.overlay

import android.view.InputDevice
import android.view.MotionEvent

/** A copy of this event in the virtual display's coordinate space, keeping every pointer. */
internal fun MotionEvent.scaledTouchCopy(scaleX: Float, scaleY: Float): MotionEvent {
    val count = pointerCount
    val properties = Array(count) { index ->
        MotionEvent.PointerProperties().also { getPointerProperties(index, it) }
    }
    val coordinates = Array(count) { index ->
        MotionEvent.PointerCoords().also {
            getPointerCoords(index, it)
            it.x *= scaleX
            it.y *= scaleY
        }
    }
    return MotionEvent.obtain(
        downTime, eventTime, action, count, properties, coordinates,
        metaState, buttonState, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
    )
}
