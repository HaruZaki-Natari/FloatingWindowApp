package com.haruzakinatari.floatdeck.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import com.haruzakinatari.floatdeck.engine.Bounds
import com.haruzakinatari.floatdeck.ui.theme.DeckThemeId
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class EngineChoice { AUTO, SHIZUKU, SYSTEM, BUBBLES }

enum class WindowSize(val widthFraction: Float) { COMPACT(0.64f), MEDIUM(0.76f), LARGE(0.9f) }

enum class BubbleSize(val dp: Int) { SMALL(46), MEDIUM(56), LARGE(66) }
enum class MascotStyle { CAT, BUNNY }
enum class BubbleStyle { CLASSIC, CAT, BUNNY }
enum class BubbleLongPress { NONE, TRANSLATE }

@Immutable
data class DeckSettings(
    val engine: EngineChoice = EngineChoice.AUTO,
    val windowSize: WindowSize = WindowSize.MEDIUM,
    val contentScale: Float = 0.85f,
    val bubbleSize: BubbleSize = BubbleSize.MEDIUM,
    val bubbleIdleAlpha: Float = 0.65f,
    val bubbleStyle: BubbleStyle = BubbleStyle.CLASSIC,
    val bubbleLongPress: BubbleLongPress = BubbleLongPress.NONE,
    val mascotEnabled: Boolean = false,
    val mascotStyle: MascotStyle = MascotStyle.CAT,
    val mascotSize: BubbleSize = BubbleSize.MEDIUM,
    val mascotWalk: Boolean = true,
    val startOnBoot: Boolean = false,
    val bubbleEnabled: Boolean = false,
    val pinned: List<String> = emptyList(),
    val theme: DeckThemeId = DeckThemeId.NEBULA,
    val celestialBackground: Boolean = true,
    val reducedMotion: Boolean = false,
    val rememberWebBounds: Boolean = true,
    val rememberAppBounds: Boolean = true,
    val searchProvider: SearchProvider = SearchProvider.GOOGLE,
    val recordBrowserHistory: Boolean = true,
    val blockAds: Boolean = true,
)

/** Where the bubble was left: which edge, and how far down the screen (0..1). */
data class BubblePosition(val onRight: Boolean, val yFraction: Float)

