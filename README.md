# 🐵 Punch-Android

Punch for the phone — Aarif's friendly assistant, now on Android.
Floating baby-monkey bubble over any app, offline Hinglish commands,
Accessibility tap/scroll/type (no root), and Gemini chat with screen vision.

Built for **Vivo Y29e (Android 16)**; works on Android 8.0+ (API 26+).

## What v0.1 does

1. **Accessibility Engine** (`PunchAccessibilityService.kt`)
   Reads the live screen (buttons/text + coordinates) and, only on your
   command, taps, scrolls, types into the focused field, presses
   Back/Home/Recents/Notifications, takes a screenshot, locks the screen,
   and opens any installed app by name. No root.
2. **Floating Punch Bubble** (`BubbleService.kt`)
   A small baby-monkey button over any app. Tap it → inline chat + voice
   panel opens right there. Drag it anywhere.
3. **Offline Hinglish commands** (`Commands.kt`) — no internet, instant:
   - `whatsapp kholo`, `youtube kholo`, `open chrome`, any app name + `kholo`
   - `back`, `home`, `recents`, `notifications`
   - `niche scroll karo`, `upar scroll karo`
   - `volume badhao`, `volume kam karo`, `mute`, `unmute`
   - `screenshot lo`, `phone lock karo`
   - `type hello` / `likho hello`, `tap Send`
4. **Gemini Chat + Screen Vision** (`GeminiClient.kt`, `ChatEngine.kt`)
   Everything else goes to Gemini with your own saved API key
   (fast models first: `gemini-4-hydrogen` → flash fallbacks; on
   404/429/503 it silently tries the next model). Ask
   *"screen par kya hai?"* and Punch includes the live screen contents.
   The key is stored encrypted with the Android Keystore — never in
   plain text, never uploaded anywhere except Google's Gemini API.
5. **GitHub Auto-Build** (`.github/workflows/build-apk.yml`)
   Every push to `main` builds the APK and uploads it as a workflow
   artifact. A `v*` tag (or manual run with a tag) also publishes a
   GitHub Release with the APK attached.
6. **Phone Auto-Update** (`UpdateChecker.kt`, v0.2.0+)
   On launch Punch quietly checks the latest Release's `version.json`.
   If a newer version exists it downloads the APK in the background and
   asks *"Punch aa gaya — Install karo?"*. Android still confirms every
   install (allow "Install unknown apps" for Punch once). No AndroidX —
   the APK is served to the installer by Punch's own tiny provider.
   Manual check: **Update check karo** button on the home screen.

## Install on Vivo Y29e (Android 16)

1. Open this repo's **Releases** page on the phone and download
   `Punch-Android-debug.apk`.
   (Or: **Actions → Build APK → latest run → Artifacts → Punch-Android-APK**.)
2. Tap the downloaded APK. If Vivo asks, allow
   **Install unknown apps** for your browser/file manager, then **Install**.
   Play Protect may warn because this is a debug-signed personal build —
   tap **More details → Install anyway** if you trust this repo.
3. Open **Punch** and do the 3 setup steps shown on screen:
   1. **Accessibility on karo** → Settings → Accessibility →
      Installed apps → **Punch Assistant** → On → Allow.
   2. **Floating bubble permission** → allow "Display over other apps".
   3. **Mic permission** → Allow (for voice commands).
4. Paste your **Gemini API key** in Punch and tap **API key save karo**.
   (Offline commands work without a key; chat needs it.)
5. Tap **Bubble chalu karo**. The 🐵 bubble now floats over every app.
6. **Vivo battery tip (important):** Settings → Battery →
   Background power consumption → **Punch** → allow background running.
   Also Settings → Apps → Punch → Battery → **Unrestricted**, and allow
   **Autostart** if shown. Otherwise FuntouchOS may kill the bubble.

## Test it

- In Punch chat or the bubble: `hello` → instant reply.
- `whatsapp kholo` → WhatsApp opens. `back` → goes back. `home` → home screen.
- Open any app, tap the bubble, say **🎤 Bolo** → *"niche scroll karo"*.
- Ask *"screen par kya kya hai?"* → Punch answers from the live screen.

## Build locally

Needs JDK 17 + Android SDK (compileSdk 35) + Gradle 8.9:

```bash
gradle assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

No AndroidX dependencies — plain Android SDK + Kotlin only, so the
project stays small and builds fast.

## Privacy

- Screen reading happens only when you give a command.
- Offline commands never touch the internet.
- Chat goes only to Google's Gemini API with your own key.
- No analytics, no ads, no accounts.

## License

MIT — see [LICENSE](LICENSE). Punch desktop:
[JojoBlock/Punch](https://github.com/JojoBlock/Punch).

Attribution: the live status pill, hybrid text-first/screenshot-fallback
observation, and risk-confirm patterns in v0.2.2 are adapted from ideas in
[DanielOu1208/stardive](https://github.com/DanielOu1208/stardive),
licensed under the Apache License 2.0. Punch's own code remains MIT;
no Stardive code is copied verbatim.


## v0.2.1 install fix
Non-debuggable release APK; REQUEST_INSTALL_PACKAGES removed (Vivo security refused v0.2.0 debug APK). If still blocked: Play Protect > scan, or Settings > Security > Install unknown apps for browser, and Vivo iManager allow. Stable release keystore secret still needed for seamless updates (CI debug key changes each run, so uninstall old before installing a differently-signed build).


## v0.2.2 Stardive patterns
- **Status pill** (`StatusPillOverlay.kt`): Dynamic-Island-style top capsule
  showing live steps ("Opening Instagram…", "Tapping Send…", "Soch raha hu…").
  Needs "Display over other apps" (same permission as the bubble).
- **Hybrid needsVision**: screen questions send visible labels first; a
  compressed screenshot is attached only when fewer than 3 UI elements are
  readable — saves slow mobile/Wi-Fi data.
- **Risk confirm**: tapping Send/Delete/Pay/OTP/password-type buttons pauses
  on the pill with Confirm/Cancel. Without overlay permission Punch refuses
  the risky tap instead of running it silently.
