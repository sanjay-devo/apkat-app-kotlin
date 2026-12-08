# AP KAT Android 1.0.6 (versionCode 7) — APK only

Signed with the existing release key (certificate SHA-256 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25). Not published to Play Store. No AAB built for this version.

## Changes since 1.0.5
- Data-sharing command response synchronization fix (7c5241c).
- Connection manager injected into command repository (5585e9d).
- Exhaustive command response status handling (29cf033).
- Version bump to 1.0.6 (versionCode 7).

## Verification (sandbox)
- Unit tests 17/17 pass; lintDebug 0 errors, 42 warnings (dependency/AGP notices).
- assembleRelease BUILD SUCCESSFUL; apksigner v2 verified; aapt2: com.apkat.app versionCode 7, versionName 1.0.6.

## Not verified
- No real device or emulator in the build sandbox; on-device flows untested.
