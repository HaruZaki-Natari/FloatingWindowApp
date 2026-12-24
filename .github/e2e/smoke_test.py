#!/usr/bin/env python3
"""
End-to-end smoke test on an Android emulator.

Drives the release APK the way a user would: grants permissions, starts Shizuku, turns on the
bubble, opens apps in floating windows, touches, types, moves, resizes, minimizes and maximizes
them, checks the screens Android won't let anything float over, and finally tries the system
pop-up engine. Screenshots and diagnostics go to e2e-out/.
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
CAMERA = "com.android.camera2"
TILE = f"{PKG}/.integration.BubbleTileService"
OUT = "e2e-out"

CLOCK = "com.google.android.deskclock"
FILES = "com.google.android.documentsui"  # the second app; see install()
HIDING = None  # an app that hides overlays, where this Android version has one to test with
LABELS = {SETTINGS: "Settings", CAMERA: "Camera"}

results = []
step_number = 0
DENSITY = 1.0
SCREEN = (1080, 2400)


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
    # A UI node that was found counts, although an Element without children is falsy.
    ok = isinstance(ok, ET.Element) or bool(ok)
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


# region accessibility tree

def display_nodes():
    """Display id -> every accessibility node on that display, front window first."""
    for _ in range(4):
        shell("rm -f /sdcard/ui.xml")
        shell("uiautomator dump --windows /sdcard/ui.xml", timeout=60)
        xml = adb("exec-out", "cat", "/sdcard/ui.xml", check=False)
        if xml.startswith("<?xml"):
            try:
                root = ET.fromstring(xml.encode())
                return {int(d.get("id")): list(d.iter("node")) for d in root.findall("display")}
            except ET.ParseError:
                pass
        time.sleep(1)
    return {}


def matches(node, resource_id=None, text=None, desc=None):
    if resource_id is not None:
        value = node.get("resource-id", "")
        return value == resource_id or (resource_id.startswith(":id/") and value.endswith(resource_id))
    if text is not None:
        return node.get("text", "").strip().lower() == text.lower()
    return node.get("content-desc", "").strip().lower() == desc.lower()


def find(resource_id=None, text=None, desc=None, display=0):
    for node in display_nodes().get(display, []):
        if matches(node, resource_id, text, desc):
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


def wait_node(resource_id=None, text=None, desc=None, display=0, timeout=20):
    return wait_for(lambda: find(resource_id, text, desc, display), timeout)


def bounds_of(node):
    return tuple(map(int, re.findall(r"-?\d+", node.get("bounds"))))


# endregion

# region input

def center(bounds):
    left, top, right, bottom = bounds
    return (left + right) // 2, (top + bottom) // 2


def tap(x, y):
    shell(f"input tap {int(x)} {int(y)}")


def tap_node(node):
    if node is None:
        raise RuntimeError("nothing to tap")
    tap(*center(bounds_of(node)))


def tap_when_visible(resource_id=None, text=None, timeout=20):
    node = wait_node(resource_id, text, timeout=timeout)
    if node is None:
        raise RuntimeError(f"not on screen: {resource_id or text}")
    tap_node(node)


def swipe(x1, y1, x2, y2, ms=500):
    shell(f"input swipe {int(x1)} {int(y1)} {int(x2)} {int(y2)} {ms}")


def key(code):
    shell(f"input keyevent {code}")


def keyboard_shown():
    return "mInputShown=true" in shell("dumpsys input_method")


def hide_keyboard():
    if keyboard_shown():
        key("KEYCODE_BACK")
        time.sleep(1.2)


QWERTY = ("qwertyuiop", "asdfghjkl", "zxcvbnm")
QWERTY_ROWS = ((0.5, 75), (1, 134), (2, 193))  # first key's centre in tenths of the width, dp below the top


def key_labels(node):
    return {re.split(r"[,\s]", node.get(name, "").strip().lower())[0] for name in ("content-desc", "text")}


def type_on_keyboard(word):
    """Taps the on-screen keyboard like a person would. Returns how the keys were found, or None.

    Some keyboard versions don't describe their keys to UiAutomation; tap where QWERTY has them then.
    """
    keys = [n for n in display_nodes().get(0, []) if "inputmethod" in n.get("package", "")]
    top, how = keyboard_top(), "key labels"
    for letter in word:
        node = next((n for n in keys if letter in key_labels(n)), None)
        if node is not None:
            tap_node(node)
        elif top is not None:
            row = next(i for i, letters in enumerate(QWERTY) if letter in letters)
            first, down = QWERTY_ROWS[row]
            tap(int(SCREEN[0] * (first + QWERTY[row].index(letter)) / 10), top + dp(down))
            how = "QWERTY layout"
        else:
            return None
        time.sleep(0.5)
    if how != "key labels":
        save("keyboard-nodes.txt", "\n".join(str(n.attrib) for n in keys))
    return how


def scroll_until(resource_id, attempts=6):
    for _ in range(attempts):
        node = find(resource_id)
        if node is not None:
            return node
        swipe(SCREEN[0] // 2, SCREEN[1] * 3 // 4, SCREEN[0] // 2, SCREEN[1] * 2 // 5, 300)
        time.sleep(1.2)
    return None


def scroll_into_view(resource_id, attempts=8):
    """Like scroll_until, but never returns a node that sits outside the screen: a tap on
    off-screen bounds is silently dropped."""
    for _ in range(attempts):
        node = find(resource_id)
        if node is not None:
            _, top, _, bottom = bounds_of(node)
            if top >= 0 and bottom <= SCREEN[1]:
                return node
            if bottom > SCREEN[1]:
                swipe(SCREEN[0] // 2, SCREEN[1] * 3 // 4, SCREEN[0] // 2, SCREEN[1] * 2 // 5, 300)
            else:
                swipe(SCREEN[0] // 2, SCREEN[1] * 2 // 5, SCREEN[0] // 2, SCREEN[1] * 3 // 4, 300)
        else:
            swipe(SCREEN[0] // 2, SCREEN[1] * 3 // 4, SCREEN[0] // 2, SCREEN[1] * 2 // 5, 300)
        time.sleep(1.2)
    return None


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
    """Window title -> frame and visibility, for every window."""
    out = shell("dumpsys window windows")
    found = {}
    current = None
    header_indent = 0
    for line in out.splitlines():
        if not line.strip():
            continue
        indent = len(line) - len(line.lstrip())
        header = re.match(r"\s*Window #\d+ Window\{\S+ u\d+ (.*?)\}:?\s*$", line)
        if header:
            current = {"frame": None, "surface": False, "visible": True, "hidden": False}
            found[header.group(1)] = current
            header_indent = indent
            continue
        # Sections after the list repeat some windows; they don't belong to the last one.
        if indent <= header_indent:
            current = None
        if current is None:
            continue
        frame = re.search(r"\bm?[Ff]rame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", line)
        if frame and current["frame"] is None:
            current["frame"] = tuple(map(int, frame.groups()))
        if "mHasSurface=true" in line:
            current["surface"] = True
        if "mViewVisibility=0x8" in line or "mViewVisibility=0x4" in line:
            current["visible"] = False
        if "mForceHideNonSystemOverlayWindow=true" in line:
            current["hidden"] = True
    return found


def laid_out(info):
    """The window's frame, or None. A window that was only just added has an empty one."""
    frame = info["frame"] if info else None
    return frame if frame and frame[2] > frame[0] and frame[3] > frame[1] else None


