# Changelog

Full release downloads and notes are available on the [**Releases**](../../releases) page.

## 2.42.2
- **Fixed Embedded Map Black Screen on Panel Resize:** Synchronized `VirtualDisplay` resizing with `TextureView`'s post-layout dimensions, updated `SurfaceTexture.setDefaultBufferSize(...)`, cycled/re-attached the `Surface` after resizing, and added a non-destructive frame-stall recovery check (`clearTask = false`) so expanding or collapsing the side columns with the draggable handle never leaves Google Maps stuck on a black screen.

## 2.40.0 — Embedded Google Maps Edition (Fork Release)
- **Live Embedded Google Maps Out of the Box:** Runs real, interactive Google Maps (and any installed Android app) at 60 fps directly inside the home-screen map card via a `TextureView`-backed `VirtualDisplay` engine.
- **Dual-Mode Privilege Support:** Added the `StradaOS-platform.apk` (`UID 1000` AOSP testkey) variant for zero-setup operation on CarPlay AI Boxes and testkey head units, alongside a built-in Wireless ADB (`127.0.0.1:5555`), Root (`su`), and Shizuku `UID 2000` daemon bridge for standard Android 8.0+ devices.
- **Cross-Android Touch Routing & Auto-Recovery:** Added `VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH`, `IInputForwarder` touch routing (Android 8–11), `InputManager` display injection (Android 12–15), and automatic app relaunch recovery.
- **Deep `google.navigation:` Handoff:** Prioritized Google Maps for external routing intents, map long-press pins, and *Home* / *Work* shortcuts.
- **Upstream Sync (`v2.40.0`):** Includes all upstream StradaOS `2.40.0` features, including *Premium Cards* and *Sport Cockpit* themes.
