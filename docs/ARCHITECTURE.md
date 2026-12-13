# Architecture

## Components

| Component | Technology | Role |
|---|---|---|
| Android app | Kotlin, Android views built in code, Media3 (video), CameraX, WebRTC (voice rooms) | Everything the user sees. Keeps a local copy of channels and posts so screens open at once. Trusts nothing it holds. |
| API | One Cloudflare Worker (`server/worker`, built from `src/p1..p25`) | The only component that reads or writes data. Checks the account, the device, the app signature, every limit and every permission. |
| Database | Google Firestore (REST API, service account) | Accounts, channels, posts, comments, messages, stories, ads, verification requests, feedback, metrics. |
| Media storage | Cloudflare R2 | Pictures, videos (multipart upload), files, voice messages, release APKs. |
| Settings and counters | Cloudflare KV | Feature switches, release info, small cached values. |
| Real-time | Durable Objects (class `PasskalRoom`) | Voice rooms (with Cloudflare Realtime SFU), the "pulse" line that tells phones something changed, and the rate-limit / upload-slot counters. |
| Notifications | Firebase Cloud Messaging, Huawei Push Kit, Web Push | One topic per channel; private channels are never sent with their content. |
| Website and dashboard | Firebase Hosting (static files) | Home page, download page, channel previews, ads and verification forms, feedback form, the admin dashboard (`/karwanroot`). |
| E-mail | Gmail API (OAuth refresh token) | Codes and replies for ads and verification requests. |

## Request path

1. The app signs each request: a fresh request id (replays are refused), the device id, the app's signing certificate hash, and an access token (refreshed with a refresh token).
2. The Worker checks the app signature against `OFFICIAL_SIGS`, the token, the account state (active, banned, locked), then the feature switches.
3. The handler reads Firestore, checks the rule (who may do what, limits), and writes with preconditions (document update times), so two phones changing the same thing at once never overwrite each other.
4. If something changed for others (a post, a story, a message, a room), the Worker sends a short signal on the pulse line; phones that have that channel open fetch only what changed.

## Data model (Firestore collections)

| Collection | Holds |
|---|---|
| `accounts` | One document per account: name, bio, picture key, public ID, key hash, flags (lock, verified), daily counters. |
| `key_index`, `pids`, `usernames` | Lookups: key hash to account, public ID to account, channel username to channel. |
| `devices`, `wdev`, `blocks`, `bans` | Device records (by device id and DRM id hash), device blocks and bans. One account per phone. |
| `sessions`, `locks` | Refresh sessions; app-lock attempts. |
| `channels` (+ `posts`, `members` sub-collections) | Channels and their posts; `rev` changes on every edit so phones can ask "anything new?". |
| `subscriptions` | Who joined which channel. |
| `views`, `myrx`, `threads` | One view per person per post, a person's reaction per post, comment threads. |
| `dm` (+ `m`), `dmblocks`, `restricts` | Messages between a person and a channel's staff; blocks; restricted members. |
| `stories`, `sviews`, `boosts` | 24-hour channel stories and who watched them; channel boosts. |
| `sched` | Scheduled posts (sent by the server at their time). |
| `uploads` | Every uploaded media item before and after it is used (who uploaded it, kind, size, used or not). |
| `ads`, `ad_requests`, `ad_reports`, `ad_interests` | Ads shown in channels, ad requests from the website, reports, interest topics. |
| `verreqs` | Verification requests (proof video in R2, deleted 30 days after the decision). |
| `feedback` | Feedback from the app (text + one picture) and the website (text, network address, browser fingerprint). |
| `reports`, `error_groups`, `metrics`, `admin_log`, `channel_log`, `deletions`, `config`, `jobs` | Moderation, crash/error reports, load numbers, logs, settings, background jobs. |

## Media

Uploads go to the Worker, which checks the real file type from its bytes (not the name), the size and the daily limits, then stores it in R2 under `photo/`, `video/`, `file/`, `voice/` and records it in `uploads`. Big files and videos use multipart upload with resumable parts. Media of private channels, messages and stories is served only to people allowed to see it.

## Speed

- When the app opens it waits up to 2 seconds while it fetches all joined channels in one request per 15 channels (`/v1/posts/batch`), the stories row (`/v1/stories/feed`) and the inboxes of channels you run. A channel that did not change costs one database read.
- Pictures of recent posts and the newest comments are fetched in the background.
- The pulse line replaces polling: nothing is asked until something changes.

## Background work (cron)

Runs on a schedule and also on traffic: scheduled posts, expired stories (and their viewers), auto-delete of old posts, unused uploads, deleted videos and files, inactive accounts, verification videos past 30 days, and queued jobs (push fan-out, web push).

## Load

Per request, rate limits and upload slots are counted in Durable Objects (exact under load, no daily write cap). Posts written at the same instant in one channel are retried on the server with the next post number. Tested with 100 simultaneous users for account creation, joining, reading, viewing, reacting and posting with no lost or doubled counts.
