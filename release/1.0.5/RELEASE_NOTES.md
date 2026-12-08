# AP KAT Android 1.0.5 (versionCode 6)

Signed with the existing release key (certificate SHA-256 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25). Built from commit c5cc5ad. Not published to Play Store.

## Included from upstream 1.0.5 source
- Queued (non-blocking) Terms, profile and consent writes; locale-aware relative time; dashboard locale/timezone-aware formatters.

## Bug fixes in this build
- Returning user re-accepting Terms was routed to profile creation, which Security Rules reject (createdAt is write-once). Now goes straight to the app, and profile edits use update.
- Write-rejection callbacks from a previous uid no longer land on the current screen; a rejection re-evaluates the gate.
- Firebase connection: one lock for holder count and goOnline/goOffline; pending-write lease is capped at 120 s so the app can't stay online forever in background.
- Settings: profile form stays editable while a save is queued; only the newest save updates the UI.
- Permissions: success message no longer shown after a failed consent write.
- Relative time: "Just now" under 60 s, small future clock skew (5 min) treated as now.
- Dashboard (repo apkat-app-dashboard): invalid locale/timezone no longer crashes views, out-of-range timestamps handled, CSV export neutralises formula injection.

## Verification (sandbox)
- Unit tests 17/17 pass (AppErrorTest 4, ConnectionAndFormatTest 4, ContractTest 9).
- lintDebug: 0 errors, 42 warnings (dependency/AGP version notices only).
- assembleDebug, assembleRelease, bundleRelease: BUILD SUCCESSFUL.
- apksigner (v2) and jarsigner verified; aapt2: com.apkat.app versionCode 6, versionName 1.0.5.

## Not verified
- No real device or emulator: onboarding, permissions, offline replay, FCM and Stop All Sharing were not run on hardware.
- Multilingual UI (Hindi/other strings) not included in this build.
