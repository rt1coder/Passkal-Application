/* ---------------- v18: subscribers, channel bans, the public channel page, inactive accounts ---------------- */
// Subscribers: channels/<id>/members/<uid> {uid, joined_at} (newest first, for the owner's list).
// Channel bans: the uid goes into channels/<id>.kicked (checked with the channel itself, no extra read)
// and channels/<id>/bans/<uid> {uid, at, by} (the owner's list). A ban removes the subscription
// (the number goes down); after an unban, coming back is a new join with a new date.

const MEMBERS_PAGE = 50;
const CH_BANS_MAX = 2000;
const INACTIVE_DAYS = 180;
const ACTIVE_DAYS = 7;
const SEEN_EVERY_MS = 6 * 3600 * 1000;
const PUBLIC_PER_MIN = 60;

function uidArg(v) {
  const s = String(v || "");
  if (!/^[A-Za-z0-9]{20}$/.test(s)) throw new ApiError(400, "bad_id");
  return s;
}

function personName(a) {
  return [a.first_name, a.last_name].filter(Boolean).join(" ").slice(0, 64);
}

/** Banned from this channel by its owner? (the channel document is already in hand) */
function kickedFrom(ch, uid) {
  return !!uid && Array.isArray(ch.data.kicked) && ch.data.kicked.includes(uid) && ch.data.owner_uid !== uid;
}

function bannedError(ch) {
  return new ApiError(403, "channel_banned", { title: String(ch.data.title || "").slice(0, 64) });
}

/** Channels made before v18: their subscribers are copied once into the members list. */
async function membersBackfill(fs, id, ch) {
  if (ch.data.mv) return;
  const subs = await fs.query("subscriptions", { field: "channel", op: "EQUAL", value: id }, 3000);
  const kicked = new Set(Array.isArray(ch.data.kicked) ? ch.data.kicked : []);
  const writes = subs.filter((s) => s.data.uid && !kicked.has(s.data.uid)).map((s) =>
    fs.set(`channels/${id}/members/${s.data.uid}`, { uid: s.data.uid, joined_at: s.data.joined_at ? new Date(s.data.joined_at) : new Date(0) }));
  for (let i = 0; i < writes.length; i += 400) await fs.commit(writes.slice(i, i + 400));
  await fs.commit([fs.merge(`channels/${id}`, { mv: 1 })]);
}

async function ownedForMembers(fs, b, who) {
  const id = channelId(b.channel);
  if (id === OFFICIAL_ID) throw new ApiError(403, "not_owner");
  const ch = await staffChannel(fs, id, who.uid, "ban");
  return { id, ch };
}

/** Owner: the subscribers, newest first (picture, name, when they joined). */
async function channelMembers(b, who, env) {
  const fs = await firestore(env);
  const { id, ch } = await ownedForMembers(fs, b, who);
  await membersBackfill(fs, id, ch);
  const after = Number(b.after || 0);
  const rows = await fs.query("members", null, MEMBERS_PAGE, {
    parent: `channels/${id}`, orderBy: "joined_at", desc: true, after: after > 0 ? new Date(after) : null,
  });
  const accs = await fs.batchGet(rows.map((r) => `accounts/${r.id}`));
  const out = [];
  const gone = [];
  rows.forEach((r, i) => {
    const a = accs[i];
    if (!a || a.data.status === "deleted" || a.data.status === "purged") return void gone.push(r.id);
    if (a.data.status !== "active") return;
    out.push({ uid: r.id, name: personName(a.data), photo: a.data.photo_key || "", joined_at: ms(r.data.joined_at), owner: r.id === ch.data.owner_uid });
  });
  // Accounts that no longer exist leave the list.
  if (gone.length) await fs.commit(gone.map((u) => fs.del(`channels/${id}/members/${u}`))).catch(() => {});
  const next = rows.length === MEMBERS_PAGE ? ms(rows[rows.length - 1].data.joined_at) : 0;
  return json({ members: out, next, count: Number(ch.data.subscribers || 0) });
}

