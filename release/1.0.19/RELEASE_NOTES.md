# AP KAT 1.0.19

versionCode 20, versionName 1.0.19. Built from main (0313212) and signed with the Apkat release key.

## Changes since 1.0.18
- Phone Send is now a single action: it requests the phone and SIM phone-number permissions first, then saves consent and uploads.
- Phone consent and SIM data are written without waiting for a Firebase acknowledgement.
- Duplicate phone consent auto-start removed; a permission result no longer triggers a premature phone upload.
- SIM phone-number permission status shown and requestable from Manage Phone.
- CI: concurrent Android verification runs no longer cancel each other.

## Verification
- applicationId com.apkat.app, versionCode 20, versionName 1.0.19 (output-metadata.json).
- Signer certificate SHA-256: 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25 (matches 1.0.15 to 1.0.18).
- Release unit tests: 18 passed, 0 failures.

## Not verified
- Not run on a physical device.
- Firebase Realtime Database rules for users/{uid}/phoneInfo must be deployed for the phone write to be accepted.
