# Changelog

All notable changes to **OffStack** are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html). GitHub Releases use the exact tag format `vX.Y.Z` and automatically pull release notes from the matching section below.

## [1.0.1] - Unreleased

### Added
- Automated release notes extracted from `CHANGELOG.md` on `v*` tag pushes.

### Changed
- Bumped app version to `1.0.1` (`versionCode 2`).

### Fixed
- _None yet._

---

## [1.0.0] - 2026-12-23

### Added
- **Offline Map & Navigation:** Zero-dependency MBTiles raster reader, coordinate grid, GNSS lock, bearing line, True/Magnetic North correction via `GeomagneticField` WMM, categorized waypoints (decimal degrees & DMS), GPX import/export, elevation profile charts, trip stats, and foreground track logging service.
- **Local P2P Comms & RF Scanner:** Direct Wi-Fi Direct TCP socket chat, optional AES-256-GCM encryption (`ENC1:`) with Android Keystore wrapping, delivery ACKs and retries, bounded Base64 WAV voice notes (`VOICEREF:`), one-tap GPS Pin and SOS Alert broadcasts, exponential-backoff auto-reconnect, and permission-gated Wi-Fi RF scanner.
- **Sensors & Telemetry:** Live compass, barometer/QNH altimeter, accelerometer/vehicle level, ambient light meter, synced True/Magnetic North toggle, and optional Room snapshot logging.
- **Audio Analysis & Recorder:** Real-time 36-band FFT spectrogram with decaying peak-hold trace, collision-safe WAV recording/playback, configurable mic gain, and dB threshold auto-record trigger.
- **Field Tools & Persistence:** Persistent Room `v5` Field Checklist & Gear Kit (with exported schemas and migrations `1→2→3→4→5`), SOS torch beacon with live GPS card, Morse code encoder/flasher, tone generator, unit/coordinate converter, local network diagnostics, and plain/encrypted JSON backup & restore.
- **Test Suite:** 116 unit, migration, offline-hardening, and Compose Robolectric tests.

### Security
- Disabled OS cloud backup (`android:allowBackup="false"`) with explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml`.
- Enforced DNS-free `LocalHostValidator` on all P2P socket connections and saved host addresses (loopback, link-local, RFC 1918, and IPv6 ULA only).
- Bundled fonts locally (`res/font/`) with zero cloud SDKs, analytics, ads, or WebViews.

### CI & Release
- Added GitHub Actions workflow running unit & Robolectric tests, signing release APKs via repository secrets, naming assets `OffStack-vX.Y.Z.apk`, attaching APKs to `vX.Y.Z` GitHub Releases, and serializing runs via `concurrency`.