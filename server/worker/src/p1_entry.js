// Passkal API — Cloudflare Worker, step 5 (v11): everything of step 4 (accounts, key login, tokens,
// profile, channels, search, posts, pictures on R2, views, unread numbers, invite links, reports,
// deleting your account, error / crash log) plus: bans with a 3-day window, deleted-channel
// tombstones, the official Passkal channel, ads, text formatting (bold / spoiler / link),
// the privacy policy, server load numbers, and the admin dashboard API (/v1/admin/*).
// Paste this whole file into: Workers & Pages → passkalapp → Edit code → worker.js → Deploy.
//
// Needs (Settings → Variables and Secrets): bindings LIMITS (KV) + MEDIA (R2);
// secrets FIREBASE_SA, PEPPER, JWT_SECRET (as before) and, new for the dashboard:
//   FIREBASE_API_KEY  = the Firebase "Web API key" (Project settings → General)
//   ADMIN_EMAILS      = the dashboard e-mail(s), comma-separated
// Optional: ADMIN_ORIGINS (dashboard sites, default passkalcom.web.app + passkalcom.firebaseapp.com),
//   CF_API_TOKEN + CF_ACCOUNT_ID (Cloudflare's own Worker numbers on the dashboard), OFFICIAL_SIGS.
// Needs a Cron Trigger (Settings → Triggers → Cron): */10 * * * *  (bans after 3 days, cleaning).
//
// Nothing secret is ever written to the logs: no keys, tokens, passwords or the service account.

const ACCESS_TTL = 600; // seconds (10 minutes)
const REFRESH_DAYS = 60;
// v35: one account per phone (by its id and by its DRM id): no spam accounts, no coming back after a ban.
const ACCOUNTS_PER_DEVICE = 1;
const NEW_ACCOUNTS_PER_IP_PER_DAY = 5;
const KEY_FAILS_PER_IP_PER_HOUR = 10;
const NAME_MAX = 15;
const USERNAME_MIN = 5;
const USERNAME_MAX = 15;
const MAX_BODY = 16 * 1024;
const ADMIN_BODY = 64 * 1024;
const CHANNELS_PER_ACCOUNT = 10;
const TITLE_MAX = 15;
const ABOUT_MAX = 150;
const PERSON_NAME_MAX = 31;
const SEARCH_MAX = 60;
const MESSAGE_MAX = 4000;
const OFFICIAL_MESSAGE_MAX = 4000;
const FILE_MAX = 20 * 1024 * 1024;
const ADMIN_FILE_MAX = 10 * 1024 * 1024;
const PHOTOS_PER_DAY = 20;
const PHOTO_SIDE_MAX = 4096;
const POSTS_PAGE = 50;
const REPORT_NOTE_MAX = 300;
const LOG_BODY_MAX = 96 * 1024;
const BAN_DAYS = 3;
const TOMB_DAYS = 30;
const LINK_MAX = 30; // a link inside a message (formatting): https only, 30 characters at most
const ENTS_MAX = 50;
// Privacy policy and terms: written freely from the dashboard (no practical limit; a store document holds ~1 MB).
const PRIVACY_MAX = 200000;
// Reactions: one per account per post, from this fixed list (the app has the same list, same order).
// + Passkal's animated emoji (x001 … x604), also usable inside posts (formatting type "e").
const PK_COUNT = 604;
const PK_IDS = Array.from({ length: PK_COUNT }, (_, i) => `x${String(i + 1).padStart(3, "0")}`);
const RX_CODES = [...Array.from({ length: 42 }, (_, i) => `r${String(i + 1).padStart(2, "0")}`), ...PK_IDS];
const RX_SOME_MAX = 12; // "only these": at most 12 chosen by the channel owner
const RX_PER_MINUTE = 60;
const AD_TITLE_MAX = 60;
const AD_BODY_MAX = 500;
const AD_LINK_MAX = 200;
const AD_HOURS = [24, 48, 72];
const ADMIN_TTL = 1800; // dashboard sign-in: 30 minutes
const ADMIN_LOGIN_FAILS = 5; // per IP per 15 minutes
const OFFICIAL_ID = 999999999999; // the Passkal channel (everyone has it, only the dashboard posts)
const ADMIN_UID = "__admin__";
const DEFAULT_ORIGINS = "https://passkalcom.web.app,https://passkalcom.firebaseapp.com";
const DELETE_REASONS = new Set([
  "no_need", "tech_issues", "expectations", "hard_to_use", "uncomfortable", "privacy",
  "bad_experience", "better_app", "no_benefit", "notifications", "account_issues", "personal",
]);

