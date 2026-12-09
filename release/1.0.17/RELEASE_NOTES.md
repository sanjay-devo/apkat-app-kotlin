# AP KAT 1.0.17

versionCode 18, versionName 1.0.17. Built from main and signed with the Apkat release key.

## Changes since 1.0.16
- Phone info sharing: after the user reads the consent and taps "I agree and send" on the Phone permission, the app writes their SIM and phone info (per-SIM slot, carrier, SIM name, country, and phone number when Android allows it, plus network operator and phone type) to `users/{uid}/phoneInfo`. Refreshed about every 15 minutes, and deleted on Withdraw, Turn off, sign-out or account deletion. No IMEI/serial, call log or SMS is read.

## Verification
- applicationId com.apkat.app, versionCode 18, versionName 1.0.17 (output-metadata.json).
- Signer certificate SHA-256: 24:00:47:D4:E8:67:AC:98:51:AF:56:77:09:FE:45:94:A8:35:C9:A2:23:43:61:0B:32:0D:8D:50:6D:B9:CA:25 (matches 1.0.15 / 1.0.16).
- Release unit tests: 18 passed, 0 failures.

## Not verified
- Not run on a physical device.
- The matching Firebase Realtime Database rules for `users/{uid}/phoneInfo` are prepared but not yet deployed; without them the phoneInfo write is rejected by the database.
