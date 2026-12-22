package com.haruzakinatari.floatdeck.shell

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityDumpTest {

    private val dump = """
        ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)
        Display #0 (activities from top to bottom):
          * Task{a1 #1 type=home U=0 visible=true}
            * Hist  #0: ActivityRecord{b2 u0 com.launcher/.Home t1}
        Display #7 (activities from top to bottom):
          * Task{c3 #9 type=standard U=0 visible=true}
            * Hist #0: ActivityRecord{d4 u0 com.example/.Main t9}
        Display #12 (activities from top to bottom):
        ResumedActivity: ActivityRecord{d4 u0 com.example/.Main t9}
    """.trimIndent()

    @Test
    fun findsActivitiesOnTheRequestedDisplayOnly() {
        assertTrue(ActivityDump.hasActivityOnDisplay(dump, 0))
        assertTrue(ActivityDump.hasActivityOnDisplay(dump, 7))
        assertFalse(ActivityDump.hasActivityOnDisplay(dump, 12))
        assertFalse(ActivityDump.hasActivityOnDisplay(dump, 1))
    }

    @Test
    fun emptyDumpHasNothing() {
        assertFalse(ActivityDump.hasActivityOnDisplay("", 0))
    }
}