const RESERVED = new Set([
  "admin", "administrator", "support", "help", "helpdesk", "official", "system", "settings", "security",
  "root", "staff", "team", "moderator", "owner", "verify", "verified", "telegram", "null", "undefined",
  "about", "contact", "privacy", "terms", "report", "reports", "abuse", "notifications", "service",
  "karwanroot", "dashboard", "ads",
]);

/** How bad each report reason is (5 = act now). The dashboard sorts by this. */
const SEVERITY = {
  acc_threat: 5, msg_threat: 5, con_violence: 5, con_illegal: 5, acc_doxx: 5,
  msg_info: 4, acc_fraud: 4, msg_scam: 4, con_hate: 4, acc_harass: 4, msg_harass: 4, con_media: 4,
  acc_abuse: 3, con_violating: 3, acc_inapp: 3, acc_unethical: 3, acc_fake: 3, con_fake: 3, msg_links: 3, oth_privacy: 3,
  oth_suspicious: 2, oth_misuse: 2, oth_terms: 2, acc_spam: 2, msg_flood: 2, con_stolen: 2,
  con_ads: 1, oth_other: 1,
};

export default {
  async fetch(request, env, ctx) {
    env = wrapEnv(env);
    const t0 = Date.now();
    const path = new URL(request.url).pathname;
    let res;
    try {
      res = await route(request, env, ctx);
    } catch (e) {
      if (e instanceof ApiError) {
        count(`code_${e.code}`);
        res = json({ error: e.code, ...(e.extra || {}) }, e.status);
      } else {
        console.error("unhandled", e && e.message);
        count("unhandled");
        res = json({ error: "server" }, 500);
      }
    }
    res = withCors(request, env, res, path);
    // v35: every answer tells the app the newest version on the site, so an update shows within moments (even mid-use).
    if (path.startsWith("/v1/") && !path.startsWith("/v1/admin/") && res.status !== 101 && !res.webSocket && relCache.v && relCache.v.code) {
      try {
        res = new Response(res.body, res);
        res.headers.set("X-App-Latest", String(relCache.v.code));
      } catch {}
    }
    record(groupOf(path), res.status, Date.now() - t0);
    later(ctx, flushMetrics(env));
    return res;
  },

  /** Cron Trigger (every 10 minutes): bans whose 3 days are over, cleaning jobs, old tombstones. */
  async scheduled(event, env, ctx) {
    env = wrapEnv(env);
    later(ctx, cron(env));
  },
};

function later(ctx, p) {
  const safe = Promise.resolve(p).catch((e) => console.error("later", e && e.message));
  if (ctx && typeof ctx.waitUntil === "function") ctx.waitUntil(safe);
  return safe;
}

/* ---------------- routing ---------------- */

