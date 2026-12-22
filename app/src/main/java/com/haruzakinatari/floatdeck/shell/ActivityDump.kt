package com.haruzakinatari.floatdeck.shell

/** A root task from `am stack list`, sent from the shell service as one line. */
data class RootTask(val id: Int, val displayId: Int, val topPackage: String) {
    fun encode(): String = "$id $displayId $topPackage"

    companion object {
        fun decode(line: String): RootTask {
            val (id, displayId, topPackage) = line.split(' ', limit = 3)
            return RootTask(id.toInt(), displayId.toInt(), topPackage)
        }
    }
}

/** Reads the parts of `dumpsys activity activities` and `am stack list` that we need. */
object ActivityDump {

    private val displayHeader = Regex("""^Display #(\d+)\b""")
    private val historyRecord = Regex("""Hist\s+#\d+:\s*ActivityRecord\{""")

    // Android 10 and 11 call a root task a "Stack".
    private val rootTaskHeader = Regex("""^(?:RootTask|Stack) id=(\d+) .*\bdisplayId=(\d+)""")
    private val topActivity = Regex("""\btopActivity=ComponentInfo\{([^/}]+)/""")
    private val childTask = Regex("""^\s+taskId=\d+: ([^/\s]+)/""")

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

    /** Parses `am stack list`, which lists root tasks front to back. */
    fun rootTasks(dump: String): List<RootTask> {
        val tasks = mutableListOf<RootTask>()
        for (line in dump.lineSequence()) {
            val header = rootTaskHeader.find(line)
            if (header != null) {
                val (id, displayId) = header.destructured
                tasks += RootTask(id.toInt(), displayId.toInt(), "")
                continue
            }
            val last = tasks.lastOrNull() ?: continue
            if (last.topPackage.isNotEmpty()) continue
            val match = topActivity.find(line) ?: childTask.find(line) ?: continue
            tasks[tasks.lastIndex] = last.copy(topPackage = match.groupValues[1])
        }
        return tasks
    }
}
