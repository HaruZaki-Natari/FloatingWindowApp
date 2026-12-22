#!/usr/bin/env python3
"""
End-to-end smoke test on an Android emulator.

Drives the release APK the way a user would: grants permissions, starts Shizuku, turns on the
bubble, opens apps in floating windows, touches, types, moves, resizes, minimizes and maximizes
them, and finally tries the system pop-up engine. Screenshots and diagnostics go to e2e-out/.
"""
import os
import re
import subprocess
import sys
import time
import traceback
import xml.etree.ElementTree as ET

PKG = "com.haruzakinatari.floatdeck"
SHIZUKU = "moe.shizuku.privileged.api"
SETTINGS = "com.android.settings"
OUT = "e2e-out"
TILE = f"{PKG}/.integration.BubbleTileService"

results = []
step_number = 0


def adb(*args, check=True, timeout=120, binary=False):
    proc = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
    if check and proc.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} failed: {proc.stderr.decode(errors='replace')[:400]}")
    return proc.stdout if binary else proc.stdout.decode(errors="replace")


def shell(command, check=False, timeout=120):
    return adb("shell", command, check=check, timeout=timeout)


def log(message):
    print(f"[e2e] {message}", flush=True)


def record(name, ok, detail=""):
    results.append((name, ok, detail))
    log(f"{'PASS' if ok else 'FAIL'} {name} {detail}")


def screenshot(name):
    global step_number
    step_number += 1
    path = os.path.join(OUT, f"{step_number:02d}-{name}.png")
    with open(path, "wb") as f:
        f.write(adb("exec-out", "screencap", "-p", binary=True, check=False))


def save(name, text):
    with open(os.path.join(OUT, name), "w") as f:
        f.write(text)


# region UI helpers

def ui_nodes():
    for _ in range(4):
        shell("rm -f /sdcard/ui.xml")
        shell("uiautomator dump /sdcard/ui.xml", timeout=60)
        xml = adb("exec-out", "cat", "/sdcard/ui.xml", check=False)
        if xml.startswith("<?xml"):
            try:
                return list(ET.fromstring(xml.encode()).iter("node"))
            except ET.ParseError:
                pass
        time.sleep(1)
    return []


def bounds_of(node):
    return tuple(map(int, re.findall(r"-?\d+", node.get("bounds"))))


def find(resource_id=None, text=None, nodes=None):
    for node in nodes if nodes is not None else ui_nodes():
        if resource_id is not None and node.get("resource-id") == resource_id:
            return node
        if text is not None and node.get("text", "").strip().lower() == text.lower():
            return node
    return None


def wait_for(predicate, timeout=20, interval=0.7):
    deadline = time.time() + timeout
    while True:
        value = predicate()
        # An Element without children is falsy, so test nodes explicitly.
        if isinstance(value, ET.Element) or value:
            return value
        if time.time() > deadline:
            return None
        time.sleep(interval)


def wait_node(resource_id=None, text=None, timeout=20):
    return wait_for(lambda: find(resource_id, text), timeout)


