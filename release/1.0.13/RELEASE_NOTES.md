# AP KAT Android 1.0.13 (versionCode 14) — APK only

Signed with the existing release key (certificate SHA-256 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25). Built from main 05dbe18 with versionCode 14 / versionName 1.0.13. Not published to Play Store. No AAB.

## Changes since 1.0.12
- New LocationConsentManager using Firebase server time for reliable consent handling.
- Location-consent expiry on the Data Sharing screen now uses Firebase server time instead of device time.
- Live location starts when the user sends Fine Location consent from the Permissions screen.

## Verification (sandbox)
- Release unit tests 18/18 pass.
- assembleRelease BUILD SUCCESSFUL; apksigner v2 verified, 1 signer matching the release key; aapt2: com.apkat.app versionCode 14, versionName 1.0.13.

## Not verified
- No real device or emulator in the build sandbox; consent, server-time expiry and live location flows untested on device.
