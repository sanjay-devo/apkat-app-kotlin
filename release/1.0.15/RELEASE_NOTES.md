# AP KAT Android 1.0.15 (versionCode 16) — APK only

Signed with the existing release key (certificate SHA-256 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25). Built from main 777f998 with versionCode 16 / versionName 1.0.15. Not published to Play Store. No AAB.

## Changes since 1.0.14
- App usage sharing: after the user taps Send on Usage access and allows Usage access in Android Settings, today's app usage (app name/package, foreground time, last used, total screen time) is written to users/{uid}/appUsage, then about every 15 minutes (local consent, direct writes).
- Withdrawal or sign-out stops updates and erases the uploaded usage data.
- Data Sharing screen and data-sharing descriptions updated to disclose this; boot and sync workers reschedule usage uploads.

## Verification (sandbox)
- Release unit tests 18/18 pass.
- assembleRelease BUILD SUCCESSFUL; apksigner v2 verified, 1 signer matching the release key; aapt2: com.apkat.app versionCode 16, versionName 1.0.15.

## Not verified
- No real device or emulator in the build sandbox; Usage access, usage upload and withdrawal flows untested on device.
