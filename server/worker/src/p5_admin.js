
/* ---------------- dashboard (karwanroot) API ---------------- */
//
// Sign-in: e-mail + password checked by Firebase Authentication (the Worker asks Google), and the
// e-mail must be in the ADMIN_EMAILS secret. Then a 30-minute dashboard token (signed with a key
// the app's tokens never use), tied to the browser. Every action is written to admin_log.

async function adminRoute(request, env, ctx, path) {
  const origin = request.headers.get("Origin");
  if (origin && !allowedOrigin(env, origin)) throw new ApiError(403, "origin");
  const ip = request.headers.get("CF-Connecting-IP") || "0.0.0.0";
  if (path === "/v1/admin/login") {
    if (request.method !== "POST") throw new ApiError(405, "method");
    return adminLogin(await body(request), env, ip, request);
  }
  const mediaPath = /^\/v1\/admin\/media\/(m[A-Za-z0-9]{31})$/.exec(path);
  if (mediaPath && request.method === "GET") {
    await adminAuth(request, env);
    const fs = await firestore(env);
    const doc = await fs.get(`uploads/${mediaPath[1]}`);
    if (!doc) throw new ApiError(404, "not_found");
    return mediaBytes(env, doc.data, mediaPath[1]);
  }
  const vrVid = /^\/v1\/admin\/verreq\/video\/(vr[A-Za-z0-9]{18})$/.exec(path);
  if (vrVid && request.method === "GET") {
    await adminAuth(request, env);
    return adminVerreqVideo(env, await firestore(env), vrVid[1], request);
  }
  // v35: a signed 30-minute link so the dashboard's player streams big proof videos (ranges) without the token.
  const vrSigned = /^\/v1\/admin\/verreq\/vs\/(vr[A-Za-z0-9]{18})$/.exec(path);
  if (vrSigned && (request.method === "GET" || request.method === "HEAD")) {
    const q = new URL(request.url).searchParams;
    const exp = Number(q.get("exp") || 0);
    const sig = String(q.get("sig") || "");
    const want = (await hmacHex(env.PEPPER, `vrv|${vrSigned[1]}|${exp}`)).slice(0, 40);
    if (!exp || exp < Date.now() || exp > Date.now() + 31 * 60000 || !safeEqual(sig, want)) throw new ApiError(403, "forbidden");
    return adminVerreqVideo(env, await firestore(env), vrSigned[1], request);
  }
  const adImg = /^\/v1\/admin\/adreq\/img\/(rq[A-Za-z0-9]{18})\/(photo|proof)$/.exec(path);
  if (adImg && request.method === "GET") {
    await adminAuth(request, env);
    return adminAdreqImage(env, adImg[1], adImg[2]);
  }
  if (request.method !== "POST") throw new ApiError(405, "method");
  const admin = await adminAuth(request, env);
  admin.ip = ip;
  const fs = await firestore(env);
  if (path === "/v1/admin/media/upload") return adminUpload(request, admin, env, fs);
  if (path === "/v1/admin/app/upload") return adminAppUpload(request, admin, env, fs);
  // The privacy policy and the terms are written freely (long texts); everything else stays small.
  const big = path === "/v1/admin/privacy/save" || path === "/v1/admin/terms/save";
  const b = await body(request, big ? 900 * 1024 : ADMIN_BODY);
  switch (path) {
    case "/v1/admin/logout": return adminLogout(admin, env, fs);
    case "/v1/admin/overview": return adminOverview(env, fs);
    case "/v1/admin/users": return adminUsers(b, fs);
    case "/v1/admin/user": return adminUser(b, fs);
    case "/v1/admin/channel": return adminChannel(b, fs);
    case "/v1/admin/channels/log": return adminChannelsLog(b, fs);
    case "/v1/admin/posts/delete": return adminPostDelete(b, admin, env, fs);
    case "/v1/admin/channel/delete": return adminChannelDelete(b, admin, env, fs, ctx);
    case "/v1/admin/ban": return adminBan(b, admin, env, fs);
    case "/v1/admin/unban": return adminUnban(b, admin, env, fs);
    case "/v1/admin/purge": return adminPurgeNow(b, admin, env, fs, ctx);
    case "/v1/admin/bans": return adminBans(fs);
    case "/v1/admin/official/get": return adminOfficialGet(b, fs);
    case "/v1/admin/official/save": return adminOfficialSave(b, admin, env, fs);
    case "/v1/admin/official/post": return adminOfficialPost(b, admin, fs, env, ctx);
    case "/v1/admin/official/edit": return adminOfficialEdit(b, admin, fs);
    case "/v1/admin/ads": return adminAds(fs);
    case "/v1/admin/ads/create": return adminAdCreate(b, admin, fs);
    case "/v1/admin/thanks/list": return adminThanksList(fs);
    case "/v1/admin/thanks/add": return adminThanksAdd(b, admin, fs);
    case "/v1/admin/thanks/delete": return adminThanksDelete(b, admin, env, fs);
    case "/v1/admin/ads/stop": return adminAdStop(b, admin, env, fs);
    case "/v1/admin/ads/reports": return adminAdReports(fs);
    case "/v1/admin/ads/reports/close": return adminAdReportsClose(b, admin, fs);
    case "/v1/admin/ads/rate": return adminAdsRate(b, admin, fs);
    case "/v1/admin/ads/pay": return adminAdsPay(b, admin, fs);
    case "/v1/admin/adreq/list": return adminAdreqList(fs);
    case "/v1/admin/adreq/reply": return adminAdreqReply(b, admin, env, fs);
    case "/v1/admin/adreq/invoice": return adminAdreqInvoice(b, admin, env, fs, request);
    case "/v1/admin/adreq/publish": return adminAdreqPublish(b, admin, env, fs);
    case "/v1/admin/adreq/ban": return adminAdreqBan(b, admin, env, fs);
    case "/v1/admin/interests": return adminInterests(fs);
    case "/v1/admin/features/get": return json(featuresOut(await featuresOf(env, true)));
    case "/v1/admin/features/set": return adminFeaturesSet(b, admin, env, fs);
    case "/v1/admin/feedback/list": return adminFeedbackList(b, fs);
    case "/v1/admin/feedback/photo": return adminFeedbackPhoto(b, env, fs);
    case "/v1/admin/feedback/mark": return adminFeedbackMark(b, admin, env, fs);
    case "/v1/admin/verreq/list": return adminVerreqList(fs);
    case "/v1/admin/verreq/reply": return adminVerreqReply(b, admin, env, fs);
    case "/v1/admin/verreq/approve": return adminVerreqApprove(b, admin, env, fs);
    case "/v1/admin/verreq/ban": return adminVerreqBan(b, admin, env, fs);
    case "/v1/admin/verreq/vurl": return adminVerreqVurl(b, env);
    case "/v1/admin/verify": return adminVerify(b, admin, fs);
    case "/v1/admin/verified": return adminVerified(fs);
    case "/v1/admin/verify/user": return adminVerifyUser(b, admin, fs);
    case "/v1/admin/verified/users": return adminVerifiedUsers(fs);
    case "/v1/admin/stats": return adminStats(b, env, fs);
    case "/v1/admin/errors": return adminErrors(b, fs);
    case "/v1/admin/errors/detail": return adminErrorDetail(b, env, fs);
    case "/v1/admin/errors/mark": return adminErrorMark(b, admin, fs);
    case "/v1/admin/reports": return adminReports(fs);
    case "/v1/admin/reports/close": return adminReportsClose(b, admin, fs);
    case "/v1/admin/privacy/save": return adminLegalSave(b, admin, fs, "privacy");
    case "/v1/admin/terms/save": return adminLegalSave(b, admin, fs, "terms");
    case "/v1/admin/log": return adminLog(fs);
    case "/v1/admin/app/min": return adminAppMin(b, admin, env, fs);
    case "/v1/admin/app/links": return adminAppLinks(b, admin, env, fs);
    case "/v1/admin/pwa": return adminPwa(b, admin, env, fs);
    case "/v1/admin/pwa/get": return json(await pwaConfig(env));
    case "/v1/admin/rooms": return adminRooms(env, fs);
    case "/v1/admin/rooms/cfg": return adminRoomsCfg(b, admin, env, fs);
    case "/v1/admin/rooms/end": return adminRoomsEnd(b, admin, env, fs);
    case "/v1/admin/activity": return adminActivity(b, fs);
    case "/v1/admin/jobs/run": return json(await (async () => ({ ok: true, done: await runJobs(env, fs, 35) }))());
    default: return json({ error: "not_found" }, 404);
  }
}

