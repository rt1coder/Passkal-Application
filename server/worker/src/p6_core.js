
/* ---------------- error & crash log ---------------- */

const LOG_LEVELS = new Set(["crash", "anr", "error", "caught", "net", "warn", "info"]);
const logSeen = new Map(); // device -> [count, hour]

/**
 * A batch of events from one phone (also when signed out). The whole batch goes to R2
 * (logs/<day>/<phone>/...). Each kind of problem gets one Firestore document in error_groups,
 * named by its fingerprint (kind + type + top of the stack): how often, on how many phones, which
 * app versions and phone models, first and last seen. The hourly load numbers count them too.
 */
async function logsIn(request, env, ip, device, pf = "android") {
  const platform = pf === "ios" ? "ios" : "android";
  const h = hour();
  const seenNow = logSeen.get(device);
  if (seenNow && seenNow[1] === h && seenNow[0] >= 60) throw new ApiError(429, "rate_limited");
  logSeen.set(device, seenNow && seenNow[1] === h ? [seenNow[0] + 1, h] : [1, h]);
  if (logSeen.size > 20000) logSeen.clear();

  const len = Number(request.headers.get("Content-Length") || 0);
  if (len > LOG_BODY_MAX) throw new ApiError(413, "too_big");
  const text = await request.text();
  if (text.length > LOG_BODY_MAX) throw new ApiError(413, "too_big");
  let b;
  try {
    b = JSON.parse(text);
  } catch {
    throw new ApiError(400, "bad_json");
  }
  const str = (v, n) => String(v == null ? "" : v).replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F]/g, "").slice(0, n);
  const app = { version: str(b.app && b.app.version, 20), code: Number(b.app && b.app.code) || 0 };
  const dev = {
    maker: str(b.device && b.device.maker, 40), model: str(b.device && b.device.model, 60),
    android: str(b.device && b.device.android, 20), sdk: Number(b.device && b.device.sdk) || 0,
    abi: str(b.device && b.device.abi, 20), lang: str(b.device && b.device.lang, 10),
    ram: Number(b.device && b.device.ram) || 0, ios: str(b.device && b.device.ios, 20),
  };
  const cleanExtra = (x) => {
    const out = {};
    if (!x || typeof x !== "object" || Array.isArray(x)) return out;
    for (const [k, v] of Object.entries(x).slice(0, 30)) if (/^[a-z_]{1,24}$/.test(k)) out[k] = str(v, 160);
    return out;
  };
  const events = (Array.isArray(b.events) ? b.events : []).slice(0, 100).map((e) => ({
    t: Number(e.t) || 0, level: LOG_LEVELS.has(e.level) ? e.level : "error", type: str(e.type, 120),
    msg: str(e.msg, 500), where: str(e.where, 160), screen: str(e.screen, 60), thread: str(e.thread, 60),
    count: Math.min(10000, Math.max(1, Number(e.count) || 1)),
    stack: (Array.isArray(e.stack) ? e.stack : []).slice(0, 60).map((x) => str(x, 200)),
    crumbs: (Array.isArray(e.crumbs) ? e.crumbs : []).slice(0, 30).map((x) => str(x, 120)),
    mem: Number(e.mem) || 0, session: str(e.session, 40), extra: cleanExtra(e.extra),
  }));
  if (events.length === 0) return json({ ok: true });
  for (const e of events) {
    count(`app_${e.level}`, e.count);
    if (e.level === "info" && e.type === "session_start") count("app_sessions");
  }

  // Who: signed in (optional), which phone, where from.
  let uid = "";
  try {
    uid = (await auth(request, env, device)).uid;
  } catch {}
  const cf = request.cf || {};
  const now = new Date();
  const dayStr = now.toISOString().slice(0, 10);
  const key = `logs/${dayStr}/${device.slice(0, 16)}/${now.getTime()}-${randomId(6)}.json`;
  await env.MEDIA.put(key, JSON.stringify({ at: now.toISOString(), ip, country: cf.country || "XX", uid, platform, app, device: dev, events }),
    { httpMetadata: { contentType: "application/json" } });

  // One fingerprint per kind of problem.
  const groups = new Map();
  for (const e of events) {
    if (e.level === "info") continue;
    const top = e.stack.slice(0, 4).join("|");
    const sig = (await sha256Hex(`${platform === "ios" ? "ios|" : ""}${e.level}|${e.type}|${top || e.where}`)).slice(0, 20);
    const g = groups.get(sig) || { e, n: 0 };
    g.n += e.count;
    groups.set(sig, g);
  }
  if (groups.size === 0) return json({ ok: true });
  const fs = await firestore(env);
  const writes = [];
  const model = `${dev.maker} ${dev.model}`.trim();
  for (const [sig, g] of [...groups].slice(0, 25)) {
    const e = g.e;
    const tr = [
      { fieldPath: "count", increment: { integerValue: String(g.n) } },
      { fieldPath: "devices", appendMissingElements: { values: [{ stringValue: device.slice(0, 16) }] } },
      { fieldPath: "first_ms", minimum: { integerValue: String(now.getTime()) } },
    ];
    if (app.version) tr.push({ fieldPath: "versions", appendMissingElements: { values: [{ stringValue: app.version }] } });
    if (model) tr.push({ fieldPath: "models", appendMissingElements: { values: [{ stringValue: model.slice(0, 60) }] } });
    writes.push({
      ...fs.merge(`error_groups/${sig}`, {
        level: e.level, platform, type: e.type, message: e.msg.slice(0, 300), where: e.where, top: e.stack.slice(0, 8),
        last_seen: now, last_app: app.version, last_android: platform === "ios" ? dev.ios || dev.android : dev.android, last_model: model,
        last_country: cf.country || "XX", last_log: key, last_screen: e.screen,
        severity: ["critical", "high", "medium", "low"].includes(e.extra.severity) ? e.extra.severity : (e.level === "crash" || e.level === "anr" ? "critical" : e.level === "error" ? "high" : "low"),
      }),
      updateTransforms: tr,
    });
  }
  await fs.commit(writes);
  return json({ ok: true });
}

