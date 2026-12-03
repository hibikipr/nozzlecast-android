# Architecture & Design Decisions

This document captures the "why" behind `nozzlecast-android`, carrying over the core design
decisions from the iOS app ([NozzleCast](https://github.com/hibikipr/NozzleCast)) adapted for
Android.

## Overall Shape

- **Application-scoped `AppStore` (`StateFlow`), no reducer layer.** `AppStore` is the single
  source of truth for printers, spools, queue/history, and connection state so UI, push receivers,
  and background alert sync share one state holder. Keep screen `ViewModel`s thin and scoped only to
  ephemeral UI state (form fields, filters, scan steps). Avoid Redux/MVI boilerplate.
- **No backend of NozzleCast's own.** Every API call goes straight to the user's Bambuddy server
  (or the user's self-hosted `nozzlecast-relay`).
- **Mock data as the zero-config state.** Without a server configured, the UI renders demo printers
  and spools immediately rather than an error/empty screen.

## Credential Storage

- **Encrypted-only storage.** Server URL, Bambuddy API key, and relay credentials live only in an
  encrypted DataStore (`TinkEncryptedCredentialStore`: Jetpack DataStore encrypted with Google Tink
  `AES256_GCM` backed by `AndroidKeyStore`), stored in `noBackupFilesDir` and excluded from Android
  Auto Backup and device-to-device transfer (`backup_rules.xml`, `data_extraction_rules.xml`).
- **Distinguish `NotFound` from `Unavailable`.** A transient Keystore or locked-device failure
  (e.g., background push wake before first unlock) must return `ReadResult.Unavailable`, never
  `NotFound`, and must never overwrite stored credentials with empty strings. Callers re-read via
  `reloadIfStorageWasUnavailable()` once unlocked/foregrounded.

## Networking & Self-Hosted LANs

- **Ktor (OkHttp engine) + `kotlinx.serialization`.** Dynamic user-entered URLs across Bambuddy,
  `nozzlecast-relay`, OFD, and SpoolmanDB make Ktor + OkHttp cleaner than Retrofit.
- **Homelab-friendly `network_security_config.xml`.** Permits cleartext HTTP for local LAN
  deployments and trusts user-installed CA certificates alongside system CAs.
- **HTTP 421 retry.** Mirrors iOS's retry with a fresh client/connection on `421 Misdirected
  Request` for reverse proxies coalescing HTTP/2 connections.

## Alerts & Live Print Updates

- **Zero Google Play Services dependency.** Built for both Play Store and direct GitHub APK
  distribution without requiring Firebase or Play Services.
- **Push-driven, never a polling foreground service.** Android 12+ blocks background FGS starts,
  Android 15+ caps `dataSync` foreground services to 6 hours/24h, and background printer-state
  polling violates NozzleCast's design rules. Instead, `nozzlecast-relay` delivers UnifiedPush /
  RFC 8291 WebPush updates on print state changes, and the receiver updates `Notification.ProgressStyle`
  (Android 16 / API 36+) or an ongoing `NotificationCompat` progress notification (API 31–35).
- **Cover image only on live notifications.** Live print notifications show the sliced plate cover
  render (`GET /cover/:printerID?bg=auto` or Bambuddy `/cover`), never the live camera feed.
- **HMS severity & `FAILED` classification.**
  - HMS severity `1` -> error, `2` -> warning, `3` (notification) and `0` (invalid) are ignored for
    error/attention badges so standing advisories never turn a printer red.
  - Raw `FAILED` without an active qualifying HMS issue maps to `Stopped`, not `Failed`/`Error`,
    matching Bambuddy's own UI for user-cancelled prints.
- **Untrusted initial `remaining_time`.** `RemainingTimeTrust` omits `estimatedFinish` when
  Bambuddy reports `< 0.5` minutes before `95%` progress.

## AMS, Inventory & Scanning

- **Assign vs. configure.** Never call Bambuddy's hardware slot-configure endpoint; only assign
  inventory spools to slots, warning on `MaterialFamily` mismatches and explaining when Developer
  LAN mode is off.
- **Dynamic inventory backend.** Probe `/api/v1/spoolman/status` (falling back to
  `/api/v1/spoolman/inventory/spools` on 401/403) and keep the existing backend on transient
  5xx/network outages (`BambuddyApiClient.serverAnswered`).
- **Raw material strings.** `Spool.material` is a raw `String`, not a closed enum.
- **Direct MIFARE Classic NFC (v1).** Instead of SpoolBuddy WebSocket mode, Android reads Bambu
  MIFARE Classic 1K spool tags directly where device NFC hardware supports it, with graceful
  fallback when hardware lacks MIFARE Classic support.
- **Terminology.** Jobs downloaded from an `https://` link (MakerWorld, Handy, Studio) are always
  called **"HTTPS-dispatched prints"**, never "cloud prints".
