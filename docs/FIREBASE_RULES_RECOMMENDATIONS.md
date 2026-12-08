# Firebase Security Rules: client conformance and recommendations

The Android app is built against the **deployed** `database.rules.json` of the Apkat admin
dashboard (project `apkat-app`, root `/deviceManagement`). **No rules change is required.**
This document lists every read and write the app makes and the rule that allows it.

## Golden rules (from `docs/ANDROID_INTEGRATION.md`) and how the app meets them

| Contract rule | Where it is enforced in the app |
|---|---|
| Write only under `users/{auth.uid}`, and only status fields under `commands/{auth.uid}` | All writes go through `data/firebase/Db.kt` (`Db.user(uid)`, `Db.commands(uid)`) with `uid = FirebaseAuth.currentUser.uid`. |
| Shared nodes use `updateChildren()` on **leaf keys** | `PermissionReportRepository.writeLeaves`, `CommandRepository.markDelivered/respond/expire`, `UserRepository.saveProfile/registerDevice/acceptTerms`. No `setValue()` on a shared parent. |
| Every timestamp is `ServerValue.TIMESTAMP` | Used for every `*At` field. The rules reject future timestamps (`<= now`). |
| Report only what Android says | `domain/usecases/PermissionHandlers.kt` (checkSelfPermission, canDrawOverlays, isExternalStorageManager, AppOps usage stats, enabled accessibility services, DevicePolicyManager.isAdminActive). |
| Never upload SMS, calls, contacts, notifications, recordings, files | No code path reads them. The schema has no field for them; the rules reject unknown fields. |

## Write-by-write mapping

| Path written | Method | Keys | Rule that allows it |
|---|---|---|---|
| `users/{uid}/profile/*` | `updateChildren` on `users/{uid}` with `profile/…` paths | `name`, `email`, `phone`, `updatedAt`, `createdAt` (only when absent) | `profile/.write` = owner; `.validate` requires `name` + `createdAt`; `createdAt` immutable. Blank email/phone are written as `null` (deleted), not as `""`. |
| `users/{uid}/device/*` | `updateChildren` on `users/{uid}` with `device/…` paths (1.0.3: the first registration also writes its `DEVICE_REGISTERED` history entry in the same atomic update) | `deviceId`, `manufacturer`, `model`, `androidVersion`, `sdkInt`, `appVersion`, `appVersionCode`, `updatedAt`, `registeredAt` (first time), `fcmToken`, `fcmTokenUpdatedAt` | `device/.write` = owner; `deviceId` required (the FCM token is saved only after registration, so `deviceId` always exists). Values are length-capped to the rule limits. |
| `users/{uid}/presence` | `setValue({online,lastActive})` + `onDisconnect().setValue(...)`; heartbeat `presence/lastActive` | `online`, `lastActive` | `presence/.write` = owner. |
| `users/{uid}/consent/termsAcceptedAt`, `privacyPolicyVersion` | `updateChildren` on `consent` | as named; version `"2026-01"` | `consent/.write` = owner. |
| `users/{uid}/consent/telemetry` | `updateChildren` on `users/{uid}`: `consent/telemetry` + `history/{push}` (+ `telemetry: null` on withdrawal), one atomic update (1.0.3) | `granted`, `updatedAt` | `consent/.write` = owner; `telemetry` requires both children. |
| `users/{uid}/telemetry` | `setValue` (only after consent granted, in a separate call) / `removeValue` | `battery{level,charging}`, `storage{totalBytes,freeBytes}`, `network{type,connected}`, `updatedAt` | `telemetry/.write` requires `consent/telemetry/granted == true` (or a delete). Only the sections the user approved are included. |
| `users/{uid}/permissions/{id}/*` | `updateChildren` on `users/{uid}`: the permission leaves + their `history/{push}` entry in one atomic update | `deviceStatus`, `consent`, `updatedAt`, `reportedBy: "device"` | Per-leaf `.write` = owner. **`featureEnabled*` is never written.** `{id}` matches `^[a-z][a-z0-9_]{1,63}$` (checked before writing). |
| `users/{uid}/history/{push}` | written inside the atomic updates above (key from `push().key`) | `type`, `permissionId`, `from`, `to`, `at` | Append-only for the owner (`!data.exists()`); values ≤ 32 chars; `type` ∈ the four history types. |
| `users/{uid}/locationSharing/*` | direct `updateChildren` (never awaited): consent on Send, location every ~10 s from `LocationSharingService`, withdrawal on stop | `enabled`, `consentStatus`, `consentAt`, `expiresAt`, `consentVersion`, `latitude`, `longitude`, `accuracyMeters`, `provider`, `updatedAt` | **Must be added to `database.rules.json`**: owner `.write`, the listed children only. Without it the server rejects these writes and the dashboard never sees the location. |
| `users/{uid}/appUsage/*` | direct `updateChildren` (never awaited): consent on Send of `usage_access`, today's usage snapshot on Send, every ~15 min (`AppUsageWorker`), on app foreground and each sync; withdrawal clears it | `enabled`, `consentStatus`, `consentAt`, `consentVersion`, `usageAccessGranted`, `updatedAt`, `today/{date,windowStart,windowEnd,totalForegroundMs,appCount,apps/{pkg_with_underscores}/{packageName,appName,foregroundMs,visibleMs,lastUsedAt}}`, `daily/{yyyy-MM-dd}/` (same shape as `today`) | **Must be added to `database.rules.json`**: owner `.write`. Without it the server rejects these writes and the dashboard never sees app usage. |
| `users/{uid}/contacts/*` | direct `updateChildren` (never awaited): consent on Send of `contacts` (after the detailed consent dialog), full list on Send, every ~15 min (`ContactsWorker`), on app foreground and each sync; withdrawal / Turn off deletes `list` | `enabled`, `consentStatus`, `consentAt`, `consentVersion`, `purpose`, `contactsGranted`, `count`, `updatedAt`, `list/c_{contactId}/{name, phones[], emails[]}` | **Must be added to `database.rules.json`**: owner `.write`, admin `.read`. Without it the server rejects these writes. |
| `commands/{uid}/{id}/*` | `updateChildren` | `status`, `deliveredAt`, `respondedAt`, `updatedAt` | Per-leaf rules: `PENDING→DELIVERED`; `PENDING/DELIVERED→USER_APPROVED/USER_DENIED` only before `expiresAt`; `→EXPIRED` only after `expiresAt`. The app checks `expiresAt` against `serverNow` (`.info/serverTimeOffset`) first. |
| `users/{uid}` and `commands/{uid}` | one multi-location `updateChildren` on the root with both set to `null` (1.0.3; atomic) | — | Account deletion: `$uid/.write` allows the owner to delete (`!newData.exists()`). The presence `onDisconnect` is cancelled first so nothing is re-created. |