/* ---------------- rules ---------------- */

const INVISIBLE = /[\u0000-\u001F\u007F-\u009F​-‏‪-‮⁠-⁯﻿￹-￻]/;

function cleanName(v, optional = false, max = NAME_MAX) {
  const s = String(v == null ? "" : v).replace(/\s+/g, " ").trim();
  if (!s) return optional ? "" : null;
  if (INVISIBLE.test(s) || /[<>]/.test(s)) return null;
  if ([...s].length > max) return null;
  return s;
}

/** Free text (description, message): new lines allowed, hidden characters not. null = refused. */
function cleanText(v, max) {
  const s = String(v == null ? "" : v).replace(/\r/g, "").trim();
  if (/[\u0000-\u0009\u000B-\u001F\u007F-\u009F​-‏‪-‮⁠-⁯﻿]/.test(s)) return null;
  if ([...s].length > max) return null;
  return s;
}

function usernameProblem(n) {
  if (n.length < USERNAME_MIN || n.length > USERNAME_MAX) return "length";
  if (!/^[A-Za-z][A-Za-z0-9_]*$/.test(n)) return "chars";
  if (n.endsWith("_") || n.includes("__")) return "chars";
  return null;
}

function isReserved(lower) {
  const n = lower.replace(/_/g, "");
  if (RESERVED.has(n)) return true;
  return ["passkal", "admin", "support", "official", "moderator", "security", "telegram"].some((w) => n.startsWith(w) || n.endsWith(w));
}

/* ---------------- protection ---------------- */

class ApiError extends Error {
  constructor(status, code, extra) {
    super(code);
    this.status = status;
    this.code = code;
    if (extra) this.extra = extra;
  }
}

