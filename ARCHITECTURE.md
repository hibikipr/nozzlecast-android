# Architecture & Design Decisions

This document captures the "why," not just the "what," behind `nozzlecast-android`, carrying over
the design decisions from the iOS app ([NozzleCast](https://github.com/hibikipr/NozzleCast))
adapted for Android. Update this file in the same change whenever you alter one of these decisions.

## Overall Shape

- **Application-scoped `AppStore` (`StateFlow`), no reducer layer.** `AppStore` is the single
  source of truth for printers, spools, queue/history, and connection state so Jetpack Compose UI,
  push receivers, and background alert sync share one state holder. Unlike Jetpack `ViewModel`
  (which is tied to an Activity/NavBackStackEntry lifecycle), an Application-scoped store outlives
  screen navigation and can be updated from background push delivery. Keep screen `ViewModel`s thin
  and scoped only to ephemeral UI state (form fields, filters, scan steps). Avoid Redux/MVI
  indirection.
- **Pure-JVM `:core` module.** Domain models, URL/config stores, and Ktor API clients live in
  `:core` with zero Android framework dependencies so `./gradlew :core:test` runs in seconds on any
  JVM without an emulator or Android SDK.
- **No backend of NozzleCast's own.** Every API call goes straight to the user's Bambuddy server or
  their own self-hosted [nozzlecast-relay](https://github.com/hibikipr/nozzlecast-relay).
- **Zero Google Play Services hard dependencies.** One build variant serves both Google Play and
  direct GitHub APK installs (e.g., Obtainium) and works on de-Googled devices such as GrapheneOS.
- **Mock data as the zero-config state.** Without a server configured, the UI renders demo printers
  and spools immediately rather than an empty or error screen.

## Credential Storage

- **Encrypted-only storage.** Server URL, Bambuddy API key, and relay credentials live only in
  `TinkEncryptedCredentialStore`: Jetpack DataStore stored in `context.noBackupFilesDir`,
  encrypted with Google Tink `AES256_GCM` using a master key in `AndroidKeyStore` (`masterKeyUri =
  "android-keystore://nozzlecast_master_key"`). Plain `SharedPreferences` and plaintext files are
  never used, and `backup_rules.xml` / `data_extraction_rules.xml` exclude both the credential
  DataStore and Tink keyset prefs from cloud backup and device transfer (since Android Keystore
  keys do not transfer across devices).
- **Distinguish `NotFound` from `Unavailable`.** Carried over from a real iOS bug where a
  pre-unlock background launch read Keychain errors as "not configured" and wiped saved settings:
  `CredentialStore.read` returns `ReadResult.Found`, `ReadResult.NotFound`, or
  `ReadResult.Unavailable`. `TinkEncryptedCredentialStore` initializes Tink lazily and installs no
  DataStore corruption handler, so any Keystore/Direct Boot/IO failure yields `Unavailable` without
  erasing ciphertext or overwriting credentials with empty strings. Config stores re-read via
  `reloadIfStorageWasUnavailable()` when foregrounded.

## Networking & Self-Hosted LANs

- **Ktor (`OkHttp` engine) + `kotlinx.serialization`.** Dynamic user-entered base URLs across
  Bambuddy, `nozzlecast-relay`, OFD, and SpoolmanDB, plus binary cover/ETag fetches, fit Ktor +
  OkHttp cleanly without Retrofit's static base-URL assumptions.
- **Homelab-friendly `network_security_config.xml`.** Permits cleartext HTTP for local LAN
  deployments (`http://192.168.x.x:8000`) and trusts `<certificates src="user" />` alongside
  system CAs for homelab private CAs.
- **HTTP 421 retry.** Mirrors iOS's retry with a fresh `HttpClient` on `421 Misdirected Request`
  when reverse proxies (nginx/openresty) reject coalesced HTTP/2 connections.
- **Live camera via MJPEG `WebView`.** Bambuddy serves `multipart/x-mixed-replace` MJPEG
  authenticated by a short-lived stream token (`/api/v1/printers/camera/stream-token`), not HLS/DASH
  for Media3. A dedicated `WebView` rendering an `<img>` tag (with explicit `stopLoading()` and
  `loadUrl("about:blank")` teardown on background/destroy) matches Bambuddy's own web UI.

## Alerts & Live Print Updates

- **Push-driven via UnifiedPush, never a polling Foreground Service.** Android 12+ blocks starting
  Foreground Services from the background, Android 15+ enforces a 6-hour/24h cap on `dataSync`
  foreground services, and background polling of printer state violates NozzleCast's own rules.
  Instead, `nozzlecast-relay` delivers UnifiedPush / RFC 8291 WebPush events on state changes, and
  the push receiver posts/updates/cancels the notification directly via `NotificationManager`
  (`Notification.ProgressStyle` on Android 16 / API 36+, ongoing `NotificationCompat` progress
  notification on API 31–35). Users without a UnifiedPush distributor fall back to periodic
  `WorkManager` checks against `GET /alerts` or Bambuddy's notification log.
- **Cover image only on live notifications.** Live print notifications display the sliced plate
  cover render (`GET /cover/:printerID?bg=auto` from the relay, or Bambuddy's `/cover`), never
  the live camera snapshot.
- **HMS severity floor & `FAILED` classification.**
  - Mirrors Bambuddy's frontend and `nozzlecast-relay`: HMS severity `1` → error, `2` → warning,
    `3` (notification) and `0` (invalid) return `tier = null` so standing advisories never badge a
    print or turn a printer red.
  - Raw `FAILED` without an active qualifying HMS issue maps to `Stopped` (e.g., user-cancelled
    prints), not `Failed` / `Error`.
- **Untrusted initial `remaining_time`.** `RemainingTimeTrust` omits `estimatedFinish` when
  Bambuddy reports `< 0.5` minutes remaining before `95%` progress, matching iOS and the relay.
- **Printer matching by normalized name.** `PrinterIdNormalizer.normalizedId` strips everything
  except letters/digits lowercased so `"Vic H2C"` and `"vic-h2c"` match across app and relay.

## AMS, Inventory & Scanning

- **`assign` vs. `configure`.** NozzleCast assigns inventory spools to AMS slots and deliberately
  never calls Bambuddy's physical slot-configure endpoint. `MaterialFamily` warns on mismatched
  assignments (comparing the first space/hyphen token so `"PLA Matte"` matches `"PLA"` without
  `"Support for PLA"` matching `"PLA"`), and the assign flow notes when Developer LAN mode is off.
- **Dynamic `InventoryBackend`.** `BambuddyApiClient.inventoryBackend()` checks
  `/api/v1/spoolman/status` (falling back to `/api/v1/spoolman/inventory/spools` on 401/403) and
  keeps the prior backend on 5xx/network outages (`serverAnswered`).
- **`Spool.material` is a raw `String`.** Bambuddy accepts arbitrary material strings, so
  `FilamentMaterial` is only a coarse helper, never the source of truth.
- **Bambuddy 1.3.0 queue holds & per-print verdicts.** `QueueStartFilamentHoldException` parses
  409 `unmatched_filament` / `insufficient_filament` responses (`Print Anyway`), and
  `PrintRecord.markingVerdictEligibility` follows `deleted_archive_ids != null` for per-print
  verdict eligibility.
- **Direct MIFARE Classic NFC + bundled ML Kit (v1).** v1 omits Home Screen widgets and SpoolBuddy
  WebSocket mode in favor of CameraX + bundled on-device ML Kit (no Play Services required) and
  direct Android `MifareClassic` reading for Bambu 1K spool tags (with graceful hardware-support
  checks).
- **Terminology.** Jobs the printer downloads from an `https://` link (MakerWorld, Handy, Studio)
  are always called **"HTTPS-dispatched prints"** in code, comments, logs, PRs, and UI text —
  never "cloud prints".