const adminSecret = (env) => `${env.JWT_SECRET}|passkal-admin-v1`;
let adminEpochCache = { at: 0, v: 0 };

async function adminEpoch(env) {
  if (Date.now() - adminEpochCache.at < 30000) return adminEpochCache.v;
  const v = Number((await env.LIMITS.get("admin_epoch")) || 0);
  adminEpochCache = { at: Date.now(), v };
  return v;
}

function adminEmails(env) {
  return String(env.ADMIN_EMAILS || "").toLowerCase().split(",").map((x) => x.trim()).filter(Boolean);
}

async function adminLogin(b, env, ip, request) {
  const email = String(b.email || "").trim().toLowerCase();
  const password = String(b.password || "");
  if (!env.FIREBASE_API_KEY || adminEmails(env).length === 0) throw new ApiError(503, "admin_not_set");
  if (!/^[^\s@]{1,64}@[^\s@]{1,190}$/.test(email) || password.length < 6 || password.length > 200) throw new ApiError(400, "bad_login");
  const slot = `al:${ip}:${Math.floor(Date.now() / 900000)}`;
  const fails = Number((await env.LIMITS.get(slot)) || 0);
  if (fails >= ADMIN_LOGIN_FAILS) throw new ApiError(429, "rate_limited");
  const fail = async (why) => {
    await env.LIMITS.put(slot, String(fails + 1), { expirationTtl: 960 });
    try {
      const fs = await firestore(env);
      await audit(fs, { email, ip }, "login_failed", "", why);
    } catch {}
    throw new ApiError(401, "bad_login");
  };
  // Same answer for "not an admin" and "wrong password" (nobody learns which e-mails are admins).
  if (!adminEmails(env).includes(email)) return fail("not_admin");
  let r;
  try {
    r = await fetch(`https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=${encodeURIComponent(env.FIREBASE_API_KEY)}`, {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email, password, returnSecureToken: true }),
    });
  } catch {
    throw new ApiError(502, "auth_unreachable");
  }
  if (!r.ok) return fail("password");
  const d = await r.json();
  if (String(d.email || "").toLowerCase() !== email || !d.localId) return fail("mismatch");
  const now = Math.floor(Date.now() / 1000);
  const ua = (await sha256Hex(request.headers.get("User-Agent") || "")).slice(0, 16);
  const token = await jwtSign(adminSecret(env), { sub: d.localId, em: email, adm: 1, iat: now, exp: now + ADMIN_TTL, ua });
  const fs = await firestore(env);
  await audit(fs, { email, ip }, "login", "", "");
  return json({ token, ttl: ADMIN_TTL, email });
}

