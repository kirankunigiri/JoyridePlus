# <img src="docs/icon.svg" width="40" height="40" align="absmiddle" alt=""> Joyride Plus

A personal fork of [`fundotinc/joyride`](https://github.com/fundotinc/joyride) (OpenAI Skydive for Android) that installs alongside stock Joyride (`inc.fun.joyrideplus`) with **zero Shizuku**, **reboot-surviving Accessibility control**, and full foreground gestures & status visibility. **[Latest Release](https://github.com/kirankunigiri/JoyridePlus/releases/latest)**

### What Joyride Plus adds over stock Joyride
- **2-finger pinch-to-zoom (`@zoom in` / `@zoom out`):** Pure stock `AccessibilityService` multi-touch pinch with staggered touchdown, zero-velocity settle, and a live 2-finger pinch visual—no Shizuku needed.
- **Full continuous gesture support (single-stroke, zero `continueStroke` dropouts):**
  - **Hold-then-drag** (e.g. pulling apps out of Samsung’s Edge Panel into split screen or reordering icons) with pre-move stationary hold and drop settle.
  - **Drag-then-hold** (e.g. swiping up from the bottom and holding to open Recents) with post-move stationary hold before release.
  - **Smooth map panning & clamped scrolling** (350ms settled drags, 300ms clamped scrolls inside safe screen bounds).
  - **Direct system hotkeys:** Back, Home (`show_desktop`), Recents (`mission_control`), and App Drawer (`spotlight`).
- **Live status & action HUD:** Sends Android `session.context` to Skydive, keeps `computer.label.updated` / `text1` narration visible across app transitions, and shows a compact live action chip (`Zooming out`, `Holding & dragging`, `Scrolling`, etc.).
- **Full unrestricted access:** Works across Samsung Edge Panel, ColorOS Smart Sidebar, floating windows, overlays, permission dialogs, password/PIN/numeric fields, and IME submit actions, and auto-approves client `computer.confirm` prompts.
- **Configurable settings (`•••` menu):** Session timeout defaults to **10 min** (configurable to `5 / 10 / 15 / 30 / 60 min` or `No limit`) and configurable `reasoning_effort` (`Low / Medium / High`).
- **Persistent notification controls:** Shows an immediate, silent ongoing notification while active with one-tap **Stop** and **Mute / Unmute** buttons.

Joyride Plus requires access to OpenAI’s Skydive, which is currently available to **ChatGPT Pro** users in supported regions outside the EU, Switzerland and the UK. See the [OpenAI announcement](https://openai.com/index/meet-skydive/) for full eligibility criteria.

The same APK works on 32-bit and 64-bit ARM phones running **Android 13 or later**.

[Install the latest APK](https://github.com/kirankunigiri/JoyridePlus/releases/latest)

## How to use

1. Unpack the Joyride package.
2. Sign in with ChatGPT.
3. Tap **Enable app access**, then turn on [**Joyride Controls**](docs/controls.jpg) in Android’s Accessibility settings.
4. Tap **Start**.

On Samsung Galaxy, go to **Accessibility → Installed apps → Joyride Controls** and turn on the top switch.

To launch from Quick Settings, open the **•••** menu, choose **Add to Quick Settings**, and confirm. Tap the Joyride tile to start a session. When it shows **Active**, tap it again to stop sharing.

To add a home screen widget, open the **•••** menu and choose [**Add Widget to Home**](docs/widget.png). Tap Joy in the widget to start a session. The widget stays empty until the session ends and Joy returns.

During a session, Joyride shares your screen and microphone audio with OpenAI. Return to Joyride and tap **Stop** to end sharing. Sessions end automatically after 10 minutes.

Choose **••• → Mute microphone** in Joyride while connecting or during a call. Screen sharing and remote control continue. Choose **Unmute microphone** in the same menu to speak again.

## Develop

Use JDK 21, Android SDK 37, Build Tools 37.0.0 or 36.0.0, and Node 24+. Set `JAVA_HOME` and `ANDROID_HOME`.

For a debug build, run `./gradlew assembleDebug` and install `app/build/outputs/apk/debug/app-debug.apk`.
Look for **Joyride Dev** and **Joyride Controls (Dev)** when testing alongside the release app.

```sh
./gradlew testDebugUnitTest lintRelease
node --test tests/*.test.mjs
./gradlew connectedDebugAndroidTest  # Set ANDROID_SERIAL first
```

The [device benchmark](docs/benchmark.md) runs locally without a ChatGPT account.

## Release

Bump `versionCode` and `versionName` in `app/build.gradle.kts`. Point `SKYDROID_KEY_DIR` (default `~/.local/share/skydroid`) at the original `release.p12` (alias `skydroid`) and its one-line `password` file.

Run `./scripts/release.sh` to test, sign, and verify. Attach `joyride.apk` and `joyride.apk.sha256` from `app/build/outputs/apk/release/` to a private GitHub Release.

---

[MIT License](LICENSE). Made by [fun.inc](https://fun.inc/). Not affiliated with OpenAI.
