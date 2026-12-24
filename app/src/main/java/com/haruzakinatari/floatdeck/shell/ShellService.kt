package com.haruzakinatari.floatdeck.shell

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.input.InputManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import java.util.concurrent.ConcurrentHashMap
import kotlin.system.exitProcess

/**
 * Shizuku user service. It runs in its own process with shell (ADB) identity, which is allowed to
 * create trusted virtual displays, start activities on them and inject input into them.
 * There is no hidden API enforcement in that process, so reflection is safe here.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi", "WrongConstant")
class ShellService : IShellService.Stub() {

    private val displays = ConcurrentHashMap<Int, VirtualDisplay>()

    private val context: Context by lazy { ShellContext(systemContext()) }

    private val inputManager: Any by lazy { context.getSystemService(Context.INPUT_SERVICE)!! }

    private val injectMethod by lazy {
        InputManager::class.java.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
    }

    private val setDisplayIdMethod by lazy {
        InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
    }

    override fun destroy() {
        releaseAll()
        exitProcess(0)
    }

    override fun createDisplay(name: String, width: Int, height: Int, densityDpi: Int, surface: Surface): Int =
        binderSafe {
            val constructor = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
            constructor.isAccessible = true
            val display = constructor.newInstance(context)
                .createVirtualDisplay(name, width, height, densityDpi, surface, displayFlags())
                ?: error("The system refused to create a display")
            val id = display.display.displayId
            displays[id] = display
            try {
                showKeyboardOnMainDisplay(id)
            } catch (e: Exception) {
                Log.w(TAG, "Could not set the IME policy", e)
            }
            id
        }

    override fun resizeDisplay(displayId: Int, width: Int, height: Int, densityDpi: Int) {
        binderSafe { displays[displayId]?.resize(width, height, densityDpi) }
    }

    override fun releaseDisplay(displayId: Int) {
        binderSafe { displays.remove(displayId)?.release() }
    }

    override fun startActivityOnDisplay(component: String, displayId: Int, restart: Boolean): String = binderSafe {
        val target = ComponentName.unflattenFromString(component)
        if (target == null) {
            "Invalid component"
        } else if (displayId != Display.DEFAULT_DISPLAY && !displays.containsKey(displayId)) {
            "Unknown display"
        } else {
            val result = exec(
                *listOfNotNull("am", "start", "-S".takeIf { restart }).toTypedArray(),
                "--display", displayId.toString(),
                "-a", Intent.ACTION_MAIN,
                "-c", Intent.CATEGORY_LAUNCHER,
                "-f", LAUNCH_FLAGS,
                "-n", target.flattenToString(),
            )
            val failed = result.exitCode != 0 ||
                result.output.contains("Error:") ||
                result.output.contains("Exception")
            if (failed) result.output.take(500).ifEmpty { "am exited with ${result.exitCode}" } else ""
        }
    }

    override fun hasActivityOnDisplay(displayId: Int): Boolean = binderSafe {
        ActivityDump.hasActivityOnDisplay(exec("dumpsys", "activity", "activities").output, displayId)
    }

    override fun injectMotionEvent(event: MotionEvent, displayId: Int) {
        try {
            if (displays.containsKey(displayId)) inject(event, displayId)
        } catch (e: Exception) {
            Log.w(TAG, "Touch injection failed", e)
        } finally {
            event.recycle()
        }
    }

    override fun injectKey(keyCode: Int, displayId: Int) {
        if (!displays.containsKey(displayId)) return
        try {
            val now = SystemClock.uptimeMillis()
            for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                val event = KeyEvent(
                    now, now, action, keyCode, 0, 0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD,
                )
                inject(event, displayId)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Key injection failed", e)
        }
    }

    override fun enableFreeformSettings(): String = binderSafe {
        val results = listOf("enable_freeform_support", "force_resizable_activities")
            .map { exec("settings", "put", "global", it, "1") }
        if (results.all { it.exitCode == 0 }) "" else results.joinToString { it.output }.take(300)
    }

    override fun screenState(): Array<String> = binderSafe {
        val state = WindowDump.read(exec("dumpsys", "window", "windows").output)
        val blocked = state.blockers
            .filter { displays.containsKey(it.displayId) }
            .map { "blocked ${it.displayId} ${it.packageName}" }
        (blocked + "keyboard ${state.keyboardTop}").toTypedArray()
    }

    override fun rootTasks(): Array<String> = binderSafe {
        ActivityDump.rootTasks(exec("am", "stack", "list").output).map { it.encode() }.toTypedArray()
    }

    override fun moveTask(taskId: Int, displayId: Int): String = binderSafe {
        val result = exec("am", "display", "move-stack", taskId.toString(), displayId.toString())
        val failed = result.exitCode != 0 || result.output.contains("Exception")
        if (failed) result.output.take(300).ifEmpty { "am exited with ${result.exitCode}" } else ""
    }

    override fun removeTask(taskId: Int) {
        binderSafe { exec("am", "stack", "remove", taskId.toString()) }
    }

    override fun resizeTask(taskId: Int, left: Int, top: Int, right: Int, bottom: Int): String = binderSafe {
        val result = exec(
            "am", "task", "resize",
            taskId.toString(), left.toString(), top.toString(), right.toString(), bottom.toString(),
        )
        val failed = result.exitCode != 0 || result.output.contains("Exception") || result.output.contains("Error")
        if (failed) result.output.take(300).ifEmpty { "am exited with ${result.exitCode}" } else ""
    }

    private fun releaseAll() {
        displays.values.forEach { runCatching { it.release() } }
        displays.clear()
    }

    private fun inject(event: InputEvent, displayId: Int) {
        setDisplayIdMethod.invoke(event, displayId)
        injectMethod.invoke(inputManager, event, INJECT_MODE_ASYNC)
    }

    private fun displayFlags(): Int {
        var flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
            FLAG_SUPPORTS_TOUCH or
            FLAG_DESTROY_CONTENT_ON_REMOVAL
        // A trusted display lets apps open further screens inside the window. Shell may create
        // one from Android 13; OWN_FOCUS (14+) keeps typing inside the window while it is used.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) flags = flags or FLAG_TRUSTED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) flags = flags or FLAG_OWN_FOCUS
        return flags
    }

    private fun showKeyboardOnMainDisplay(displayId: Int) {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, "window") as IBinder
        val windowManager = Class.forName("android.view.IWindowManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)!!
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            windowManager.javaClass
                .getMethod("setDisplayImePolicy", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .invoke(windowManager, displayId, IME_POLICY_FALLBACK_DISPLAY)
        } else {
            windowManager.javaClass
                .getMethod("setShouldShowIme", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                .invoke(windowManager, displayId, false)
        }
    }

    private fun systemContext(): Context {
        val activityThread = Class.forName("android.app.ActivityThread")
        val thread = activityThread.getMethod("currentActivityThread").invoke(null)
            ?: activityThread.getMethod("systemMain").invoke(null)
        return activityThread.getMethod("getSystemContext").invoke(thread) as Context
    }

    private class ExecResult(val exitCode: Int, val output: String)

    private fun exec(vararg command: String): ExecResult {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        return ExecResult(process.waitFor(), output.trim())
    }

    /** Only a few exception types survive a binder call, so convert everything else. */
    private inline fun <T> binderSafe(block: () -> T): T = try {
        block()
    } catch (e: Throwable) {
        Log.e(TAG, "Shell call failed", e)
        val cause = e.cause ?: e
        throw IllegalStateException("${cause.javaClass.simpleName}: ${cause.message}")
    }

    private companion object {
        const val TAG = "FloatDeckShell"
        const val INJECT_MODE_ASYNC = 0
        const val IME_POLICY_FALLBACK_DISPLAY = 1

        /** FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_RESET_TASK_IF_NEEDED */
        const val LAUNCH_FLAGS = "0x10200000"

        // Hidden VIRTUAL_DISPLAY_FLAG_* values from DisplayManager.
        const val FLAG_SUPPORTS_TOUCH = 1 shl 6
        const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
        const val FLAG_TRUSTED = 1 shl 10
        const val FLAG_OWN_FOCUS = 1 shl 14
    }
}