async function adminAuth(request, env) {
  const h = request.headers.get("Authorization") || "";
  const token = h.startsWith("Bearer ") ? h.slice(7) : "";
  const p = await jwtVerify(adminSecret(env), token);
  const now = Math.floor(Date.now() / 1000);
  if (!p || p.adm !== 1 || !(p.exp > now)) throw new ApiError(401, "admin_expired");
  const ua = (await sha256Hex(request.headers.get("User-Agent") || "")).slice(0, 16);
  if (p.ua !== ua) throw new ApiError(401, "admin_expired");
  if (!adminEmails(env).includes(String(p.em || "").toLowerCase())) throw new ApiError(401, "admin_expired");
  if (p.iat < (await adminEpoch(env))) throw new ApiError(401, "admin_expired");
  return { uid: p.sub, email: p.em };
}

/** Signs the dashboard out everywhere (every token made before now stops working). */
async function adminLogout(admin, env, fs) {
  const v = Math.floor(Date.now() / 1000) + 1;
  await env.LIMITS.put("admin_epoch", String(v));
  adminEpochCache = { at: Date.now(), v };
  await audit(fs, admin, "logout", "", "");
  return json({ ok: true });
}

async function audit(fs, admin, action, target, detail) {
  try {
    await fs.commit([fs.create(`admin_log/${Date.now()}_${randomId(6)}`, {
      at: new Date(), action, target: String(target || ""), detail: String(detail || "").slice(0, 200),
      by: String(admin.email || ""), ip: String(admin.ip || ""),
    })]);
  } catch (e) {
    console.error("audit", e && e.message);
  }
}

function uidOf(v) {
  const s = String(v || "");
  if (!/^[A-Za-z0-9]{20}$/.test(s)) throw new ApiError(400, "bad_id");
  return s;
}

const uniq = (a) => [...new Set(a.filter((x) => x != null && x !== ""))];
const ms = (v) => (v ? new Date(v).getTime() || 0 : 0);

/* ---------- overview ---------- */

async function adminOverview(env, fs) {
  const [users, channels, bansPending, reportsNew, errors, log] = await Promise.all([
    fs.count("accounts"),
    fs.count("channels"),
    fs.count("bans", { field: "status", op: "EQUAL", value: "pending" }),
    fs.count("reports", { field: "status", op: "EQUAL", value: "new" }),
    fs.count("error_groups"),
    fs.query("admin_log", null, 12, { orderBy: "at", desc: true }),
  ]);
  return json({ users, channels, bans_pending: bansPending, reports_new: reportsNew, error_groups: errors, log: log.map(logOut) });
}

function logOut(d) {
  return { at: ms(d.data.at), action: d.data.action, target: d.data.target, detail: d.data.detail, by: d.data.by, ip: d.data.ip };
}

async function adminLog(fs) {
  const log = await fs.query("admin_log", null, 100, { orderBy: "at", desc: true });
  return json({ log: log.map(logOut) });
}

/* ---------- users ---------- */

function userRow(id, a, dev) {
  return {
    uid: id, name: [a.first_name, a.last_name].filter(Boolean).join(" "), status: a.status || "active",
    country: a.last_country || a.country || "", ip: a.last_ip || (dev && dev.data.last_ip) || "",
    device: a.device_name || (dev && dev.data.name) || "", device_id: a.device_hash || "",
    devices: Array.isArray(a.devices_used) ? a.devices_used.length : 1,
    joined: ms(a.created_at), last_login: ms(a.last_login), channels: Number(a.channels_count || 0), photo: a.photo_key || "",
    pid: a.pid || "",
  };
}

/** Newest first, 50 a page; or a search: profile ID (12 digits), account id, @channel name, or the start of a name. */
async function adminUsers(b, fs) {
  const q = String(b.q || "").trim().slice(0, 40);
  let docs = [];
  let next = "";
  const digits = q.replace(/[\s-]/g, "");
  if (/^2[0-9]{11}$/.test(digits)) {
    const p = await fs.get(`pids/${digits}`);
    const uid = p && p.data.uid;
    if (uid) {
      const a = await fs.get(`accounts/${uid}`);
      if (a) docs = [{ id: uid, ...a }];
    }
  } else if (/^[A-Za-z0-9]{20}$/.test(q)) {
    const a = await fs.get(`accounts/${q}`);
    if (a) docs = [{ id: q, ...a }];
  } else if (/^@?[A-Za-z][A-Za-z0-9_]{4,14}$/.test(q) && q.startsWith("@")) {
    const u = await fs.get(`usernames/${q.slice(1).toLowerCase()}`);
    if (u && u.data.kind === "channel") {
      const a = await fs.get(`accounts/${u.data.by}`);
      if (a) docs = [{ id: u.data.by, ...a }];
    }
  } else if (q) {
    docs = await fs.query("accounts", [
      { field: "first_name", op: "GREATER_THAN_OR_EQUAL", value: q },
      { field: "first_name", op: "LESS_THAN", value: q + "" },
    ], 50, { orderBy: "first_name" });
  } else {
    const after = Number(b.after || 0);
    docs = await fs.query("accounts", null, 50, { orderBy: "created_at", desc: true, after: after > 0 ? new Date(after) : null });
    if (docs.length === 50) next = String(ms(docs[docs.length - 1].data.created_at));
  }
  const need = docs.filter((d) => !d.data.device_name && d.data.device_hash);
  const devs = await fs.batchGet(need.map((d) => `devices/${d.data.device_hash}`));
  const byId = new Map(need.map((d, i) => [d.id, devs[i]]));
  return json({ users: docs.map((d) => userRow(d.id, d.data, byId.get(d.id))), next });
}

