# Changelog

All notable changes to **OffStack** are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html). GitHub Releases use the exact tag format `vX.Y.Z` and automatically pull release notes from the matching section below.

## [1.0.2] - 2026-12-23

### Added
- **Saved Named Trips Library (Room `v6`):** Archives copies of the live recorded GNSS track into a new `saved_trips` table (`MIGRATION_5_6` with exported `6.json` schema) without clearing or interrupting live `track_points`. Accessible from Trip Stats with trip metadata (distance, duration, elevation gain, points), distinct dashed map overlay toggle (with dismissible hide pill), individual GPX 1.1 export (`CreateDocument("application/gpx+xml")`), rename/note editing, and delete.
- **Offline Solar Ephemeris Card:** Pure-Kotlin NOAA solar position calculator (`SolarEphemerisCalculator`) computing Sunrise, Sunset, Civil Dawn, Civil Dusk, Solar Noon, and Daylight duration (including Polar Day / Midnight Sun and Polar Night handling) on the **Sensors** screen below Vehicle Level using the live GNSS fix and device timezone.
- **Offline Map Scale Bar & Center Coordinates:** Dynamic Web Mercator scale bar (`MapScaleCalculator`) with cosine latitude correction and clean metric/imperial steps, plus a subtle viewport center crosshair and tap-to-copy `CTR` coordinate pill (in active `DD`/`DMS`/`UTM`/`MGRS` format) when panned off GNSS lock.
- **Audio Clip Search, Sort & Summary Header:** Total clips count, combined duration, and total storage header above Saved Field Clips, paired with a case-insensitive title search bar, empty-filter message, and sort chips (`Newest`, `Longest`, `Largest`, `Name`).

### Changed
- Bumped app version to `1.0.2` (`versionCode 3`) with zero new dependencies.
- Upgraded Room schema from `v5` to `v6` (`app/schemas/com.example.core.data.local.OffStackDatabase/6.json`) while keeping `OffStackBackupCodec` backward-compatible and preserving `saved_trips` during backup restores.
- Modularized `MapTripsController`, `MapSavedTripsDialog`, `MapScaleBar`, `MapFormatters`, `AudioClipControls`, and `SolarEphemerisCard` (and moved MBTiles URI copying into `MapArchiveController`) so all Kotlin source files stay under 500 lines.
- **Performance & High-Refresh-Rate Overhaul (Phases 1–3):**
  - Scoped `collectAsStateWithLifecycle()` per active destination in `OffStackApp` (and `SettingsViewModel` to the open sheet), removing global root recompositions and stopping background ViewModel/hardware churn on inactive tabs.
  - Shared a single `HandlerThread`-backed `SensorTelemetrySource` stream (`SENSOR_DELAY_GAME` for inertial attitude, 33 ms cadence, immediate cleanup when unsubscribed), eliminated double-emission `localState.update` inside `SensorsViewModel.combine`, and kept GNSS observation cold when Sensors is inactive.
  - Split `MapViewModel`'s `combine` pipeline with a shared ~1 km `DeclinationCache` and distinct track/route metrics so declination, track stats, and elevation profiles no longer recompute on compass ticks or pan/zoom frames.
  - Added async non-blocking `AsyncMapTileCache` (`ImageBitmap` LRU cache loaded on `Dispatchers.IO`), layered `TacticalGridCanvas` so the pulsing GNSS ring and spring-smoothed heading cone redraw without redrawing MBTiles/tracks, hoisted `Path`/`PathEffect` allocations, and fixed `.pointerInput(Unit)` gesture restarts mid-drag.
  - Spring-smoothed `VehicleLevelGauge` in the draw phase, short-circuited press animation allocations on non-clickable `SquishCard`s, memoized `MapOverlays` trig/formatting, cached Hann/twiddle tables with thread-local scratch buffers in `SignalProcessing`, reused the WAV `ByteBuffer` and throttled recording ticks in `AudioCaptureEngine`, hoisted loop-invariant metrics in `SpectrogramCanvas`, and requested peak display refresh rate on live instrument tabs (`Sensors`, `Map`, `Audio`).