class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("floatdeck", Context.MODE_PRIVATE)

    // Screen-specific geometry stays local to this device and is not part of portable backups.
    private val appBounds = context.getSharedPreferences("app_window_bounds", Context.MODE_PRIVATE)

    fun appWindowBounds(key: String): Bounds? = runCatching {
        val json = JSONObject(appBounds.getString(key, null) ?: return null)
        val width = json.getInt("width")
        val height = json.getInt("height")
        if (width <= 0 || height <= 0) return null
        Bounds(json.getInt("x"), json.getInt("y"), width, height)
    }.getOrNull()

    fun saveAppWindowBounds(key: String, bounds: Bounds) {
        val json = JSONObject().put("x", bounds.x).put("y", bounds.y)
            .put("width", bounds.width).put("height", bounds.height)
        appBounds.edit { putString(key, json.toString()) }
    }

    private val _state = MutableStateFlow(load())
    val state: StateFlow<DeckSettings> = _state.asStateFlow()
    val current: DeckSettings get() = _state.value

    /** Called after every change, on the thread that made it. */
    var onChanged: (DeckSettings) -> Unit = {}

    @Synchronized
    fun update(transform: (DeckSettings) -> DeckSettings) {
        val next = transform(_state.value)
        if (next == _state.value) return
        save(next)
        _state.value = next
        onChanged(next)
    }

    fun togglePinned(key: String) = update { s ->
        s.copy(pinned = if (key in s.pinned) s.pinned - key else s.pinned + key)
    }

    var bubblePosition: BubblePosition
        get() = BubblePosition(
            onRight = prefs.getBoolean("bubble_right", true),
            yFraction = prefs.getFloat("bubble_y", 0.28f),
        )
        set(value) = prefs.edit {
            putBoolean("bubble_right", value.onRight)
            putFloat("bubble_y", value.yFraction)
        }

    /** Where and how big the user last left a web window. */
    var webBounds: Bounds?
        get() {
            val width = prefs.getInt("web_width", 0)
            val height = prefs.getInt("web_height", 0)
            if (width <= 0 || height <= 0) return null
            return Bounds(prefs.getInt("web_x", 0), prefs.getInt("web_y", 0), width, height)
        }
        set(value) = prefs.edit {
            putInt("web_x", value?.x ?: 0)
            putInt("web_y", value?.y ?: 0)
            putInt("web_width", value?.width ?: 0)
            putInt("web_height", value?.height ?: 0)
        }

    private fun load(): DeckSettings {
        val defaults = DeckSettings()
        return DeckSettings(
            engine = prefs.enum("engine", defaults.engine),
            windowSize = prefs.enum("window_size", defaults.windowSize),
            contentScale = prefs.getFloat("content_scale", defaults.contentScale),
            bubbleSize = prefs.enum("bubble_size", defaults.bubbleSize),
            bubbleIdleAlpha = prefs.getFloat("bubble_alpha", defaults.bubbleIdleAlpha),
            bubbleStyle = prefs.enum("bubble_style", defaults.bubbleStyle),
            bubbleLongPress = prefs.enum("bubble_long_press", defaults.bubbleLongPress),
            mascotEnabled = prefs.getBoolean("mascot_enabled", defaults.mascotEnabled),
            mascotStyle = prefs.enum("mascot_style", defaults.mascotStyle),
            mascotSize = prefs.enum("mascot_size", defaults.mascotSize),
            mascotWalk = prefs.getBoolean("mascot_walk", defaults.mascotWalk),
            startOnBoot = prefs.getBoolean("start_on_boot", defaults.startOnBoot),
            bubbleEnabled = prefs.getBoolean("bubble_enabled", defaults.bubbleEnabled),
            pinned = prefs.getString("pinned", "").orEmpty().split('\n').filter { it.isNotBlank() },
            theme = prefs.enum("theme", defaults.theme),
            celestialBackground = prefs.getBoolean("celestial_background", defaults.celestialBackground),
            reducedMotion = prefs.getBoolean("reduced_motion", defaults.reducedMotion),
            rememberWebBounds = prefs.getBoolean("remember_web_bounds", defaults.rememberWebBounds),
            rememberAppBounds = prefs.getBoolean("remember_app_bounds", defaults.rememberAppBounds),
            searchProvider = prefs.enum("search_provider", defaults.searchProvider),
            recordBrowserHistory = prefs.getBoolean("record_browser_history", defaults.recordBrowserHistory),
            blockAds = prefs.getBoolean("block_ads", defaults.blockAds),
        )
    }

    private fun save(s: DeckSettings) = prefs.edit {
        putString("engine", s.engine.name)
        putString("window_size", s.windowSize.name)
        putFloat("content_scale", s.contentScale)
        putString("bubble_size", s.bubbleSize.name)
        putFloat("bubble_alpha", s.bubbleIdleAlpha)
        putString("bubble_style", s.bubbleStyle.name)
        putString("bubble_long_press", s.bubbleLongPress.name)
        putBoolean("mascot_enabled", s.mascotEnabled)
        putString("mascot_style", s.mascotStyle.name)
        putString("mascot_size", s.mascotSize.name)
        putBoolean("mascot_walk", s.mascotWalk)
        putBoolean("start_on_boot", s.startOnBoot)
        putBoolean("bubble_enabled", s.bubbleEnabled)
        putString("pinned", s.pinned.joinToString("\n"))
        putString("theme", s.theme.name)
        putBoolean("celestial_background", s.celestialBackground)
        putBoolean("reduced_motion", s.reducedMotion)
        putBoolean("remember_web_bounds", s.rememberWebBounds)
        putBoolean("remember_app_bounds", s.rememberAppBounds)
        putString("search_provider", s.searchProvider.name)
        putBoolean("record_browser_history", s.recordBrowserHistory)
        putBoolean("block_ads", s.blockAds)
    }

    private inline fun <reified T : Enum<T>> SharedPreferences.enum(key: String, fallback: T): T =
        getString(key, null)?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: fallback
}