async function adminUser(b, fs) {
  const uid = uidOf(b.uid);
  const [acc, ban, chans] = await Promise.all([
    fs.get(`accounts/${uid}`),
    fs.get(`bans/${uid}`),
    fs.query("channels", { field: "owner_uid", op: "EQUAL", value: uid }, 50),
  ]);
  if (!acc && !ban) throw new ApiError(404, "not_found");
  const a = acc ? acc.data : {};
  const devices = uniq([a.device_hash, ...(Array.isArray(a.devices_used) ? a.devices_used : [])]).slice(0, 10);
  const devDocs = await fs.batchGet(devices.map((d) => `devices/${d}`));
  return json({
    user: acc ? userRow(uid, a, devDocs[0]) : { uid, name: ban.data.name, status: "purged" },
    ip_first: a.ip_first || "", country_first: a.country || "",
    devices: devices.map((d, i) => ({ id: d, name: (devDocs[i] && devDocs[i].data.name) || "", ip: (devDocs[i] && devDocs[i].data.last_ip) || "", last_seen: ms(devDocs[i] && devDocs[i].data.last_seen), accounts: (devDocs[i] && devDocs[i].data.accounts_created) || 0 })),
    channels: chans.map((c) => adminChannelRow(c.id, c.data)),
    ban: ban ? banOut(ban.id, ban.data) : null,
  });
}

function adminChannelRow(id, d) {
  return {
    id: Number(id), title: d.title || "", username: d.username || "", about: d.about || "", is_public: !!d.is_public,
    subscribers: Number(d.subscribers || 0), removed: d.removed || (d.banned ? "violation" : ""), banned: !!d.banned,
    photo: d.photo_key || "", posts: Math.max(0, Number(d.next_post || 1) - 1), last_at: Number(d.last_at || 0),
    created: ms(d.created_at), owner: d.owner_uid || "", verified: !!d.verified, interest: d.interest || "",
  };
}

function banOut(id, d) {
  return {
    uid: id, name: d.name || "", reason: d.reason || "", status: d.status, banned_at: ms(d.banned_at), purge_at: ms(d.purge_at),
    purged_at: ms(d.purged_at), lifted_at: ms(d.lifted_at), by: d.by || "", devices: (d.devices || []).length,
    ip_model: (d.ipm || []).length, ips: d.ips || [], models: d.models || [], channels: (d.channels || []).length, usernames: d.usernames || [],
  };
}

async function adminBans(fs) {
  const list = await fs.query("bans", null, 200, { orderBy: "banned_at", desc: true });
  return json({ bans: list.map((d) => banOut(d.id, d.data)) });
}

/** One channel (any, also private or banned) with a page of its posts. */
async function adminChannel(b, fs) {
  const id = channelId(b.id);
  const ch = await fs.get(`channels/${id}`);
  if (!ch) throw new ApiError(404, "not_found");
  const before = Number(b.before || 0);
  const posts = ch.data.removed ? [] : await fs.query("posts", before > 0 ? { field: "pid", op: "LESS_THAN", value: before } : null, POSTS_PAGE,
    { parent: `channels/${id}`, orderBy: "pid", desc: true });
  const owner = ch.data.owner_uid && ch.data.owner_uid !== ADMIN_UID ? await fs.get(`accounts/${ch.data.owner_uid}`) : null;
  const admUids = Object.keys(adminsOf(ch.data)).slice(0, ADMINS_MAX);
  const admAccs = admUids.length ? await fs.batchGet(admUids.map((u) => `accounts/${u}`)) : [];
  const admins = admUids.map((u, i) => ({ uid: u, name: admAccs[i] ? personName(admAccs[i].data) : "", perms: cleanPerms(adminsOf(ch.data)[u].p) }));
  return json({
    channel: adminChannelRow(id, ch.data),
    owner: owner ? userRow(ch.data.owner_uid, owner.data, null) : null,
    admins,
    posts: posts.map((p) => postOut(p.id, p.data)), more: posts.length === POSTS_PAGE,
  });
}

async function adminPostDelete(b, admin, env, fs) {
  const id = channelId(b.channel);
  const pid = Number(b.id);
  if (!Number.isSafeInteger(pid) || pid < 1) throw new ApiError(400, "bad_id");
  const gone = await deletePostDoc(env, fs, id, pid);
  await audit(fs, admin, "delete_post", `${id}/${pid}`, "");
  return json({ ok: true, deleted: gone });
}

/** Deletes a channel at once, without banning its owner: everyone sees "Deleted channel". */
async function adminChannelDelete(b, admin, env, fs, ctx) {
  const id = channelId(b.id);
  if (id === OFFICIAL_ID) throw new ApiError(400, "bad_id");
  const ch = await fs.get(`channels/${id}`);
  if (!ch || ch.data.removed) throw new ApiError(404, "not_found");
  const writes = tombWrites(fs, id, ch, "deleted", "free");
  if (ch.data.owner_uid) {
    const acc = await fs.get(`accounts/${ch.data.owner_uid}`);
    if (acc) writes.push(fs.merge(`accounts/${ch.data.owner_uid}`, { channels_count: Math.max(0, Number(acc.data.channels_count || 1) - 1) }));
  }
  await fs.commit(writes);
  searchCache.clear();
  await audit(fs, admin, "delete_channel", String(id), cleanText(b.reason, 200) || "");
  later(ctx, runJobs(env, null, 30));
  return json({ ok: true });
}

/**
 * Instant removal (no ban): the account and everything of it go now — channels (everyone sees
 * "Deleted channel"; posts and pictures are wiped by the cleaning jobs right after), its key,
 * sessions, subscriptions, uploads, any old ban or phone block — and its place on the phone is
 * freed, so the same phone can make a new account as if it were new. Needs the dashboard password again.
 */
