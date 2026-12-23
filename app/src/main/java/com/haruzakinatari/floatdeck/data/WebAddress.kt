package com.haruzakinatari.floatdeck.data

import java.net.URLEncoder

enum class SearchProvider(val searchUrl: String) {
    GOOGLE("https://www.google.com/search?q="),
    DUCKDUCKGO("https://duckduckgo.com/?q="),
    BRAVE("https://search.brave.com/search?q="),
    BING("https://www.bing.com/search?q="),
    STARTPAGE("https://www.startpage.com/sp/search?query="),
}

/** Turns what the user typed into a page address. */
object WebAddress {

    private val HOST = Regex("""([a-z0-9-]+\.)+[a-z]{2,}|\d{1,3}(\.\d{1,3}){3}""", RegexOption.IGNORE_CASE)

    /** An address for [input]: a web address as typed, anything else as a search. Null if blank. */
    fun fromInput(input: String, provider: SearchProvider = SearchProvider.GOOGLE): String? {
        val text = input.trim()
        if (text.isEmpty()) return null
        if (text.startsWith("https://", ignoreCase = true)) return text
        if (text.startsWith("http://", ignoreCase = true)) return upgrade(text)
        val host = hostOf("http://$text")
        return if (' ' !in text && (isThisDevice(host) || HOST.matches(host))) {
            upgrade("http://$text")
        } else {
            provider.searchUrl + URLEncoder.encode(text, "UTF-8")
        }
    }

    /** Android blocks plain http, so ask for the secure version. Only this device may be plain. */
    fun upgrade(url: String): String =
        if (url.startsWith("http://", ignoreCase = true) && !isThisDevice(hostOf(url))) {
            "https://" + url.substring("http://".length)
        } else {
            url
        }

    fun hostOf(url: String): String = url.substringAfter("://", "")
        .substringBefore('/').substringBefore('?').substringBefore('#')
        .substringAfterLast('@').substringBefore(':').lowercase()

    /** What one web window belongs to: the site, without the "www." or "m." in front. */
    fun siteOf(url: String): String {
        val host = hostOf(url).removePrefix("www.").removePrefix("m.")
        return if (host == "youtu.be") "youtube.com" else host
    }

    private fun isThisDevice(host: String) = host == "localhost" || host == "127.0.0.1"
}