/** Owner: ban + remove. Out of the channel now; can't read it or come back until unbanned. */
async function channelBan(b, who, env, ctx) {
  const uid = uidArg(b.uid);
  const fs = await firestore(env);
  const { id, ch } = await ownedForMembers(fs, b, who);
  if (uid === who.uid || uid === ch.data.owner_uid) throw new ApiError(400, "bad_request");
  // Only the owner bans an admin (and they stop being one).
  const isAdmin = !!adminsOf(ch.data)[uid];
  if (isAdmin && ch.data.owner_uid !== who.uid) throw new ApiError(403, "not_owner");
  const kicked = Array.isArray(ch.data.kicked) ? ch.data.kicked : [];
  mediaForget(uid);
  if (kicked.includes(uid)) return json({ ok: true, subscribers: Number(ch.data.subscribers || 0) });
  if (kicked.length >= CH_BANS_MAX) throw new ApiError(403, "ban_limit");
  const [sub, acc] = await fs.batchGet([`subscriptions/${uid}_${id}`, `accounts/${uid}`]);
  if (!sub && !acc) throw new ApiError(404, "not_found");
  const tr = [{ fieldPath: "kicked", appendMissingElements: { values: [{ stringValue: uid }] } }];
  if (sub) tr.push({ fieldPath: "subscribers", increment: { integerValue: "-1" } });
  const writes = [
    fs.transform(`channels/${id}`, tr, { exists: true }),
    fs.set(`channels/${id}/bans/${uid}`, { uid, at: new Date(), by: who.uid }),
    fs.del(`channels/${id}/members/${uid}`),
  ];
  if (sub) writes.push(fs.del(`subscriptions/${uid}_${id}`, { exists: true }));
  try {
    await fs.commit(writes);
  } catch (e) {
    // Left (or was banned) at this very moment: ask again.
    if (e instanceof ApiError && e.code === "busy") throw new ApiError(409, "busy");
    throw e;
  }
  if (isAdmin) await adminDrop(fs, id, uid, "banned", who.uid);
  if (sub) later(ctx, pushFollow(env, uid, id, false));
  return json({ ok: true, subscribers: Math.max(0, Number(ch.data.subscribers || 0) - (sub ? 1 : 0)) });
}

/** Owner: lift a ban. They can join again (a new join, with today's date). */
async function channelUnban(b, who, env) {
  const uid = uidArg(b.uid);
  const fs = await firestore(env);
  const { id } = await ownedForMembers(fs, b, who);
  await fs.commit([
    fs.transform(`channels/${id}`, [{ fieldPath: "kicked", removeAllFromArray: { values: [{ stringValue: uid }] } }], { exists: true }),
    fs.del(`channels/${id}/bans/${uid}`),
  ]);
  return json({ ok: true });
}

/** Owner: the banned list, newest first. */
async function channelBans(b, who, env) {
  const fs = await firestore(env);
  const { id, ch } = await ownedForMembers(fs, b, who);
  const after = Number(b.after || 0);
  const rows = await fs.query("bans", null, MEMBERS_PAGE, {
    parent: `channels/${id}`, orderBy: "at", desc: true, after: after > 0 ? new Date(after) : null,
  });
  const accs = await fs.batchGet(rows.map((r) => `accounts/${r.id}`));
  const out = rows.map((r, i) => {
    const a = accs[i] && accs[i].data;
    return { uid: r.id, name: a ? personName(a) : "", photo: (a && a.photo_key) || "", at: ms(r.data.at), gone: !a || a.status === "deleted" || a.status === "purged" };
  });
  const next = rows.length === MEMBERS_PAGE ? ms(rows[rows.length - 1].data.at) : 0;
  return json({ bans: out, next, count: Array.isArray(ch.data.kicked) ? ch.data.kicked.length : 0 });
}

/* ---------- the public channel page (passkalcom.web.app/c/<name>): no sign-in, public facts only ---------- */

const pubHits = new Map();

/** A few lookups a minute per address (per server copy); answers are also cached at the edge. */
function pubLimit(ip) {
  const now = Date.now();
  const h = pubHits.get(ip);
  if (!h || now - h.t > 60000) {
    if (pubHits.size > 5000) pubHits.clear();
    pubHits.set(ip, { t: now, n: 1 });
    return;
  }
  h.n++;
  if (h.n > PUBLIC_PER_MIN) throw new ApiError(429, "rate_limited");
}

/** A public channel by its @name, or a private one by its invite code (the code is the secret). */
async function publicFind(fs, url) {
  const u = String(url.searchParams.get("u") || "");
  const code = String(url.searchParams.get("i") || "");
  let id = 0;
  if (/^[A-Za-z][A-Za-z0-9_]{4,14}$/.test(u)) {
    const n = await fs.get(`usernames/${u.toLowerCase()}`);
    if (n && n.data.kind === "channel") id = Number(n.data.owner);
  } else if (/^[A-Za-z0-9]{8,32}$/.test(code)) {
    const inv = await fs.get(`invites/${code}`);
    if (inv) id = Number(inv.data.channel);
  } else {
    throw new ApiError(400, "bad_link");
  }
  if (!id || id === OFFICIAL_ID) return null;
  const ch = await fs.get(`channels/${id}`);
  if (!ch || ch.data.removed || ch.data.banned) return null;
  if (u && !ch.data.is_public) return null;
  if (code) {
    const inv = await fs.get(`invites/${code}`);
    if (!inv || linkDead(inv) || ch.data.is_public) return null;
    if (inv.data.kind !== "temp" && inviteCode(ch.data.invite) !== code) return null;
  }
  return { id, ch };
}

