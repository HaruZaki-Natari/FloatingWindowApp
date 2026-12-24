package com.haruzakinatari.floatdeck.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** Local browser library shared by all floating web windows. URLs are never sent by FloatDeck. */
class BrowserStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("browser_library", Context.MODE_PRIVATE)

    data class Page(val url: String, val title: String)

    fun bookmarks(): List<Page> = read(BOOKMARKS)
    fun history(): List<Page> = read(HISTORY)
    fun isBookmarked(url: String): Boolean = bookmarks().any { it.url == url }

    fun toggleBookmark(url: String, title: String): Boolean {
        if (!isWebUrl(url)) return false
        val pages = bookmarks()
        val exists = pages.any { it.url == url }
        write(BOOKMARKS, if (exists) pages.filterNot { it.url == url } else listOf(Page(url, title)) + pages)
        return !exists
    }

    fun addHistory(url: String, title: String) {
        if (!isWebUrl(url)) return
        write(HISTORY, (listOf(Page(url, title)) + history().filterNot { it.url == url }).take(MAX_HISTORY))
    }

    /** Import replaces saved pages only; browsing history remains untouched. */
    fun replaceBookmarks(pages: List<Page>) {
        write(BOOKMARKS, pages.filter { isWebUrl(it.url) }.distinctBy { it.url }.take(MAX_BOOKMARKS))
    }

    fun clearHistory() { prefs.edit().remove(HISTORY).apply() }

    private fun read(key: String): List<Page> = runCatching {
        val array = JSONArray(prefs.getString(key, "[]"))
        buildList {
            for (i in 0 until minOf(array.length(), MAX_BOOKMARKS)) {
                val item = array.optJSONObject(i) ?: continue
                val url = item.optString("url")
                if (isWebUrl(url)) add(Page(url, item.optString("title").ifBlank { url }))
            }
        }
    }.getOrDefault(emptyList())

    private fun write(key: String, pages: List<Page>) {
        val array = JSONArray()
        pages.take(MAX_BOOKMARKS).forEach { page ->
            array.put(JSONObject().put("url", page.url).put("title", page.title.take(300)))
        }
        prefs.edit().putString(key, array.toString()).apply()
    }

    private fun isWebUrl(url: String): Boolean = runCatching {
        val uri = Uri.parse(url)
        (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) && !uri.host.isNullOrBlank()
    }.getOrDefault(false)

    companion object {
        private const val BOOKMARKS = "bookmarks"
        private const val HISTORY = "history"
        private const val MAX_HISTORY = 100
        private const val MAX_BOOKMARKS = 200
    }
}
