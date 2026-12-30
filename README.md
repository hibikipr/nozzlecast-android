# NozzleCast for Android

A local-first Android companion app for [Bambuddy](https://github.com/karliky/bambuddy) — a
self-hosted command center for Bambu Lab 3D printers. NozzleCast talks directly to your own
Bambuddy server (and optionally your self-hosted [nozzlecast-relay](https://github.com/hibikipr/nozzlecast-relay));
there is no NozzleCast backend, account system, or analytics of any kind.

> **Status:** [`v1.0.0-beta12`](https://github.com/hibikipr/nozzlecast-android/releases/tag/v1.0.0-beta12) — v1
> feature complete on `main`. Requires [nozzlecast-relay](https://github.com/hibikipr/nozzlecast-relay)
> `v1.10.0+` for E2E encrypted UnifiedPush (`v1.9.0+` plaintext fallback). See
> [ARCHITECTURE.md](ARCHITECTURE.md) for the design blueprint.

## Features

- **Fleet monitoring & printer controls** — live foreground WebSocket updates (`/api/v1/ws`) with
  status, progress, ETA, temperatures, fans,
  AMS filament colors, AI/Obico detection status (`AiDetectionSheet`), HMS troubleshooting warnings
  with Bambu Lab wiki links (`HmsWarningsSheet`), in-app live MJPEG camera stream (falling back to
  the job's cover render when unavailable), and printer controls (pause, resume, stop, chamber
  light, home axes, clear plate, and smart plug control). Printer state and HMS alerts are shown
  separately, following Bambuddy's severity tiers.
- **AMS management** — tap a slot to assign inventory to it (with a material-mismatch warning and
  Developer LAN mode explanation matching Bambuddy's web UI) or unassign it; long-press a slot to
  re-read its RFID tag. Follows Bambuddy's built-in inventory or Spoolman mode automatically.
- **Filament inventory & scanning** — browse, filter, edit, archive, restore, and delete spools,
  view usage history, manage low-stock flags and Bambuddy's shopping list, and scan-to-add or link
  NFC tags using three modes: live barcode scanning, printed label OCR (camera capture or photo
  library via bundled on-device ML Kit), and direct Android MIFARE Classic Bambu RFID spool tag
  reading (with UID-only fallback on non-Bambu tags or unsupported hardware), backed by
  Open Filament Database and SpoolmanDB-Community lookup with local caching.
- **Maintenance** — each printer's maintenance tasks from Bambuddy (due, upcoming, last done),
  wiki links, and recording completion.
- **Print queue & history** — reorder, remove, and start staged jobs (including "Print Anyway"
  filament holds), paginated print history with relay archive covers, and Good/Reject post-print
  verdicts.
- **Alerts & Live Print Notifications** — in-app notification history, per-device alert muting,
  notification deep-linking to the relevant printer or notifications screen, instant RFC 8291
  (`aes128gcm`) end-to-end encrypted alerts and live print progress notifications via UnifiedPush
  through [nozzlecast-relay](https://github.com/hibikipr/nozzlecast-relay) (rendering with
  `Notification.ProgressStyle` promoted Live Updates on Android 16+ / API 36+ and ongoing
  `NotificationCompat` progress notifications on Android 12–15), and automatic `WorkManager`
  periodic fallback (every 15 minutes while connected) when no UnifiedPush distributor is registered.
- **16-Language Localization** — full Android string resource and plural translations matching
  NozzleCast iOS (`de`, `en`, `es`, `fr`, `it`, `ja`, `ko`, `nl`, `pl`, `pt-BR`, `ru`, `sv`, `tr`,
  `uk`, `zh-Hans`, `zh-Hant`) with Android 13+ per-app language selection via `locales_config.xml`.

## Setting up the app

### 1. Printer Server (required)

Enter your Bambuddy **Server URL** (e.g. `https://bambuddy.example.com` or your local LAN
address) and an **API Key** created in Bambuddy under **Settings → API Keys**. Without a server
configured, the app runs in demo mode so you can explore the UI immediately.

| Bambuddy checkbox | Needed for |
|---|---|
| **Read Status** (required) | Printers, live status, camera, print queue, print history, inventory, and alert log. |
| **Manage Inventory** | Adding, editing, and deleting spools, assigning spools to AMS slots, linking tags, and the shopping list. |
| **Control Printer** | Pause, resume, stop, chamber light, homing, clearing the plate, re-reading an AMS slot, and smart plugs. |
| **Manage Queue** | Starting, removing, and reordering queued prints. |
| **Manage Maintenance** | Marking a maintenance task as done. |

Credentials are stored only in an encrypted DataStore backed by Google Tink and `AndroidKeyStore`,
excluded from Android Auto Backup and device transfer.

### 2. Push & Live Print Notifications (optional)

Connect your self-hosted [nozzlecast-relay](https://github.com/hibikipr/nozzlecast-relay) URL and
registration secret, then choose an installed UnifiedPush distributor (such as ntfy or NextPush) in
**Settings** to receive instant RFC 8291 end-to-end encrypted alerts, server-side alert muting,
cover renders for HTTPS-dispatched prints and archive history, and live print progress
notifications without background polling.

When no UnifiedPush distributor is configured, NozzleCast falls back to periodic `WorkManager`
checks against relay `GET /alerts` (when a relay is connected) or Bambuddy's notification log.

## Permissions

- `POST_NOTIFICATIONS` (Android 13+, runtime): show printer alert and live print notifications.
- `POST_PROMOTED_NOTIFICATIONS` (Android 16+): promote live print progress notifications.
- `CAMERA` (optional, `required="false"`, runtime): barcode scanning and label capture.
- `NFC` (optional, `required="false"`): direct MIFARE Classic Bambu RFID and generic UID tag reading.

## Building & Testing

### Requirements

- Android 12+ (`minSdk 31`, `compileSdk 37.2`, `targetSdk 36`)
- JDK 17
- Android SDK 37.2 (`platforms;android-37.2`, `build-tools;36.0.0`)

### Commands

```bash
# Run pure-JVM unit tests (models, config stores, Bambuddy & Relay API clients,
# alert sync engine, barcode/label OCR parsers, filament database clients, RFID parser)
./gradlew :core:test

# Run Android Robolectric unit tests (storage persistence, notifications, UnifiedPush, WorkManager)
./gradlew :app:testDebugUnitTest

# Build the Android debug APK
./gradlew :app:assembleDebug

# Build the R8-shrunk release APK (unsigned unless NOZZLECAST_KEYSTORE_* env vars are set)
./gradlew :app:assembleRelease
```

Publishing a GitHub Release automatically runs [release.yml](.github/workflows/release.yml) to
verify `:core:test`, build an R8-shrunk signed APK and AAB, verify the signature with `apksigner`,
and attach the `.apk`, `.aab`, and `SHA256SUMS.txt` assets.

See [CONTRIBUTING.md](CONTRIBUTING.md) for development setup and PR guidelines.

## Project structure

| Module | Type | Role |
|---|---|---|
| `:core` | Pure Kotlin/JVM library | Packages `model`, `network` (`BambuddyApiClient`, `RelayCoverClient`, `RelayAlertClient`, `HmsCodeLookup`, `WebPushCrypto`), `scan` (`FilamentCode`, `FilamentLabelReader`, `FilamentTitleParser`, `FilamentDatabaseClients`, `BambuRfidParser`), `storage` (`CredentialStore`, `WebPushKeyStore`, `AlertPersistence`), `store` (`AppStore`, `AlertSyncEngine`), and JUnit 5 test suites. Zero Android SDK dependencies. |
| `:app` | Android application (`minSdk 31`, `targetSdk 36`) | Tink + `AndroidKeyStore` encrypted DataStore, file-backed alert persistence (`FileAlertPersistence`) and catalog cache (`FileLookupCacheStorage`), `AlertSyncWorker`, `UnifiedPushManager`/`UnifiedPushReceiver`, `NotificationHelper` (Android 16 `ProgressStyle` Live Updates), CameraX + bundled ML Kit (`LabelImageAnalyzer`), direct `MifareClassic` `NfcSpoolReader`, LAN-friendly `network_security_config.xml`, 16-language `strings.xml` + `locales_config.xml`, backup exclusions, and Jetpack Compose UI (`Monitor`, `Prints`, `Scan`, `Inventory`, `Settings`, `PrinterDetail`, `LiveCamera`, `Notifications`). Zero Google Play Services hard dependencies. |

See [ARCHITECTURE.md](ARCHITECTURE.md) for the reasoning behind these design decisions.

## Notable non-features

- **No NozzleCast backend, account system, or analytics.**
- **No background polling foreground service.** Live print notifications are driven by push events
  from `nozzlecast-relay`, never a polling `ForegroundService`.
- **Cover image only on live print notifications.** Live print notifications show the sliced plate
  cover render, never the live camera snapshot.
- **No separate hardware "configure" action for AMS slots.** NozzleCast only *assigns* inventory to
  a slot and never calls Bambuddy's slot-configure endpoint directly.
- **No Home Screen widgets or SpoolBuddy WebSocket mode in v1.** Direct Android MIFARE Classic
  NFC reading is used instead of SpoolBuddy for physical spool tag scans.

## Contributing

Bug reports, fixes, and features that fit the app's scope are welcome — see
[CONTRIBUTING.md](CONTRIBUTING.md). Please report security issues privately as described in
[SECURITY.md](SECURITY.md).

## License

[MIT](LICENSE)
