# Passkal Application

Passkal is a channels platform for Android: people follow public or private channels, read and react to posts, comment, message a channel, watch 24-hour channel stories and join live voice rooms. Accounts need no phone number and no e-mail: an account is a 64-character key shown once.

This repository holds the complete source of the three parts of Passkal, without any keys or secrets:

| Folder | What it is | Runs on |
|---|---|---|
| `android/` | The Android app (Kotlin, no Jetpack Compose, views built in code) | Android 6.0 (API 23) and newer |
| `server/worker/` | The whole backend API, one Cloudflare Worker built from numbered source parts | Cloudflare Workers + Durable Objects + R2 + KV |
| `server/pwa_worker/` | A small worker that serves the iPhone web version | Cloudflare Workers |
| `web/` | The official website, the admin dashboard and the public forms (ads, verification, feedback) | Firebase Hosting |
| `docs/` | Architecture, every file's role, the API list, security model, third-party notices, deployment | - |

## How the parts talk to each other

```
Android app  --HTTPS (signed requests, short-lived tokens)-->  Cloudflare Worker  --REST-->  Firestore (data)
                                                                      |-->  R2 (pictures, videos, files)
                                                                      |-->  KV (settings, release info)
                                                                      |-->  Durable Objects (voice rooms, live updates, counters)
                                                                      |-->  FCM / Huawei Push (notifications)
Website / dashboard  --HTTPS-->  the same Worker (public and admin routes)
```

The app never talks to Firestore directly. Every rule, limit and permission is enforced by the Worker ("zero trust in the app"). See `docs/ARCHITECTURE.md` and `docs/SECURITY.md`.

## Building

Android app:

```
cd android
./gradlew assembleRelease        # needs the signing values and push config from your own secrets
```

The real `android/app/packed/cfg/push.json` is generated at build time from secrets; the copy here holds placeholders. Toolchain: Android Gradle Plugin 8.13.2, Kotlin 2.0.21, compileSdk 36, minSdk 23.

Server:

```
cd server/worker
bash build.sh       # joins src/p1..p25 into worker.js
node test.mjs       # end-to-end tests (fake Firestore, KV, R2, Durable Objects); prints ALL PASSED
```

Deploy `worker.js` as the Worker named in your Cloudflare account, with the bindings and secrets listed in `docs/DEPLOY.md`.

Website:

```
cd web
firebase deploy --only hosting
```

## Texts and languages

All app texts live in two Python tables (`android/tools/texts.py`, `android/tools/texts35.py`), each line holding the English and the Modern Standard Arabic text. Running them regenerates the Kotlin text objects and `android/app/packed/lang/*.json`.

## Documentation

- `docs/ARCHITECTURE.md`: components, data model (Firestore collections), media storage, live updates, background jobs.
- `docs/FILES.md`: every file in this repository and what it does.
- `docs/API.md`: every server endpoint and the function that handles it.
- `docs/SECURITY.md`: how the app and the server protect accounts, devices and content.
- `docs/THIRD_PARTY.md`: libraries, fonts and their licences.
- `docs/DEPLOY.md`: what each service needs (bindings, secrets, variables) to run.

## Contributing

Suggestions and improvements from other developers are welcome. Open an issue or a pull request, or write to **Passkal_GitHub@outlook.com** (this address is for GitHub and developers). See `CONTRIBUTING.md`.

## Security and Bug Bounty

Found a vulnerability? Please don't disclose it publicly. Report it to **Passkalvuln@outlook.com**. Rewards range from $100 to $500 for serious reports. Details: https://passkalcom.web.app/PasskalBugs. Researchers who report valid issues are listed at https://passkalcom.web.app/Thankspasskal and featured in the Passkal channel @Thankspasskal. See `SECURITY.md`.
The project is under development and we welcome any bug reports, but we are not offering rewards at this time. 
## Links

- Website: https://passkalcom.web.app
- Official Passkal channel: https://passkalcom.web.app/c/ThePsskal
- GitHub: https://github.com/rt1coder/Passkal-Application
- X (Twitter): https://x.com/PasskalAppk

Developer Essam Mohamed instagram: https://instagram.com/Essam_Root
## Licence

Passkal is released under the Passkal Attribution Licence (see `LICENSE`). You may use, change and build on this code, including in your own projects, as long as you credit Passkal: keep the notice in your project's assets/credits (for example an `assets/` credits file or an About screen) and link to the official website and this GitHub repository. Third-party components keep their own licences (see `docs/THIRD_PARTY.md`).



Developer Essam Mohamed instagram: https://instagram.com/Essam_Root

## License

Passkal is free software licensed under the GNU General Public License,
version 2 or (at your option) any later version (GPL-2.0-or-later). See
`LICENSE` for the full text and `NOTICE` for attribution, including the
Telegram Android design principles and dimensions adapted in the channel
messaging UI. No Telegram code, assets, or branding are included; the
Passkal name and duck logo are trademarks not covered by the GPL.

Source snapshot note (2026-12-25): the text source under `android/` was
synced from the development branch (268 text files, including root Gradle
files). Binary assets (152 WebP stickers, 11 PNG, 10 TTF fonts, and
`pk.bin` packed data) could not be transferred through the text push path,
so the copies from the previous snapshot remain in place and may lag the
development branch. `app/packed/cfg/push.json` (push configuration) is
intentionally not published.