- Added 28 new unit, migration, performance, edge-case, and Compose Robolectric tests across `V102FeaturesTest`, `V102PerformanceAndMapEdgeTest`, and `V102EdgeCasesAndUiTest` (156 passing total).
- Extracted remaining hardcoded UI and accessibility `contentDescription` literals into `strings.xml`, updated top-bar branding (`app_header_title`) to **OffStack**, renamed launcher foreground artwork to `ic_launcher_art.jpg`, and updated `README.md`.

### Fixed
- Removed redundant `+ Job()` overriding `SupervisorJob()` in `AsyncMapTileCache.newScope()`.
- Moved `tileCache.bindArchive(...)` in `TacticalGridCanvas` into `LaunchedEffect(hasMbtiles, archiveKey)` so archive cache resets never run directly during composition.
- Replaced untyped `Any?` and magic sentinel strings in `MapArchiveController.copyMbtilesFromUri` with a type-safe `sealed interface MbtilesCopyResult`.
- Quoted leading-space suffix resources (`map_archive_status_active`, `map_archive_status_load`, `map_layer_tactical_grid`, `sos_altitude_suffix_format`) in `strings.xml` so Android resource compilation preserves spacing before bullet separators.

---

## [1.0.1] - 2026-12-23

### Added
- Pure-Kotlin WGS84 **UTM & MGRS coordinate converter** (`MgrsUtmConverter`) with Norway (`32V`) and Svalbard (`31X`/`33X`/`35X`/`37X`) exceptions, polar bounds validation, and compact/spaced parsing.
- **UTM & MGRS support** in the Offline Converter dialog and the Map **Go to Coordinates** dialog (accepts DD, DMS, UTM, and MGRS).
- **Global Coordinate Format setting** (`DD` / `DMS` / `UTM` / `MGRS`) persisted via DataStore, switchable from both Settings and a tap-to-cycle pill on the Map HUD (applied across Map HUD and Waypoints sheet).
- **MGRS on SOS Beacon card** — displayed prominently alongside decimal degrees and DMS, and included in the copied SOS clipboard message.
- **Waypoint search & quick copy** in the Waypoints sheet (filter by label, note, or category, plus one-tap copy in the active coordinate format).
- **Comms message search & plain-text export** (`CreateDocument("text/plain")`, readable UTC timestamps, voice-note labels).
- **GPS-Only Mode** toggle in Settings (`gpsOnlyMode` DataStore preference, default off for GPS + network fallback) wired into Map, Sensors, and `FieldLoggingService` so `NETWORK_PROVIDER` is skipped when enabled.
- **About OffStack** build info card in Settings showing version name, version code, build type, and offline/backup posture.
- **RF Scanner filtering & CSV export** — frequency band chips (`All`, `2.4 GHz`, `5 GHz`, `6 GHz`), SSID/channel/BSSID search bar, band badge on signal cards, and formula-injection-safe CSV export (`CreateDocument("text/csv")`).
- **Sensor Logbook stats, filter, TXT export & delete** — summary card (count plus min/max/avg ranges), sensor filter chips (`All`, `Elev`, `Temp`, `EMF`, `Lux`), date/reading search, readable plain-text UTC log export (`CreateDocument("text/plain")`) alongside CSV, and per-entry delete button (Room schema remains at `v5`).
- Automated release notes extracted from `CHANGELOG.md` on `v*` tag pushes.

### Changed
- Bumped app version to `1.0.1` (`versionCode 2`).
- Enabled **R8 code and resource shrinking** (`isMinifyEnabled = true`, `isShrinkResources = true`) for release builds with minimal Room/annotation keep rules in `proguard-rules.pro`.
- Made Settings bottom sheet vertically scrollable for compact viewports.
- Modularized `CommsMeshPanel` (extracted `CommsMeshComponents.kt`) and `MapViewModel` (extracted `MapArchiveController.kt`) so all source files stay under 500 lines.
- Migrated `V101FeaturesTest` to `androidx.compose.ui.test.junit4.v2.createComposeRule` and expanded the suite to 128 passing tests with zero warnings.

### Fixed
- Pinned the **STOP / ACTIVATE** button at the bottom of the Emergency SOS Beacon screen (with scrollable position card/toggles above) so it remains reachable on compact viewports and large font scales.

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
