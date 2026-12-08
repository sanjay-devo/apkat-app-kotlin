# AP KAT Android 1.0.5 (versionCode 6) — source release

This release contains source changes only. APK/AAB are intentionally not included; build them after CI and device verification.

## Firebase reliability
- Terms acceptance, first profile creation and profile edits are queued to Realtime Database without holding onboarding/settings screens for a server acknowledgement.
- Permission consent changes are queued locally and tracked asynchronously; permanent Firebase/Security Rules failures are surfaced to the UI.
- The shared connection manager keeps Firebase online while tracked writes are pending, even if the app moves to the background.
- Server-acknowledged background reconciliation remains awaited.
- Profile creation writes immutable createdAt once; profile edits update mutable leaves only.
- Duplicate onboarding writes are guarded while an operation is pending.

## Global formatting
- Android relative timestamps now use Android's locale-aware relative-time formatter.
- Dashboard date/time/relative-time/number formatters accept explicit locale and timezone options while defaulting to the browser locale and timezone.
- Database timestamps remain UTC epoch milliseconds; CSV export remains ISO 8601 UTC.

## Compatibility
- Existing Firebase project, root path, database schema and Security Rules are unchanged.
- Existing anonymous device identity and admin authentication are preserved.
- No APK/AAB was built or signed by this source-only change.

## Verification
- Android CI: unit tests, lint and debug compilation.
- Dashboard CI: JavaScript syntax, unit tests, smoke tests and Firebase Realtime Database Security Rules emulator tests.
- Real-device offline/reconnect, process-restart and Firebase production acknowledgement tests remain required before release.
