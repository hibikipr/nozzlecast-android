# Contributing

NozzleCast for Android is a companion app for one specific stack — a self-hosted
[Bambuddy](https://github.com/karliky/bambuddy) server, optionally with push and covers delivered
through [nozzlecast-relay](https://github.com/hibikipr/nozzlecast-relay). It's shared publicly in
case it's useful to others running the same setup, so PRs that add config surface or backends this
project doesn't target are likely to be declined in favor of keeping it simple — but bug fixes,
docs improvements, and features that fit the existing scope are welcome.

For anything bigger than a small fix, open an issue first so we can agree on the approach before
you spend time on it.

Everyone participating is expected to follow the [Code of Conduct](CODE_OF_CONDUCT.md).

## Before you start

Read [ARCHITECTURE.md](ARCHITECTURE.md) first — it covers the `:core`/`:app` split, credential
storage rules, push/notification flow, and the reasoning behind the app's design decisions
(including deliberate non-features listed in the [README](README.md#notable-non-features)).

## Setup

- JDK 17 and Android SDK 37.2 (`platforms;android-37.2`, `build-tools;36.0.0`).
- Open the project root in Android Studio or run Gradle from the CLI.
- No Bambuddy server is required to work on `:core` or the Compose shell — without one configured
  the app falls back to demo mode.

## Tests

Pure-JVM unit tests live in `:core` and require no Android emulator:

```bash
./gradlew :core:test
```

Verify the Android application compiles and packages cleanly:

```bash
./gradlew :app:assembleDebug
```

## Making a change

- Add or update unit tests in `core/src/test/` for any behavior change in models, config stores,
  API clients, alert sync, scanning/lookup, or RFID parsing.
- Keep `:core` free of Android SDK imports so `:core:test` stays pure JVM.
- Keep changes scoped: a bug fix doesn't need a refactor alongside it.
- If a change affects module boundaries, credential storage, push/Live Updates, or a documented
  design decision, update [ARCHITECTURE.md](ARCHITECTURE.md) in the same PR — it's meant to stay
  accurate, not drift from the code.
- Server URLs, API keys, and relay secrets are entered at runtime and stored only via
  `TinkEncryptedCredentialStore`. Never commit real credentials, hostnames, keystores (`*.jks`,
  `*.keystore`), `local.properties`, or `google-services.json`.

## Pull requests

- Branch from `main` and open the PR against `main`. Direct pushes to `main` are blocked.
- Describe what changed and why, and how you tested it (JVM tests, Android device/emulator, API
  level, and Bambuddy version if relevant). Screenshots help for any UI change.

## Reporting security issues

Please don't open a public issue for a vulnerability — see [SECURITY.md](SECURITY.md).

## License

By contributing, you agree that your contributions are licensed under the [MIT License](LICENSE).
