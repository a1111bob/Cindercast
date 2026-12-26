# Cindercast privacy policy (2026-12-26)

Cindercast is a player for the viewer's own Stalker/Ministra IPTV subscription. It has no account, no analytics, no advertising
and no server of its own.

## What stays on the device
- Portal settings (portal address, registered MAC address, and any optional serial, device ID, device ID 2, STB model, or signature),
  the optional TMDB API key, and cached channel, category, guide, and sports-listings files are sealed with a key held by Android
  (AES-256-GCM, Android Keystore).
- Profiles, the household PIN (stored only as a salted PBKDF2 hash), favorites, watch history, resume positions, viewing statistics,
  the saved title list used for search and sorting, optional online tags, appearance settings, and cached weather location/coordinates
  are stored in app-private storage (`openstream.db` and app SharedPreferences), which other apps cannot read. Play commands kept in
  history, favorites, and the title list may contain host names or stream tokens supplied by your portal.
- Cloud backup and Android 12+ device-to-device transfer are disabled (`allowBackup="false"`, `dataExtractionRules` and
  `backup_rules` exclude all domains).
- If you export an encrypted backup (`.cindercast`) or save a rollback APK (`Cindercast-v*.apk`) to `Downloads/Cindercast/` (or a
  folder chosen in the system file picker), those files stay in shared storage and **survive uninstalling the app** until you delete
  them. Backups use PBKDF2-HMAC-SHA256 (600,000 iterations) and AES-256-GCM with an authenticated header (`CCBK2`).
- Release builds include a local, in-memory diagnostic ring buffer and an uncaught-exception handler that writes up to 8 KB (redacted)
  to `files/last-crash.txt` so you can view it under **Settings > About > Diagnostics**. It is never sent off the device.

## What leaves the device
| To | What | When |
|---|---|---|
| Your portal and its stream servers | The requests a Stalker client makes: your MAC address, optional device identity fields, and the channels and titles you open | Always while using the app. Optional background sports-guide polling (Settings > Metadata & Memory) is **off by default**; when enabled, it refreshes guides hourly between 7 AM and 11 PM local time |
| themoviedb.org (TMDB) | Title names and years, with the API key you entered | Only if you add a TMDB key (Settings > Metadata & Memory) |
| geocoding-api.open-meteo.com & api.open-meteo.com (Open-Meteo) | The city or postal code you entered (geocoding) and the resulting latitude/longitude (forecast every 30 min) | Only if you set a weather location (Settings > Appearance) |
| api.github.com (GitHub) | Requests for the latest release metadata and earlier signed releases, carrying the installed version number; nothing about you or your titles | On launch (cached 24 h), when pressing Check now, and when opening Revert to previous version |
| github.com / objects.githubusercontent.com / release-assets.githubusercontent.com | Verified release APK and SHA-256 checksum | Only when you press Install update or Download & verify (Settings > About) |
| datasets.imdbws.com (IMDb) | A download request for IMDb's public ratings file; nothing about you or your titles | Disabled in release builds. In source builds, when you press Download or during periodic background refresh once IMDb IDs exist |

While the setup screen's portal step, the TMDB key dialog, or a backup Wi-Fi transfer is open, the TV runs a temporary local web
page on your home network so you can enter details or send/download an encrypted `.cindercast` backup file from a phone or computer.
Backup transfers carry encrypted ciphertext only — your backup passphrase stays on the TV. The local page requires the 6-digit
pairing code shown on the TV (which rotates after lockout), enforces `Host`/`Origin` checks, and closes automatically when finished
or dismissed. Because it uses plain HTTP, use it only on a trusted home Wi-Fi network.

There is no crash reporting, no analytics, and no remote logging.

## Plain-HTTP portals & HTTPS services
Most IPTV portals use plain HTTP, so traffic to your portal is permitted and warned on the setup screen. All fixed third-party API
hosts (`api.github.com`, `github.com`, `objects.githubusercontent.com`, `release-assets.githubusercontent.com`,
`api.themoviedb.org`, `datasets.imdbws.com`, `api.open-meteo.com`, `geocoding-api.open-meteo.com`) are pinned to HTTPS in both
`network_security_config.xml` and OkHttp (`followSslRedirects(false)` plus an HTTPS-only interceptor).

## Children
Profiles can be restricted by age label, word filters, allowed categories, and a household PIN. Sensitive Settings actions (changing
the portal, backup export/restore, TMDB key changes, and version rollback) require the household PIN when set and are disabled on
Kids profiles.

## Content
Cindercast bundles no channels, films or shows and does not provide any. Content comes from your own provider.

## Contact
Open an issue on the project's GitHub page: <https://github.com/ravindren-sm/Cindercast/issues>.