async function route(request, env, ctx) {
  const url = new URL(request.url);
  const path = url.pathname;
  if (request.method === "OPTIONS") return new Response(null, { status: 204 });
  if (path === "/v1/health" && request.method === "GET") return json({ ok: true });
  if (path === "/v1/public/privacy" && request.method === "GET") return privacyGet(env);
  if (path === "/v1/public/terms" && request.method === "GET") return termsGet(env);
  if (path === "/v1/public/app" && request.method === "GET") return releaseGet(env);
  if (path === "/dl/passkal.apk" && (request.method === "GET" || request.method === "HEAD")) return releaseDownload(env, request);
  if (path === "/v1/public/channel" && request.method === "GET") return publicChannel(request, env, url, ctx);
  if (path === "/v1/public/assetlinks" && request.method === "GET") return assetLinks(env);
  if (path === "/v1/public/chphoto" && request.method === "GET") return publicChannelPhoto(request, env, url, ctx);
  if (path.startsWith("/v1/v/") && (request.method === "GET" || request.method === "HEAD")) return videoStream(request, env, url, path);
  if (path === "/v1/public/pwa" && request.method === "GET") return pwaPublic(env);
  if (path === "/v1/public/ads" && request.method === "GET") return adsPublic(env);
  if (path.startsWith("/v1/public/adreq/")) return adreqPublic(request, env, path, url);
  if (path.startsWith("/v1/public/verreq/")) return verreqPublic(request, env, path, url);
  if (path === "/v1/public/feedback") return feedbackWeb(request, env);
  if (path === "/v1/public/features" && request.method === "GET") return featuresPublic(env);
  if (path === "/v1/public/post" && request.method === "GET") return publicPost(request, env, url, ctx);
  if (path === "/v1/public/pphoto" && request.method === "GET") return publicPostPhoto(request, env, url, ctx);
  if (path === "/v1/public/thanks" && request.method === "GET") return thanksPublic(request, env, url, ctx);
  if (path === "/v1/public/thanksphoto" && request.method === "GET") return thanksPhoto(request, env, url, ctx);
  const gw = gatewayOf(request, env);
  if (path.startsWith("/v1/admin/")) return adminRoute(request, env, ctx, path);
  if (!path.startsWith("/v1/")) return json({ error: "not_found" }, 404);
  await maintenanceGate(env, path);
  if (path === "/v1/pulse/ws" && request.method === "GET") {
    if (!gw) {
      checkApp(request, env);
      await checkVersion(request, env);
    }
    const dv = request.headers.get("X-Device") || "";
    if (!/^[0-9a-f]{64}$/.test(dv)) throw new ApiError(400, "bad_device");
    return pulseWs(request, env, url, dv);
  }
  if (path === "/v1/rooms/ws" && request.method === "GET") {
    // The room's live connection: same app checks as every request, then the room checks its ticket.
    if (!gw) {
      checkApp(request, env);
      await checkVersion(request, env);
    }
    if (!/^[0-9a-f]{64}$/.test(request.headers.get("X-Device") || "")) throw new ApiError(400, "bad_device");
    return roomsWs(request, env, url);
  }
  const isMedia = request.method === "GET" && /^\/v1\/media\/m[A-Za-z0-9]{31}$/.test(path);
  if (request.method !== "POST" && !isMedia) return json({ error: "method" }, 405);

  if (!gw) {
    checkApp(request, env);
    await checkVersion(request, env);
  }
  const ip = gw ? gw.ip : request.headers.get("CF-Connecting-IP") || "0.0.0.0";
  const device = request.headers.get("X-Device") || "";
  if (!/^[0-9a-f]{64}$/.test(device)) throw new ApiError(400, "bad_device");
  replayGuard(request);
  // v35: scheduled posts go out on time (checked on traffic, at most every 20 s, and by the cron).
  schedTick(env, ctx);
  const cf = request.cf || {};
  const meta = { ip, country: gw ? gw.country : String(cf.country || "XX").slice(0, 4), city: gw ? "" : String(cf.city || "").slice(0, 60), pf: gw ? "ios" : "android", w: devW(request) };

  if (path === "/v1/logs") return logsIn(request, env, ip, device, meta.pf);
  if (isMedia) return mediaGet(path.slice("/v1/media/".length), await auth(request, env, device), env, request);
  if (path === "/v1/media/upload") { const w = await auth(request, env, device); needAttest(env, w); return mediaUpload(request, w, env); }
  if (path === "/v1/video/part") return videoPart(request, await auth(request, env, device), env);
  if (path === "/v1/file/part") return filePart(request, await auth(request, env, device), env);

  switch (path) {
    case "/v1/accounts": return createAccount(await body(request), env, meta, device);
    case "/v1/auth/key": return keyLogin(await body(request), env, meta, device);
    case "/v1/auth/refresh": return refresh(await body(request), env, device, meta);
    case "/v1/auth/logout": return logout(await auth(request, env, device), env);
    case "/v1/privacy": return privacyGet(env);
    case "/v1/terms": return termsGet(env);
    case "/v1/usernames/check": return usernameCheck(await body(request), await auth(request, env, device), env);
    case "/v1/me/get": return meGet(await auth(request, env, device), env);
    case "/v1/lock/status": return lockStatus(await auth(request, env, device, true), env);
    case "/v1/lock/unlock": return lockUnlock(await body(request), await auth(request, env, device, true), env, device);
    case "/v1/lock/lock": return lockNow(await auth(request, env, device, true), env, device);
    case "/v1/lock/alive": return lockAlive(await auth(request, env, device), env, device);
    case "/v1/rooms/status": return roomsStatus(await body(request), await auth(request, env, device), env);
    case "/v1/rooms/live": return roomsLive(await body(request), await auth(request, env, device), env);
    case "/v1/rooms/create": return roomsCreate(await body(request), await auth(request, env, device), env, ctx);
    case "/v1/rooms/end": return roomsEnd(await body(request), await auth(request, env, device), env);
    case "/v1/rooms/join": return roomsJoin(await body(request), await auth(request, env, device), env);
    case "/v1/lock/set": return lockSet(await body(request), await auth(request, env, device), env);
    case "/v1/lock/away": return lockAway(await body(request), await auth(request, env, device), env, device);
    case "/v1/lock/verify": return lockVerify(await body(request), await auth(request, env, device), env);
    case "/v1/me/selfdestruct/get": return sdGet(await auth(request, env, device), env);
    case "/v1/me/selfdestruct/set": return sdSet(await body(request), await auth(request, env, device), env);
    case "/v1/me/update": return meUpdate(await body(request), await auth(request, env, device), env);
    case "/v1/me/photos": return mePhotos(await body(request), await auth(request, env, device), env);
    case "/v1/me/channel": return meChannel(await body(request), await auth(request, env, device), env);
    case "/v1/me/pic": return mePic(await body(request), await auth(request, env, device), env);
    case "/v1/channels/pic": return channelPic(await body(request), await auth(request, env, device), env);
    case "/v1/discuss/post": return discussPost(await body(request), await auth(request, env, device), env);
    case "/v1/admins/list": return adminsList(await body(request), await auth(request, env, device), env);
    case "/v1/admins/find": return adminFind(await body(request), await auth(request, env, device), env);
    case "/v1/admins/set": return adminSet(await body(request), await auth(request, env, device), env);
    case "/v1/admins/remove": return adminRemove(await body(request), await auth(request, env, device), env);
    case "/v1/users/profile": return userProfile(await body(request), await auth(request, env, device), env);
    case "/v1/channels/mine": return channelsMine(await auth(request, env, device), env, ctx);
    case "/v1/channels/create": { const w = await auth(request, env, device); needAttest(env, w); return channelCreate(await body(request), w, env); }
    case "/v1/channels/update": return channelUpdate(await body(request), await auth(request, env, device), env);
    case "/v1/channels/delete": return channelDelete(await body(request), await auth(request, env, device), env, ctx);
    case "/v1/channels/join": return channelJoin(await body(request), await auth(request, env, device), env, true, ctx);
    case "/v1/channels/leave": return channelJoin(await body(request), await auth(request, env, device), env, false, ctx);
    case "/v1/search": return search(await body(request), await auth(request, env, device), env);
    case "/v1/posts/list": return postsList(await body(request), await auth(request, env, device), env);
    case "/v1/posts/batch": return postsBatch(await body(request), await auth(request, env, device), env);
    case "/v1/posts/create": { const w = await auth(request, env, device); needAttest(env, w); const bb = await body(request); const rr = await postCreate(bb, w, env, ctx); later(ctx, pulseNotify(env, channelId(bb.channel), "post")); return rr; }
    case "/v1/posts/react": return postReact(await body(request), await auth(request, env, device), env);
    case "/v1/posts/link": return postLink(await body(request), await auth(request, env, device), env);
    case "/v1/posts/link_open": return postLinkOpen(await body(request), await auth(request, env, device), env);
    case "/v1/channels/reactions": return channelReactions(await body(request), await auth(request, env, device), env);
    case "/v1/push/register": return pushRegister(await body(request), await auth(request, env, device), env, ctx);
    case "/v1/push/mute": return pushMute(await body(request), await auth(request, env, device), env);
    case "/v1/posts/edit": { const bb = await body(request); const rr = await postEdit(bb, await auth(request, env, device), env); later(ctx, pulseNotify(env, channelId(bb.channel), "edit")); return rr; }
    case "/v1/posts/delete": { const bb = await body(request); const rr = await postDelete(bb, await auth(request, env, device), env); later(ctx, pulseNotify(env, channelId(bb.channel), "del")); return rr; }
    case "/v1/discuss/set": return discussSet(await body(request), await auth(request, env, device), env);
    case "/v1/discuss/slow": return discussSlow(await body(request), await auth(request, env, device), env);
    case "/v1/comments/list": return commentsList(await body(request), await auth(request, env, device), env);
    case "/v1/comments/add": return commentAdd(await body(request), await auth(request, env, device), env);
    case "/v1/comments/delete": return commentDelete(await body(request), await auth(request, env, device), env);
    case "/v1/comments/clear": return commentsClear(await body(request), await auth(request, env, device), env);
    case "/v1/comments/close": return commentsClose(await body(request), await auth(request, env, device), env);
    case "/v1/comments/react": return commentReact(await body(request), await auth(request, env, device), env);
    case "/v1/channels/photos": return channelPhotos(await body(request), await auth(request, env, device), env);
    case "/v1/posts/pin": { const bb = await body(request); const rr = await postPin(bb, await auth(request, env, device), env); later(ctx, pulseNotify(env, channelId(bb.channel), "pin")); return rr; }
    case "/v1/posts/delete_many": { const bb = await body(request); const rr = await postDeleteMany(bb, await auth(request, env, device), env); later(ctx, pulseNotify(env, channelId(bb.channel), "del")); return rr; }
    case "/v1/video/start": { const w = await auth(request, env, device); needAttest(env, w); return videoStart(await body(request), w, env); }
    case "/v1/attest/nonce": return attestNonce(await auth(request, env, device), env);
    case "/v1/attest/verify": return attestVerify(await body(request), await auth(request, env, device), env, device);
    case "/v1/video/finish": return videoFinish(await body(request), await auth(request, env, device), env);
    case "/v1/file/start": { const w = await auth(request, env, device); needAttest(env, w); return fileStart(await body(request), w, env); }
    case "/v1/file/finish": return fileFinish(await body(request), await auth(request, env, device), env);
    case "/v1/file/abort": return fileAbort(await body(request), await auth(request, env, device), env);
    case "/v1/video/abort": return videoAbort(await body(request), await auth(request, env, device), env);
    case "/v1/media/url": return videoUrl(await body(request), await auth(request, env, device), env, request);
    case "/v1/posts/view": return postsView(await body(request), await auth(request, env, device), env);
    case "/v1/invite": return inviteOpen(await body(request), await auth(request, env, device), env);
    case "/v1/link/preview": return linkPreview(await body(request), await auth(request, env, device));
    case "/v1/link/image": return linkImage(await body(request), await auth(request, env, device));
    case "/v1/hashtag": return hashtagChannels(await body(request), await auth(request, env, device), env);
    case "/v1/links/list": return linksList(await body(request), await auth(request, env, device), env);
    case "/v1/links/create": return linkCreate(await body(request), await auth(request, env, device), env);
    case "/v1/links/revoke": return linkRevoke(await body(request), await auth(request, env, device), env);
    case "/v1/links/joins": return linkJoins(await body(request), await auth(request, env, device), env);
    case "/v1/requests/list": return requestsList(await body(request), await auth(request, env, device), env);
    case "/v1/requests/decide": return requestDecide(await body(request), await auth(request, env, device), env, ctx);
    case "/v1/requests/approve": return approveSet(await body(request), await auth(request, env, device), env);
    case "/v1/channels/members": return channelMembers(await body(request), await auth(request, env, device), env);
    case "/v1/channels/ban": return channelBan(await body(request), await auth(request, env, device), env, ctx);
    case "/v1/channels/unban": return channelUnban(await body(request), await auth(request, env, device), env);
    case "/v1/channels/bans": return channelBans(await body(request), await auth(request, env, device), env);
    case "/v1/reports": return reportCreate(await body(request), await auth(request, env, device), env);
    case "/v1/ads/current": return adCurrent(await body(request), await auth(request, env, device), env);
    case "/v1/channels/interest": return channelInterest(await body(request), await auth(request, env, device), env);
    case "/v1/ads/report": return adReport(await body(request), await auth(request, env, device), env);
    case "/v1/me/delete": return meDelete(await body(request), await auth(request, env, device), env, meta, ctx);
    case "/v1/lock/fail": return lockFail(await body(request), await auth(request, env, device, true), env);
    case "/v1/me/status": return meStatus(await body(request), await auth(request, env, device), env);
    case "/v1/channels/settings": return channelSettings(await body(request), await auth(request, env, device), env);
    case "/v1/channels/owner_id": return channelOwnerId(await body(request), await auth(request, env, device), env);
    case "/v1/channels/restrict": return channelRestrict(await body(request), await auth(request, env, device), env);
    case "/v1/channels/restricted": return restrictState(await body(request), await auth(request, env, device), env);
    case "/v1/channels/similar": return channelsSimilar(await body(request), await auth(request, env, device), env);
    case "/v1/boosts/add": return boostAdd(await body(request), await auth(request, env, device), env);
    case "/v1/boosts/get": return boostGet(await body(request), await auth(request, env, device), env);
    case "/v1/dm/send": return dmSend(await body(request), await auth(request, env, device), env);
    case "/v1/dm/clear": return dmClear(await body(request), await auth(request, env, device), env);
    case "/v1/dm/threads": return dmThreads(await body(request), await auth(request, env, device), env);
    case "/v1/dm/list": return dmList(await body(request), await auth(request, env, device), env);
    case "/v1/dm/state": return dmState(await body(request), await auth(request, env, device), env);
    case "/v1/dm/delete": return dmDelete(await body(request), await auth(request, env, device), env);
    case "/v1/dm/block": return dmBlock(await body(request), await auth(request, env, device), env);
    case "/v1/posts/schedule": return schedAdd(await body(request), await auth(request, env, device), env);
    case "/v1/posts/scheduled": return schedList(await body(request), await auth(request, env, device), env, ctx);
    case "/v1/posts/unschedule": return schedDel(await body(request), await auth(request, env, device), env);
    case "/v1/stories/add": { const w = await auth(request, env, device); await featureNeed(env, "media"); return storyAdd(await body(request), w, env); }
    case "/v1/stories/list": return storiesList(await body(request), await auth(request, env, device), env);
    case "/v1/stories/view": return storyView(await body(request), await auth(request, env, device), env);
    case "/v1/stories/viewers": return storyViewers(await body(request), await auth(request, env, device), env);
    case "/v1/feedback/send": return feedbackAdd(await body(request), await auth(request, env, device), env);
    case "/v1/stories/feed": return storiesFeed(await body(request), await auth(request, env, device), env);
    case "/v1/stories/delete": return storyDelete(await body(request), await auth(request, env, device), env);
    default: return json({ error: "not_found" }, 404);
  }
}

