#!/usr/bin/env python3
"""
End-to-end test of the web windows: only "Display over other apps", no engine.

A test page served from this machine reports what happens inside the window (adb reverse makes
it "localhost" on the emulator). Screenshots and diagnostics go to e2e-out/.
"""
import os
import base64
import re
import sys
import threading
import time
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import smoke_test as e2e
from smoke_test import PKG, adb, key, log, record, save, screenshot, shell, tap, tap_node, wait_for, wait_node

PORT = 8765
TINY_PNG = "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAEUlEQVR4nGP4z8AARGDiPwMAHfAD/aAzCYkAAAAASUVORK5CYII="
SITE = "web:localhost"
WINDOW = f"FloatDeck:{SITE}"
CHIP = f"FloatDeck:chip:{SITE}"
YOUTUBE = "FloatDeck:web:youtube.com"

# Every control is a 56px block at a fixed place, so it can be tapped by position.
PAGE = """<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Test page</title>
<style>body{margin:0;font:18px sans-serif}
.row{position:absolute;left:10px;width:calc(100% - 20px);height:48px;font-size:18px;box-sizing:border-box}</style>
<input class="row" style="top:8px" id="name" aria-label="Name" autocomplete="off">
<select class="row" style="top:64px" id="fruit"><option>Apple</option><option>Banana</option><option>Cherry</option></select>
<input class="row" style="top:120px" id="day" type="date">
<button class="row" style="top:176px" id="ask">Ask me</button>
<a class="row" style="top:232px;display:block;line-height:48px" href="/second.html">Next page</a>
<input class="row" style="top:288px" id="upload" type="file" accept=".txt" aria-label="Upload test file">
<input class="row" style="top:344px" id="upload2" type="file" accept="image/*" aria-label="Upload image">
<input class="row" style="top:400px" id="upload3" type="file" multiple accept="image/*" aria-label="Upload many images">
<script>
const report = (what) => fetch('/log?' + encodeURIComponent(what), {cache: 'no-store'});
onpageshow = () => report('page=1 width=' + innerWidth +
  ' dark=' + matchMedia('(prefers-color-scheme: dark)').matches + ' ua=' + navigator.userAgent);
document.addEventListener('visibilitychange', () => report('visibility=' + document.visibilityState));
document.getElementById('name').oninput = (e) => report('name=' + e.target.value);
document.getElementById('fruit').onchange = (e) => report('fruit=' + e.target.value);
document.getElementById('day').onclick = (e) => report('day=' + e.target.type);
document.getElementById('ask').onclick = () => report('confirm=' + confirm('Proceed?'));
document.getElementById('upload').onchange = (event) => {
  const file = event.target.files[0];
  if (file) file.text().then((text) => report('upload=' + text.trim()));
};
document.getElementById('upload2').onchange = (event) => {
  const file = event.target.files[0];
  if (file) report('upload2=' + file.name);
};
document.getElementById('upload3').onchange = (event) => {
  report('upload3=' + event.target.files.length);
};
</script>"""
SECOND = """<!doctype html><title>Second page</title><h1>Second</h1>
<script>onpageshow = () => fetch('/log?page%3D2', {cache: 'no-store'});
document.addEventListener('visibilitychange', () =>
  fetch('/log?visibility%3D' + document.visibilityState, {cache: 'no-store'}));</script>"""

reports = []


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        url = urllib.parse.urlparse(self.path)
        if url.path == "/log":
            reports.append(urllib.parse.unquote(url.query))
            body = b"ok"
        else:
            body = (SECOND if url.path == "/second.html" else PAGE).encode()
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args):
        pass


def reported(prefix, timeout=10):
    """The newest report starting with [prefix], waiting for one if needed."""
    return wait_for(lambda: next((r for r in reversed(reports) if r.startswith(prefix)), None), timeout)


def card(title=WINDOW):
    """The window without its shadow."""
    frame = e2e.frame_of(title)
    if frame is None:
        return None
    shadow = e2e.dp(10)
    left, top, right, bottom = frame
    return left + shadow, top + shadow, right - shadow, bottom - shadow


