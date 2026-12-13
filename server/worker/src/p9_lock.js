
/* ---------------- 2F key: the app lock (a 4-digit code, checked only here) ---------------- */
// The code is kept as HMAC(PEPPER, uid|code) in locks/{uid}; the phone never knows it. While an account
// has a lock, a session starts LOCKED: its tokens carry lk=1 and every API call answers 423 "locked",
// except these lock calls. The right code unlocks that session; the app locks it again when it leaves
// the screen for 5 minutes. 3 wrong codes = 30 minutes blocked (for the account, on every phone), again
// and again. "Open" is a lease kept by the server: the app renews it every 2 minutes while it's on screen;
// 5 minutes without it (app in the background, phone in a pocket) and the session is locked again.
// An open session's tokens never outlive the lease.
// Once set, a lock can be changed (with the old code) but never removed. No way back if forgotten.

const LOCK_TRIES = 3;
const LOCK_BLOCK_MS = 30 * 60 * 1000;
const LOCK_LEASE_MS = 5 * 60 * 1000;
const SD_DAYS = [0, 7, 30, 90, 180];
// Auto-lock after this long away (chosen by the user, kept here; the server's lease follows it).
// 0 = "off": no auto-lock, only the lock button (the lease is then 30 days).
const LOCK_AWAY_CHOICES = [5 * 60 * 1000, 10 * 60 * 1000, 5 * 60 * 60 * 1000, 0];
const LOCK_AWAY_OFF_MS = 30 * 24 * 60 * 60 * 1000;

function leaseMs(doc) {
  const v = doc && doc.data ? Number(doc.data.away_ms) : NaN;
  if (!LOCK_AWAY_CHOICES.includes(v)) return LOCK_LEASE_MS;
  return v === 0 ? LOCK_AWAY_OFF_MS : v;
}

function awayOf(doc) {
  const v = doc && doc.data ? Number(doc.data.away_ms) : NaN;
  return LOCK_AWAY_CHOICES.includes(v) ? v : LOCK_LEASE_MS;
}

/** Sets the auto-lock time. Only from an unlocked session. */
async function lockAway(b, who, env, device) {
  const ms = Number(b.ms);
  if (!LOCK_AWAY_CHOICES.includes(ms)) throw new ApiError(400, "bad_time");
  const fs = await firestore(env);
  const doc = await fs.get(`locks/${who.uid}`);
  if (!doc || !doc.data.hash) throw new ApiError(400, "no_lock");
  const sess = await fs.get(`sessions/${who.sid}`);
  if (!leaseOpen(sess && sess.data)) throw new ApiError(423, "locked");
  const lease = ms === 0 ? LOCK_AWAY_OFF_MS : ms;
  await fs.commit([fs.merge(`locks/${who.uid}`, { away_ms: ms }), fs.merge(`sessions/${who.sid}`, { unlocked_until: new Date(Date.now() + lease) })]);
  return json({ ok: true, away: ms });
}

function f2kAllowed(env, uid) {
  const list = String(env.F2K_USERS || "").split(",").map((x) => x.trim()).filter(Boolean);
  return list.includes("*") || list.includes(uid);
}

function goodPin(pin) {
  return typeof pin === "string" && /^[0-9]{4}$/.test(pin);
}

async function pinHash(env, uid, pin) {
  return hex(await hmac(env.PEPPER, `lock|${uid}|${pin}`));
}

function lockState(doc) {
  const d = (doc && doc.data) || {};
  const until = d.until ? new Date(d.until).getTime() : 0;
  const blocked = until > Date.now();
  return { on: !!d.hash, blocked, until: blocked ? until : 0, left: blocked ? 0 : Math.max(0, LOCK_TRIES - Number(d.fails || 0)) };
}

