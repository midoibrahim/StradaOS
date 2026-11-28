<div align="center">
<img src="fastlane/metadata/android/en-US/images/featureGraphic.png" alt="StradaOS">
<h1>StradaOS — Embedded Maps Edition</h1>
<b>Open-source Android car head-unit &amp; AI Box launcher with live embedded Google Maps</b>
<br><br>
<a href="https://github.com/midoibrahim/StradaOS/releases"><img src="https://img.shields.io/badge/Download-Releases-FE3211?logo=github&logoColor=white" alt="Releases"></a>
<img src="https://img.shields.io/badge/Android-4.1%2B%20(Panel%208.0%2B)-3DDC84?logo=android&logoColor=white" alt="Android 4.1+">
<a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-blue" alt="GPL-3.0 License"></a>
</div>

---

## Overview

**StradaOS** is a lightweight, ad-free, open-source home-screen launcher built for Android car head units, CarPlay AI Boxes, and in-dash tablets. It installs like a regular Android app without flashing or modifying your system partition, providing a clean, distraction-reduced cockpit interface for driving.

> **Upstream Fork Notice:** This repository is forked from [lordnordic-debug/StradaOS](https://github.com/lordnordic-debug/StradaOS) to build, upgrade, and maintain new capabilities—starting with a native **Live Embedded Google Maps & Multi-App Panel Engine** inside the home dashboard card.

<p align="center">
<img src="docs/embedded-google-maps.png" width="90%" alt="Live Google Maps embedded inside the StradaOS home card">
</p>

---

## What's New & Upgraded in This Fork

- **Live Embedded Google Maps Out of the Box:** Replaces the static/tile map card by default with the real, interactive **Google Maps** app running live at 60 fps inside the home-screen card—complete with pinch-to-zoom, panning, voice search, live traffic, and turn-by-turn navigation.
- **Multi-App Card Hosting:** Host **any installed Android app** inside the center card (Google Maps, Waze, OsmAnd, Spotify, YouTube, VLC, etc.) and switch between them on the fly.
- **Dual-Mode `VirtualDisplay` Privilege Engine:**
  - **Platform Edition (`StradaOS-platform.apk`, `UID 1000`):** Signed with the AOSP `platform` testkey (`android.uid.system`) for **zero-setup** operation on CarPlay AI Boxes (Carlinkit, Ottocast, Suding) and AOSP-testkey Android head units.
  - **Standard Edition + ADB / Root / Shizuku Bridge (`UID 2000`):** Includes a pure-Java local Wireless/TCP ADB client (`127.0.0.1:5555`), Root (`su`) activator, and Shizuku / PC ADB daemon (`PanelPrivilegeServer`) that streams multi-touch events in `< 0.5 ms` on non-testkey Android 8.0+ devices.
- **Cross-Android Touch Routing & Auto-Recovery:** Combines `VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH`, Android 8–11 `IInputForwarder` routing, and Android 12–15 `InputManager` display injection with automatic background app relaunch recovery.
- **Seamless `TextureView` Theme Composition:** Renders inside a rounded-corner `TextureView` (no `SurfaceView` Z-order hole-punching) so floating media/weather cards, sliding drawers (*Premium Cards* dynamic viewport resize), and the *Map & Video* carousel work smoothly on top of Google Maps.
- **Compact In-Card Control Pill & DPI Scaling:** Provides quick top-right card controls for in-app **Back (`◁`)**, **Switch App (`∷`)**, and **Fullscreen (`⛶`)**, plus configurable card DPI scaling (*Compact 75%* default so Google Maps bars stay sleek inside dashboard cards).
- **Deep `google.navigation:` Handoff:** Prioritizes Google Maps across external navigation intents and forwards exact coordinates from map long-press pins (*Navigate here*), *Home* / *Work* dock shortcuts, and active route handoffs.

---

## Core Launcher Features

- **Dashboard Themes (Dark, Light & Auto Day/Night):** *Classic* (10 accent colors), *Aurora*, *Cobalto*, *Faro*, *Carbono*, *Premium Cards* (sliding media player that dynamically expands the map), and *Sport Cockpit*.
- **Media & Projection:** Bluetooth and Android Auto track metadata, cover art, timeline scrubbing, and one-tap **Android Auto** / **CarPlay** / [Open Headunit](https://github.com/andreknieriem/headunit-revived) launchers.
- **Built-in Map & Video Fallback:** Online OpenStreetMap & offline `.map` (Mapsforge) fallback map for unprivileged or Android 4.1–7.1 units, plus an optional swipeable in-card local video player with motion safety cover.
- **OBD-II Vehicle Telemetry (Optional):** Supports Bluetooth, Wi-Fi, and USB ELM327 adapters for real-time speed, RPM, coolant temperature, battery voltage, live charts, and offline DTC fault-code lookup.
- **Customizable Cockpit:** Left-hand or right-hand driver layouts, bottom/compact/side app dock, GPS/OBD speedometer, live weather, and oil/maintenance reminders.

---

## Download & Installation

Grab the latest pre-built APK from [**Releases**](https://github.com/midoibrahim/StradaOS/releases):

| APK Variant | Target Hardware | Setup Required |
| :--- | :--- | :--- |
| **`StradaOS-platform.apk`** | CarPlay AI Boxes & Chinese Android head units with AOSP testkey ROMs | **None** — works out of the box (`UID 1000`), launches Google Maps automatically |
| **`StradaOS-prueba.apk`** | Standard Android 8.0+ head units, tablets, and phones | Activate once per boot in **Settings → Map & weather → In-card app engine** via Wireless ADB (`5555`), Root, or Shizuku/ADB |

1. Ensure **Google Maps** (`com.google.android.apps.maps`) or your preferred app is installed on the device.
2. Install the matching APK above (uninstall any previous StradaOS build signed with a different key first).
3. Press **Home** and select **StradaOS → Always**.
4. To switch the hosted app or adjust its UI scale, tap the **`∷`** icon on the card's top-right pill or open **Settings (⚙️) → Map & weather**.

---

## Building from Source

Requires JDK 17 and Android SDK (`compileSdk 35`):

```bash
./gradlew assemblePlatform assembleDebug assembleRelease
```

Outputs are generated under `app/build/outputs/apk/{platform,debug,release}/`.

---

## Privacy & License

- **Privacy:** Zero accounts, ads, or analytics. Location and vehicle data stay on your device (see [PRIVACY.md](PRIVACY.md)).
- **License:** Released under the [GNU General Public License v3.0](LICENSE). Based on [StradaOS](https://github.com/lordnordic-debug/StradaOS).
