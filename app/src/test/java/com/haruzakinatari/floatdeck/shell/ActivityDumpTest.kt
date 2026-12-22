package com.haruzakinatari.floatdeck.shell

import org.junit.Assert.assertEquals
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

    // RootTaskInfo.toString() as printed by `am stack list`.
    private val stackList = """
        RootTask id=12 bounds=[0,0][821,1280] displayId=2 userId=0
         configuration={1.0 310mcc260mnc winConfig={ mWindowingMode=fullscreen } s.3}
          taskId=12: com.example/com.example.Main bounds=[0,0][821,1280] userId=0 visible=true topActivity=ComponentInfo{com.google.android.permissioncontroller/com.android.permissioncontroller.permission.ui.GrantPermissionsActivity}

        RootTask id=1 bounds=[0,0][1080,2400] displayId=0 userId=0
         configuration={1.0 310mcc260mnc}
          taskId=5: com.launcher/com.launcher.Home bounds=[0,0][1080,2400] userId=0 visible=true

        RootTask id=3 bounds=[0,0][1080,2400] displayId=0 userId=0
         configuration={1.0}
    """.trimIndent()

    @Test
    fun listsRootTasksWithTheirTopPackage() {
        assertEquals(
            listOf(
                RootTask(12, 2, "com.google.android.permissioncontroller"),
                RootTask(1, 0, "com.launcher"),
                RootTask(3, 0, ""),
            ),
            ActivityDump.rootTasks(stackList),
        )
    }

    @Test
    fun understandsTheOlderStackWording() {
        val dump = "Stack id=4 bounds=[0,0][1080,2340] displayId=7 userId=0\n" +
            "  taskId=9: com.example/.Main bounds=[0,0][1080,2340] userId=0 visible=true"
        assertEquals(listOf(RootTask(4, 7, "com.example")), ActivityDump.rootTasks(dump))
    }

    @Test
    fun rootTaskSurvivesTheBinderEncoding() {
        for (task in ActivityDump.rootTasks(stackList)) {
            assertEquals(task, RootTask.decode(task.encode()))
        }
    }

    @Test
    fun emptyDumpHasNothing() {
        assertFalse(ActivityDump.hasActivityOnDisplay("", 0))
    }
}
