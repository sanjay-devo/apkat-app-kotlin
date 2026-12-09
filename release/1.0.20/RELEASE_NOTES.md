# AP KAT 1.0.20

versionCode 21, versionName 1.0.20. Built from main (c255b84) and signed with the Apkat release key.

## Changes since 1.0.19
- Phone access is reported only when the phone-number permission is granted.
- SIM permissions are verified and the Firebase upload is awaited before Send shows success.
- Subscription phone-number fallback guarded on older Android versions.

## Verification
- applicationId com.apkat.app, versionCode 21, versionName 1.0.20 (output-metadata.json).
- Signer certificate SHA-256: 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25 (matches 1.0.15 to 1.0.19).
- Release unit tests: see build; all passed.

## Not verified
- Not run on a physical device.
- Firebase Realtime Database rules for users/{uid}/phoneInfo must be deployed for the phone write to be accepted.
