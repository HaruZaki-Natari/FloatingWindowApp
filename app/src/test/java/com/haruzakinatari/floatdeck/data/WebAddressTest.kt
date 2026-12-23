package com.haruzakinatari.floatdeck.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebAddressTest {

    @Test
    fun addressesAreOpenedSecurely() {
        assertEquals("https://example.com", WebAddress.fromInput("example.com"))
        assertEquals("https://m.youtube.com/watch?v=abc", WebAddress.fromInput(" m.youtube.com/watch?v=abc "))
        assertEquals("https://example.com/a", WebAddress.fromInput("http://example.com/a"))
        assertEquals("https://example.com", WebAddress.fromInput("https://example.com"))
    }

    @Test
    fun thisDeviceMayBePlainHttp() {
        assertEquals("http://localhost:8765/test.html", WebAddress.fromInput("localhost:8765/test.html"))
        assertEquals("http://127.0.0.1", WebAddress.fromInput("http://127.0.0.1"))
    }

    @Test
    fun anythingElseIsASearch() {
        assertEquals("https://www.google.com/search?q=lofi+music", WebAddress.fromInput("lofi music"))
        assertEquals("https://www.google.com/search?q=hello", WebAddress.fromInput("hello"))
        assertNull(WebAddress.fromInput("   "))
    }

    @Test
    fun searchProviderOnlyChangesSearches() {
        assertEquals("https://duckduckgo.com/?q=space+music", WebAddress.fromInput("space music", SearchProvider.DUCKDUCKGO))
        assertEquals("https://search.brave.com/search?q=a%26b", WebAddress.fromInput("a&b", SearchProvider.BRAVE))
        assertEquals("https://example.com", WebAddress.fromInput("example.com", SearchProvider.BRAVE))
        assertEquals("https://www.bing.com/search?q=hello+world", WebAddress.fromInput("hello world", SearchProvider.BING))
        assertEquals("https://www.startpage.com/sp/search?query=hello", WebAddress.fromInput("hello", SearchProvider.STARTPAGE))
    }

    @Test
    fun oneWindowPerSite() {
        assertEquals("youtube.com", WebAddress.siteOf("https://m.youtube.com/watch?v=1"))
        assertEquals("youtube.com", WebAddress.siteOf("https://youtu.be/1"))
        assertEquals("google.com", WebAddress.siteOf("https://www.google.com/search?q=a.b"))
        assertEquals("example.com", WebAddress.siteOf("https://user@example.com:8443/path"))
    }
}
