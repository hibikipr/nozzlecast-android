# Architecture & Design Decisions

This document captures the "why," not just the "what," behind `nozzlecast-android`, carrying over
the design decisions from the iOS app ([NozzleCast](https://github.com/hibikipr/NozzleCast))
adapted for Android. Update this file in the same change whenever you alter one of these decisions.

## Overall Shape

- **Application-scoped `AppStore` (`StateFlow`), no reducer layer.** `AppStore` is the single
  source of truth for printers, spools, queue/history, alert history, and connection state so
  Jetpack Compose UI, `UnifiedPushReceiver`, and `AlertSyncWorker` share one state holder. Unlike
  Jetpack `ViewModel` (which is tied to an Activity/NavBackStackEntry lifecycle), an
  Application-scoped store outlives screen navigation and can be updated from background push
  delivery. Keep screen `ViewModel`s thin and scoped only to ephemeral UI state (form fields,
  filters, scan steps). Avoid Redux/MVI indirection.
- **Pure-JVM `:core` module.** Domain models, URL/config stores, sync logic, scanning parsers, and
  Ktor API clients live in `:core` with zero Android framework dependencies so `./gradlew :core:test`
  runs in seconds on any JVM without an emulator or Android SDK:
  - `core/model`: `PrinterModels`, `PrinterArtSpec`, `SpoolModels`, `PrintJobModels`, `AlertModels`, `BambuddyMapper`, `MockData`.
  - `core/network`: `BambuddyApiClient`, `BambuddyEventStream`, `RelayCoverClient`, `RelayAlertClient`, `HmsCodeLookup`, `WebPushCrypto`, `BambuddyDtos`, `BambuddyApiError`.
  - `core/scan`: `FilamentCode`, `FilamentLabelReader`, `FilamentTitleParser`, `FilamentDatabaseClients` (`OfdClient`, `SpoolmanDbCommunityClient`, `FilamentLookupService`), `BambuRfidParser`, `SpoolTagMatcher`.
  - `core/storage`: `CredentialStore`, `BambuddyConfigStore`, `RelayConfigStore`, `WebPushKeyStore`, `AlertPersistence`.
  - `core/store`: `AppStore`, `AlertSyncEngine`.
- **Thin Android `:app` shell (`minSdk = 31`, `compileSdk = 37.2`, `targetSdk = 36`).**
  - Root (`NozzleCastApplication`, `MainActivity`): Application-scoped dependency graph, 5-tab
    `NavigationBar` (`monitor`, `prints`, `scan`, `inventory`, `settings`), detail routes
    (`printer/{printerId}`, `camera/{printerId}`, `notifications`), and notification tap
    deep-linking via `NotificationHelper.EXTRA_OPEN_ROUTE` / `EXTRA_OPEN_PRINTER_ID`.
  - `notifications`: `UnifiedPushManager`, `UnifiedPushReceiver`, `NotificationHelper`, `AlertSyncWorker`.
  - `scan`: `LabelImageAnalyzer`, `NfcSpoolReader`.
  - `storage`: `TinkEncryptedCredentialStore`, `FileAlertPersistence`, `FileLookupCacheStorage`.
  - `ui/*`: Jetpack Compose screens and sheets (`monitor`, `prints`, `scan`, `inventory`, `settings`, `detail`, `camera`, `notifications`, `components`, `theme` including `LocalizedStrings`), backed by 16-locale Android string resources (`values`, `values-*`, `res/xml/locales_config.xml`).
- **No backend of NozzleCast's own.** Every API call goes straight to the user's Bambuddy server,
  their own self-hosted [nozzlecast-relay](https://github.com/hibikipr/nozzlecast-relay), or
  read-only public filament catalogs during scanning.
- **Zero Google Play Services hard dependencies.** One build variant serves both Google Play and
  direct GitHub APK installs (e.g., Obtainium) and works on de-Googled devices such as GrapheneOS.
- **Mock data as the zero-config state.** Without a server configured, the UI renders demo printers
  and spools immediately rather than an empty or error screen.

## Credential Storage & Local Persistence

- **Encrypted-only credential storage.** Server URL, Bambuddy API key, and relay credentials live
  only in `TinkEncryptedCredentialStore`: Jetpack DataStore (`nozzlecast_credentials.pb`) stored in
  `context.noBackupFilesDir`, encrypted with Google Tink `AES256_GCM` using a master key in
  `AndroidKeyStore` (`masterKeyUri = "android-keystore://nozzlecast_master_key"`, keyset pref
  `nozzlecast_tink_keyset`). Plain `SharedPreferences` and plaintext files are never used for
  credentials, and `backup_rules.xml` / `data_extraction_rules.xml` exclude both the credential
  DataStore and Tink keyset prefs from cloud backup and device transfer (since Android Keystore
  keys do not transfer across devices).
- **Distinguish `NotFound` from `Unavailable`.** Carried over from a real iOS bug where a
  pre-unlock background launch read Keychain errors as "not configured" and wiped saved settings:
  `CredentialStore.read` returns `ReadResult.Found`, `ReadResult.NotFound`, or
  `ReadResult.Unavailable`. `TinkEncryptedCredentialStore` initializes Tink lazily and installs no
  DataStore corruption handler, so any Keystore/Direct Boot/IO failure yields `Unavailable` without
  erasing ciphertext or overwriting credentials with empty strings. Config stores re-read via
  `reloadIfStorageWasUnavailable()` when foregrounded.
- **Non-credential local persistence:**
  - `FileAlertPersistence`: persists `AlertFeedState` (history, cursors, mutes, generated
    `deviceKey`, UnifiedPush state) in `filesDir/alert_feed_state.json` and downloaded alert photos
    in `filesDir/alert_photos/` via atomic temp-file writes (`StandardCopyOption.ATOMIC_MOVE`).
  - `FileLookupCacheStorage`: caches Open Filament Database and SpoolmanDB-Community catalog
    responses in `cacheDir/filament_lookup/` via atomic temp-file writes.

## Networking & Self-Hosted LANs

- **Ktor (`OkHttp` engine) + `kotlinx.serialization`.** Dynamic user-entered base URLs across
  Bambuddy and `nozzlecast-relay`, plus public filament catalog lookups (`OfdClient` against
  `https://api.openfilamentdatabase.org/json/all.json`, `SpoolmanDbCommunityClient` against
  `https://icezaza2543.github.io/SpoolmanDB-Community/filaments.json`) and binary cover/ETag
  fetches, fit Ktor + OkHttp cleanly without Retrofit's static base-URL assumptions.
- **Homelab-friendly `network_security_config.xml`.** Permits cleartext HTTP for local LAN
  deployments (`http://192.168.x.x:8000`) and trusts `<certificates src="user" />` alongside
  system CAs for homelab private CAs.
- **HTTP 421 retry.** Mirrors iOS's retry with a fresh `HttpClient` on `421 Misdirected Request`
  when reverse proxies (nginx/openresty) reject coalesced HTTP/2 connections.
- **Foreground-only Bambuddy WebSocket stream.** While `MainActivity` is in the foreground,
  `BambuddyEventStream` mints a short-lived token via `POST /api/v1/auth/ws-token` (falling back
  to unauthenticated `/api/v1/ws` on HTTP 404), keeps `/api/v1/ws` alive with a `25 s` JSON
  `{"type":"ping"}` heartbeat, and reconnects with capped exponential backoff (`1s`–`30s`, minting
  a fresh token on every attempt). Incoming `printer_status` pushes update `AppStore` immediately
  while preserving REST-only metadata (`maintenance`, `smartPlug`, `obico`, AMS slot `spoolId`
  assignments), and `print_start`/`print_complete`/`archive_*`/`inventory_changed` events schedule
  debounced refreshes. `MainActivity.onStop()` closes the socket so background battery is never
  used for live polling.
- **Live camera via MJPEG `WebView`.** Bambuddy serves `multipart/x-mixed-replace` MJPEG
  authenticated by a short-lived stream token (`/api/v1/printers/camera/stream-token`), not HLS/DASH
  for Media3. `LiveCameraScreen` embeds `MjpegStreamWebView` rendering an `<img>` tag, and tears it
  down on `ON_PAUSE` and dispose (`stopLoading()`, `loadUrl("about:blank")`, `destroy()`, plus
  `appStore.stopLiveStream(printerId)`).
- **HMS code lookup, AI detection, and smart plugs.** `HmsCodeLookup` maps Bambuddy HMS codes to
  readable descriptions and Bambu Lab wiki troubleshooting links (`HmsWarningsSheet`).
  `BambuddyApiClient` also fetches AI/Obico status (`/api/v1/obico/printer-status`,
  `AiDetectionSheet`) and smart plug state/controls (`/api/v1/smart-plugs/{id}/control`).

## Alerts & Live Print Updates

UnifiedPush alert and live-print payloads delivered via `nozzlecast-relay` are end-to-end encrypted using RFC 8291 (`aes128gcm` + RFC 8188):

- `WebPushCrypto` generates P-256 ECDH keypairs and 16-byte `auth` secrets, validates keys, and decrypts incoming `aes128gcm` push byte payloads in pure JVM (`javax.crypto` + `java.security`), with plaintext JSON fallback for older relays.
- `WebPushKeyStore` persists the device P-256 keypair and `auth` secret through `CredentialStore` (Tink + `AndroidKeyStore`), preserving existing keys on transient `ReadResult.Unavailable`.
- `AppStore` sends `p256dh` and `auth` to `POST /unifiedpush/register` and automatically upgrades an existing unencrypted registration on launch, foreground, or relay reconfiguration.
- `UnifiedPushReceiver` passes `EXTRA_BYTES_MESSAGE` through `AppStore.handleIncomingPushBytes`, which decrypts ciphertext before JSON parsing.

- **Push-driven via UnifiedPush, never a polling Foreground Service.** Android 12+ blocks starting
  Foreground Services from the background, Android 15+ enforces a 6-hour/24h cap on `dataSync`
  foreground services, and background polling of printer state violates NozzleCast's own rules.
  Instead, `UnifiedPushManager` and `UnifiedPushReceiver` implement the standard
  `org.unifiedpush.android.*` broadcast intent contract directly (no third-party UnifiedPush client
  library dependency). Registered endpoints are sent to `nozzlecast-relay` (`v1.9.0+`) via
  `POST /unifiedpush/register` and removed via `DELETE /unifiedpush/register` (optional
  `p256dh`/`auth` fields remain reserved for future encryption, not used in v1). When active, the
  relay pushes `alert`, `print_update`, and `print_end` JSON messages directly to the distributor
  endpoint.
- **WorkManager periodic fallback.** When Bambuddy is configured and `unifiedPushEndpoint == null`,
  `NozzleCastApplication` schedules `AlertSyncWorker` (15-minute `PeriodicWorkRequest` with
  `NetworkType.CONNECTED`) to poll relay `GET /alerts` or Bambuddy `/api/v1/notifications/logs` via
  `AlertSyncEngine`, cancelling the worker as soon as UnifiedPush registers. `AlertSyncEngine` tracks
  per-source cursors, deduplicates entries, and syncs per-device mutes via `PUT /muted-alerts`.
- **Android notification channels & Android 16 Live Updates.** `NotificationHelper` defines three
  channels: `nozzlecast_alerts` (`IMPORTANCE_DEFAULT`), `nozzlecast_alerts_urgent`
  (`IMPORTANCE_HIGH`), and `nozzlecast_live_prints` (`IMPORTANCE_DEFAULT`, silent, vibration and
  badge disabled — kept above `IMPORTANCE_MIN` so Android 16 can promote Ongoing Live Updates). Live
  print notifications render with `Notification.ProgressStyle` (`android.requestPromotedOngoing`) on
  Android 16+ (API 36+) and ongoing `NotificationCompat` progress notifications on API 31–35.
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
- **PrintBuddy servers are tolerated, not supported.** The PrintBuddy fork of Bambuddy sends a
  `provider` per printer (`BambuddyPrinterDto.provider`, mapped to `Printer.isBambuProvider`; a
  missing value means Bambu). The "Re-read RFID" long-press is ignored for non-Bambu printers,
  because the slot-refresh route is Bambu-only. A 404 from `/printers/{id}/cover` is remembered per
  printer for the server connection (`AppStore.printersWithoutCover`) so it isn't re-requested on
  every refresh, and the notification then has no cover image (never the live camera snapshot).
  There is no SpoolBuddy or queue "Start now" UI on Android, so nothing else needs hiding.
- **AMS drying (Bambuddy 1.4), gated like pause and stop.** Dry/Stop buttons show on a unit that
  reports humidity, is an AMS HT or is a rack unit, only for a Bambu printer whose server reports
  Developer LAN mode on (`AppStore.canControlDrying`), because drying is an MQTT command. `DryingSheet`
  starts from the server's `drying-plan` (temperature, hours, filament) and the server's `detail`
  text is shown on a 400/409 refusal. Untested on hardware, same as iOS.
- **Multi-model queue jobs (Bambuddy 1.4.1).** `extra_target_models` is decoded and a job queued for
  several models reads "Any X1C / P1S" (`BambuddyMapper.anyModelsLabel`); older servers keep one model.
- **A scanned spool label opens a read-only spool card.** `nozzlecast://spool/<id>` (the QR on labels
  the iOS app prints) is parsed by `SpoolDeepLink`, from the system Camera through the `MainActivity`
  intent filter or from the in-app barcode scanner, which must not send it to a catalog lookup. The
  card (`SpoolCardSheet`) shows stock and location, with reorder, assign and move actions and Edit one
  tap away. An empty spool leads with archive and reorder, and assigning it is demoted. `SlotSuggestion`
  offers the loaded, unassigned slot whose material family and colour (RGB distance up to 60) match, and
  assigning always asks first because Bambuddy then pushes filament settings to the printer.
- **`Spool.material` is a raw `String`.** Bambuddy accepts arbitrary material strings, so
  `FilamentMaterial` is only a coarse helper, never the source of truth.
- **Bambuddy 1.3.0 queue holds & per-print verdicts.** `QueueStartFilamentHoldException` parses
  409 `unmatched_filament` / `insufficient_filament` responses (`Print Anyway`), and
  `PrintRecord.markingVerdictEligibility` follows `deleted_archive_ids != null` for per-print
  verdict eligibility.
- **Direct MIFARE Classic NFC + bundled ML Kit (v1).** v1 omits Home Screen widgets and SpoolBuddy
  WebSocket mode in favor of:
  - `core/scan`: `FilamentCode`, `FilamentLabelReader`, `FilamentTitleParser`,
    `FilamentDatabaseClients`, and `BambuRfidParser` (HKDF-SHA256 16-sector Key A derivation from
    the tag UID using Bambu's salt + `"RFID-A\0"` context, parsing blocks `1, 2, 4, 5, 6, 9, 16`).
  - `app/scan` & `app/ui/scan`: `CameraScannerPreview` (CameraX `1.4.2`), `LabelImageAnalyzer`
    (bundled on-device ML Kit `barcode-scanning:17.3.0` and `text-recognition:16.0.1` — zero Play
    Services required), and `NfcSpoolReader` (direct Android `MifareClassic` reading with fallback to
    `GenericTag` UID-only linking via `AppStore.linkTag`).
  - **An NFC scan checks inventory before offering to add.** `Spool` keeps the server's `tag_uid`
    and `tray_uuid`, and `SpoolTagMatcher` compares a scanned tag against `AppStore.state` (tray
    UUID or tag UID, ignoring case and separators; all-zero identifiers never match; active spools
    win over archived ones). A match shows the existing spool instead of the add form, so a second
    scan doesn't create a duplicate; "Add as New Spool Anyway" keeps reused tags workable. The
    lookup is local to the already-loaded inventory and makes no extra request.
- **Weighing a spool uses Bambuddy's arithmetic.** The spool forms show Bambuddy's linked pair:
  "Remaining" (filament left = `label_weight` − `weight_used`) and "Measured Weight" (the scale
  reading, i.e. remaining + `core_weight`, the empty spool). Typing either fills the other via
  `MeasuredWeight`, clamped to `0..label_weight`. Editing a spool reads both in from the server
  (`Spool.usedWeightGrams` / `coreWeightGrams`) and sends `weight_used` on the `PATCH` only when
  the remaining amount actually changed, so ordinary edits never touch it. The add forms (Add
  Spool sheet and the scan review form) share the same `MeasuredWeightField` and also let the
  user set the empty spool weight (250 g, Bambuddy's default, unless a scan supplies one); both
  go out on the spool `POST`. Changing the empty spool weight holds fixed whichever of the pair was
  typed last: a typed Measured Weight (a real scale reading) stays and Remaining is recomputed,
  otherwise Measured Weight follows Remaining. The pair only appears when Bambuddy tracks `core_weight` (built-in
  inventory; never Spoolman). `WeightUnit` (g default, oz) only affects typing and display —
  everything stored or sent stays in grams — and is remembered by `WeightUnitPreferences`. The
  unit sits inside each weight field (`WeightTextField`); tapping it switches all of them and
  converts what is already typed.
- **Scan mode.** The Scan screen reopens on the add type (barcode, label, NFC, manual) last
  picked in its segmented control, remembered by `ScanModePreferences`. Only an explicit pick is
  saved; the screen's own fallbacks to barcode (cancel, closing the manual form) are not.
- **Terminology.** Jobs the printer downloads from an `https://` link (MakerWorld, Handy, Studio)
  are always called **"HTTPS-dispatched prints"** in code, comments, logs, PRs, and UI text —
  never "cloud prints".

- **Label printing (NIIMBOT D110 / D110_M).** The protocol, image encoder, print session and label layout live in
  `:core` (`core/niimbot`, pure Kotlin, ported from the iOS app's `NiimbotLabel` package, itself a port of
  niimbluelib by MultiMote, MIT). The session talks to a `NiimbotLink`; `NiimbotBleClient` (app) is the BLE
  implementation, opened per print and closed after. `SpoolLabelRenderer` draws the layout with the bundled
  Barlow Semi Condensed fonts (SIL OFL; Bold material line, SemiBold brand and ID, Medium colour name; text slots weighted 0.27/0.39/0.34/0.24 so the material line leads) and a zxing-core QR, thresholded to 1-bit at 124. The QR encodes `nozzlecast://spool/<id>`.
  The saved printer and label settings are plain preferences (not credentials). Untested on real hardware from CI.
- **KATASYMBOL E11 labels.** `core/katasymbol` ports the iOS `KatasymbolLabel` package (itself from the MIT web
  driver khromov/supvan-katasymbol-printer-web-ui): frame packets, the 4000-byte print buffers, a small
  deterministic LZMA-alone encoder (golden streams byte-match the iOS ones, which LZMA-JS decodes), status
  parsing and the print session. `KatasymbolBleClient` tries the known Supvan vendor services in order and
  traces every service it sees, because which one an E11 offers is unconfirmed. The E11 prints 11 mm of the
  tape and feeds the first and last 2 mm blank, so the design is laid out on 11 mm x (length - 4 mm) and padded.
  An iOS user confirmed E11 printing on a real printer; this Android port has not touched one.
- **Print statistics.** The Prints tab has a Stats segment that shows Bambuddy's own totals
  (`GET /api/v1/archives/stats`, and `/archives/analysis/failures` for failure reasons) instead of computing any
  from the paged history. Ranges are calendar days in the device's time zone (`date_from`, `date_to`, `tz`); All
  time sends no dates for the totals and `days=36500` for the failure analysis. The totals show as soon as they
  arrive because the failure breakdown can take about 30 s on a large history, and a failure there only hides
  that card. Cost is a bare number (Bambuddy doesn't expose its currency). Needs `stats:read`.
- **Stats activity and energy** (iOS PRs 225, 228). The Stats segment also loads `GET /archives/slim` alongside the
  totals and draws stacked bars of prints per day (per month for all-time ranges over 90 days) plus a calendar
  heatmap, both from `DailyPrintActivity`. All time starts at the first print, capped at five years back, instead
  of a fixed 90 days. An Energy card (kWh, energy cost, a "still warming up" note) and a Printer wear cost row show
  when the server reports them. A failed slim request just leaves the activity card out. Outcomes are a Canvas donut
  with a legend.
- **Queue To Do, nested locations, HMS links** (iOS PR 224). The Queue segment opens with a "Needs action" card from
  `GET /queue/todo` (Bambuddy 1.4+; a failure just hides it) with Mark plate clear and Start shortcuts. Spool locations
  resolve to their full path and Inventory gets a location filter that includes a location's children
  (`StorageLocationHierarchy`, Bambuddy 1.4.2+; flat servers show one level). Notification rows link HMS codes in their
  text to the Bambu wiki. There is still no location picker in the spool editor.
- **Timelapse, reprint, Library** (iOS PRs 224, 225). History rows with an archived timelapse open it in a full-screen
  `VideoView` (platform player, no media library): the file is downloaded once to `cacheDir/timelapses` with a
  three-minute transfer timeout, and its container is sniffed from the magic bytes. "Reprint" opens a sheet that reads
  the 3MF's filament requirements, pre-maps them to the target printer's loaded trays (`ReprintAmsMatcher`, same family
  then nearest colour) and posts `POST /queue/` (queue next, add to end or stage only). A new Library segment browses
  the server's file manager and Projects and prints a file through the same sheet. Not ported: uploading files and the
  MakerWorld URL import (no share target or file-picker flow yet).
- **Wall Mode and server label printing** (iOS PR 225). `WallModeDialog` is a full-screen dialog opened from the Monitor
  top bar: a tile per printer (progress ring, ETA, layer, temperatures, light and pause buttons), the queue's next job
  and To Do count, refreshed every 10 s with `FLAG_KEEP_SCREEN_ON` on the dialog window only while it is open. Unlike
  iOS the tiles have no live camera. The label sheet has a third printer kind, "Bambuddy server (Brother QL)": the
  server renders and prints (`POST /inventory/labels/print`, or `/spoolman/labels/print`), the app polls the job for up to
  30 s, and `GET /settings/ui-flags` says whether a printer and which tape are configured. There is no Bluetooth,
  preview or density on that path.
- **Spool search** matches Bambuddy's inventory search fields (id, material, subtype, brand, colour, note,
  slicer filament, storage, material number, suppliers); `#48` is an exact id lookup (`Spool.matchesSearch`).
- **Spool Printers section** (spool card and edit sheet). Shows what Bambuddy pairs a spool with per printer: K
  profiles (read-only, one per hotend) and slicer presets per printer MODEL and nozzle size (an empty size is "any
  nozzle"). Both PUTs replace the whole set, so `AppStore.editSpoolPresetRows` re-reads the rows, edits them with
  `SpoolPresetCatalog` and sends every row back. The picker merges `GET /cloud/settings` (401 when the server isn't
  signed in to Bambu Cloud), `GET /local-presets/` and `GET /cloud/builtin-filaments`, and names a source it
  couldn't read. A new row is saved at the size in the preset's name, else 0.4 mm. The routes follow the inventory
  backend (`/api/v1/inventory` or `/api/v1/spoolman/inventory`). The section is hidden for demo data and draws a
  spinner while loading.
- **Barcode lookup through Bambuddy** (Bambuddy 1.4.0+). After the Open Filament Database and SpoolmanDB-Community
  both miss a GTIN, `FilamentLookupService` asks the user's own Bambuddy for 3D Filament Profiles
  (`GET /api/v1/threedfp/lookup`, then `/filaments/{id}` for weight and temperatures). The token stays on the
  server. It runs last because the free plan allows 100 requests a month. 404 and 405 mean "not offered" (older
  Bambuddy or PrintBuddy) and read as no match; 409 (not connected), 403 (key lacks cloud access) and 429 (monthly
  limit used) are explained on the review screen.
- **Speed profiles and Skip objects** (iOS PR 225). `status.speed_level` (1 Silent to 4 Ludicrous) drives a
  speed row on the printer detail, set through `POST /printers/{id}/print-speed?mode=`; both it and skipping need
  Developer LAN mode, so they are disabled without it. While a job runs with more than one printable object,
  a Skip objects sheet lists `GET /printers/{id}/print/objects` and submits `POST .../print/skip-objects`. Unlike
  iOS it is a checklist, not a top-down plate picture with pins.
- **Relay-backed job control.** When the configured `nozzlecast-relay` answers `GET /control/status` with
  `enabled` and `reachable`, `AppStore` keeps the advertised actions and the printers it controls
  (`RelayControlClient`, matched by normalised printer name, id or serial). A printer without Developer LAN mode
  can then pause, resume and stop through `POST /control/:printerID/:action`, which keeps Bambu printers in Cloud
  Mode. Only those three job controls route this way: Home Axes, AMS drying, RFID re-reads and AMS slot
  assignment stay gated on Developer LAN mode. A 404 means an older relay (control unavailable); an unreadable
  or failed status keeps the last known answer. The relay's own error text is shown when a command fails. The
  relay side lives on `feat/relay-printer-control` in nozzlecast-relay and may not be merged yet; unverified
  against a real bridge.
