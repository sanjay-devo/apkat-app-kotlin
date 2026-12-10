# AP KAT 1.0.23

versionCode 24, versionName 1.0.23. Built from main (f1ce6ec) and signed with the Apkat release key.

## Changes since 1.0.22
- Connected Bluetooth devices are detected across all available profiles, using public Android SDK profile constants.
- Currently connected Bluetooth GATT devices are included in snapshots.
- Bluetooth consent is saved before the initial inventory upload.
- Bluetooth inventory refreshes every five seconds.

## Verification
- applicationId com.apkat.app, versionCode 24, versionName 1.0.23 (output-metadata.json).
- Signer certificate SHA-256: 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25 (matches 1.0.15 to 1.0.22).
- Release unit tests passed.

## Not verified
- Not run on a physical device.
- Firebase Realtime Database rules for the Bluetooth path must be deployed for the writes to be accepted.
