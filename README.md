# Apkat for Android

Apkat is the native Android client for the **Apkat admin dashboard** (Firebase project `apkat-app`).
It registers the device user's device, reports the **real** Android status of the permissions the
admin defines in the live Permission Registry, records the user's consent, handles admin requests
(commands) transparently, and shares optional device health data **only** with explicit opt-in.
It follows the dashboard's integration contract (`docs/ANDROID_INTEGRATION.md` in the dashboard
repo) exactly, so it works with the deployed Security Rules with **no backend changes**.

- Kotlin 2.0.21 · Jetpack Compose + Material 3 · MVVM (ViewModel + StateFlow + Coroutines) · Repository pattern
- Firebase BoM 33.7.0: Auth, Realtime Database, Cloud Messaging
- WorkManager background sync · DataStore · lightweight manual DI (`AppContainer`)
- minSdk 24 · target/compile SDK 34 · AGP 8.5.2 · Gradle 8.7 · JDK 17
- Package / applicationId: `com.apkat.app`

## What the user sees

- **No login or sign-up screen** (from 1.0.2). On first launch the app signs in silently with **Firebase Anonymous Authentication** (`signInAnonymously()`); Firebase keeps that session on the device. The anonymous Auth UID is the user ID everywhere, so the dashboard's Security Rules (`auth.uid === $uid`) work unchanged. If the anonymous sign-in fails (offline, or the Anonymous provider is disabled), the app shows a "Can't start Apkat" screen with **Try again**, never a login form.
- **Terms → profile** on first use (terms version `2026-01` is written to `consent/`). Only Full name is required; Phone and Email are optional. No permission is requested at launch.
- **Home**: "Apkat" and "Coming Soon". A small "Sharing on" indicator appears only while optional data sharing is on.
- **Bottom navigation**: exactly two tabs, Home and Settings (64 dp, state preserved per tab).
  - Tap **Settings** → profile (Full name, Email (optional), Phone (optional), validated, saves with loading/success states), account info (Anonymous · User ID · app version), delete account. There is no sign-out (there is no account to sign out of).
  - **Long-press Settings for 0.9 s** → **Advanced settings** (haptic feedback; TalkBack exposes it as a named long-click action):
    Permission management · Data sharing management · Activity history · Device information · Synchronization status · App information.
- **Admin requests** appear as a dialog over any screen, explaining exactly what will happen.

## Architecture

```
app/src/main/java/com/apkat/app/
  ApkatApp.kt, AppContainer.kt (manual DI), MainActivity.kt
  data/firebase/       Db (contract paths), ServerClock, PresenceManager (onDisconnect), ConnectionManager, Flow/await helpers
  data/models/         Parsers: validating, length-capping snapshot parsers (untrusted input)
  data/repository/     Auth, User (profile/device/consent/FCM/deletion), Registry, PermissionReport,
                       Telemetry, Command, History, AppConfig (min version), LocalStore (DataStore)
  domain/models/       Contract enums (mirror of js/services/paths.js), domain models, data-sharing categories
  domain/usecases/     PermissionHandlers (real checkers + official requesters), ReportPermissionStatuses,
                       FeatureController, DataSharingManager, SessionCoordinator, SyncNow, AccountUseCases
  presentation/        navigation (gate, scaffold, 2-tab bar with long-press), theme, components,
                       home, settings, advanced, permissions, data_sharing, device_info, auth, commands, activity
  services/notification  PushService (FCM), NotificationHelper (5 channels), DeepLinks (apkat://)
  services/synchronization  SyncScheduler, BootReceiver, workers/SyncWorker
  services/system      ApkatDeviceAdminReceiver, ApkatAccessibilityService (reads nothing), OverlayController
  utils/               AppError, SafeLog, Validators, DeviceInfoProvider, NetworkMonitor, formatters
```

`SessionCoordinator` owns everything that runs while a registered user has the app open: presence,
the live registry and status reporting, command delivery, feature flags, telemetry-consent
reconciliation and the FCM token. The Realtime Database connection is kept only while the app is in
the foreground or a short background job (sync, FCM message) needs it. There is **no persistent
background service**.

## Firebase reliability (1.0.4)

Realtime Database disk persistence is enabled before the app creates its first database reference.
Offline writes are retained and replayed after reconnection, including after the app process is
restarted. A slow server acknowledgement is not proof that a write was rejected: the app now waits
up to 30 seconds and tells the user that a timed-out change may still be syncing. Users should
reopen/refresh the relevant screen and verify its state before repeating an action; non-idempotent
history writes must not be blindly retried.

## How the contract maps to the dashboard