async function adminPurgeNow(b, admin, env, fs, ctx) {
  const uid = uidOf(b.uid);
  await recheckPassword(env, admin, String(b.password || ""));
  const [acc, ban] = await Promise.all([fs.get(`accounts/${uid}`), fs.get(`bans/${uid}`)]);
  if (!acc && !ban) throw new ApiError(404, "not_found");
  const a = acc ? acc.data : {};
  const chans = (await fs.query("channels", { field: "owner_uid", op: "EQUAL", value: uid }, 50)).filter((c) => !c.data.removed);
  const devices = uniq([a.device_hash, ...(Array.isArray(a.devices_used) ? a.devices_used : []), ...((ban && ban.data.devices) || [])])
    .filter((d) => /^[0-9a-f]{64}$/.test(d)).slice(0, 10);
  const devDocs = await fs.batchGet(devices.map((d) => `devices/${d}`));
  const writes = [];
  for (const c of chans) writes.push(...tombWrites(fs, c.id, c, "deleted", "free"));
  if (a.key_hash) writes.push(fs.del(`key_index/${a.key_hash}`));
  if (ban) {
    if (ban.data.key_hash) writes.push(fs.del(`key_index/${ban.data.key_hash}`));
    for (const d of ban.data.devices || []) writes.push(fs.del(`blocks/d_${d}`));
    for (const h of ban.data.ipm || []) writes.push(fs.del(`blocks/im_${h}`));
    for (const h of ban.data.wm || []) writes.push(fs.del(`blocks/${h}`));
    writes.push(fs.del(`bans/${uid}`));
  }
  devDocs.forEach((d, i) => {
    if (!d) return;
    const ids = (d.data.account_ids || []).filter((x) => x !== uid);
    writes.push(fs.merge(`devices/${devices[i]}`, { account_ids: ids, accounts_created: ids.length }));
  });
  if (acc) writes.push(fs.merge(`accounts/${uid}`, { status: "purged", key_hash: "" }));
  writes.push(fs.set(`jobs/a_${uid}`, { kind: "account", uid, created_at: new Date() }));
  for (let i = 0; i < writes.length; i += 400) await fs.commit(writes.slice(i, i + 400));
  // Signed out now (the cleaning job deletes the sessions; these can't be renewed from this moment).
  const sessions = await fs.query("sessions", { field: "uid", op: "EQUAL", value: uid }, 200);
  if (sessions.length) await fs.commit(sessions.map((s) => fs.del(`sessions/${s.id}`)));
  if (ban) await banList(env, "remove", uid);
  searchCache.clear();
  await audit(fs, admin, "purge_now", uid, [a.first_name, a.last_name].filter(Boolean).join(" ") || (ban && ban.data.name) || "");
  later(ctx, runJobs(env, null, 35));
  return json({ ok: true, channels: chans.length, devices: devDocs.filter(Boolean).length });
}

/** Sensitive actions ask for the dashboard password again (checked by Firebase, 5 wrong = 15 min wait). */
async function recheckPassword(env, admin, password) {
  if (password.length < 6 || password.length > 200) throw new ApiError(403, "bad_password");
  const slot = `ap:${admin.ip}:${Math.floor(Date.now() / 900000)}`;
  const fails = Number((await env.LIMITS.get(slot)) || 0);
  if (fails >= ADMIN_LOGIN_FAILS) throw new ApiError(429, "rate_limited");
  let ok = false;
  try {
    const r = await fetch(`https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=${encodeURIComponent(env.FIREBASE_API_KEY)}`, {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email: admin.email, password, returnSecureToken: true }),
    });
    ok = r.ok && String((await r.json()).email || "").toLowerCase() === String(admin.email).toLowerCase();
  } catch {
    throw new ApiError(502, "auth_unreachable");
  }
  if (!ok) {
    await env.LIMITS.put(slot, String(fails + 1), { expirationTtl: 960 });
    throw new ApiError(403, "bad_password");
  }
}

/* ---------- the Passkal channel ---------- */

async function ensureOfficial(fs) {
  let d = await officialDoc(fs, true);
  if (!d) {
    try {
      await fs.commit([fs.create(`channels/${OFFICIAL_ID}`, {
        title: "Passkal", about: "", is_public: true, owner_uid: ADMIN_UID, official: true, verified: true,
        subscribers: 0, created_at: new Date(), next_post: 1, terms: [], tags: [], username: OFFICIAL_USERNAME,
      })]);
    } catch (e) {
      if (!(e instanceof ApiError && e.code === "busy")) throw e;
    }
    d = await officialDoc(fs, true);
  }
  return d;
}

async function adminOfficialGet(b, fs) {
  const ch = await ensureOfficial(fs);
  const before = Number(b.before || 0);
  const posts = await fs.query("posts", before > 0 ? { field: "pid", op: "LESS_THAN", value: before } : null, POSTS_PAGE,
    { parent: `channels/${OFFICIAL_ID}`, orderBy: "pid", desc: true });
  return json({ channel: adminChannelRow(OFFICIAL_ID, ch.data), posts: posts.map((p) => postOut(p.id, p.data)), more: posts.length === POSTS_PAGE });
}

async function adminOfficialSave(b, admin, env, fs) {
  const ch = await ensureOfficial(fs);
  const title = cleanName(b.title, false, 32);
  if (!title) throw new ApiError(400, "bad_title");
  const about = cleanText(b.about, 300);
  if (about === null) throw new ApiError(400, "bad_text");
  const photo = await ownPicture(fs, b.photo, ADMIN_UID);
  await fs.commit([fs.merge(`channels/${OFFICIAL_ID}`, { title, about, photo_key: photo }, { updateTime: ch.updateTime })]);
  if (ch.data.photo_key && ch.data.photo_key !== photo) await dropMedia(env, fs, [ch.data.photo_key]);
  officialCache.at = 0;
  await audit(fs, admin, "official_save", "", title);
  return json({ ok: true });
}

