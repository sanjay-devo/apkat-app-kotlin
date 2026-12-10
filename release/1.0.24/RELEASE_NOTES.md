# AP KAT 1.0.24

versionCode 25, versionName 1.0.24. Built from main (8c1cbf6) and signed with the Apkat release key.

## Changes since 1.0.23
- Firebase stays connected (connection lease) during phone info, contacts and app usage writes.
- Firebase stays connected during the Bluetooth sync service.
- Presence startup is sequenced after pending offline writes; a pending presence transition is kept until the app returns to foreground.
- New tests cover background Firebase connection leases.

## Verification
- applicationId com.apkat.app, versionCode 25, versionName 1.0.24 (output-metadata.json).
- Signer certificate SHA-256: 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25 (matches 1.0.15 to 1.0.23).
- Release unit tests passed.

## Not verified
- Not run on a physical device.
- Firebase Realtime Database rules for phoneInfo, contacts, appUsage, locationSharing and Bluetooth paths must be deployed for the writes to be accepted.
