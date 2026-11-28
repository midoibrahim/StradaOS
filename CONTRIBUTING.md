# Contributing

Contributions, bug reports, and feature improvements to this fork of **StradaOS** are welcome!

## Reporting Issues

Open a [GitHub Issue](../../issues/new/choose) and include:
- **StradaOS version & APK edition** (`platform`, `release`, or `prueba`/`debug`).
- **Device / Head-unit / AI Box model** and real Android version (*Settings → About*).
- Screenshots or diagnostics (*Settings → System → Export diagnostics* or *Settings → Map & weather → In-card app engine*).

## Building from Source

Requirements: **JDK 17** and the **Android SDK** (`compileSdk 35`).

```bash
# Build all three variants (Platform UID 1000, Debug, and Release)
./gradlew assemblePlatform assembleDebug assembleRelease
```

APK outputs:
- `app/build/outputs/apk/platform/StradaOS-*-platform.apk` — System-signed (`android.uid.system`) for AI Boxes and AOSP-testkey head units
- `app/build/outputs/apk/debug/StradaOS-*-prueba.apk` — Side-by-side test build
- `app/build/outputs/apk/release/StradaOS-*.apk` — Standard release build

## Code Guidelines

- **Android 4.1+ (`minSdk 16`) Compatibility:** Guard any Android API > 16 behind `if (Build.VERSION.SDK_INT >= …)` (the embedded `VirtualDisplay` panel engine requires `SDK >= 26` and gracefully falls back on older devices).
- **Java 8 (No External Dependencies):** Keep pure Android SDK Java 1.8 source compatibility without Google Play Services or heavyweight third-party libraries.
- **Localization (`I18n`):** Run `python3 .github/scripts/i18n_check.py` after updating `app/src/main/assets/i18n/en.txt` to ensure placeholder parity and zero duplicate keys.

## Project Structure

```text
app/src/main/java/com/stradaos/launcher/
  Main.java                  Home dashboard, themes, settings, and deep nav handoff
  AppPanelView.java          TextureView VirtualDisplay host for embedded Google Maps & apps
  PanelShellBridge.java      Dual-mode UID 1000 + local Wireless ADB / Root privilege bridge
  PanelPrivilegeServer.java  UID 2000 app_process daemon for <0.5 ms multi-touch injection
  LiveMapView.java           Built-in OSM & offline Mapsforge fallback map view
  NowPlaying.java            Media track reader (Bluetooth AVRCP & broadcast receivers)
  MediaWatcher.java          Android 5+ MediaSession listener
  ObdService.java            ELM327 OBD-II telemetry & diagnostics
app/src/platform/            Manifest overlay for the AOSP platform (UID 1000) build variant
app/keystore/                Public AOSP platform testkey used by assemblePlatform
```

## Publishing a Release

1. Increment `versionCode` and `versionName` in `app/build.gradle`.
2. Commit and push to `main` (or push a `vX.Y.Z` tag).
3. The **Publish Release** GitHub Actions workflow automatically builds and signs both `StradaOS-X.Y.Z-platform.apk` and `StradaOS-X.Y.Z.apk`, creates the GitHub Release, and updates `update.json`.