## Reads

| Path | How | Rule |
|---|---|---|
| `permissionRegistry` | live listener + one-shot `get()` in background sync | `.read: auth != null` |
| `systemSettings/public/minAppVersionCode` | live listener | `public/.read: auth != null` |
| `users/{uid}/profile`, `device`, `consent`, `permissions`, `history` | listeners / `get()` | `$uid/.read` = owner |
| `commands/{uid}` with `orderByChild("status").equalTo("PENDING" \| "DELIVERED")` | two listeners | `$uid/.read` = owner; `.indexOn: ["status"]` exists |
| `users/{uid}/history` `orderByChild("at").limitToLast(200)` | listener | `.indexOn: ["at"]` exists |
| `.info/connected`, `.info/serverTimeOffset` | listeners | client-side, no rules |

## Recommendations (optional, no change needed for this app)

1. **Enable Firebase App Check** with Play Integrity for the Android app once it is published, and enforce it for the Realtime Database (the dashboard's SECURITY.md already recommends this).
2. **Restrict the Android API key** in Google Cloud Console → Credentials to the Android app (package `com.apkat.app` + your release SHA-1).
3. **Push delivery** needs a Cloud Function on `commands/{uid}/{commandId}` create that sends a data-only FCM message `{ "commandId": "<id>" }` to `users/{uid}/device/fcmToken`. Its credentials must live only in Cloud Functions, never in the app or dashboard. Optional data key `kind` (`permission | data_sharing | account | sync | app_update`) shows a generic local notification; never put personal data in a payload.
4. If you later want per-category consent for **Location/Contacts/Files/App usage uploads**, add fields to the rules first; today the app keeps those categories strictly on-device and records consent only in `permissions/{id}/consent`.
5. Test rule changes with the emulator (`firebase emulators:start --only database`) before deploying.
