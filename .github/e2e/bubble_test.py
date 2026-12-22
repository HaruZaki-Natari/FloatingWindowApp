#!/usr/bin/env python3
"""
End-to-end test of the Android bubbles engine: no root and no Shizuku.

Installs the release APK on a clean emulator, turns the two switches on the way a user would,
then opens other apps as bubbles and checks that they really run inside one. Screenshots and
diagnostics go to e2e-out/.
"""
import os
import re
import sys
import time

import smoke_test as e2e
from smoke_test import PKG, adb, key, log, record, save, screenshot, shell, wait_for, wait_node

FIXED = "com.example.fixedsize"  # a test app Android may not resize, built by the workflow
BUBBLE_TAG = "bubble:"


def sdk():
    return int(shell("getprop ro.build.version.sdk").strip())


def task_of(package):
    """(task id, display, windowing mode) of the root task showing this package."""
    blocks = re.split(r"(?m)^(?=(?:RootTask|Stack) id=)", shell("am stack list"))
    for block in blocks:
        header = re.match(r"(?:RootTask|Stack) id=(\d+) .*?\bdisplayId=(\d+)", block)
        if not header:
            continue
        for line in block.splitlines():
            task = re.match(r"\s+taskId=(\d+): ([^/\s]+)/", line)
            if task and task.group(2) == package:
                mode = re.search(r"mWindowingMode=([\w-]+)", block)
                return int(task.group(1)), int(header.group(2)), mode.group(1) if mode else "?"
    return None


def on_screen(package):
    """Whether any of the app's UI is on view. Includes what Android 11 draws inside a bubble."""
    return any(n.get("package") == package for n in e2e.display_nodes().get(0, []))


def in_bubble(package):
    """Open in a bubble: a task in a window of its own, with its UI on view.

    Window focus can't tell this on Android 11, where a bubble's app runs on a private display.
    """
    task = task_of(package)
    return bool(task and task[2] == "multi-window" and on_screen(package))


def describe(package):
    return f"task={task_of(package)} on_screen={on_screen(package)}"


def systemui_nodes():
    return [n for n in e2e.display_nodes().get(0, []) if n.get("package") == "com.android.systemui"]


def bubble_icon():
    """A collapsed bubble (or stack of them). Android names it "<title> from FloatDeck"."""
    for node in systemui_nodes():
        if " from FloatDeck" in node.get("content-desc", ""):
            left, top, right, bottom = e2e.bounds_of(node)
            if right - left > e2e.dp(30) and bottom - top > e2e.dp(30):
                return node
    return None


def dismiss_education():
    """The first bubble comes with a tip from Android that covers part of it."""
    for _ in range(3):
        button = next((n for n in e2e.display_nodes().get(0, [])
                       if n.get("text", "").strip().lower() in ("got it", "ok")
                       and n.get("package") == "com.android.systemui"), None)
        if button is None:
            return
        screenshot("bubble-tip")
        e2e.tap_node(button)
        time.sleep(1.5)


def expanded():
    return in_bubble(e2e.CLOCK) or in_bubble(e2e.FILES)


def collapse():
    """Back on an app's first screen shrinks its bubble to the icon."""
    for _ in range(3):
        if not expanded():
            return True
        key("KEYCODE_BACK")
        time.sleep(2)
    return not expanded()


def diagnostics(name):
    save(f"{name}-stack.txt", shell("am stack list"))
    dump = shell("dumpsys notification --noredact")
    save(f"{name}-notifications.txt", "\n".join(
        line for line in dump.splitlines() if re.search(r"(?i)floatdeck|bubble", line))[:30000])
    ui = shell("dumpsys activity service com.android.systemui/.SystemUIService", timeout=120)
    save(f"{name}-systemui.txt", "\n".join(
        line for line in ui.splitlines()
        if re.search(r"(?i)bubble|expanded", line)
        and not re.search(r"State\[|NotificationContentView", line))[:40000])
    shell("uiautomator dump --windows /sdcard/diag.xml", timeout=60)
    save(f"{name}-ui.xml", adb("exec-out", "cat", "/sdcard/diag.xml", check=False))


@e2e.step("install")
def install():
    adb("install", "-r", "app.apk", timeout=240)
    adb("install", "-r", "fixed.apk", timeout=240)
    shell(f"appops set {PKG} SYSTEM_ALERT_WINDOW allow", check=True)  # for FloatDeck's own button
    # A slow emulator's launcher can stop responding, and its dialog would cover everything.
    shell("settings put global hide_error_dialogs 1", check=True)
    packages = shell("pm list packages").split()
    if f"package:{e2e.CLOCK}" not in packages:
        e2e.CLOCK = "com.android.deskclock"
    e2e.FILES = "com.google.android.contacts"  # the second app
    e2e.LABELS.update({e2e.CLOCK: "Clock", e2e.FILES: "Contacts", FIXED: "Fixed"})
    record("install", True, f"Android API {sdk()}")


