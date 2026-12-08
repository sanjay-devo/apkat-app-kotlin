# Security and privacy guarantees (Android app)

Apkat for Android mirrors the dashboard's data-minimisation model. These are hard guarantees of the code in this repository:

**Never collected or uploaded**
- SMS or message contents, call logs, call recordings.
- Contact lists (only contacts the user explicitly picks may be used on-device; nothing is uploaded).
- Notification contents from other apps, or screen content (the accessibility service has `canRetrieveWindowContent=false` and ignores every event).
- Files, photos, audio or video.
- Location or location history.
- Passwords or credentials of any kind. Authentication is silent Firebase Anonymous Auth only (from 1.0.2); the app has no login form and handles no passwords.

**Shared with the organisation's dashboard**
- Profile: name; optional email and phone (validated and length-limited).
- Device identity: an app-generated UUID (never IMEI/serial), manufacturer, model, Android/app versions, FCM token, online presence.
- Per-permission **status** (exactly what Android reports) and the user's **consent** choice, plus an append-only history of changes.
- Optional, opt-in only: battery level/charging, storage totals, network type. Consent is written first; withdrawal immediately erases the data.

**Controls**
- No permission is requested at startup. Each request follows an in-app explanation and uses the official Android API or Settings screen. Admin requests can never grant a permission or override consent; they only show the user a request they may decline.
- Feature flags set by the admin (`featureEnabled`) are read-only to the app and never turn on a feature without both the OS permission and the user's consent.
- In-app account deletion removes `users/{uid}` and `commands/{uid}` and then the anonymous Firebase Auth account, and starts a fresh anonymous session.
- A transparent Activity history screen shows everything the device reported.

**Engineering**
- No service-account keys, FCM server keys or admin credentials in the APK. Signing keys and their passwords are git-ignored and held by the owner. `app/google-services.json` is committed by the owner's choice: it holds only public Firebase client identifiers, and data access is enforced by the Realtime Database Security Rules.
- Release builds use R8 and strip debug logs; logs never contain personal data in any build.
- Cleartext traffic is disabled; app data is excluded from cloud backup and device transfer.
- All database data is parsed with validating, length-capping parsers; admin message text is rendered as plain text only.

Report security issues privately to the repository owner.