async function adminOfficialPost(b, admin, fs, env, ctx) {
  const ch = await ensureOfficial(fs);
  const text = cleanText(b.text, OFFICIAL_MESSAGE_MAX);
  if (text === null) throw new ApiError(400, "bad_text");
  const ents = cleanEnts(b.ents, text);
  let mediaDoc = null;
  if (b.media && b.media.id) {
    mediaDoc = await fs.get(`uploads/${mediaIdOf(b.media.id)}`);
    if (!mediaDoc || mediaDoc.data.uid !== ADMIN_UID || mediaDoc.data.used || mediaDoc.data.kind !== "photo") throw new ApiError(400, "bad_media");
  }
  const post = await writePost(fs, OFFICIAL_ID, ch, { text, ents, mediaDoc, mediaId: b.media && b.media.id, thumb: b.media && b.media.thumb, by: ADMIN_UID });
  officialCache.at = 0;
  later(ctx, pushPost(env, OFFICIAL_ID, ch.data.title || "Passkal", text, ents, post.media));
  await audit(fs, admin, "official_post", String(post.id), text.slice(0, 80));
  return json({ post });
}

async function adminOfficialEdit(b, admin, fs) {
  const post = await editPostDoc(fs, OFFICIAL_ID, b, OFFICIAL_MESSAGE_MAX);
  await audit(fs, admin, "official_edit", String(post.id), "");
  return json({ post });
}

/** Pictures from the dashboard: X-Kind photo (Passkal channel posts), avatar (its picture) or ad. */
async function adminUpload(request, admin, env, fs) {
  const kind = request.headers.get("X-Kind") || "";
  if (!["photo", "avatar", "ad"].includes(kind)) throw new ApiError(400, "bad_media");
  const got = await readUpload(request, kind, ADMIN_FILE_MAX, env);
  return json(await storeUpload(env, fs, ADMIN_UID, kind, got));
}

/* ---------- ads ---------- */

async function adminAds(fs) {
  const list = await fs.query("ads", null, 50, { orderBy: "created_at", desc: true });
  return json({ ads: list.map((d) => ({ ...adOut(d.id, d.data), status: d.data.status, created: ms(d.data.created_at), hours: d.data.hours || 0 })) });
}

async function adminAdCreate(b, admin, fs) {
  const title = cleanName(b.title, false, AD_TITLE_MAX);
  if (!title) throw new ApiError(400, "bad_title");
  const text = cleanText(b.body, AD_BODY_MAX);
  if (text === null) throw new ApiError(400, "bad_text");
  const link = String(b.link || "").trim();
  if (link && !safeLink(link, AD_LINK_MAX)) throw new ApiError(400, "bad_link");
  const hours = Number(b.hours);
  if (!AD_HOURS.includes(hours)) throw new ApiError(400, "bad_hours");
  // Shown only in channels of these interests (none = every channel).
  const interests = [...new Set((Array.isArray(b.interests) ? b.interests : []).map(String))].filter((k) => INTEREST_KEYS.includes(k));
  const photo = mediaIdOf(b.photo);
  const up = await fs.get(`uploads/${photo}`);
  if (!up || up.data.uid !== ADMIN_UID || up.data.kind !== "ad" || up.data.used) throw new ApiError(400, "bad_media");
  const now = new Date();
  const id = "ad" + randomId(18);
  await fs.commit([
    fs.create(`ads/${id}`, { title, body: text, link, photo, hours, interests, status: "active", created_at: now, until: new Date(now.getTime() + hours * 3600000) }),
    fs.merge(`uploads/${photo}`, { used: true }),
  ]);
  adCache.at = 0;
  await audit(fs, admin, "ad_create", id, `${title} (${hours}h)`);
  return json({ ok: true, id });
}

async function adminAdStop(b, admin, env, fs) {
  const id = String(b.id || "");
  if (!/^ad[A-Za-z0-9]{18}$/.test(id)) throw new ApiError(400, "bad_id");
  const ad = await fs.get(`ads/${id}`);
  if (!ad) throw new ApiError(404, "not_found");
  await fs.commit([fs.merge(`ads/${id}`, { status: "stopped", until: new Date() })]);
  adCache.at = 0;
  await audit(fs, admin, "ad_stop", id, ad.data.title || "");
  return json({ ok: true });
}

/** Ad reports, grouped by ad (newest 300 open reports). The reporter is never shown. */
async function adminAdReports(fs) {
  const rows = await fs.query("ad_reports", { field: "status", op: "EQUAL", value: "new" }, 300);
  const by = new Map();
  for (const r of rows) {
    const k = r.data.ad;
    if (!by.has(k)) by.set(k, { ad: k, count: 0, reasons: {}, last: 0 });
    const g = by.get(k);
    g.count++;
    g.reasons[r.data.reason] = (g.reasons[r.data.reason] || 0) + 1;
    g.last = Math.max(g.last, ms(r.data.at));
  }
  const list = [...by.values()].sort((a, b2) => b2.count - a.count);
  const ads = await fs.batchGet(list.map((g) => `ads/${g.ad}`));
  list.forEach((g, i) => {
    const d = ads[i];
    g.title = d ? d.data.title || "" : "";
    g.status = d ? d.data.status || "" : "gone";
    g.until = d ? new Date(d.data.until).getTime() || 0 : 0;
  });
  return json({ ads: list });
}

