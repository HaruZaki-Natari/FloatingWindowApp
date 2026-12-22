package com.haruzakinatari.floatdeck.engine

import com.haruzakinatari.floatdeck.data.EngineChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EngineTest {

    @Test
    fun automaticPrefersShizuku() {
        assertEquals(Engine.SHIZUKU, resolveEngine(EngineChoice.AUTO, shizukuReady = true, systemSupported = true))
    }

    @Test
    fun automaticFallsBackToSystemWindows() {
        assertEquals(Engine.SYSTEM, resolveEngine(EngineChoice.AUTO, shizukuReady = false, systemSupported = true))
    }

    @Test
    fun nothingAvailableNeedsSetup() {
        assertNull(resolveEngine(EngineChoice.AUTO, shizukuReady = false, systemSupported = false))
        assertNull(resolveEngine(EngineChoice.SHIZUKU, shizukuReady = false, systemSupported = true))
    }

    @Test
    fun explicitSystemChoiceIsRespected() {
        assertEquals(Engine.SYSTEM, resolveEngine(EngineChoice.SYSTEM, shizukuReady = true, systemSupported = false))
    }
}
