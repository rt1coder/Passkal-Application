# Server API

All app requests are `POST` with a JSON body, signed by the app (request id, device id, app signature) and authorised with a short-lived access token. The server checks every limit and every right; the app is never trusted.

## App and dashboard endpoints

| Path | Handler |
|---|---|
| `/v1/accounts` | `createAccount` |
| `/v1/admin/activity` | `adminActivity` |
| `/v1/admin/adreq/ban` | `adminAdreqBan` |
| `/v1/admin/adreq/invoice` | `adminAdreqInvoice` |
| `/v1/admin/adreq/list` | `adminAdreqList` |
| `/v1/admin/adreq/publish` | `adminAdreqPublish` |
| `/v1/admin/adreq/reply` | `adminAdreqReply` |
| `/v1/admin/ads` | `adminAds` |
| `/v1/admin/ads/create` | `adminAdCreate` |
| `/v1/admin/ads/pay` | `adminAdsPay` |
| `/v1/admin/ads/rate` | `adminAdsRate` |
| `/v1/admin/ads/reports` | `adminAdReports` |
| `/v1/admin/ads/reports/close` | `adminAdReportsClose` |
| `/v1/admin/ads/stop` | `adminAdStop` |
| `/v1/admin/app/links` | `adminAppLinks` |
| `/v1/admin/app/min` | `adminAppMin` |
| `/v1/admin/ban` | `adminBan` |
| `/v1/admin/bans` | `adminBans` |
| `/v1/admin/channel` | `adminChannel` |
| `/v1/admin/channel/delete` | `adminChannelDelete` |
| `/v1/admin/channels/log` | `adminChannelsLog` |
| `/v1/admin/errors` | `adminErrors` |
| `/v1/admin/errors/detail` | `adminErrorDetail` |
| `/v1/admin/errors/mark` | `adminErrorMark` |
| `/v1/admin/features/get` | `featuresOut` |
| `/v1/admin/features/set` | `adminFeaturesSet` |
| `/v1/admin/feedback/list` | `adminFeedbackList` |
| `/v1/admin/feedback/mark` | `adminFeedbackMark` |
| `/v1/admin/feedback/photo` | `adminFeedbackPhoto` |
| `/v1/admin/interests` | `adminInterests` |
| `/v1/admin/jobs/run` | `await` |
| `/v1/admin/log` | `adminLog` |
| `/v1/admin/logout` | `adminLogout` |
| `/v1/admin/official/edit` | `adminOfficialEdit` |
| `/v1/admin/official/get` | `adminOfficialGet` |
| `/v1/admin/official/post` | `adminOfficialPost` |
| `/v1/admin/official/save` | `adminOfficialSave` |
| `/v1/admin/overview` | `adminOverview` |
| `/v1/admin/posts/delete` | `adminPostDelete` |
| `/v1/admin/privacy/save` | `adminLegalSave` |
| `/v1/admin/purge` | `adminPurgeNow` |
| `/v1/admin/pwa` | `adminPwa` |
| `/v1/admin/pwa/get` | `await` |
| `/v1/admin/reports` | `adminReports` |
| `/v1/admin/reports/close` | `adminReportsClose` |
| `/v1/admin/rooms` | `adminRooms` |
| `/v1/admin/rooms/cfg` | `adminRoomsCfg` |
| `/v1/admin/rooms/end` | `adminRoomsEnd` |
| `/v1/admin/stats` | `adminStats` |
| `/v1/admin/terms/save` | `adminLegalSave` |
| `/v1/admin/thanks/add` | `adminThanksAdd` |
| `/v1/admin/thanks/delete` | `adminThanksDelete` |
| `/v1/admin/thanks/list` | `adminThanksList` |
| `/v1/admin/unban` | `adminUnban` |
| `/v1/admin/user` | `adminUser` |
| `/v1/admin/users` | `adminUsers` |
| `/v1/admin/verified` | `adminVerified` |
| `/v1/admin/verified/users` | `adminVerifiedUsers` |
| `/v1/admin/verify` | `adminVerify` |
| `/v1/admin/verify/user` | `adminVerifyUser` |
| `/v1/admin/verreq/approve` | `adminVerreqApprove` |
| `/v1/admin/verreq/ban` | `adminVerreqBan` |
| `/v1/admin/verreq/list` | `adminVerreqList` |
| `/v1/admin/verreq/reply` | `adminVerreqReply` |
| `/v1/admin/verreq/vurl` | `adminVerreqVurl` |
| `/v1/admins/find` | `adminFind` |
| `/v1/admins/list` | `adminsList` |
| `/v1/admins/remove` | `adminRemove` |
| `/v1/admins/set` | `adminSet` |
| `/v1/ads/current` | `adCurrent` |
| `/v1/ads/report` | `adReport` |
| `/v1/attest/nonce` | `attestNonce` |
| `/v1/attest/verify` | `attestVerify` |
| `/v1/auth/key` | `keyLogin` |
| `/v1/auth/logout` | `logout` |
| `/v1/auth/refresh` | `refresh` |
| `/v1/boosts/add` | `boostAdd` |
| `/v1/boosts/get` | `boostGet` |
| `/v1/channels/ban` | `channelBan` |
| `/v1/channels/bans` | `channelBans` |
| `/v1/channels/create` | `const` |
| `/v1/channels/delete` | `channelDelete` |
| `/v1/channels/interest` | `channelInterest` |
| `/v1/channels/join` | `channelJoin` |
| `/v1/channels/leave` | `channelJoin` |
| `/v1/channels/members` | `channelMembers` |
| `/v1/channels/mine` | `channelsMine` |
| `/v1/channels/owner_id` | `channelOwnerId` |
| `/v1/channels/photos` | `channelPhotos` |
| `/v1/channels/pic` | `channelPic` |
| `/v1/channels/reactions` | `channelReactions` |
| `/v1/channels/restrict` | `channelRestrict` |
| `/v1/channels/restricted` | `restrictState` |
| `/v1/channels/settings` | `channelSettings` |
| `/v1/channels/similar` | `channelsSimilar` |
| `/v1/channels/unban` | `channelUnban` |
| `/v1/channels/update` | `channelUpdate` |
| `/v1/comments/add` | `commentAdd` |
| `/v1/comments/clear` | `commentsClear` |
| `/v1/comments/close` | `commentsClose` |
| `/v1/comments/delete` | `commentDelete` |
| `/v1/comments/list` | `commentsList` |
| `/v1/comments/react` | `commentReact` |
| `/v1/discuss/post` | `discussPost` |
| `/v1/discuss/set` | `discussSet` |
| `/v1/discuss/slow` | `discussSlow` |
| `/v1/dm/block` | `dmBlock` |
| `/v1/dm/clear` | `dmClear` |
| `/v1/dm/delete` | `dmDelete` |
| `/v1/dm/list` | `dmList` |
| `/v1/dm/send` | `dmSend` |
| `/v1/dm/state` | `dmState` |
| `/v1/dm/threads` | `dmThreads` |
| `/v1/feedback/send` | `feedbackAdd` |
| `/v1/file/abort` | `fileAbort` |
| `/v1/file/finish` | `fileFinish` |
| `/v1/file/start` | `const` |
| `/v1/hashtag` | `hashtagChannels` |
| `/v1/invite` | `inviteOpen` |
| `/v1/link/image` | `linkImage` |
| `/v1/link/preview` | `linkPreview` |
| `/v1/links/create` | `linkCreate` |
| `/v1/links/joins` | `linkJoins` |
| `/v1/links/list` | `linksList` |
| `/v1/links/revoke` | `linkRevoke` |
| `/v1/lock/alive` | `lockAlive` |
| `/v1/lock/away` | `lockAway` |
| `/v1/lock/fail` | `lockFail` |
| `/v1/lock/lock` | `lockNow` |
| `/v1/lock/set` | `lockSet` |
| `/v1/lock/status` | `lockStatus` |
| `/v1/lock/unlock` | `lockUnlock` |
| `/v1/lock/verify` | `lockVerify` |
| `/v1/me/channel` | `meChannel` |
| `/v1/me/delete` | `meDelete` |
| `/v1/me/get` | `meGet` |
| `/v1/me/photos` | `mePhotos` |
| `/v1/me/pic` | `mePic` |
| `/v1/me/selfdestruct/get` | `sdGet` |
| `/v1/me/selfdestruct/set` | `sdSet` |
| `/v1/me/status` | `meStatus` |
| `/v1/me/update` | `meUpdate` |
| `/v1/media/url` | `videoUrl` |
| `/v1/posts/batch` | `postsBatch` |
| `/v1/posts/create` | `const` |
| `/v1/posts/delete` | `const` |
| `/v1/posts/delete_many` | `const` |
| `/v1/posts/edit` | `const` |
| `/v1/posts/link` | `postLink` |
| `/v1/posts/link_open` | `postLinkOpen` |
| `/v1/posts/list` | `postsList` |
| `/v1/posts/pin` | `const` |
| `/v1/posts/react` | `postReact` |
| `/v1/posts/schedule` | `schedAdd` |
| `/v1/posts/scheduled` | `schedList` |
| `/v1/posts/unschedule` | `schedDel` |
| `/v1/posts/view` | `postsView` |
| `/v1/privacy` | `privacyGet` |
| `/v1/push/mute` | `pushMute` |
| `/v1/push/register` | `pushRegister` |
| `/v1/reports` | `reportCreate` |
| `/v1/requests/approve` | `approveSet` |
| `/v1/requests/decide` | `requestDecide` |
| `/v1/requests/list` | `requestsList` |
| `/v1/rooms/create` | `roomsCreate` |
| `/v1/rooms/end` | `roomsEnd` |
| `/v1/rooms/join` | `roomsJoin` |
| `/v1/rooms/live` | `roomsLive` |
| `/v1/rooms/status` | `roomsStatus` |
| `/v1/search` | `search` |
| `/v1/stories/add` | `const` |
| `/v1/stories/delete` | `storyDelete` |
| `/v1/stories/feed` | `storiesFeed` |
| `/v1/stories/list` | `storiesList` |
| `/v1/stories/view` | `storyView` |
| `/v1/stories/viewers` | `storyViewers` |
| `/v1/terms` | `termsGet` |
| `/v1/usernames/check` | `usernameCheck` |
| `/v1/users/profile` | `userProfile` |
| `/v1/video/abort` | `videoAbort` |
| `/v1/video/finish` | `videoFinish` |
| `/v1/video/start` | `const` |

## Public endpoints (website, no account)

- `/dl/passkal.apk`
- `/v1/public/`
- `/v1/public/adreq/`
- `/v1/public/ads`
- `/v1/public/app`
- `/v1/public/assetlinks`
- `/v1/public/channel`
- `/v1/public/chphoto`
- `/v1/public/features`
- `/v1/public/feedback`
- `/v1/public/post`
- `/v1/public/pphoto`
- `/v1/public/privacy`
- `/v1/public/pwa`
- `/v1/public/terms`
- `/v1/public/thanks`
- `/v1/public/thanksphoto`
- `/v1/public/verreq/`
- `/v1/v/`