/** Which part of the API a path belongs to (for the load numbers). */
function groupOf(path) {
  const m = /^\/v1\/([a-z]+)/.exec(path);
  const g = m ? m[1] : "other";
  return ["auth", "accounts", "me", "channels", "search", "posts", "media", "invite", "reports", "logs", "admin", "public", "ads", "privacy", "terms", "push", "usernames", "health"].includes(g) ? g : "other";
}

/** CORS: the dashboard's own sites for /v1/admin, anyone for the public privacy page, nobody else. */
function withCors(request, env, res, path) {
  const origin = request.headers.get("Origin");
  let allow = null;
  if (path.startsWith("/v1/public/")) allow = "*";
  else if (path.startsWith("/v1/admin/") && origin && allowedOrigin(env, origin)) allow = origin;
  if (!allow) return res;
  const r = new Response(res.body, res);
  r.headers.set("Access-Control-Allow-Origin", allow);
  r.headers.set("Vary", "Origin");
  if (request.method === "OPTIONS") {
    r.headers.set("Access-Control-Allow-Methods", "GET, POST, PUT, OPTIONS");
    r.headers.set("Access-Control-Allow-Headers", "Authorization, Content-Type, X-Kind, X-Ver-Name, X-Ver-Code, X-Notes");
    r.headers.set("Access-Control-Max-Age", "600");
  }
  return r;
}

