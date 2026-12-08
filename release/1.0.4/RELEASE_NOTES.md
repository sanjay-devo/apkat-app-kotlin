# Apkat for Android 1.0.4 (versionCode 5)

Signed release build of `com.apkat.app`, connected to the Apkat admin dashboard
(Firebase project `apkat-app`, Realtime Database `https://apkat-app-default-rtdb.firebaseio.com`,
root `/deviceManagement`). Firebase reliability release; no UI, database-path or rules changes.

## Files

| File | Size | Use |
|---|---|---|
| `apkat-app-1.0.4.apk` | 2,723,964 bytes (2.6 MiB) | Direct install (sideload / `adb install -r`) |
| `apkat-app-1.0.4.aab` | 4,348,718 bytes (4.1 MiB) | Google Play upload (Android App Bundle) |
| `SHA256SUMS.txt` | | SHA-256 checksums of both files (`sha256sum -c SHA256SUMS.txt`) |

## Signing certificate (public, same key as 1.0.1, 1.0.2 and 1.0.3)

- Alias: `apkat-release` · RSA 2048 · SHA256withRSA
- **SHA-256:** `24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25`
- APK signature scheme: v2 (minSdk 24); AAB: JAR-signed with the same key.

The key is unchanged, so 1.0.4 installs over earlier versions as an update (`adb install -r`), and
the Firebase fingerprints already registered stay valid.
Verify: `apksigner verify --print-certs apkat-app-1.0.4.apk`.

## Changes since 1.0.3

**Durable offline writes**
- Realtime Database disk persistence is enabled before the first database reference is created.
  Writes made offline or on a weak connection (terms/profile on first run, permission and consent
  changes) survive process death and are replayed after reconnecting.

**Timeouts**
- The bounded wait for a server acknowledgement is raised from 15 s to 30 s.
- A timeout is no longer presented as a failed change: the message now says the change may still be
  syncing and asks the user to check the screen before trying again. Non-idempotent history writes
  are not blindly retried.

**Tests and docs**
- `AppErrorTest` extended with the timeout message check (13 unit tests total).
- README: new "Firebase reliability (1.0.4)" section.

## Verified for this release

- `./gradlew testDebugUnitTest`: 13 tests (ContractTest 9, AppErrorTest 4), 0 failures
- `./gradlew lintDebug`: 0 errors, 42 warnings (36 GradleDependency, 3 AndroidGradlePluginVersion,
  3 ObsoleteLintCustomCheck from libraries; dependencies intentionally not upgraded)
- `./gradlew assembleDebug assembleRelease bundleRelease`: success
- `apksigner verify`: v2 verified, 1 signer, certificate SHA-256 matches previous releases
- `aapt2 dump badging`: `versionCode='5' versionName='1.0.4'`
- `jarsigner -verify` on the AAB: verified, same certificate

## Requires

- Current dashboard rules from `apkat-app-dashboard` (unchanged since 1.0.3).
- Anonymous provider enabled in Firebase Authentication.

## Not verifiable in CI (test on a real device)

Offline write replay after app restart, first-launch anonymous sign-in and onboarding, runtime
permission dialogs, FCM push, presence/onDisconnect and Stop all sharing against the live Firebase
project.
