# OffStack

**An offline-first Android field utility suite built with Kotlin & Jetpack Compose.**

OffStack bundles offline mapping, peer-to-peer Wi-Fi Direct comms, hardware sensor telemetry, real-time audio spectrum analysis, and emergency field tools into a single air-gapped-friendly Material 3 app—with zero cloud backends, zero accounts, and zero remote API calls.

![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B%20(API%2024--37)-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-BOM%202026.06.01-4285F4?logo=jetpackcompose&logoColor=white)
![Offline](https://img.shields.io/badge/Network-Offline--First%20%2F%20Local--Only-1F2937)
![Tests](https://img.shields.io/badge/Tests-156%20passing-22C55E)

---

## Why OffStack?

When cell towers, Wi-Fi routers, and cloud maps disappear, most apps become unusable. OffStack is designed to keep working directly on device hardware:

- **No cloud SDKs or tracking** — no Retrofit/OkHttp/Firebase runtime clients, analytics, ads, or WebViews.
- **No OS cloud backup** — `android:allowBackup="false"` with explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml`.
- **Local-only sockets** — P2P TCP connections and saved hosts are strictly restricted by a DNS-free `LocalHostValidator` to loopback, link-local (`169.254.0.0/16`, `fe80::/10`), RFC 1918 private LAN (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`), and IPv6 ULA literals.
- **Bundled assets** — fonts (`Space Grotesk`, `Plus Jakarta Sans`, `JetBrains Mono`) are shipped locally under `res/font/`.
- **High-refresh-rate performance** — destination-scoped state collection, shared `HandlerThread` sensor streams, async `Dispatchers.IO` MBTiles tile LRU caching, layered map canvas rendering, cached FFT tables, and peak display refresh-rate hints on live instrument tabs (`Sensors`, `Map`, `Audio`).

---

## Features

### 1. Offline Map & Navigation
- **Zero-dependency MBTiles renderer** (`MbtilesTileReader`) reading local `.mbtiles` SQLite raster archives with pan/zoom and archive switching/deletion.
- **Coordinate grid, GNSS lock & bearing line** to a selected target waypoint.
- **True vs. Magnetic North correction** using Android's offline `GeomagneticField` WMM model, with live signed declination (`Δ +X.X° E/W`).
- **Categorized waypoints** with custom colors, field notes, search, one-tap coordinate copy, and manual coordinate entry (**DD, DMS, UTM, and MGRS** via pure-Kotlin `MgrsUtmConverter`).
- **Global coordinate format toggle** (`DD` / `DMS` / `UTM` / `MGRS`) persisted in DataStore, switchable from Settings or a tap-to-cycle pill on the Map HUD.
- **GPX import/export** (`<wpt>` and `<trk>`) and live **elevation profile charts** + trip stats (distance, speed, duration, deadband-filtered elevation gain).
- **Saved Named Trips library** (Room `v6`) — archive named copies of the live track independently of `track_points`, overlay them as dashed routes, export individual `.gpx` files, rename, or delete.
- **Dynamic Web Mercator scale bar & center-coordinate readout** — metric/imperial cosine-corrected scale bar plus a crosshair and tap-to-copy `CTR` coordinate pill when panned off GNSS lock.
- **Foreground logging service** (`FieldLoggingService`) with live point count, distance, and optional **GPS-Only Mode** (skips `NETWORK_PROVIDER`).

### 2. Local P2P Comms (Wi-Fi Direct) & RF Scanner
- **Direct TCP socket chat** over Wi-Fi Direct (host/client) with no router or internet required.
- **Optional AES-256-GCM end-to-end encryption** (`ENC1:`) with shared passphrase, Android Keystore wrapping, and custom callsign.
- **Per-message delivery ACKs & retry states** (`SENT`, `DELIVERED`, `FAILED`).
- **Voice notes** — bounded Base64 WAV transfer (`<= 512 KB`), saved to disk and referenced via compact `VOICEREF:` records with inline playback.
- **One-tap GPS Pin & SOS Alert broadcasts** — jump directly from incoming pin cards onto the Map.
- **Exponential-backoff auto-reconnect** (up to 5 attempts, capped at 16s) plus a manual "Reconnect last host" shortcut.
- **Message search & plain-text export** (`CreateDocument("text/plain")`) with UTC timestamps and voice-note labels.
- **Permission-gated Wi-Fi RF scanner** with `2.4 / 5 / 6 GHz` band filters, SSID/channel/BSSID search, and formula-injection-safe CSV export.

### 3. Sensors & Telemetry
- Live **compass, barometer/QNH altimeter, accelerometer/vehicle level**, and ambient **light meter**.
- **True vs. Magnetic North toggle** synced with Map and Tools preferences.
- **Offline Solar Ephemeris card** — pure-Kotlin NOAA Sunrise, Sunset, Civil Dawn/Dusk, Solar Noon, and Daylight duration (including Polar Day/Night) from the live GNSS fix.
- Optional **automatic sensor snapshot logging** persisted in Room.

### 4. Audio Analysis & Recorder
- Real-time **FFT spectrogram** with 36 frequency bands and toggleable decaying **peak-hold trace** + reset control.
- Local **WAV recording & playback** with unique collision-safe filenames, clip summary header (count, combined duration, storage), search, and sort (`Newest`, `Longest`, `Largest`, `Name`).
- **dB threshold auto-record trigger** and configurable mic gain.

### 5. Field Tools & Persistence
- **Persistent offline Field Checklist & Gear Kit** (Room `v5`) with categories, progress indicator, starter kit loader, filtering, and reset.
- **Dedicated SOS Beacon** with camera torch strobe, live GPS card (DD, DMS, and **MGRS**), pinned stop/activate control, and clipboard copy payload.
- **Sensor Logbook** with summary stats (min/max/avg), sensor filter chips (`All`, `Elev`, `Temp`, `EMF`, `Lux`), date/reading search, CSV & plain-text UTC exports, and per-entry delete.
- **Morse Code encoder/flasher**, **tone generator**, **unit/coordinate converter** (DD/DMS/UTM/MGRS), and **local network diagnostics** (interface enumeration & gateway reachability probe).
- **Settings** with **GPS-Only Mode**, global coordinate format selector, and **About OffStack** build info card.
- **Full-database JSON backup & restore** (plain or AES-256-GCM encrypted) via Android's document picker.

---

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Language** | Kotlin `2.4.21` |
| **UI** | Jetpack Compose (BOM `2026.06.01`), Material 3, dynamic contrast themes |
| **Architecture** | MVVM + Unidirectional Data Flow (`StateFlow` / `collectAsStateWithLifecycle`) |
| **Concurrency** | Kotlin Coroutines & Flow |
| **Database** | Room `2.7.0` (schema v6 with exported JSON schemas & safe migrations `1→2→3→4→5→6`) |
| **Preferences** | Jetpack DataStore Preferences `1.1.7` |
| **Crypto** | AES-256-GCM + Android Keystore (`KeystoreSecretBox`, `P2pCryptoEngine`) |
| **Testing** | JUnit 4, Kotlin Coroutines Test, Robolectric `4.16.1`, Compose UI Test (156 tests) |
| **Build** | AGP `9.1.1`, KSP `2.3.14`, Gradle Kotlin DSL (`minSdk 24`, `targetSdk 37`, R8 code & resource shrinking on release) |

---

## Permissions

Every hardware feature is declared optional (`android:required="false"`) and runtime permissions are requested only when you activate the corresponding tool.

| Permission | Purpose |
| :--- | :--- |
| `INTERNET` | **Local-only** — required by Android to open raw Wi-Fi Direct TCP sockets; outbound targets are restricted by `LocalHostValidator`. |
| `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE` | Local interface diagnostics and Wi-Fi Direct group management. |
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | Offline GNSS positioning, track logging, and Wi-Fi Direct/RF scan requirements. |
| `NEARBY_WIFI_DEVICES`, `BLUETOOTH_SCAN` | Nearby peer discovery (`neverForLocation` flag set on API 31+). |
| `RECORD_AUDIO` | Real-time FFT spectrogram, dB trigger, and WAV voice notes. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS` | Background GPS track & sensor logging with live notification metrics. |

---

## Project Structure

```text
app/
├── schemas/                     # Exported Room schemas (v2–v6)
└── src/
    ├── main/
    │   ├── java/com/example/
    │   │   ├── core/
    │   │   │   ├── common/      # Shared formatters, AppResult, TestTags
    │   │   │   ├── data/        # Room entities/DAOs/DB, DataStore prefs, repository
    │   │   │   ├── domain/      # Models & pure codecs/validators (MBTiles, GPX, AES-GCM, WMM)
    │   │   │   ├── hardware/    # Location, Sensors, Audio, Torch, Wi-Fi Direct, MBTiles reader
    │   │   │   └── service/     # FieldLoggingService (foreground location logging)
    │   │   └── ui/
    │   │       ├── audio/       # FFT spectrogram, peak-hold, WAV recorder
    │   │       ├── comms/       # Wi-Fi Direct P2P chat, voice notes, RF scanner
    │   │       ├── components/  # Reusable Material 3 controls
    │   │       ├── map/         # Offline MBTiles canvas, GPX/elevation profile, waypoints
    │   │       ├── navigation/  # App shell & adaptive navigation
    │   │       ├── sensors/     # Compass, level, barometer, lux meter
    │   │       ├── theme/       # Dynamic M3 color schemes, typography, shapes
    │   │       └── tools/       # Checklist, SOS beacon, backup/restore, diagnostics
    │   └── res/                 # Bundled fonts, adaptive launcher icon, strings, backup rules
    └── test/java/com/example/   # 156 unit, migration, hardening & Compose Robolectric tests
```

---

## Build & Run Locally

### Prerequisites
- **Android Studio** (supporting AGP `9.1.1` / JDK 17+)
- **Android SDK** API `37`

### Commands (Windows PowerShell)
```powershell
# Run all unit and Compose Robolectric tests
.\gradlew.bat :app:testDebugUnitTest

# Build debug APK
.\gradlew.bat :app:assembleDebug
```

### Commands (macOS / Linux)
```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

> **Note on `google-services`:** `app/build.gradle.kts` keeps the template `google-services` plugin configured with `MissingGoogleServicesStrategy.WARN` so it builds cleanly without Firebase or any `google-services.json` file.

---

## Offline Privacy Note

- Backup/restore files you export in **Tools → Backup & Restore** can be encrypted with a passphrase using AES-256-GCM.
- Keep `.env`, `local.properties`, and any release keystores (`*.jks` / `*.keystore`) out of version control (already excluded via `.gitignore`).

---

## License

All rights reserved. See repository settings for distribution and licensing terms.