function checkApp(request, env) {
  const sig = request.headers.get("X-App-Sig") || "";
  const allowed = String(env.OFFICIAL_SIGS || "").split(",").map((x) => x.trim()).filter(Boolean);
  if (allowed.length === 0) {
    console.log("setup: app signature seen =", sig); // copy this into OFFICIAL_SIGS
    return;
  }
  if (!allowed.includes(sig)) throw new ApiError(403, "unofficial_app");
}

// Same request id twice within 10 minutes (on this server copy) = refused.
const seen = new Map();
function replayGuard(request) {
  const id = request.headers.get("X-Request-Id") || "";
  if (!/^[0-9a-f-]{36}$/.test(id)) throw new ApiError(400, "bad_request");
  const now = Date.now();
  if (seen.size > 5000) for (const [k, t] of seen) if (now - t > 600000) seen.delete(k);
  if (seen.has(id)) throw new ApiError(409, "replay");
  seen.set(id, now);
}

async function limitCount(env, k, max, ttl) {
  // v36: counted in a Durable Object (exact under load, no KV daily write cap); KV only as a fallback.
  if (!(await limHit(env, k, max, ttl + 60))) throw new ApiError(429, "rate_limited");
}

async function body(request, max = MAX_BODY) {
  const len = Number(request.headers.get("Content-Length") || 0);
  if (len > max) throw new ApiError(413, "too_big");
  const text = await request.text();
  if (text.length > max) throw new ApiError(413, "too_big");
  try {
    const v = JSON.parse(text || "{}");
    if (!v || typeof v !== "object" || Array.isArray(v)) throw 0;
    return v;
  } catch {
    throw new ApiError(400, "bad_json");
  }
}

/* ---------------- tokens ---------------- */

async function newSession(env, uid, device, ip = "", pf = "android") {
  const sid = randomId(24);
  const secret = hex(randomBytes(32));
  const hash = await sha256Hex(secret);
  const now = new Date();
  return {
    sid,
    token: `${sid}.${secret}`,
    write: (fs) => fs.create(`sessions/${sid}`, {
      uid, refresh_hash: hash, device_hash: device, created_at: now, ip, pf,
      expires_at: new Date(now.getTime() + REFRESH_DAYS * 86400000), revoked: false,
    }),
  };
}

async function accessToken(env, uid, sid, device, locked = false, ttl = ACCESS_TTL, att = false, pf = "") {
  const now = Math.floor(Date.now() / 1000);
  const p = { sub: uid, sid, dev: device.slice(0, 16), iat: now, exp: now + Math.max(30, Math.min(ACCESS_TTL, Math.floor(ttl))) };
  if (locked) p.lk = 1;
  if (att) p.at = 1;
  if (pf === "ios") p.pf = "ios";
  return jwtSign(env.JWT_SECRET, p);
}

/** A valid app token for this phone, from an account that isn't banned (banned = signed out at once). */
async function auth(request, env, device, allowLocked = false) {
  const h = request.headers.get("Authorization") || "";
  const token = h.startsWith("Bearer ") ? h.slice(7) : "";
  const p = await jwtVerify(env.JWT_SECRET, token);
  if (!p || p.adm || p.exp < Math.floor(Date.now() / 1000) || p.dev !== device.slice(0, 16)) throw new ApiError(401, "token_expired");
  if ((p.pf === "ios") !== !!gatewayOf(request, env)) throw new ApiError(401, "token_expired");
  if (await isBanned(env, p.sub)) throw new ApiError(403, "banned");
  // 2F key: a locked session can only ask to be unlocked.
  if (p.lk && !allowLocked) throw new ApiError(423, "locked");
  return { uid: p.sub, sid: p.sid, lk: !!p.lk, at: !!p.at, pf: p.pf === "ios" ? "ios" : "android" };
}

async function jwtSign(secret, payload) {
  const head = b64url(JSON.stringify({ alg: "HS256", typ: "JWT" }));
  const data = `${head}.${b64url(JSON.stringify(payload))}`;
  return `${data}.${b64urlBytes(await hmac(secret, data))}`;
}

