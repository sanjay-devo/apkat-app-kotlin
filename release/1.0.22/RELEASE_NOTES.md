# AP KAT 1.0.22

versionCode 23, versionName 1.0.22. Built from main (a1ab1aa) and signed with the Apkat release key.

## Changes since 1.0.21
- Bluetooth consent Send flow added to permission management.
- Bluetooth Send and withdrawal now go through the Bluetooth sharing service.
- Bluetooth sync callbacks can no longer hang; failed syncs retry with backoff.

## Verification
- applicationId com.apkat.app, versionCode 23, versionName 1.0.22 (output-metadata.json).
- Signer certificate SHA-256: 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25 (matches 1.0.15 to 1.0.21).
- Release unit tests passed.

## Not verified
- Not run on a physical device.
- Firebase Realtime Database rules for the Bluetooth path must be deployed for the writes to be accepted.
