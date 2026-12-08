# AP KAT Android 1.0.8 (versionCode 9) - APK only

Signed with existing release key (cert SHA-256 24:00:47:D4:...:CA:25). Built from main 37574f3 + version bump. Not published to Play Store. No AAB.

## Changes since 1.0.7
- Consent-gated foreground live location sharing service (fused location), explicit consent controls, stops when session ends.
- Simplified permission cards and dialogs.

## Verification (sandbox)
- Unit tests 17/17; lintDebug 0 errors, 45 warnings; assembleRelease BUILD SUCCESSFUL; apksigner verified.

## Not verified
- No real device/emulator; location service and on-device flows untested.