async function jwtVerify(secret, token) {
  const parts = String(token || "").split(".");
  if (parts.length !== 3) return null;
  const expect = b64urlBytes(await hmac(secret, `${parts[0]}.${parts[1]}`));
  if (!safeEqual(expect, parts[2])) return null;
  try {
    const head = JSON.parse(b64urlDecode(parts[0]));
    if (head.alg !== "HS256") return null;
    return JSON.parse(b64urlDecode(parts[1]));
  } catch {
    return null;
  }
}

/* ---------------- Firestore (REST, service account) ---------------- */

const googleTokens = {};

async function firestore(env, opt = {}) {
  const sa = JSON.parse(env.FIREBASE_SA);
  const base = `projects/${sa.project_id}/databases/(default)/documents`;
  const api = `https://firestore.googleapis.com/v1/${base}`;
  const token = await googleAccess(sa, env);
  const headers = { Authorization: `Bearer ${token}`, "Content-Type": "application/json" };
  const full = (path) => `${base}/${path}`;
  const quiet = !!opt.quiet;

  const client = {
    calls: 0,
    full,
    async send(url, init, kind) {
      client.calls++;
      const t = Date.now();
      if (!quiet) count(`fs_${kind}`);
      try {
        const r = await fetch(url, init);
        if (!quiet) {
          count("fs_ms", Date.now() - t);
          if (!r.ok && r.status !== 404 && r.status !== 409) count("fs_err");
        }
        return r;
      } catch (e) {
        if (!quiet) count("fs_err");
        throw new ApiError(502, "store");
      }
    },
    async get(path) {
      const r = await client.send(`${api}/${path}`, { headers }, "get");
      if (r.status === 404) return null;
      if (!r.ok) throw new ApiError(502, "store");
      if (!quiet) count("fs_reads");
      const d = await r.json();
      return { id: String(path).split("/").pop(), data: fromFields(d.fields || {}), updateTime: d.updateTime };
    },
    create(path, data) {
      return { update: { name: full(path), fields: toFields(data) }, currentDocument: { exists: false } };
    },
    set(path, data, pre) {
      return { update: { name: full(path), fields: toFields(data) }, ...(pre ? { currentDocument: pre } : {}) };
    },
    /** [inc]: counters to add to in the same write, e.g. { rev: 1 }. */
    merge(path, data, pre, inc) {
      return {
        update: { name: full(path), fields: toFields(data) },
        updateMask: { fieldPaths: Object.keys(data) },
        ...(inc ? { updateTransforms: Object.entries(inc).map(([fieldPath, n]) => ({ fieldPath, increment: { integerValue: String(n) } })) } : {}),
        ...(pre ? { currentDocument: pre } : {}),
      };
    },
    del(path, pre) {
      return { delete: full(path), ...(pre ? { currentDocument: pre } : {}) };
    },
    increment(path, field, n) {
      return { transform: { document: full(path), fieldTransforms: [{ fieldPath: field, increment: { integerValue: String(n) } }] } };
    },
    /** Several field changes on one document in one write (e.g. add to a list and count down). */
    transform(path, fieldTransforms, pre) {
      return { transform: { document: full(path), fieldTransforms }, ...(pre ? { currentDocument: pre } : {}) };
    },
    /** filter: one {field, op, value} or a list of them (all must match). opt: parent, orderBy, desc, after. */
    async query(collection, filter, limit, o = {}) {
      const q = { from: [{ collectionId: collection }], limit };
      const one = (f) => {
        const value = Array.isArray(f.value) ? { arrayValue: { values: f.value.map(toValue) } } : toValue(f.value);
        return { fieldFilter: { field: { fieldPath: f.field }, op: f.op, value } };
      };
      if (Array.isArray(filter) && filter.length) q.where = { compositeFilter: { op: "AND", filters: filter.map(one) } };
      else if (filter && !Array.isArray(filter)) q.where = one(filter);
      if (o.orderBy) q.orderBy = [{ field: { fieldPath: o.orderBy }, direction: o.desc ? "DESCENDING" : "ASCENDING" }];
      if (o.orderBy && o.after != null) {
        // Paging by document id: the cursor is the document's full name.
        const v = o.orderBy === "__name__" ? { referenceValue: full(`${o.parent ? `${o.parent}/` : ""}${collection}/${o.after}`) } : toValue(o.after);
        q.startAt = { values: [v], before: false };
      }
      const r = await client.send(`${o.parent ? `${api}/${o.parent}` : api}:runQuery`, {
        method: "POST", headers, body: JSON.stringify({ structuredQuery: q }),
      }, "query");
      if (!r.ok) {
        console.error("firestore query", r.status);
        throw new ApiError(502, "store");
      }
      const rows = (await r.json()).filter((x) => x.document);
      if (!quiet) count("fs_reads", Math.max(1, rows.length));
      return rows.map((x) => ({
        id: x.document.name.split("/").pop(), data: fromFields(x.document.fields || {}), updateTime: x.document.updateTime,
      }));
    },
    /** How many documents match (Firestore counts them; costs about one read per 1000). */
    async count(collection, filter) {
      const q = { from: [{ collectionId: collection }] };
      if (filter) q.where = { fieldFilter: { field: { fieldPath: filter.field }, op: filter.op, value: toValue(filter.value) } };
      const r = await client.send(`${api}:runAggregationQuery`, {
        method: "POST", headers,
        body: JSON.stringify({ structuredAggregationQuery: { structuredQuery: q, aggregations: [{ alias: "n", count: {} }] } }),
      }, "count");
      if (!r.ok) throw new ApiError(502, "store");
      const rows = await r.json();
      const f = rows.find((x) => x.result) || {};
      return Number((((f.result || {}).aggregateFields || {}).n || {}).integerValue || 0);
    },
    async batchGet(paths) {
      if (paths.length === 0) return [];
      const r = await client.send(`${api}:batchGet`, { method: "POST", headers, body: JSON.stringify({ documents: paths.map(full) }) }, "batch");
      if (!r.ok) throw new ApiError(502, "store");
      const rows = await r.json();
      if (!quiet) count("fs_reads", paths.length);
      const byName = new Map();
      for (const x of rows) if (x.found) byName.set(x.found.name, { id: x.found.name.split("/").pop(), data: fromFields(x.found.fields || {}), updateTime: x.found.updateTime });
      return paths.map((p) => byName.get(full(p)) || null);
    },
    async commit(writes, quietCommit = false) {
      if (writes.length === 0) return;
      const r = await client.send(`https://firestore.googleapis.com/v1/${base.replace("/documents", "")}/documents:commit`, {
        method: "POST", headers, body: JSON.stringify({ writes }),
      }, quietCommit ? "metrics" : "commit");
      if (!quiet && !quietCommit) count("fs_writes", writes.length);
      if (r.ok) return;
      const t = await r.text();
      if (r.status === 409 || r.status === 400 && /FAILED_PRECONDITION|ALREADY_EXISTS/.test(t) || /ABORTED/.test(t)) {
        throw new ApiError(409, "busy");
      }
      console.error("firestore commit", r.status);
      throw new ApiError(502, "store");
    },
  };
  return client;
}

