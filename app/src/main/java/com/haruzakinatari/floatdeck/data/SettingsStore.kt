package com.haruzakinatari.floatdeck.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class EngineChoice { AUTO, SHIZUKU, SYSTEM, BUBBLES }

enum class WindowSize(val widthFraction: Float) { COMPACT(0.64f), MEDIUM(0.76f), LARGE(0.9f) }

enum class BubbleSize(val dp: Int) { SMALL(46), MEDIUM(56), LARGE(66) }

@Immutable
data class DeckSettings(
    val engine: EngineChoice = EngineChoice.AUTO,
    val windowSize: WindowSize = WindowSize.MEDIUM,
    val contentScale: Float = 0.85f,
    val bubbleSize: BubbleSize = BubbleSize.MEDIUM,
    val bubbleIdleAlpha: Float = 0.65f,
    val startOnBoot: Boolean = false,
    val bubbleEnabled: Boolean = false,
    val pinned: List<String> = emptyList(),
)

/** Where the bubble was left: which edge, and how far down the screen (0..1). */
data class BubblePosition(val onRight: Boolean, val yFraction: Float)

class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("floatdeck", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<DeckSettings> = _state.asStateFlow()
    val current: DeckSettings get() = _state.value

    @Synchronized
    fun update(transform: (DeckSettings) -> DeckSettings) {
        val next = transform(_state.value)
        if (next == _state.value) return
        save(next)
        _state.value = next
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

    private fun load(): DeckSettings {
        val defaults = DeckSettings()
        return DeckSettings(
            engine = prefs.enum("engine", defaults.engine),
            windowSize = prefs.enum("window_size", defaults.windowSize),
            contentScale = prefs.getFloat("content_scale", defaults.contentScale),
            bubbleSize = prefs.enum("bubble_size", defaults.bubbleSize),
            bubbleIdleAlpha = prefs.getFloat("bubble_alpha", defaults.bubbleIdleAlpha),
            startOnBoot = prefs.getBoolean("start_on_boot", defaults.startOnBoot),
            bubbleEnabled = prefs.getBoolean("bubble_enabled", defaults.bubbleEnabled),
            pinned = prefs.getString("pinned", "").orEmpty().split('\n').filter { it.isNotBlank() },
        )
    }

    private fun save(s: DeckSettings) = prefs.edit {
        putString("engine", s.engine.name)
        putString("window_size", s.windowSize.name)
        putFloat("content_scale", s.contentScale)
        putString("bubble_size", s.bubbleSize.name)
        putFloat("bubble_alpha", s.bubbleIdleAlpha)
        putBoolean("start_on_boot", s.startOnBoot)
        putBoolean("bubble_enabled", s.bubbleEnabled)
        putString("pinned", s.pinned.joinToString("\n"))
    }

    private inline fun <reified T : Enum<T>> SharedPreferences.enum(key: String, fallback: T): T =
        getString(key, null)?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: fallback
}
