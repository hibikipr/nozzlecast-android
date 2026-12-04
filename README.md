# NozzleCast for Android

A local-first Android companion app for [Bambuddy](https://github.com/karliky/bambuddy) — a
self-hosted command center for Bambu Lab 3D printers. NozzleCast talks directly to your own
Bambuddy server (and optionally your self-hosted [nozzlecast-relay](https://github.com/hibikipr/nozzlecast-relay));
there is no NozzleCast backend, account system, or analytics of any kind.

> **Status:** v1 feature complete — Monitor, AMS/Inventory/Prints/Maintenance, UnifiedPush &
> Android 16 Live Print Notifications, and Barcode/Label OCR + Direct MIFARE Classic NFC scanning.
> See [ARCHITECTURE.md](ARCHITECTURE.md) for the design blueprint.

## Planned v1 Features

- **Fleet monitoring** — live status, progress, ETA, temperatures, fans, and AMS filament colors
  for every printer on your Bambuddy server, with an in-app live MJPEG camera stream (falling back
  to the job's cover/plate render when unavailable). Printer state and HMS alerts are shown
  separately, following Bambuddy's severity tiers.
- **AMS management** — tap a slot to assign inventory to it (with a material-mismatch warning and
  Developer LAN mode explanation matching Bambuddy's web UI); long-press a slot to re-read its
  RFID tag. Follows Bambuddy's built-in inventory or Spoolman mode automatically.
- **Filament inventory** — browse, edit, and scan-to-add spools (barcode, printed label OCR, and
  direct Android MIFARE Classic NFC tag reading where hardware supports it), plus low-stock flags,
  usage history, and Bambuddy's shopping list.
- **Maintenance** — each printer's maintenance tasks from Bambuddy (due, upcoming, last done),
  wiki links, and recording completion.
- **Print queue & history** — reorder/remove/start staged jobs (including "Print Anyway" filament
  holds), print history with relay archive covers, and Good/Reject post-print verdicts.
- **Alerts & Live Print Notifications** — instant push alerts and ongoing print progress
  notifications via UnifiedPush / WebPush through
  [nozzlecast-relay](https://github.com/hibikipr/nozzlecast-relay) (rendering with
  `Notification.ProgressStyle` on Android 16+ and ongoing `NotificationCompat` progress
  notifications on Android 12–15), with automatic fallback to relay/Bambuddy alert polling.

## Setting up the app

### 1. Printer Server (required)

Enter your Bambuddy **Server URL** (e.g. `https://bambuddy.example.com` or your local LAN
address) and an **API Key** created in Bambuddy under **Settings → API Keys**. Without a server
configured, the app runs in demo mode so you can explore the UI immediately.

| Bambuddy checkbox | Needed for |
|---|---|
| **Read Status** (required) | Printers, live status, camera, print queue, print history, inventory, and alert log. |
| **Manage Inventory** | Adding, editing, and deleting spools, assigning spools to AMS slots, and the shopping list. |
| **Control Printer** | Pause, resume, stop, chamber light, homing, clearing the plate, re-reading an AMS slot, and smart plugs. |
| **Manage Queue** | Starting, removing, and reordering queued prints. |
| **Manage Maintenance** | Marking a maintenance task as done. |

Credentials are stored only in an encrypted DataStore backed by Google Tink and `AndroidKeyStore`,
excluded from Android Auto Backup and device transfer.

### 2. Push & Live Print Notifications (optional)

Connect your self-hosted [nozzlecast-relay](https://github.com/hibikipr/nozzlecast-relay) URL and
registration secret to receive instant UnifiedPush/WebPush alerts, server-side alert muting,
cover renders for HTTPS-dispatched prints and archive history, and live print progress
notifications without background polling.

## Building & Testing

### Requirements

- JDK 17
- Android SDK 36 (`platforms;android-36`, `build-tools;36.0.0`)

### Commands

```bash
# Run pure-JVM unit tests (models, config stores, Bambuddy & Relay API clients)
./gradlew :core:test

# Build the Android debug APK
./gradlew :app:assembleDebug
```

See [CONTRIBUTING.md](CONTRIBUTING.md) for development setup and PR guidelines.

## Project structure

| Module | Type | Role |
|---|---|---|
| `:core` | Pure Kotlin/JVM library | Domain models, business rules, credential store abstraction, `BambuddyApiClient`, `RelayCoverClient`, `RelayAlertClient`, and JUnit 5 unit tests. Zero Android SDK dependencies. |
| `:app` | Android application (`minSdk 31`, `targetSdk 36`) | Tink + Android Keystore encrypted DataStore, LAN-friendly `network_security_config.xml`, backup exclusions, and Jetpack Compose UI. |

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
