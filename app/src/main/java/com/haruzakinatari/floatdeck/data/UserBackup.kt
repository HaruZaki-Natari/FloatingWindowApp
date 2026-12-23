package com.haruzakinatari.floatdeck.data

import java.net.URI
import com.haruzakinatari.floatdeck.ui.theme.DeckThemeId
import org.json.JSONArray
import org.json.JSONObject

/** Portable, versioned backup. It deliberately omits sessions, history and device permissions. */
object UserBackup {
    const val MAX_BYTES = 1024 * 1024
    private const val VERSION = 1

    data class Snapshot(val settings: DeckSettings, val bookmarks: List<BrowserStore.Page>)

    fun encode(settings: DeckSettings, bookmarks: List<BrowserStore.Page>): String {
        val options = JSONObject()
            .put("engine", settings.engine.name)
            .put("windowSize", settings.windowSize.name)
            .put("contentScale", settings.contentScale.toDouble())
            .put("bubbleSize", settings.bubbleSize.name)
            .put("bubbleIdleAlpha", settings.bubbleIdleAlpha.toDouble())
            .put("bubbleStyle", settings.bubbleStyle.name)
            .put("bubbleLongPress", settings.bubbleLongPress.name)
            .put("mascotStyle", settings.mascotStyle.name)
            .put("mascotSize", settings.mascotSize.name)
            .put("mascotWalk", settings.mascotWalk)
            .put("startOnBoot", settings.startOnBoot)
            .put("pinned", JSONArray(settings.pinned))
            .put("theme", settings.theme.name)
            .put("celestialBackground", settings.celestialBackground)
            .put("reducedMotion", settings.reducedMotion)
            .put("rememberWebBounds", settings.rememberWebBounds)
            .put("rememberAppBounds", settings.rememberAppBounds)
            .put("searchProvider", settings.searchProvider.name)
            .put("recordBrowserHistory", settings.recordBrowserHistory)
            .put("blockAds", settings.blockAds)
        val pages = JSONArray()
        bookmarks.forEach { pages.put(JSONObject().put("url", it.url).put("title", it.title)) }
        return JSONObject().put("format", "FloatDeck backup").put("version", VERSION)
            .put("settings", options).put("bookmarks", pages).toString(2)
    }

    /** Validate the entire file before changing anything. Unknown versions are never imported. */
    fun decode(text: String, current: DeckSettings): Snapshot {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
        val root = JSONObject(text)
        require(root.getString("format") == "FloatDeck backup" && root.getInt("version") == VERSION)
        val s = root.getJSONObject("settings")
        val pinnedJson = s.getJSONArray("pinned")
        require(pinnedJson.length() <= 500)
        val pinned = (0 until pinnedJson.length()).map {
            val item = pinnedJson.getString(it)
            require(item.isNotBlank() && item.length <= 512 && '\n' !in item && '\r' !in item)
            item
        }.distinct()
        val scale = s.getDouble("contentScale").toFloat()
        val alpha = s.getDouble("bubbleIdleAlpha").toFloat()
        require(scale.isFinite() && scale in 0.5f..1f && alpha.isFinite() && alpha in 0.1f..1f)
        val restored = current.copy(
            engine = EngineChoice.valueOf(s.getString("engine")),
            windowSize = WindowSize.valueOf(s.getString("windowSize")),
            contentScale = scale,
            bubbleSize = BubbleSize.valueOf(s.getString("bubbleSize")),
            bubbleIdleAlpha = alpha,
            bubbleStyle = BubbleStyle.valueOf(s.optString("bubbleStyle", current.bubbleStyle.name)),
            bubbleLongPress = BubbleLongPress.valueOf(s.optString("bubbleLongPress", current.bubbleLongPress.name)),
            mascotStyle = MascotStyle.valueOf(s.optString("mascotStyle", current.mascotStyle.name)),
            mascotSize = BubbleSize.valueOf(s.optString("mascotSize", current.mascotSize.name)),
            mascotWalk = s.optBoolean("mascotWalk", current.mascotWalk),
            startOnBoot = s.getBoolean("startOnBoot"),
            // Do not start an overlay automatically on a new device.
            bubbleEnabled = current.bubbleEnabled,
            pinned = pinned,
            theme = DeckThemeId.valueOf(s.getString("theme")),
            celestialBackground = s.getBoolean("celestialBackground"),
            reducedMotion = s.getBoolean("reducedMotion"),
            rememberWebBounds = s.getBoolean("rememberWebBounds"),
            rememberAppBounds = s.optBoolean("rememberAppBounds", current.rememberAppBounds),
            searchProvider = SearchProvider.valueOf(s.getString("searchProvider")),
            recordBrowserHistory = s.getBoolean("recordBrowserHistory"),
            blockAds = s.optBoolean("blockAds", current.blockAds),
        )
        val entries = root.getJSONArray("bookmarks")
        require(entries.length() <= 200)
        val bookmarks = (0 until entries.length()).map { index ->
            val item = entries.getJSONObject(index)
            val url = item.getString("url")
            val title = item.getString("title")
            val uri = URI(url)
            require(url.length <= 8192 && title.length <= 300 &&
                (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) && !uri.host.isNullOrBlank())
            BrowserStore.Page(url, title)
        }.distinctBy { it.url }
        return Snapshot(restored, bookmarks)
    }
}
