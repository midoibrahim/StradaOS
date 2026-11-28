# Privacy Policy

**StradaOS** has **no user accounts, no ads, no trackers, and no analytics**, and never transmits your personal data to proprietary servers.

## Data Usage Overview

| Data | Purpose | Leaves the Device? |
| :--- | :--- | :--- |
| **Location (GPS)** | Speedometer, live map, weather, and optional mileage-based oil reminder | Hosted navigation apps (such as Google Maps or Waze) follow their own privacy policies when running in the card. For built-in weather/fallback map tiles, approximate coordinates are sent to [Open-Meteo](https://open-meteo.com), [BigDataCloud](https://www.bigdatacloud.com), or OpenStreetMap tile servers. |
| **Now Playing Media** | Display track title, artist, and cover art | Stays local unless *Settings → Music → Fetch cover art online* is enabled (queries MusicBrainz / iTunes / Deezer by title & artist). |
| **Vehicle Photo & Installed Apps** | Home-screen vehicle card, app shortcuts, and embedded app panel | Never leaves the device. |
| **OBD-II Engine Data & DTCs** | Live vehicle panel and voice alerts | Stays local unless you explicitly configure your own AI API key in *Vehicle → AI* to explain fault codes. |

## Permissions

- **Location:** Used for GPS speed, weather, and map positioning.
- **Notification Access / Accessibility (Optional):** Reads media playback metadata and Open Headunit cover art notifications locally.
- **Storage (Optional):** Used for offline `.map` files, local video playback, and settings backups.
- **Virtual Display & Input Injection (`Platform` edition / ADB bridge):** Used strictly on-device to render the user-selected app inside the home card and forward touch gestures to that virtual display.