@e2e.step("set up Android bubbles from the app")
def set_up():
    e2e.open_app()
    screenshot("home-first-run")
    e2e.tap_when_visible("setup-engine")
    time.sleep(1.5)
    screenshot("engine-first-run")
    if sdk() >= 33:
        e2e.tap_when_visible("bubble-notifications")
        allow = wait_node(":id/permission_allow_button", timeout=15)
        screenshot("notification-prompt")
        e2e.tap_node(allow)
        time.sleep(2)
    e2e.tap_when_visible("bubble-settings")
    time.sleep(3)
    screenshot("bubble-settings")
    option = wait_node(text="All conversations can bubble", timeout=10)
    if option is None:
        diagnostics("bubble-settings")
        shell(f"cmd notification set_bubbles {PKG} 1", check=True)
        record("Android's bubble settings screen offers the switch", False, "set from adb instead")
    else:
        e2e.tap_node(option)
        record("Android's bubble settings screen offers the switch", True)
    time.sleep(2)
    screenshot("bubble-settings-chosen")
    key("KEYCODE_BACK")
    time.sleep(2)
    ready = wait_for(lambda: e2e.find("bubbles-ready") is not None or e2e.find(text="Ready") is not None, 10)
    screenshot("engine-ready")
    record("app reports bubbles ready", ready)
    e2e.tap_when_visible("back")
    time.sleep(1.5)
    record("home shows Android bubbles as the window engine", wait_node(text="Android bubbles", timeout=5))
    screenshot("home-ready")


@e2e.step("open Clock as a bubble from the app list")
def open_clock():
    clock = e2e.CLOCK
    e2e.open_from_list(clock)
    opened = wait_for(lambda: in_bubble(clock), 20)
    time.sleep(2)
    dismiss_education()
    time.sleep(2)
    screenshot("bubble-clock")
    diagnostics("clock")
    record("Clock opens in an expanded Android bubble", opened and in_bubble(clock), describe(clock))


@e2e.step("use the app inside the bubble")
def touch_inside():
    def clock_texts():
        return sorted(n.get("text", "") for n in e2e.display_nodes().get(0, [])
                      if n.get("package") == e2e.CLOCK and n.get("text"))

    before = clock_texts()
    tab = next((n for n in e2e.display_nodes().get(0, []) if n.get("package") == e2e.CLOCK
                and "stopwatch" in (n.get("text", "") + n.get("content-desc", "")).lower()), None)
    e2e.tap_node(tab)
    time.sleep(2)
    after = clock_texts()
    screenshot("bubble-clock-stopwatch")
    record("taps reach the app in the bubble", before != after and in_bubble(e2e.CLOCK), f"{before[:4]} -> {after[:4]}")


@e2e.step("shrink the bubble and use another app")
def shrink_and_switch():
    clock = e2e.CLOCK
    task = task_of(clock)
    collapsed = collapse()
    icon = wait_for(bubble_icon, 10)
    screenshot("collapsed")
    record("the bubble shrinks to a floating icon", collapsed and icon is not None,
           f"{describe(clock)} icon={icon.get('content-desc') if icon is not None else None}")
    shell(f"am start -W -n {PKG}/.MainActivity")
    shell("am start -W -a android.settings.SETTINGS")
    time.sleep(3)
    icon = wait_for(bubble_icon, 10)
    screenshot("over-settings")
    record("the icon stays on top of other apps", icon is not None)
    x, y = e2e.center(e2e.bounds_of(icon))
    e2e.tap(x, y)
    opened = wait_for(lambda: in_bubble(clock), 8)
    if not opened:
        screenshot("first-tap-tip")  # Android explains bubbles the first time instead of opening
        e2e.tap(x, y)
        opened = wait_for(lambda: in_bubble(clock), 10)
    time.sleep(1.5)
    screenshot("reopened-over-settings")
    record("tapping the icon brings the app back, still running", opened and task_of(clock) == task,
           f"{task} -> {task_of(clock)}")
    collapse()


@e2e.step("open a second app from FloatDeck's own button")
def open_from_button():
    files = e2e.FILES
    e2e.open_app()
    e2e.tap_when_visible("bubble-switch")
    shown = wait_for(lambda: e2e.showing("FloatDeck:bubble"), 10)
    record("FloatDeck button is on", shown)
    key("KEYCODE_HOME")
    time.sleep(2)
    e2e.open_from_panel(files)
    opened = wait_for(lambda: in_bubble(files), 20)
    time.sleep(3)
    screenshot("bubble-files")
    diagnostics("files")
    record("the panel opens a second app as a bubble", opened, describe(files))
    record("the first bubble's app is still running", task_of(e2e.CLOCK), str(task_of(e2e.CLOCK)))