async function adminAdReportsClose(b, admin, fs) {
  const id = String(b.id || "");
  if (!/^ad[A-Za-z0-9]{18}$/.test(id)) throw new ApiError(400, "bad_id");
  const rows = await fs.query("ad_reports", { field: "ad", op: "EQUAL", value: id }, 300);
  const open = rows.filter((r) => r.data.status === "new");
  if (open.length) await fs.commit(open.map((r) => fs.merge(`ad_reports/${r.id}`, { status: "seen" })));
  await audit(fs, admin, "ad_reports_close", id, String(open.length));
  return json({ ok: true, closed: open.length });
}

/* ---------- privacy policy + terms of use ---------- */

async function adminLegalSave(b, admin, fs, name) {
  const ar = cleanText(b.ar, PRIVACY_MAX);
  const en = cleanText(b.en, PRIVACY_MAX);
  if (ar === null || en === null) throw new ApiError(400, "bad_text");
  await fs.commit([fs.set(`config/${name}`, { ar, en, updated_at: new Date(), by: admin.email })]);
  docCache[name].at = 0;
  docCache[name].data = null;
  await audit(fs, admin, `${name}_save`, "", `${[...ar].length}/${[...en].length}`);
  return json({ ok: true });
}

/* ---------- reports (who reported is never shown) ---------- */

async function adminReports(fs) {
  const list = await fs.query("reports", { field: "status", op: "EQUAL", value: "new" }, 500);
  const by = new Map();
  for (const r of list) {
    const id = Number(r.data.channel_id);
    const g = by.get(id) || { channel: id, count: 0, severity: 0, score: 0, reasons: {}, groups: {}, notes: [], users: {}, last: 0 };
    const sev = SEVERITY[r.data.reason] || 1;
    g.count++;
    g.score += sev;
    g.severity = Math.max(g.severity, sev);
    g.reasons[r.data.reason] = (g.reasons[r.data.reason] || 0) + 1;
    g.groups[r.data.group] = (g.groups[r.data.group] || 0) + 1;
    if (r.data.target_uid) g.users[r.data.target_uid] = (g.users[r.data.target_uid] || 0) + 1;
    if (r.data.note && g.notes.length < 10) g.notes.push(String(r.data.note).slice(0, 300));
    g.last = Math.max(g.last, ms(r.data.created_at));
    by.set(id, g);
  }
  const rows = [...by.values()];
  const chans = await fs.batchGet(rows.map((r) => `channels/${r.channel}`));
  rows.forEach((r, i) => {
    const c = chans[i];
    r.title = c ? c.data.title || "" : "";
    r.username = c ? c.data.username || "" : "";
    r.owner = c ? c.data.owner_uid || "" : "";
    r.removed = c ? c.data.removed || (c.data.banned ? "violation" : "") : "gone";
    r.is_public = c ? !!c.data.is_public : false;
  });
  rows.sort((a, b2) => b2.severity - a.severity || b2.score - a.score || b2.last - a.last);
  return json({ channels: rows.slice(0, 200) });
}

async function adminReportsClose(b, admin, fs) {
  const id = channelId(b.channel);
  const list = await fs.query("reports", { field: "channel_id", op: "EQUAL", value: id }, 300);
  const open = list.filter((r) => r.data.status === "new");
  if (open.length) await fs.commit(open.map((r) => fs.merge(`reports/${r.id}`, { status: "closed", closed_at: new Date() })));
  await audit(fs, admin, "reports_close", String(id), String(open.length));
  return json({ ok: true, closed: open.length });
}

/* ---------- errors & stability ---------- */

function errOut(id, d) {
  const resolved = ms(d.resolved_at);
  const last = ms(d.last_seen);
  return {
    id, level: d.level || "", type: d.type || "", message: d.message || "", where: d.where || "", top: d.top || [],
    count: Number(d.count || 0), devices: (d.devices || []).length, first: Number(d.first_ms || 0) || last, last,
    app: d.last_app || "", android: d.last_android || "", model: d.last_model || "", country: d.last_country || "",
    versions: d.versions || [], models: (d.models || []).slice(0, 30), muted: !!d.muted, resolved,
    status: d.muted ? "muted" : resolved && last > resolved ? "regressed" : resolved ? "resolved" : "open",
    screen: d.last_screen || "", platform: d.platform === "ios" ? "ios" : "android",
    severity: d.severity || (d.level === "crash" || d.level === "anr" ? "critical" : d.level === "error" ? "high" : "low"),
  };
}

async function adminErrors(b, fs) {
  const list = await fs.query("error_groups", null, 300, { orderBy: "last_seen", desc: true });
  return json({ groups: list.map((d) => errOut(d.id, d.data)) });
}

async function adminErrorDetail(b, env, fs) {
  const id = String(b.id || "");
  if (!/^[0-9a-f]{20}$/.test(id)) throw new ApiError(400, "bad_id");
  const g = await fs.get(`error_groups/${id}`);
  if (!g) throw new ApiError(404, "not_found");
  let sample = null;
  const key = String(g.data.last_log || "");
  if (/^logs\/\d{4}-\d{2}-\d{2}\/[0-9a-f]{16}\/[0-9]+-[A-Za-z0-9]{6}\.json$/.test(key)) {
    const obj = await env.MEDIA.get(key);
    if (obj) {
      try {
        const log = JSON.parse(typeof obj.text === "function" ? await obj.text() : new TextDecoder().decode(obj.body));
        const ev = (log.events || []).find((e) => (e.type || "") === (g.data.type || "") && (e.level || "") === (g.data.level || "")) || (log.events || [])[0] || null;
        sample = { at: log.at, country: log.country, platform: log.platform === "ios" ? "ios" : "android", app: log.app, device: log.device, signed_in: !!log.uid, event: ev };
      } catch {}
    }
  }
  return json({ group: errOut(id, g.data), sample });
}