function allowedOrigin(env, origin) {
  const list = String(env.ADMIN_ORIGINS || DEFAULT_ORIGINS).split(",").map((x) => x.trim().replace(/\/$/, "")).filter(Boolean);
  return list.includes(String(origin).replace(/\/$/, ""));
}

/* ---------------- load numbers (per server copy, written to Firestore at most once a minute) ---------------- */

const METRICS = { buckets: new Map(), lastFlush: Date.now(), flushing: false };

function hourKey(t = Date.now()) {
  return new Date(t).toISOString().slice(0, 13).replace(/[-T]/g, ""); // 2026112913
}

function count(name, n = 1) {
  const k = hourKey();
  let b = METRICS.buckets.get(k);
  if (!b) {
    b = { add: new Map(), max: new Map() };
    METRICS.buckets.set(k, b);
  }
  const f = String(name).replace(/[^A-Za-z0-9_]/g, "_").slice(0, 60);
  b.add.set(f, (b.add.get(f) || 0) + n);
}

/** Which kind of KV write (the key's first part: "rx", "push", "vslots" …), so the dashboard can show who uses the daily 1,000. */
function kvWhat(key) {
  const p = String(key || "").split(/[:_]/)[0].replace(/[^A-Za-z0-9]/g, "").slice(0, 20) || "other";
  count(`kvw_${p}`);
}