async function edgeCached(url, make, ctx, seconds) {
  const cache = typeof caches !== "undefined" ? caches.default : null;
  const key = new Request(url.toString(), { method: "GET" });
  if (cache) {
    const hit = await cache.match(key);
    if (hit) return hit;
  }
  const res = await make();
  if (cache && (res.status === 200 || res.status === 404)) {
    const c = new Response(res.body, res);
    c.headers.set("Cache-Control", `public, max-age=${res.status === 200 ? seconds : 60}`);
    later(ctx, cache.put(key, c.clone()));
    return c;
  }
  return res;
}

async function publicChannel(request, env, url, ctx) {
  // Private links are never cached: a link that was changed or switched off must die at once.
  const make = async () => {
    pubLimit(request.headers.get("CF-Connecting-IP") || "0.0.0.0");
    const fs = await firestore(env);
    const f = await publicFind(fs, url);
    if (!f) return json({ error: "not_found" }, 404);
    const d = f.ch.data;
    return json({
      channel: {
        title: d.title || "", about: d.about || "", username: d.is_public ? d.username || "" : "", private: !d.is_public,
        photo: !!d.photo_key, subscribers: Number(d.subscribers || 0), verified: !!d.verified,
      },
    });
  };
  if (url.searchParams.get("i")) return make();
  return edgeCached(url, make, ctx, 120);
}

async function publicChannelPhoto(request, env, url, ctx) {
  return edgeCached(url, async () => {
    pubLimit(request.headers.get("CF-Connecting-IP") || "0.0.0.0");
    const fs = await firestore(env);
    const f = await publicFind(fs, url);
    const key = f && f.ch.data.photo_key ? mediaIdOf(f.ch.data.photo_key) : "";
    if (!key) return json({ error: "not_found" }, 404);
    const up = await fs.get(`uploads/${key}`);
    if (!up || up.data.kind !== "avatar") return json({ error: "not_found" }, 404);
    const obj = await env.MEDIA.get(`avatar/${key}`);
    if (!obj) return json({ error: "not_found" }, 404);
    const bytes = obj.arrayBuffer ? await obj.arrayBuffer() : obj.body;
    return new Response(bytes, { headers: { "Content-Type": up.data.mime || "image/jpeg", "X-Content-Type-Options": "nosniff" } });
  }, ctx, 3600);
}

/* ---------- activity: who is still using Passkal; 6 months away = the account is deleted ---------- */

/** You were here (signed in and past the lock): at most every 6 hours per session. */
async function seenMark(fs, uid, sid, sess) {
  const last = sess && sess.seen_mark ? new Date(sess.seen_mark).getTime() : 0;
  if (Date.now() - last < SEEN_EVERY_MS) return;
  const now = new Date();
  try {
    await fs.commit([fs.merge(`accounts/${uid}`, { seen_at: now }, { exists: true }), ...(sid ? [fs.merge(`sessions/${sid}`, { seen_mark: now }, { exists: true })] : [])]);
  } catch {}
}

/** Accounts from before v18 get a start date: their last sign-in (at least 30 days from today left). */
async function seenBackfill(env, fs) {
  const state = (await env.LIMITS.get("seen_mig")) || "";
  if (state === "done") return 0;
  const rows = await fs.query("accounts", null, 100, { orderBy: "__name__", after: state || null });
  const floor = Date.now() - (INACTIVE_DAYS - 30) * 86400000;
  const writes = [];
  for (const a of rows) {
    if (a.data.seen_at !== undefined || a.data.status !== "active") continue;
    const t = Math.max(ms(a.data.last_login), ms(a.data.created_at), floor);
    writes.push(fs.merge(`accounts/${a.id}`, { seen_at: new Date(t) }, { exists: true }));
  }
  if (writes.length) await fs.commit(writes);
  await env.LIMITS.put("seen_mig", rows.length < 100 ? "done" : rows[rows.length - 1].id);
  return writes.length;
}

/** Cron: accounts nobody used for 6 months are deleted (same as "delete my account"). */
async function inactiveSweep(env, fs, limit) {
  const cutoff = new Date(Date.now() - INACTIVE_DAYS * 86400000);
  const due = await fs.query("accounts", { field: "seen_at", op: "LESS_THAN", value: cutoff }, 5);
  let n = 0;
  for (const a of due) {
    if (fs.calls > limit - 8) break;
    if (a.data.status !== "active") {
      // Banned / leaving accounts have their own way out: off this list.
      await fs.commit([fs.merge(`accounts/${a.id}`, { seen_at: null })]);
      continue;
    }
    await accountWipe(env, fs, a.id, a, "inactive", { ip: "", country: "", city: "" });
    await fs.commit([fs.merge(`accounts/${a.id}`, { seen_at: null })]);
    n++;
  }
  return n;
}