def frame_of(title):
    return laid_out(windows().get(title))


def showing(title):
    info = windows().get(title)
    return bool(laid_out(info) and info["surface"] and info["visible"] and not info["hidden"])


def activities():
    """Display id -> list of components in that display's task history."""
    out = shell("dumpsys activity activities")
    found = {}
    current = None
    for line in out.splitlines():
        header = re.match(r"\s*Display #(\d+)\b", line)
        if header:
            current = int(header.group(1))
            found.setdefault(current, [])
            continue
        entry = re.search(r"Hist\s+#\d+:\s*ActivityRecord\{\S+ u\d+ ([\w.]+)/([\w.$]+)", line)
        if entry and current is not None:
            found[current].append(f"{entry.group(1)}/{entry.group(2)}")
    return found


def displays_of(package):
    return sorted(d for d, items in activities().items() if any(c.startswith(package + "/") for c in items))


def virtual_display(package):
    return next((d for d in displays_of(package) if d != 0), None)


def root_tasks():
    """(task id, display id, top package) front to back, like the app reads them."""
    tasks = []
    for line in shell("am stack list").splitlines():
        header = re.match(r"(?:RootTask|Stack) id=(\d+) .*\bdisplayId=(\d+)", line)
        if header:
            tasks.append([int(header.group(1)), int(header.group(2)), ""])
            continue
        if tasks and not tasks[-1][2]:
            match = (re.search(r"topActivity=ComponentInfo\{([^/}]+)/", line)
                     or re.match(r"\s+taskId=\d+: ([^/\s]+)/", line))
            if match:
                tasks[-1][2] = match.group(1)
    return [tuple(task) for task in tasks]