function countMax(name, v) {
  const k = hourKey();
  let b = METRICS.buckets.get(k);
  if (!b) {
    b = { add: new Map(), max: new Map() };
    METRICS.buckets.set(k, b);
  }
  b.max.set(name, Math.max(b.max.get(name) || 0, v));
}

function record(group, status, ms) {
  count("req");
  count(`req_${group}`);
  count(status >= 500 ? "s5xx" : status === 429 ? "s429" : status >= 400 ? "s4xx" : "s2xx");
  if (status >= 500) count(`err_${group}`);
  count("ms_sum", ms);
  count(`ms_${group}`, ms);
  count(ms < 100 ? "lt100" : ms < 300 ? "lt300" : ms < 1000 ? "lt1000" : ms < 3000 ? "lt3000" : "ge3000");
  countMax("ms_max", ms);
}

async function flushMetrics(env, fsIn, force = false) {
  if (METRICS.flushing || METRICS.buckets.size === 0) return;
  if (!force && Date.now() - METRICS.lastFlush < 60000) return;
  if (!env.FIREBASE_SA) return;
  METRICS.flushing = true;
  const taken = METRICS.buckets;
  METRICS.buckets = new Map();
  METRICS.lastFlush = Date.now();
  try {
    const fs = fsIn || (await firestore(env, { quiet: true }));
    const writes = [];
    for (const [k, b] of taken) {
      const tr = [];
      for (const [f, n] of b.add) tr.push({ fieldPath: f, increment: { integerValue: String(Math.round(n)) } });
      for (const [f, n] of b.max) tr.push({ fieldPath: f, maximum: { integerValue: String(Math.round(n)) } });
      writes.push({
        update: { name: fs.full(`metrics/h_${k}`), fields: toFields({ hour: k }) },
        updateMask: { fieldPaths: ["hour"] },
        updateTransforms: tr,
      });
    }
    if (writes.length) await fs.commit(writes, true);
  } catch (e) {
    console.error("metrics flush", e && e.message);
  } finally {
    METRICS.flushing = false;
  }
}

