# AP KAT Android 1.0.16 (versionCode 17) — APK only

Signed with the existing release key (certificate SHA-256 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25). Built from main 36125e4 with versionCode 17 / versionName 1.0.16. Installs as an update over 1.0.15. Not published to Play Store. No AAB.

## Changes since 1.0.15
- Contacts: detailed consent dialog; on Send the contact list is written to users/{uid}/contacts and refreshed about every 15 minutes (local consent).
- Consent-gated live telemetry foreground service: declared, wired into the service lifecycle, started and stopped on consent changes, waits for the stored consent state before live ticks.
- Consented telemetry resumes after supported Android reboots.

## Verification (sandbox)
- Release unit tests 18/18 pass.
- assembleRelease BUILD SUCCESSFUL; apksigner v2 verified, 1 signer matching the release key; aapt2: com.apkat.app versionCode 17, versionName 1.0.16.

## Not verified
- No real device or emulator in the build sandbox; contacts sharing and live telemetry flows untested on device.
