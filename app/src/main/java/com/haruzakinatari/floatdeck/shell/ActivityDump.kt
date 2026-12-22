package com.haruzakinatari.floatdeck.shell

/** Reads the parts of `dumpsys activity activities` that we need. */
object ActivityDump {

    private val displayHeader = Regex("""^Display #(\d+)\b""")
    private val historyRecord = Regex("""Hist\s+#\d+:\s*ActivityRecord\{""")

    fun hasActivityOnDisplay(dump: String, displayId: Int): Boolean {
        var inside = false
        for (line in dump.lineSequence()) {
            val header = displayHeader.find(line)
            if (header != null) {
                inside = header.groupValues[1].toIntOrNull() == displayId
                continue
            }
            if (inside && historyRecord.containsMatchIn(line)) return true
        }
        return false
    }
}
