package com.haruzakinatari.floatdeck.data

import com.haruzakinatari.floatdeck.ui.theme.DeckThemeId
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserBackupTest {
    private val page = BrowserStore.Page("https://example.com/path", "Example")

    @Test
    fun roundTripKeepsSettingsAndBookmarksButNotLiveBubbleState() {
        val original = DeckSettings(theme = DeckThemeId.GALAXY, bubbleEnabled = true,
            pinned = listOf("com.example/.Main"), searchProvider = SearchProvider.BRAVE)
        val json = UserBackup.encode(original, listOf(page))
        val restored = UserBackup.decode(json, DeckSettings(bubbleEnabled = false))
        assertEquals(original.copy(bubbleEnabled = false), restored.settings)
        assertEquals(listOf(page), restored.bookmarks)
        assertFalse(json.contains("bubbleEnabled"))
        assertFalse(json.contains("history"))
    }

    @Test
    fun oldBackupsWithoutNewOptionsCanStillBeRestored() {
        val json = JSONObject(UserBackup.encode(DeckSettings(), emptyList()))
        json.getJSONObject("settings").remove("blockAds")
        json.getJSONObject("settings").remove("rememberAppBounds")
        val restored = UserBackup.decode(json.toString(), DeckSettings(blockAds = false, rememberAppBounds = false))
        assertFalse(restored.settings.blockAds)
        assertFalse(restored.settings.rememberAppBounds)
    }

    @Test
    fun rejectsUnsupportedVersionsAndInvalidUrls() {
        val json = JSONObject(UserBackup.encode(DeckSettings(), listOf(page)))
        json.put("version", 99)
        assertTrue(runCatching { UserBackup.decode(json.toString(), DeckSettings()) }.isFailure)
        json.put("version", 1)
        json.getJSONArray("bookmarks").getJSONObject(0).put("url", "file:///private")
        assertTrue(runCatching { UserBackup.decode(json.toString(), DeckSettings()) }.isFailure)
    }

    @Test
    fun rejectsOversizedAndInvalidSettings() {
        val json = JSONObject(UserBackup.encode(DeckSettings(), emptyList()))
        json.getJSONObject("settings").put("contentScale", 100)
        assertTrue(runCatching { UserBackup.decode(json.toString(), DeckSettings()) }.isFailure)
        assertTrue(runCatching { UserBackup.decode(" ".repeat(UserBackup.MAX_BYTES + 1), DeckSettings()) }.isFailure)
    }
}
