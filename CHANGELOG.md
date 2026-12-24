# Changelog

## 0.1.27-plus.6

- Added `POST_NOTIFICATIONS` permission and an immediate, persistent session notification with one-tap **Stop** and **Mute / Unmute** buttons (no extra on-screen clutter).

## 0.1.27-plus.5

- Forked as **Joyride Plus** (`inc.fun.joyrideplus`) so it installs alongside stock Joyride with zero Shizuku required.
- Added 2-finger pinch-to-zoom (`@zoom in` / `@zoom out` `[x,y]` `[small|medium|large]`) via atomic stock `AccessibilityService` gestures with a live 2-finger visual overlay.
- Added Android `session.context` prompt, resilient top narration banner across app transitions, and a compact live action HUD chip.
- Replaced fragile `continueStroke` drags with single-stroke atomic gestures supporting fast settled drags, pre-move long-press drags (e.g. Samsung Edge Panel → split screen), post-move hold drags (e.g. bottom swipe-and-hold → Recents), and clamped 300ms scrolls.
- Added direct `show_desktop` (Home) and `mission_control` (Recents) hotkeys and auto-approved client `computer.confirm` prompts.
- Removed window, sidebar, overlay, password/numeric field, and IME submit blockers for full device access.
- Added configurable **Session timeout** (defaults to `10 min`; options `5 / 10 / 15 / 30 / 60 min / No limit`) and **Reasoning effort** (`Low / Medium / High`) in the **•••** menu.

## 0.1.27

- Install the same APK on 32-bit and 64-bit ARM phones running Android 13 or later.
- Pens and captions now use Skydive’s desktop color palette. Orange and pink no longer appear blue.

## 0.1.26

- Choose **••• → Mute microphone** while connecting or during a session. Screen sharing and control continue while muted.
- Show “Skydive usage limit reached” when the service reports a usage limit.
- Fix a disconnect that could happen when the video encoder delivered two frames in the same millisecond.

## 0.1.25

- Switch ChatGPT accounts or workspaces from the **•••** menu. Joyride now sends
  the selected workspace ID when starting a Skydive session, if available.

- Show an English Galaxy walkthrough only in the existing help video area after returning
  from Accessibility with the service off. Keep Joy and the app icons on the introduction
  and retry screens. Allow a direct return to Accessibility if no restriction warning appeared.
- Label debug builds **Joyride Dev** and their accessibility service **Joyride Controls (Dev)**.
- Match the Galaxy menu icons, adjacent rows and spacing to Android 13–17 examples.
  Scroll to Installed apps and center the animated highlight on each target.