| Contract section | Implementation |
|---|---|
| §0 `Db` object | `data/firebase/Db.kt` (URL `https://apkat-app-default-rtdb.firebaseio.com`, root `deviceManagement`) |
| §1 Auth | `AuthRepository`: silent Firebase Anonymous Auth (`ensureSignedIn()`); anonymous UID is the key; no admin sign-in, no admin credentials |
| §2 Registration | `UserRepository.saveProfile` (createdAt only if absent) and `registerDevice` (device leaf keys on every app start; the first time, `registeredAt` and the `DEVICE_REGISTERED` history entry are written in the same atomic multi-location update); terms → `consent/termsAcceptedAt`, `privacyPolicyVersion = "2026-01"`; `deviceId` = app-generated UUID in DataStore |
| §3 Presence | `PresenceManager`: `.info/connected` + `onDisconnect`, `lastActive` heartbeat every 5 min, offline on background, session reset and account deletion |
| §4 Registry | `RegistryRepository.observe()`; entries with `enabled && !archived && minSdk ≤ SDK ≤ maxSdk`, ordered by `displayOrder`; `PermissionHandlers` maps each entry (by `androidPermission`/`permissionType`) to a checker and requester; no handler or wrong SDK → `UNAVAILABLE` |
| §5 Reporting | `ReportPermissionStatusesUseCase`: on start, resume, after each request and on registry change; writes only on change; leaf keys `deviceStatus/consent/updatedAt/reportedBy` and their `PERMISSION_CHANGE` / `CONSENT_CHANGE` history entry in one atomic `updateChildren`; `featureEnabled` read-only via `FeatureController` |
| §6 Telemetry | `DataSharingManager` + `TelemetryRepository`: consent and its `TELEMETRY_CONSENT_CHANGE` history entry written atomically (on withdrawal the telemetry erasure is in the same update), telemetry uploaded in a separate call only while granted; consent decisions use the server's value, not a cached one |
| §7–8 Commands | `CommandRepository` listens to `PENDING` and `DELIVERED`; on receipt expire (if `expiresAt ≤ serverNow`) or mark delivered; `CommandHost` shows rationale; `respond(approved)`; then real re-check and report |
| §9 FCM | `PushService`: token → `device/fcmToken`; data message `{commandId}` → read from DB, deliver/expire, generic notification with deep link |
| §10 Min version, deletion | `systemSettings/public/minAppVersionCode` gate; in-app deletion of `users/{uid}` + `commands/{uid}` in one atomic multi-location delete, then `currentUser.delete()` and a fresh anonymous session |

See `docs/FIREBASE_RULES_RECOMMENDATIONS.md` for a write-by-write mapping to `database.rules.json`, and `SECURITY.md` for the no-collection guarantees.

### Permission handling (real OS APIs only)

| Registry `androidPermission` / type | Status check | Request |
|---|---|---|
| RUNTIME (declared in the manifest, dangerous, exists on this SDK) | `ContextCompat.checkSelfPermission`; `isPermissionRevokedByPolicy` → restricted; "permanently denied" from `shouldShowRequestPermissionRationale` after a denial | `ActivityResultContracts.RequestPermission` (fine location on 12+: `RequestMultiplePermissions` with coarse, as Android requires); permanently denied → App settings |
| `ACCESS_BACKGROUND_LOCATION` | as runtime | only after foreground location is granted |
| `POST_NOTIFICATIONS` below Android 13 | `NotificationManagerCompat.areNotificationsEnabled` | app notification settings |
| `SYSTEM_ALERT_WINDOW` | `Settings.canDrawOverlays` | `ACTION_MANAGE_OVERLAY_PERMISSION` |
| `MANAGE_EXTERNAL_STORAGE` (API 30+) | `Environment.isExternalStorageManager` | `ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION` |
| `PACKAGE_USAGE_STATS` | `AppOpsManager` `OPSTR_GET_USAGE_STATS` | `ACTION_USAGE_ACCESS_SETTINGS` |
| `BIND_ACCESSIBILITY_SERVICE` | enabled accessibility services contain `ApkatAccessibilityService` | `ACTION_ACCESSIBILITY_SETTINGS` |
| `BIND_DEVICE_ADMIN` / DEVICE_ADMIN | `DevicePolicyManager.isAdminActive` | `DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN` |
| anything else, missing hardware, or outside min/maxSdk | — | reported `UNAVAILABLE` |

Every request is preceded by an in-app rationale and is started only by the user. Statuses are
re-checked on resume (returning from Settings). Turning a permission off uses
`revokeSelfPermissionsOnKill` (Android 13+), `removeActiveAdmin`, `AccessibilityService.disableSelf`,
or the matching Settings screen.

