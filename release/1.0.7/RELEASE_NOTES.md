# AP KAT Android 1.0.7 (versionCode 8) — APK only

Signed with the existing release key (certificate SHA-256 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25). Built from main a8c17d2 + version bump. Not published to Play Store. No AAB.

## Changes since 1.0.6
- Shared fire-and-forget Firebase DirectDataInjector; permission reports, telemetry, profile, consent, device and token writes routed through it without waiting.
- Command responses queued without waiting for Firebase acknowledgement; async sync status and immediate local save feedback.
- Duplicate consent enqueue fixed; profile writes unified.
- Connection manager wired for permission status reads; legacy wait flag removed.
- Local FCM token cleanup runs in repository coroutine scope.

## Verification (sandbox)
- Unit tests 17/17 pass; lintDebug 0 errors, 42 warnings (dependency/AGP notices).
- assembleRelease BUILD SUCCESSFUL; apksigner v2 verified; aapt2: com.apkat.app versionCode 8, versionName 1.0.7.

## Not verified
- No real device or emulator in the build sandbox; on-device flows (offline writes, commands, FCM) untested.
