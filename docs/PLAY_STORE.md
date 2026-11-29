# Play Store submission: OBD2: Car Doctor AI

Everything Play Console asks for, answered from what the app actually does (keep in sync with the
privacy policy).

- **Privacy policy:** https://suvrakar.github.io/car-doctor/privacy.html
- **Delete data / account deletion URL:** https://suvrakar.github.io/car-doctor/delete-data.html
- **Website:** https://suvrakar.github.io/car-doctor/
- **Contact email:** kar.suvra6682@gmail.com
- **app-ads.txt:** https://suvrakar.github.io/app-ads.txt (publisher pub-5320853201953159, already live)

## Release checklist

1. `keystore.properties` with the upload key (git-ignored), then
   `./gradlew :app:bundleRelease -PgariProSalt=… -PadmobAppId=… -PadmobBannerId=… -PadmobRewardedId=…`
   (the build refuses to bundle without these).
2. `app/google-services.json` from the Firebase project (Remote Config, Auth, Firestore, Messaging, AI Logic, App Check).
3. Firebase: enable App Check with Play Integrity; Firestore rules from `firestore.rules`.
4. AdMob: create the app, link app-ads.txt, and in **Privacy & messaging** publish a **GDPR** message
   (European regulations) so the in-app consent form appears in the EEA/UK.
5. Firestore: deploy `firestore.rules` (adds `models` and `model_submissions`). Review suggested
   models with `tools/models-admin` (`node models_admin.mjs list`, `approve <n>`, `reject <n>`).
6. Play Console in-app product `garidoctor_pro` (one-time).
7. Bump `versionCode` for every upload.

Already handled in the app: target SDK 35, 16 KB-aligned native code, no background location, Bluetooth
scan flagged `neverForLocation`, photo picker (no storage permission), camera via intent (no camera
permission), in-app account deletion, privacy policy link (Settings → About), consent before ads in the
EEA/UK (Google UMP), Ad privacy choices entry where required.

## App content answers

| Section | Answer |
|---|---|
| Privacy policy | URL above |
| Ads | **Yes, contains ads** (AdMob; none for Pro) |
| App access | All features available without login; cloud backup needs an account the user creates in the app. No special access needed for review. |
| Content rating (IARC) | Utility / productivity; no violence, sexuality, gambling, user-generated content shared with others, or location sharing with other users. Expected: Everyone / PEGI 3. |
| Target audience | 18+ (vehicle owners). Not designed for children. |
| News app | No |
| Government app | No |
| Financial features | No |
| Health | No (vehicle "health", not human health) |
| Account deletion | Yes: in app (Settings → Backup & restore → Delete account and cloud backup) and the web URL above |

## Data safety form

**Does your app collect or share any of the required user data types?** Yes.
**Is all user data encrypted in transit?** Yes (HTTPS).
**Do you provide a way for users to request that their data is deleted?** Yes (in-app + URL).

| Data type | Collected | Shared | Optional? | Purpose | Notes |
|---|---|---|---|---|---|
| Location → Approximate location | Yes | Yes | Optional | App functionality | Nearby: rounded ~100 m location sent to OpenStreetMap search services (Photon/komoot, Overpass), which are not our processors, hence "shared". Not stored by the app. |
| Location → Precise location | No | No | — | — | GPS trips stay on the phone (not transmitted). |
| Personal info → Email address | Yes | No | Optional | Account management | Only if the user creates a cloud-backup account (Firebase Auth). |
| Photos and videos → Photos | Yes | No | Optional | App functionality | Only when the user taps "Read with AI": sent to Google Gemini (Firebase AI Logic, service provider). Processed ephemerally: **Yes**. |
| Files and docs | No | No | — | — | |
| App activity → Other user-generated content | Yes | No | Optional | App functionality | Cloud backup text (vehicles, logs, papers) when the user turns on backup; vehicle brand + model names the user chooses to suggest for the shared catalogue (with an anonymous ID). |
| App info and performance | No | No | — | — | No crash reporting or analytics SDK. |
| Device or other IDs | Yes | Yes | Required for free version | Advertising or marketing; App functionality | AdMob advertising ID (shared with Google for ads); Firebase installation ID / FCM token / anonymous Firebase ID for Remote Config, notifications and the AI daily limit. |
| Financial info → Purchase history | No | No | — | — | Google Play Billing; the app only checks Pro status. |

Data **not** collected: contacts, calendar, messages, audio, health, web history, installed apps,
vehicle data (OBD readings stay on the phone).

## Permissions declarations

| Permission | Declaration |
|---|---|
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | Foreground only: Nearby search and GPS odometer trips; BLE OBD adapter scanning on Android ≤ 11. No background location → no location declaration form needed. |
| `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` (`neverForLocation`) | Connecting to the user's ELM327 OBD-II adapter. |
| `POST_NOTIFICATIONS` | Service, paper and live-check reminders; optional news. |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Online features; Wi-Fi OBD adapters. |

## Store listing notes

- Title: **OBD2: Car Doctor AI** (≤ 30 chars). Avoid "best", "#1", or brand names in the title.
- Car brands and model names appear only as compatibility information in the app (nominative use);
  don't use manufacturer logos in screenshots or the icon.
- Say clearly that live OBD data needs a compatible ELM327 adapter, and that diagnoses are guidance,
  not a replacement for a mechanic.
- Sample vehicle photos are from Wikimedia Commons (credited in Settings → About → Photo credits).