**Adding a permission to the registry**: a new RUNTIME entry works without code changes if its
permission is declared in `AndroidManifest.xml`. A permission not declared in the manifest is
reported `UNAVAILABLE` (the registry describes permissions; it cannot add them to a shipped app).
`READ_SMS` and `READ_CALL_LOG` are intentionally **not** declared (Google Play restricted
permissions; the registry seeds them disabled).

## Prerequisites

- Android Studio Koala (2024.1.1) or newer, or the command line with **JDK 17** and the Android SDK (platform 34, build-tools 34).
- `app/google-services.json` for Firebase project **apkat-app** is already committed (see §1).
- Firebase Authentication with the **Anonymous** provider enabled (Firebase console → Authentication → Sign-in method → Anonymous → Enable). Email/Password stays enabled for the dashboard's admins only; the app never uses it.

### Authentication (anonymous, from 1.0.2)

- No sign-in, sign-up or password-reset UI exists in the app. `AuthRepository.ensureSignedIn()` calls `FirebaseAuth.signInAnonymously()` once when there is no session; calls are serialised so one install never creates two accounts.
- The session persists across app restarts and updates (Firebase stores it on the device).
- **Limitation:** uninstalling the app or clearing its data discards the anonymous session. The next launch creates a **new UID**, i.e. a new user record in the dashboard (the old record can be deleted there). There is no way to recover the old identity.
- If Firebase reports the anonymous account gone or disabled, the app drops the local session and starts a fresh anonymous one.
- **Delete account** (Settings) removes `users/{uid}` and `commands/{uid}`, deletes the anonymous Auth user, and starts again from the terms screen with a new UID. No password is asked.
- Users who installed 1.0.1 and signed in with Email/Password keep that session after updating to 1.0.2 (same UID, no new record); only new installs are anonymous.

## 1. Firebase config (`app/google-services.json`, committed)

`app/google-services.json` (project **apkat-app**, Android app **`com.apkat.app`**, RTDB
`https://apkat-app-default-rtdb.firebaseio.com`) is committed on purpose. It contains only public
client identifiers; access is enforced by the dashboard's Realtime Database Security Rules. To
refresh it: Firebase console → project **apkat-app** → Project settings → *Your apps* → Android app
`com.apkat.app` → download `google-services.json` into `app/`.

**Register the signing fingerprints (manual step).** Firebase console → Project settings → *Your
apps* → Android app `com.apkat.app` → *Add fingerprint*: add the release **SHA-1** and **SHA-256**
(listed in [`release/1.0.3/RELEASE_NOTES.md`](release/1.0.3/RELEASE_NOTES.md); same key as 1.0.1 and 1.0.2), plus your debug
fingerprints if you build debug APKs. If you publish on Google Play with Play App Signing, also add
the **App signing key** SHA-1/SHA-256 from Play Console → Setup → App integrity.

Get the debug fingerprint with `./gradlew signingReport` (variant `debug`), and the release one with
`keytool -list -v -keystore apkat-release.jks -alias apkat-release`.

## 2. Build

```bash
# Debug APK -> app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleDebug

# Unit tests and lint
./gradlew testDebugUnitTest lintDebug

# Release APK (signed if signing is configured, otherwise app-release-unsigned.apk)
./gradlew assembleRelease

# Play Store bundle
./gradlew bundleRelease
```

The Gradle wrapper (`gradlew`, `gradle/wrapper/gradle-wrapper.jar`, Gradle 8.7) is committed. If
your environment strips binary files, regenerate it with a local Gradle: `gradle wrapper --gradle-version 8.7`.

## 3. Sign releases

Releases (from 1.0.1) are signed with the **`apkat-release`** key (RSA 2048, valid 10000 days,
`CN=Sanjay Kumar Vaishya, O=Apkat, C=IN`). The keystore and its password are held by the owner and
are **never committed** (`*.jks`, `*.keystore` and `keystore.properties` are git-ignored). Every
future update must be signed with this same key, so keep a safe backup: losing it means the
installed app (and a Play listing) can no longer be updated.

Supply the signing config with environment variables (preferred, e.g. CI):

```bash
export APKAT_KEYSTORE_FILE=/absolute/path/to/apkat-release.jks   # absolute, or relative to the repo root
export APKAT_KEYSTORE_PASSWORD='…'
export APKAT_KEY_ALIAS=apkat-release
export APKAT_KEY_PASSWORD='…'
./gradlew :app:testReleaseUnitTest :app:assembleRelease :app:bundleRelease
```

