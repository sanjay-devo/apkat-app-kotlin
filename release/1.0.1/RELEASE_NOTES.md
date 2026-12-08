# Apkat for Android 1.0.1 (versionCode 2)

Signed release build of `com.apkat.app`, connected to the Apkat admin dashboard
(Firebase project `apkat-app`, Realtime Database `https://apkat-app-default-rtdb.firebaseio.com`,
root `/deviceManagement`).

## Files

| File | Size | Use |
|---|---|---|
| `apkat-app-1.0.1.apk` | 2,723,968 bytes (2.6 MiB) | Direct install (sideload / `adb install -r`) |
| `apkat-app-1.0.1.aab` | 4,339,554 bytes (4.1 MiB) | Google Play upload (Android App Bundle) |
| `SHA256SUMS.txt` | | SHA-256 checksums of both files (`sha256sum -c SHA256SUMS.txt`) |

## Signing certificate (public)

- Alias: `apkat-release` · RSA 2048 · SHA256withRSA · valid until 2054-04-25
- Subject: `CN=Sanjay Kumar Vaishya, O=Apkat, C=IN`
- **SHA-1:** `65:BD:3D:F8:F3:A6:4B:AF:86:72:83:81:BF:54:73:5A:A3:B6:C0:3C`
- **SHA-256:** `24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25`
- APK signature scheme: v2 (minSdk 24, so v1 is not required); AAB: JAR-signed with the same key.

Verify: `apksigner verify --print-certs apkat-app-1.0.1.apk`.

**Firebase (manual):** Firebase console → project `apkat-app` → Project settings → *Your apps* →
Android app `com.apkat.app` → *Add fingerprint* → add the SHA-1 and SHA-256 above. If the app is
published with Play App Signing, add Play's *App signing key* fingerprints as well.

## Changes since 1.0.0

- Version bumped to 1.0.1 (versionCode 2).
- Admin commands of type `REQUEST_DATA_SHARING` (added to the dashboard contract) are now
  recognised. The app shows a separate data-sharing request, records Agree/Decline as
  `USER_APPROVED` / `USER_DENIED`, never opens an Android permission dialog for it and never changes
  permission consent. This version uploads no data-sharing module data (`sharedData`).
- `app/google-services.json` (project `apkat-app`) is now committed, so the repository builds a
  Firebase-connected app out of the box.
- The contract unit test also checks the command status and command type enums against the
  dashboard's `js/services/paths.js`.

## Build

JDK 17, Android SDK platform 34 / build-tools 34.0.0, Gradle 8.7 (wrapper), AGP 8.5.2, Kotlin 2.0.21.
R8 minification and resource shrinking on. `./gradlew :app:testReleaseUnitTest` (8 tests, all
passing), `:app:assembleRelease`, `:app:bundleRelease`.
