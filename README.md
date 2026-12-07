# Apkat for Android

Apkat is the native Android client for the **Apkat admin dashboard** (Firebase project `apkat-app`).
It registers a signed-in user's device, reports the **real** Android status of the permissions the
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

- **Auth gate**: Firebase Email/Password sign-in / sign-up / password reset. The Auth UID is the user ID everywhere.
- **Terms → profile** on first use (terms version `2026-01` is written to `consent/`). No permission is requested at launch.
- **Home**: "Apkat" and "Coming Soon". A small "Sharing on" indicator appears only while optional data sharing is on.
- **Bottom navigation**: exactly two tabs, Home and Settings (64 dp, state preserved per tab).
  - Tap **Settings** → profile (Full name, Email, Phone, validated, saves with loading/success states), sign out, delete account.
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

## How the contract maps to the dashboard

| Contract section | Implementation |
|---|---|
| §0 `Db` object | `data/firebase/Db.kt` (URL `https://apkat-app-default-rtdb.firebaseio.com`, root `deviceManagement`) |
| §1 Auth | `AuthRepository`; UID is the key; no admin sign-in, no admin credentials |
| §2 Registration | `UserRepository.saveProfile` (createdAt only if absent) and `registerDevice` (device leaf keys on every app start; `registeredAt` + `DEVICE_REGISTERED` history the first time); terms → `consent/termsAcceptedAt`, `privacyPolicyVersion = "2026-01"`; `deviceId` = app-generated UUID in DataStore |
| §3 Presence | `PresenceManager`: `.info/connected` + `onDisconnect`, `lastActive` heartbeat every 5 min, offline on background and sign-out |
| §4 Registry | `RegistryRepository.observe()`; entries with `enabled && !archived && minSdk ≤ SDK ≤ maxSdk`, ordered by `displayOrder`; `PermissionHandlers` maps each entry (by `androidPermission`/`permissionType`) to a checker and requester; no handler or wrong SDK → `UNAVAILABLE` |
| §5 Reporting | `ReportPermissionStatusesUseCase`: on start, resume, after each request and on registry change; writes only on change; leaf keys `deviceStatus/consent/updatedAt/reportedBy`; `PERMISSION_CHANGE` / `CONSENT_CHANGE` history; `featureEnabled` read-only via `FeatureController` |
| §6 Telemetry | `DataSharingManager` + `TelemetryRepository`: consent written first in a separate call, telemetry only while granted, erased on withdrawal; `TELEMETRY_CONSENT_CHANGE` history |
| §7–8 Commands | `CommandRepository` listens to `PENDING` and `DELIVERED`; on receipt expire (if `expiresAt ≤ serverNow`) or mark delivered; `CommandHost` shows rationale; `respond(approved)`; then real re-check and report |
| §9 FCM | `PushService`: token → `device/fcmToken`; data message `{commandId}` → read from DB, deliver/expire, generic notification with deep link |
| §10 Min version, deletion | `systemSettings/public/minAppVersionCode` gate; in-app deletion of `users/{uid}` + `commands/{uid}` then `currentUser.delete()` |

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
- Access to the Firebase project **apkat-app** (to download `google-services.json`).
- Firebase Authentication with the **Email/Password** provider enabled (Firebase console → Authentication → Sign-in method).

## 1. Add `google-services.json` (required, never committed)

1. Firebase console → project **apkat-app** → Project settings → *Your apps*.
2. If there is no Android app with package **`com.apkat.app`**, click *Add app → Android*, enter `com.apkat.app`, and add your **SHA-1 and SHA-256** fingerprints (debug and release; see below).
3. Download `google-services.json` and save it as **`app/google-services.json`**.

The file is git-ignored. `app/google-services.json.template` shows the expected shape. Without the
file the project still compiles, but the app shows a "Firebase is not configured" screen.

Get the debug fingerprint with `./gradlew signingReport` (variant `debug`), and the release one with
`keytool -list -v -keystore apkat-release.jks -alias apkat`.

## 2. Build

```bash
# Debug APK -> app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleDebug

# Unit tests
./gradlew testDebugUnitTest

# Release APK (signed if signing is configured, otherwise app-release-unsigned.apk)
./gradlew assembleRelease

# Play Store bundle
./gradlew bundleRelease
```