or with a git-ignored `keystore.properties` in the repo root (`storeFile`, `storePassword`,
`keyAlias`, `keyPassword`; `storeFile` is resolved from the repo root). Values in
`keystore.properties` take precedence over the environment. Without either, `assembleRelease`
produces an unsigned `app-release-unsigned.apk`.

Outputs: `app/build/outputs/apk/release/app-release.apk` and
`app/build/outputs/bundle/release/app-release.aab`. Check the signature with
`$ANDROID_HOME/build-tools/34.0.0/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk`.
For Google Play with Play App Signing, upload the AAB; this key then acts as the upload key.

To create a new key for a different app (never for updating this one):

```bash
keytool -genkeypair -v -keystore apkat-release.jks -storetype PKCS12 -alias apkat-release \
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Your Name, O=Apkat, C=IN"
```

## Releases

Signed release builds are kept in [`release/`](release/), one folder per version, with the APK, the
AAB, `SHA256SUMS.txt` and `RELEASE_NOTES.md` (including the signing certificate fingerprints).

| Version | versionCode | Files |
|---|---|---|
| 1.0.3 | 4 | [`release/1.0.3/`](release/1.0.3/) |
| 1.0.2 | 3 | [`release/1.0.2/`](release/1.0.2/) |
| 1.0.1 | 2 | [`release/1.0.1/`](release/1.0.1/) |

## 4. Install

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
# or
adb install -r app/build/outputs/apk/release/app-release.apk
# or the published build
adb install -r release/1.0.3/apkat-app-1.0.3.apk
```

Or copy the APK to the device and open it (allow "Install unknown apps" for the file manager).

## What the repository owner must provide

1. **Release SHA-1 and SHA-256 registered** on the Firebase Android app `com.apkat.app` (project `apkat-app`); `app/google-services.json` itself is committed.
2. **The `apkat-release` keystore** and its password (`APKAT_*` environment variables or `keystore.properties`), kept outside the repository.
3. **Anonymous sign-in enabled** in Firebase Authentication (Email/Password remains for dashboard admins).
4. *(Optional, for push)* a **Cloud Function** that sends a data-only FCM message `{ "commandId": "<id>" }` to `users/{uid}/device/fcmToken` when a command is created. Without it, requests still arrive whenever the app is open (live listener).
5. *(Optional)* `systemSettings/public/minAppVersionCode` in the dashboard to force updates.
6. Before publishing on Google Play: declarations for `MANAGE_EXTERNAL_STORAGE`, `ACCESS_BACKGROUND_LOCATION`, `PACKAGE_USAGE_STATS`, `SYSTEM_ALERT_WINDOW`, the accessibility service and device admin, which Play reviews. Remove from the manifest any you will not use.

## What must be tested on a real device

The code paths below depend on real Android system screens and cannot be verified in CI:

- Silent anonymous sign-in against the real project (no login screen; Anonymous provider on/off → retry screen); first-run terms → profile (email blank) → registration; `registeredAt` and the `DEVICE_REGISTERED` history entry in the dashboard.
- Each permission card: rationale → system dialog → result reported; deny twice → "Denied permanently" → App settings path; revoke in system Settings → status updates on resume.
- Settings-based permissions: overlay, usage access, all-files access (Android 11+), accessibility (on Android 13+ sideloaded installs, the user must first allow "restricted settings" in App info), device admin activation/deactivation.
- Background location on Android 10 vs 11+ (Settings page "Allow all the time").
- Presence: online while open, offline after backgrounding or killing the app (onDisconnect).
- Admin commands from the dashboard: delivered, approve/decline, expiry, cancellation dismissing the dialog; real status reported afterwards.
- FCM: token saved to `device/fcmToken`; data message with `commandId` while the app is closed shows a notification that opens the request (requires the Cloud Function and notification permission on Android 13+).
- Data sharing: turning battery/storage or network on writes consent then telemetry; turning off removes it; "Stop all" erases telemetry.
- WorkManager periodic sync (about hourly, network + battery-not-low), after reboot (BootReceiver) and after an app update.
- Min-version gate, in-app account deletion (no password, data removed in the dashboard, anonymous user deleted, fresh UID afterwards); reinstall/clear data creates a new user record.
- Light/dark theme, large font sizes, TalkBack (including the long-press action on the Settings tab), gesture vs 3-button navigation (edge-to-edge).
- Devices without camera/telephony/Bluetooth report those permissions as Unavailable.

## Security notes

See [`SECURITY.md`](SECURITY.md). In short: no admin credentials, service-account keys or FCM
server keys in the APK; no SMS, call, contact, notification, file or recording content is ever
collected; telemetry is opt-in and erased on withdrawal; logs never contain personal data.
