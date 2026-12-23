package com.haruzakinatari.floatdeck.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckThemeTest {
    @Test
    fun celestialThemesHaveUsablePalettes() {
        for (theme in listOf(DeckThemeId.GALAXY, DeckThemeId.MOONLIGHT, DeckThemeId.AURORA)) {
            assertFalse(theme.palette.isLight)
            assertEquals(3, theme.palette.brand.size)
        }
    }

    @Test
    fun existingThemeNamesRemainAvailableForSavedPreferences() {
        val names = DeckThemeId.entries.map { it.name }.toSet()
        assertTrue(names.containsAll(listOf("NEBULA", "OCEAN", "SUNSET", "FOREST", "SAKURA", "MIDNIGHT", "DAYLIGHT")))
    }
}
