# NozzleCast for Android

A local-first Android companion app for [Bambuddy](https://github.com/karliky/bambuddy) — a
self-hosted command center for Bambu Lab 3D printers. NozzleCast talks directly to your own
Bambuddy server (and optionally your self-hosted [nozzlecast-relay](https://github.com/hibikipr/nozzlecast-relay));
there is no NozzleCast backend, account system, or analytics of any kind.

## Modules

- `:core` — Pure Kotlin/JVM domain models, credential config stores, and Ktor HTTP clients
  (`BambuddyApiClient`, `RelayCoverClient`, `RelayAlertClient`). Runs unit tests on plain JVM
  without an Android SDK or emulator.
- `:app` — Jetpack Compose Android application (`minSdk = 31`, `compileSdk = 36`, `targetSdk = 36`),
  zero Google Play Services dependencies, Tink + Android Keystore encrypted DataStore credentials,
  and LAN-friendly network security configuration.

## Building & Testing

```bash
# Run pure JVM unit tests (models, config stores, Bambuddy/Relay API clients)
./gradlew :core:test

# Build the Android debug APK (requires Android SDK 36)
./gradlew :app:assembleDebug
```

## Non-features & Principles

- **No NozzleCast backend, accounts, or analytics.**
- **Hardware-backed encrypted credentials only** (Tink AES-256-GCM + Android Keystore + DataStore,
  excluded from Auto Backup).
- **Push-driven live print notifications** via `nozzlecast-relay` (UnifiedPush / WebPush ->
  `Notification.ProgressStyle` on Android 16+ or ongoing `NotificationCompat` on API 31–35),
  never a background polling foreground service.
- **Cover image only on live print notifications** — never the live camera snapshot.
- **Inventory slot assignment only** — never calls Bambuddy's slot-configure endpoint directly.
- **v1 scope:** no Home Screen widgets, no SpoolBuddy WebSocket mode; direct Android MIFARE
  Classic NFC tag reading is targeted for scanning.
