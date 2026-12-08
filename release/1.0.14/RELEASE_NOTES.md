# AP KAT Android 1.0.14 (versionCode 15) — APK only

Signed with the existing release key (certificate SHA-256 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25). Built from main 44a6776 with versionCode 15 / versionName 1.0.14. Not published to Play Store. No AAB.

## Changes since 1.0.13
- New LocalConsentStore: consent for every permission is kept on the device; the app follows the device user's choice and does not wait on the server response.
- Send writes consent directly with no server wait; the location service runs on local consent (72-hour expiry and withdrawal kept).
- Server-time read removed from the location consent send flow.

## Verification (sandbox)
- Release unit tests 18/18 pass.
- assembleRelease BUILD SUCCESSFUL; apksigner v2 verified, 1 signer matching the release key; aapt2: com.apkat.app versionCode 15, versionName 1.0.14.

## Not verified
- No real device or emulator in the build sandbox; consent, expiry and location-sharing flows untested on device.
