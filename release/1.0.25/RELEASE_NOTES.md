# AP KAT 1.0.25

versionCode 26, versionName 1.0.25. Built from main (46aeb6e) and signed with the Apkat release key.

## Changes since 1.0.24
- Active Bluetooth ACL connection events are tracked, and active ACL links are included in the connected-device snapshot.
- Bluetooth profile proxy connection snapshots are tracked and queried at service startup.
- Bluetooth profile proxies are cleaned up when the service stops.

## Verification
- applicationId com.apkat.app, versionCode 26, versionName 1.0.25 (output-metadata.json).
- Signer certificate SHA-256: 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25 (matches 1.0.15 to 1.0.24).
- Release unit tests passed.

## Not verified
- Not run on a physical device.
- Firebase Realtime Database rules for phoneInfo, contacts, appUsage, locationSharing and Bluetooth paths must be deployed for the writes to be accepted.
