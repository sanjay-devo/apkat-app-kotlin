# AP KAT 1.0.18

versionCode 19, versionName 1.0.18. Built from main and signed with the Apkat release key.

## Changes since 1.0.17
- Phone number permission handled properly: the app now requests READ_PHONE_NUMBERS together with phone state and only reads the SIM number once that permission is granted.
- SIM number is uploaded immediately after the user grants the phone permission, and phone sharing refreshes right after the permission dialog instead of waiting for the next cycle.

## Verification
- applicationId com.apkat.app, versionCode 19, versionName 1.0.18 (output-metadata.json).
- Signer certificate SHA-256: 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25 (matches 1.0.15 / 1.0.16 / 1.0.17).
- Release unit tests: 18 passed, 0 failures.

## Not verified
- Not run on a physical device.
- The matching Firebase Realtime Database rules for users/{uid}/phoneInfo are prepared but not yet deployed; without them the phoneInfo write is rejected by the database.
