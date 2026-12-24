# FloatDeck

**Floating windows over whatever you're doing.** FloatDeck puts websites and your apps in windows on
top of the screen, from a bubble that is always within reach.

[**Download the latest APK**](https://github.com/HaruZaki-Natari/FloatingWindowApp/releases/latest)
· Android 10 or newer · [ภาษาไทย](#ภาษาไทย)

## Features

- **Web windows:** YouTube, FloatDeck Browser, Facebook, Translate or any address in a window you drag anywhere
  and resize from the corner, over any app. They need no setup beyond *Display over other apps*.
- **FloatDeck Browser:** up to four tabs per floating web window, saved pages, find in page, text sizing, sharing, five search providers and optional blocking for a small bundled list of advertising domains. Uses Android System WebView.
- **Local media:** choose an image or video using Android’s document picker and view it in a floating window.
- Manage FloatDeck-owned windows from the bubble: restore individual windows, minimize or restore all, and close all with confirmation. Shizuku app windows can remember their positions on this device.
- **App windows:** your installed apps in floating windows, with one of the engines below.
- A floating bubble with a quick launch panel: web shortcuts, search, pinned apps. Choose a classic, cat or bunny bubble, and optionally use a long press for the Translate website.
- An optional separate floating cat or bunny companion with adjustable size and horizontal walking. Tap it for quick launch, or drag it around. Reduce motion or turn walking off to keep it still.
- Thirteen themes, including Galaxy, Moonlight, Aurora, Starfall, Eclipse and Cloud, with an optional celestial background.
- Reduce motion and choose whether web windows remember their size and position.
- A Quick Settings tile, and an option to bring the bubble back after a reboot.

## Set up

1. Install the APK, open FloatDeck and allow **Display over other apps**. Web windows work now:
   tap a shortcut or type an address.
2. To float installed apps, set up one window engine:

   | Engine | What you get | What you need |
   | --- | --- | --- |
   | **Shizuku** | FloatDeck's own windows: drag, resize, back, minimize, full screen, close. A running app moves in without restarting. | The free [Shizuku](https://shizuku.rikka.app/) app, started with Wireless debugging (Android 11+) or `adb` from a computer. Without root, start it again after each reboot. |
   | **Android bubbles** | Apps open in Android's own floating bubbles. Android decides their size and place. | Android 11+. Allow notifications, and under *Bubbles* choose *All conversations can bubble*. |
   | **System pop-up view** | Your phone's native freeform windows | Nothing on phones that already support freeform. Otherwise enable *Freeform windows* in Developer options and reboot. |

3. Turn on the floating bubble.

## Limitations

- Screen translation is a one-shot capture that requires Android's screen-capture consent every time. It uses on-device Latin text recognition and English-to-Thai translation. You can select a word or a line, but it is not continuous live subtitle translation. A language model must be downloaded from Google before first use; the captured image and recognized text are processed locally and not uploaded for translation. Protected screens can appear black. The separate Translate website shortcut opens a third-party site.
- The companion is a decorative launcher, not a conversational AI. It walks horizontally and does not climb other apps or windows.

- The optional ad blocker uses a small bundled host list, not a complete filter engine. It may miss ads or block useful content. It does not apply to other apps. Turn it off and reload if a site breaks.

- Minimized FloatDeck windows remain open while its foreground service is running. Android and other apps control background execution and may pause or stop content; windows are not restored after a force stop or process death.
- **Web windows show websites, not installed apps.** Google may refuse to sign you in inside them.
  File uploads use Android’s document picker. Camera capture, microphone and location are not available there. Some websites or document providers may not support the picker.
- **Android bubbles** can't be moved or resized by FloatDeck, and some apps open full screen instead.
- **Settings pages and permission prompts can't float** in FloatDeck's windows, because Android hides
  overlays there. With Shizuku they open full screen and the app returns to its window afterwards.
- Screens that block screen capture (many banking and video apps) may show black in an app window.
- With Shizuku on Android 10–12, some apps can't open further screens inside a window.
- Phone makers change windowing behaviour, so results on your phone may differ from the emulators
  the tests run on.

## Privacy

The internet permission is there for web windows only; FloatDeck itself sends nothing anywhere. The
pages you open behave as in a browser, and their cookies stay in the app. Files chosen for upload are sent to the website by that website; choose them only for sites you trust. Saved pages and up to 100 recent URLs are stored locally and excluded from backup. History recording can be disabled in Settings; turning it off does not delete existing entries. Clearing history does not clear cookies, website data or saved pages. Searches are sent to the selected search provider. With the Shizuku engine it
runs a small helper with ADB (shell) rights, which creates each window's virtual display, starts
apps on it, forwards your touches, reads window and task state, and moves or closes tasks. The code
is in [`shell/`](app/src/main/java/com/haruzakinatari/floatdeck/shell).

## Backup and restore

Settings are eligible for Android Auto Backup when device backup is enabled; availability and restore
are controlled by Android and the device's backup provider, and are not guaranteed. Before uninstalling,
use **Settings → Backup and restore → Export backup** and save the JSON file somewhere outside the app,
such as a cloud drive. After reinstalling, use **Restore backup** and select that file. Restore replaces
settings and saved browser pages. The file is **not encrypted** and can contain private URLs; keep it
private. Browser history, cookies, sign-ins, open windows, overlay permissions and Shizuku authorization
are not included. These need to be set up or signed in again. Live bubble state and screen-specific
window positions are intentionally not restored. Keep the file until you have checked the restore.

## Build

With JDK 21 and the Android SDK:

```sh
./gradlew testDebugUnitTest lintRelease assembleRelease
```

GitHub Actions builds every push and runs emulator tests of the
[web windows](.github/e2e/web_test.py), the [bubbles engine](.github/e2e/bubble_test.py) and the
[Shizuku and system engines](.github/e2e/smoke_test.py). A push whose last commit message contains
`[release]`, or a `v*` tag, publishes a release.

### Signing

`keystore/floatdeck-community.p12` and its password are public, so that anyone can build an update
that installs over the released app. It also means anyone can sign an APK that would replace yours:
**only install FloatDeck from this repository's releases.** To sign with a private key, set
`SIGNING_KEYSTORE_FILE`, `SIGNING_KEYSTORE_PASSWORD` and `SIGNING_KEY_ALIAS`.

## ภาษาไทย

FloatDeck เปิดเว็บและแอปในหน้าต่างลอยทับหน้าจอ เรียกใช้จากปุ่มลอย (bubble) ได้ตลอด

**ติดตั้ง**

1. ดาวน์โหลด APK จาก [หน้า Releases](https://github.com/HaruZaki-Natari/FloatingWindowApp/releases/latest)
   เปิดแอป แล้วอนุญาต **แสดงทับแอปอื่น (Display over other apps)**
2. **หน้าต่างเว็บใช้ได้ทันที:** กด YouTube, Browser, Facebook, แปลภาษา หรือพิมพ์ที่อยู่เว็บ แล้วลากไปไว้ตรงไหนก็ได้
   และดึงมุมล่างขวาเพื่อย่อขยาย
3. ถ้าจะให้ **แอปที่ติดตั้งในเครื่อง** ลอย ให้เลือกตัวจัดการหน้าต่างหนึ่งแบบ:
   - **Shizuku:** หน้าต่างของ FloatDeck เอง ลากและย่อขยายได้ ติดตั้งแอป [Shizuku](https://shizuku.rikka.app/) แล้วเริ่มด้วย
     Wireless debugging (Android 11 ขึ้นไป) หรือ `adb` จากคอมพิวเตอร์ ถ้าเครื่องไม่ได้ root ต้องเริ่มใหม่หลังรีบูต
   - **Android bubbles:** ใช้บับเบิลของ Android (Android 11 ขึ้นไป) ไม่ต้องลงแอปเสริม แต่ Android เป็นคนกำหนดขนาดและตำแหน่ง
   - **System pop-up view:** หน้าต่าง freeform ของเครื่อง บางรุ่นต้องเปิด *Freeform windows* ใน Developer options แล้วรีบูต

**เพื่อนลอย:** เปิดรูปแมวหรือกระต่ายแยกจาก bubble ได้ใน Settings แตะเพื่อเปิดแผงทางลัดหรือลากย้ายได้ ตัวละครยังไม่ใช่ AI แบบสนทนา และยังปีนหน้าต่างไม่ได้ สามารถเลือกแปลคำหรือบรรทัดภาษาอังกฤษเป็นไทยจากภาพหน้าจอทีละครั้งผ่านเมนูทางลัด โดย Android จะขอสิทธิ์จับภาพทุกครั้ง และอาจต้องดาวน์โหลดโมเดลครั้งแรก

**ธีม:** มี 13 แบบ รวม Galaxy, Moonlight, Aurora, Starfall, Eclipse และ Cloud พร้อมตัวเลือกพื้นหลังดวงดาว ลดภาพเคลื่อนไหว และจำขนาดหน้าต่างเว็บ

หน้าต่างที่ย่อไว้ยังเปิดอยู่ระหว่างที่ foreground service ทำงาน แต่ Android หรือแอปอื่นอาจพักหรือหยุดการทำงานเบื้องหลัง และหน้าต่างจะไม่กลับมาเองหลังบังคับหยุดหรือโปรเซสถูกปิด

**ข้อจำกัด**

- หน้าต่างเว็บเปิดได้เฉพาะเว็บไซต์ ไม่ใช่แอปในเครื่อง, Google อาจไม่ยอมให้ล็อกอินในหน้าต่างนี้, เลือกไฟล์อัปโหลดผ่านตัวเลือกเอกสารของ Android ได้ แต่กล้อง ไมค์ และตำแหน่งยังใช้ไม่ได้
- บับเบิลของ Android ลากหรือย่อขยายจาก FloatDeck ไม่ได้ และบางแอปจะเปิดเต็มจอ
- หน้า Settings และหน้าต่างขอสิทธิ์ลอยในหน้าต่างของ FloatDeck ไม่ได้ เพราะ Android ซ่อนหน้าต่างซ้อนในหน้าเหล่านั้น
- แอปธนาคารและแอปวิดีโอบางตัวอาจขึ้นจอดำในหน้าต่างแอป
- มือถือแต่ละยี่ห้อจัดการหน้าต่างไม่เหมือนกัน ผลบนเครื่องจริงอาจต่างจากตอนทดสอบบน emulator
- กุญแจที่ใช้เซ็นแอปเปิดเผยอยู่ใน repo ให้ติดตั้ง FloatDeck จากหน้า Releases ของ repo นี้เท่านั้น

**สำรองและกู้คืน:** ก่อนลบแอป ไปที่ Settings → Backup and restore → Export backup แล้วเก็บไฟล์ไว้นอกแอป เช่น บนคลาวด์ หลังติดตั้งใหม่เลือก Restore backup ไฟล์มีการตั้งค่าและเว็บที่บันทึก แต่ไม่มีประวัติ คุกกี้ การเข้าสู่ระบบ สิทธิ์ หรือหน้าต่างที่เปิดอยู่ ไฟล์ไม่ได้เข้ารหัสจึงควรเก็บเป็นส่วนตัว Android อาจสำรองการตั้งค่าให้อัตโนมัติเมื่อเปิดการสำรองข้อมูล แต่ไม่รับประกันการกู้คืน