The Gradle wrapper (`gradlew`, `gradle/wrapper/gradle-wrapper.jar`, Gradle 8.7) is committed. If
your environment strips binary files, regenerate it with a local Gradle: `gradle wrapper --gradle-version 8.7`.

## 3. Create a signing keystore and sign releases

```bash
keytool -genkeypair -v -keystore apkat-release.jks -alias apkat \
  -keyalg RSA -keysize 4096 -validity 10000
```

Keep the keystore and its passwords **outside version control** (both are git-ignored) and back them
up safely; losing them means you can no longer update the app. Then either create
`keystore.properties` in the repo root:

```properties
storeFile=apkat-release.jks
storePassword=********
keyAlias=apkat
keyPassword=********
```

or set environment variables (CI): `APKAT_KEYSTORE_FILE`, `APKAT_KEYSTORE_PASSWORD`,
`APKAT_KEY_ALIAS`, `APKAT_KEY_PASSWORD`. `./gradlew assembleRelease` then produces
`app/build/outputs/apk/release/app-release.apk`. Add the release SHA-1/SHA-256 to the Firebase
Android app. For Play App Signing, upload the bundle signed with this upload key.

## 4. Install

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
# or
adb install -r app/build/outputs/apk/release/app-release.apk
```

Or copy the APK to the device and open it (allow "Install unknown apps" for the file manager).

## What the repository owner must provide

1. **`app/google-services.json`** for package `com.apkat.app` from project `apkat-app` (with debug + release SHA fingerprints registered).
2. **A release signing keystore** and its passwords (`keystore.properties` or the `APKAT_*` environment variables).
3. **Email/Password sign-in enabled** in Firebase Authentication.
4. *(Optional, for push)* a **Cloud Function** that sends a data-only FCM message `{ "commandId": "<id>" }` to `users/{uid}/device/fcmToken` when a command is created. Without it, requests still arrive whenever the app is open (live listener).
5. *(Optional)* `systemSettings/public/minAppVersionCode` in the dashboard to force updates.
6. Before publishing on Google Play: declarations for `MANAGE_EXTERNAL_STORAGE`, `ACCESS_BACKGROUND_LOCATION`, `PACKAGE_USAGE_STATS`, `SYSTEM_ALERT_WINDOW`, the accessibility service and device admin, which Play reviews. Remove from the manifest any you will not use.

## What must be tested on a real device

The code paths below depend on real Android system screens and cannot be verified in CI:

- Sign-up/sign-in against the real project; first-run terms → profile → registration; `registeredAt` and the `DEVICE_REGISTERED` history entry in the dashboard.
- Each permission card: rationale → system dialog → result reported; deny twice → "Denied permanently" → App settings path; revoke in system Settings → status updates on resume.
- Settings-based permissions: overlay, usage access, all-files access (Android 11+), accessibility (on Android 13+ sideloaded installs, the user must first allow "restricted settings" in App info), device admin activation/deactivation.
- Background location on Android 10 vs 11+ (Settings page "Allow all the time").
- Presence: online while open, offline after backgrounding or killing the app (onDisconnect).
- Admin commands from the dashboard: delivered, approve/decline, expiry, cancellation dismissing the dialog; real status reported afterwards.
- FCM: token saved to `device/fcmToken`; data message with `commandId` while the app is closed shows a notification that opens the request (requires the Cloud Function and notification permission on Android 13+).
- Data sharing: turning battery/storage or network on writes consent then telemetry; turning off removes it; "Stop all" erases telemetry.
- WorkManager periodic sync (about hourly, network + battery-not-low), after reboot (BootReceiver) and after an app update.
- Min-version gate, in-app account deletion (password re-entry, data removed in the dashboard, sign-in deleted).
- Light/dark theme, large font sizes, TalkBack (including the long-press action on the Settings tab), gesture vs 3-button navigation (edge-to-edge).
- Devices without camera/telephony/Bluetooth report those permissions as Unavailable.

## Security notes

See [`SECURITY.md`](SECURITY.md). In short: no admin credentials, service-account keys or FCM
server keys in the APK; no SMS, call, contact, notification, file or recording content is ever
collected; telemetry is opt-in and erased on withdrawal; logs never contain personal data.