/** Google OAuth token for the service account: Firestore by default, FCM with its own scope. */
async function googleAccess(sa, env, scope = "https://www.googleapis.com/auth/datastore") {
  const now = Math.floor(Date.now() / 1000);
  const kvKey = scope.endsWith("/datastore") ? "google_token" : "google_token_fcm";
  const cached = googleTokens[kvKey];
  if (cached && cached.exp - 60 > now) return cached.value;
  if (env && env.LIMITS) {
    try {
      const kept = JSON.parse((await env.LIMITS.get(kvKey)) || "null");
      if (kept && kept.exp - 120 > now) {
        googleTokens[kvKey] = kept;
        return kept.value;
      }
    } catch {}
  }
  const head = b64url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = b64url(JSON.stringify({
    iss: sa.client_email, scope,
    aud: "https://oauth2.googleapis.com/token", iat: now, exp: now + 3600,
  }));
  const pem = sa.private_key.replace(/-----[^-]+-----/g, "").replace(/\s+/g, "");
  const der = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
  const k = await crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", k, new TextEncoder().encode(`${head}.${claims}`));
  count("google_token");
  const r = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: `grant_type=${encodeURIComponent("urn:ietf:params:oauth:grant-type:jwt-bearer")}&assertion=${head}.${claims}.${b64urlBytes(sig)}`,
  });
  if (!r.ok) {
    console.error("google token", r.status);
    count("google_token_err");
    throw new ApiError(502, "store");
  }
  const d = await r.json();
  const tok = { value: d.access_token, exp: now + (d.expires_in || 3600) };
  googleTokens[kvKey] = tok;
  if (env && env.LIMITS) await env.LIMITS.put(kvKey, JSON.stringify(tok), { expirationTtl: 3300 });
  return tok.value;
}