/** Checks [pin] against the account's code, counting wrong tries. Throws wrong_pin / lock_blocked. */
async function pinCheck(env, fs, uid, pin, doc) {
  const st = lockState(doc);
  if (st.blocked) throw lockErr(423, "lock_blocked", { until: st.until });
  if (!goodPin(pin)) throw lockErr(400, "wrong_pin", { left: st.left });
  if (safeEqual(await pinHash(env, uid, pin), doc.data.hash)) {
    if (doc.data.fails || doc.data.until) await fs.commit([fs.merge(`locks/${uid}`, { fails: 0, until: null })]);
    return;
  }
  const fails = (doc.data.until ? 0 : Number(doc.data.fails || 0)) + 1;
  if (fails >= LOCK_TRIES) {
    const until = Date.now() + LOCK_BLOCK_MS;
    await fs.commit([fs.merge(`locks/${uid}`, { fails: 0, until: new Date(until) }, { updateTime: doc.updateTime })]);
    throw lockErr(423, "lock_blocked", { until });
  }
  await fs.commit([fs.merge(`locks/${uid}`, { fails, until: null }, { updateTime: doc.updateTime })]);
  throw lockErr(400, "wrong_pin", { left: LOCK_TRIES - fails });
}

function lockErr(status, code, extra) {
  const e = new ApiError(status, code);
  e.extra = extra;
  return e;
}

async function lockStatus(who, env) {
  const fs = await firestore(env);
  const [doc, sess] = await fs.batchGet([`locks/${who.uid}`, `sessions/${who.sid}`]);
  const st = lockState(doc);
  const locked = st.on && !leaseOpen(sess && sess.data);
  return json({ ...st, locked, allowed: f2kAllowed(env, who.uid) || st.on, away: awayOf(doc) });
}

function leaseOpen(sessionData) {
  const u = sessionData && sessionData.unlocked_until ? new Date(sessionData.unlocked_until).getTime() : 0;
  return u > Date.now();
}

function leaseLeft(sessionData) {
  const u = sessionData && sessionData.unlocked_until ? new Date(sessionData.unlocked_until).getTime() : 0;
  return Math.max(0, Math.floor((u - Date.now()) / 1000));
}

/** Set a new code, or change it (the old one is needed). Only from an unlocked session. */
async function lockSet(b, who, env) {
  const fs = await firestore(env);
  const doc = await fs.get(`locks/${who.uid}`);
  if (!f2kAllowed(env, who.uid) && !(doc && doc.data.hash)) throw new ApiError(403, "not_allowed");
  if (!goodPin(b.pin)) throw new ApiError(400, "bad_pin");
  if (doc && doc.data.hash) await pinCheck(env, fs, who.uid, b.old, doc);
  const hash = await pinHash(env, who.uid, b.pin);
  const now = new Date();
  // Every other phone of this account is locked now; this one stays open.
  const others = await fs.query("sessions", { field: "uid", op: "EQUAL", value: who.uid }, 50);
  const writes = [fs.set(`locks/${who.uid}`, { hash, fails: 0, until: null, set_at: now })];
  const lease = new Date(Date.now() + leaseMs(doc));
  for (const s of others) if (!s.data.revoked) writes.push(fs.merge(`sessions/${s.id}`, { unlocked_until: s.id === who.sid ? lease : null }));
  await fs.commit(writes);
  return json({ ok: true, on: true });
}

/** Checks the current code before it is changed (same wrong-try counting as unlocking); nothing else changes. */
async function lockVerify(b, who, env) {
  const fs = await firestore(env);
  const doc = await fs.get(`locks/${who.uid}`);
  if (!doc || !doc.data.hash) throw new ApiError(400, "no_lock");
  await pinCheck(env, fs, who.uid, String(b.pin || ""), doc);
  return json({ ok: true });
}

/** The right code: this session opens, and gets an unlocked token. */
async function lockUnlock(b, who, env, device) {
  const fs = await firestore(env);
  const doc = await fs.get(`locks/${who.uid}`);
  if (!doc || !doc.data.hash) {
    return json({ ok: true, access: await accessToken(env, who.uid, who.sid, device, false, ACCESS_TTL, who.at, who.pf), ttl: ACCESS_TTL });
  }
  await pinCheck(env, fs, who.uid, String(b.pin || ""), doc);
  const now = new Date();
  await fs.commit([fs.merge(`sessions/${who.sid}`, { unlocked_until: new Date(Date.now() + leaseMs(doc)), unlocked_at: now, seen_mark: now })]);
  // The right code = really here (counts for the 6-month rule).
  try { await fs.commit([fs.merge(`accounts/${who.uid}`, { seen_at: now }, { exists: true })]); } catch {}
  const ttl = Math.min(ACCESS_TTL, leaseMs(doc) / 1000);
  return json({ ok: true, access: await accessToken(env, who.uid, who.sid, device, false, ttl, who.at, who.pf), ttl });
}