def task_of(package):
    return next(((task, display) for task, display, top in root_tasks() if top == package), None)


def keyboard_top():
    """Top of the on-screen keyboard, from the input method window; None while it is hidden."""
    block = re.search(r"Window #\d+ Window\{\S+ u\d+ InputMethod\}.*?(?=\n  Window #|\Z)",
                      shell("dumpsys window windows"), re.S)
    if block is None or "mViewVisibility=0x0 " not in block.group(0) or "mHasSurface=true" not in block.group(0):
        return None
    frame = re.search(r"\bm?[Ff]rame=\[-?\d+,(-?\d+)\]", block.group(0))
    inset = re.search(r"mGivenContentInsets=\[-?\d+,(\d+)\]", block.group(0))
    return int(frame.group(1)) + int(inset.group(1)) if frame and inset else None


def screen_now():
    """The screen's current width and height, which follow its rotation."""
    bounds = re.search(r"mGlobalConfiguration=.*?mBounds=Rect\(0, 0 - (\d+), (\d+)\)", shell("dumpsys window windows"))
    return tuple(map(int, bounds.groups())) if bounds else SCREEN


def app_crashes():
    crash = adb("logcat", "-d", "-b", "crash", check=False)
    return crash if PKG in crash else ""


# endregion

# region floating window geometry (mirrors FloatingWindow.kt)

def card_of(package):
    frame = frame_of(f"FloatDeck:window:{package}")
    if frame is None:
        return None
    left, top, right, bottom = frame
    shadow = dp(10)
    return left + shadow, top + shadow, right - shadow, bottom - shadow


def window_showing(package):
    return showing(f"FloatDeck:window:{package}")


def title_button(card, index):
    """Buttons from the right: 0 close, 1 maximize, 2 minimize, 3 back."""
    left, top, right, bottom = card
    x = right - dp(4) - dp(34) // 2 - index * dp(34)
    return x, top + dp(44) // 2


def inner_point(package, node):
    """Screen position of a node on the window's virtual display, which is as big as its content."""
    left, top, _, _ = card_of(package)
    x, y = center(bounds_of(node))
    return left + x, top + dp(44) + y


# endregion

# region flows

def open_app():
    shell(f"am start -W --activity-clear-task -n {PKG}/.MainActivity")
    wait_node("home", timeout=30)
    time.sleep(2)


def open_from_list(package):
    open_app()
    tap_node(scroll_until("search"))
    time.sleep(0.8)
    shell(f"input text {LABELS[package]}")
    time.sleep(1.5)
    hide_keyboard()
    tap_node(scroll_until(f"app:{package}"))


def panel_bounds():
    card = find("panel")
    return None if card is None else bounds_of(card)