/** Counts every R2 / KV call (and its failures) without changing how they work. */
function wrapEnv(env) {
  if (!env || env.__wrapped) return env;
  const m = env.MEDIA, l = env.LIMITS;
  const timed = (name, fn) => async (...a) => {
    count(name);
    try {
      return await fn(...a);
    } catch (e) {
      count(`${name}_err`);
      throw e;
    }
  };
  const out = Object.assign({}, env, { __wrapped: true });
  if (m) {
    out.MEDIA = {
      put: timed("r2_put", (...a) => m.put(...a)),
      get: timed("r2_get", (...a) => m.get(...a)),
      head: timed("r2_get", (...a) => (m.head ? m.head(...a) : m.get(...a))),
      delete: timed("r2_del", (...a) => m.delete(...a)),
      list: timed("r2_list", (...a) => m.list(...a)),
      createMultipartUpload: timed("r2_put", (...a) => m.createMultipartUpload(...a)),
      resumeMultipartUpload: (...a) => m.resumeMultipartUpload(...a),
    };
  }
  if (l) {
    out.LIMITS = {
      get: timed("kv_get", (...a) => l.get(...a)),
      put: timed("kv_put", (...a) => { kvWhat(a[0]); return l.put(...a); }),
      delete: timed("kv_put", (...a) => { kvWhat(a[0]); return l.delete ? l.delete(...a) : null; }),
    };
  }
  return out;
}
