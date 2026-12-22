package com.haruzakinatari.floatdeck.engine

import com.haruzakinatari.floatdeck.data.EngineChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EngineTest {

    private fun resolve(
        choice: EngineChoice,
        shizuku: Boolean = false,
        system: Boolean = false,
        bubbles: Boolean = false,
    ) = resolveEngine(choice, shizukuReady = shizuku, systemSupported = system, bubblesReady = bubbles)

    @Test
    fun automaticPrefersShizuku() {
        assertEquals(Engine.SHIZUKU, resolve(EngineChoice.AUTO, shizuku = true, system = true, bubbles = true))
    }

    @Test
    fun automaticPrefersSystemWindowsToBubbles() {
        assertEquals(Engine.SYSTEM, resolve(EngineChoice.AUTO, system = true, bubbles = true))
    }

    @Test
    fun automaticFallsBackToBubbles() {
        assertEquals(Engine.BUBBLES, resolve(EngineChoice.AUTO, bubbles = true))
    }

    @Test
    fun nothingAvailableNeedsSetup() {
        assertNull(resolve(EngineChoice.AUTO))
        assertNull(resolve(EngineChoice.SHIZUKU, system = true, bubbles = true))
        assertNull(resolve(EngineChoice.BUBBLES, shizuku = true, system = true))
    }

    @Test
    fun explicitChoiceIsRespected() {
        assertEquals(Engine.SYSTEM, resolve(EngineChoice.SYSTEM, shizuku = true))
        assertEquals(Engine.BUBBLES, resolve(EngineChoice.BUBBLES, shizuku = true, system = true, bubbles = true))
    }
}
