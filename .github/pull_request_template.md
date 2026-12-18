## What and why

<!-- What does this change, and why? Link the issue if there is one. -->

## How I tested it

<!-- Unit tests, device or emulator, Android version, Bambuddy version if relevant. Screenshots for UI changes. -->

## Checklist

- [ ] `./gradlew :core:test` passes (if `:core` logic changed)
- [ ] `./gradlew :app:assembleDebug` succeeds
- [ ] `ARCHITECTURE.md` updated if this changes design decisions, storage, or push flow
- [ ] No credentials, hostnames, API keys, keystores, or `local.properties` committed
- [ ] Jobs the printer downloads from an https:// link are called "HTTPS-dispatched prints", never "cloud prints"
