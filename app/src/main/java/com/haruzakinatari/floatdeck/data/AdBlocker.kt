package com.haruzakinatari.floatdeck.data

import java.util.Locale

/** A small bundled host list. This is not a full filter-list engine. */
object AdBlocker {
    private val blocked = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "adservice.google.com", "adnxs.com", "adsrvr.org", "adform.net",
        "advertising.com", "criteo.com", "criteo.net", "pubmatic.com",
        "rubiconproject.com", "openx.net", "outbrain.com", "taboola.com",
        "scorecardresearch.com", "quantserve.com", "amazon-adsystem.com",
    )

    fun blocks(host: String?): Boolean {
        val name = host?.trimEnd('.')?.lowercase(Locale.ROOT) ?: return false
        return blocked.any { domain -> name == domain || name.endsWith(".$domain") }
    }
}
