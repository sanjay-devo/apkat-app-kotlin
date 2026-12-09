# AP KAT 1.0.21

versionCode 22, versionName 1.0.21. Built from main (b400128) and signed with the Apkat release key.

## Changes since 1.0.20
- Consent-gated Bluetooth foreground sync service (connected-device foreground service type declared).
- Bluetooth snapshot refreshes and syncs to Firebase on a one-second cadence, with serialized sync ticks.
- Bluetooth snapshot is replaced on each sync so stale paired devices are removed.
- Bluetooth consent status synchronized with the permission registry; sharing is withdrawn if the runtime permission is revoked.
- Consent UI updated for visible one-second sync; corrected success status text; lint guard fix.

## Verification
- applicationId com.apkat.app, versionCode 22, versionName 1.0.21 (output-metadata.json).
- Signer certificate SHA-256: 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25 (matches 1.0.15 to 1.0.20).
- Release unit tests passed.

## Not verified
- Not run on a physical device.
- Firebase Realtime Database rules for the Bluetooth path must be deployed for the writes to be accepted.
