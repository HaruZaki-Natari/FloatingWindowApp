package com.haruzakinatari.floatdeck.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockerTest {
    @Test fun matchesExactHostsAndSubdomainsOnly() {
        assertTrue(AdBlocker.blocks("DOUBLECLICK.NET"))
        assertTrue(AdBlocker.blocks("ads.doubleclick.net."))
        assertFalse(AdBlocker.blocks("notdoubleclick.net"))
        assertFalse(AdBlocker.blocks("doubleclick.net.example.org"))
        assertFalse(AdBlocker.blocks(null))
    }
}
