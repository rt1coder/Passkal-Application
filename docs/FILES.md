# Files and what each one does

Generated from the source tree. Paths are relative to the repository root.

## Android app: Kotlin source

| File | Role |
|---|---|
| `android/app/src/main/java/com/Passkalchannel/FileUtil.java` | File helpers kept from the first (Sketchware) version of the app. |
| `android/app/src/main/java/com/Passkalchannel/MainActivity.java` | The first version's entry screen (kept for compatibility; the app now starts at StartActivity). |
| `android/app/src/main/java/com/Passkalchannel/SketchwareUtil.java` | Small UI helpers kept from the first (Sketchware) version of the app. |
| `android/app/src/main/java/com/Passkalchannel/auth_Fields.kt` | Login inputs: Material 3 outlined text field (floating label, 20dp corners) and the key card. |
| `android/app/src/main/java/com/Passkalchannel/auth_LoginActivity.kt` | Screen: Passkal login, same layout and motion as Monogram's AuthScreen. |
| `android/app/src/main/java/com/Passkalchannel/auth_PasskalKey.kt` | The 64-character Passkal key: where it comes from, how accounts are found by key, how it is shown. |
| `android/app/src/main/java/com/Passkalchannel/auth_Session.kt` | Accounts on this phone: up to 2, switch between them from the profile. |
| `android/app/src/main/java/com/Passkalchannel/auth_Steps.kt` | The four Passkal login steps. |
| `android/app/src/main/java/com/Passkalchannel/channel_ChannelActivity.kt` | Screen: one channel. Demo channels: read + Mute bar. |
| `android/app/src/main/java/com/Passkalchannel/channel_Composer.kt` | Write bar for your own channels (Monogram ChatComposerLayout, Material style): surfaceContainer bar, 16dp field with a photo button, 48dp send button (primary when ready). |
| `android/app/src/main/java/com/Passkalchannel/channel_EditActivity.kt` | Screen: create or edit a channel. |
| `android/app/src/main/java/com/Passkalchannel/channel_InfoActivity.kt` | Screen: channel info (Monogram ProfileContent): header with photo, subscribers, Open channel, Info card (username or invite link, type, bio, ID). |
| `android/app/src/main/java/com/Passkalchannel/channel_PostViews.kt` | Pieces of the channel history: wallpaper, post bubble, text+time layout, reactions. |
| `android/app/src/main/java/com/Passkalchannel/core_Avatar.kt` | Round avatar (Monogram PeerAvatar): local photo if there is one, otherwise coloured initials. |
| `android/app/src/main/java/com/Passkalchannel/core_Dialogs.kt` | Material 3 dialog and snackbar drawn with Monogram colours. |
| `android/app/src/main/java/com/Passkalchannel/core_Format.kt` | Dates and numbers formatted like Monogram (chat list time, bubble time, day chips). |
| `android/app/src/main/java/com/Passkalchannel/core_Images.kt` | Local pictures: copy a picked image into the app, load it scaled down, draw it with rounded corners. |
| `android/app/src/main/java/com/Passkalchannel/core_Loading.kt` | Monogram's loading indicator (Material 3 Expressive LoadingIndicator): a rotating shape that morphs burst -> cookie -> pentagon -> pill -> sunny -> cookie -> oval. |
| `android/app/src/main/java/com/Passkalchannel/core_Strings.kt` | Every visible text in the app. |
| `android/app/src/main/java/com/Passkalchannel/core_Theme.kt` | Colours (Passkal graphite since v11), type scale, shapes and ripples (Monogram's core/ui/theme). |
| `android/app/src/main/java/com/Passkalchannel/core_Widgets.kt` | Shared building blocks: layout shorthands, buttons, top bar, avatar, system bars. |
| `android/app/src/main/java/com/Passkalchannel/data_Models.kt` | Data: post / channel models, the channel list the app shows, and the programming demo channels. |
| `android/app/src/main/java/com/Passkalchannel/data_Store.kt` | Saves your own channels and posts on the phone (JSON in SharedPreferences, one per account), plus the demo channels you deleted from your list. |
| `android/app/src/main/java/com/Passkalchannel/home_ChannelRow.kt` | One channel row in the home list (Monogram ChatRows) + the name/marks row. |
| `android/app/src/main/java/com/Passkalchannel/home_EmptyState.kt` | Home empty state, like Monogram's FolderEmptyState: 96dp badge (32dp corners), title, body, entrance motion. |
| `android/app/src/main/java/com/Passkalchannel/home_FabMenu.kt` | Floating button (bottom end) that opens a Material 3 Expressive FAB menu with animated items. |
| `android/app/src/main/java/com/Passkalchannel/home_HomeActivity.kt` | Screen: home (Monogram chat list). |
| `android/app/src/main/java/com/Passkalchannel/profile_ProfileActivity.kt` | Screen: my profile (Monogram profile style). |
| `android/app/src/main/java/com/Passkalchannel/v11_Core.kt` | v11: bans (signed out at once), Passkal links that open inside the app, text formatting (bold / animated spoiler / https link), the ad at the top of every channel, the privacy policy page, and the "deleted channel" screens. |
| `android/app/src/main/java/com/Passkalchannel/v12_Push.kt` | Notifications for new posts. |
| `android/app/src/main/java/com/Passkalchannel/v13_Rx.kt` | v13: reactions on posts (one per account, the channel owner decides which ones) and the emoji panel in the write bar. |
| `android/app/src/main/java/com/Passkalchannel/v14_Pk.kt` | v14: Passkal's own animated emoji (x001 … x263). |
| `android/app/src/main/java/com/Passkalchannel/v15_Update.kt` | v15: only official, current copies of Passkal work. |
| `android/app/src/main/java/com/Passkalchannel/v16_Lock.kt` | v16: 2F key, the app lock. |
| `android/app/src/main/java/com/Passkalchannel/v17_RoomCore.kt` | v17: channel rooms (live voice). |
| `android/app/src/main/java/com/Passkalchannel/v17_RoomUi.kt` | v17: channel rooms, the screens. |
| `android/app/src/main/java/com/Passkalchannel/v18_Links.kt` | v18: links from outside the app, and channels whose owner banned you. |
| `android/app/src/main/java/com/Passkalchannel/v18_Members.kt` | v18: your channel's people. |
| `android/app/src/main/java/com/Passkalchannel/v18_Qr.kt` | v18: the channel's QR card. |
| `android/app/src/main/java/com/Passkalchannel/v18_QrCode.kt` | v18: QR codes, made on the phone (no library). |
| `android/app/src/main/java/com/Passkalchannel/v20_Attest.kt` | App attestation: proves to the server that requests come from the official, unmodified app (key attestation + signature). |
| `android/app/src/main/java/com/Passkalchannel/v20_LocalLock.kt` | v35: the key lives in the phone's StrongBox chip when it has one (Android 9+, a separate secure chip), otherwise in the usual hardware keystore. |
| `android/app/src/main/java/com/Passkalchannel/v20_Search.kt` | Search helpers: recent results cache and typing debounce for channel search. |
| `android/app/src/main/java/com/Passkalchannel/v20_Svg.kt` | An SVG icon as a Drawable, so it can sit inside a line of text (instead of an emoji). |
| `android/app/src/main/java/com/Passkalchannel/v20_Update.kt` | The server says a newer version exists (every answer carries it): check now, once per version. |
| `android/app/src/main/java/com/Passkalchannel/v20_Video.kt` | One picture from a video. |
| `android/app/src/main/java/com/Passkalchannel/v20_Voice.kt` | Voice messages: recording, waveform, and playback. |
| `android/app/src/main/java/com/Passkalchannel/v20_Youtube.kt` | Parked out of sight on another screen: playing, never touched. |
| `android/app/src/main/java/com/Passkalchannel/v21_Editor.kt` | v21: one editor for photos and videos (our own code; Telegram's editor was only looked at for the idea). |
| `android/app/src/main/java/com/Passkalchannel/v21_Fx.kt` | v21: picture and video adjustments (light, colour, curves, vignette, grain, sharpen), shared by the editor preview, the photo export (CPU) and the video export (GPU). |
| `android/app/src/main/java/com/Passkalchannel/v21_Gif.kt` | v21: moving channel pictures (GIF only, channels only). |
| `android/app/src/main/java/com/Passkalchannel/v21_Pack.kt` | v21: data files ship packed (assets/lang/*.bin, search/dict.bin, cfg/push.bin): gzip, then AES-CTR. |
| `android/app/src/main/java/com/Passkalchannel/v21_PullAvatar.kt` | v21: profile / channel page picture that grows when the page is pulled down (like Telegram): the circle turns into a full-width square; pulling up (or scrolling) shrinks it back. |
| `android/app/src/main/java/com/Passkalchannel/v21_TextSize.kt` | v21: text size and font (for weak eyes and taste). |
| `android/app/src/main/java/com/Passkalchannel/v22_Album.kt` | v22: albums. Several pictures (and up to 2 videos) in one post, laid out in one box like the big messengers: 2 side by side, 3 = one tall + two, 4 = 2x2, more = rows of 2 and 3. |
| `android/app/src/main/java/com/Passkalchannel/v22_Links.kt` | v22: private channels. |
| `android/app/src/main/java/com/Passkalchannel/v29_Photos.kt` | The channel's pictures (the main one + up to 9 more): on its page they follow one another by themselves with a line on top for each picture (the current one fills up), or by swiping tapping the sides. |
| `android/app/src/main/java/com/Passkalchannel/v2_Base.kt` | Base for every v2 screen: language (Arabic = right-to-left), Monogram colours, a host layer for snackbars, simple result callbacks, the photo permission and small helpers (copy, restart). |
| `android/app/src/main/java/com/Passkalchannel/v2_ChannelActivity.kt` | Screen: one channel (v2). |
| `android/app/src/main/java/com/Passkalchannel/v2_ChannelScreens.kt` | Screens: channel info (v2: Join / Leave, Mute, Pin tiles, tap the photo to open it) and create / edit channel (v2: the photo comes from the photo sheet and the crop tool, circle). |
| `android/app/src/main/java/com/Passkalchannel/v2_CropActivity.kt` | Photo editor screen (Telegram-style): Crop tab (straighten wheel, turn 90°, aspect ratios, resize the frame, pinch / double-tap zoom) and Adjust tab (brightness, contrast, saturation, warmth). |
| `android/app/src/main/java/com/Passkalchannel/v2_CropView.kt` | Photo editor pieces (inspired by Telegram's crop tool and uCrop): CropView (pinch, pan, double tap, resize the frame, grid, straighten, 90° turns, aspect ratios, circle for profile photos, colour adjustments), RotationWheel (±45°) and MgSlider. |
| `android/app/src/main/java/com/Passkalchannel/v2_HomeActivity.kt` | Screen: home (v2). Pin / unpin channels from the selection bar (pinned move to the top with a smooth slide, newest pin first), mute / unmute, delete; tidy rows with a small photo preview. |
| `android/app/src/main/java/com/Passkalchannel/v2_Lang.kt` | Languages: English / Arabic from assets/lang/en.json and assets/lang/ar.json. |
| `android/app/src/main/java/com/Passkalchannel/v2_Launcher.kt` | Launcher for Sketchware: the "Launcher Activity" box turns "passkal" into PasskalActivity. |
| `android/app/src/main/java/com/Passkalchannel/v2_Login.kt` | v2 login (same screens and motion as before) with the language switch on top, so every text follows English / العربية. |
| `android/app/src/main/java/com/Passkalchannel/v2_PhotoSheet.kt` | Photo picker bottom sheet (Telegram-style): all photos of the phone in a grid, numbered selection in the app's blue, caption + send at the bottom, tap a photo to open it (zoom, edit with the crop tool, select). |
| `android/app/src/main/java/com/Passkalchannel/v2_Photos.kt` | Full-screen photo viewer (Telegram-style): grows out of the tapped picture, pinch / double-tap zoom, swipe up or down to close, tap to hide the bars, ⋮ → Save to gallery (snackbar "Photo saved"). |
| `android/app/src/main/java/com/Passkalchannel/v2_PostView.kt` | One channel post, laid out neatly like Telegram: real picture (tap to open), text with links and code blocks, reactions inside the bubble, footer with views · edited · time. |
| `android/app/src/main/java/com/Passkalchannel/v2_Profile.kt` | Screens: my profile (v2: photo, @username, bio, Edit, Settings), edit profile (name ≤ 30, bio ≤ 150, username 4-8 English letters / numbers only, unique) and Settings (English / العربية). |
| `android/app/src/main/java/com/Passkalchannel/v2_RichText.kt` | Post text, done neatly: paragraphs with links / @mentions / #tags / `inline code`, ```code blocks``` (monospace, simple colours, horizontal scroll, Copy button), Arabic + English search that ignores case, diacritics (tashkeel), tatweel and the different forms of alef / yaa / taa marbuta. |
| `android/app/src/main/java/com/Passkalchannel/v2_Sheet.kt` | Material 3 bottom sheet (slides up, 28dp top corners, drag handle, swipe down to close), a list-of-actions sheet built on it, and a small Material 3 popup menu. |
| `android/app/src/main/java/com/Passkalchannel/v2_State.kt` | Extra saved state for v2 (kept apart from the old files): joined / pinned / muted channels, your profile (username, bio, photo), demo pictures and view counters. |
| `android/app/src/main/java/com/Passkalchannel/v30_Discuss.kt` | Discussions: the owner turns comments on for a channel (Settings → Discussions); every post then has "N comments" at its bottom and its own comments page. |
| `android/app/src/main/java/com/Passkalchannel/v31_Admins.kt` | Channel admins (like Telegram): the owner adds an admin by their account ID, picks what they may do, changes it or dismisses them at any time (all at once). |
| `android/app/src/main/java/com/Passkalchannel/v31_Profile.kt` | Profiles like Telegram: several pictures (the main one + up to 9 more, one after another with a line on top), a short bio, and one channel of your own shown under the bio. |
| `android/app/src/main/java/com/Passkalchannel/v33_Web.kt` | v33: a link shows what it leads to before it opens (title, words, site, picture: all read by the server, so the site never sees the reader), then opens inside the app (or in the browser). |
| `android/app/src/main/java/com/Passkalchannel/v34_Badges.kt` | v34: the gold badge for verified accounts too (next to the name in comments and on profiles), a channel that removed you answers with the "no-no" finger without being opened, and the finger itself drawn like a real ☝🏻 (light skin, shading, nail, knuckles) wagging left and right. |
| `android/app/src/main/java/com/Passkalchannel/v34_Camera.kt` | v34: the camera (CameraX 1.6.0, Google's official camera library). |
| `android/app/src/main/java/com/Passkalchannel/v34_Files.kt` | v34: files up to 3 GB (apps up to 1 GB). |
| `android/app/src/main/java/com/Passkalchannel/v34_Format.kt` | v34: richer text. Quotes, inline code, strike / underline / italic, code blocks with colours for about twenty languages, code found on its own in plain messages, and a tap on any code copies it. |
| `android/app/src/main/java/com/Passkalchannel/v34_Speed.kt` | Nothing should feel slow: the posts of your channels (and their pictures, and the comments of the newest posts) come down in the background — right after you sign in, every time the list syncs, and for the channels found by a search before you open them. |
| `android/app/src/main/java/com/Passkalchannel/v35_App.kt` | v35: switches from the dashboard (files, photos & videos, voices, round videos) and maintenance. |
| `android/app/src/main/java/com/Passkalchannel/v35_Brand.kt` | v35: Passkal's mark, the origami bird. |
| `android/app/src/main/java/com/Passkalchannel/v35_Caption.kt` | v35 Caption: one caption box for photos, albums and videos. |
| `android/app/src/main/java/com/Passkalchannel/v35_Channel.kt` | v35 inside a channel: the round arrow that takes you down to the newest post, with how many new ones came while you read above; 🔔 / 🔕 for the channel's staff: a silent post reaches everyone without ringing their phones; boosts: a bar on top (closed with ✕ it comes back after 3 hours), a sheet with t |
| `android/app/src/main/java/com/Passkalchannel/v35_Crop.kt` | v35 Crop: the free crop frame of the video editor. |
| `android/app/src/main/java/com/Passkalchannel/v35_Dm.kt` | v35: messages to a channel. |
| `android/app/src/main/java/com/Passkalchannel/v35_Drm.kt` | v35: the phone's Widevine DRM id (it survives a reinstall and, on most phones, a factory reset), so a banned phone can't simply start over. |
| `android/app/src/main/java/com/Passkalchannel/v35_Icons.kt` | v35 icons: 24x24 fill paths (Material Design icons, Apache License 2.0, same family as Icons20), drawn by SvgIcon. |
| `android/app/src/main/java/com/Passkalchannel/v35_LinkCard.kt` | v35 LinkCard: a post with a link shows what it leads to inside the channel (site, title, a few words and the page's picture), like Telegram, instead of a window. |
| `android/app/src/main/java/com/Passkalchannel/v35_Lock.kt` | v35: the lock closes every gap. |
| `android/app/src/main/java/com/Passkalchannel/v35_Peek.kt` | v35 Peek: hold a channel's picture in the list and its latest posts open in a card above the list (like Telegram). |
| `android/app/src/main/java/com/Passkalchannel/v35_Profile.kt` | v35: the channel's profile and settings. |
| `android/app/src/main/java/com/Passkalchannel/v35_Pulse.kt` | v35: always connected while the app is open. |
| `android/app/src/main/java/com/Passkalchannel/v35_Sched.kt` | v35 Sched: messages for later. |
| `android/app/src/main/java/com/Passkalchannel/v35_Shared.kt` | v35: a channel's media page with four sections: Media (photos and videos together) / Files / Links / Hashtags. |
| `android/app/src/main/java/com/Passkalchannel/v35_Story.kt` | v35: channel stories. |
| `android/app/src/main/java/com/Passkalchannel/v35_Text.kt` | v35 texts (generated by tools/texts35.py). |
| `android/app/src/main/java/com/Passkalchannel/v35_Ui.kt` | v35 building blocks shared by the new screens: a themed confirm card (the old white Android dialogs are gone), icons in rounded containers (one style for every button picture), the "no waiting" guard against double taps, and small helpers. |
| `android/app/src/main/java/com/Passkalchannel/v35_Video.kt` | v35: the full-screen video player is its own screen now (it used to be a dialog): it turns with the phone (sensor), fills every screen shape: notches and punch-holes (display cutouts), rounded corners, tall 20:9 screens and tablets, using the phone's own safe areas (no per-model list to age); pull i |
| `android/app/src/main/java/com/Passkalchannel/v36_Feedback.kt` | v36: "Send feedback": up to 600 characters and at most one picture, once every 3 days per account (the server decides; the screen only says "you sent feedback today"). |
| `android/app/src/main/java/com/Passkalchannel/v36_StoriesBar.kt` | v36: the stories row at the top of the channel list (as in Telegram): one circle per joined channel (private ones included) that has a story now, unseen first. |
| `android/app/src/main/java/com/Passkalchannel/v36_Warm.kt` | v36: what the start screen warms besides the channels' posts: the message lists of channels you run (so the inbox opens filled) and the stories of the channels you joined (the row at the top of the list). |
| `android/app/src/main/java/com/Passkalchannel/v37_PostLink.kt` | v37: a post's own link (passkalcom.web.app/p/<code>): "Copy post link" in the post's menu asks the server for the post's random code (made once, the same afterwards). |
| `android/app/src/main/java/com/Passkalchannel/v37_Round.kt` | v37: round video messages like Telegram: a circle in the channel that plays muted by itself once downloaded; a tap plays it with sound inside the circle (a white ring shows where it is, a finger on the ring moves it), another tap pauses. |
| `android/app/src/main/java/com/Passkalchannel/v38_Stickers.kt` | v38: Passkal's stickers (in the app's assets): a sheet from the bottom with the packs on top and their stickers below; a tap sends the sticker as a normal picture (not an emoji). |
| `android/app/src/main/java/com/Passkalchannel/v3_Channel.kt` | Channel screen v3: curved message bubbles, tap / long press a message for the Monogram menu (no trash button), the subscriber number rolls when you join, swipe-away snackbars, photo sheet with the new editor. |
| `android/app/src/main/java/com/Passkalchannel/v3_ChannelScreens.kt` | Channel info v3 (no ID row, subscriber number rolls on Join / Leave, swipe-away snackbar) and New / Edit channel v3: step 1 photo + name + description → arrow → step 2 Public (username) or Private (invite link, with "Revoke link": the old link stops working, a new random one is made). |
| `android/app/src/main/java/com/Passkalchannel/v3_Crop.kt` | Crop area v3 (copy of CropView with three changes): lighter shade outside the frame, the frame stays exactly where you drag it (no jump back), and a bigger 32dp grab zone for edges / corners. |
| `android/app/src/main/java/com/Passkalchannel/v3_Editor.kt` | Photo editor v3: the same crop + colour tools, opened as a full-screen layer over the current screen (no extra Activity, no manifest entry, nothing that can fail to open). |
| `android/app/src/main/java/com/Passkalchannel/v3_Files.kt` | Files for channels: the files sheet (recent files of the phone + "Browse" for any file, numbered selection, caption up to 600 letters, send), files kept inside the app, a private provider so other apps can open them, file cards, video thumbnails and a simple in-app video player. |
| `android/app/src/main/java/com/Passkalchannel/v3_Home.kt` | Home v3: same list, pin / mute / delete and smooth moves; it opens the v3 channel, new-channel and profile screens, and its snackbars can be swiped away. |
| `android/app/src/main/java/com/Passkalchannel/v3_Login.kt` | Login v3: the same screens as before, with first name and family name limited to 15 letters. |
| `android/app/src/main/java/com/Passkalchannel/v3_Media.kt` | Shared media of a channel: two tabs, Media (photos + videos in a 3-column grid) and Files (list). |
| `android/app/src/main/java/com/Passkalchannel/v3_Message.kt` | Channel message v3: curved bubble (round corners + soft tail on the last message of a group), real picture (tap to open), text with links and code blocks, reactions inside the bubble and a tidy footer: 👁 views · edited · time. |
| `android/app/src/main/java/com/Passkalchannel/v3_PhotoSheet.kt` | Photo sheet v3: same gallery grid, blue numbered selection, caption + send and photo preview, but editing opens the new in-place editor (PhotoEditor3), so crop and colours always work. |
| `android/app/src/main/java/com/Passkalchannel/v3_Profile.kt` | Profile v3: just your photo and name on top (no @username, no bio), then one card with "Edit profile" and the language setting, then Log out. |
| `android/app/src/main/java/com/Passkalchannel/v3_Settings.kt` | Settings (opened with ⚙️ on your profile): Download settings and Language. |
| `android/app/src/main/java/com/Passkalchannel/v3_Start.kt` | Start screen: opens Home or Login; when signed in, waits up to 2 seconds while channels, messages and stories are fetched in the background. |
| `android/app/src/main/java/com/Passkalchannel/v3_Ui.kt` | v3 building blocks: new texts (Tx3), a base screen with the swipe-away snackbar, the snackbar itself, a rolling subscriber counter, the curved message bubble, real view counts and the Monogram-style message menu (tap beside a message or long press). |
| `android/app/src/main/java/com/Passkalchannel/v6_Core.kt` | v6 core: every limit in one place, hashing, the device signature, the token vault and the API client. |
| `android/app/src/main/java/com/Passkalchannel/v6_Help.kt` | v6 Help: frequently asked questions + problems and their fixes. |
| `android/app/src/main/java/com/Passkalchannel/v6_Media.kt` | v6 picture intake: every picture is checked, re-drawn from its pixels and saved under a hash name with the Passkal stamp. |
| `android/app/src/main/java/com/Passkalchannel/v6_Report.kt` | v6 report: a bottom sheet in the same style as the others. |
| `android/app/src/main/java/com/Passkalchannel/v6_Search.kt` | v6 search: names in Arabic and English, @usernames, and a word book (assets/search/dict.bin, packed) so "اخبار" also finds "News Today" and "برمجة" finds "Kotlin Tips". |
| `android/app/src/main/java/com/Passkalchannel/v6_Text.kt` | v6 texts. Each one reads assets/lang/<language>.json and falls back to English. |
| `android/app/src/main/java/com/Passkalchannel/v6_Ui.kt` | v6 screen helpers: the ⋮ menu at the top, screenshot blocking for private channels, closing a channel with a slide to the right, and a message handed to the next screen. |
| `android/app/src/main/java/com/Passkalchannel/v6_Username.kt` | v6 usernames: one rule for people and channels (one shared name space, like Telegram). |
| `android/app/src/main/java/com/Passkalchannel/v7_Cloud.kt` | v7: channels and profile on the Passkal server. |
| `android/app/src/main/java/com/Passkalchannel/v7_Media.kt` | v7 pictures & files on the server (Cloudflare R2): upload, download with progress, the tiny blurred preview that travels inside each post, and where downloaded files are kept. |
| `android/app/src/main/java/com/Passkalchannel/v8_Delete.kt` | v8 Delete account (Settings): two steps. |
| `android/app/src/main/java/com/Passkalchannel/v8_Theme.kt` | v8 Theme: our colour themes (or the system's), and the chat background. |
| `android/app/src/main/java/com/Passkalchannel/v8_Watch.kt` | v8 Watch: records every problem from the moment the app opens until it closes — crashes, frozen screens (ANR), errors that were caught, failed requests, red messages shown to the user, low memory — with the phone, the app version, the screen and the last steps before it. |

## Android app: resources (design)

| File | Role |
|---|---|
| `android/app/src/main/res/layout/main.xml` | Android layout resource. |
| `android/app/src/main/res/values/colors.xml` | Android resource values (theme, colours, strings needed by the system). |
| `android/app/src/main/res/values/strings.xml` | Android resource values (theme, colours, strings needed by the system). |
| `android/app/src/main/res/values/styles.xml` | Android resource values (theme, colours, strings needed by the system). |
| `android/app/src/main/res/drawable/` (78 files) | Vector icon or shape drawable used by the app. |
| `android/app/src/main/res/drawable-xhdpi/` (1 files) | Vector icon or shape drawable used by the app. |
| `android/app/src/main/res/mipmap-anydpi-v26/` (2 files) | Launcher icon (the origami bird). |
| `android/app/src/main/res/mipmap-hdpi/` (2 files) | Launcher icon (the origami bird). |
| `android/app/src/main/res/mipmap-mdpi/` (2 files) | Launcher icon (the origami bird). |
| `android/app/src/main/res/mipmap-xhdpi/` (2 files) | Launcher icon (the origami bird). |
| `android/app/src/main/res/mipmap-xxhdpi/` (2 files) | Launcher icon (the origami bird). |
| `android/app/src/main/res/mipmap-xxxhdpi/` (2 files) | Launcher icon (the origami bird). |

## Android app: bundled assets

| File | Role |
|---|---|
| `android/app/src/main/assets/fonts/Almarai-Bold.ttf` | Bundled Arabic/Latin font. |
| `android/app/src/main/assets/fonts/Almarai-Regular.ttf` | Bundled Arabic/Latin font. |
| `android/app/src/main/assets/fonts/IBMPlexSansArabic-Bold.ttf` | Bundled Arabic/Latin font. |
| `android/app/src/main/assets/fonts/IBMPlexSansArabic-Medium.ttf` | Bundled Arabic/Latin font. |
| `android/app/src/main/assets/fonts/IBMPlexSansArabic-Regular.ttf` | Bundled Arabic/Latin font. |
| `android/app/src/main/assets/fonts/NotoNaskhArabic-VF.ttf` | Bundled Arabic/Latin font. |
| `android/app/src/main/assets/fonts/NotoSansArabic-VF.ttf` | Bundled Arabic/Latin font. |
| `android/app/src/main/assets/fonts/OFL-almarai.txt` | SIL Open Font License text of a bundled font. |
| `android/app/src/main/assets/fonts/OFL-ibmplexsansarabic.txt` | SIL Open Font License text of a bundled font. |
| `android/app/src/main/assets/fonts/OFL-notonaskharabic.txt` | SIL Open Font License text of a bundled font. |
| `android/app/src/main/assets/fonts/OFL-notosansarabic.txt` | SIL Open Font License text of a bundled font. |
| `android/app/src/main/assets/fonts/OFL-tajawal.txt` | SIL Open Font License text of a bundled font. |
| `android/app/src/main/assets/fonts/Tajawal-Bold.ttf` | Bundled Arabic/Latin font. |
| `android/app/src/main/assets/fonts/Tajawal-Medium.ttf` | Bundled Arabic/Latin font. |
| `android/app/src/main/assets/fonts/Tajawal-Regular.ttf` | Bundled Arabic/Latin font. |
| `android/app/src/main/assets/px/pk.bin` | Packed animated emoji (Passkal emoji pack). |
| `android/app/src/main/assets/stickers/p01/01.webp` | - |
| `android/app/src/main/assets/stickers/p01/02.webp` | - |
| `android/app/src/main/assets/stickers/p01/03.webp` | - |
| `android/app/src/main/assets/stickers/p01/04.webp` | - |
| `android/app/src/main/assets/stickers/p01/05.webp` | - |
| `android/app/src/main/assets/stickers/p01/06.webp` | - |
| `android/app/src/main/assets/stickers/p01/07.webp` | - |
| `android/app/src/main/assets/stickers/p01/08.webp` | - |
| `android/app/src/main/assets/stickers/p01/09.webp` | - |
| `android/app/src/main/assets/stickers/p01/10.webp` | - |
| `android/app/src/main/assets/stickers/p02/01.webp` | - |
| `android/app/src/main/assets/stickers/p02/02.webp` | - |
| `android/app/src/main/assets/stickers/p02/03.webp` | - |
| `android/app/src/main/assets/stickers/p02/04.webp` | - |
| `android/app/src/main/assets/stickers/p02/05.webp` | - |
| `android/app/src/main/assets/stickers/p02/06.webp` | - |
| `android/app/src/main/assets/stickers/p02/07.webp` | - |
| `android/app/src/main/assets/stickers/p02/08.webp` | - |
| `android/app/src/main/assets/stickers/p02/09.webp` | - |
| `android/app/src/main/assets/stickers/p02/10.webp` | - |
| `android/app/src/main/assets/stickers/p03/01.webp` | - |
| `android/app/src/main/assets/stickers/p03/02.webp` | - |
| `android/app/src/main/assets/stickers/p03/03.webp` | - |
| `android/app/src/main/assets/stickers/p03/04.webp` | - |
| `android/app/src/main/assets/stickers/p03/05.webp` | - |
| `android/app/src/main/assets/stickers/p03/06.webp` | - |
| `android/app/src/main/assets/stickers/p03/07.webp` | - |
| `android/app/src/main/assets/stickers/p03/08.webp` | - |
| `android/app/src/main/assets/stickers/p03/09.webp` | - |
| `android/app/src/main/assets/stickers/p03/10.webp` | - |
| `android/app/src/main/assets/stickers/p04/01.webp` | - |
| `android/app/src/main/assets/stickers/p04/02.webp` | - |
| `android/app/src/main/assets/stickers/p04/03.webp` | - |
| `android/app/src/main/assets/stickers/p04/04.webp` | - |
| `android/app/src/main/assets/stickers/p04/05.webp` | - |
| `android/app/src/main/assets/stickers/p04/06.webp` | - |
| `android/app/src/main/assets/stickers/p04/07.webp` | - |
| `android/app/src/main/assets/stickers/p04/08.webp` | - |
| `android/app/src/main/assets/stickers/p04/09.webp` | - |
| `android/app/src/main/assets/stickers/p04/10.webp` | - |
| `android/app/src/main/assets/stickers/p05/01.webp` | - |
| `android/app/src/main/assets/stickers/p05/02.webp` | - |
| `android/app/src/main/assets/stickers/p05/03.webp` | - |
| `android/app/src/main/assets/stickers/p05/04.webp` | - |
| `android/app/src/main/assets/stickers/p05/05.webp` | - |
| `android/app/src/main/assets/stickers/p05/06.webp` | - |
| `android/app/src/main/assets/stickers/p05/07.webp` | - |
| `android/app/src/main/assets/stickers/p05/08.webp` | - |
| `android/app/src/main/assets/stickers/p05/09.webp` | - |
| `android/app/src/main/assets/stickers/p05/10.webp` | - |
| `android/app/src/main/assets/stickers/p06/01.webp` | - |
| `android/app/src/main/assets/stickers/p06/02.webp` | - |
| `android/app/src/main/assets/stickers/p06/03.webp` | - |
| `android/app/src/main/assets/stickers/p06/04.webp` | - |
| `android/app/src/main/assets/stickers/p06/05.webp` | - |
| `android/app/src/main/assets/stickers/p06/06.webp` | - |
| `android/app/src/main/assets/stickers/p06/07.webp` | - |
| `android/app/src/main/assets/stickers/p06/08.webp` | - |
| `android/app/src/main/assets/stickers/p06/09.webp` | - |
| `android/app/src/main/assets/stickers/p06/10.webp` | - |
| `android/app/src/main/assets/stickers/p07/01.webp` | - |
| `android/app/src/main/assets/stickers/p07/02.webp` | - |
| `android/app/src/main/assets/stickers/p07/03.webp` | - |
| `android/app/src/main/assets/stickers/p07/04.webp` | - |
| `android/app/src/main/assets/stickers/p07/05.webp` | - |
| `android/app/src/main/assets/stickers/p07/06.webp` | - |
| `android/app/src/main/assets/stickers/p07/07.webp` | - |
| `android/app/src/main/assets/stickers/p07/08.webp` | - |
| `android/app/src/main/assets/stickers/p07/09.webp` | - |
| `android/app/src/main/assets/stickers/p07/10.webp` | - |
| `android/app/src/main/assets/stickers/p08/01.webp` | - |
| `android/app/src/main/assets/stickers/p08/02.webp` | - |
| `android/app/src/main/assets/stickers/p08/03.webp` | - |
| `android/app/src/main/assets/stickers/p08/04.webp` | - |
| `android/app/src/main/assets/stickers/p08/05.webp` | - |
| `android/app/src/main/assets/stickers/p08/06.webp` | - |
| `android/app/src/main/assets/stickers/p08/07.webp` | - |
| `android/app/src/main/assets/stickers/p08/08.webp` | - |
| `android/app/src/main/assets/stickers/p08/09.webp` | - |
| `android/app/src/main/assets/stickers/p08/10.webp` | - |
| `android/app/src/main/assets/stickers/p09/01.webp` | - |
| `android/app/src/main/assets/stickers/p09/02.webp` | - |
| `android/app/src/main/assets/stickers/p09/03.webp` | - |
| `android/app/src/main/assets/stickers/p09/04.webp` | - |
| `android/app/src/main/assets/stickers/p09/05.webp` | - |
| `android/app/src/main/assets/stickers/p09/06.webp` | - |
| `android/app/src/main/assets/stickers/p09/07.webp` | - |
| `android/app/src/main/assets/stickers/p09/08.webp` | - |
| `android/app/src/main/assets/stickers/p09/09.webp` | - |
| `android/app/src/main/assets/stickers/p09/10.webp` | - |
| `android/app/src/main/assets/stickers/p10/01.webp` | - |
| `android/app/src/main/assets/stickers/p10/02.webp` | - |
| `android/app/src/main/assets/stickers/p10/03.webp` | - |
| `android/app/src/main/assets/stickers/p10/04.webp` | - |
| `android/app/src/main/assets/stickers/p10/05.webp` | - |
| `android/app/src/main/assets/stickers/p10/06.webp` | - |
| `android/app/src/main/assets/stickers/p10/07.webp` | - |
| `android/app/src/main/assets/stickers/p10/08.webp` | - |
| `android/app/src/main/assets/stickers/p10/09.webp` | - |
| `android/app/src/main/assets/stickers/p10/10.webp` | - |
| `android/app/src/main/assets/stickers/p11/01.webp` | - |
| `android/app/src/main/assets/stickers/p11/02.webp` | - |
| `android/app/src/main/assets/stickers/p11/03.webp` | - |
| `android/app/src/main/assets/stickers/p11/04.webp` | - |
| `android/app/src/main/assets/stickers/p11/05.webp` | - |
| `android/app/src/main/assets/stickers/p11/06.webp` | - |
| `android/app/src/main/assets/stickers/p11/07.webp` | - |
| `android/app/src/main/assets/stickers/p11/08.webp` | - |
| `android/app/src/main/assets/stickers/p11/09.webp` | - |
| `android/app/src/main/assets/stickers/p11/10.webp` | - |
| `android/app/src/main/assets/stickers/p12/01.webp` | - |
| `android/app/src/main/assets/stickers/p12/02.webp` | - |
| `android/app/src/main/assets/stickers/p12/03.webp` | - |
| `android/app/src/main/assets/stickers/p12/04.webp` | - |
| `android/app/src/main/assets/stickers/p12/05.webp` | - |
| `android/app/src/main/assets/stickers/p12/06.webp` | - |
| `android/app/src/main/assets/stickers/p12/07.webp` | - |
| `android/app/src/main/assets/stickers/p12/08.webp` | - |
| `android/app/src/main/assets/stickers/p12/09.webp` | - |
| `android/app/src/main/assets/stickers/p12/10.webp` | - |
| `android/app/src/main/assets/stickers/p13/01.webp` | - |
| `android/app/src/main/assets/stickers/p13/02.webp` | - |
| `android/app/src/main/assets/stickers/p13/03.webp` | - |
| `android/app/src/main/assets/stickers/p13/04.webp` | - |
| `android/app/src/main/assets/stickers/p13/05.webp` | - |
| `android/app/src/main/assets/stickers/p13/06.webp` | - |
| `android/app/src/main/assets/stickers/p13/07.webp` | - |
| `android/app/src/main/assets/stickers/p13/08.webp` | - |
| `android/app/src/main/assets/stickers/p13/09.webp` | - |
| `android/app/src/main/assets/stickers/p13/10.webp` | - |
| `android/app/src/main/assets/stickers/p14/01.webp` | - |
| `android/app/src/main/assets/stickers/p14/02.webp` | - |
| `android/app/src/main/assets/stickers/p14/03.webp` | - |
| `android/app/src/main/assets/stickers/p14/04.webp` | - |
| `android/app/src/main/assets/stickers/p14/05.webp` | - |
| `android/app/src/main/assets/stickers/p14/06.webp` | - |
| `android/app/src/main/assets/stickers/p14/07.webp` | - |
| `android/app/src/main/assets/stickers/p14/08.webp` | - |
| `android/app/src/main/assets/stickers/p14/09.webp` | - |
| `android/app/src/main/assets/stickers/p14/10.webp` | - |
| `android/app/src/main/assets/wallpapers/` (12 files) | Chat background image (dark / light). |

## Android app: packed data

| File | Role |
|---|---|
| `android/app/packed/cfg/push.json` | Push configuration read at start (placeholder values here; the real file is generated by CI from secrets). |
| `android/app/packed/lang/ar.json` | All Arabic texts of the app (Modern Standard Arabic), generated by tools/texts.py and tools/texts35.py. |
| `android/app/packed/lang/en.json` | All English texts of the app, generated by tools/texts.py and tools/texts35.py. |
| `android/app/packed/search/dict.json` | Search dictionary: Arabic/English spelling variants used to match channel names. |

## Android app: build and tools

| File | Role |
|---|---|
| `android/app/build.gradle` | The app module: SDK levels, version, build types, signing hooks (values come from CI secrets), dependencies. |
| `android/app/proguard-rules.pro` | R8 / ProGuard rules for release builds. |
| `android/app/src/main/AndroidManifest.xml` | Android manifest: screens, permissions, services (push), file provider. |
| `android/build.gradle` | Gradle root build file: Android Gradle Plugin and Kotlin plugin versions. |
| `android/gradle.properties` | Gradle and AndroidX options. |
| `android/settings.gradle` | Gradle settings: repositories (Google, Maven Central, Huawei) and the app module. |
| `android/tools/hosting_release.sh` | Builds the website for release: strips whitespace and comments from public JS/CSS and checks syntax. |
| `android/tools/texts.py` | Text table (English + Arabic) for the older screens; generates the Tx6 object and the language files. |
| `android/tools/texts35.py` | Text table (English + Arabic) for v35+ screens; generates v35_Text.kt (Tx35) and merges keys into the language files. |

## Server: Cloudflare Worker source parts

| File | Role |
|---|---|
| `server/worker/src/p10_rooms.js` | channel rooms: live voice (Cloudflare Realtime SFU + one Durable Object per channel) Zero trust: the phone never holds the SFU keys and never decides anything. |
| `server/worker/src/p11_members.js` | v18: subscribers, channel bans, the public channel page, inactive accounts Subscribers: channels/<id>/members/<uid> {uid, joined_at} (newest first, for the owner's list). |
| `server/worker/src/p12_av.js` | voice messages and videos (R2) |
| `server/worker/src/p13_attest.js` | app attestation (Android key attestation, checked here) |
| `server/worker/src/p14_web.js` | iPhone web app (PWA): gateway trust, web push, settings |
| `server/worker/src/p15_links.js` | private channels: invite links, join requests, the channel registry invites/{code} = { channel, kind: "main" / "temp", max (0 = no limit), used, until (null = no time limit), off }. |
| `server/worker/src/p16_discuss.js` | discussions (comments under each post) The owner turns them on for a channel (Settings → Discussions). |
| `server/worker/src/p17_admins.js` | channel admins The owner makes someone an admin (found by their account ID; they must already be in the channel) and picks what they may do. |
| `server/worker/src/p18_pics.js` | pictures like Telegram (an account's or a channel's) "Change picture" never throws the old one away: the new picture becomes the main one and the old main one moves next to it (up to 9 besides the main one; the oldest beyond that is deleted). |
| `server/worker/src/p19_interests.js` | channel interests, targeted ads, verification Every new channel picks ONE interest (required). |
| `server/worker/src/p1_entry.js` | Passkal API — Cloudflare Worker, step 5 (v11): everything of step 4 (accounts, key login, tokens, profile, channels, search, posts, pictures on R2, views, unread numbers, invite links, reports, deleting your account, error / crash log) plus: bans with a 3-day window, deleted-channel tombstones, the |
| `server/worker/src/p20_files.js` | files: up to 3 GB (apps up to 1 GB), sent in 8 MB pieces to R2 What is closed here (known attacks on messengers): A program dressed as a video or a picture (Telegram "EvilVideo", 2024): the type comes from the bytes, never from what the phone says. |
| `server/worker/src/p21_adreq.js` | ad requests from passkalcom.web.app/passkalads (v34) 1. |
| `server/worker/src/p22_v35.js` | v35 Feature switches + maintenance (dashboard), channel extras (welcome message, colour, room picture, auto-delete, restrict, messages to the channel, stories, boosts, similar channels), emoji status, 2F tries typed on the phone's own check, the phone's DRM id against ban evasion, and verification r |
| `server/worker/src/p23_legal.js` | v35: the privacy policy and terms of use of 10 December 2026 (Arabic + English) Served until the dashboard saves a newer text (then the saved one wins, as before). |
| `server/worker/src/p24_load.js` | v36: counters off KV (no daily write cap, no "one write per second per key") Rate limits, upload slots and "busy" marks live in a few Durable Objects (the same class as the rooms, under the names lim-0 … lim-7). |
| `server/worker/src/p25_feedback.js` | v36: feedback (app and website) The app: up to 600 characters and at most one picture, once every 3 days per account. |
| `server/worker/src/p26_postlinks.js` | v37: post links (passkalcom.web.app/p/<code>) |
| `server/worker/src/p2_accounts.js` | accounts & sign-in |
| `server/worker/src/p3_channels.js` | channels |
| `server/worker/src/p4_bans.js` | bans: 3 days to change our mind, then everything goes Ban: signed out at once; the key, the phone id and (network + phone model together) can't sign in or make accounts; the channels show "deleted for breaking the rules" to everyone; nothing is deleted yet (that is the 3-day backup) and the channel |
| `server/worker/src/p5_admin.js` | dashboard (karwanroot) API Sign-in: e-mail + password checked by Firebase Authentication (the Worker asks Google), and the e-mail must be in the ADMIN_EMAILS secret. |
| `server/worker/src/p6_core.js` | error & crash log |
| `server/worker/src/p7_push.js` | push notifications: FCM (phones with Google) and Push Kit (Huawei) One topic per channel, named with a secret (HMAC): nobody can guess a private channel's topic and listen to it from their own app. |
| `server/worker/src/p8_release.js` | app releases: the APK on the official website The dashboard uploads an APK; the server checks it is signed with OUR key (OFFICIAL_SIGS) before it goes online, keeps it on R2, and serves it at /dl/passkal.apk. |
| `server/worker/src/p9_lock.js` | 2F key: the app lock (a 4-digit code, checked only here) The code is kept as HMAC(PEPPER, uid/code) in locks/{uid}; the phone never knows it. |

## Server: build, tests and helpers

| File | Role |
|---|---|
| `server/pwa_worker/test.mjs` | Small Cloudflare Worker serving the iPhone web version. |
| `server/pwa_worker/worker.js` | Small Cloudflare Worker serving the iPhone web version. |
| `server/worker/att_fixture.mjs` | Test fixture: a sample Android key-attestation certificate chain for the attestation tests. |
| `server/worker/build.sh` | Joins the worker source parts (src/p1..p25) into one Cloudflare Worker file and checks it. |
| `server/worker/clean.sh` | Makes worker.clean.js: the worker with every comment removed, checked token by token and by the full test suite. |
| `server/worker/dict_line.js` | Word list used by the server-side search normaliser. |
| `server/worker/make_fixtures.py` | Creates the small media files used by the tests. |
| `server/worker/test.mjs` | End-to-end tests of the whole API against a fake Firestore, KV, R2 and Durable Objects (run: node test.mjs). |
| `server/worker/tools/same.mjs` | Compares two JavaScript files token by token (and line breaks between tokens) to prove they are the same program. |
| `server/worker/tools/strip.mjs` | Removes comments using the acorn parser's exact comment positions; strings and templates are never touched. |
| `server/worker/fixtures/` (6 files) | Small test media file used by test.mjs. |

## Website: open-source viewer snapshot

`web/public/opensource/f/*` (147 files): plain-text copies of source files shown by the website's open-source page.

## Website and admin dashboard

| File | Role |
|---|---|
| `web/.firebaserc` | Firebase project alias used by the deploy command. |
| `web/firebase.json` | Firebase Hosting configuration: routes, security headers (CSP), caching. |
| `web/public/404.html` | Page shown for unknown addresses. |
| `web/public/PasskalBugs/index.html` | - |
| `web/public/Thankspasskal/index.html` | - |
| `web/public/assets/apple-touch-icon.png` | Logo or icon image used by the website. |
| `web/public/assets/channel.js` | Public channel preview page (/c/name): loads the channel and offers to open the app. |
| `web/public/assets/download.js` | Download page logic: reads the latest APK details from the server. |
| `web/public/assets/email-logo.png` | Logo or icon image used by the website. |
| `web/public/assets/icon-192.png` | Logo or icon image used by the website. |
| `web/public/assets/icon-512.png` | Logo or icon image used by the website. |
| `web/public/assets/icon-maskable-512.png` | Logo or icon image used by the website. |
| `web/public/assets/icon.svg` | Logo or icon image used by the website. |
| `web/public/assets/logo.svg` | Logo or icon image used by the website. |
| `web/public/assets/mark-light.svg` | Logo or icon image used by the website. |
| `web/public/assets/mark.svg` | Logo or icon image used by the website. |
| `web/public/assets/og.png` | Logo or icon image used by the website. |
| `web/public/assets/post.js` | - |
| `web/public/assets/privacy.js` | Loads and shows the privacy policy and terms from the server. |
| `web/public/assets/site.css` | Shared style of the public website pages. |
| `web/public/assets/site.js` | Language switch (Arabic / English), side menu and the website feedback form. |
| `web/public/assets/thanks.js` | - |
| `web/public/c/index.html` | Public channel preview page. |
| `web/public/download/index.html` | Direct APK download page. |
| `web/public/favicon.png` | Website tab icon. |
| `web/public/index.html` | Home page of the official website (classic layout, side menu, feedback form). |
| `web/public/opensource/index.html` | Open-source page of the website (code viewer and notices). |
| `web/public/opensource/os.css` | Open-source page of the website (code viewer and notices). |
| `web/public/opensource/os.js` | Open-source page of the website (code viewer and notices). |
| `web/public/opensource/tree.json` | Open-source page of the website (code viewer and notices). |
| `web/public/p/index.html` | - |
| `web/public/passkalpay/index.html` | Payment instructions page for ads. |
| `web/public/passkalpay/pay.css` | Payment instructions page for ads. |
| `web/public/passkalpay/pay.js` | Payment instructions page for ads. |
| `web/public/privacy/index.html` | Privacy policy page. |
| `web/public/terms/index.html` | Terms of use page. |
| `web/public/apple/` (12 files) | iPhone web version (PWA) of Passkal. |
| `web/public/karwanroot/` (3 files) | Admin dashboard (sign-in, users, channels, ads, verification, feedback, errors, features switches, releases). |
| `web/public/passkalads/` (3 files) | Passkal Ads: the public form to request an ad (e-mail code, captcha, invoice). |
| `web/public/verification/` (3 files) | Channel verification request page (e-mail code, proof video upload). |
