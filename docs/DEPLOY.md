# Deployment

Names only; never put the values in the repository.

## Cloudflare Worker

Bindings:

| Name | Type | Use |
|---|---|---|
| `MEDIA` | R2 bucket | Pictures, videos, files, voice, APKs |
| `LIMITS` | KV namespace | Settings, release info, small caches |
| `ROOMS` | Durable Object (class `PasskalRoom`) | Voice rooms, pulse line, counters |
| `IMAGES` | Images binding (optional) | Shrinks very large pictures |

Secrets: `FIREBASE_SA` (service account JSON), `PEPPER`, `JWT_SECRET`, `HMS_APP_SECRET`, `GMAIL_CLIENT_ID`, `GMAIL_CLIENT_SECRET`, `GMAIL_REFRESH_TOKEN`, `SFU_APP_TOKEN`, `VAPID_PRIVATE_JWK`, `CF_API_TOKEN`, `PWA_GATE_KEY`.

Variables: `OFFICIAL_SIGS` (allowed app signature hashes, comma separated), `ADMIN_EMAILS`, `ADMIN_ORIGINS`, `FIREBASE_API_KEY`, `HMS_APP_ID`, `HMS_CATEGORY`, `SFU_APP_ID`, `AD_MAIL_FROM`, `APP_PACKAGE`, `ATTEST_MODE`, `ATTEST_REQUIRE_HW`, `ATTEST_ROOTS`, `ATTEST_EXTRA_ROOTS`, `PUSH_FCM`, `PUSH_HMS`, `PUSH_WEB`, `VAPID_SUBJECT`, `STORAGE_CAP_GB`, `VIDEO_CAP_GB`, `FILES_ON` (`0` turns files off), `CF_ACCOUNT_ID`, `CF_SCRIPT`, `SUBREQ_LIMIT`.

A cron trigger runs the background work (scheduled posts, expiries, sweeps, jobs).

## Firebase

Firestore in native mode; the Worker reaches it with the service account. Hosting serves `web/public` with the headers in `web/firebase.json`.

## Android build

The CI writes the push configuration and the signing values from its secrets, then runs `./gradlew assembleRelease bundleRelease`. The release keystore never enters the repository.