/** Dashboard: active (green, used in the last 7 days) and inactive (red), with how long ago. */
async function adminActivity(b, fs) {
  const kind = b.kind === "active" ? "active" : b.kind === "inactive" ? "inactive" : "all";
  const now = Date.now();
  const edge = new Date(now - ACTIVE_DAYS * 86400000);
  const after = Number(b.after || 0);
  const cur = after > 0 ? new Date(after) : null;
  let docs;
  if (kind === "active") docs = await fs.query("accounts", { field: "seen_at", op: "GREATER_THAN_OR_EQUAL", value: edge }, 50, { orderBy: "seen_at", desc: true, after: cur });
  else if (kind === "inactive") docs = await fs.query("accounts", { field: "seen_at", op: "LESS_THAN", value: edge }, 50, { orderBy: "seen_at", after: cur });
  else docs = await fs.query("accounts", null, 50, { orderBy: "seen_at", desc: true, after: cur });
  const [nActive, nInactive] = await Promise.all([
    fs.count("accounts", { field: "seen_at", op: "GREATER_THAN_OR_EQUAL", value: edge }),
    fs.count("accounts", { field: "seen_at", op: "LESS_THAN", value: edge }),
  ]);
  const rows = docs.filter((d) => d.data.status === "active" && d.data.seen_at).map((d) => {
    const seen = ms(d.data.seen_at);
    return {
      uid: d.id, name: personName(d.data), photo: d.data.photo_key || "", country: d.data.last_country || d.data.country || "",
      seen, joined: ms(d.data.created_at), active: seen >= edge.getTime(), delete_at: seen + INACTIVE_DAYS * 86400000,
    };
  });
  const last = docs[docs.length - 1];
  const next = docs.length === 50 && last && last.data.seen_at ? ms(last.data.seen_at) : 0;
  return json({ users: rows, next, active: nActive, inactive: nInactive, days: INACTIVE_DAYS, active_days: ACTIVE_DAYS });
}

/* ---------- Android App Links: passkalcom.web.app/c/... opens the app directly (official signatures only) ---------- */

const PUBLIC_TEST_KEY = "a40da80a"; // Sketchware's public test key: never trusted for links

function assetLinks(env) {
  const fps = String(env.OFFICIAL_SIGS || "").split(",").map((s) => s.trim().toLowerCase())
    .filter((s) => /^[0-9a-f]{64}$/.test(s) && !s.startsWith(PUBLIC_TEST_KEY))
    .map((s) => s.toUpperCase().match(/../g).join(":"));
  return json([{
    relation: ["delegate_permission/common.handle_all_urls"],
    target: { namespace: "android_app", package_name: "com.Passkalchannel", sha256_cert_fingerprints: fps },
  }]);
}

/* ---------- profile ID: 12 digits, starts with 2, one per account, never repeated ---------- */

function newPid() {
  const b = randomBytes(8);
  let n = 0n;
  for (const x of b) n = (n << 8n) | BigInt(x);
  return "2" + (n % 100000000000n).toString().padStart(11, "0");
}

/** An account from before v19 gets its number (the number is reserved in pids/<number>). */
async function pidEnsure(fs, uid, acc) {
  let doc = acc;
  for (let i = 0; i < 4; i++) {
    if (doc && doc.data.pid) return doc.data.pid;
    const pid = newPid();
    try {
      await fs.commit([fs.create(`pids/${pid}`, { uid }), fs.merge(`accounts/${uid}`, { pid }, { updateTime: doc.updateTime })]);
      return pid;
    } catch (e) {
      if (!(e instanceof ApiError && e.code === "busy")) throw e;
      doc = await fs.get(`accounts/${uid}`);
      if (!doc) return "";
    }
  }
  return "";
}

/** Cron: older accounts get their number, 40 at a time. */
async function pidBackfill(env, fs, limit = 1000) {
  const state = (await env.LIMITS.get("pid_mig")) || "";
  if (state === "done") return 0;
  const rows = await fs.query("accounts", null, 40, { orderBy: "__name__", after: state || null });
  let n = 0;
  let last = state;
  for (const a of rows) {
    if (fs.calls > limit - 4) return n;
    last = a.id;
    if (a.data.pid || a.data.status !== "active") continue;
    try { if (await pidEnsure(fs, a.id, a)) n++; } catch {}
  }
  await env.LIMITS.put("pid_mig", rows.length < 40 ? "done" : last);
  return n;
}
