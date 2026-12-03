# NozzleCast Android

Native Kotlin + Jetpack Compose companion app for a self-hosted Bambuddy server.
Read [ARCHITECTURE.md](ARCHITECTURE.md) before making architectural changes, and update it in the
same change when altering a design decision.

## Modules

- `:core` — Pure Kotlin/JVM module (`com.victormanuel.nozzlecast.core`). No Android framework
  imports allowed in `:core` so `./gradlew :core:test` stays fast on plain JVM.
- `:app` — Android application (`com.victormanuel.nozzlecast`, `minSdk = 31`, `compileSdk = 36`,
  `targetSdk = 36`). No Google Play Services dependencies.

## Tests

- Run `./gradlew :core:test` for unit tests covering models, config stores, and Ktor API clients.

## Rules

- **Credentials:** Store server URL, API key, and relay secrets only in `TinkEncryptedCredentialStore`
  (Tink + Android Keystore + DataStore in `noBackupFilesDir`). Never use plain `SharedPreferences`,
  plaintext files, or Android Auto Backup. Always distinguish `NotFound` from `Unavailable`.
- **Single store:** Keep domain state in one Application-scoped `AppStore` (`StateFlow`); do not
  introduce Redux/MVI reducer layers.
- **No polling foreground service:** Live print progress notifications are driven by push/relay
  events, never a polling Foreground Service.
- **Cover-image-only:** Live print notifications show the job's cover render, never the live camera
  snapshot.
- **Terminology:** Always refer to MakerWorld/Handy/Studio link jobs as **"HTTPS-dispatched prints"**
  in code, comments, logs, PRs, and UI text — never "cloud prints".
- **v1 scope:** No Home Screen widgets and no SpoolBuddy WebSocket support; support direct MIFARE
  Classic NFC tag scanning where hardware permits.
