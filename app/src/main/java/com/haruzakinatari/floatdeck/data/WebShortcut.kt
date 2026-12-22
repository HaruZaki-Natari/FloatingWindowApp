package com.haruzakinatari.floatdeck.data

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.haruzakinatari.floatdeck.R

/** Sites that open in a floating window with one tap. */
enum class WebShortcut(
    @param:StringRes val label: Int,
    val url: String,
    @param:DrawableRes val icon: Int,
    val color: Long,
) {
    YOUTUBE(R.string.web_youtube, "https://m.youtube.com", R.drawable.ic_play, 0xFFE5484D),
    GOOGLE(R.string.web_google, "https://www.google.com", R.drawable.ic_search, 0xFF3B82F6),
    FACEBOOK(R.string.web_facebook, "https://m.facebook.com", R.drawable.ic_people, 0xFF1D6FE0),
    TRANSLATE(R.string.web_translate, "https://translate.google.com", R.drawable.ic_translate, 0xFF0D9488),
    ;

    companion object {
        fun forSite(site: String): WebShortcut? = entries.firstOrNull { WebAddress.siteOf(it.url) == site }
    }
}
