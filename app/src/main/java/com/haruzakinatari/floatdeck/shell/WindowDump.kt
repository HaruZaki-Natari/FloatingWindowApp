package com.haruzakinatari.floatdeck.shell

/** Reads the parts of `dumpsys window windows` that we need. */
object WindowDump {

    /** A visible window that makes Android hide every app overlay, ours included. */
    data class OverlayBlocker(val displayId: Int, val packageName: String)

    private val windowHeader = Regex("""^\s*Window #\d+ Window\{""")
    private val displayField = Regex("""\bmDisplayId=(\d+)""")
    private val packageField = Regex("""\bpackage=([\w.]+)""")
    private const val HIDES_OVERLAYS = "HIDE_NON_SYSTEM_OVERLAY_WINDOWS"

    fun overlayBlockers(dump: String): List<OverlayBlocker> {
        val found = LinkedHashSet<OverlayBlocker>()
        var displayId = -1
        var packageName = ""
        var hides = false
        var visible = false
        var surface = false
        fun finishWindow() {
            if (hides && visible && surface && displayId >= 0) found += OverlayBlocker(displayId, packageName)
        }
        for (line in dump.lineSequence()) {
            if (windowHeader.containsMatchIn(line)) {
                finishWindow()
                displayId = -1
                packageName = ""
                hides = false
                visible = false
                surface = false
                continue
            }
            if (displayId < 0) displayField.find(line)?.let { displayId = it.groupValues[1].toInt() }
            if (packageName.isEmpty()) packageField.find(line)?.let { packageName = it.groupValues[1] }
            if (HIDES_OVERLAYS in line) hides = true
            if ("mViewVisibility=0x0 " in line) visible = true
            if ("mHasSurface=true" in line) surface = true
        }
        finishWindow()
        return found.toList()
    }
}
