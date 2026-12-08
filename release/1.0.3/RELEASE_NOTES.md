# Apkat for Android 1.0.3 (versionCode 4)

Signed release build of `com.apkat.app`, connected to the Apkat admin dashboard
(Firebase project `apkat-app`, Realtime Database `https://apkat-app-default-rtdb.firebaseio.com`,
root `/deviceManagement`). Reliability and privacy fix release; no UI or database-path changes.

## Files

| File | Size | Use |
|---|---|---|
| `apkat-app-1.0.3.apk` | 2,707,580 bytes (2.6 MiB) | Direct install (sideload / `adb install -r`) |
| `apkat-app-1.0.3.aab` | 4,322,717 bytes (4.1 MiB) | Google Play upload (Android App Bundle) |
| `SHA256SUMS.txt` | | SHA-256 checksums of both files (`sha256sum -c SHA256SUMS.txt`) |

## Signing certificate (public, same key as 1.0.1 and 1.0.2)

- Alias: `apkat-release` · RSA 2048 · SHA256withRSA · valid until 2054-04-25
- **SHA-1:** `65:BD:3D:F8:F3:A6:4B:AF:86:72:83:81:BF:54:73:5A:A3:B6:C0:3C`
- **SHA-256:** `24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25`
- APK signature scheme: v2 (minSdk 24); AAB: JAR-signed with the same key.

The key is unchanged, so 1.0.3 installs over 1.0.1/1.0.2 as an update (`adb install -r`), and the
Firebase fingerprints already registered stay valid. Verify: `apksigner verify --print-certs apkat-app-1.0.3.apk`.

## Changes since 1.0.2

**Firebase atomic updates and history consistency**
- Permission status, consent and their `PERMISSION_CHANGE` / `CONSENT_CHANGE` history entry are
  written in one multi-location update (a status can no longer exist without its history entry);
  duplicate consent writes are skipped.
- Telemetry consent, its `TELEMETRY_CONSENT_CHANGE` history entry and, on withdrawal, the telemetry
  erasure are now one atomic update.
- First device registration writes the device record and its `DEVICE_REGISTERED` history entry in
  one atomic update.
- In-app account deletion removes `users/{uid}` and `commands/{uid}` in one atomic delete, so a
  failure never leaves half an account; if it fails, the session and background sync resume.

**Consent management / Stop all sharing**
- Turning telemetry categories on/off and **Stop all sharing** now decide on the consent value read
  from the server instead of a possibly stale cached value. Stop all sharing can no longer leave
  telemetry consent granted on the server when the cache was not loaded yet.

**Timeout, offline, retry and lifecycle handling**
- Coroutine cancellation (screen closed, WorkManager stopping the sync) is no longer turned into a
  "Something went wrong" error or a failed sync record; it propagates as cancellation.
- Network/timeout errors wrapped by Firebase are classified correctly (Offline vs Timeout), and
  `TimeoutCancellationException` is detected by type.

**Other**
- Lint: false-positive `StaticFieldLeak` on the overlay preview (it only holds an
  application-context view) is suppressed with a reason.
- New unit tests: `AppErrorTest` (error classification). 12 unit tests total, all passing.

## Verified for this release

- `./gradlew testDebugUnitTest` — 12 tests, 0 failures
- `./gradlew lintDebug` — 0 errors (remaining warnings are "newer dependency/AGP version
  available" notices only; dependencies were intentionally not upgraded in a fix release)
- `./gradlew assembleDebug assembleRelease bundleRelease` — success; release APK/AAB signed with
  the existing key (fingerprint checked with `apksigner` / `keytool`)
- Dashboard Security Rules contract tests (`apkat-app-dashboard`: `npm run test:rules`, Database
  Emulator) — 10/10 passing, replaying this version's writes.

## Requires

- Dashboard rules from `apkat-app-dashboard` (unchanged paths; the 1.0.3 rules only additionally
  allow the owner to delete `sharedData/{moduleId}` after withdrawal). 1.0.3 works with the 1.0.2
  rules too.
- Anonymous provider enabled in Firebase Authentication (as for 1.0.2).

## Not verifiable in CI (test on a real device)

First-launch anonymous sign-in, terms → profile onboarding, runtime permission dialogs, FCM push,
presence/onDisconnect and Stop all sharing against the live Firebase project.
