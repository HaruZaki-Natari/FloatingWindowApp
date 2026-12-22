# FloatDeck

**Every app, floating.** FloatDeck opens your apps in floating windows from a bubble that stays on
top of the screen.

[**Download the latest APK**](https://github.com/HaruZaki-Natari/FloatingWindowApp/releases/latest)
· Android 10 or newer · [ภาษาไทย](#ภาษาไทย)

## Features

- A floating bubble with a quick launch panel: search, pinned apps, one tap to float an app.
- Up to four windows. Drag them by the title bar, resize them from the corner, use back, minimize
  to a chip, go full screen or close.
- An app that is already running moves into its window without restarting, and full screen moves it
  back out the same way.
- Windows move out of the way of the on-screen keyboard, stay on screen when you turn the phone,
  and close when their app does.
- A Quick Settings tile, and an option to bring the bubble back after a reboot.

## Set up

1. Install the APK, open FloatDeck and allow **Display over other apps**.
2. Set up one window engine:

   | Engine | What you get | What you need |
   | --- | --- | --- |
   | **Shizuku** (recommended) | FloatDeck's own windows, as listed above | The free [Shizuku](https://shizuku.rikka.app/) app, started with Wireless debugging (Android 11+) or `adb` from a computer. Without root, start it again after each reboot. |
   | **System pop-up view** | Your phone's native freeform windows | Nothing on phones that already support freeform. Otherwise enable *Freeform windows* in Developer options and reboot. |

3. Turn on the floating bubble.

## Limitations

- **Settings pages and permission prompts can't float.** Android hides all overlays while they are
  on screen, so FloatDeck opens them full screen and the app returns to its window afterwards. A
  few apps treat a prompt that changed screens as declined; if one does, open it normally once and
  allow the permission there.
- Screens that block screen capture (many banking and video apps) may show black in a window.
- With Shizuku on Android 10–12, some apps can't open further screens inside a window.
- The automated tests run on an Android 14 emulator only. Phone makers change windowing behaviour,
  so results on your phone may differ.

## Privacy

FloatDeck has no internet permission. With the Shizuku engine it runs a small helper with ADB
(shell) rights, which creates each window's virtual display, starts apps on it, forwards your
touches, reads window and task state, and moves or closes tasks. The code is in
[`shell/`](app/src/main/java/com/haruzakinatari/floatdeck/shell).

## Build

With JDK 21 and the Android SDK:

```sh
./gradlew testDebugUnitTest lintRelease assembleRelease
```

GitHub Actions builds every push and runs [an emulator test](.github/e2e/smoke_test.py). A push
whose last commit message contains `[release]`, or a `v*` tag, publishes a release.

### Signing

`keystore/floatdeck-community.p12` and its password are public, so that anyone can build an update
that installs over the released app. It also means anyone can sign an APK that would replace yours:
**only install FloatDeck from this repository's releases.** To sign with a private key, set
`SIGNING_KEYSTORE_FILE`, `SIGNING_KEYSTORE_PASSWORD` and `SIGNING_KEY_ALIAS`.

## ภาษาไทย

FloatDeck เปิดแอปในหน้าต่างลอย โดยกดจากปุ่มลอย (bubble) ที่อยู่บนหน้าจอตลอด

**ติดตั้ง**

1. ดาวน์โหลด APK จาก [หน้า Releases](https://github.com/HaruZaki-Natari/FloatingWindowApp/releases/latest)
   แล้วอนุญาต **แสดงทับแอปอื่น (Display over other apps)**
2. เลือกตัวจัดการหน้าต่างหนึ่งแบบ:
   - **Shizuku** (แนะนำ): ติดตั้งแอป [Shizuku](https://shizuku.rikka.app/) แล้วเริ่มด้วย Wireless debugging
     (Android 11 ขึ้นไป) หรือใช้ `adb` จากคอมพิวเตอร์ ถ้าเครื่องไม่ได้ root ต้องเริ่มใหม่หลังรีบูตทุกครั้ง
   - **System pop-up view**: ใช้หน้าต่าง freeform ของเครื่อง บางรุ่นต้องเปิด *Freeform windows*
     ใน Developer options แล้วรีบูต
3. เปิดปุ่มลอย

**ข้อจำกัด**

- หน้า Settings และหน้าต่างขอสิทธิ์ (permission) ลอยไม่ได้ เพราะ Android ซ่อนหน้าต่างซ้อนทุกชนิดในหน้าเหล่านั้น
  FloatDeck จึงเปิดเต็มจอแทน
- หน้าที่ห้ามจับภาพหน้าจอ (แอปธนาคารและแอปวิดีโอหลายตัว) อาจขึ้นจอดำในหน้าต่างลอย
- ทดสอบอัตโนมัติบน Android 14 emulator เท่านั้น ผลบนมือถือจริงแต่ละรุ่นอาจต่างกัน
- ไฟล์ keystore ใน repo เป็นแบบเปิดเผย ให้ติดตั้ง FloatDeck จากหน้า Releases ของ repo นี้เท่านั้น
