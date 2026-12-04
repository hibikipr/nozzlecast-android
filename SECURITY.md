# Security Policy

## Reporting a vulnerability

Please report security issues privately through GitHub's
[private vulnerability reporting](https://github.com/hibikipr/nozzlecast-android/security/advisories/new)
rather than opening a public issue.

Include what you found, how to reproduce it, and which app version it affects. You should get an
acknowledgement within a few days.

## Scope

NozzleCast talks only to servers you configure — your own Bambuddy server and, optionally, your own
[nozzlecast-relay](https://github.com/hibikipr/nozzlecast-relay) or UnifiedPush distributor. For
spool scanning and help links, it also performs read-only lookups against public filament catalogs
(Open Filament Database and SpoolmanDB-Community) and opens Bambu Lab's public wiki in the browser.
Issues in the app itself are in scope, for example:

- API keys, server URLs, or relay secrets leaking out of encrypted storage (into logs,
  `SharedPreferences`, plaintext files, Android backups, or notifications).
- The app trusting data from a server, NFC tag, or push payload in an unsafe way.

Vulnerabilities in Bambuddy or UnifiedPush distributors themselves should be reported to those
projects. For the push/cover relay, see
[nozzlecast-relay](https://github.com/hibikipr/nozzlecast-relay).

## Supported versions

Only the latest release on `main` receives fixes.
