package com.haruzakinatari.floatdeck.shell

/** Reads the parts of `dumpsys window windows` that we need. */
object WindowDump {

    /** A visible window that makes Android hide every app overlay, ours included. */
    data class OverlayBlocker(val displayId: Int, val packageName: String)

    /** [keyboardTop] is the on-screen keyboard's top edge on the phone's screen, or 0 while it is hidden. */
    data class ScreenState(val blockers: List<OverlayBlocker>, val keyboardTop: Int)

    private val windowHeader = Regex("""^\s*Window #\d+ Window\{""")
    private val inputMethodTitle = Regex("""\bu\d+ InputMethod\}""")
    private val displayField = Regex("""\bmDisplayId=(\d+)""")
    private val packageField = Regex("""\bpackage=([\w.]+)""")
    private val frameField = Regex("""\bm?[Ff]rame=\[-?\d+,(-?\d+)]\[-?\d+,(-?\d+)]""")
    private val contentInsetField = Regex("""\bmGivenContentInsets=\[-?\d+,(\d+)]""")
    private const val HIDES_OVERLAYS = "HIDE_NON_SYSTEM_OVERLAY_WINDOWS"

    private class Window(val isInputMethod: Boolean) {
        var displayId = -1
        var packageName = ""
        var hidesOverlays = false
        var visible = false
        var surface = false
        var frameTop = 0
        var frameBottom = 0
        var contentInsetTop = 0
        val showing get() = visible && surface
    }

    fun read(dump: String): ScreenState {
        val windows = parse(dump)
        val blockers = windows
            .filter { it.showing && it.hidesOverlays && it.displayId >= 0 }
            .map { OverlayBlocker(it.displayId, it.packageName) }
            .distinct()
        val keyboard = windows.firstOrNull { it.isInputMethod && it.showing && it.displayId == 0 }
        val keyboardTop = keyboard
            ?.takeIf { it.contentInsetTop > 0 && it.frameTop + it.contentInsetTop < it.frameBottom }
            ?.let { it.frameTop + it.contentInsetTop }
            ?: 0
        return ScreenState(blockers, keyboardTop)
    }

    private fun parse(dump: String): List<Window> {
        val windows = mutableListOf<Window>()
        var current: Window? = null
        var headerIndent = 0
        for (line in dump.lineSequence()) {
            val indent = line.indexOfFirst { !it.isWhitespace() }
            if (indent < 0) continue
            if (windowHeader.containsMatchIn(line)) {
                current = Window(inputMethodTitle.containsMatchIn(line)).also { windows += it }
                headerIndent = indent
                continue
            }
            // Only deeper lines belong to a window. The system repeats the windows that hide
            // overlays in a section after the list, which must not count for the last window.
            if (indent <= headerIndent) current = null
            val window = current ?: continue
            if (window.displayId < 0) displayField.find(line)?.let { window.displayId = it.groupValues[1].toInt() }
            if (window.packageName.isEmpty()) packageField.find(line)?.let { window.packageName = it.groupValues[1] }
            if (HIDES_OVERLAYS in line) window.hidesOverlays = true
            if ("mViewVisibility=0x0 " in line) window.visible = true
            if ("mHasSurface=true" in line) window.surface = true
            if (window.frameBottom == 0) {
                frameField.find(line)?.let {
                    window.frameTop = it.groupValues[1].toInt()
                    window.frameBottom = it.groupValues[2].toInt()
                }
            }
            contentInsetField.find(line)?.let { window.contentInsetTop = it.groupValues[1].toInt() }
        }
        return windows
    }
}
