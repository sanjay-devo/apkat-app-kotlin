# AP KAT Android 1.0.9 (versionCode 10) — APK only

Signed with the existing release key (certificate SHA-256 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25). Built from main dcda7fc + version bump. Not published to Play Store. No AAB.

## Changes since 1.0.8
- Live location consent is re-verified before every GPS upload in LocationSharingService.
- Added missing log tag in the location sharing service.

## Verification (sandbox)
- Release unit tests 17/17 pass.
- assembleRelease BUILD SUCCESSFUL; apksigner v2 verified, 1 signer matching the release key; aapt2: com.apkat.app versionCode 10, versionName 1.0.9.

## Not verified
- No real device or emulator in the build sandbox; location sharing and other on-device flows untested.