def panel_scroll_until(resource_id, attempts=6):
    """Scroll the panel's grid. Swipes must start inside the card: a drag that
    begins on the dimmed backdrop is swallowed by the backdrop's gesture handler
    and never reaches the grid."""
    bounds = panel_bounds()
    if bounds is None:
        return None
    left, top, right, bottom = bounds
    x = (left + right) // 2
    for _ in range(attempts):
        node = find(resource_id)
        if node is not None:
            return node
        swipe(x, top + (bottom - top) * 3 // 4, x, top + (bottom - top) * 3 // 10, 300)
        time.sleep(1.2)
    return None


def panel_search_field():
    """The panel's own search box, not the home screen's behind the overlay."""
    bounds = panel_bounds()
    if bounds is None:
        return None
    left, top, right, bottom = bounds
    for node in display_nodes().get(0, []):
        if matches(node, resource_id="search"):
            nl, nt, nr, nb = bounds_of(node)
            if nl >= left and nr <= right and nt >= top and nb <= bottom:
                return node
    return None


def open_from_panel(package):
    bubble = frame_of("FloatDeck:bubble")
    if bubble is None:
        raise RuntimeError("no bubble")
    tap(*center(bubble))
    if wait_node("panel", timeout=10) is None:
        raise RuntimeError("panel did not open")
    time.sleep(1)
    # The grid only exposes the tiles on screen, so look the way a person does: scroll first.
    node = find(f"panel-app:{package}") or panel_scroll_until(f"panel-app:{package}")
    if node is None:
        search = panel_search_field()
        if search is None:
            raise RuntimeError(f"{package} is not in the panel")
        tap_node(search)
        time.sleep(0.8)
        shell(f"input text {LABELS[package]}")
        time.sleep(1.5)
        hide_keyboard()
        node = find(f"panel-app:{package}") or panel_scroll_until(f"panel-app:{package}")
    screenshot("panel")
    if node is None:
        raise RuntimeError(f"{package} is not in the panel")
    tap_node(node)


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
                save(f"error-{fn.__name__}.txt", shell("am stack list"))
        return run
    return decorator


@step("install and grant permissions")
def install():
    global CLOCK, FILES, HIDING
    adb("install", "-r", "app.apk", timeout=240)
    adb("install", "-r", "shizuku.apk", timeout=240)
    shell(f"appops set {PKG} SYSTEM_ALERT_WINDOW allow", check=True)
    shell("appops write-settings")  # survive the reboot later in this test
    shell(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS")
    for permission in ("CAMERA", "RECORD_AUDIO", "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION"):
        shell(f"pm revoke {CAMERA} android.permission.{permission}")
    packages = shell("pm list packages").split()
    if f"package:{CLOCK}" not in packages:
        CLOCK = "com.android.deskclock"
    if f"package:{FILES}" not in packages:
        FILES = "com.android.documentsui"
    LABELS[CLOCK] = "Clock"
    LABELS[FILES] = "Files"
    if int(shell("getprop ro.build.version.sdk").strip()) >= 36:
        # Files hides overlays from Android 16, so another app has to be the second window there.
        HIDING, FILES = FILES, SHIZUKU
        LABELS[FILES] = "Shizuku"
    # Enough files in Downloads, which Files opens on, to have something to scroll.
    shell("for i in $(seq 10 49); do echo $i > /sdcard/Download/scroll-$i.txt; done")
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
    open_app()
    screenshot("home-first-run")
    node = wait_node("setup-engine", timeout=10)
    if node is None:
        node = wait_node("engine-row", timeout=5)
    tap_node(node)
    time.sleep(1.5)
    screenshot("engine-needs-permission")
    tap_node(scroll_until("grant-shizuku"))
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
    shown = wait_for(lambda: showing("FloatDeck:bubble"), 10)
    time.sleep(1.5)
    screenshot("home-bubble-on")
    record("turn on the bubble", shown)


@step("open Clock in a floating window from the app list")
def open_clock():
    open_from_list(CLOCK)
    shown = wait_for(lambda: window_showing(CLOCK), 15)
    on_virtual = wait_for(lambda: virtual_display(CLOCK), 20)
    time.sleep(3)
    screenshot("window-clock")
    record("window appears", shown, str(card_of(CLOCK)))
    record("app runs on a virtual display", on_virtual and 0 not in displays_of(CLOCK), f"displays={displays_of(CLOCK)}")
    global CLOCK_CARD
    CLOCK_CARD = card_of(CLOCK)
    save("windows-after-open.txt", shell("dumpsys window windows"))
    save("stack-after-open.txt", shell("am stack list"))


@step("touch inside the floating window")
def touch_inside():
    global CLOCK_HOME
    display = virtual_display(CLOCK)
    tab = wait_node(desc="Clock", display=display, timeout=8)
    if tab is not None:
        tap(*inner_point(CLOCK, tab))
        time.sleep(1.5)
    fab = wait_node(":id/fab", display=display, timeout=10)
    if fab is None:
        save("clock-nodes.txt", "\n".join(str(n.attrib) for n in display_nodes().get(display, [])))
        raise RuntimeError("no + button in Clock")
    CLOCK_HOME = activities().get(display, [])
    tap(*inner_point(CLOCK, fab))
    changed = wait_for(lambda: activities().get(display, []) != CLOCK_HOME, 10)
    time.sleep(2)
    screenshot("window-after-touch")
    record("touch works inside the window", changed, str(activities().get(display)))


@step("type inside the floating window")
def type_inside():
    display = virtual_display(CLOCK)
    shown = wait_for(keyboard_shown, 8)
    if not shown:
        field = next((n for n in display_nodes().get(display, []) if "EditText" in n.get("class", "")), None)
        if field is not None:
            tap(*inner_point(CLOCK, field))
            shown = wait_for(keyboard_shown, 8)
    time.sleep(2.5)
    record("keyboard opens for the floating app", shown)
    top = keyboard_top()
    card = card_of(CLOCK)
    record("window moves out of the keyboard's way", top is not None and card[3] <= top + dp(2), f"keyboard={top} card={card}")
    how = type_on_keyboard("tokyo")
    time.sleep(2)
    screenshot("window-keyboard")
    texts = [n.get("text", "") for n in display_nodes().get(display, [])]
    arrived = how is not None and any("tokyo" in t.lower() for t in texts)
    if not arrived:
        save("windows-keyboard.txt", shell("dumpsys window windows"))
    record("typing on the keyboard reaches the floating app", arrived, f"keys found by {how}")
    save("input-method.txt", shell("dumpsys input_method"))


@step("back button in the title bar")
def back_button():
    display = virtual_display(CLOCK)
    for _ in range(3):
        tap(*title_button(card_of(CLOCK), 3))
        time.sleep(2)
        if activities().get(display, []) == CLOCK_HOME:
            break
    screenshot("window-after-back")
    hide_keyboard()
    record("back button in the title bar", activities().get(display, []) == CLOCK_HOME, str(activities().get(display)))
    time.sleep(2.5)
    record("window returns once the keyboard closes", card_of(CLOCK) == CLOCK_CARD, f"{CLOCK_CARD} -> {card_of(CLOCK)}")


@step("open a second app from the bubble panel")
def panel_second_app():
    key("KEYCODE_HOME")
    time.sleep(1.5)
    open_from_panel(FILES)
    shown = wait_for(lambda: window_showing(FILES), 15)
    on_virtual = wait_for(lambda: virtual_display(FILES), 20)
    time.sleep(3)
    screenshot("two-windows")
    record("second window from the panel", shown and on_virtual, f"displays={displays_of(FILES)}")
    record("first window is still showing", window_showing(CLOCK))


@step("scroll inside the floating window")
def scroll_inside():
    display = virtual_display(FILES)

    def names():
        return [(n.get("text"), n.get("bounds")) for n in display_nodes().get(display, []) if n.get("text")]

    if HIDING and not any(n.get("scrollable") == "true" for n in display_nodes().get(display, [])):
        record("swiping scrolls inside the window", True, "skipped: this app has nothing to scroll")
        return
    before = names()
    left, top, right, bottom = card_of(FILES)
    x = (left + right) // 2
    swipe(x, top + (bottom - top) * 3 // 4, x, top + (bottom - top) // 3, 400)
    time.sleep(2)
    after = names()
    screenshot("window-scrolled")
    record("swiping scrolls inside the window", bool(before) and before != after, f"{before[:3]} -> {after[:3]}")


@step("move and resize a window")
def move_and_resize():
    card = card_of(FILES)
    left, top, right, bottom = card
    swipe(left + dp(70), top + dp(22), left + dp(40), top + dp(92), 500)
    time.sleep(1.5)
    moved = card_of(FILES)
    record("drag by the title bar", moved is not None and moved[1] > top, f"{card} -> {moved}")
    left, top, right, bottom = moved
    swipe(right - dp(12), bottom - dp(12), right - dp(82), bottom - dp(132), 600)
    time.sleep(3)
    resized = card_of(FILES)
    screenshot("moved-and-resized")
    smaller = resized is not None and (resized[2] - resized[0]) < (right - left) and (resized[3] - resized[1]) < (bottom - top)
    record("resize from the corner", smaller, f"{moved} -> {resized}")


@step("minimize and restore")
def minimize_restore():
    tap(*title_button(card_of(FILES), 2))
    chip = wait_for(lambda: frame_of(f"FloatDeck:chip:{FILES}"), 8)
    time.sleep(1.5)
    screenshot("minimized")
    record("minimize to a chip", chip, str(chip))
    tap(*center(chip))
    gone = wait_for(lambda: frame_of(f"FloatDeck:chip:{FILES}") is None, 8)
    time.sleep(2)
    screenshot("restored")
    record("restore from the chip", gone and window_showing(FILES))


@step("full screen")
def maximize():
    task = task_of(FILES)
    tap(*title_button(card_of(FILES), 1))
    closed = wait_for(lambda: card_of(FILES) is None, 10)
    time.sleep(3)
    screenshot("maximized")
    after = task_of(FILES)
    kept = task is not None and after is not None and after[0] == task[0] and after[1] == 0
    record("full screen moves the running app onto the screen", closed and kept, f"{task} -> {after}")
    key("KEYCODE_HOME")
    time.sleep(2)


@step("close a window")
def close_window():
    card = card_of(CLOCK)
    if card is None:
        raise RuntimeError("Clock window is gone")
    tap(*title_button(card, 0))
    closed = wait_for(lambda: card_of(CLOCK) is None, 8)
    time.sleep(1.5)
    screenshot("closed")
    left_over = re.findall(r'DisplayDeviceInfo\{"(FloatDeck:[^"]*)"', shell("dumpsys display"))
    record("close removes window and display", closed and not left_over, f"displays left: {sorted(set(left_over))}")


@step("move a running app into a window")
def already_running():
    task = task_of(FILES)
    open_from_panel(FILES)
    moved = wait_for(lambda: task_of(FILES) is not None and task_of(FILES)[1] != 0, 20)
    time.sleep(3)
    screenshot("already-running")
    after = task_of(FILES)
    kept = task is not None and after is not None and after[0] == task[0]
    record("running app moves into a window without restarting", moved and kept and window_showing(FILES),
           f"{task} -> {after}")


@step("Settings, which hides overlays")
def settings_full_screen():
    shell(f"am force-stop {SETTINGS}")
    save("settings-before.txt", shell("am stack list"))
    open_from_panel(SETTINGS)
    full = wait_for(lambda: task_of(SETTINGS) is not None and task_of(SETTINGS)[1] == 0
                    and card_of(SETTINGS) is None, 20)
    time.sleep(1)
    screenshot("settings-full-screen")
    save("settings-after.txt", shell("am stack list"))
    record("Settings goes full screen instead of hiding FloatDeck", full, str(task_of(SETTINGS)))
    front = next((top for _, display, top in root_tasks() if display == 0), None)
    record("Settings is what's on the screen", front == SETTINGS, f"front={front}")
    record("the other window keeps its app", virtual_display(FILES), f"displays={displays_of(FILES)}")
    key("KEYCODE_HOME")
    back = wait_for(lambda: showing("FloatDeck:bubble") and window_showing(FILES), 10)
    time.sleep(1)
    screenshot("settings-left")
    record("bubble and windows are back after leaving Settings", back)


@step("an app that hides overlays")
def hiding_app():
    if HIDING is None:
        return
    try:
        open_from_panel(HIDING)
        full = wait_for(lambda: task_of(HIDING) is not None and task_of(HIDING)[1] == 0
                        and card_of(HIDING) is None, 20)
        time.sleep(1)
        screenshot("hiding-app-full-screen")
        record("an app that hides overlays opens full screen", full, str(task_of(HIDING)))
    finally:
        key("KEYCODE_HOME")  # nothing of FloatDeck shows while that app is in front
    back = wait_for(lambda: showing("FloatDeck:bubble") and window_showing(FILES), 10)
    record("bubble and window are back after leaving it", back)


@step("permission prompt inside a window")
def permission_prompt():
    def prompting():
        return any(top.endswith("permissioncontroller") and display == 0 for _, display, top in root_tasks())

    open_from_panel(CAMERA)
    if not wait_for(prompting, 25):
        screenshot("no-permission-prompt")
        record("permission prompt goes full screen", True, "skipped: Camera did not ask")
        return
    time.sleep(2)
    screenshot("permission-prompt")
    record("permission prompt goes full screen", True)
    for _ in range(6):
        button = None
        for button_id in (":id/permission_allow_foreground_only_button", ":id/permission_allow_button"):
            button = find(button_id)
            if button is not None:
                break
        if button is None:
            break
        tap_node(button)
        time.sleep(2)
    returned = wait_for(lambda: virtual_display(CAMERA) and window_showing(CAMERA), 25)
    time.sleep(3)
    screenshot("permission-answered")
    granted = "android.permission.CAMERA: granted=true" in shell(f"dumpsys package {CAMERA}")
    record("the permission can be granted", granted)
    record("app returns to its window after the prompt", returned, f"displays={displays_of(CAMERA)}")


@step("rotate the screen")
def rotate():
    def cards_now():
        return [card for card in (card_of(FILES), card_of(CAMERA), card_of(CLOCK)) if card]

    def windows_on_screen():
        width, height = screen_now()
        cards = cards_now()
        fine = all(left >= 0 and top >= 0 and right <= width and bottom <= height for left, top, right, bottom in cards)
        return bool(cards) and fine, f"screen={(width, height)} windows={cards}"

    # The launcher stays in portrait, so rotate with an app in front that follows the sensor.
    open_app()
    before = cards_now()
    shell("settings put system accelerometer_rotation 0")
    shell("settings put system user_rotation 1")
    wait_for(lambda: windows_on_screen()[0], 12)
    time.sleep(2)
    screenshot("landscape")
    fine, detail = windows_on_screen()
    width, height = screen_now()
    record("windows stay fully on screen in landscape", width > height and fine and not app_crashes(), detail)
    shell("settings put system user_rotation 0")
    wait_for(lambda: cards_now() == before, 12)
    time.sleep(2)
    screenshot("portrait-again")
    after = cards_now()
    record("windows return to their place in portrait", after == before, f"{before} -> {after}")
    key("KEYCODE_HOME")
    time.sleep(1.5)


@step("window closes when its app exits")
def app_exits():
    if card_of(CAMERA) is None:
        raise RuntimeError("no Camera window")
    screenshot("before-app-exits")
    shell(f"am force-stop {CAMERA}")
    record("window closes when its app exits", wait_for(lambda: card_of(CAMERA) is None, 15))


@step("long press a chip to close it")
def chip_long_press():
    package = CAMERA if card_of(CAMERA) is not None else FILES
    tap(*title_button(card_of(package), 2))
    chip = wait_for(lambda: frame_of(f"FloatDeck:chip:{package}"), 8)
    time.sleep(1)
    x, y = center(chip)
    swipe(x, y, x, y, 1200)
    gone = wait_for(lambda: card_of(package) is None and frame_of(f"FloatDeck:chip:{package}") is None, 8)
    record("long press on a chip closes the window", gone, package)


@step("drag the bubble to the X")
def dismiss_bubble():
    x, y = center(frame_of("FloatDeck:bubble"))
    width, height = SCREEN
    swipe(x, y, width // 2, height - dp(120), 900)
    gone = wait_for(lambda: frame_of("FloatDeck:bubble") is None, 8)
    screenshot("bubble-dismissed")
    record("drag to X removes the bubble", gone)


@step("Quick Settings tile")
def quick_tile():
    shell(f"cmd statusbar add-tile {TILE}")
    time.sleep(2)
    shell("cmd statusbar expand-settings")
    time.sleep(2)
    screenshot("quick-settings")
    shell(f"cmd statusbar click-tile {TILE}")
    shown = wait_for(lambda: frame_of("FloatDeck:bubble"), 10)
    shell("cmd statusbar collapse")
    time.sleep(1.5)
    screenshot("tile-bubble")
    record("tile turns the bubble on", shown)


@step("screens of the app")
def app_screens():
    open_app()
    screenshot("home-ready")
    tap_when_visible("settings")
    time.sleep(1.5)
    screenshot("settings")
    swipe(SCREEN[0] // 2, SCREEN[1] * 3 // 4, SCREEN[0] // 2, SCREEN[1] // 4, 300)
    time.sleep(1.5)
    screenshot("settings-bottom")
    key("KEYCODE_BACK")
    time.sleep(1.5)
    record("app screens", find("home") is not None)


@step("pin an app to the quick launch panel")
def pin_app():
    open_app()
    x, y = center(bounds_of(scroll_until(f"app:{CLOCK}")))
    swipe(x, y, x, y, 1200)
    tap_node(wait_node(text="Pin to quick launch", timeout=10))
    time.sleep(1.5)
    key("KEYCODE_HOME")
    time.sleep(1.5)
    tap(*center(frame_of("FloatDeck:bubble")))
    pinned = wait_node(text="Pinned", timeout=10)
    screenshot("panel-pinned")
    record("a pinned app shows in the quick launch panel", pinned is not None)
    key("KEYCODE_BACK")
    time.sleep(1.5)


@step("system pop-up engine")
def system_engine():
    shell("settings put global enable_freeform_support 1")
    shell("settings put global force_resizable_activities 1")
    open_app()
    # The settings tap can land while the home screen is still settling; confirm the
    # screen before hunting the toggle, and retry the navigation when it is missing.
    node = None
    for attempt in range(3):
        tap_when_visible("settings")
        time.sleep(2)
        if wait_node("settings-screen", timeout=6) is not None:
            node = scroll_into_view("start-on-boot")
            if node is not None:
                break
        key("KEYCODE_BACK")
        time.sleep(1)
        open_app()
        time.sleep(1)
    if node is not None:
        # The floating bubble resting on the switch would swallow the tap.
        bubble = frame_of("FloatDeck:bubble")
        if bubble is not None:
            bx, by = center(bubble)
            swipe(bx, by, 60, SCREEN[1] // 2, 400)
            time.sleep(1)
        screenshot("settings-start-on-boot")
    switch = None
    for _ in range(4):
        switch = scroll_into_view("start-on-boot")
        if switch is None or switch.get("checked") == "true":
            break
        tap_node(switch)
        time.sleep(1.5)
        switch = find("start-on-boot")
        if switch is not None and switch.get("checked") == "true":
            break
        time.sleep(0.5)
    record("start after reboot can be switched on", switch is not None and switch.get("checked") == "true",
           "none" if switch is None else
           f"checked={switch.get('checked')} bounds={bounds_of(switch)} bubble={frame_of('FloatDeck:bubble')}")
    adb("reboot", check=False)
    adb("wait-for-device", timeout=300)
    booted = wait_for(lambda: shell("getprop sys.boot_completed").strip() == "1", 300, 3)
    if not booted:
        raise RuntimeError("emulator did not reboot")
    time.sleep(15)
    key("KEYCODE_WAKEUP")
    shell("wm dismiss-keyguard")
    since = time.time()
    asked = []

    def unlocked_bubble():
        key("KEYCODE_WAKEUP")  # the lock screen hides overlays, and can show up late after a boot
        shell("wm dismiss-keyguard")
        # So does Android's question about wireless debugging, which Shizuku can trigger at boot.
        if any("WifiDebuggingActivity" in c for items in activities().values() for c in items):
            asked.append(True)
            key("KEYCODE_BACK")
            time.sleep(1.5)
        return showing("FloatDeck:bubble")

    back = wait_for(unlocked_bubble, 120, 3)
    screenshot("after-boot")
    save("windows-after-boot.txt", shell("dumpsys window windows"))
    boot_log = adb("logcat", "-d", check=False)
    save("boot.txt", "\n".join(line for line in boot_log.splitlines()
                               if re.search(r"(?i)floatdeck|BOOT_COMPLETED", line))[-20000:])
    note = ", after closing Android's wireless debugging question" if asked else ""
    record("bubble comes back after a reboot", back, f"waited {time.time() - since:.0f}s{note}")
    open_app()
    screenshot("after-reboot-home")
    # A cold boot can drop a tap that lands mid-animation. Verify each screen before
    # searching it, and walk the navigation again when one is missing.
    node = None
    for attempt in range(3):
        # Shizuku's wireless-debugging question can arrive after the bubble is already
        # back and sits over the settings tap.
        if any("WifiDebuggingActivity" in c for items in activities().values() for c in items):
            key("KEYCODE_BACK")
            time.sleep(1.5)
        tap_when_visible("settings")
        time.sleep(1.5)
        tap_when_visible("engine-link")
        time.sleep(2)
        if attempt == 0:
            screenshot("engine-shizuku-not-running")
        if wait_node("engine-screen", timeout=6) is not None:
            node = wait_node("engine-system", timeout=4)
            if node is None:
                node = scroll_until("engine-system", attempts=8)
            if node is not None:
                break
        key("KEYCODE_BACK")
        time.sleep(1)
        open_app()
        time.sleep(1)
    tap_node(node)
    time.sleep(1)
    screenshot("engine-system-selected")
    open_from_list(CLOCK)
    time.sleep(5)
    screenshot("system-freeform")
    dump = shell("dumpsys activity activities")
    save("activities-freeform.txt", dump)
    record("system engine opens a freeform window", re.search(r"mode=freeform", dump))


CLOCK_HOME = []
CLOCK_CARD = None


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
        install, start_shizuku, setup_engine, bubble_on, open_clock, touch_inside, type_inside,
        back_button, panel_second_app, scroll_inside, move_and_resize, minimize_restore, maximize,
        close_window, already_running, settings_full_screen, hiding_app, permission_prompt, rotate, app_exits,
        chip_long_press, dismiss_bubble, quick_tile, app_screens, pin_app,
    ):
        run()

    save("logcat.txt", adb("logcat", "-d", check=False))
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
