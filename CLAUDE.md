# NozzleCast Android

Native Kotlin + Jetpack Compose companion app for a self-hosted Bambuddy server. This repo is public.
Read [ARCHITECTURE.md](ARCHITECTURE.md) and [CONTRIBUTING.md](CONTRIBUTING.md) first; they explain the
design decisions and deliberate non-features. Update ARCHITECTURE.md in the same change when you
alter one.

## Project

- `:core` — Pure Kotlin/JVM module (`com.victormanuel.nozzlecast.core`). No Android framework
  imports allowed in `:core` so `./gradlew :core:test` runs fast on plain JVM.
- `:app` — Android application (`com.victormanuel.nozzlecast`, `minSdk = 31`, `compileSdk = 36`,
  `targetSdk = 36`). Zero Google Play Services dependencies.
- State lives in one Application-scoped `AppStore` (`StateFlow`); keep screen `ViewModel`s thin
  and scoped to ephemeral UI state only. Don't add a Redux/MVI reducer layer.

## Tests

- `./gradlew :core:test` (run by CI) — unit tests for models, config stores, and Ktor clients.
- `./gradlew :app:assembleDebug` (run by CI) — verifies Android resources, manifest, and Kotlin
  compilation against SDK 36.

## Rules

- **Credentials:** Store server URL, API key, and relay secrets only in
  `TinkEncryptedCredentialStore` (Tink + `AndroidKeyStore` + DataStore in `noBackupFilesDir`,
  excluded from Auto Backup). Never use plain `SharedPreferences`, plaintext files, or commit real
  credentials, hostnames, keystores, `local.properties`, or `google-services.json`. Always
  distinguish `NotFound` from `Unavailable`.
- **No polling foreground service:** Live print progress notifications are driven by push/relay
  events, never a polling Foreground Service.
- **Cover-image-only:** Live print notifications show the job's cover render, never the live camera
  snapshot.
- **Terminology:** Always refer to MakerWorld/Handy/Studio link jobs as **"HTTPS-dispatched prints"**
  in code, comments, logs, PRs, release notes, and UI text — never "cloud prints".
- **v1 scope:** No Home Screen widgets and no SpoolBuddy WebSocket support; support direct MIFARE
  Classic NFC tag scanning where hardware permits.

## Pull requests

- Branch from `main`; direct pushes to `main` are blocked. Say how a change was tested.
