# Security model

The rule of the project: the app is never trusted. Everything that matters is decided and checked by the server.

## Accounts

- An account is a random 64-character key, shown once. The server stores only a salted hash of it (`PEPPER`), never the key.
- Access tokens are short-lived; refresh tokens are tied to the device. Ten wrong keys from one network address block that address for an hour.
- One account per phone: checked by the device id and by a salted hash of the phone's DRM (Widevine) id, so a factory reset or reinstall does not open a second account or bring a banned person back.

## The app itself

- Every request carries the app's signing-certificate hash; the server accepts only the official signatures (`OFFICIAL_SIGS`).
- Optional hardware key attestation (Android Keystore) proves the request comes from the real app on a real device.
- Every request has a unique id; the same id twice is refused (no replays).
- The local app lock (PIN) is checked on the server per account and device, so reinstalling does not reset the attempts.

## Content and permissions

- Who may post, edit, delete, pin, ban, restrict or read is checked on the server for every request (owner, admins with explicit rights, members, private channels).
- Every limit (text length, album of 8 photos and 2 videos, file sizes, stories per day, members per channel, feedback once every 3 days) is enforced on the server.
- Uploaded files are checked by their bytes; programs disguised as pictures, or videos renamed as documents, are refused.
- Links in posts are fetched by the server (the reader's address never reaches the site) and shown in full before they open.
- Private channels block screenshots and are never shown in search or sent in notifications with their content.

## Dashboard

- Admin sign-in by allowed e-mail addresses, an admin password with attempt limits, allowed origins only, and a server-side session epoch that can sign every admin out at once.

## Website forms

- Ads, verification and feedback forms use e-mail codes (ads, verification), a simple captcha, per-network and per-browser limits, and bans by e-mail, network and browser fingerprint where needed.

## Secrets

No secret is stored in this repository. The server reads its secrets from Cloudflare (service account, salts, OAuth tokens, push keys); the app's signing key and push configuration come from CI secrets at build time.
