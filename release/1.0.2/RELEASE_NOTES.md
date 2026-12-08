# Apkat for Android 1.0.2 (versionCode 3)

Signed release build of `com.apkat.app`, connected to the Apkat admin dashboard
(Firebase project `apkat-app`, Realtime Database `https://apkat-app-default-rtdb.firebaseio.com`,
root `/deviceManagement`).

## Files

| File | Size | Use |
|---|---|---|
| `apkat-app-1.0.2.apk` | 2,723,972 bytes (2.6 MiB) | Direct install (sideload / `adb install -r`) |
| `apkat-app-1.0.2.aab` | 4,322,376 bytes (4.1 MiB) | Google Play upload (Android App Bundle) |
| `SHA256SUMS.txt` | | SHA-256 checksums of both files (`sha256sum -c SHA256SUMS.txt`) |

## Signing certificate (public, same key as 1.0.1)

- Alias: `apkat-release` · RSA 2048 · SHA256withRSA · valid until 2054-04-25
- Subject: `CN=Sanjay Kumar Vaishya, O=Apkat, C=IN`
- **SHA-1:** `65:BD:3D:F8:F3:A6:4B:AF:86:72:83:81:BF:54:73:5A:A3:B6:C0:3C`
- **SHA-256:** `24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25`
- APK signature scheme: v2 (minSdk 24); AAB: JAR-signed with the same key.

Because the key is unchanged, 1.0.2 installs over 1.0.1 as an update (`adb install -r`).
Verify: `apksigner verify --print-certs apkat-app-1.0.2.apk`.

## Changes since 1.0.1

**Login and sign-up removed.**
- The sign-in, sign-up and password-reset screens are gone. On first launch the app signs in
  silently with **Firebase Anonymous Authentication** (`signInAnonymously()`), and Firebase keeps
  that session on the device. The anonymous Auth UID is the user ID, so the dashboard's Security
  Rules (`auth.uid === $uid`) work unchanged; no rule changes are needed.
- If the anonymous sign-in fails (offline, or the Anonymous provider is disabled in Firebase), the
  app shows a "Can't start Apkat" screen with **Try again**. It never shows a login form.
- First run is unchanged otherwise: terms → profile. Only **Full name** is required; **Phone** and
  **Email** are optional (email is never required anywhere). The profile is edited any time in
  **Settings → Profile**.
- **Sign out** is removed (from Settings and from the terms/profile screens): there is no account
  to sign out of. Settings → Account now shows "Anonymous · this device", the User ID and the app
  version.
- **Delete account** asks for no password. It deletes `users/{uid}` and `commands/{uid}`, then the
  anonymous Auth user, and the app starts again from the terms screen with a fresh anonymous UID.
- If Firebase reports the anonymous account deleted or disabled, the app drops the local session
  and starts a fresh anonymous one.

**Unchanged:** Home, the two-tab bottom bar, long-press Settings for 0.9 s → Advanced settings,
permissions, data sharing, admin requests (commands), presence, FCM, background sync and theme.

**Limitation:** uninstalling the app or clearing its data discards the anonymous session; the next
launch creates a new UID, i.e. a new user record in the dashboard (delete the old one there if
needed). Devices that were signed in with Email/Password on 1.0.1 keep that session (same UID)
after updating.

## Firebase (manual, required)

1. Firebase console → project `apkat-app` → **Authentication → Sign-in method → Anonymous →
   Enable**. Keep Email/Password enabled for dashboard admins.
2. The SHA-1/SHA-256 above are the same as 1.0.1; if they are already on the Android app
   `com.apkat.app`, nothing else is needed.
3. No Realtime Database rules change is required.

## Build

JDK 17, Android SDK platform 34 / build-tools 34.0.0, Gradle 8.7 (wrapper), AGP 8.5.2, Kotlin 2.0.21.
R8 minification and resource shrinking on. `./gradlew :app:testReleaseUnitTest` (9 tests, all
passing), `:app:assembleRelease`, `:app:bundleRelease`.