/** The app is on screen (every 2 minutes): the open lease goes on for 5 more minutes. */
async function lockAlive(who, env, device) {
  const fs = await firestore(env);
  const doc = await fs.get(`locks/${who.uid}`);
  if (!doc || !doc.data.hash) return json({ ok: true, on: false });
  const sess = await fs.get(`sessions/${who.sid}`);
  if (!leaseOpen(sess && sess.data)) throw new ApiError(423, "locked");
  await fs.commit([fs.merge(`sessions/${who.sid}`, { unlocked_until: new Date(Date.now() + leaseMs(doc)) })]);
  await seenMark(fs, who.uid, who.sid, sess && sess.data);
  const ttl = Math.min(ACCESS_TTL, leaseMs(doc) / 1000);
  return json({ ok: true, on: true, access: await accessToken(env, who.uid, who.sid, device, false, ttl, who.at, who.pf), ttl });
}

/** The app left the screen (or the lock button): this session needs the code again. */
async function lockNow(who, env, device) {
  const fs = await firestore(env);
  const doc = await fs.get(`locks/${who.uid}`);
  if (!doc || !doc.data.hash) return json({ ok: true, on: false });
  await fs.commit([fs.merge(`sessions/${who.sid}`, { unlocked_until: null })]);
  return json({ ok: true, on: true, access: await accessToken(env, who.uid, who.sid, device, true, ACCESS_TTL, who.at, who.pf), ttl: ACCESS_TTL });
}

/** Is this session locked? (login / refresh) → { locked, ttl } (ttl: how long an open token may live). */
async function sessionLock(fs, uid, sessionData) {
  const doc = await fs.get(`locks/${uid}`);
  if (!(doc && doc.data.hash)) return { locked: false, ttl: ACCESS_TTL };
  if (!leaseOpen(sessionData)) return { locked: true, ttl: ACCESS_TTL };
  return { locked: false, ttl: Math.min(ACCESS_TTL, leaseLeft(sessionData)) };
}

/* ---------------- self-destruct: the account goes if you're away too long ---------------- */
// sd/{uid} = { days, at (deadline), bumped }. Any use of the app (sign-in, token refresh) moves the
// deadline, at most once a day. The cron deletes accounts whose deadline passed.

async function sdSet(b, who, env) {
  const days = Number(b.days);
  if (!SD_DAYS.includes(days)) throw new ApiError(400, "bad_days");
  const fs = await firestore(env);
  if (days === 0) {
    await fs.commit([fs.del(`sd/${who.uid}`)]);
    return json({ days: 0 });
  }
  const now = Date.now();
  await fs.commit([fs.set(`sd/${who.uid}`, { uid: who.uid, days, at: new Date(now + days * 86400000), bumped: new Date(now) })]);
  return json({ days, at: now + days * 86400000 });
}

async function sdGet(who, env) {
  const fs = await firestore(env);
  const d = await fs.get(`sd/${who.uid}`);
  return json(d ? { days: d.data.days, at: new Date(d.data.at).getTime() } : { days: 0 });
}

/** You were here: push the deadline (at most once a day). */
async function sdSeen(fs, uid) {
  const d = await fs.get(`sd/${uid}`);
  if (!d) return;
  const now = Date.now();
  if (now - new Date(d.data.bumped).getTime() < 86400000) return;
  await fs.commit([fs.merge(`sd/${uid}`, { at: new Date(now + d.data.days * 86400000), bumped: new Date(now) })]);
}

/** Cron: accounts whose time ran out are deleted (same as "delete my account"). */
async function sdSweep(env, fs, limit) {
  const due = await fs.query("sd", { field: "at", op: "LESS_THAN", value: new Date() }, 5);
  let n = 0;
  for (const d of due) {
    if (fs.calls > limit - 8) break;
    const acc = await fs.get(`accounts/${d.data.uid}`);
    if (acc && acc.data.status === "active") await accountWipe(env, fs, d.data.uid, acc, "self_destruct", { ip: "", country: "", city: "" });
    await fs.commit([fs.del(`sd/${d.id}`)]);
    n++;
  }
  return n;
}
