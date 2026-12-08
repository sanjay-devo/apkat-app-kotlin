# AP KAT Android 1.0.12 (versionCode 13) — APK only

Signed with the existing release key (certificate SHA-256 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25). Built from main 88b7979 with versionCode 13 / versionName 1.0.12. Not published to Play Store. No AAB.

## Changes since 1.0.11
- Admin-initiated permission requests and the FCM command channel removed (command repository, deep links, notification builder, global request host); FCM now carries generic notices only.
- Permission actions are initiated only by the device user; Manage dialog asks for explicit send/consent confirmation.
- Location-sharing consent now expires after 72 hours; uploads stop as soon as consent expires.
- Location sharing interval changed to 10 seconds; consent copy updated.
- Docs and manifest cleaned of stale admin-command descriptions.

## Verification (sandbox)
- Release unit tests 18/18 pass.
- assembleRelease BUILD SUCCESSFUL; apksigner v2 verified, 1 signer matching the release key; aapt2: com.apkat.app versionCode 13, versionName 1.0.12.

## Not verified
- No real device or emulator in the build sandbox; consent, expiry and location-sharing flows untested on device.
