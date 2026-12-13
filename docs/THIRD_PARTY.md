# Third-party components

## Android libraries (from `android/app/build.gradle`)

| Library | Version | Licence |
|---|---|---|
| androidx.appcompat:appcompat | 1.7.1 | Apache License 2.0 |
| com.google.android.material:material | 1.12.0 | Apache License 2.0 |
| com.google.firebase:firebase-messaging | 23.4.1 | Apache License 2.0 (Firebase Android SDK) |
| com.huawei.hms:push | 6.12.0.300 | Huawei HMS Core SDK licence agreement |
| com.huawei.agconnect:agconnect-core | 1.8.1.300 | Huawei AppGallery Connect SDK licence agreement |
| com.airbnb.android:lottie | 6.4.1 | Apache License 2.0 |
| io.github.webrtc-sdk:android | 144.7559.05 | BSD 3-Clause (WebRTC) |
| androidx.media3:media3-exoplayer | 1.11.1 | Apache License 2.0 |
| androidx.camera:camera-core, camera-camera2, camera-lifecycle, camera-video, camera-view | 1.6.0 | Apache License 2.0 |

Build tools: Android Gradle Plugin 8.13.2 and Kotlin 2.0.21 (both Apache License 2.0).

## Fonts (in `android/app/src/main/assets/fonts/`)

| Font | Licence |
|---|---|
| Tajawal | SIL Open Font License 1.1 (`OFL-tajawal.txt`) |
| Almarai | SIL Open Font License 1.1 (`OFL-almarai.txt`) |
| IBM Plex Sans Arabic | SIL Open Font License 1.1 (`OFL-ibmplexsansarabic.txt`) |
| Noto Naskh Arabic | SIL Open Font License 1.1 (`OFL-notonaskharabic.txt`) |
| Noto Sans Arabic | SIL Open Font License 1.1 (`OFL-notosansarabic.txt`) |

## Server

The Worker uses no npm packages at run time: only the Web platform APIs available in Cloudflare Workers (fetch, Web Crypto, Streams). Tests run on Node.js with no dependencies.

## Services

Cloudflare Workers, Durable Objects, R2, KV and Realtime (SFU); Google Firestore and Firebase Hosting; Firebase Cloud Messaging; Huawei Push Kit; Gmail API. Their use is governed by each provider's terms.

## Material icons

Several vector icons follow the shapes of Google's Material Icons (Apache License 2.0).
