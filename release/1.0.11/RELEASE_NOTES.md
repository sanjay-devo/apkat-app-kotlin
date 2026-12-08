# AP KAT Android 1.0.11 (versionCode 12) — APK only

Signed with the existing release key (certificate SHA-256 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25). Built from main 1660a25 (version already set to 1.0.11 / 12 on main). Not published to Play Store. No AAB.

## Changes since 1.0.10
- Firebase stays connected during background location sharing.
- Location service and Firebase kept alive after the app is backgrounded.
- New unit test for the Firebase keep-alive of the background location service.

## Verification (sandbox)
- Release unit tests 18/18 pass.
- assembleRelease BUILD SUCCESSFUL; apksigner v2 verified, 1 signer matching the release key; aapt2: com.apkat.app versionCode 12, versionName 1.0.11.

## Not verified
- No real device or emulator in the build sandbox; background location sharing and other on-device flows untested.
