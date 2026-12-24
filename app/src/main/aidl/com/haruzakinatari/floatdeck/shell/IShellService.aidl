package com.haruzakinatari.floatdeck.shell;

import android.view.MotionEvent;
import android.view.Surface;

/** Runs inside the Shizuku user service process with shell (ADB) identity. */
interface IShellService {
    /** Reserved transaction code that the Shizuku server calls to stop the service. */
    void destroy() = 16777114;

    int createDisplay(String name, int width, int height, int densityDpi, in Surface surface) = 1;

    void resizeDisplay(int displayId, int width, int height, int densityDpi) = 2;

    void releaseDisplay(int displayId) = 3;

    /**
     * Starts an app on a display, stopping it first when {@code restart} is set.
     * Returns an empty string on success, otherwise a short error message.
     */
    String startActivityOnDisplay(String component, int displayId, boolean restart) = 4;

    /** True while at least one activity is visible on the display. */
    boolean hasActivityOnDisplay(int displayId) = 5;

    oneway void injectMotionEvent(in MotionEvent event, int displayId) = 6;

    oneway void injectKey(int keyCode, int displayId) = 7;

    /** Turns on the system freeform windowing developer settings. */
    String enableFreeformSettings() = 8;

    /**
     * "blocked displayId package" for each of our displays showing a screen that hides app
     * overlays, and "keyboard top" (0 while hidden).
     */
    String[] screenState() = 9;

    /** "taskId displayId topPackage" for every root task, front to back. */
    String[] rootTasks() = 10;

    /** Moves a root task to the front of a display. Returns an empty string on success. */
    String moveTask(int taskId, int displayId) = 11;

    /** Closes a root task and every screen in it. */
    void removeTask(int taskId) = 12;

    /** Resizes a root task to the given rectangle. Returns an empty string on success. */
    String resizeTask(int taskId, int left, int top, int right, int bottom) = 13;
}