async function adminErrorMark(b, admin, fs) {
  const id = String(b.id || "");
  if (!/^[0-9a-f]{20}$/.test(id)) throw new ApiError(400, "bad_id");
  const st = String(b.status || "");
  const now = new Date();
  const data = st === "resolved" ? { resolved_at: now, muted: false } : st === "muted" ? { muted: true } : st === "open" ? { muted: false, resolved_at: null } : null;
  if (!data) throw new ApiError(400, "bad_request");
  await fs.commit([fs.merge(`error_groups/${id}`, data)]);
  await audit(fs, admin, `error_${st}`, id, "");
  return json({ ok: true });
}

/**
 * Everything about the system: the load numbers per hour (this period and the one before it,
 * for the arrows), a live check of Firestore / R2 / KV / Google sign-in with their times,
 * totals, and Cloudflare's own Worker numbers when CF_API_TOKEN + CF_ACCOUNT_ID are set.
 */
async function adminStats(b, env, fs) {
  const hours = Math.max(1, Math.min(168, Number(b.hours) || 24));
  const now = Date.now();
  const keys = [];
  for (let i = hours * 2 - 1; i >= 0; i--) keys.push(hourKey(now - i * 3600000));
  const time = async (fn) => {
    const t = Date.now();
    try {
      await fn();
      return { ok: true, ms: Date.now() - t };
    } catch (e) {
      return { ok: false, ms: Date.now() - t, error: String((e && (e.code || e.message)) || "error").slice(0, 80) };
    }
  };
  const [docs, fsCheck, r2Check, kvCheck, totals, cf] = await Promise.all([
    fs.batchGet(keys.map((k) => `metrics/h_${k}`)),
    time(() => fs.get("config/privacy")),
    time(() => env.MEDIA.head("health/probe")),
    time(() => env.LIMITS.get("admin_epoch")),
    Promise.all([
      fs.count("accounts"), fs.count("channels"), fs.count("bans", { field: "status", op: "EQUAL", value: "pending" }),
      fs.count("reports", { field: "status", op: "EQUAL", value: "new" }), fs.count("error_groups"), fs.count("jobs"),
    ]).catch(() => [null, null, null, null, null, null]),
    cloudflareNumbers(env, hours),
  ]);
  // What this server copy has counted but not written yet (so the newest hour is complete).
  const live = {};
  for (const [k, bk] of METRICS.buckets) {
    live[k] = {};
    for (const [f, n] of bk.add) live[k][f] = n;
    for (const [f, n] of bk.max) live[k][f] = Math.max(live[k][f] || 0, n);
  }
  const series = keys.map((k, i) => {
    const d = docs[i] ? { ...docs[i].data } : {};
    delete d.hour;
    for (const [f, n] of Object.entries(live[k] || {})) d[f] = f === "ms_max" ? Math.max(d[f] || 0, n) : (d[f] || 0) + n;
    return { hour: k, ...d };
  });
  const gt = googleTokens.google_token;
  const google = gt ? { ok: true, expires_in: Math.max(0, gt.exp - Math.floor(Date.now() / 1000)) } : { ok: true, expires_in: 0 };
  const [users, channels, bans, reports, errors, jobs] = totals;
  return json({
    hours, series,
    health: { worker: { ok: true }, firestore: fsCheck, r2: r2Check, kv: kvCheck, google },
    totals: { users, channels, bans_pending: bans, reports_new: reports, error_groups: errors, jobs },
    cloudflare: cf,
    limits: { worker_requests_day: 100000, firestore_reads_day: 50000, firestore_writes_day: 20000, kv_reads_day: 100000, kv_writes_day: 1000, subrequests: Number(env.SUBREQ_LIMIT || 40) },
    server_copy: { started: ISOLATE_STARTED, pending_metrics: METRICS.buckets.size },
  });
}

const ISOLATE_STARTED = Date.now();

/** Cloudflare's own numbers for this Worker (requests, errors, sub-requests, CPU time), if a token is set. */
async function cloudflareNumbers(env, hours) {
  if (!env.CF_API_TOKEN || !env.CF_ACCOUNT_ID) return { configured: false };
  const until = new Date();
  const since = new Date(until.getTime() - hours * 3600000);
  const query = `query($a: string!, $s: string, $from: Time!, $to: Time!) { viewer { accounts(filter: {accountTag: $a}) {
    workersInvocationsAdaptive(limit: 20, filter: {scriptName: $s, datetime_geq: $from, datetime_leq: $to}) {
      sum { requests errors subrequests } quantiles { cpuTimeP50 cpuTimeP99 } dimensions { status } } } } }`;
  try {
    const r = await fetch("https://api.cloudflare.com/client/v4/graphql", {
      method: "POST",
      headers: { Authorization: `Bearer ${env.CF_API_TOKEN}`, "Content-Type": "application/json" },
      body: JSON.stringify({ query, variables: { a: env.CF_ACCOUNT_ID, s: env.CF_SCRIPT || "passkalapp", from: since.toISOString(), to: until.toISOString() } }),
    });
    const d = await r.json();
    if (!r.ok || (d.errors && d.errors.length)) return { configured: true, ok: false, error: String((d.errors && d.errors[0] && d.errors[0].message) || r.status).slice(0, 160) };
    const rows = (((d.data || {}).viewer || {}).accounts || [])[0];
    const list = (rows && rows.workersInvocationsAdaptive) || [];
    return {
      configured: true, ok: true,
      rows: list.map((x) => ({ status: x.dimensions && x.dimensions.status, requests: x.sum.requests, errors: x.sum.errors, subrequests: x.sum.subrequests, cpu_p50: x.quantiles.cpuTimeP50, cpu_p99: x.quantiles.cpuTimeP99 })),
    };
  } catch (e) {
    return { configured: true, ok: false, error: String(e && e.message).slice(0, 160) };
  }
}