def title_button(index, title=WINDOW):
    """From the right: 0 close, 1 maximize, 2 minimize."""
    left, top, right, _ = card(title)
    return right - e2e.dp(4) - e2e.dp(34) // 2 - index * e2e.dp(34), top + e2e.dp(22)


def page_point(y):
    """Screen position of the page's CSS point (middle, y)."""
    left, top, right, _ = card()
    return (left + right) // 2, top + e2e.dp(44 + 36 + 42 + y)


def focused_window():
    return " ".join(re.findall(r"mCurrentFocus=Window\{\S+ \S+ ([^}]*)\}", shell("dumpsys window")))


def alive():
    return bool(shell(f"pidof {PKG}").strip())


@e2e.step("install")
def install():
    adb("install", "-r", "app.apk", timeout=240)
    shell(f"appops set {PKG} SYSTEM_ALERT_WINDOW allow", check=True)
    shell(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS")
    # The gallery and the floating chooser read media; each API gets the permission it knows.
    shell(f"pm grant {PKG} android.permission.READ_MEDIA_IMAGES")
    shell(f"pm grant {PKG} android.permission.READ_MEDIA_VIDEO")
    shell(f"pm grant {PKG} android.permission.READ_EXTERNAL_STORAGE")
    shell("settings put global hide_error_dialogs 1")
    adb("reverse", f"tcp:{PORT}", f"tcp:{PORT}")
    record("install", True, "Android API " + shell("getprop ro.build.version.sdk").strip())


@e2e.step("open a web window from the home screen")
def open_window():
    e2e.open_app()
    # Emulator launcher occasionally shows an ANR on cold boot, over the app itself.
    stuck_launcher = wait_node(text="Close app", timeout=3)
    if stuck_launcher is not None:
        tap_node(stuck_launcher)
        e2e.open_app()
    screenshot("home")
    field = e2e.scroll_until("web-address")
    if field is None:
        raise RuntimeError("no address field on the home screen")
    screenshot("home-web-section")
    tap_node(field)
    time.sleep(1)
    shell(f"input text localhost:{PORT}/test.html")
    time.sleep(1)
    screenshot("typing-address")
    go = wait_node("web-go", timeout=10)
    record("the address field stays above the keyboard", go is not None)
    if go is not None:
        tap_node(go)
    else:
        key("KEYCODE_ENTER")
    shown = wait_for(lambda: e2e.showing(WINDOW), 20)
    loaded = reported("page=1", 30)
    time.sleep(2)
    screenshot("window")
    record("a web window opens with only the overlay permission", shown, str(card()))
    record("the page loads in it", loaded, str(loaded)[:250])
    key("KEYCODE_HOME")
    time.sleep(2)
    screenshot("window-over-home")
    record("it stays over the home screen", e2e.showing(WINDOW))


def tap_document(node):
    # Android 11 DocumentsUI exposes the filename as a non-clickable label at the bottom of a
    # large grid tile. Tap its preview area instead of the label on that version.
    left, top, right, bottom = e2e.bounds_of(node)
    log("document node bounds: " + str((left, top, right, bottom)))
    if shell("getprop ro.build.version.sdk").strip() == "30":
        tap((left + right) // 2, max(0, top - e2e.dp(40)))
    else:
        tap_node(node)


@e2e.step("browser tabs and local upload")
def tabs_and_upload():
    new_tab = wait_node(desc="New tab", timeout=10)
    if new_tab is None:
        record("new tab control is available", False)
    else:
        tap_node(new_tab)
        time.sleep(2)
        first_tab = wait_node(desc="Test page", timeout=10)
        record("new tab opens and the first tab remains", first_tab is not None)
        if first_tab is not None:
            tap_node(first_tab)
            time.sleep(1)
    shell("echo FloatDeck-upload > /sdcard/Download/floatdeck-upload.txt")
    shell("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/floatdeck-upload.txt")
    tap(*page_point(312))
    time.sleep(2)
    entry = wait_node(text="floatdeck-upload.txt", timeout=4)
    if entry is None:
        downloads = wait_node(text="Downloads", timeout=3)
        if downloads is None:
            roots = wait_node(desc="Show roots", timeout=3)
            if roots is not None:
                tap_node(roots)
                downloads = wait_node(text="Downloads", timeout=5)
        if downloads is not None:
            tap_node(downloads)
            entry = wait_node(text="floatdeck-upload.txt", timeout=10)
    screenshot("file-picker")
    if entry is not None:
        tap_document(entry)
        time.sleep(2)
        confirm = wait_node(text="Open", timeout=3)
        if confirm is not None:
            tap_node(confirm)
        screenshot("file-selected")
    record("a selected document reaches the web page", bool(reported("upload=FloatDeck-upload", 20)),
           "picker item found=" + str(entry is not None))
    # A document picker that never returned would leave FloatDeck's windows hidden for every
    # later step; back out of it so the windows come back. Only press Back while the picker
    # itself has focus - lingering task entries must not send Back into the web window.
    for _ in range(3):
        focus = focused_window()
        if not any(name in focus for name in ("documentsui", "photos", "permissioncontroller")):
            break
        key("KEYCODE_BACK")
        time.sleep(1)
    # An image request opens FloatDeck's own chooser over the page, never a full-screen picker.
    image = os.path.join(e2e.OUT, "floatdeck-test.png")
    with open(image, "wb") as file:
        file.write(base64.b64decode(TINY_PNG))
    adb("push", image, "/sdcard/Download/floatdeck-test.png")
    shell("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/floatdeck-test.png")
    shell("content insert --uri content://media/external/images/media"
          " --bind _display_name:s:floatdeck-test.png --bind mime_type:s:image/png"
          " --bind relative_path:s:Download/")
    tap(*page_point(368))
    time.sleep(2)
    chooser = wait_for(lambda: e2e.showing("FloatDeck:filepick"), 8)
    screenshot("floating-chooser")
    record("image upload opens the floating chooser", bool(chooser))
    if chooser:
        tile = wait_node(desc="floatdeck-test.png", timeout=10)
        if tile is None:
            # Some images index slowly; give MediaStore another chance.
            shell("content insert --uri content://media/external/images/media"
                  " --bind _display_name:s:floatdeck-test.png --bind mime_type:s:image/png"
                  " --bind relative_path:s:Download/")
            tile = wait_node(desc="floatdeck-test.png", timeout=8)
        if tile is None:
            # A permission dialog over the chooser: grant full access and look again.
            for label in ("Allow all", "Allow"):
                option = wait_node(text=label, timeout=2)
                if option is not None:
                    tap_node(option)
                    tile = wait_node(desc="floatdeck-test.png", timeout=8)
                    break
        if tile is not None:
            tap_node(tile)
        got = reported("upload2=", 15)
        gone = wait_for(lambda: not e2e.showing("FloatDeck:filepick"), 5)
        record("the chosen image reaches the page and the window stays",
               bool(got and gone and e2e.showing(WINDOW)),
               str(got) + " chooser_closed=" + str(gone))
        if e2e.showing("FloatDeck:filepick"):
            # Never leave the chooser in front: later steps tap straight through it.
            tap(*title_button(0, "FloatDeck:filepick"))
            wait_for(lambda: not e2e.showing("FloatDeck:filepick"), 5)
    else:
        record("the chosen image reaches the page and the window stays", False, "no chooser")
    key("KEYCODE_HOME")
    time.sleep(1)


@e2e.step("multi-file upload")
def multi_upload():
    # A second image so the chooser has two tiles to tick.
    image = os.path.join(e2e.OUT, "floatdeck-test2.png")
    with open(image, "wb") as file:
        file.write(base64.b64decode(TINY_PNG))
    adb("push", image, "/sdcard/Download/floatdeck-test2.png")
    shell("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/floatdeck-test2.png")
    shell("content insert --uri content://media/external/images/media"
          " --bind _display_name:s:floatdeck-test2.png --bind mime_type:s:image/png"
          " --bind relative_path:s:Download/")
    # The last row sits below the fold of the default window: maximize so the whole page
    # fits, then tap the row by its page position (the way every other row is tapped).
    tap(*title_button(1, WINDOW))
    time.sleep(1.5)
    tap(*page_point(424))
    time.sleep(2)
    chooser = wait_for(lambda: e2e.showing("FloatDeck:filepick"), 8)
    screenshot("multi-chooser")
    record("a multi-file request opens the floating chooser", bool(chooser))
    if not chooser:
        tap(*title_button(1, WINDOW))
        time.sleep(1.5)
        return
    first = wait_node(desc="floatdeck-test.png", timeout=10)
    second = wait_node(desc="floatdeck-test2.png", timeout=10)
    if first is not None:
        tap_node(first)
    time.sleep(1)
    counted = wait_node(text="Add (1)", timeout=5)
    if second is not None:
        tap_node(second)
    time.sleep(1)
    send = wait_node(text="Add (2)", timeout=5)
    screenshot("multi-selected")
    if send is not None:
        tap_node(send)
    got = reported("upload3=", 15)
    gone = wait_for(lambda: not e2e.showing("FloatDeck:filepick"), 5)
    record("two images reach the page from the floating chooser",
           bool(got and counted is not None and gone),
           str(got) + " counted=" + str(counted is not None) + " chooser_closed=" + str(gone))
    if e2e.showing("FloatDeck:filepick"):
        tap(*title_button(0, "FloatDeck:filepick"))
        wait_for(lambda: not e2e.showing("FloatDeck:filepick"), 5)
    # Put the window back to the size the later steps start from.
    tap(*title_button(1, WINDOW))
    time.sleep(1.5)


@e2e.step("move and resize")
def move_and_resize():
    left, top, right, bottom = before = card()
    e2e.swipe(left + e2e.dp(70), top + e2e.dp(22), left + e2e.dp(40), top + e2e.dp(102), 500)
    time.sleep(1.5)
    moved = card()
    record("drag the window by its title bar", moved and moved[1] > top and moved[0] < left, f"{before} -> {moved}")
    left, top, right, bottom = moved
    e2e.swipe(right - e2e.dp(12), bottom - e2e.dp(12), right - e2e.dp(52), bottom - e2e.dp(72), 600)
    time.sleep(2)
    resized = card()
    screenshot("moved-and-resized")
    smaller = resized and resized[2] - resized[0] < right - left and resized[3] - resized[1] < bottom - top
    record("resize it from the corner", smaller, f"{moved} -> {resized}")
    left, top, right, bottom = resized
    e2e.swipe(right - e2e.dp(12), bottom - e2e.dp(12), right + e2e.dp(20), bottom + e2e.dp(60), 600)
    time.sleep(2)
    bigger = card()
    record("and bigger again", bigger and bigger[3] - bigger[1] > bottom - top, f"{resized} -> {bigger}")


@e2e.step("keyboard")
def keyboard():
    # Low on the screen, where the keyboard will need the room.
    left, top, right, bottom = card()
    e2e.swipe(left + e2e.dp(70), top + e2e.dp(22), left + e2e.dp(70), top + e2e.dp(222), 500)
    time.sleep(1.5)
    before = card()
    tap(*page_point(32))
    shown = wait_for(e2e.keyboard_shown, 8)
    if not shown:
        tap(*page_point(32))
        shown = wait_for(e2e.keyboard_shown, 8)
    time.sleep(2.5)
    screenshot("keyboard")
    record("the keyboard opens for the page", shown, focused_window())
    keyboard_top = e2e.keyboard_top()
    now = card()
    record("the window makes room for it", keyboard_top and now[3] <= keyboard_top + e2e.dp(2),
           f"keyboard={keyboard_top} {before} -> {now}")
    shell("input text hello")
    record("typing reaches the page", reported("name=hello"), str(reported("name=", 1)))
    e2e.hide_keyboard()
    time.sleep(2)
    record("and goes back afterwards", card() == before, f"{before} -> {card()}")


@e2e.step("controls that need dialogs")
def controls():
    tap(*page_point(88))
    time.sleep(2)
    screenshot("drop-down")
    option = wait_node(text="Banana", timeout=8)
    if option is not None:
        tap_node(option)
    record("a drop-down list works", reported("fruit=Banana"), f"option={option is not None} alive={alive()}")
    tap(*page_point(144))
    time.sleep(2)
    screenshot("date-field")
    record("a date field does not crash the app", alive() and reported("day=", 5), str(reported("day=", 1)))
    e2e.hide_keyboard()
    time.sleep(1.5)
    tap(*page_point(200))
    button = wait_node(text="OK", timeout=10)
    screenshot("confirm")
    if button is not None:
        tap_node(button)
    record("a page's question is asked inside the window", reported("confirm=true"), str(reported("confirm=", 1)))


@e2e.step("back and focus")
def back_and_focus():
    reports.clear()
    tap(*page_point(256))
    second = reported("page=2", 10)
    time.sleep(1.5)
    key("KEYCODE_BACK")
    first = reported("page=1", 10)
    record("Back goes back in the page", second and first, f"{reports[-3:]}")
    record("the window has the keyboard focus while in use", WINDOW in focused_window(), focused_window())
    width, height = e2e.SCREEN
    left, top, right, bottom = card()
    # Somewhere outside the window: above it or below it.
    y = top - e2e.dp(40) if top > e2e.dp(120) else min(height - e2e.dp(70), bottom + e2e.dp(40))
    tap(width // 2, y)
    time.sleep(1.5)
    record("touching outside gives the focus back", WINDOW not in focused_window(), focused_window())
    key("KEYCODE_HOME")
    time.sleep(1.5)


@e2e.step("minimize, maximize")
def minimize_maximize():
    reports.clear()
    tap(*title_button(2))
    chip = wait_for(lambda: e2e.frame_of(CHIP), 8)
    time.sleep(4)
    screenshot("minimized")
    record("minimize to a chip", chip, str(chip))
    record("the page keeps running while minimized", "visibility=hidden" not in reports, str(reports))
    tap(*e2e.center(chip))
    gone = wait_for(lambda: e2e.frame_of(CHIP) is None, 8)
    time.sleep(1.5)
    record("restore from the chip", gone and e2e.showing(WINDOW))
    before = card()
    tap(*title_button(1))
    time.sleep(1.5)
    full = card()
    screenshot("maximized")
    record("maximize", full and full[2] - full[0] >= e2e.SCREEN[0] - e2e.dp(2), f"{before} -> {full}")
    tap(*title_button(1))
    time.sleep(1.5)
    record("and back to the size it was", card() == before, f"{before} -> {card()}")


def chip_of(title):
    return title.replace("FloatDeck:", "FloatDeck:chip:")


def minimize(title):
    tap(*title_button(2, title))
    wait_for(lambda: e2e.frame_of(chip_of(title)), 8)
    time.sleep(1)


def restore(title):
    tap(*e2e.center(e2e.frame_of(chip_of(title))))
    wait_for(lambda: e2e.frame_of(chip_of(title)) is None, 8)
    time.sleep(1)


@e2e.step("YouTube in a second window")
def youtube():
    minimize(WINDOW)  # it would be in the way of the shortcut
    e2e.open_app()
    tap_node(e2e.scroll_until("web:youtube"))
    shown = wait_for(lambda: e2e.showing(YOUTUBE), 20)
    time.sleep(15)
    key("KEYCODE_HOME")
    time.sleep(3)
    screenshot("youtube")
    restore(WINDOW)
    screenshot("two-windows")
    record("YouTube opens in its own window", shown and e2e.showing(WINDOW) and e2e.showing(YOUTUBE),
           str(card(YOUTUBE)))


@e2e.step("themes")
def themes():
    for theme in ("daylight", "sakura"):
        for title in (WINDOW, YOUTUBE):  # out of the way of the theme picker, top one first
            minimize(title)
        e2e.open_app()
        tap_node(wait_node("settings", timeout=15))
        time.sleep(1.5)
        tap_node(e2e.scroll_until(f"theme:{theme}"))
        time.sleep(1.5)
        screenshot(f"settings-{theme}")
        e2e.open_app()
        screenshot(f"home-{theme}")
        key("KEYCODE_HOME")
        time.sleep(2)
        for title in (YOUTUBE, WINDOW):
            restore(title)
        screenshot(f"windows-{theme}")
    record("themes change with the windows open", alive() and e2e.showing(WINDOW) and e2e.showing(YOUTUBE))


@e2e.step("close")
def close():
    for title in (YOUTUBE, WINDOW):
        e2e.open_app()
        key("KEYCODE_HOME")
        time.sleep(1.5)
        # Raise it first: tapping its title bar brings it in front of the other.
        left, top, _, _ = card(title)
        tap(left + e2e.dp(20), top + e2e.dp(22))
        time.sleep(1)
        tap(*title_button(0, title))
        wait_for(lambda: e2e.frame_of(title) is None, 8)
    record("close removes the windows", e2e.frame_of(WINDOW) is None and e2e.frame_of(YOUTUBE) is None)



@e2e.step("floating local image")
def local_image():
    # A tiny local PNG, indexed so the gallery's grid lists it.
    filename = os.path.join(e2e.OUT, "floatdeck-test.png")
    with open(filename, "wb") as file:
        file.write(base64.b64decode(TINY_PNG))
    adb("push", filename, "/sdcard/Download/floatdeck-test.png")
    shell("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/floatdeck-test.png")
    shell("content insert --uri content://media/external/images/media"
          " --bind _display_name:s:floatdeck-test.png --bind mime_type:s:image/png"
          " --bind relative_path:s:Download/")
    e2e.open_app()
    shortcut = e2e.scroll_until("web:media")
    if shortcut is None:
        record("local media shortcut is available", False)
        return
    tap_node(shortcut)
    gallery_title = "FloatDeck:gallery"
    gallery = wait_for(lambda: e2e.showing(gallery_title), 12)
    if not gallery:
        # The photo-access prompt may still be up on an API level that ignores pm grant.
        for label in ("Allow", "Allow all"):
            allow = wait_node(text=label, timeout=4)
            if allow is not None:
                tap_node(allow)
                break
        gallery = wait_for(lambda: e2e.showing(gallery_title), 12)
    screenshot("gallery-window")
    tile = wait_node(desc="floatdeck-test.png", timeout=12)
    if tile is None:
        shell("content insert --uri content://media/external/images/media"
              " --bind _display_name:s:floatdeck-test.png --bind mime_type:s:image/png"
              " --bind relative_path:s:Download/")
        tile = wait_node(desc="floatdeck-test.png", timeout=8)
    if tile is not None:
        tap_node(tile)
    # The tap shows the picture inside the gallery window itself, never a full-screen app.
    shown = wait_for(lambda: wait_node(desc="viewing floatdeck-test.png", timeout=1) is not None, 15)
    screenshot("local-image")
    record("gallery lists the image and opens it in a floating window",
           bool(gallery and shown),
           "gallery=" + str(gallery) + " tile=" + str(tile is not None))
    if gallery:
        tap(*title_button(2, gallery_title))  # 2 from the right: close, maximize, minimize
        chip = wait_for(lambda: e2e.frame_of(chip_of(gallery_title)), 8)
        record("gallery can minimize to a chip", bool(chip))
        if chip:
            tap(*e2e.center(chip))
            wait_for(lambda: e2e.frame_of(chip_of(gallery_title)) is None, 8)
        tap(*title_button(0, gallery_title))  # close
        wait_for(lambda: e2e.frame_of(gallery_title) is None, 8)


def main():
    os.makedirs(e2e.OUT, exist_ok=True)
    server = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    adb("wait-for-device", timeout=300)
    wait_for(lambda: shell("getprop sys.boot_completed").strip() == "1", 300, 3)
    e2e.DENSITY = e2e.density()
    e2e.SCREEN = e2e.screen_size()
    log(f"screen {e2e.SCREEN} density {e2e.DENSITY}")
    adb("logcat", "-c", check=False)

    for run in (install, open_window, tabs_and_upload, multi_upload, move_and_resize, keyboard, controls,
                back_and_focus, minimize_maximize, youtube, themes, close, local_image):
        run()

    logcat = adb("logcat", "-d", check=False)
    save("logcat.txt", "\n".join(line for line in logcat.splitlines()
                                 if re.search(r"(?i)floatdeck|chromium|AndroidRuntime", line))[-60000:])
    save("reports.txt", "\n".join(reports))
    crashes = e2e.app_crashes()
    save("crashes.txt", crashes)
    record("no crashes", not crashes, crashes[:600])

    summary = "\n".join(f"{'PASS' if ok else 'FAIL'}  {name}  {detail}"[:300] for name, ok, detail in e2e.results)
    save("results.txt", summary)
    print(summary)
    return 0 if all(ok for _, ok, _ in e2e.results) else 1


if __name__ == "__main__":
    sys.exit(main())