def scroll_until(resource_id, attempts=6):
    for _ in range(attempts):
        node = find(resource_id)
        if node is not None:
            return node
        swipe(SCREEN[0] // 2, SCREEN[1] * 3 // 4, SCREEN[0] // 2, SCREEN[1] * 2 // 5, 300)
        time.sleep(1.2)
    return None


def hide_keyboard():
    if keyboard_shown():
        key("KEYCODE_BACK")
        time.sleep(1.2)


def center(bounds):
    left, top, right, bottom = bounds
    return (left + right) // 2, (top + bottom) // 2


def tap(x, y):
    shell(f"input tap {int(x)} {int(y)}")


def tap_node(node):
    tap(*center(bounds_of(node)))


def tap_when_visible(resource_id=None, text=None, timeout=20):
    node = wait_node(resource_id, text, timeout)
    if node is None:
        raise RuntimeError(f"not on screen: {resource_id or text}")
    tap_node(node)


def swipe(x1, y1, x2, y2, ms=500):
    shell(f"input swipe {int(x1)} {int(y1)} {int(x2)} {int(y2)} {ms}")


def key(code):
    shell(f"input keyevent {code}")

# endregion

# region system state

def density():
    out = shell("wm density")
    return int(re.findall(r"density: (\d+)", out)[-1]) / 160.0


def screen_size():
    out = shell("wm size")
    return tuple(map(int, re.findall(r"(\d+)x(\d+)", out)[-1]))


def dp(value):
    return int(round(value * DENSITY))


def windows():
    """Window title -> (frame, has_surface) for every window."""
    out = shell("dumpsys window windows")
    found = {}
    current = None
    for line in out.splitlines():
        header = re.match(r"\s*Window #\d+ Window\{\S+ u\d+ (.*?)\}:?\s*$", line)
        if header:
            current = header.group(1)
            found[current] = {"frame": None, "surface": False, "visible": True}
            continue
        if current is None:
            continue
        frame = re.search(r"\bm?[Ff]rame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", line)
        if frame and found[current]["frame"] is None:
            found[current]["frame"] = tuple(map(int, frame.groups()))
        if "mHasSurface=true" in line:
            found[current]["surface"] = True
        if "mViewVisibility=0x8" in line or "mViewVisibility=0x4" in line:
            found[current]["visible"] = False
    return found


def window(title):
    info = windows().get(title)
    return info["frame"] if info and info["frame"] else None


def activities():
    """display id -> list of components in that display's task history."""
    out = shell("dumpsys activity activities")
    found = {}
    current = None
    for line in out.splitlines():
        header = re.match(r"\s*Display #(\d+)\b", line)
        if header:
            current = int(header.group(1))
            found.setdefault(current, [])
            continue
        record_ = re.search(r"Hist\s+#\d+:\s*ActivityRecord\{\S+ u\d+ ([\w.]+)/([\w.$]+)", line)
        if record_ and current is not None:
            found[current].append(f"{record_.group(1)}/{record_.group(2)}")
    return found


def displays_of(package):
    return sorted(d for d, items in activities().items() if any(c.startswith(package + "/") for c in items))


def activity_count(display_id):
    return len(activities().get(display_id, []))


def keyboard_shown():
    return "mInputShown=true" in shell("dumpsys input_method")


def app_crashes():
    crash = adb("logcat", "-d", "-b", "crash", check=False)
    return crash if PKG in crash else ""

# endregion

# region floating window geometry (mirrors FloatingWindow.kt)

def card_of(package):
    frame = window(f"FloatDeck:window:{package}")
    if frame is None:
        return None
    left, top, right, bottom = frame
    shadow = dp(10)
    return left + shadow, top + shadow, right - shadow, bottom - shadow


def title_button(card, index):
    """Buttons from the right: 0 close, 1 maximize, 2 minimize, 3 back."""
    left, top, right, bottom = card
    x = right - dp(4) - dp(34) // 2 - index * dp(34)
    return x, top + dp(44) // 2


def content_point(card, fx, fy):
    left, top, right, bottom = card
    top += dp(44)
    return int(left + (right - left) * fx), int(top + (bottom - top) * fy)

# endregion


def step(name):
    def decorator(fn):
        def run():
            log(f"--- {name}")
            try:
                fn()
            except Exception as error:  # keep going, later steps still tell us something
                traceback.print_exc()
                record(name, False, f"exception: {error}")
                screenshot(f"error-{fn.__name__}")
        return run
    return decorator


@step("install and grant permissions")
def install():
    adb("install", "-r", "app.apk", timeout=240)
    adb("install", "-r", "shizuku.apk", timeout=240)
    shell(f"appops set {PKG} SYSTEM_ALERT_WINDOW allow", check=True)
    shell("appops write-settings")  # survive the reboot later in this test
    shell(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS")
    record("install and grant permissions", True)


@step("start Shizuku")
def start_shizuku():
    shell(f"am start -W -n {SHIZUKU}/moe.shizuku.manager.MainActivity")
    time.sleep(3)
    apk = shell(f"pm path {SHIZUKU}").splitlines()[0].replace("package:", "").strip()
    lib_dir = os.path.dirname(apk) + "/lib"
    abi = shell(f"ls {lib_dir}").split()[0]
    out = shell(f"{lib_dir}/{abi}/libshizuku.so", timeout=90)
    save("shizuku-start.txt", out)
    time.sleep(4)
    running = "shizuku_server" in shell("ps -A")
    record("start Shizuku", running, out.strip().splitlines()[-1] if out.strip() else "")
    key("KEYCODE_HOME")
    time.sleep(1)


@step("set up engine and grant Shizuku access")
def setup_engine():
    shell(f"am start -W -n {PKG}/.MainActivity")
    wait_node("home", timeout=30)
    time.sleep(2)
    screenshot("home-first-run")
    node = wait_node("setup-engine", timeout=10)
    if node is None:
        node = wait_node("engine-row", timeout=5)
    if node is None:
        raise RuntimeError("no engine entry point on the home screen")
    tap_node(node)
    time.sleep(1.5)
    screenshot("engine-needs-permission")
    tap_when_visible("grant-shizuku")
    allow = wait_node(text="Allow all the time", timeout=20)
    screenshot("shizuku-dialog")
    if allow is None:
        raise RuntimeError("Shizuku permission dialog did not show")
    tap_node(allow)
    ready = wait_node(text="Ready", timeout=20)
    screenshot("engine-ready")
    record("set up engine and grant Shizuku access", ready is not None)
    tap_when_visible("back")
    time.sleep(1.5)


@step("turn on the bubble")
def bubble_on():
    tap_when_visible("bubble-switch")
    shown = wait_for(lambda: window("FloatDeck:bubble"), 10)
    time.sleep(1.5)
    screenshot("home-bubble-on")
    record("turn on the bubble", shown is not None, str(shown))


@step("open Settings in a floating window from the app list")
def open_settings():
    search = scroll_until("search")
    tap_node(search)
    time.sleep(0.8)
    shell("input text Settings")
    time.sleep(1.5)
    hide_keyboard()
    node = scroll_until(f"app:{SETTINGS}")
    if node is None:
        raise RuntimeError("Settings tile not found")
    tap_node(node)
    card = wait_for(lambda: card_of(SETTINGS), 15)
    time.sleep(1)
    hide_keyboard()
    on_virtual = wait_for(lambda: [d for d in displays_of(SETTINGS) if d != 0], 20)
    time.sleep(4)
    screenshot("window-settings")
    record("window appears", card is not None, str(card))
    record("Settings runs on a virtual display", bool(on_virtual), f"displays={displays_of(SETTINGS)}")
    save("activities-after-open.txt", shell("dumpsys activity activities"))
    save("windows-after-open.txt", shell("dumpsys window windows"))


@step("touch inside the floating window")
def touch_inside():
    card = card_of(SETTINGS)
    display_id = next(d for d in displays_of(SETTINGS) if d != 0)
    before = activities().get(display_id, [])
    changed = None
    # Tap list entries until one opens a sub screen.
    for fy in (0.55, 0.68, 0.42):
        tap(*content_point(card, 0.4, fy))
        changed = wait_for(lambda: activities().get(display_id, []) != before, 6)
        if changed:
            break
    time.sleep(2)
    screenshot("window-after-touch")
    record("touch navigates inside the window", bool(changed), str(activities().get(display_id)))

    count = activity_count(display_id)
    tap(*title_button(card, 3))
    went_back = wait_for(lambda: activity_count(display_id) < count, 8)
    time.sleep(1.5)
    screenshot("window-after-back")
    record("back button in the title bar", bool(went_back), str(activities().get(display_id)))


@step("scroll and type inside the floating window")
def type_inside():
    card = card_of(SETTINGS)
    x, y = content_point(card, 0.5, 0.8)
    swipe(x, y, x, y - dp(220), 250)
    time.sleep(1.5)
    screenshot("window-scrolled")
    swipe(x, y - dp(220), x, y, 150)
    swipe(x, y - dp(220), x, y, 150)
    time.sleep(1.5)
    display_id = next(d for d in displays_of(SETTINGS) if d != 0)
    before = activities().get(display_id, [])
    shown = False
    # The search bar of Settings sits near the top of its home screen.
    for fy in (0.2, 0.14, 0.27):
        tap(*content_point(card, 0.5, fy))
        time.sleep(2.5)
        if keyboard_shown():
            shown = True
            break
        if activities().get(display_id, []) != before:
            time.sleep(1.5)
            shown = keyboard_shown()
            break
    if shown:
        shell("input text wifi")
        time.sleep(2)
    screenshot("window-keyboard")
    record("keyboard opens for the floating app", shown)
    save("input-method.txt", shell("dumpsys input_method"))
    if keyboard_shown():
        key("KEYCODE_BACK")
        time.sleep(1)


@step("open a second app from the bubble panel")
def panel_second_app():
    bubble = window("FloatDeck:bubble")
    tap(*center(bubble))
    panel = wait_node("panel", timeout=10)
    time.sleep(1)
    screenshot("panel")
    if panel is None:
        raise RuntimeError("panel did not open")
    second = None
    for candidate in ("com.google.android.deskclock", "com.android.deskclock", "com.google.android.contacts"):
        node = find(f"panel-app:{candidate}")
        if node is None:
            tap_node(find("search"))
            time.sleep(0.5)
            shell(f"input text {candidate.split('.')[-1][:5]}")
            time.sleep(1.5)
            node = find(f"panel-app:{candidate}")
        if node is not None:
            tap_node(node)
            second = candidate
            break
    if second is None:
        raise RuntimeError("no second app found in the panel")
    globals()["SECOND"] = second
    card = wait_for(lambda: card_of(second), 15)
    on_virtual = wait_for(lambda: [d for d in displays_of(second) if d != 0], 20)
    time.sleep(4)
    screenshot("two-windows")
    record("second window from the panel", card is not None and bool(on_virtual), f"{second} displays={displays_of(second)}")


@step("move and resize a window")
def move_and_resize():
    package = globals().get("SECOND", SETTINGS)
    card = card_of(package)
    left, top, right, bottom = card
    swipe(left + dp(70), top + dp(22), left + dp(70) - dp(30), top + dp(22) + dp(70), 500)
    time.sleep(1.5)
    moved = card_of(package)
    record("drag by the title bar", moved is not None and moved[1] > top, f"{card} -> {moved}")
    left, top, right, bottom = moved
    swipe(right - dp(12), bottom - dp(12), right - dp(12) - dp(70), bottom - dp(12) - dp(120), 600)
    time.sleep(3)
    resized = card_of(package)
    screenshot("moved-and-resized")
    smaller = resized is not None and (resized[2] - resized[0]) < (right - left) and (resized[3] - resized[1]) < (bottom - top)
    record("resize from the corner", smaller, f"{moved} -> {resized}")


@step("minimize and restore")
def minimize_restore():
    package = globals().get("SECOND", SETTINGS)
    card = card_of(package)
    tap(*title_button(card, 2))
    chip = wait_for(lambda: window(f"FloatDeck:chip:{package}"), 8)
    time.sleep(1.5)
    screenshot("minimized")
    record("minimize to a chip", chip is not None, str(chip))
    tap(*center(chip))
    gone = wait_for(lambda: window(f"FloatDeck:chip:{package}") is None, 8)
    time.sleep(2)
    screenshot("restored")
    record("restore from the chip", bool(gone) and card_of(package) is not None)


@step("maximize")
def maximize():
    package = globals().get("SECOND", SETTINGS)
    card = card_of(package)
    tap(*title_button(card, 1))
    closed = wait_for(lambda: card_of(package) is None, 10)
    time.sleep(3)
    screenshot("maximized")
    record("maximize moves the app to the screen", bool(closed) and 0 in displays_of(package), f"displays={displays_of(package)}")
    key("KEYCODE_HOME")
    time.sleep(2)


@step("close a window")
def close_window():
    card = card_of(SETTINGS)
    if card is None:
        raise RuntimeError("Settings window is gone")
    tap(*title_button(card, 0))
    closed = wait_for(lambda: card_of(SETTINGS) is None, 8)
    time.sleep(1.5)
    screenshot("closed")
    left_over = re.findall(r'DisplayDeviceInfo\{"(FloatDeck:[^"]*)"', shell("dumpsys display"))
    record("close removes window and display", bool(closed) and not left_over, f"displays left: {sorted(set(left_over))}")


@step("open an app that is already running")
def already_running():
    shell(f"am start -W -n {SETTINGS}/.Settings")
    time.sleep(2)
    key("KEYCODE_HOME")
    time.sleep(1.5)
    bubble = window("FloatDeck:bubble")
    tap(*center(bubble))
    wait_node("panel", timeout=10)
    node = find(f"panel-app:{SETTINGS}")
    if node is None:
        tap_node(find("search"))
        time.sleep(0.5)
        shell("input text Settings")
        time.sleep(1.5)
        node = find(f"panel-app:{SETTINGS}")
    tap_node(node)
    on_virtual = wait_for(lambda: [d for d in displays_of(SETTINGS) if d != 0], 20)
    time.sleep(3)
    screenshot("already-running")
    record("running app moves into a window", bool(on_virtual), f"displays={displays_of(SETTINGS)}")


@step("rotate the screen")
def rotate():
    shell("settings put system accelerometer_rotation 0")
    shell("settings put system user_rotation 1")
    time.sleep(4)
    screenshot("landscape")
    card = card_of(SETTINGS)
    record("survives rotation", card is not None and not app_crashes(), str(card))
    shell("settings put system user_rotation 0")
    time.sleep(3)


@step("long press a chip to close it")
def chip_long_press():
    card = card_of(SETTINGS)
    tap(*title_button(card, 2))
    chip = wait_for(lambda: window(f"FloatDeck:chip:{SETTINGS}"), 8)
    time.sleep(1)
    x, y = center(chip)
    swipe(x, y, x, y, 1200)
    gone = wait_for(lambda: card_of(SETTINGS) is None and window(f"FloatDeck:chip:{SETTINGS}") is None, 8)
    record("long press on a chip closes the window", bool(gone))


@step("drag the bubble to the X")
def dismiss_bubble():
    bubble = window("FloatDeck:bubble")
    x, y = center(bubble)
    width, height = SCREEN
    swipe(x, y, width // 2, height - dp(120), 900)
    gone = wait_for(lambda: window("FloatDeck:bubble") is None, 8)
    screenshot("bubble-dismissed")
    record("drag to X removes the bubble", bool(gone))


@step("Quick Settings tile")
def quick_tile():
    shell(f"cmd statusbar add-tile {TILE}")
    time.sleep(2)
    shell("cmd statusbar expand-settings")
    time.sleep(2)
    screenshot("quick-settings")
    shell(f"cmd statusbar click-tile {TILE}")
    shown = wait_for(lambda: window("FloatDeck:bubble"), 10)
    shell("cmd statusbar collapse")
    time.sleep(1.5)
    screenshot("tile-bubble")
    record("tile turns the bubble on", shown is not None)


@step("screens of the app")
def app_screens():
    shell(f"am start -W -n {PKG}/.MainActivity")
    wait_node("home", timeout=20)
    time.sleep(2)
    screenshot("home-ready")
    tap_when_visible("settings")
    time.sleep(1.5)
    screenshot("settings")
    swipe(SCREEN[0] // 2, SCREEN[1] * 3 // 4, SCREEN[0] // 2, SCREEN[1] // 4, 300)
    time.sleep(1.5)
    screenshot("settings-bottom")
    tap_when_visible("back")
    time.sleep(1)
    record("app screens", True)


@step("system pop-up engine")
def system_engine():
    shell("settings put global enable_freeform_support 1")
    shell("settings put global force_resizable_activities 1")
    adb("reboot", check=False)
    adb("wait-for-device", timeout=300)
    booted = wait_for(lambda: shell("getprop sys.boot_completed").strip() == "1", 300, 3)
    if not booted:
        raise RuntimeError("emulator did not reboot")
    time.sleep(15)
    key("KEYCODE_WAKEUP")
    shell("wm dismiss-keyguard")
    time.sleep(3)
    shell(f"am start -W -n {PKG}/.MainActivity")
    wait_node("home", timeout=40)
    time.sleep(3)
    screenshot("after-reboot-home")
    tap_when_visible("settings")
    time.sleep(1)
    tap_when_visible("engine-link")
    time.sleep(1.5)
    screenshot("engine-shizuku-not-running")
    node = find("engine-system")
    if node is None:
        swipe(SCREEN[0] // 2, SCREEN[1] * 3 // 4, SCREEN[0] // 2, SCREEN[1] // 4, 300)
        time.sleep(1)
        node = find("engine-system")
    tap_node(node)
    time.sleep(1)
    screenshot("engine-system-selected")
    key("KEYCODE_BACK")
    time.sleep(1)
    key("KEYCODE_BACK")
    wait_node("home", timeout=10)
    tap_node(scroll_until("search"))
    time.sleep(0.8)
    shell("input text Clock")
    time.sleep(1.5)
    hide_keyboard()
    node = scroll_until("app:com.google.android.deskclock")
    if node is None:
        node = scroll_until("app:com.android.deskclock", 2)
    tap_node(node)
    time.sleep(5)
    screenshot("system-freeform")
    dump = shell("dumpsys activity activities")
    save("activities-freeform.txt", dump)
    freeform = re.search(r"mode=freeform", dump)
    record("system engine opens a freeform window", freeform is not None)


def main():
    os.makedirs(OUT, exist_ok=True)
    adb("wait-for-device", timeout=300)
    wait_for(lambda: shell("getprop sys.boot_completed").strip() == "1", 300, 3)
    global DENSITY, SCREEN
    DENSITY = density()
    SCREEN = screen_size()
    log(f"screen {SCREEN} density {DENSITY}")
    adb("logcat", "-c", check=False)

    for run in (
        install, start_shizuku, setup_engine, bubble_on, open_settings, touch_inside, type_inside,
        panel_second_app, move_and_resize, minimize_restore, maximize, close_window,
        already_running, rotate, chip_long_press, dismiss_bubble, quick_tile, app_screens,
    ):
        run()

    save("logcat-floatdeck.txt", "\n".join(
        line for line in adb("logcat", "-d", check=False).splitlines()
        if re.search(r"FloatDeck|floatdeck|AndroidRuntime|Shizuku", line)
    )[-200_000:])
    crashes = app_crashes()
    save("crashes.txt", crashes)
    record("no crashes (Shizuku engine)", not crashes, crashes[:600])

    system_engine()
    crashes = app_crashes()
    record("no crashes (system engine)", not crashes, crashes[:600])

    summary = "\n".join(f"{'PASS' if ok else 'FAIL'}  {name}  {detail}"[:300] for name, ok, detail in results)
    save("results.txt", summary)
    print(summary)
    return 0 if all(ok for _, ok, _ in results) else 1


if __name__ == "__main__":
    sys.exit(main())
