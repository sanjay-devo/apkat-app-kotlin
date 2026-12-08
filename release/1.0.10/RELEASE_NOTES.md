# AP KAT Android 1.0.10 (versionCode 11) — APK only

Signed with the existing release key (certificate SHA-256 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25). Built from main c568437 with versionName set to 1.0.10 (main had 1.1.0; owner chose 1.0.10). Not published to Play Store. No AAB.

## Changes since 1.0.9
- Shared location service launcher; location sharing starts only after an approved data request.
- Live location request is explained before user approval; fine location data-sharing consent contract documented.
- Location update registration failures handled; the actual location timestamp is cleared on stop.

## Verification (sandbox)
- Release unit tests 17/17 pass.
- assembleRelease BUILD SUCCESSFUL; apksigner v2 verified, 1 signer matching the release key; aapt2: com.apkat.app versionCode 11, versionName 1.0.10.

## Not verified
- No real device or emulator in the build sandbox; location sharing and other on-device flows untested.
