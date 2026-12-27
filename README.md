<p align="center">
  <img src="branding/cindercast-banner-1280x720.png" alt="Cindercast banner" width="720" />
</p>

<h1 align="center">Cindercast</h1>

<p align="center">
  A clean, D-pad-first Stalker / Ministra IPTV client built for Fire TV and Android TV.
</p>

<p align="center">
  <a href="https://github.com/ravindren-sm/Cindercast/actions/workflows/ci.yml">
    <img src="https://github.com/ravindren-sm/Cindercast/actions/workflows/ci.yml/badge.svg" alt="CI" />
  </a>
  <a href="https://github.com/ravindren-sm/Cindercast/releases/latest">
    <img src="https://img.shields.io/github/v/release/ravindren-sm/Cindercast?color=orange" alt="Latest release" />
  </a>
  <img src="https://img.shields.io/badge/platform-Fire%20TV%20%7C%20Android%20TV-blue" alt="Platform: Fire TV | Android TV" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/license-MIT-green" alt="License: MIT" />
  </a>
</p>

---

## Screenshots

| Home | Live TV |
| :---: | :---: |
| ![Home](docs/screenshots/home.png) | ![Live TV](docs/screenshots/live-tv.png) |

| Movie Detail | Search & Filters |
| :---: | :---: |
| ![Movie Detail](docs/screenshots/movie-detail.png) | ![Search & Filters](docs/screenshots/search.png) |

| Settings |
| :---: |
| ![Settings](docs/screenshots/settings.png) |

---

## Features

- **Live TV**: Channel list with categories, favorites, instant zapping, and quick switching inside the player.
- **TV Guide (EPG)**: Current and upcoming program schedules with live progress bars.
- **Sports**: Dedicated hub for live and upcoming sports streams.
- **Movies & Shows**: On-demand catalogs with poster grids, episode pickers, and detail views.
- **Search & Filters**: Unified search across Live TV, Movies, and Shows with source grouping, EPG matching, and category/quality filters.
- **Profiles & PIN Lock**: Multi-profile support with optional PIN protection for adult or restricted categories.
- **Auto-Update Notifications**: Checks GitHub Releases for new versions and shows a notice; Settings downloads the update and opens the installer.
- **10-Foot TV UX**: Designed from the ground up for Fire TV / Android TV D-pad navigation with clear focus rings and smooth transitions.

---

## Install on Fire TV / Android TV

### Option 1: Downloader app (easiest)

1. Install **Downloader** from the Amazon Appstore or Google Play.
2. Enable **Apps from Unknown Sources** for Downloader in your device settings.
3. Open Downloader and enter the latest APK URL from [GitHub Releases](https://github.com/ravindren-sm/Cindercast/releases).
4. Follow the prompt to install Cindercast.

### Option 2: ADB

```bash
adb connect <device-ip>:5555
adb install -r app-release.apk
```

See [docs/INSTALL_ON_FIRE_TV.md](docs/INSTALL_ON_FIRE_TV.md) for detailed setup and troubleshooting steps.

---

## Build from Source

Requires Android SDK 37 (`compileSdk 37`) and JDK 17+.

```bash
# Run unit tests and build the debug APK
./gradlew :provider:test :app:testDebugUnitTest :app:assembleDebug
```

For testing on an Android TV emulator against a local portal (such as `scripts/fake_portal.py`), pass `-Pemulator=true`:

```bash
./gradlew :app:assembleDebug -Pemulator=true
```

---

## Privacy & Security

- **Zero telemetry**: Cindercast does not collect analytics, crash reports, or usage data.
- **Encrypted credentials & local data**: Portal settings, optional device IDs, TMDB API key, and cached channel/category/guide/sports files are sealed with AES-256-GCM backed by the Android Keystore. Cloud backup and device-to-device transfers are disabled. Portable backups in `Downloads/Cindercast/` use PBKDF2-HMAC-SHA256 (600k iterations) + AES-256-GCM and survive uninstall until deleted.
- **Screen protection**: `FLAG_SECURE` is enabled on sensitive screens.

Read more in [docs/PRIVACY.md](docs/PRIVACY.md).

---

## Project Layout

- `provider/` — Pure Kotlin Stalker/Ministra protocol client (no Android dependencies).
- `app/` — Kotlin + Jetpack Compose for TV application, Media3/ExoPlayer playback, and Room database.
- `branding/` — App icon and banner assets.
- `docs/` — Installation guide, privacy policy, device notes, and screenshots.
- `scripts/` — Release build, secret scanner, local test portal (`fake_portal.py`), and Fire TV ADB helper (`ftv.py`).

---

## Clean Room

Cindercast is an independent, clean-room implementation written from scratch in Kotlin.

## Licence

[MIT](LICENSE)