@e2e.step("reopen a bubbled app")
def reopen():
    clock = e2e.CLOCK
    collapse()
    key("KEYCODE_HOME")
    time.sleep(2)
    task = task_of(clock)
    e2e.open_from_panel(clock)
    opened = wait_for(lambda: in_bubble(clock), 20)
    time.sleep(2)
    screenshot("bubble-clock-again")
    record("asking for a bubbled app again brings its bubble forward", opened and task_of(clock) == task,
           f"{task} -> {describe(clock)}")
    collapse()


@e2e.step("an app Android will not bubble")
def refused():
    key("KEYCODE_HOME")
    time.sleep(1.5)
    e2e.open_from_list(FIXED)
    opened = wait_for(lambda: on_screen(FIXED), 20)
    time.sleep(2)
    screenshot("fixed-size-app")
    task = task_of(FIXED)
    record("it opens full screen instead", opened and task is not None and task[2] == "fullscreen", describe(FIXED))
    listed = shell("cmd notification list")
    save("notification-keys.txt", listed)
    record("and leaves no notification behind", f"{BUBBLE_TAG}{FIXED}/" not in listed)


@e2e.step("Close all")
def close_all():
    key("KEYCODE_HOME")
    time.sleep(1.5)
    shell("cmd statusbar expand-notifications")
    time.sleep(2)
    screenshot("shade")
    button = e2e.find(text="Close all") or e2e.find(desc="Close all")
    if button is None:
        title = e2e.find(text="FloatDeck is running")
        if title is None:
            raise RuntimeError("FloatDeck's notification is not in the shade")
        x, y = e2e.center(e2e.bounds_of(title))
        e2e.swipe(x, y, x, y + e2e.dp(160), 300)
        time.sleep(2)
        screenshot("shade-expanded")
        button = wait_node(text="Close all", timeout=5)
    e2e.tap_node(button)
    time.sleep(3)
    shell("cmd statusbar collapse")
    time.sleep(2)
    screenshot("closed-all")
    record("Close all removes the bubbles", bubble_icon() is None and task_of(e2e.CLOCK) is None
           and task_of(e2e.FILES) is None, f"clock={task_of(e2e.CLOCK)} files={task_of(e2e.FILES)}")


@e2e.step("bubble an app that is already open full screen")
def already_running():
    # Most of the time the app someone wants to float is one they were just using.
    clock = e2e.CLOCK
    shell(f"am force-stop {clock}")
    shell(f"monkey -p {clock} -c android.intent.category.LAUNCHER 1")
    started = wait_for(lambda: on_screen(clock), 20)
    before = task_of(clock)
    key("KEYCODE_HOME")
    time.sleep(2)
    e2e.open_from_list(clock)
    wait_for(lambda: in_bubble(clock), 20)
    # From Android 14 the app is closed and bubbled afresh, so look once it has settled.
    time.sleep(6)
    opened = wait_for(lambda: in_bubble(clock), 10)
    screenshot("already-running")
    record("an app that was already open moves into a bubble", started and opened,
           f"{before} -> {describe(clock)}")
    collapse()


def main():
    os.makedirs(e2e.OUT, exist_ok=True)
    adb("wait-for-device", timeout=300)
    wait_for(lambda: shell("getprop sys.boot_completed").strip() == "1", 300, 3)
    e2e.DENSITY = e2e.density()
    e2e.SCREEN = e2e.screen_size()
    log(f"screen {e2e.SCREEN} density {e2e.DENSITY}")
    adb("logcat", "-c", check=False)

    for run in (install, set_up, open_clock, touch_inside, shrink_and_switch, open_from_button, reopen,
                refused, close_all, already_running):
        run()

    logcat = adb("logcat", "-d", check=False)
    save("logcat.txt", "\n".join(line for line in logcat.splitlines()
                                 if re.search(r"(?i)floatdeck|bubble|AndroidRuntime", line))[-60000:])
    crashes = e2e.app_crashes()
    save("crashes.txt", crashes)
    record("no crashes", not crashes, crashes[:600])

    summary = "\n".join(f"{'PASS' if ok else 'FAIL'}  {name}  {detail}"[:300] for name, ok, detail in e2e.results)
    save("results.txt", summary)
    print(summary)
    return 0 if all(ok for _, ok, _ in e2e.results) else 1


if __name__ == "__main__":
    sys.exit(main())