function toValue(v) {
  if (v === null || v === undefined) return { nullValue: null };
  if (v instanceof Date) return { timestampValue: v.toISOString() };
  if (typeof v === "boolean") return { booleanValue: v };
  if (typeof v === "number") return Number.isInteger(v) ? { integerValue: String(v) } : { doubleValue: v };
  if (Array.isArray(v)) return { arrayValue: { values: v.map(toValue) } };
  if (typeof v === "object") return { mapValue: { fields: toFields(v) } };
  return { stringValue: String(v) };
}

function toFields(o) {
  const f = {};
  for (const [k, v] of Object.entries(o)) f[k] = toValue(v);
  return f;
}

function fromValue(v) {
  if ("stringValue" in v) return v.stringValue;
  if ("integerValue" in v) return Number(v.integerValue);
  if ("doubleValue" in v) return v.doubleValue;
  if ("booleanValue" in v) return v.booleanValue;
  if ("timestampValue" in v) return v.timestampValue;
  if ("nullValue" in v) return null;
  if ("arrayValue" in v) return (v.arrayValue.values || []).map(fromValue);
  if ("mapValue" in v) return fromFields(v.mapValue.fields || {});
  return null;
}

function fromFields(f) {
  const o = {};
  for (const [k, v] of Object.entries(f)) o[k] = fromValue(v);
  return o;
}

/* ---------------- small helpers ---------------- */

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

const day = () => Math.floor(Date.now() / 86400000);
const hour = () => Math.floor(Date.now() / 3600000);

function randomBytes(n) {
  const b = new Uint8Array(n);
  crypto.getRandomValues(b);
  return b;
}

function randomId(n) {
  const abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
  let out = "";
  while (out.length < n) {
    for (const x of randomBytes(n)) if (x < 248 && out.length < n) out += abc[x % 62];
  }
  return out;
}

const hex = (b) => [...new Uint8Array(b)].map((x) => x.toString(16).padStart(2, "0")).join("");

async function hmac(secret, data) {
  const k = await crypto.subtle.importKey("raw", new TextEncoder().encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return crypto.subtle.sign("HMAC", k, new TextEncoder().encode(data));
}

const hmacHex = async (secret, data) => hex(await hmac(secret, data));
const sha256Hex = async (s) => hex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s)));

function safeEqual(a, b) {
  a = String(a);
  b = String(b);
  if (a.length !== b.length) return false;
  let d = 0;
  for (let i = 0; i < a.length; i++) d |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return d === 0;
}

function b64urlBytes(buf) {
  let s = "";
  for (const x of new Uint8Array(buf)) s += String.fromCharCode(x);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

const b64url = (str) => b64urlBytes(new TextEncoder().encode(str));

function b64urlDecode(s) {
  s = s.replace(/-/g, "+").replace(/_/g, "/");
  while (s.length % 4) s += "=";
  const bin = atob(s);
  return new TextDecoder().decode(Uint8Array.from(bin, (c) => c.charCodeAt(0)));
}
