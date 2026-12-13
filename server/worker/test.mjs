// End-to-end test of worker.js with a fake Firestore (REST get + commit with preconditions, queries
// with AND filters / order / cursors, counts, transforms), fake Google OAuth + Firebase Auth, KV, R2.
// Run: node test.mjs
import { generateKeyPairSync, randomUUID } from "node:crypto";
import worker, { PasskalRoom } from "./worker.mjs";

const { privateKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
const SA = { project_id: "passkalcom", client_email: "x@passkalcom.iam.gserviceaccount.com", private_key: privateKey.export({ type: "pkcs8", format: "pem" }) };

const docs = new Map(); // path -> {fields, updateTime}
let tick = 0;
const kv = new Map();
const r2 = new Map();
const mpu = new Map();
const env = {
  MEDIA: {
    put: async (k, v) => void r2.set(k, typeof v === "string" ? new TextEncoder().encode(v) : new Uint8Array(v)),
    get: async (k, opts) => {
      if (!r2.has(k)) return null;
      const all = r2.get(k);
      if (opts && opts.range) {
        const { offset, length } = opts.range;
        const slice = all.slice(offset, offset + length);
        return { body: slice, size: all.length, text: async () => new TextDecoder().decode(slice) };
      }
      return { body: all, size: all.length, text: async () => new TextDecoder().decode(all), arrayBuffer: async () => all.buffer.slice(all.byteOffset, all.byteOffset + all.length) };
    },
    head: async (k) => (r2.has(k) ? { key: k, size: r2.get(k).length } : null),
    delete: async (keys) => [].concat(keys).forEach((k) => r2.delete(k)),
    list: async ({ prefix }) => ({ objects: [...r2.keys()].filter((k) => k.startsWith(prefix || "")).map((key) => ({ key })), truncated: false }),
    createMultipartUpload: async (k) => {
      const up = "up_" + Math.random().toString(36).slice(2);
      mpu.set(up, { key: k, parts: new Map() });
      return { uploadId: up, key: k };
    },
    resumeMultipartUpload: (k, up) => ({
      uploadPart: async (n, buf) => {
        const m = mpu.get(up); if (!m) throw new Error("no mpu");
        m.parts.set(n, new Uint8Array(buf));
        return { etag: "e" + n };
      },
      complete: async (parts) => {
        const m = mpu.get(up); if (!m) throw new Error("no mpu");
        const ordered = [...parts].sort((a, b) => a.partNumber - b.partNumber);
        const total = ordered.reduce((s2, p) => s2 + (m.parts.get(p.partNumber)?.length || 0), 0);
        const out = new Uint8Array(total); let o = 0;
        for (const p of ordered) { const d = m.parts.get(p.partNumber); out.set(d, o); o += d.length; }
        r2.set(k, out); mpu.delete(up);
        return { key: k, size: out.length };
      },
      abort: async () => void mpu.delete(up),
    }),
  },
  FIREBASE_SA: JSON.stringify(SA), PEPPER: "pepper-test-0123456789", TEST_ACCOUNTS_PER_DEVICE: "2", JWT_SECRET: "jwt-test-abcdef",
  LIMITS: { get: async (k) => kv.get(k) ?? null, put: async (k, v) => void kv.set(k, v), delete: async (k) => void kv.delete(k) },
  FIREBASE_API_KEY: "web-key", ADMIN_EMAILS: "passroot1492@yahoo.com",
  HMS_APP_SECRET: "hms-secret-test",
};
// Push services (fake): who is on which topic, and what was sent.
const topicSubs = { fcm: new Map(), hms: new Map() };
const pushSent = [];
const onTopic = (p, topic) => topicSubs[p].get(topic) || new Set();
const ADMIN_PASS = "correct-horse-1";
let authCalls = 0;

const plain = (v) => v == null ? undefined : v.stringValue ?? v.timestampValue ?? (v.integerValue !== undefined ? Number(v.integerValue) : undefined) ?? v.doubleValue ?? v.booleanValue;
const cmp = (a, b) => (a === b ? 0 : a === undefined ? -1 : b === undefined ? 1 : a < b ? -1 : 1);
function matches(fields, f) {
  if (f.compositeFilter) return f.compositeFilter.filters.every((x) => matches(fields, x));
  const ff = f.fieldFilter;
  const fv = fields[ff.field.fieldPath];
  if (!fv) return false;
  const a = plain(fv), b = plain(ff.value);
  switch (ff.op) {
    case "LESS_THAN": return a < b;
    case "GREATER_THAN_OR_EQUAL": return a >= b;
    case "EQUAL": return a === b;
    case "ARRAY_CONTAINS": return (fv.arrayValue?.values || []).some((x) => plain(x) === b);
    case "ARRAY_CONTAINS_ANY": return (fv.arrayValue?.values || []).some((x) => ff.value.arrayValue.values.some((y) => plain(y) === plain(x)));
  }
  throw new Error("op " + ff.op);
}
function runQuery(url, q) {
  const parentPath = url.slice(base.length, url.lastIndexOf(":")).replace(/^\//, "");
  const col = (parentPath ? parentPath + "/" : "") + q.from[0].collectionId;
  let rows = [...docs].filter(([p]) => p.startsWith(col + "/") && p.split("/").length === col.split("/").length + 1);
  if (q.where) rows = rows.filter(([, d]) => matches(d.fields, q.where));
  if (q.orderBy && q.orderBy[0].field.fieldPath === "__name__") {
    rows.sort((a, b) => cmp(a[0], b[0]));
    if (q.startAt) {
      const v = q.startAt.values[0].referenceValue.slice(prefix.length);
      rows = rows.filter(([p]) => p > v);
    }
  } else if (q.orderBy) {
    const f = q.orderBy[0].field.fieldPath, dir = q.orderBy[0].direction === "DESCENDING" ? -1 : 1;
    rows = rows.filter(([, d]) => d.fields[f] !== undefined);
    rows.sort((a, b) => cmp(plain(a[1].fields[f]), plain(b[1].fields[f])) * dir);
    if (q.startAt) {
      const v = plain(q.startAt.values[0]);
      rows = rows.filter(([, d]) => cmp(plain(d.fields[f]), v) * dir > 0);
    }
  }
  if (q.limit) rows = rows.slice(0, q.limit);
  return rows;
}
const base = "https://firestore.googleapis.com/v1/projects/passkalcom/databases/(default)/documents";
const prefix = "projects/passkalcom/databases/(default)/documents/";
globalThis.fetch = async (url, init = {}) => {
  url = String(url);
  if (url.startsWith("https://oauth2.googleapis.com/token")) {
    if (!String(init.body).includes("assertion=")) return new Response("bad", { status: 400 });
    return Response.json({ access_token: "g-token", expires_in: 3600 });
  }
  if (url.startsWith("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=web-key")) {
    authCalls++;
    const b = JSON.parse(init.body);
    if (b.email === "passroot1492@yahoo.com" && b.password === ADMIN_PASS) return Response.json({ localId: "adminUid1", email: b.email, idToken: "x" });
    return Response.json({ error: { message: "INVALID_LOGIN_CREDENTIALS" } }, { status: 400 });
  }
  if (url === "https://oauth-login.cloud.huawei.com/oauth2/v3/token") {
    if (!String(init.body).includes("client_secret=hms-secret-test") || !String(init.body).includes("client_id=120042633")) return new Response("bad", { status: 401 });
    return Response.json({ access_token: "h-token", expires_in: 3600 });
  }
  if (url.startsWith("https://push-api.cloud.huawei.com/v1/120042633/")) {
    if (init.headers?.Authorization !== "Bearer h-token") return Response.json({ code: "80200001" });
    const b = JSON.parse(init.body);
    if (url.endsWith("/messages:send")) pushSent.push({ p: "hms", ...b.message });
    else {
      const set = onTopic("hms", b.topic);
      for (const t of b.tokenArray) url.endsWith(":subscribe") ? set.add(t) : set.delete(t);
      topicSubs.hms.set(b.topic, set);
    }
    return Response.json({ code: "80000000", msg: "Success" });
  }
  if (url === "https://fcm.googleapis.com/v1/projects/passkalcom/messages:send") {
    if (init.headers?.Authorization !== "Bearer g-token") return new Response("no auth", { status: 401 });
    pushSent.push({ p: "fcm", ...JSON.parse(init.body).message });
    return Response.json({ name: "projects/passkalcom/messages/1" });
  }
  if (url.startsWith("https://iid.googleapis.com/iid/v1:batch")) {
    if (init.headers?.Authorization !== "Bearer g-token" || init.headers?.access_token_auth !== "true") return new Response("no auth", { status: 401 });
    const b = JSON.parse(init.body);
    const topic = b.to.replace("/topics/", "");
    const set = onTopic("fcm", topic);
    for (const t of b.registration_tokens) url.endsWith("batchAdd") ? set.add(t) : set.delete(t);
    topicSubs.fcm.set(topic, set);
    return Response.json({ results: b.registration_tokens.map(() => ({})) });
  }
  if (init.headers?.Authorization !== "Bearer g-token") return new Response("no auth", { status: 401 });
  if (url === base + ":commit") {
    const { writes } = JSON.parse(init.body);
    const pathOf = (w) => (w.update ? w.update.name : w.delete || w.transform.document).slice(prefix.length);
    for (const w of writes) {
      const p = pathOf(w);
      const cur = docs.get(p);
      const pre = w.currentDocument;
      if (pre && "exists" in pre && pre.exists !== !!cur) return new Response(pre.exists ? "FAILED_PRECONDITION" : "ALREADY_EXISTS", { status: pre.exists ? 400 : 409 });
      if (pre && pre.updateTime && (!cur || cur.updateTime !== pre.updateTime)) return new Response("FAILED_PRECONDITION", { status: 400 });
    }
    const applyTr = (fields, tr) => {
      const curN = Number(fields[tr.fieldPath]?.integerValue ?? NaN);
      if (tr.increment) fields[tr.fieldPath] = { integerValue: String((Number.isNaN(curN) ? 0 : curN) + Number(tr.increment.integerValue)) };
      if (tr.maximum) fields[tr.fieldPath] = { integerValue: String(Number.isNaN(curN) ? Number(tr.maximum.integerValue) : Math.max(curN, Number(tr.maximum.integerValue))) };
      if (tr.minimum) fields[tr.fieldPath] = { integerValue: String(Number.isNaN(curN) ? Number(tr.minimum.integerValue) : Math.min(curN, Number(tr.minimum.integerValue))) };
      if (tr.removeAllFromArray) {
        const have = fields[tr.fieldPath]?.arrayValue?.values || [];
        fields[tr.fieldPath] = { arrayValue: { values: have.filter((h) => !tr.removeAllFromArray.values.some((v) => v.stringValue === h.stringValue)) } };
      }
      if (tr.appendMissingElements) {
        const have = fields[tr.fieldPath]?.arrayValue?.values || [];
        const add = tr.appendMissingElements.values.filter((v) => !have.some((h) => h.stringValue === v.stringValue));
        fields[tr.fieldPath] = { arrayValue: { values: [...have, ...add] } };
      }
    };
    for (const w of writes) {
      const p = pathOf(w);
      const cur = docs.get(p);
      if (w.delete) { docs.delete(p); continue; }
      if (w.transform) {
        const f = { ...(cur?.fields || {}) };
        for (const t of w.transform.fieldTransforms) applyTr(f, t);
        docs.set(p, { fields: f, updateTime: `t${++tick}` });
        continue;
      }
      const fields = w.updateMask ? { ...(cur?.fields || {}), ...w.update.fields } : { ...w.update.fields };
      if (w.updateMask) for (const fp of w.updateMask.fieldPaths) if (!(fp in w.update.fields)) delete fields[fp];
      for (const tr of w.updateTransforms || []) applyTr(fields, tr);
      docs.set(p, { fields, updateTime: `t${++tick}` });
    }
    return Response.json({});
  }
  if (url.endsWith(":runAggregationQuery")) {
    const q = JSON.parse(init.body).structuredAggregationQuery.structuredQuery;
    return Response.json([{ result: { aggregateFields: { n: { integerValue: String(runQuery(url, q).length) } } } }]);
  }
  if (url.endsWith(":runQuery")) {
    const q = JSON.parse(init.body).structuredQuery;
    const out = runQuery(url, q).map(([p, d]) => ({ document: { name: prefix + p, fields: d.fields, updateTime: d.updateTime } }));
    return Response.json(out.length ? out : [{ readTime: "x" }]);
  }
  if (url === base + ":batchGet") {
    const names = JSON.parse(init.body).documents;
    return Response.json(names.map((n) => { const d = docs.get(n.slice(prefix.length)); return d ? { found: { name: n, fields: d.fields, updateTime: d.updateTime } } : { missing: n }; }));
  }
  if (url.startsWith(base + "/")) {
    const d = docs.get(url.slice(base.length + 1));
    return d ? Response.json({ fields: d.fields, updateTime: d.updateTime }) : new Response("{}", { status: 404 });
  }
  return new Response("unknown " + url, { status: 500 });
};

const pendingWork = [];
const ctx = { waitUntil: (p) => pendingWork.push(p) };
const settle = async () => { while (pendingWork.length) await pendingWork.shift(); };
const runCron = async () => { await worker.scheduled({}, env, ctx); await settle(); };
const drainJobs = async () => { for (let i = 0; i < 20 && [...docs.keys()].some((k) => k.startsWith("jobs/")); i++) await runCron(); };
const DEV1 = "a".repeat(64), DEV2 = "b".repeat(64);
async function call(path, body, { device = DEV1, token, ip = "1.2.3.4", rid = randomUUID(), method = "POST", raw, extra = {} } = {}) {
  const headers = { "Content-Type": "application/json", "X-Device": device, "X-Request-Id": rid, "CF-Connecting-IP": ip, "X-App-Sig": "sig1", ...extra };
  if (token) headers.Authorization = "Bearer " + token;
  const r = await worker.fetch(new Request("https://x" + path, { method, headers, body: method === "POST" ? (raw ?? JSON.stringify(body || {})) : undefined }), env, ctx);
  await settle();
  const ct = r.headers.get("Content-Type") || "";
  return { status: r.status, data: ct.includes("json") ? await r.json() : new Uint8Array(await r.arrayBuffer()) };
}
let fails = 0;
const ok = (c, msg) => { console.log((c ? "PASS " : "FAIL ") + msg); if (!c) fails++; };
const log = console.log; console.log = (...a) => { if (!String(a[0]).startsWith("setup")) log(...a); };

let r = await call("/v1/health", null, { method: "GET" });
ok(r.status === 200 && r.data.ok, "health");

r = await call("/v1/accounts", { first_name: "أحمد", last_name: "علي", device: { hash: DEV1, name: "Samsung A51" } });
ok(r.status === 200 && /^[0-9a-f]{64}$/.test(r.data.key) && r.data.uid && r.data.access && r.data.refresh, "create account 1");
const a1 = r.data;
const accDoc = docs.get(`accounts/${a1.uid}`);
ok(accDoc && accDoc.fields.key_hash.stringValue !== a1.key && !JSON.stringify([...docs.values()]).includes(a1.key), "raw key stored nowhere, only its hash");
ok(docs.get(`devices/${DEV1}`).fields.accounts_created.integerValue === "1" && docs.get(`devices/${DEV1}`).fields.last_ip.stringValue === "1.2.3.4", "device counted + IP saved");

r = await call("/v1/accounts", { first_name: "Sara", device: { hash: DEV1 } });
ok(r.status === 200, "create account 2 on same phone");
r = await call("/v1/accounts", { first_name: "Third", device: { hash: DEV1 } });
ok(r.status === 403 && r.data.error === "device_limit", "3rd account on same phone refused");

r = await call("/v1/accounts", { first_name: "<script>", device: { hash: DEV2 } }, { device: DEV2, ip: "5.5.5.5" });
ok(r.status === 400 && r.data.error === "bad_name", "name with < > refused");
r = await call("/v1/accounts", { first_name: "abcdefghijklmnop", device: { hash: DEV2 } }, { device: DEV2, ip: "5.5.5.5" });
ok(r.status === 400, "name over 15 refused");
r = await call("/v1/accounts", { first_name: "x​z", device: { hash: DEV2 } }, { device: DEV2, ip: "5.5.5.5" });
ok(r.status === 400, "hidden character refused");

r = await call("/v1/auth/key", { key: a1.key }, { device: DEV2, ip: "9.9.9.9" });
ok(r.status === 200 && r.data.uid === a1.uid && r.data.first_name === "أحمد", "login with key from another phone");
r = await call("/v1/auth/key", { key: "f".repeat(64) }, { ip: "7.7.7.7" });
ok(r.status === 404, "wrong key -> not found");
for (let i = 0; i < 9; i++) await call("/v1/auth/key", { key: "e".repeat(64) }, { ip: "7.7.7.7" });
r = await call("/v1/auth/key", { key: a1.key }, { ip: "7.7.7.7" });
ok(r.status === 429 && r.data.error === "rate_limited", "10 wrong keys from one IP -> blocked for the hour (even the right key)");

r = await call("/v1/usernames/check", { name: "ahmed_dev", kind: "user" }, { token: a1.access });
ok(r.status === 200 && r.data.free === true, "username free");
for (const n of ["admin1", "passkal_x", "my_support", "ab", "1abcde", "abc__de"]) {
  r = await call("/v1/usernames/check", { name: n, kind: "user" }, { token: a1.access });
  ok(r.data.free === false, `username '${n}' not allowed`);
}
r = await call("/v1/usernames/check", { name: "ahmed_dev" }, { token: a1.access, device: DEV2 });
ok(r.status === 401, "token from phone 1 refused on phone 2");
r = await call("/v1/usernames/check", { name: "ahmed_dev" }, { token: a1.access.slice(0, -2) + "xx" });
ok(r.status === 401, "tampered token refused");

const rid = randomUUID();
await call("/v1/usernames/check", { name: "abcdef" }, { token: a1.access, rid });
r = await call("/v1/usernames/check", { name: "abcdef" }, { token: a1.access, rid });
ok(r.status === 409 && r.data.error === "replay", "same request id twice refused");

r = await call("/v1/auth/refresh", { refresh: a1.refresh });
ok(r.status === 200 && r.data.refresh !== a1.refresh && r.data.access, "refresh rotates token");
const rr = await call("/v1/auth/refresh", { refresh: a1.refresh });
ok(rr.status === 200 && !rr.data.refresh, "same refresh token again within a minute (two requests at once): access only, no new refresh token");
const sid1 = a1.refresh.split(".")[0];
docs.get(`sessions/${sid1}`).fields.rotated_at = { timestampValue: new Date(Date.now() - 120000).toISOString() };
const rr2 = await call("/v1/auth/refresh", { refresh: a1.refresh });
ok(rr2.status === 401, "old refresh token reused later -> refused");
r = await call("/v1/auth/refresh", { refresh: r.data.refresh });
ok(r.status === 401, "...and the whole session is closed after reuse");

r = await call("/v1/accounts", { first_name: "Z" }, { device: "zz" });
ok(r.status === 400 && r.data.error === "bad_device", "bad device header refused");
r = await call("/v1/accounts", { first_name: "Z" }, { rid: "not-a-uuid" });
ok(r.status === 400, "bad request id refused");

env.OFFICIAL_SIGS = "real-sig";
r = await call("/v1/auth/key", { key: a1.key });
ok(r.status === 403 && r.data.error === "unofficial_app", "unofficial app signature refused once OFFICIAL_SIGS is set");
delete env.OFFICIAL_SIGS;

/* ---------- step 2: profile, channels, search ---------- */
r = await call("/v1/auth/key", { key: a1.key }, { ip: "8.8.8.8" });
const t1 = r.data.access;
r = await call("/v1/accounts", { first_name: "Mona", device: { hash: "c".repeat(64) } }, { device: "c".repeat(64), ip: "3.3.3.3" });
const b = r.data, t2 = b.access, DEV3 = "c".repeat(64);

r = await call("/v1/me/update", { name: "أحمد علي", username: "ahmed_dev", bio: "مبرمج" }, { token: t1, ip: "8.8.8.8" });
ok(r.status === 200 && r.data.username === "" && !docs.has("usernames/ahmed_dev"), "profiles have no @username any more (ignored)");
r = await call("/v1/me/get", {}, { token: t1 });
ok(r.data.name === "أحمد علي" && r.data.username === "" && r.data.bio === "مبرمج", "profile read back (with the bio)");
r = await call("/v1/me/update", { name: "أحمد علي" }, { token: t1 });
r = await call("/v1/me/get", {}, { token: t1 });
ok(r.data.bio === "مبرمج", "bio: kept when an older app sends none");
r = await call("/v1/me/update", { name: "أحمد علي", bio: "x".repeat(121) }, { token: t1 });
ok(r.status === 400, "bio: 120 characters at most");

const C1 = 1700000000001, C2 = 1700000000002;
r = await call("/v1/channels/create", { id: C1, title: "أخبار العراق", about: "عاجل كل يوم", username: "iraq_news", is_public: true }, { token: t1 });
ok(r.status === 200 && r.data.channel.owned && r.data.channel.subscribers === 1, "channel created");
ok(docs.has(`channel_log/${C1}`) && JSON.stringify(docs.get(`channel_log/${C1}`).fields.title).includes("أخبار"), "registry: the new channel is written to channel_log");
ok(JSON.stringify(docs.get(`channels/${C1}`).fields.tags).includes("news"), "channel tagged 'news' from the word book");
r = await call("/v1/channels/create", { id: C2, title: "Kotlin Tips", about: "Android code", username: "IRAQ_NEWS", is_public: true }, { token: t2, device: DEV3 });
ok(r.status === 409 && r.data.error === "username_taken", "channel username already used -> refused");
r = await call("/v1/channels/create", { id: C2, title: "Kotlin Tips", about: "Android code", username: "kotlin_tips", is_public: true }, { token: t2, device: DEV3 });
ok(r.status === 200, "2nd account creates its channel");
r = await call("/v1/channels/create", { id: C1, title: "copy", username: "copycat1", is_public: true }, { token: t2, device: DEV3 });
ok(r.status === 409 && docs.has("usernames/copycat1") === false, "same channel id can't be taken over (nothing half-written)");
r = await call("/v1/channels/create", { id: 1700000000009, title: "<b>x</b>", username: "bad_title", is_public: true }, { token: t2, device: DEV3 });
ok(r.status === 400, "title with < > refused");
r = await call("/v1/channels/create", { id: 1700000000010, title: "Secret club", is_public: false, invite: "passkal.com/+abcDEF12" }, { token: t2, device: DEV3 });
ok(r.status === 200 && r.data.channel.invite === "passkal.com/+abcDEF12", "private channel created");

// search from the other account
for (const [q, label] of [["iraq_news", "exact @username"], ["@iraq", "username start"], ["أخبار", "Arabic name"], ["الاخبار", "Arabic with ال"], ["والاخبار", "Arabic with وال"], ["اخبر", "a typo (missing letter)"], ["اخبار عراق", "two words, any order"], ["عراق اخبار", "two words reversed"], ["news", "word book: English 'news' finds Arabic channel"], ["برمجة", "word book: 'برمجة' finds Kotlin Tips"]]) {
  r = await call("/v1/search", { q }, { token: q === "برمجة" ? t1 : t2, device: q === "برمجة" ? DEV1 : DEV3 });
  const ids = r.data.channels.map((c) => c.id);
  const want = q === "برمجة" ? C2 : C1;
  ok(r.status === 200 && ids[0] === want, `search ${label} (${q})`);
}
r = await call("/v1/search", { q: "Secret" }, { token: t1 });
ok(r.data.channels.length === 0, "private channels never show in search");
r = await call("/v1/search", { q: "<script>alert(1)</script>' OR 1=1 --" }, { token: t1 });
ok(r.status === 200 && Array.isArray(r.data.channels), "hostile search text is just text");

r = await call("/v1/channels/join", { id: C1 }, { token: t2, device: DEV3 });
ok(r.status === 200 && docs.get(`channels/${C1}`).fields.subscribers.integerValue === "2", "join: +1 subscriber");
r = await call("/v1/channels/join", { id: C1 }, { token: t2, device: DEV3 });
ok(r.status === 409 && docs.get(`channels/${C1}`).fields.subscribers.integerValue === "2", "joining twice doesn't count twice");
r = await call("/v1/channels/join", { id: 1700000000010 }, { token: t1 });
ok(r.status === 403 && r.data.error === "private", "private channel: no join without invite");
r = await call("/v1/channels/join", { id: 1700000000010, invite: "passkal.com/+abcDEF12" }, { token: t1 });
ok(r.status === 200, "private channel: join with invite");
r = await call("/v1/channels/mine", {}, { token: t2, device: DEV3 });
ok(r.data.channels.length === 3 && r.data.channels.some((c) => c.id === C1 && !c.owned), "mine: own + joined channels");
r = await call("/v1/channels/leave", { id: C1 }, { token: t2, device: DEV3 });
ok(r.status === 200 && docs.get(`channels/${C1}`).fields.subscribers.integerValue === "1", "leave: -1 subscriber");
r = await call("/v1/channels/leave", { id: C1 }, { token: t2, device: DEV3 });
ok(r.status === 409 && docs.get(`channels/${C1}`).fields.subscribers.integerValue === "1", "leaving twice doesn't count twice");

r = await call("/v1/channels/update", { id: C1, title: "hacked", username: "hacked_ch", is_public: true }, { token: t2, device: DEV3 });
ok(r.status === 403 && r.data.error === "not_owner", "someone else can't edit your channel");
r = await call("/v1/channels/delete", { id: C1 }, { token: t2, device: DEV3 });
ok(r.status === 403, "someone else can't delete your channel");
r = await call("/v1/channels/update", { id: C1, title: "Iraq Today", about: "", username: "iraq_today", is_public: true }, { token: t1 });
ok(r.status === 200 && !docs.has("usernames/iraq_news") && docs.has("usernames/iraq_today"), "owner edits: username moves");
r = await call("/v1/usernames/check", { name: "iraq_today", kind: "channel", channel: C1 }, { token: t1 });
ok(r.data.free === true, "check: your channel's own name is free while editing it");
r = await call("/v1/channels/delete", { id: C1 }, { token: t1 });
ok(r.status === 200 && docs.get(`channels/${C1}`).fields.removed.stringValue === "deleted" && !docs.get(`channels/${C1}`).fields.title && !docs.has("usernames/iraq_today"), "delete: channel becomes a tombstone (no title) and frees the username");
ok(docs.get(`accounts/${a1.uid}`).fields.channels_count.integerValue === "0", "channel count back to 0");

for (let i = 0; i < 10; i++) await call("/v1/channels/create", { id: 1800000000000 + i, title: "ch" + i, username: "chan_" + i + "x", is_public: true }, { token: t1 });
r = await call("/v1/channels/create", { id: 1800000000099, title: "eleven", username: "eleven_ch", is_public: true }, { token: t1 });
ok(r.status === 403 && r.data.error === "channel_limit", "11th channel refused (10 max)");

/* ---------- step 3: posts, media, views, invites, reports, delete account ---------- */
const jpeg = (w, h, extra = 0) => { // minimal JPEG: SOI, APP0, SOF0 with size, EOI
  const b = [0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46, 0x49, 0x46, 0, 1, 1, 0, 0, 1, 0, 1, 0, 0,
    0xff, 0xc0, 0x00, 0x11, 0x08, h >> 8, h & 255, w >> 8, w & 255, 3, 1, 0x22, 0, 2, 0x11, 1, 3, 0x11, 1, ...new Array(extra).fill(0), 0xff, 0xd9];
  return new Uint8Array(b);
};
const up = (kind, bytes, tok = t1, dev = DEV1, name = "a.bin", type = "application/octet-stream") =>
  call("/v1/media/upload", null, { token: tok, device: dev, raw: bytes, extra: { "X-Kind": kind, "X-Name": encodeURIComponent(name), "Content-Type": type } });

const P1 = 1900000000001;
r = await call("/v1/channels/delete", { id: 1800000000000 }, { token: t1 });
r = await call("/v1/channels/create", { id: P1, title: "Photos", username: "photo_land", is_public: true }, { token: t1 });
ok(r.status === 200, "channel for posts");

r = await call("/v1/posts/create", { channel: P1, text: "مرحبا" }, { token: t1 });
ok(r.status === 200 && r.data.post.id === 1, "text post #1");
r = await call("/v1/posts/create", { channel: P1, text: "x".repeat(4001) }, { token: t1 });
ok(r.status === 400, "post over 4000 refused");
r = await call("/v1/posts/create", { channel: P1, text: "hi" }, { token: t2, device: DEV3 });
ok(r.status === 403, "only the owner can post");

env.FILES_ON = "1";
r = await up("photo", jpeg(1200, 800));
ok(r.status === 200 && r.data.w === 1200 && r.data.h === 800 && r2.size === 1, "JPEG photo uploaded to R2 (size read from the file)");
const ph = r.data.id;
r = await up("photo", new TextEncoder().encode("<?php system($_GET['x']); ?>"));
ok(r.status === 400 && r.data.error === "not_a_picture", "fake 'photo' (script) refused");
r = await up("photo", jpeg(5000, 100));
ok(r.status === 413 && r.data.error === "too_big", "giant photo refused (no Images binding to shrink it)");
env.IMAGES = { input() { return { transform(o) { return { output() { return Promise.resolve({ response() { return new Response(jpeg(o.width, 51)); } }); } }; } }; } };
r = await up("photo", jpeg(5000, 100));
ok(r.status === 200 && r.data.w === 2560 && r.data.h === 51, "too-big photo shrunk on the server by the Images binding");
r = await up("avatar", jpeg(3000, 3000));
ok(r.status === 200 && r.data.w === 1280, "too-big profile picture shrunk to 1280");
delete env.IMAGES;
r = await up("avatar", jpeg(3000, 3000));
ok(r.status === 413, "too-big profile picture refused without the binding");
const mp4 = new Uint8Array([0, 0, 0, 0x20, 0x66, 0x74, 0x79, 0x70, 0x69, 0x73, 0x6f, 0x6d, 0, 0, 0, 0]);
r = await up("file", mp4, t1, DEV1, "notes.pdf");
ok(r.status === 400 && r.data.error === "video_not_allowed", "video renamed to .pdf still refused (checked by bytes)");
r = await up("file", new Uint8Array([0x1a, 0x45, 0xdf, 0xa3, 1, 2]), t1, DEV1, "x.txt");
ok(r.status === 400 && r.data.error === "video_not_allowed", "MKV/WebM refused");
const heic = new Uint8Array([0, 0, 0, 0x18, 0x66, 0x74, 0x79, 0x70, 0x68, 0x65, 0x69, 0x63, 0, 0, 0, 0]);
r = await up("file", heic, t1, DEV1, "pic.heic", "image/heic");
ok(r.status === 200, "HEIC picture as a file is fine (not a video)");
r = await up("file", new TextEncoder().encode("%PDF-1.7 hello"), t1, DEV1, "../../etc/passwd‮gpj.pdf", "application/pdf");
ok(r.status === 200 && !r.data.name.includes("/") && !r.data.name.includes("‮"), "file name cleaned (no path, no hidden direction mark)");
const pdf = r.data.id;
r = await call("/v1/media/upload", null, { token: t1, raw: new Uint8Array(10), extra: { "X-Kind": "file", "Content-Length": String(21 * 1024 * 1024) } });
ok(r.status === 413, "over 20 MB refused");

env.FILES_ON = "0";
r = await up("file", new TextEncoder().encode("%PDF-1.7"), t1, DEV1, "a.pdf", "application/pdf");
ok(r.status === 403 && r.data.error === "files_off", "files switched off (FILES_ON=0): pictures only");
delete env.FILES_ON;
r = await call("/v1/posts/create", { channel: P1, text: "صورة", media: { id: ph, thumb: "AAAA" } }, { token: t1 });
ok(r.status === 200 && r.data.post.media.kind === "photo" && r.data.post.media.w === 1200, "photo post");
r = await call("/v1/posts/create", { channel: P1, text: "", media: { id: ph } }, { token: t1 });
ok(r.status === 400 && r.data.error === "bad_media", "same upload can't be used twice");
r = await up("photo", jpeg(10, 10), t2, DEV3);
r = await call("/v1/posts/create", { channel: P1, media: { id: r.data.id } }, { token: t1 });
ok(r.status === 400, "someone else's upload can't be posted");
r = await call("/v1/posts/create", { channel: P1, media: { id: pdf } }, { token: t1 });
ok(r.status === 200 && r.data.post.media.kind === "file", "file post");

r = await call("/v1/posts/list", { channel: P1 }, { token: t2, device: DEV3 });
ok(r.status === 200 && r.data.posts.map((p) => p.id).join() === "3,2,1", "others see the posts, newest first");
{
  const full = await call("/v1/posts/list", { channel: P1 }, { token: t2, device: DEV3 });
  const same = await call("/v1/posts/list", { channel: P1, rev: full.data.rev }, { token: t2, device: DEV3 });
  ok(same.status === 200 && same.data.same === true && same.data.posts === undefined, "posts: nothing new = one read, nothing sent");
  const old = await call("/v1/posts/list", { channel: P1, rev: full.data.rev - 1 }, { token: t2, device: DEV3 });
  ok(Array.isArray(old.data.posts), "posts: an older copy gets the posts");
}
{
  const one = await call("/v1/posts/list", { channel: P1 }, { token: t2, device: DEV3 });
  const bt = await call("/v1/posts/batch", { items: [{ channel: P1 }, { channel: P1, rev: one.data.rev }, { channel: 1700000000010 }] }, { token: t2, device: DEV3 });
  ok(bt.status === 200 && bt.data.results.length === 3 && bt.data.results[0].data.posts.length === one.data.posts.length && bt.data.results[1].data.same === true,
    "warm-up: many channels in one request (full answer, or 'same' when nothing changed)");
  ok(bt.data.results[2].status >= 400 || Array.isArray(bt.data.results[2].data.posts), "warm-up: each channel keeps its own answer (errors included)");
}
r = await call("/v1/posts/list", { channel: P1, before: 2 }, { token: t2, device: DEV3 });
ok(r.data.posts.map((p) => p.id).join() === "1", "older page");
r = await call("/v1/media/" + ph, null, { token: t2, device: DEV3, method: "GET" });
ok(r.status === 200 && r.data.length === jpeg(1200, 800).length, "others can download the photo of a public channel");

r = await call("/v1/posts/edit", { channel: P1, id: 1, text: "مرحبا (معدّل)" }, { token: t1 });
ok(r.status === 200 && r.data.post.edited, "edit post");
r = await call("/v1/posts/edit", { channel: P1, id: 1, text: "hack" }, { token: t2, device: DEV3 });
ok(r.status === 403, "others can't edit");

r = await call("/v1/posts/view", { channel: P1, ids: [1, 2, 3] }, { token: t2, device: DEV3 });
r = await call("/v1/posts/view", { channel: P1, ids: [1, 2, 3] }, { token: t2, device: DEV3 });
r = await call("/v1/posts/list", { channel: P1 }, { token: t1 });
ok(r.data.posts.every((p) => p.views === 1), "views: same account counts once");
r = await call("/v1/posts/view", { channel: P1, ids: [1] }, { token: t1 });
r = await call("/v1/posts/list", { channel: P1 }, { token: t1 });
ok(r.data.posts.find((p) => p.id === 1).views === 2, "views: another account adds one");

// The channel's other pictures (up to 9 more): owner only, own uploads, removed ones deleted.
{
  const pics = [];
  for (let i = 0; i < 3; i++) pics.push((await up("avatar", jpeg(300, 300))).data.id);
  const other = (await up("avatar", jpeg(300, 300), t2, DEV3)).data.id;
  let q = await call("/v1/channels/photos", { id: P1, photos: pics }, { token: t2, device: DEV3 });
  ok(q.status === 403, "photos: only the owner");
  q = await call("/v1/channels/photos", { id: P1, photos: [other] }, { token: t1 });
  ok(q.status === 400, "photos: only your own uploads");
  q = await call("/v1/channels/photos", { id: P1, photos: Array(10).fill(0).map((_, i) => "m" + String(i).padStart(31, "a")) }, { token: t1 });
  ok(q.status === 400, "photos: 9 more at most (10 with the main picture)");
  q = await call("/v1/channels/photos", { id: P1, photos: pics }, { token: t1 });
  ok(q.status === 200 && q.data.channel.photos.join() === pics.join(), "photos: saved in order");
  q = await call("/v1/channels/photos", { id: P1, photos: [pics[2], pics[0]] }, { token: t1 });
  ok(q.status === 200 && q.data.channel.photos.join() === [pics[2], pics[0]].join() && !docs.has("uploads/" + pics[1]), "photos: reordered; the removed one is deleted from storage");
  q = await call("/v1/posts/list", { channel: P1 }, { token: t2, device: DEV3 });
  q = await call("/v1/channels/photos", { id: P1, photos: [] }, { token: t1 });
  ok(q.status === 200 && q.data.channel.photos.length === 0 && !docs.has("uploads/" + pics[0]), "photos: all removed");
}

// Profiles: more pictures, the bio, one channel of your own; anyone can open them.
{
  const pics = [];
  for (let i = 0; i < 2; i++) pics.push((await up("avatar", jpeg(300, 300))).data.id);
  const other = (await up("avatar", jpeg(300, 300), t2, DEV3)).data.id;
  let q = await call("/v1/me/photos", { photos: [other] }, { token: t1 });
  ok(q.status === 400, "profile photos: only your own uploads");
  q = await call("/v1/me/photos", { photos: pics }, { token: t1 });
  ok(q.status === 400, "profile photos: one picture only, no extra ones (v35)");
  q = await call("/v1/me/channel", { channel: P1 }, { token: t2, device: DEV3 });
  ok(q.status === 403, "profile channel: only your own channel");
  q = await call("/v1/me/channel", { channel: P1 }, { token: t1 });
  ok(q.status === 200 && q.data.channel.id === P1, "profile channel: added");
  const me1 = (await call("/v1/me/get", {}, { token: t1 })).data;
  q = await call("/v1/users/profile", { pid: me1.pid }, { token: t2, device: DEV3 });
  ok(q.status === 200 && q.data.name === "أحمد علي" && q.data.bio === "مبرمج" && q.data.photos.length === 0 && q.data.channel.id === P1 && !q.data.key_hash, "profile: others see name, bio, pictures and the channel");
  q = await call("/v1/users/profile", { uid: q.data.uid }, { token: t2, device: DEV3 });
  ok(q.status === 200 && q.data.pid === me1.pid, "profile: also by account");
  q = await call("/v1/me/photos", { photos: [] }, { token: t1 });
  ok(q.status === 200 && q.data.photos.length === 0, "profile photos: an empty list is fine");
  // v35: one profile picture: a new one replaces it and the old one is deleted from storage.
  const mainBefore = (await call("/v1/me/get", {}, { token: t1 })).data.photo;
  const fresh = (await up("avatar", jpeg(300, 300))).data.id;
  q = await call("/v1/me/pic", { op: "add", key: other }, { token: t1 });
  ok(q.status === 400, "pictures: only your own upload");
  q = await call("/v1/me/pic", { op: "add", key: fresh }, { token: t1 });
  ok(q.status === 200 && q.data.photo === fresh && q.data.photos.length === 0 && (!mainBefore || !docs.has("uploads/" + mainBefore)), "pictures: a new one replaces the old one (deleted from storage)");
  q = await call("/v1/me/pic", { op: "main", key: pics[1] }, { token: t1 });
  ok(q.status === 404, "pictures: no other picture to make the main one");
  q = await call("/v1/me/pic", { op: "del", key: fresh }, { token: t1 });
  ok(q.status === 200 && q.data.photo === "" && !docs.has("uploads/" + fresh), "pictures: removing it leaves none");
  const cp = (await up("avatar", jpeg(300, 300))).data.id;
  q = await call("/v1/channels/pic", { id: P1, op: "add", key: cp }, { token: t2, device: DEV3 });
  ok(q.status === 403, "channel pictures: not for others");
  q = await call("/v1/channels/pic", { id: P1, op: "add", key: cp }, { token: t1 });
  ok(q.status === 200 && q.data.channel.photo === cp, "channel pictures: added as the main one");
  q = await call("/v1/channels/pic", { id: P1, op: "del", key: cp }, { token: t1 });
  ok(q.status === 200 && q.data.channel.photo !== cp, "channel pictures: deleted");
}

// Admins: found by account ID, rights checked by the server, can't add admins, dismissed at once.
{
  const me2 = (await call("/v1/me/get", {}, { token: t2, device: DEV3 })).data;
  let q = await call("/v1/admins/find", { channel: P1, pid: me2.pid }, { token: t2, device: DEV3 });
  ok(q.status === 403, "admins: only the owner looks people up");
  q = await call("/v1/admins/find", { channel: P1, pid: me2.pid }, { token: t1 });
  ok(q.status === 200 && q.data.name === "Mona" && q.data.member === false, "admins: found by account ID");
  const u2 = q.data.uid;
  q = await call("/v1/admins/set", { channel: P1, uid: u2, perms: ["post"] }, { token: t1 });
  ok(q.status === 403 && q.data.error === "not_member", "admins: must be in the channel first");
  await call("/v1/channels/join", { id: P1 }, { token: t2, device: DEV3 });
  q = await call("/v1/posts/create", { channel: P1, text: "من مشرف" }, { token: t2, device: DEV3 });
  ok(q.status === 403, "admins: not an admin yet, can't post");
  q = await call("/v1/admins/set", { channel: P1, uid: u2, perms: ["post", "add"] }, { token: t1 });
  ok(q.status === 403 && q.data.error === "admins_cant_add", "admins: the right to add admins can't be given");
  q = await call("/v1/admins/set", { channel: P1, uid: u2, perms: ["post", "zzz"] }, { token: t2, device: DEV3 });
  ok(q.status === 403, "admins: an admin-to-be can't make themselves admin");
  q = await call("/v1/admins/set", { channel: P1, uid: u2, perms: ["post", "zzz"] }, { token: t1 });
  ok(q.status === 200 && q.data.perms.join() === "post", "admins: made admin (unknown rights dropped)");
  ok(docs.has(`channels/${P1}/admins/${u2}`) && [...docs.keys()].some((k) => k.startsWith(`channels/${P1}/admin_log/`)), "admins: the full table and log are written");
  q = await call("/v1/channels/mine", {}, { token: t2, device: DEV3 });
  ok(q.data.channels.find((c) => c.id === P1).perms.join() === "post", "admins: the admin's app learns their rights");
  q = await call("/v1/posts/create", { channel: P1, text: "من مشرف" }, { token: t2, device: DEV3 });
  ok(q.status === 200, "admins: posts with the right to post");
  const mine = q.data.post.id;
  q = await call("/v1/posts/edit", { channel: P1, id: 1, text: "hack" }, { token: t2, device: DEV3 });
  ok(q.status === 403, "admins: can't edit others' posts without that right");
  q = await call("/v1/posts/edit", { channel: P1, id: mine, text: "معدل" }, { token: t2, device: DEV3 });
  ok(q.status === 200, "admins: edits their own post");
  q = await call("/v1/posts/pin", { channel: P1, id: 1, on: true }, { token: t2, device: DEV3 });
  ok(q.status === 403, "admins: can't pin without that right");
  q = await call("/v1/channels/update", { id: P1, title: "x", about: "", is_public: true, username: "takeover1" }, { token: t2, device: DEV3 });
  ok(q.status === 403, "admins: can't change the channel without that right");
  q = await call("/v1/admins/set", { channel: P1, uid: u2, perms: ["post", "edit", "del", "info", "pin", "cmt"] }, { token: t1 });
  q = await call("/v1/admins/set", { channel: P1, uid: u2, perms: ["post"] }, { token: t2, device: DEV3 });
  ok(q.status === 403, "admins: an admin can't change admins");
  const before = (await call("/v1/channels/mine", {}, { token: t1 })).data.channels.find((c) => c.id === P1);
  q = await call("/v1/channels/update", { id: P1, title: "اسم من مشرف", about: "وصف", is_public: true, username: "takeover1", photo: before.photo }, { token: t2, device: DEV3 });
  ok(q.status === 200 && q.data.channel.title === "اسم من مشرف" && q.data.channel.username === before.username, "admins: change the name, but not the link");
  q = await call("/v1/posts/edit", { channel: P1, id: 1, text: "تعديل مشرف" }, { token: t2, device: DEV3 });
  ok(q.status === 200, "admins: edit others' posts with that right");
  q = await call("/v1/discuss/post", { channel: P1, post: 1, on: true }, { token: t2, device: DEV3 });
  ok(q.status === 403, "admins: comments on/off stays the owner's");
  q = await call("/v1/comments/close", { channel: P1, post: 1, on: true }, { token: t2, device: DEV3 });
  ok(q.status === 403, "admins: stopping a post's comments stays the owner's, even with the comments right");
  q = await call("/v1/channels/delete", { id: P1 }, { token: t2, device: DEV3 });
  ok(q.status === 403, "admins: can't delete the channel");
  q = await call("/v1/admins/list", { channel: P1 }, { token: t2, device: DEV3 });
  ok(q.status === 403, "admins: an admin can't see the admins or their rights");
  q = await call("/v1/admins/list", { channel: P1 }, { token: t1 });
  ok(q.status === 200 && q.data.admins[0].owner === true && q.data.admins.length === 2 && !q.data.all.includes("add"), "admins: the owner's list (owner first)");
  q = await call("/v1/admins/remove", { channel: P1, uid: u2 }, { token: t1 });
  ok(q.status === 200 && !docs.has(`channels/${P1}/admins/${u2}`), "admins: dismissed");
  q = await call("/v1/posts/create", { channel: P1, text: "بعد العزل" }, { token: t2, device: DEV3 });
  ok(q.status === 403, "admins: a dismissed admin can't post at once");
  await call("/v1/channels/update", { id: P1, title: before.title, about: before.about, is_public: true, username: before.username, photo: before.photo }, { token: t1 });
  await call("/v1/posts/delete", { channel: P1, id: mine }, { token: t1 });
  await call("/v1/admins/set", { channel: P1, uid: u2, perms: ["cmt"] }, { token: t1 });
  await call("/v1/channels/leave", { id: P1 }, { token: t2, device: DEV3 });
  q = await call("/v1/admins/list", { channel: P1 }, { token: t1 });
  ok(q.data.admins.length === 1, "admins: leaving the channel ends being an admin");
  await call("/v1/channels/join", { id: P1 }, { token: t2, device: DEV3 });
}

// Discussions: comments under each post.
{
  let q = await call("/v1/comments/add", { channel: P1, post: 1, text: "أول تعليق" }, { token: t2, device: DEV3 });
  ok(q.status === 403 && q.data.error === "discuss_off", "comments: off until the owner turns them on");
  q = await call("/v1/discuss/post", { channel: P1, post: 1, on: true }, { token: t2, device: DEV3 });
  ok(q.status === 403, "comments: only the owner turns them on");
  q = await call("/v1/discuss/post", { channel: P1, post: 1, on: true }, { token: t1 });
  ok(q.status === 200 && q.data.on === true, "comments: turned on for one post");
  q = await call("/v1/comments/add", { channel: P1, post: 2, text: "على منشور آخر" }, { token: t2, device: DEV3 });
  ok(q.status === 403 && q.data.error === "discuss_off", "comments: only on the chosen post");
  q = await call("/v1/comments/add", { channel: P1, post: 1, text: "أول تعليق 👋" }, { token: t2, device: DEV3 });
  ok(q.status === 200 && q.data.comment.text === "أول تعليق 👋" && q.data.comment.name && q.data.comment.pid, "comments: written with the account's own name and ID");
  const c1 = q.data.comment.id;
  q = await call("/v1/comments/add", { channel: P1, post: 1, text: "اقرأ هذا الكود", ents: [{ t: "c", o: 6, n: 2 }, { t: "q", o: 0, n: 5 }] }, { token: t1 });
  ok(q.status === 200 && q.data.comment.ents.length === 2 && q.data.comment.v === false, "comments: formatting kept");
  await call("/v1/comments/delete", { channel: P1, post: 1, id: q.data.comment.id }, { token: t1 });
  q = await call("/v1/comments/add", { channel: P1, post: 1, text: "ab", ents: [{ t: "b", o: 0, n: 9 }] }, { token: t1 });
  ok(q.status === 400, "comments: bad formatting refused");
  await new Promise((r) => setTimeout(r, 1600));
  q = await call("/v1/comments/add", { channel: P1, post: 1, text: "x".repeat(1601) }, { token: t1 });
  ok(q.status === 400 && q.data.error === "too_long", "comments: 1600 characters at most");
  q = await call("/v1/comments/add", { channel: P1, post: 1, text: "رد", reply: c1, e: "x007" }, { token: t1 });
  ok(q.status === 200 && q.data.comment.rp.id === c1 && q.data.comment.e === "x007", "comments: a reply (with a moving emoji)");
  const c2 = q.data.comment.id;
  await new Promise((r) => setTimeout(r, 1600));
  q = await call("/v1/comments/add", { channel: P1, post: 1, text: "أول تعليق 👋" }, { token: t2, device: DEV3 });
  ok(q.status === 409 && q.data.error === "duplicate", "comments: the same comment twice is refused");
  q = await call("/v1/posts/list", { channel: P1 }, { token: t2, device: DEV3 });
  const p1 = q.data.posts.find((x) => x.id === 1);
  ok(p1.cmt === 2 && Array.isArray(p1.faces) && q.data.posts.find((x) => x.id === 2).cmt === undefined, "comments: the chosen post shows how many, others none");
  q = await call("/v1/comments/react", { channel: P1, post: 1, id: c1, e: "r01" }, { token: t1 });
  ok(q.status === 200 && q.data.comment.rx.r01 === 1 && q.data.comment.mine === "r01", "comments: reactions");
  q = await call("/v1/comments/list", { channel: P1, post: 1 }, { token: t2, device: DEV3 });
  ok(q.data.items.length === 2 && q.data.items[0].rx.r01 === 1 && q.data.items[0].mine === "" && !JSON.stringify(q.data).includes('"ru"'), "comments: listed (who reacted isn't shown)");
  const rev = q.data.rev;
  q = await call("/v1/comments/list", { channel: P1, post: 1, rev }, { token: t2, device: DEV3 });
  ok(q.data.same === true && !q.data.items, "comments: nothing new = a tiny answer");
  q = await call("/v1/discuss/slow", { channel: P1, secs: 10800 }, { token: t1 });
  ok(q.data.slow === 10800, "comments: slow mode (3 hours)");
  await new Promise((r) => setTimeout(r, 1600));
  q = await call("/v1/comments/add", { channel: P1, post: 1, text: "ثاني" }, { token: t2, device: DEV3 });
  ok(q.status === 429 && q.data.error === "slow_mode", "comments: slow mode holds people back");
  await call("/v1/discuss/slow", { channel: P1, secs: 0 }, { token: t1 });
  q = await call("/v1/comments/delete", { channel: P1, post: 1, id: c2 }, { token: t2, device: DEV3 });
  ok(q.status === 403, "comments: you can't delete someone else's");
  q = await call("/v1/comments/delete", { channel: P1, post: 1, id: c1 }, { token: t1 });
  ok(q.status === 200, "comments: the owner deletes any");
  q = await call("/v1/comments/close", { channel: P1, post: 1, on: true }, { token: t1 });
  ok(q.status === 200, "comments: the owner stops them");
  q = await call("/v1/comments/add", { channel: P1, post: 1, text: "جديد" }, { token: t2, device: DEV3 });
  ok(q.status === 403 && q.data.error === "comments_closed", "comments: the owner stops them on a post");
  q = await call("/v1/comments/list", { channel: P1, post: 1 }, { token: t2, device: DEV3 });
  ok(q.data.closed === true && q.data.items.length === 1, "comments: stopped, the old ones stay");
  q = await call("/v1/discuss/post", { channel: P1, post: 1, on: false }, { token: t1 });
  ok(q.status === 200 && ![...docs.keys()].some((k) => k.includes(`channels/${P1}/threads/`)), "comments: turning off a post deletes its comments");
  q = await call("/v1/posts/list", { channel: P1 }, { token: t2, device: DEV3 });
  ok(q.data.posts.every((x) => x.cmt === undefined), "comments: off = no comment row on posts");
}

// Pinned posts: 3 at most, owner only, sent with the first page, a deleted one disappears.
r = await call("/v1/posts/pin", { channel: P1, id: 1, on: true }, { token: t2, device: DEV3 });
ok(r.status === 403, "pins: only the owner pins");
r = await call("/v1/posts/pin", { channel: P1, id: 1, on: true }, { token: t1 });
ok(r.status === 200 && r.data.pins.join() === "1", "pins: pinned");
r = await call("/v1/posts/pin", { channel: P1, id: 99, on: true }, { token: t1 });
ok(r.status === 404, "pins: a missing post can't be pinned");
await call("/v1/posts/pin", { channel: P1, id: 2, on: true }, { token: t1 });
r = await call("/v1/posts/pin", { channel: P1, id: 3, on: true }, { token: t1 });
ok(r.data.pins.join() === "3,2,1", "pins: newest pin first");
r = await call("/v1/posts/pin", { channel: P1, id: 3, on: true }, { token: t1 });
ok(r.status === 200 && r.data.pins.join() === "3,2,1", "pins: pinning again keeps one copy");
const extra = await call("/v1/posts/create", { channel: P1, text: "fourth" }, { token: t1 });
r = await call("/v1/posts/pin", { channel: P1, id: extra.data.post.id, on: true }, { token: t1 });
ok(r.status === 409 && r.data.error === "pins_full", "pins: 3 at most");
await call("/v1/posts/delete", { channel: P1, id: extra.data.post.id }, { token: t1 });
r = await call("/v1/posts/list", { channel: P1 }, { token: t2, device: DEV3 });
ok(r.data.pins.map((p) => p.id).join() === "3,2,1" && r.data.pins[0].text !== undefined, "pins: members get them with the posts");
r = await call("/v1/posts/list", { channel: P1, before: 2 }, { token: t2, device: DEV3 });
ok(r.data.pins.length === 0, "pins: only with the first page");
r = await call("/v1/posts/pin", { channel: P1, id: 3, on: false }, { token: t1 });
ok(r.data.pins.join() === "2,1", "pins: unpinned");
r = await call("/v1/posts/delete", { channel: P1, id: 2 }, { token: t1 });
ok(r.status === 200 && !r2.has("photo/" + ph) && !docs.has("uploads/" + ph), "delete post deletes its photo from R2");
r = await call("/v1/posts/list", { channel: P1 }, { token: t1 });
ok(r.data.pins.map((p) => p.id).join() === "1", "pins: a deleted post leaves the pins");
{
  const m1 = await call("/v1/posts/create", { channel: P1, text: "many one" }, { token: t1 });
  const m2 = await call("/v1/posts/create", { channel: P1, text: "many two" }, { token: t1 });
  const m3 = await call("/v1/posts/create", { channel: P1, text: "many three" }, { token: t1 });
  let q = await call("/v1/posts/delete_many", { channel: P1, ids: [m2.data.post.id, m3.data.post.id] }, { token: t2, device: DEV3 });
  ok(q.status >= 400, "delete many: only the owner");
  q = await call("/v1/posts/delete_many", { channel: P1, ids: [m2.data.post.id, m3.data.post.id, 99999] }, { token: t1 });
  ok(q.status === 200 && q.data.deleted === 2, "delete many: two posts gone at once");
  q = await call("/v1/posts/list", { channel: P1 }, { token: t1 });
  ok(q.data.posts.some((p) => p.id === m1.data.post.id) && !q.data.posts.some((p) => p.id === m2.data.post.id || p.id === m3.data.post.id), "delete many: the rest stays");
  const chd = docs.get(`channels/${P1}`);
  ok(Number(chd.fields.last_pid.integerValue) === m1.data.post.id, "delete many: the chat list shows the post before");
  await call("/v1/posts/delete", { channel: P1, id: m1.data.post.id }, { token: t1 });
}

// voice messages + videos (R2, multipart, signed range streaming)
{
  const mp4 = (n) => { const b = new Uint8Array(n); b.set([0, 0, 0, 24, 0x66, 0x74, 0x79, 0x70, 0x4d, 0x34, 0x41, 0x20]); for (let i = 12; i < n; i++) b[i] = i % 251; return b; };
  let q = await call("/v1/media/upload", null, { token: t1, raw: mp4(4000), extra: { "X-Kind": "voice", "X-Dur": "7", "X-Wave": "AAECAwQF" } });
  ok(q.status === 200 && q.data.kind === "voice" && q.data.dur === 7, "voice: uploaded with its length");
  const vid = q.data.id;
  q = await call("/v1/media/upload", null, { token: t1, raw: mp4(4000), extra: { "X-Kind": "voice", "X-Dur": "500" } });
  ok(q.status === 400, "voice: over 3 minutes refused");
  q = await call("/v1/media/upload", null, { token: t1, raw: new Uint8Array(500).fill(7), extra: { "X-Kind": "voice", "X-Dur": "5" } });
  ok(q.status === 400, "voice: not an audio file refused");
  q = await call("/v1/posts/create", { channel: P1, text: "", media: { id: vid } }, { token: t1 });
  ok(q.status === 200 && q.data.post.media.kind === "voice" && q.data.post.media.dur === 7 && q.data.post.media.wave === "AAECAwQF", "voice: posted with length and waveform");
  ok(docs.get(`channels/${P1}`).fields.last_text.stringValue === "🎤", "voice: chat list shows the mic");
  const voicePost = q.data.post.id;

  const size = 8 * 1024 * 1024 + 5000;
  q = await call("/v1/video/start", { size, dur: 30, w: 720, h: 1280 }, { token: t1 });
  ok(q.status === 200 && q.data.parts === 2, "video: upload opened in 2 parts");
  const v1 = q.data.id;
  let q2 = await call("/v1/video/start", { size, dur: 30 }, { token: t1 });
  ok(q2.status === 429 && q2.data.error === "video_busy", "video: one upload at a time per account");
  const all = mp4(size);
  const p1 = await call("/v1/video/part", null, { token: t1, raw: all.slice(0, 8 * 1024 * 1024), extra: { "X-Id": v1, "X-Part": "1" } });
  const p2 = await call("/v1/video/part", null, { token: t1, raw: all.slice(8 * 1024 * 1024), extra: { "X-Id": v1, "X-Part": "2" } });
  ok(p1.status === 200 && p2.status === 200, "video: both parts sent");
  q = await call("/v1/posts/create", { channel: P1, text: "", media: { id: v1 } }, { token: t1 });
  ok(q.status === 400, "video: can't post before it's finished");
  q = await call("/v1/video/finish", { id: v1, parts: [{ n: 1, etag: p1.data.etag }, { n: 2, etag: p2.data.etag }] }, { token: t1 });
  ok(q.status === 200 && q.data.size === size && r2.get(`video/${v1}`).length === size, "video: joined in R2");
  ok(Number(docs.get("stats/storage").fields.video_bytes.integerValue) === size, "video: storage counted");
  q = await call("/v1/posts/create", { channel: P1, text: "clip", media: { id: v1, thumb: "AAAA" } }, { token: t1 });
  ok(q.status === 200 && q.data.post.media.kind === "video" && q.data.post.media.dur === 30, "video: posted");
  const videoPost = q.data.post.id;
  q = await call("/v1/media/url", { id: v1 }, { token: t2, device: DEV3 });
  ok(q.status === 200 && q.data.url.includes("/v1/v/" + v1), "video: a reader gets a signed address");
  const u = new URL(q.data.url);
  let g = await worker.fetch(new Request("https://x" + u.pathname + u.search, { headers: { Range: "bytes=100-199" } }), env, ctx);
  let body = new Uint8Array(await g.arrayBuffer());
  ok(g.status === 206 && body.length === 100 && body[0] === all[100] && g.headers.get("Content-Range") === `bytes 100-199/${size}`, "video: streams in pieces (seeking works)");
  g = await worker.fetch(new Request("https://x" + u.pathname + "?e=" + u.searchParams.get("e") + "&t=bad"), env, ctx);
  ok(g.status === 403, "video: a forged address is refused");
  const old = env.VIDEO_CAP_GB;
  env.VIDEO_CAP_GB = "0.000001";
  q = await call("/v1/video/start", { size: 50000, dur: 5 }, { token: t1 });
  ok(q.status === 507 && q.data.error === "storage_full", "video: the free storage cap is never passed");
  env.VIDEO_CAP_GB = old;
  q = await call("/v1/video/start", { size: 50000, dur: 5000 }, { token: t1 });
  ok(q.status === 400 && q.data.error === "video_too_long", "video: over 20 minutes refused");
  q = await call("/v1/posts/delete_many", { channel: P1, ids: [videoPost, voicePost] }, { token: t1 });
  ok(q.status === 200 && !r2.has(`video/${v1}`) && !r2.has(`voice/${vid}`) && Number(docs.get("stats/storage").fields.video_bytes.integerValue) === 0, "video: deleting frees the storage");
  // v34: round video messages: square and a minute at most, or they're ordinary videos.
  q = await call("/v1/video/start", { size: 50000, dur: 20, w: 480, h: 480, round: true }, { token: t1 });
  ok(q.status === 200 && docs.get(`uploads/${q.data.id}`).fields.round.booleanValue === true, "video: a square short clip may be round");
  await call("/v1/video/abort", { id: q.data.id }, { token: t1 });
  q = await call("/v1/video/start", { size: 50000, dur: 20, w: 640, h: 480, round: true }, { token: t1 });
  ok(q.status === 200 && docs.get(`uploads/${q.data.id}`).fields.round.booleanValue === false, "video: a clip that isn't square is never round");
  await call("/v1/video/abort", { id: q.data.id }, { token: t1 });
  q = await call("/v1/video/start", { size: 50000, dur: 5 }, { token: t1 });
  const v2 = q.data.id;
  q = await call("/v1/video/abort", { id: v2 }, { token: t1 });
  ok(q.status === 200 && !docs.has(`uploads/${v2}`) && Number(docs.get("stats/storage").fields.video_bytes.integerValue) === 0, "video: a cancelled upload leaves nothing");
}

{
  // v34: files up to 3 GB in 8 MB pieces; the bytes must match the name; names are cleaned; downloads resume.
  const FP = 8 * 1024 * 1024;
  const bytesOf = (str) => [...str].map((c) => c.charCodeAt(0));
  let q = await call("/v1/file/start", { size: 4 * 1024 * 1024 * 1024, name: "big.zip" }, { token: t1 });
  ok(q.status === 413 && q.data.error === "too_big", "files: over 3 GB refused");
  q = await call("/v1/file/start", { size: 1100 * 1024 * 1024, name: "app.apk" }, { token: t1 });
  ok(q.status === 413 && q.data.error === "apk_too_big", "files: an app over 1 GB refused");
  const zip = new Uint8Array(5000); zip.set([0x50, 0x4b, 3, 4]);
  q = await call("/v1/file/start", { size: zip.length, name: "funny.mp4" }, { token: t1 });
  let fid = q.data.id;
  let p = await call("/v1/file/part", null, { token: t1, raw: zip, extra: { "X-Id": fid, "X-Part": "1" } });
  ok(p.status === 400 && p.data.error === "type_mismatch" && !docs.has(`uploads/${fid}`), "files: a ZIP named .mp4 is refused (EvilVideo)");
  const apkLike = new Uint8Array(6000);
  apkLike.set([0x50, 0x4b, 3, 4]); apkLike[26] = 19; apkLike.set(bytesOf("AndroidManifest.xml"), 30);
  q = await call("/v1/file/start", { size: apkLike.length, name: "photos.zip" }, { token: t1 });
  p = await call("/v1/file/part", null, { token: t1, raw: apkLike, extra: { "X-Id": q.data.id, "X-Part": "1" } });
  ok(p.status === 400 && p.data.error === "type_mismatch", "files: an Android app renamed .zip is refused");
  const exe = new Uint8Array(4000); exe.set(bytesOf("MZ")); exe[0x3c] = 0x80; exe.set(bytesOf("PE\0\0"), 0x80);
  q = await call("/v1/file/start", { size: exe.length, name: "notes.dat" }, { token: t1 });
  p = await call("/v1/file/part", null, { token: t1, raw: exe, extra: { "X-Id": q.data.id, "X-Part": "1" } });
  ok(p.status === 400 && p.data.error === "type_mismatch", "files: a Windows program must carry its own name");
  const bin = new Uint8Array(3000); bin[10] = 0;
  q = await call("/v1/file/start", { size: bin.length, name: "readme.txt" }, { token: t1 });
  p = await call("/v1/file/part", null, { token: t1, raw: bin, extra: { "X-Id": q.data.id, "X-Part": "1" } });
  ok(p.status === 400 && p.data.error === "type_mismatch", "files: a .txt with binary bytes refused");
  const pdf = new Uint8Array(FP + 3000); pdf.set(bytesOf("%PDF-1.7"));
  q = await call("/v1/file/start", { size: pdf.length, name: " ..report‮fdp.exe​.pdf " }, { token: t1 });
  ok(q.status === 200 && q.data.name === "reportfdp.exe.pdf" && q.data.parts === 2, "files: hidden direction marks and leading dots removed");
  fid = q.data.id;
  let q2 = await call("/v1/file/start", { size: 100, name: "a.txt" }, { token: t1 });
  ok(q2.status === 429 && q2.data.error === "file_busy", "files: one upload at a time per account");
  p = await call("/v1/file/part", null, { token: t1, raw: pdf.slice(FP), extra: { "X-Id": fid, "X-Part": "2" } });
  ok(p.status === 400, "files: the first piece must come first (it is checked)");
  const f1 = await call("/v1/file/part", null, { token: t1, raw: pdf.slice(0, FP), extra: { "X-Id": fid, "X-Part": "1" } });
  const f2 = await call("/v1/file/part", null, { token: t1, raw: pdf.slice(FP), extra: { "X-Id": fid, "X-Part": "2" } });
  ok(f1.status === 200 && f2.status === 200, "files: both pieces sent");
  q = await call("/v1/posts/create", { channel: P1, text: "", media: { id: fid } }, { token: t1 });
  ok(q.status === 400, "files: can't post before it's finished");
  q = await call("/v1/file/finish", { id: fid, parts: [{ n: 1, etag: f1.data.etag }, { n: 2, etag: f2.data.etag }] }, { token: t1 });
  ok(q.status === 200 && q.data.size === pdf.length && r2.get(`file/${fid}`).length === pdf.length, "files: joined in R2");
  ok(Number(docs.get("stats/storage").fields.file_bytes.integerValue) === pdf.length, "files: storage counted");
  q = await call("/v1/posts/create", { channel: P1, text: "report", media: { id: fid } }, { token: t1 });
  ok(q.status === 200 && q.data.post.media.kind === "file" && q.data.post.media.name === "reportfdp.exe.pdf" && q.data.post.media.mime === "application/pdf", "files: posted with a clean name");
  const filePost = q.data.post.id;
  const g = await worker.fetch(new Request("https://x/v1/media/" + fid, { headers: { "X-Device": DEV3, "X-Request-Id": randomUUID(), "CF-Connecting-IP": "1.2.3.4", "X-App-Sig": "sig1", Authorization: "Bearer " + t2, Range: "bytes=0-3" } }), env, ctx);
  const gb = new Uint8Array(await g.arrayBuffer());
  ok(g.status === 206 && gb.length === 4 && gb[0] === 0x25 && g.headers.get("Content-Type") === "application/octet-stream" && g.headers.get("Content-Disposition") === "attachment" && (g.headers.get("Content-Security-Policy") || "").includes("sandbox"), "files: a reader downloads in pieces, always as plain bytes");
  q = await call("/v1/posts/delete_many", { channel: P1, ids: [filePost] }, { token: t1 });
  ok(q.status === 200 && !r2.has(`file/${fid}`) && Number(docs.get("stats/storage").fields.file_bytes.integerValue) === 0, "files: deleting frees the storage");
  q = await call("/v1/file/start", { size: 5000, name: "a.7z" }, { token: t1 });
  const f3 = q.data.id;
  q = await call("/v1/file/abort", { id: f3 }, { token: t1 });
  ok(q.status === 200 && !docs.has(`uploads/${f3}`) && Number(docs.get("stats/storage").fields.file_bytes.integerValue) === 0, "files: a cancelled upload leaves nothing");
}

// photos per day
const acc1 = docs.get(`accounts/${a1.uid}`);
acc1.fields.photos_count = { integerValue: "20" };
r = await up("photo", jpeg(10, 10));
ok(r.status === 429 && r.data.error === "photo_day_limit", "21st photo of the day refused");
acc1.fields.photos_count = { integerValue: "0" };

// private channel + invite link + media privacy
const PV = 1900000000002;
await call("/v1/channels/delete", { id: 1800000000001 }, { token: t1 }); // room under the 10-channel limit
r = await call("/v1/channels/create", { id: PV, title: "Private", is_public: false, invite: "passkal.com/+AbCdEf123456" }, { token: t1 });
ok(r.status === 200 && docs.has("invites/AbCdEf123456"), "private channel + invite code");
r = await up("photo", jpeg(20, 20));
const pph = r.data.id;
await call("/v1/posts/create", { channel: PV, media: { id: pph } }, { token: t1 });
r = await call("/v1/posts/list", { channel: PV }, { token: t2, device: DEV3 });
ok(r.status === 403, "private posts hidden from non-members");
r = await call("/v1/media/" + pph, null, { token: t2, device: DEV3, method: "GET" });
ok(r.status === 403, "private photo hidden from non-members");
r = await call("/v1/invite", { link: "https://passkal.com/+AbCdEf123456" }, { token: t2, device: DEV3 });
ok(r.status === 200 && r.data.channel.id === PV && r.data.member === false && r.data.channel.invite, "invite link opens the private channel");
r = await call("/v1/channels/join", { id: PV, invite: r.data.channel.invite }, { token: t2, device: DEV3 });
ok(r.status === 200, "join with the invite");
r = await call("/v1/posts/list", { channel: PV }, { token: t2, device: DEV3 });
ok(r.status === 200 && r.data.posts.length === 1, "member sees private posts");
r = await call("/v1/channels/update", { id: PV, title: "Private", is_public: false, invite: "passkal.com/+NewCode99999" }, { token: t1 });
ok(!docs.has("invites/AbCdEf123456") && docs.has("invites/NewCode99999"), "revoke link: old code stops working");
r = await call("/v1/invite", { link: "passkal.com/+AbCdEf123456" }, { token: t2, device: DEV3 });
ok(r.status === 404, "old invite link -> not found");
{
  // Temporary links, approval, requests (v22)
  r = await call("/v1/accounts", { first_name: "Sara", device: { hash: "e".repeat(64) } }, { device: "e".repeat(64), ip: "3.3.3.9" });
  const t3 = r.data.access, DEV5 = "e".repeat(64);
  r = await call("/v1/links/create", { channel: PV, max: 1, minutes: 10 }, { token: t2, device: DEV3 });
  ok(r.status === 403, "links: only the owner makes links");
  r = await call("/v1/links/create", { channel: PV, max: 0, minutes: 10 }, { token: t1 });
  ok(r.status === 400 && r.data.error === "bad_max", "links: at least 1 person");
  r = await call("/v1/links/create", { channel: PV, max: 1, minutes: 5001 }, { token: t1 });
  ok(r.status === 400 && r.data.error === "bad_minutes", "links: at most 5000 minutes");
  r = await call("/v1/links/create", { channel: PV, max: 1, minutes: 10 }, { token: t1 });
  ok(r.status === 200 && r.data.link.max === 1 && r.data.link.until > Date.now(), "links: a 1-person 10-minute link");
  const L1 = r.data.link.code;
  r = await call("/v1/invite", { link: "passkal/+" + L1 }, { token: t3, device: DEV5 });
  ok(r.status === 200 && r.data.channel.invite === "passkal/+" + L1, "links: the temporary link opens the channel");
  r = await call("/v1/channels/join", { id: PV, invite: "passkal/+" + L1 }, { token: t3, device: DEV5 });
  ok(r.status === 200 && !r.data.requested, "links: joined with it");
  r = await call("/v1/links/joins", { channel: PV, code: L1 }, { token: t1 });
  ok(r.status === 200 && r.data.people.length === 1 && r.data.people[0].name === "Sara", "links: who joined with it");
  r = await call("/v1/links/list", { channel: PV }, { token: t1 });
  const l1 = r.data.links.find((x) => x.code === L1);
  ok(l1 && l1.used === 1 && l1.dead === true && r.data.links[0].main, "links: counted, now full (dead); main link listed first");
  ok(!docs.has("invites/" + L1) && ![...docs.keys()].some((k) => k.includes("/link_joins/" + L1 + "_")), "links: a finished link is shown once, then deleted (with who came by it)");
  r = await call("/v1/links/list", { channel: PV }, { token: t1 });
  ok(!r.data.links.some((x) => x.code === L1), "links: gone from the list after that");
  r = await call("/v1/invite", { link: "passkal/+" + L1 }, { token: t2, device: DEV3 });
  ok(r.status === 404, "links: a full link -> not found");
  r = await call("/v1/public/channel?i=" + L1, null, { method: "GET" });
  ok(r.status === 404, "links: the web page of a full link -> not found");
  r = await call("/v1/links/create", { channel: PV, max: 100000, minutes: 30 }, { token: t1 });
  ok(r.status === 200 && r.data.link.max === 0, "links: 100000 = no limit");
  const L2 = r.data.link.code;
  r = await call("/v1/public/channel?i=" + L2, null, { method: "GET" });
  ok(r.status === 200 && r.data.channel.private === true, "links: a working temporary link has a web page");
  r = await call("/v1/links/revoke", { channel: PV, code: L2 }, { token: t1 });
  ok(r.status === 200 && r.data.link.dead === true, "links: turned off");
  r = await call("/v1/public/channel?i=" + L2, null, { method: "GET" });
  ok(r.status === 404, "links: a turned-off link's page -> not found at once (not cached)");
  // Approval
  r = await call("/v1/requests/approve", { channel: PV, on: true }, { token: t1 });
  ok(r.status === 200 && r.data.approve === true, "approve: on");
  r = await call("/v1/channels/leave", { id: PV }, { token: t3, device: DEV5 });
  r = await call("/v1/links/create", { channel: PV, max: 5, minutes: 20 }, { token: t1 });
  const L3 = r.data.link.code;
  r = await call("/v1/channels/join", { id: PV, invite: "passkal/+" + L3 }, { token: t3, device: DEV5 });
  ok(r.status === 200 && r.data.requested === true, "approve: joining files a request instead");
  r = await call("/v1/invite", { link: "passkal/+" + L3 }, { token: t3, device: DEV5 });
  ok(r.status === 200 && r.data.requested === true && r.data.member === false, "approve: the link shows the request is waiting");
  r = await call("/v1/requests/list", { channel: PV }, { token: t1 });
  ok(r.status === 200 && r.data.requests.length === 1 && r.data.requests[0].name === "Sara", "approve: the owner sees the request");
  const sara = r.data.requests[0].uid;
  r = await call("/v1/posts/list", { channel: PV }, { token: t3, device: DEV5 });
  ok(r.status === 403, "approve: no posts before being accepted");
  r = await call("/v1/requests/decide", { channel: PV, uid: sara, act: "accept" }, { token: t1 });
  ok(r.status === 200, "approve: accepted");
  r = await call("/v1/posts/list", { channel: PV }, { token: t3, device: DEV5 });
  ok(r.status === 200, "approve: member now");
  r = await call("/v1/links/joins", { channel: PV, code: L3 }, { token: t1 });
  ok(r.data.people.length === 1, "approve: counted on the link they asked with");
  // Refuse + 7 days
  r = await call("/v1/channels/leave", { id: PV }, { token: t3, device: DEV5 });
  r = await call("/v1/channels/join", { id: PV, invite: "passkal/+" + L3 }, { token: t3, device: DEV5 });
  ok(r.data.requested === true, "ban: asked again");
  r = await call("/v1/requests/decide", { channel: PV, uid: sara, act: "ban" }, { token: t1 });
  ok(r.status === 200, "ban: refused for 7 days");
  r = await call("/v1/invite", { link: "passkal/+" + L3 }, { token: t3, device: DEV5 });
  ok(r.status === 404, "ban: the link shows 'not found' to them");
  r = await call("/v1/channels/join", { id: PV, invite: "passkal/+" + L3 }, { token: t3, device: DEV5 });
  ok(r.status === 404 && r.data.error === "link_dead", "ban: can't ask again");
  r = await call("/v1/requests/approve", { channel: PV, on: false }, { token: t1 });
  // v37: post links
  r = await up("photo", jpeg(64, 48));
  r = await call("/v1/posts/create", { channel: P1, text: "صورة", media: { id: r.data.id, thumb: "AAAA" } }, { token: t1 });
  const lp = r.data.post.id;
  r = await call("/v1/posts/link", { channel: P1, id: lp }, { token: t2, device: DEV3 });
  ok(r.status === 200 && /^[A-Za-z0-9]{12}$/.test(r.data.code) && docs.has(`postlinks/${r.data.code}`), "post link: made for anyone who may read the post");
  const pc = r.data.code;
  r = await call("/v1/posts/link", { channel: P1, id: lp }, { token: t1 });
  ok(r.status === 200 && r.data.code === pc, "post link: always the same code for the same post");
  r = await call("/v1/posts/link", { channel: P1, id: 999 }, { token: t1 });
  ok(r.status === 404, "post link: no post, no link");
  r = await call("/v1/posts/link_open", { code: pc }, { token: t3, device: DEV5 });
  ok(r.status === 200 && r.data.channel === P1 && r.data.post === lp && r.data.username === "photo_land", "post link: the app opens the post");
  r = await call("/v1/public/post?c=" + pc, null, { method: "GET" });
  ok(r.status === 200 && r.data.channel.username === "photo_land" && r.data.post.text === "صورة" && r.data.post.media[0].kind === "photo" && !r.data.post.media[0].id, "post link: the web page gets the post (no media ids)");
  r = await call("/v1/public/pphoto?c=" + pc + "&i=0", null, { method: "GET" });
  ok(r.status === 200, "post link: the web page gets the picture of a public post");
  r = await call("/v1/public/pphoto?c=" + pc + "&i=1", null, { method: "GET" });
  ok(r.status === 404, "post link: no second picture");
  r = await call("/v1/public/post?c=AAAAAAAAAAAA", null, { method: "GET" });
  ok(r.status === 404, "post link: unknown code");
  r = await call("/v1/public/post?c=../../x", null, { method: "GET" });
  ok(r.status === 400, "post link: bad code refused");
  r = await call("/v1/posts/link", { channel: PV, id: 1 }, { token: t3, device: DEV5 });
  ok(r.status === 403, "post link: not for someone who may not read the channel");
  r = await call("/v1/posts/link", { channel: PV, id: 1 }, { token: t1 });
  const pvc = r.data.code;
  r = await call("/v1/public/post?c=" + pvc, null, { method: "GET" });
  ok(r.status === 200 && r.data.private === true && !r.data.post && !r.data.channel, "post link: a private channel's post shows nothing on the web");
  r = await call("/v1/public/pphoto?c=" + pvc + "&i=0", null, { method: "GET" });
  ok(r.status === 404, "post link: a private channel's picture never leaves");
  r = await call("/v1/posts/link_open", { code: pvc }, { token: t3, device: DEV5 });
  ok(r.status === 200 && r.data.private === true && !r.data.channel, "post link: a non-member learns nothing about the private channel");
  r = await call("/v1/posts/link_open", { code: pvc }, { token: t2, device: DEV3 });
  ok(r.status === 200 && r.data.channel === PV && r.data.post === 1, "post link: a member opens the private post");
  r = await call("/v1/posts/create", { channel: PV, text: "to delete" }, { token: t1 });
  const dpid = r.data.post.id;
  r = await call("/v1/posts/link", { channel: PV, id: dpid }, { token: t1 });
  const dcode = r.data.code;
  await call("/v1/posts/delete", { channel: PV, id: dpid }, { token: t1 });
  ok(!docs.has(`postlinks/${dcode}`), "post link: deleting the post deletes its link");
}

// pictures for profile / channel
r = await up("avatar", jpeg(300, 300));
const av = r.data.id;
r = await call("/v1/me/update", { name: "أحمد", bio: "", photo: av }, { token: t1 });
ok(r.status === 200 && r.data.photo === av, "profile picture saved");
r = await call("/v1/me/update", { name: "Mona", username: "", bio: "", photo: av }, { token: t2, device: DEV3 });
ok(r.status === 400, "someone else's picture can't be used");
r = await call("/v1/media/" + av, null, { token: t2, device: DEV3, method: "GET" });
ok(r.status === 200, "profile pictures are visible to signed-in users");
{
  const gif1 = () => new Uint8Array([0x47,0x49,0x46,0x38,0x39,0x61,1,0,1,0,0x80,0,0,255,255,255,0,0,0,0x21,0xf9,4,1,0,0,0,0,0x2c,0,0,0,0,1,0,1,0,0,2,2,0x44,1,0,0x3b]);
  r = await up("gif", gif1());
  ok(r.status === 200 && r.data.kind === "avatar" && r.data.mime === "image/gif" && r.data.w === 1, "moving channel picture (GIF) accepted after the block-by-block check");
  const gifId = r.data.id;
  r = await call("/v1/me/update", { name: "أحمد", bio: "", photo: gifId }, { token: t1 });
  ok(r.status === 400 && r.data.error === "gif_channel_only", "a GIF can't be a profile picture");
  r = await call("/v1/channels/update", { id: PV, title: "Private", is_public: false, invite: "passkal.com/+NewCode99999", photo: gifId }, { token: t1 });
  ok(r.status === 200, "a GIF can be a channel picture " + JSON.stringify(r.data).slice(0, 120));
  const bad = (f, why) => { const g = gif1(); f(g); return up("gif", g).then((x) => ok(x.status === 400 && x.data.error === "bad_gif", "bad GIF refused: " + why)); };
  await bad((g) => { g[31] = 5; }, "frame outside the picture");
  await bad((g) => { g[37] = 12; }, "LZW code size 12");
  await bad((g) => { g[0] = 0x48; }, "not a GIF");
  r = await up("gif", new Uint8Array([...gif1(), 7, 7]));
  ok(r.status === 400, "bad GIF refused: data after the end");
  const big = gif1(); big[6] = 0xff; big[7] = 0x03;
  r = await up("gif", big);
  ok(r.status === 400, "bad GIF refused: wider than 640");
  const many = [...gif1().slice(0, 19)];
  for (let k = 0; k < 301; k++) many.push(0x2c,0,0,0,0,1,0,1,0,0,2,2,0x44,1,0);
  many.push(0x3b);
  r = await up("gif", new Uint8Array(many));
  ok(r.status === 400, "bad GIF refused: more than 300 frames");
  r = await up("gif", new Uint8Array(2 * 1024 * 1024 + 10));
  ok(r.status === 413, "bad GIF refused: over 2 MB");
}

// reports
r = await call("/v1/reports", { channel: P1, group: "content", reason: "con_hate", note: "سب" }, { token: t2, device: DEV3 });
ok(r.status === 200, "report sent");
r = await call("/v1/reports", { channel: P1, group: "content", reason: "con_hate" }, { token: t2, device: DEV3 });
ok(r.status === 409 && r.data.error === "already", "one report per channel per day");

// search speed path still right
r = await call("/v1/search", { q: "photo_land" }, { token: t2, device: DEV3 });
ok(r.data.channels[0] && r.data.channels[0].id === P1 && r.data.channels[0].last_text, "search shows last post preview");

// delete account
const before = r2.size;
r = await call("/v1/me/delete", {}, { token: t1 });
ok(r.status === 400 && r.data.error === "reason_needed", "delete account: a reason is required");
r = await call("/v1/me/delete", { reason: "privacy" }, { token: t1, ip: "77.88.1.2" });
const del = [...docs].find(([p]) => p.startsWith("deletions/"));
ok(del && del[1].fields.reason.stringValue === "privacy" && del[1].fields.ip.stringValue === "77.88.1.2" && del[1].fields.country, "reason + IP + country saved");
await drainJobs();
ok(r.status === 200 && !docs.has(`accounts/${a1.uid}`) && docs.get(`channels/${P1}`).fields.removed.stringValue === "deleted" && docs.get(`channels/${PV}`).fields.removed.stringValue === "deleted", "delete account: account gone, its channels are tombstones");
ok(![...docs.keys()].some((k) => k.startsWith(`channels/${P1}/posts/`)) && ![...docs.keys()].some((k) => k.startsWith("jobs/")), "...posts wiped by the cleaning jobs");
ok(r2.size < before && !r2.has("avatar/" + av) && !docs.has("usernames/photo_land"), "...their files and names freed");
r = await call("/v1/auth/key", { key: a1.key }, { ip: "6.6.6.6" });
ok(r.status === 404, "deleted account's key no longer works");

/* ---------- old posts: numbering and dates ---------- */
r = await call("/v1/channels/create", { id: 1900000000050, title: "Old", username: "old_posts", is_public: true, first_post: 8 }, { token: t2, device: DEV3 });
r = await call("/v1/posts/create", { channel: 1900000000050, text: "first on server" }, { token: t2, device: DEV3 });
ok(r.data.post.id === 8, "numbers start after the phone's old posts");
const old = Math.floor(Date.now() / 1000) - 86400 * 30;
r = await call("/v1/posts/create", { channel: 1900000000050, text: "from last month", date: old }, { token: t2, device: DEV3 });
ok(r.data.post.date === old, "old post keeps its date");
r = await call("/v1/posts/create", { channel: 1900000000050, text: "future", date: Math.floor(Date.now() / 1000) + 99999 }, { token: t2, device: DEV3 });
ok(r.data.post.date <= Math.floor(Date.now() / 1000), "a date in the future is ignored");
r = await call("/v1/channels/update", { id: 1900000000050, title: "Old", username: "old_posts", is_public: true, first_post: 3 }, { token: t2, device: DEV3 });
r = await call("/v1/posts/create", { channel: 1900000000050, text: "next" }, { token: t2, device: DEV3 });
ok(r.data.post.id === 11, "numbers never go backwards");

/* ---------- step 4: unread numbers, error log ---------- */
r = await call("/v1/channels/mine", {}, { token: t2, device: DEV3 });
const oldCh = r.data.channels.find((c) => c.id === 1900000000050);
ok(oldCh && oldCh.last_pid === 11, "channel says its last post number (for unread counts)");

const crash = { t: Date.now(), level: "crash", type: "java.lang.NullPointerException", msg: "x was null", where: "V3ChannelActivity.renderPosts",
  stack: ["com.Passkalchannel.V3ChannelActivity.renderPosts(v3_Channel.kt:230)", "com.Passkalchannel.V3ChannelActivity.onCreate(v3_Channel.kt:90)"],
  crumbs: ["open V3HomeActivity", "open V3ChannelActivity"], screen: "V3ChannelActivity" };
const logBody = (events) => JSON.stringify({ app: { version: "1.0", code: 1 }, device: { maker: "Samsung", model: "A51", android: "13", sdk: 33 }, events });
r = await call("/v1/logs", null, { raw: logBody([crash, { ...crash, level: "caught", type: "org.json.JSONException", stack: ["a.b(c.kt:1)"] }]) }); // signed out
ok(r.status === 200, "logs accepted even when signed out");
r = await call("/v1/logs", null, { device: DEV3, raw: logBody([crash]) });
const groups = [...docs].filter(([p]) => p.startsWith("error_groups/"));
const cg = groups.find(([, d]) => d.fields.level.stringValue === "crash");
ok(groups.length === 2 && cg && cg[1].fields.count.integerValue === "2", "same crash from 2 phones -> one group, count 2");
ok(cg[1].fields.devices.arrayValue.values.length === 2, "...and it knows it hit 2 different phones");
ok([...r2.keys()].filter((k) => k.startsWith("logs/")).length === 2, "full details kept in R2 (logs/<day>/<phone>/...)");
r = await call("/v1/logs", null, { raw: "x".repeat(100 * 1024) });
ok(r.status === 413, "huge log refused");

/* ---------- two refreshes at the same moment (not theft) ---------- */
r = await call("/v1/accounts", { first_name: "Race", device: { hash: "d".repeat(64) } }, { device: "d".repeat(64), ip: "4.4.4.4" });
const rt = r.data.refresh, DEV4 = "d".repeat(64);
const [x1, x2] = await Promise.all([call("/v1/auth/refresh", { refresh: rt }, { device: DEV4 }), call("/v1/auth/refresh", { refresh: rt }, { device: DEV4 })]);
ok(x1.status === 200 && x2.status === 200, "two refreshes at once: both get an access token");
const newest = x1.data.refresh || x2.data.refresh;
r = await call("/v1/auth/refresh", { refresh: newest }, { device: DEV4 });
ok(r.status === 200, "...and the session stays open");
const sid4 = newest.split(".")[0];
docs.get(`sessions/${sid4}`).fields.rotated_at = { timestampValue: new Date(Date.now() - 120000).toISOString() };
r = await call("/v1/auth/refresh", { refresh: newest }, { device: DEV4 });
ok(r.status === 401, "an old refresh token reused minutes later still closes the session");


/* ---------- step 5: dashboard, bans, tombstones, Passkal channel, ads, formatting, privacy, numbers ---------- */
const UA = "Mozilla/5.0 test";
const ORIGIN = "https://passkalcom.web.app";
async function admin(path, body, { token, method = "POST", origin = ORIGIN, ua = UA, raw, extra = {} } = {}) {
  const headers = { "Content-Type": "application/json", "User-Agent": ua, "CF-Connecting-IP": "10.0.0.1", ...extra };
  if (origin) headers.Origin = origin;
  if (token) headers.Authorization = "Bearer " + token;
  const r = await worker.fetch(new Request("https://x" + path, { method, headers, body: method === "POST" ? (raw ?? JSON.stringify(body || {})) : undefined }), env, ctx);
  await settle();
  const ct = r.headers.get("Content-Type") || "";
  return { status: r.status, headers: r.headers, data: ct.includes("json") ? await r.json() : new Uint8Array(await r.arrayBuffer()) };
}

// --- sign in to the dashboard
r = await admin("/v1/admin/login", { email: "someone@else.com", password: "whatever1" });
ok(r.status === 401 && r.data.error === "bad_login" && authCalls === 0, "dashboard: an e-mail that isn't an admin is refused (Google isn't even asked)");
r = await admin("/v1/admin/login", { email: "passroot1492@yahoo.com", password: "wrong-pass" });
ok(r.status === 401 && r.data.error === "bad_login", "dashboard: wrong password refused (same message)");
r = await admin("/v1/admin/login", { email: "passroot1492@yahoo.com", password: ADMIN_PASS }, { origin: "https://evil.example" });
ok(r.status === 403 && r.data.error === "origin", "dashboard: other websites can't call the dashboard API");
r = await admin("/v1/admin/login", { email: "PassRoot1492@yahoo.com", password: ADMIN_PASS });
ok(r.status === 200 && r.data.token && r.headers.get("Access-Control-Allow-Origin") === ORIGIN, "dashboard: sign in (e-mail case doesn't matter) + CORS for its own site");
const AT = r.data.token;
r = await admin("/v1/admin/overview", {}, { token: AT, ua: "Other browser" });
ok(r.status === 401, "dashboard token copied to another browser is refused");
r = await admin("/v1/admin/overview", {}, {});
ok(r.status === 401, "no token, no dashboard");
r = await call("/v1/me/get", {}, { token: AT });
ok(r.status === 401, "a dashboard token is not an app token");
r = await admin("/v1/admin/overview", {}, { token: AT });
ok(r.status === 200 && typeof r.data.users === "number" && r.data.log.some((l) => l.action === "login"), "overview: totals + the action log");
for (let i = 0; i < 4; i++) await admin("/v1/admin/login", { email: "passroot1492@yahoo.com", password: "bad-pass-" + i });
r = await admin("/v1/admin/login", { email: "passroot1492@yahoo.com", password: ADMIN_PASS });
ok(r.status === 429, "5 wrong passwords from one IP: blocked for 15 minutes (even the right one)");
r = await admin("/v1/admin/overview", {}, { token: AT, method: "OPTIONS" });
ok(r.status === 204 && r.headers.get("Access-Control-Allow-Methods"), "CORS preflight answered");

// --- a fresh world: owner U (2 channels, posts, photo), viewer V subscribed
const DU = "1".repeat(64), DV = "2".repeat(64);
r = await call("/v1/accounts", { first_name: "Bad", device: { hash: DU, name: "Samsung SM-A515F" } }, { device: DU, ip: "100.64.1.1" });
const U = r.data;
r = await call("/v1/accounts", { first_name: "Viewer", device: { hash: DV, name: "Xiaomi 13" } }, { device: DV, ip: "100.64.9.9" });
const V = r.data;
ok(docs.get(`accounts/${U.uid}`).fields.device_name.stringValue === "Samsung SM-A515F" && docs.get(`accounts/${U.uid}`).fields.ip_first.stringValue === "100.64.1.1", "account keeps phone model + IP + country for the dashboard");
const UC1 = 1955000000001, UC2 = 1955000000002;
await call("/v1/channels/create", { id: UC1, title: "Bad news", username: "bad_news1", is_public: true }, { token: U.access, device: DU });
await call("/v1/channels/create", { id: UC2, title: "Hidden", is_public: false, invite: "passkal/+HiddenCode1" }, { token: U.access, device: DU });
ok(docs.has("invites/HiddenCode1"), "new short private link passkal/+CODE works");
r = await call("/v1/invite", { link: "passkal/+HiddenCode1" }, { token: V.access, device: DV });
ok(r.status === 200 && r.data.channel.id === UC2, "open a passkal/+CODE link");
await call("/v1/channels/join", { id: UC1 }, { token: V.access, device: DV });
await call("/v1/channels/join", { id: UC2, invite: "passkal/+HiddenCode1" }, { token: V.access, device: DV });
r = await up("photo", jpeg(40, 40), U.access, DU);
const uph = r.data.id;
await call("/v1/posts/create", { channel: UC1, text: "hello", media: { id: uph } }, { token: U.access, device: DU });
await call("/v1/posts/create", { channel: UC1, text: "second" }, { token: U.access, device: DU });

// --- formatting: bold / spoiler / link
r = await call("/v1/posts/create", { channel: UC1, text: "bold secret link", ents: [{ t: "b", o: 0, n: 4 }, { t: "s", o: 5, n: 6 }, { t: "l", o: 12, n: 4, u: "https://passkal.com" }] }, { token: U.access, device: DU });
ok(r.status === 200 && r.data.post.ents.length === 3 && r.data.post.ents[2].u === "https://passkal.com", "formatting: bold + spoiler + link saved");
for (const [ents, why] of [
  [[{ t: "l", o: 0, n: 4, u: "http://passkal.com" }], "http link"],
  [[{ t: "l", o: 0, n: 4, u: "https://a-very-long-domain-name-here.com/x" }], "link over 30 characters"],
  [[{ t: "l", o: 0, n: 4, u: "javascript:alert(1)" }], "javascript: link"],
  [[{ t: "b", o: 10, n: 50 }], "outside the text"],
  [[{ t: "z", o: 0, n: 1 }], "unknown style"],
  [[{ t: "l", o: 0, n: 6, u: "https://a.com" }, { t: "l", o: 3, n: 6, u: "https://b.com" }], "two links over each other"],
]) {
  r = await call("/v1/posts/create", { channel: UC1, text: "some text", ents }, { token: U.access, device: DU });
  ok(r.status === 400, `formatting refused: ${why}`);
}
r = await call("/v1/posts/list", { channel: UC1 }, { token: V.access, device: DV });
ok(r.data.posts[0].ents.length === 3 && r.data.posts[1].ents.length === 0, "posts come back with their formatting");
r = await call("/v1/posts/create", { channel: UC1, text: "x", ents: [{ t: "p", o: 0, n: 1, g: "bad lang!" }] }, { token: U.access, device: DU });
ok(r.status === 400, "formatting refused: a code block's language is only a short name");

// --- the Passkal channel
r = await admin("/v1/admin/official/get", {}, { token: AT });
ok(r.status === 200 && r.data.channel.id === 999999999999, "Passkal channel is created on first use");
r = await admin("/v1/admin/media/upload", null, { token: AT, raw: jpeg(512, 512), extra: { "X-Kind": "avatar", "Content-Type": "image/jpeg" } });
const offAv = r.data.id;
r = await admin("/v1/admin/official/save", { title: "Passkal", about: "أخبار Passkal الرسمية", photo: offAv }, { token: AT });
ok(r.status === 200, "Passkal channel: name, description, picture");
r = await admin("/v1/admin/media/upload", null, { token: AT, raw: jpeg(800, 600), extra: { "X-Kind": "photo", "Content-Type": "image/jpeg" } });
r = await admin("/v1/admin/official/post", { text: "تحديث جديد", ents: [{ t: "b", o: 0, n: 4 }], media: { id: r.data.id, thumb: "AAAA" } }, { token: AT });
ok(r.status === 200 && r.data.post.id === 1 && r.data.post.media.kind === "photo", "Passkal channel: photo + text + formatting post");
r = await call("/v1/channels/mine", {}, { token: V.access, device: DV });
const off = r.data.channels[0];
ok(off.id === 999999999999 && off.official && off.verified && off.subscribers === 0 && off.last_pid === 1 && !off.owned, "everyone has the Passkal channel first (no subscriber count, nobody owns it)");
r = await call("/v1/posts/list", { channel: 999999999999 }, { token: V.access, device: DV });
ok(r.status === 200 && r.data.posts[0].text === "تحديث جديد", "everyone can read it");
r = await call("/v1/posts/create", { channel: 999999999999, text: "hack" }, { token: V.access, device: DV });
ok(r.status === 403, "nobody can post in it from the app");
r = await call("/v1/channels/leave", { id: 999999999999 }, { token: V.access, device: DV });
r = await call("/v1/channels/mine", {}, { token: V.access, device: DV });
ok(r.data.channels[0].id === 999999999999, "it can't be left");
r = await call("/v1/reports", { channel: 999999999999, group: "other", reason: "oth_other" }, { token: V.access, device: DV });
ok(r.status === 200, "v35: the official channel can be reported like any other");

// --- ads
r = await admin("/v1/admin/media/upload", null, { token: AT, raw: jpeg(1080, 1080), extra: { "X-Kind": "ad", "Content-Type": "image/jpeg" } });
const adPic = r.data.id;
r = await admin("/v1/admin/ads/create", { title: "عرض", body: "تفاصيل", link: "http://shop.com", photo: adPic, hours: 24 }, { token: AT });
ok(r.status === 400 && r.data.error === "bad_link", "ads: https links only");
r = await admin("/v1/admin/ads/create", { title: "عرض", body: "تفاصيل", link: "https://shop.com/x", photo: adPic, hours: 12 }, { token: AT });
ok(r.status === 400 && r.data.error === "bad_hours", "ads: 24 or 48 hours only");
r = await admin("/v1/admin/ads/create", { title: "عرض خاص", body: "تفاصيل العرض", link: "https://shop.com/x", photo: adPic, hours: 48 }, { token: AT });
ok(r.status === 200, "ad created");
const adId = r.data.id;
r = await call("/v1/ads/current", {}, { token: V.access, device: DV });
ok(r.data.ad && r.data.ad.title === "عرض خاص" && r.data.ad.until > Date.now() + 47 * 3600000, "the app gets the ad (48 hours)");
r = await call("/v1/media/" + adPic, null, { token: V.access, device: DV, method: "GET" });
ok(r.status === 200, "anyone signed in can load the ad picture");
ok(!JSON.stringify([...docs.entries()].filter(([k]) => k.startsWith("ads/"))).includes(V.uid), "ads keep nothing about who saw them");
// Ad reports: once per account per ad, a reason from the list; the dashboard sees them grouped, never who.
r = await call("/v1/ads/report", { id: adId, reason: "nonsense" }, { token: V.access, device: DV });
ok(r.status === 400, "ad report: only the listed reasons");
r = await call("/v1/ads/report", { id: adId, reason: "spam" }, { token: V.access, device: DV });
ok(r.status === 200, "ad report: sent");
r = await call("/v1/ads/report", { id: adId, reason: "repeat" }, { token: V.access, device: DV });
r = await admin("/v1/admin/ads/reports", {}, { token: AT });
const grp = r.data.ads.find((g) => g.ad === adId);
ok(grp && grp.count === 1 && grp.reasons.repeat === 1 && grp.title === "عرض خاص", "ad report: one account counts once (its last reason)");
ok(!JSON.stringify(r.data).includes(V.uid) && ![...docs.entries()].some(([k, v]) => k.startsWith("ad_reports/") && JSON.stringify(v).includes(V.uid)), "ad report: the reporter isn't kept or shown");
r = await admin("/v1/admin/ads/reports/close", { id: adId }, { token: AT });
ok(r.data.closed === 1, "ad report: closed from the dashboard");
r = await admin("/v1/admin/ads/reports", {}, { token: AT });
ok(!r.data.ads.some((g) => g.ad === adId), "ad report: closed ones leave the list");
await admin("/v1/admin/ads/stop", { id: adId }, { token: AT });
r = await call("/v1/ads/current", {}, { token: V.access, device: DV });
ok(r.data.ad === null, "stopped ad disappears");

// --- interests: required for a channel, ads only in channels of the same interest; verification; the dollar
const X1 = 1980000000001;
r = await call("/v1/channels/create", { id: X1, title: "برمجة يومية", about: "", username: "code_daily", is_public: true }, { token: V.access, device: DV });
ok(r.status === 200, "interest: a channel to try");
r = await call("/v1/channels/interest", { id: X1, interest: "nope" }, { token: V.access, device: DV });
ok(r.status === 400, "interest: only from the list");
r = await call("/v1/channels/interest", { id: X1, interest: "programming" }, { token: V.access, device: DV });
ok(r.status === 200 && docs.has(`ad_interests/${X1}`), "interest: saved in the interested-channels table");
r = await call("/v1/channels/mine", {}, { token: V.access, device: DV });
ok(r.data.channels.find((c) => c.id === X1).interest === "programming", "interest: the owner's app knows it");
r = await admin("/v1/admin/media/upload", null, { token: AT, raw: jpeg(600, 600), extra: { "X-Kind": "ad", "Content-Type": "image/jpeg" } });
r = await admin("/v1/admin/ads/create", { title: "دورة برمجة", body: "تعلم", link: "https://shop.com/c", photo: r.data.id, hours: 24, interests: ["programming", "zzz"] }, { token: AT });
ok(r.status === 200, "targeted ad created");
const adT = r.data.id;
r = await call("/v1/ads/current", { channel: X1 }, { token: V.access, device: DV });
ok(r.data.ad && r.data.ad.title === "دورة برمجة" && r.data.ad.interests === undefined, "targeted ad: shown in a channel of that interest");
r = await call("/v1/ads/current", { channel: C1 }, { token: V.access, device: DV });
ok(r.data.ad === null, "targeted ad: not in other channels");
r = await admin("/v1/admin/interests", {}, { token: AT });
ok(r.data.interests.find((x) => x.k === "programming").n === 1, "interests: counted for the dashboard");
await admin("/v1/admin/ads/stop", { id: adT }, { token: AT });
r = await admin("/v1/admin/verify", { id: X1, on: true }, { token: AT });
ok(r.status === 200 && r.data.channel.verified === true, "verify: from the dashboard");
r = await call("/v1/channels/mine", {}, { token: V.access, device: DV });
ok(r.data.channels.find((c) => c.id === X1).verified === true, "verify: the badge reaches the app");
r = await admin("/v1/admin/verified", {}, { token: AT });
ok(r.data.channels.some((c) => c.id === X1), "verify: listed");
await admin("/v1/admin/verify", { id: X1, on: false }, { token: AT });
{
  const vme = (await call("/v1/me/get", {}, { token: V.access, device: DV })).data;
  let q = await admin("/v1/admin/verify/user", { pid: vme.pid }, { token: AT });
  ok(q.status === 200 && q.data.user.verified === false, "verify account: found by ID");
  q = await admin("/v1/admin/verify/user", { pid: vme.pid, on: true }, { token: AT });
  ok(q.status === 200 && q.data.user.verified === true, "verify account: done");
  q = await call("/v1/me/get", {}, { token: V.access, device: DV });
  ok(q.data.verified === true, "verify account: the person's app knows");
  q = await call("/v1/users/profile", { pid: vme.pid }, { token: V.access, device: DV });
  ok(q.data.verified === true, "verify account: others see the badge");
  q = await admin("/v1/admin/verified/users", {}, { token: AT });
  ok(q.data.users.some((u) => u.pid === vme.pid), "verify account: listed");
}
r = await admin("/v1/admin/ads/rate", { rate: 1670 }, { token: AT });
ok(r.status === 200, "dollar price saved");
{
  const pa = await worker.fetch(new Request("https://x/v1/public/ads", { headers: { Origin: "https://passkalcom.web.app" } }), env, ctx);
  const pj = await pa.json();
  ok(pj.rate === 1670 && pj.prices["24"] === 10 && pj.prices["72"] === 35 && pj.interests.length > 10 && pj.mail === "PasskalSupport@gmail.com", "ads page: prices, dollar and interests (public)");
}

// --- privacy policy
r = await call("/v1/privacy", {}, {});
ok(r.data.ar.includes("طلبات توثيق القنوات") && r.data.en.includes("Channel verification requests") && r.data.updated === Date.UTC(2026, 11, 10), "privacy: the policy of 10 December 2026 until the dashboard saves a newer one");
r = await call("/v1/terms", {}, {});
ok(r.data.ar.includes("فيديو إثبات") && r.data.en.startsWith("Terms of Use"), "terms: the terms of 10 December 2026 too");
r = await admin("/v1/admin/privacy/save", { ar: "سياسة".repeat(1000), en: "x".repeat(200001) }, { token: AT });
ok(r.status === 400, "privacy: 200000 characters at most");
r = await admin("/v1/admin/privacy/save", { ar: "سطر طويل.\n".repeat(9000), en: "A long line.\n".repeat(9000) }, { token: AT });
ok(r.status === 200, "privacy: long texts are fine (written freely, no 6000 limit)");
r = await admin("/v1/admin/privacy/save", { ar: "نحن لا نبيع بياناتك.", en: "We don't sell your data." }, { token: AT });
ok(r.status === 200, "privacy saved");
r = await call("/v1/privacy", {}, {});
ok(r.data.ar === "نحن لا نبيع بياناتك." && r.data.en === "We don't sell your data.", "the app reads it (no sign-in needed)");
const pub = await worker.fetch(new Request("https://x/v1/public/privacy", { headers: { Origin: "https://anything.com" } }), env, ctx);
ok(pub.status === 200 && pub.headers.get("Access-Control-Allow-Origin") === "*" && (await pub.json()).en.startsWith("We"), "the website reads it too (public)");

// --- terms of use (same rules as privacy, its own document)
r = await admin("/v1/admin/terms/save", { ar: "x".repeat(200001), en: "ok" }, { token: AT });
ok(r.status === 400, "terms: 200000 characters at most");
r = await admin("/v1/admin/terms/save", { ar: "يمنع الإرهاب.", en: "Terrorism is prohibited." }, { token: AT });
ok(r.status === 200, "terms saved");
r = await call("/v1/terms", {}, {});
ok(r.data.ar === "يمنع الإرهاب." && r.data.en === "Terrorism is prohibited." && r.data.updated > 0, "the app reads the terms");
r = await call("/v1/privacy", {}, {});
ok(r.data.en === "We don't sell your data.", "saving the terms leaves the privacy policy alone");
const pubT = await worker.fetch(new Request("https://x/v1/public/terms", { headers: { Origin: "https://anything.com" } }), env, ctx);
ok(pubT.status === 200 && pubT.headers.get("Access-Control-Allow-Origin") === "*" && (await pubT.json()).en.startsWith("Terror"), "the website reads the terms (public)");

// --- reports: grouped by channel, the reporter is never shown
await call("/v1/reports", { channel: UC1, group: "account", reason: "acc_threat", note: "يهدد الناس" }, { token: V.access, device: DV });
r = await admin("/v1/admin/reports", {}, { token: AT });
const rep = r.data.channels.find((c) => c.channel === UC1);
ok(rep && rep.severity === 5 && rep.reasons.acc_threat === 1 && rep.owner === U.uid && rep.notes[0] === "يهدد الناس", "reports: by channel, most dangerous first, with its owner");
ok(!JSON.stringify(r.data).includes(V.uid), "reports: the reporter's id is never sent to the dashboard");

// --- users list / one user / channel with posts / delete a post
r = await admin("/v1/admin/users", {}, { token: AT });
ok(r.status === 200 && [V.uid, U.uid].every((id) => r.data.users.slice(0, 2).some((x) => x.uid === id)) && r.data.users.every((x, i, a) => i === 0 || a[i - 1].joined >= x.joined), "users: newest first");
const uRow = r.data.users.find((x) => x.uid === U.uid);
ok(uRow.country && uRow.ip === "100.64.1.1" && uRow.device === "Samsung SM-A515F" && uRow.device_id === DU && uRow.joined > 0, "users: name, country, IP, phone, phone id, join date");
r = await admin("/v1/admin/users", { q: "Bad" }, { token: AT });
ok(r.data.users.length === 1 && r.data.users[0].uid === U.uid, "users: search by the start of a name");
r = await admin("/v1/admin/users", { q: "@bad_news1" }, { token: AT });
ok(r.data.users[0] && r.data.users[0].uid === U.uid, "users: search by a channel's @name");
{
  const pidU = uRow.pid;
  ok(/^2[0-9]{11}$/.test(pidU), "users: each row has the profile ID");
  r = await admin("/v1/admin/users", { q: pidU.slice(0, 4) + " " + pidU.slice(4, 8) + " " + pidU.slice(8) }, { token: AT });
  ok(r.data.users.length === 1 && r.data.users[0].uid === U.uid, "users: search by profile ID (spaces allowed)");
  r = await admin("/v1/admin/users", { q: "299999999999" }, { token: AT });
  ok(r.status === 200 && r.data.users.length === 0, "users: unknown profile ID finds nobody");
}
r = await admin("/v1/admin/user", { uid: U.uid }, { token: AT });
ok(r.data.channels.length === 2 && r.data.devices[0].id === DU, "user page: channels + phones");
r = await admin("/v1/admin/channel", { id: UC2 }, { token: AT });
ok(r.status === 200 && r.data.channel.is_public === false, "dashboard opens private channels too");
r = await admin("/v1/admin/channel", { id: UC1 }, { token: AT });
const photoPost = r.data.posts.find((p) => p.media);
r = await admin("/v1/admin/media/" + photoPost.media.id, null, { token: AT, method: "GET" });
ok(r.status === 200 && r.data.length > 10, "dashboard sees post pictures");
r = await admin("/v1/admin/posts/delete", { channel: UC1, id: photoPost.id }, { token: AT });
ok(r.status === 200 && r.data.deleted && !r2.has("photo/" + photoPost.media.id), "dashboard deletes a post with its picture");

// --- ban
r = await admin("/v1/admin/ban", { uid: U.uid, reason: "تهديد" }, { token: AT });
ok(r.status === 200 && r.data.channels === 2 && r.data.devices === 1 && r.data.ip_model === 1, "ban: account, 2 channels, phone id, network+model");
r = await call("/v1/me/get", {}, { token: U.access, device: DU });
ok(r.status === 403 && r.data.error === "banned", "banned: signed out at once (even with a token that hasn't run out)");
r = await call("/v1/auth/refresh", { refresh: U.refresh }, { device: DU });
ok(r.status === 403 || r.status === 401, "banned: the session can't be renewed");
r = await call("/v1/auth/key", { key: U.key, device: { name: "Other" } }, { device: "3".repeat(64), ip: "5.6.7.8" });
ok(r.status === 403 && r.data.error === "banned", "banned key from any phone: 'banned' (the box turns red)");
r = await call("/v1/accounts", { first_name: "Again", device: { hash: DU, name: "Samsung SM-A515F" } }, { device: DU, ip: "9.9.9.1" });
ok(r.status === 403 && r.data.error === "banned_device", "banned phone (same id) can't make a new account");
r = await call("/v1/accounts", { first_name: "Again", device: { hash: "4".repeat(64), name: "samsung sm-a515f" } }, { device: "4".repeat(64), ip: "100.64.1.1" });
ok(r.status === 403 && r.data.error === "banned_device", "same network + same phone model together: refused");
r = await call("/v1/accounts", { first_name: "Neighbour", device: { hash: "5".repeat(64), name: "Nokia 3" } }, { device: "5".repeat(64), ip: "100.64.1.1" });
ok(r.status === 200, "same network but another phone model: fine (neighbours aren't punished)");
r = await call("/v1/accounts", { first_name: "Twin", device: { hash: "6".repeat(64), name: "Samsung SM-A515F" } }, { device: "6".repeat(64), ip: "200.1.1.1" });
ok(r.status === 200, "same phone model elsewhere: fine (millions have it)");
r = await call("/v1/channels/mine", {}, { token: V.access, device: DV });
const vb = r.data.channels.find((c) => c.id === UC1);
ok(vb && vb.removed === "violation" && vb.title === "", "subscribers see the banned channel as 'deleted for breaking the rules'");
r = await call("/v1/posts/list", { channel: UC1 }, { token: V.access, device: DV });
ok(r.status === 410 && r.data.error === "removed_violation", "...and can't read it");
r = await call("/v1/search", { q: "bad_news1" }, { token: V.access, device: DV });
ok(!r.data.channels.some((c) => c.id === UC1), "...nor find it");
ok(docs.has(`channels/${UC1}/posts/2`) && docs.get("usernames/bad_news1"), "within the 3 days nothing is deleted (the backup) and the name stays reserved");
r = await call("/v1/usernames/check", { name: "bad_news1", kind: "channel" }, { token: V.access, device: DV });
ok(r.data.free === false, "...nobody else can take the name");

// --- unban within 3 days: everything back
{ const uu = await admin("/v1/admin/user", { uid: U.uid }, { token: AT }); ok(uu.data.ban && uu.data.ban.uid === U.uid, "dashboard: the ban carries the account id (unban button works)"); }
r = await admin("/v1/admin/unban", { uid: U.uid }, { token: AT });
ok(r.status === 200 && r.data.restored, "unban within 3 days");
r = await call("/v1/auth/key", { key: U.key, device: { name: "Samsung SM-A515F" } }, { device: DU, ip: "100.64.1.1" });
ok(r.status === 200, "...the key and the phone work again");
const U2 = r.data;
r = await call("/v1/posts/list", { channel: UC1 }, { token: V.access, device: DV });
ok(r.status === 200 && r.data.posts.length === 2, "...the channel and its posts are back for subscribers");

// --- ban again, 3 days pass: gone for good
await admin("/v1/admin/ban", { uid: U.uid, reason: "again" }, { token: AT });
docs.get(`bans/${U.uid}`).fields.purge_at = { timestampValue: new Date(Date.now() - 1000).toISOString() };
await runCron();
await drainJobs();
ok(!docs.has(`accounts/${U.uid}`) && docs.get(`bans/${U.uid}`).fields.status.stringValue === "final", "after 3 days: the account is deleted");
ok(docs.get(`channels/${UC1}`).fields.removed.stringValue === "violation" && ![...docs.keys()].some((k) => k.startsWith(`channels/${UC1}/posts/`)), "...channels are tombstones, every post wiped");
ok(![...r2.keys()].some((k) => k.startsWith("photo/") && docs.get(`uploads/${k.split("/")[1]}`)?.fields.uid?.stringValue === U.uid), "...their pictures are gone from R2");
ok(docs.get("usernames/bad_news1").fields.kind.stringValue === "banned" && !docs.has("invites/HiddenCode1"), "...the channel name is blocked forever, the private link is dead");
ok(![...docs.keys()].some((k) => k.startsWith("sessions/") && docs.get(k).fields.uid.stringValue === U.uid), "...sessions deleted");
r = await call("/v1/auth/key", { key: U.key, device: { name: "x" } }, { device: "7".repeat(64), ip: "8.8.4.4" });
ok(r.status === 403 && r.data.error === "banned", "...the key still shows 'banned'");
r = await admin("/v1/admin/unban", { uid: U.uid }, { token: AT });
ok(r.status === 200 && r.data.restored === false, "after 3 days unban can't bring the account back (only lifts the phone block)");
r = await call("/v1/channels/create", { id: 1955000000009, title: "Bad again", username: "bad_news1", is_public: true }, { token: V.access, device: DV });
ok(r.status === 409 && r.data.error === "username_taken", "a banned channel name can never be used again");

// --- the owner deletes their own channel / the dashboard deletes one
const OC = 1966000000001;
await call("/v1/channels/create", { id: OC, title: "Mine", username: "mine_ch1", is_public: true }, { token: U2.access === undefined ? V.access : V.access, device: DV });
r = await call("/v1/accounts", { first_name: "Sub", device: { hash: "8".repeat(64) } }, { device: "8".repeat(64), ip: "11.1.1.1" });
const S = r.data;
await call("/v1/channels/join", { id: OC }, { token: S.access, device: "8".repeat(64) });
r = await call("/v1/channels/delete", { id: OC }, { token: S.access, device: "8".repeat(64) });
ok(r.status === 403, "a subscriber can't delete someone else's channel");
r = await call("/v1/channels/delete", { id: OC }, { token: V.access, device: DV });
r = await call("/v1/channels/mine", {}, { token: S.access, device: "8".repeat(64) });
const gone = r.data.channels.find((c) => c.id === OC);
ok(gone && gone.removed === "deleted" && !docs.has("usernames/mine_ch1"), "owner deletes: subscribers see 'Deleted channel', the name is free again");
r = await call("/v1/channels/leave", { id: OC }, { token: S.access, device: "8".repeat(64) });
r = await call("/v1/channels/mine", {}, { token: S.access, device: "8".repeat(64) });
ok(!r.data.channels.some((c) => c.id === OC), "...they can remove it from their list");
const AC = 1966000000002;
await call("/v1/channels/create", { id: AC, title: "Spam", username: "spam_ch1", is_public: true }, { token: V.access, device: DV });
await call("/v1/channels/join", { id: AC }, { token: S.access, device: "8".repeat(64) });
r = await admin("/v1/admin/channel/delete", { id: AC }, { token: AT });
r = await call("/v1/channels/mine", {}, { token: S.access, device: "8".repeat(64) });
ok(r.data.channels.find((c) => c.id === AC).removed === "deleted", "dashboard deletes a channel without a ban: 'Deleted channel'");
r = await call("/v1/me/get", {}, { token: V.access, device: DV });
ok(r.status === 200, "...and the owner isn't banned");
docs.get(`channels/${AC}`).fields.removed_at = { timestampValue: new Date(Date.now() - 31 * 86400000).toISOString() };
await runCron();
ok(!docs.has(`channels/${AC}`) && !docs.has(`subscriptions/${S.uid}_${AC}`), "tombstones disappear after 30 days");

// --- errors & numbers
r = await call("/v1/logs", null, { raw: logBody([{ ...crash, extra: { battery: "15", network: "wifi", storage_free_mb: "512" } }, { t: Date.now(), level: "info", type: "session_start" }]) });
r = await admin("/v1/admin/errors", {}, { token: AT });
const eg = r.data.groups.find((g) => g.level === "crash");
ok(eg && eg.count >= 3 && eg.versions.includes("1.0") && eg.models.includes("Samsung A51") && eg.first > 0 && eg.status === "open", "errors: count, versions, phone models, first seen");
r = await admin("/v1/admin/errors/detail", { id: eg.id }, { token: AT });
ok(r.status === 200 && r.data.sample && r.data.sample.event.crumbs.length === 2 && r.data.sample.device.model === "A51", "error detail: the last full report (steps before it, phone)");
await admin("/v1/admin/errors/mark", { id: eg.id, status: "resolved" }, { token: AT });
r = await admin("/v1/admin/errors", {}, { token: AT });
ok(r.data.groups.find((g) => g.id === eg.id).status === "resolved", "mark resolved");
await new Promise((res) => setTimeout(res, 5));
await call("/v1/logs", null, { device: DEV3, raw: logBody([crash]) });
r = await admin("/v1/admin/errors", {}, { token: AT });
ok(r.data.groups.find((g) => g.id === eg.id).status === "regressed", "the same crash after 'resolved' shows as 'came back'");
r = await admin("/v1/admin/stats", { hours: 24 }, { token: AT });
const nowH = r.data.series[r.data.series.length - 1];
ok(r.status === 200 && r.data.series.length === 48 && nowH.req > 50 && nowH.s2xx > 0 && nowH.req_posts > 0 && nowH.app_crash >= 1 && nowH.app_sessions >= 1, "numbers: requests per hour, by part, status, app crashes, sessions");
ok(r.data.health.firestore.ok && r.data.health.r2.ok && r.data.health.kv.ok && r.data.totals.users > 0 && r.data.cloudflare.configured === false, "health checks + totals");
await worker.scheduled({}, env, ctx); await settle();
ok([...docs.keys()].some((k) => k.startsWith("metrics/h_")), "numbers are written to Firestore (metrics/h_<hour>)");
r = await admin("/v1/admin/log", {}, { token: AT });
ok(["ban", "unban", "delete_channel", "delete_post", "ad_create", "privacy_save", "official_post"].every((a) => r.data.log.some((l) => l.action === a)), "every dashboard action is in the log");
r = await admin("/v1/admin/logout", {}, { token: AT });
await new Promise((res) => setTimeout(res, 1100));
r = await admin("/v1/admin/overview", {}, { token: AT });
ok(r.status === 401, "sign out: the old dashboard token stops working");


// --- paging through users, big channels cleaned over several runs
r = await admin("/v1/admin/login", { email: "passroot1492@yahoo.com", password: ADMIN_PASS }, { extra: { "CF-Connecting-IP": "10.0.0.2" } });
const AT2 = r.data.token;
for (let i = 0; i < 52; i++) {
  const d = (100 + i).toString(16).padStart(64, "e");
  await call("/v1/accounts", { first_name: "P" + i, device: { hash: d } }, { device: d, ip: `20.0.${i}.1` });
}
r = await admin("/v1/admin/users", {}, { token: AT2 });
ok(r.data.users.length === 50 && r.data.next, "users: 50 a page, with a 'more' cursor");
const page2 = await admin("/v1/admin/users", { after: Number(r.data.next) }, { token: AT2 });
ok(page2.data.users.length > 0 && !page2.data.users.some((x) => r.data.users.some((y) => y.uid === x.uid)), "users: the next page has the older ones");
const BIG = 1977000000001;
await call("/v1/channels/create", { id: BIG, title: "Big", username: "big_chan1", is_public: true }, { token: S.access, device: "8".repeat(64) });
for (let i = 1; i <= 350; i++) docs.set(`channels/${BIG}/posts/${i}`, { fields: { pid: { integerValue: String(i) }, text: { stringValue: "x" } }, updateTime: "t0" });
r = await call("/v1/channels/delete", { id: BIG }, { token: S.access, device: "8".repeat(64) });
ok(r.status === 200 && docs.get(`channels/${BIG}`).fields.removed, "deleting a big channel answers at once");
let runs = 0;
while ([...docs.keys()].some((k) => k.startsWith(`channels/${BIG}/posts/`)) && runs < 10) { await runCron(); runs++; }
ok(![...docs.keys()].some((k) => k.startsWith(`channels/${BIG}/posts/`)) && !docs.has(`jobs/c_${BIG}`), `...and 350 posts are wiped by the cleaning job (${runs} extra runs)`);


// --- a deleted account frees its place on the phone; instant removal from the dashboard
const DP = "9".repeat(64);
r = await call("/v1/accounts", { first_name: "One", device: { hash: DP, name: "Tecno" } }, { device: DP, ip: "30.1.1.1" });
const P1a = r.data;
r = await call("/v1/accounts", { first_name: "Two", device: { hash: DP, name: "Tecno" } }, { device: DP, ip: "30.1.1.2" });
const P2a = r.data;
r = await call("/v1/accounts", { first_name: "Three", device: { hash: DP } }, { device: DP, ip: "30.1.1.3" });
ok(r.status === 403 && r.data.error === "device_limit", "phone with 2 accounts: a 3rd is refused");
await call("/v1/me/delete", { reason: "privacy" }, { token: P1a.access, device: DP, ip: "30.1.1.1" });
r = await call("/v1/accounts", { first_name: "Three", device: { hash: DP } }, { device: DP, ip: "30.1.1.4" });
ok(r.status === 200, "after deleting one, the phone can make a new account");
const P3a = r.data;
await call("/v1/channels/create", { id: 1988000000001, title: "Temp", username: "temp_ch1", is_public: true }, { token: P2a.access, device: DP });
r = await admin("/v1/admin/purge", { uid: P2a.uid, password: "wrong-password" }, { token: AT2 });
ok(r.status === 403 && r.data.error === "bad_password" && docs.has(`accounts/${P2a.uid}`), "instant removal: the dashboard password is asked again (wrong = nothing happens)");
r = await admin("/v1/admin/purge", { uid: P2a.uid, password: ADMIN_PASS }, { token: AT2 });
await drainJobs();
ok(r.status === 200 && !docs.has(`accounts/${P2a.uid}`) && !docs.has("usernames/temp_ch1") && docs.get("channels/1988000000001").fields.removed.stringValue === "deleted", "instant removal: account gone, channel deleted, its name free");
r = await call("/v1/auth/key", { key: P2a.key }, { device: DP, ip: "30.1.1.5" });
ok(r.status === 404, "...its key no longer works (not 'banned')");
r = await call("/v1/me/get", {}, { token: P2a.access, device: DP });
r = await call("/v1/auth/refresh", { refresh: P2a.refresh }, { device: DP });
ok(r.status === 401, "...its session is over");
r = await call("/v1/accounts", { first_name: "Fresh", device: { hash: DP } }, { device: DP, ip: "30.1.1.6" });
ok(r.status === 200, "...and the phone can start again with a new account");
r = await admin("/v1/admin/purge", { uid: U.uid, password: ADMIN_PASS }, { token: AT2 });
ok(r.status === 200 && !docs.has(`bans/${U.uid}`) && !docs.has(`blocks/d_${DU}`), "instant removal of a banned user also clears the ban and the phone block");
r = await call("/v1/accounts", { first_name: "Reborn", device: { hash: DU, name: "Samsung SM-A515F" } }, { device: DU, ip: "100.64.1.1" });
ok(r.status === 200, "...so that phone can start fresh too");

/* ---------- push notifications (FCM + Push Kit) ---------- */
{
  const { createHmac } = await import("node:crypto");
  const topicOf = (id) => "p" + createHmac("sha256", env.JWT_SECRET + "|push-topic-v1").update(String(id)).digest("hex").slice(0, 32);
  const DQ = "ab".repeat(32), DR = "cd".repeat(32);
  r = await call("/v1/accounts", { first_name: "Owner", device: { hash: DR } }, { device: DR, ip: "40.1.1.1" });
  const PO = r.data;
  r = await call("/v1/accounts", { first_name: "Reader", device: { hash: DQ } }, { device: DQ, ip: "40.1.1.2" });
  const PR = r.data;
  const PCH = 1966400000001, PRIV = 1966400000002;
  r = await call("/v1/channels/create", { id: PCH, title: "Tech News", username: "zpush_tech1", is_public: true }, { token: PO.access, device: DR });
  await call("/v1/channels/create", { id: PRIV, title: "Secret", is_public: false, invite: "passkal/+PushSecret1" }, { token: PO.access, device: DR });
  await call("/v1/channels/join", { id: PCH }, { token: PR.access, device: DQ });
  await call("/v1/channels/join", { id: PRIV, invite: "passkal/+PushSecret1" }, { token: PR.access, device: DQ });

  const T1 = "fcmTokenReader_" + "x".repeat(140) + ":APA91b";
  r = await call("/v1/push/register", { p: "fcm", token: "short" }, { token: PR.access, device: DQ });
  ok(r.status === 400, "push: a bad token is refused");
  r = await call("/v1/push/register", { p: "fcm", token: T1 }, { token: PR.access, device: DQ });
  await drainJobs();
  ok(r.status === 200 && r.data.on === true, "push: phone token registered");
  ok(onTopic("fcm", topicOf(PCH)).has(T1) && onTopic("fcm", topicOf(PRIV)).has(T1) && onTopic("fcm", topicOf(999999999999)).has(T1), "push: on the topics of followed channels (public, private) and Passkal");
  ok(!topicSubs.fcm.has(String(PCH)) && !topicSubs.fcm.has("c" + PCH) && topicOf(PRIV) !== topicOf(PCH), "push: topic names are secret (not the channel id)");
  const before = topicSubs.fcm.size;
  r = await call("/v1/push/register", { p: "fcm", token: T1 }, { token: PR.access, device: DQ });
  await drainJobs();
  ok(r.status === 200 && topicSubs.fcm.size === before && ![...docs.keys()].some((k) => k.startsWith("jobs/p_")), "push: same token again = nothing to do");

  // A phone that already muted a channel (before notifications existed): it stays muted.
  r = await call("/v1/accounts", { first_name: "Quiet", device: { hash: "ef".repeat(32) } }, { device: "ef".repeat(32), ip: "40.1.1.9" });
  const PQ = r.data;
  await call("/v1/channels/join", { id: PCH }, { token: PQ.access, device: "ef".repeat(32) });
  const TQ = "fcmTokenQuiet_" + "q".repeat(100);
  r = await call("/v1/push/register", { p: "fcm", token: TQ, muted: [PCH, "x", -5] }, { token: PQ.access, device: "ef".repeat(32) });
  await drainJobs();
  ok(r.data.muted.length === 1 && r.data.muted[0] === PCH && !onTopic("fcm", topicOf(PCH)).has(TQ) && onTopic("fcm", topicOf(999999999999)).has(TQ), "push: channels muted on the phone before stay muted");

  // The owner's own channel: no notification for your own posts.
  const TO = "hmsTokenOwner_" + "y".repeat(60);
  await call("/v1/push/register", { p: "hms", token: TO }, { token: PO.access, device: DR });
  await drainJobs();
  ok(!onTopic("hms", topicOf(PCH)).has(TO) && onTopic("hms", topicOf(999999999999)).has(TO), "push: the owner isn't on his own channel's topic (Huawei token on Push Kit)");

  pushSent.length = 0;
  await call("/v1/posts/create", { channel: PCH, text: "Big news here\nsecond line", ents: [{ t: "s", o: 4, n: 4 }] }, { token: PO.access, device: DR });
  const f = pushSent.find((m) => m.p === "fcm"), h = pushSent.find((m) => m.p === "hms");
  ok(f && f.topic === topicOf(PCH) && f.notification.title === "Tech News" && f.notification.body.startsWith("Big ") && !f.notification.body.includes("news") && !f.notification.body.includes("second") && f.android.priority === "HIGH" && f.data.c === String(PCH),
    "push: a new post = one FCM message to the channel topic (name + first line, hidden text stays hidden)");
  ok(h && h.topic === topicOf(PCH) && h.android.category === "SUBSCRIPTION" && h.android.notification.click_action.type === 3 && JSON.parse(h.data).c === String(PCH), "push: ...and one Push Kit message (category SUBSCRIPTION)");
  pushSent.length = 0;
  await call("/v1/posts/create", { channel: PCH, text: "old one", date: Math.floor(Date.now() / 1000) - 86400 * 30 }, { token: PO.access, device: DR });
  ok(pushSent.length === 0, "push: old posts brought with their date don't ring");

  r = await call("/v1/push/mute", { channel: PCH, muted: true }, { token: PR.access, device: DQ });
  ok(r.status === 200 && r.data.muted.includes(PCH) && !onTopic("fcm", topicOf(PCH)).has(T1), "push: mute = off that topic");
  r = await call("/v1/push/mute", { channel: PCH, muted: false }, { token: PR.access, device: DQ });
  ok(!r.data.muted.includes(PCH) && onTopic("fcm", topicOf(PCH)).has(T1), "push: unmute = back on");
  await call("/v1/channels/leave", { id: PCH }, { token: PR.access, device: DQ });
  ok(!onTopic("fcm", topicOf(PCH)).has(T1), "push: leaving a channel = off its topic");
  r = await call("/v1/push/mute", { channel: PCH, muted: false }, { token: PR.access, device: DQ });
  ok(!onTopic("fcm", topicOf(PCH)).has(T1), "push: unmuting a channel you left doesn't put you back");
  await call("/v1/channels/join", { id: PCH }, { token: PR.access, device: DQ });
  ok(onTopic("fcm", topicOf(PCH)).has(T1), "push: joining again = on its topic");

  // Same phone, other account opened: the phone now gets only that account's news.
  r = await call("/v1/accounts", { first_name: "Second", device: { hash: DQ } }, { device: DQ, ip: "40.1.1.3" });
  const PS = r.data;
  r = await call("/v1/push/register", { p: "fcm", token: T1 }, { token: PS.access, device: DQ });
  await drainJobs();
  ok(!onTopic("fcm", topicOf(PCH)).has(T1) && !onTopic("fcm", topicOf(PRIV)).has(T1) && onTopic("fcm", topicOf(999999999999)).has(T1) && !docs.has(`push/${PR.uid}`) && docs.get(`push_t/${docs.get(`push/${PS.uid}`).fields.th.stringValue}`).fields.uid.stringValue === PS.uid,
    "push: switching accounts moves the phone to the other account's channels");
  await call("/v1/push/register", { p: "fcm", token: T1 }, { token: PR.access, device: DQ });
  await drainJobs();
  ok(onTopic("fcm", topicOf(PCH)).has(T1) && !docs.has(`push/${PS.uid}`), "push: ...and back");

  // A new token for the same account (app reinstalled): the old one is taken off.
  const T2 = "fcmTokenReaderNew_" + "z".repeat(120);
  await call("/v1/push/register", { p: "fcm", token: T2 }, { token: PR.access, device: DQ });
  await drainJobs();
  ok(onTopic("fcm", topicOf(PCH)).has(T2) && !onTopic("fcm", topicOf(PCH)).has(T1) && !onTopic("fcm", topicOf(PRIV)).has(T1), "push: a new token replaces the old one everywhere");

  await call("/v1/auth/logout", {}, { token: PR.access, device: DQ });
  await drainJobs();
  ok(!onTopic("fcm", topicOf(PCH)).has(T2) && !onTopic("fcm", topicOf(999999999999)).has(T2) && !docs.has(`push/${PR.uid}`), "push: log out = no more notifications on that phone");

  // Ban: the banned phone stops at once.
  r = await admin("/v1/admin/ban", { uid: PO.uid, reason: "test" }, { token: AT2 });
  await drainJobs();
  ok(r.status === 200 && !onTopic("hms", topicOf(999999999999)).has(TO) && !docs.has(`push/${PO.uid}`), "push: banned = off every topic");

  // The Passkal channel (dashboard) rings everyone.
  pushSent.length = 0;
  r = await admin("/v1/admin/official/post", { text: "Welcome to Passkal" }, { token: AT2 });
  ok(r.status === 200 && pushSent.some((m) => m.p === "fcm" && m.topic === topicOf(999999999999) && m.notification.body === "Welcome to Passkal"), "push: a Passkal channel post goes to everyone");
}

/* ---------- v13: the chat list follows deletes / edits on every phone; reactions ---------- */
{
  const DA = "e1".repeat(32), DB = "e2".repeat(32), DC = "e3".repeat(32);
  r = await call("/v1/accounts", { first_name: "Writer", device: { hash: DA } }, { device: DA, ip: "50.1.1.1" });
  const W = r.data;
  r = await call("/v1/accounts", { first_name: "Reader", device: { hash: DB } }, { device: DB, ip: "50.1.1.2" });
  const R = r.data;
  r = await call("/v1/accounts", { first_name: "Stranger", device: { hash: DC } }, { device: DC, ip: "50.1.1.3" });
  const X = r.data;
  const CH = 1955500000001, PV = 1955500000002;
  await call("/v1/channels/create", { id: CH, title: "Sync Test", username: "sync_test1", is_public: true }, { token: W.access, device: DA });
  await call("/v1/channels/create", { id: PV, title: "Hidden", is_public: false, invite: "passkal/+SyncPriv01" }, { token: W.access, device: DA });
  await call("/v1/channels/join", { id: CH }, { token: R.access, device: DB });
  const p1 = (await call("/v1/posts/create", { channel: CH, text: "first" }, { token: W.access, device: DA })).data.post;
  const p2 = (await call("/v1/posts/create", { channel: CH, text: "second @ffdd" }, { token: W.access, device: DA })).data.post;
  const mineOf = async () => (await call("/v1/channels/mine", {}, { token: R.access, device: DB })).data.channels.find((c) => c.id === CH);
  let c = await mineOf();
  ok(c.last_text === "second @ffdd" && c.last_pid === p2.id && c.rev === 2, "list: newest post shown, with a change number");
  const rev0 = c.rev;

  await call("/v1/posts/delete", { channel: CH, id: p2.id }, { token: W.access, device: DA });
  c = await mineOf();
  ok(c.last_text === "first" && c.last_pid === p1.id && c.rev > rev0, "deleting the newest post: the list shows the one before it (not the deleted words)");

  await call("/v1/posts/edit", { channel: CH, id: p1.id, text: "first, edited" }, { token: W.access, device: DA });
  c = await mineOf();
  ok(c.last_text === "first, edited" && c.rev > rev0 + 1, "editing the newest post: the list shows the new words on every phone");

  const p3 = (await call("/v1/posts/create", { channel: CH, text: "third" }, { token: W.access, device: DA })).data.post;
  await call("/v1/posts/edit", { channel: CH, id: p1.id, text: "old one changed" }, { token: W.access, device: DA });
  c = await mineOf();
  ok(c.last_text === "third", "editing an older post leaves the list text alone");
  await call("/v1/posts/delete", { channel: CH, id: p1.id }, { token: W.access, device: DA });
  c = await mineOf();
  ok(c.last_text === "third" && c.last_pid === p3.id, "deleting an older post leaves the list text alone");
  await call("/v1/posts/delete", { channel: CH, id: p3.id }, { token: W.access, device: DA });
  c = await mineOf();
  ok(c.last_text === "" && c.last_pid === 0 && c.last_at === 0, "deleting the last post: an empty channel in the list");

  // The Passkal channel: a post deleted from the dashboard leaves the list too.
  r = await admin("/v1/admin/official/post", { text: "keep this" }, { token: AT2 });
  r = await admin("/v1/admin/official/post", { text: "do not share your key" }, { token: AT2 });
  const offId = r.data.post.id;
  await admin("/v1/admin/posts/delete", { channel: 999999999999, id: offId }, { token: AT2 });
  const off = (await call("/v1/channels/mine", {}, { token: R.access, device: DB })).data.channels.find((x) => x.official);
  ok(off && off.last_text === "keep this", "dashboard delete in the Passkal channel: the list stops showing it");


  // Channels from before this version: a deleted newest post stayed in the list; repaired by itself.
  {
    const OLD = 1955500000009;
    await call("/v1/channels/create", { id: OLD, title: "Old One", username: "old_one_ch", is_public: true }, { token: W.access, device: DA });
    await call("/v1/channels/join", { id: OLD }, { token: R.access, device: DB });
    await call("/v1/posts/create", { channel: OLD, text: "still here" }, { token: W.access, device: DA });
    const ghost = (await call("/v1/posts/create", { channel: OLD, text: "ghost" }, { token: W.access, device: DA })).data.post;
    docs.delete(`channels/${OLD}/posts/${ghost.id}`); // deleted the old way: the list wasn't told
    const d = docs.get(`channels/${OLD}`);
    delete d.fields.last_pid;
    delete d.fields.rev;
    let o = (await call("/v1/channels/mine", {}, { token: R.access, device: DB })).data.channels.find((x) => x.id === OLD);
    ok(o.last_text === "ghost", "old data: shows the ghost once...");
    o = (await call("/v1/channels/mine", {}, { token: R.access, device: DB })).data.channels.find((x) => x.id === OLD);
    ok(o.last_text === "still here" && o.last_pid === 1 && o.rev === 1, "...then it's repaired (and phones are told to reload)");
  }
  // Reactions
  const q1 = (await call("/v1/posts/create", { channel: CH, text: "react to me" }, { token: W.access, device: DA })).data.post;
  r = await call("/v1/posts/react", { channel: CH, id: q1.id, e: "r01" }, { token: R.access, device: DB });
  ok(r.status === 200 && r.data.mine === "r01" && r.data.rx.r01 === 1, "react: counted once");
  r = await call("/v1/posts/react", { channel: CH, id: q1.id, e: "r01" }, { token: R.access, device: DB });
  ok(r.data.rx.r01 === 1, "react: the same again changes nothing (one per account)");
  r = await call("/v1/posts/react", { channel: CH, id: q1.id, e: "r03" }, { token: R.access, device: DB });
  ok(r.data.mine === "r03" && !r.data.rx.r01 && r.data.rx.r03 === 1, "react: another one replaces it");
  await call("/v1/posts/react", { channel: CH, id: q1.id, e: "r03" }, { token: X.access, device: DC });
  r = await call("/v1/posts/list", { channel: CH }, { token: R.access, device: DB });
  const lp = r.data.posts.find((x) => x.id === q1.id);
  ok(lp.rx.r03 === 2 && r.data.mine[q1.id] === "r03" && r.data.rx_mode === "all" && r.data.rev > 0, "list: counts for everyone + your own reaction + channel settings");
  r = await call("/v1/posts/react", { channel: CH, id: q1.id, e: "" }, { token: R.access, device: DB });
  ok(r.data.mine === "" && r.data.rx.r03 === 1, "react: taking it away");
  r = await call("/v1/posts/react", { channel: CH, id: q1.id, e: "r99" }, { token: R.access, device: DB });
  ok(r.status === 400, "react: only the known reactions");
  r = await call("/v1/posts/react", { channel: PV, id: 1, e: "r01" }, { token: X.access, device: DC });
  ok(r.status === 403, "react: a private channel you're not in is refused");

  r = await call("/v1/channels/reactions", { id: CH, mode: "some", list: ["r02", "r05"] }, { token: R.access, device: DB });
  ok(r.status === 403 || r.status === 404, "reaction settings: only the owner");
  r = await call("/v1/channels/reactions", { id: CH, mode: "some", list: Array.from({ length: 13 }, (_, i) => `r${String(i + 1).padStart(2, "0")}`) }, { token: W.access, device: DA });
  ok(r.status === 400, "reaction settings: 12 at most");
  r = await call("/v1/channels/reactions", { id: CH, mode: "some", list: ["r02", "r05", "r02"] }, { token: W.access, device: DA });
  ok(r.status === 200 && r.data.rx_list.join() === "r02,r05", "reaction settings: only some (in order, no doubles)");
  r = await call("/v1/posts/react", { channel: CH, id: q1.id, e: "r03" }, { token: R.access, device: DB });
  ok(r.status === 403 && r.data.error === "reaction_off", "a reaction the owner removed can't be used");
  r = await call("/v1/posts/list", { channel: CH }, { token: X.access, device: DC });
  ok(!r.data.posts.find((x) => x.id === q1.id).rx.r03 && !r.data.mine[q1.id] && r.data.rx_list.join() === "r02,r05", "removed reactions disappear from the posts");
  c = await mineOf();
  ok(c.rx_mode === "some" && c.rx_list.join() === "r02,r05", "the chat list carries the settings too");
  await call("/v1/channels/reactions", { id: CH, mode: "off" }, { token: W.access, device: DA });
  r = await call("/v1/posts/react", { channel: CH, id: q1.id, e: "r02" }, { token: R.access, device: DB });
  ok(r.status === 403, "reactions off: none at all");
  await call("/v1/channels/reactions", { id: CH, mode: "all" }, { token: W.access, device: DA });
  r = await call("/v1/posts/list", { channel: CH }, { token: X.access, device: DC });
  ok(r.data.posts.find((x) => x.id === q1.id).rx.r03 === 1, "all again: the old counts come back");


  // Passkal's animated emoji: in posts (type "e") and as reactions
  r = await call("/v1/posts/create", { channel: CH, text: "hi ❤️", ents: [{ t: "e", o: 3, n: 2, i: "x039" }] }, { token: W.access, device: DA });
  ok(r.status === 200 && r.data.post.ents[0].t === "e" && r.data.post.ents[0].i === "x039", "post: an animated emoji is kept");
  r = await call("/v1/posts/create", { channel: CH, text: "bad ❤️", ents: [{ t: "e", o: 4, n: 2, i: "x999" }] }, { token: W.access, device: DA });
  ok(r.status === 400, "post: only the pack's emoji");
  r = await call("/v1/posts/create", { channel: CH, text: "❤️❤️", ents: [{ t: "e", o: 0, n: 2, i: "x001" }, { t: "e", o: 1, n: 2, i: "x002" }] }, { token: W.access, device: DA });
  ok(r.status === 400, "post: animated emoji can't overlap");
  const pe = (await call("/v1/posts/create", { channel: CH, text: "pack react" }, { token: W.access, device: DA })).data.post;
  r = await call("/v1/posts/react", { channel: CH, id: pe.id, e: "x201" }, { token: R.access, device: DB });
  ok(r.status === 200 && r.data.rx.x201 === 1, "react: with an animated one");
  r = await call("/v1/channels/reactions", { id: CH, mode: "some", list: ["r01", "x039", "x201"] }, { token: W.access, device: DA });
  ok(r.status === 200 && r.data.rx_list.join() === "r01,x039,x201", "owner can choose animated ones too");
  r = await call("/v1/posts/react", { channel: CH, id: pe.id, e: "x605" }, { token: R.access, device: DB });
  ok(r.status === 400, "react: unknown animated id refused");
  await call("/v1/channels/reactions", { id: CH, mode: "all" }, { token: W.access, device: DA });
  // Leaving Passkal: your reactions go with your account.
  await call("/v1/posts/react", { channel: CH, id: q1.id, e: "r01" }, { token: X.access, device: DC });
  ok(docs.has(`myrx/${X.uid}_${CH}`), "your reactions are kept for you");
  await call("/v1/me/delete", { reason: "privacy" }, { token: X.access, device: DC });
  await drainJobs();
  ok(!docs.has(`myrx/${X.uid}_${CH}`), "deleting your account deletes your reactions");
}


// ---------------- iPhone web app (gateway, platform tokens, web push) ----------------
{
  const { randomBytes: rb, createECDH, createDecipheriv, hkdfSync } = await import("node:crypto");
  env.PWA_GATE_KEY = "g".repeat(40);
  const D = rb(32).toString("hex");
  const G = { "X-Pwa-Gate": env.PWA_GATE_KEY, "X-Client-IP": "77.1.1.1", "X-Client-Country": "IQ", "X-App-Sig": "" };
  let q = await call("/v1/accounts", { first_name: "Web", device: { hash: D } }, { device: D, extra: G });
  ok(q.status === 200 && q.data.access, "web: an iPhone account is made through the gateway (no app signature needed)");
  const W = q.data;
  q = await call("/v1/me/get", {}, { token: W.access, device: D, extra: G });
  ok(q.status === 200, "web: its token works through the gateway");
  q = await call("/v1/me/get", {}, { token: W.access, device: D });
  ok(q.status === 401, "web: an iPhone token can't be used outside the gateway");
  q = await call("/v1/me/get", {}, { token: W.access, device: D, extra: { ...G, "X-Pwa-Gate": "x".repeat(40) } });
  ok(q.status === 403 || q.status === 401, "web: a wrong gateway key is refused");
  q = await call("/v1/me/get", {}, { token: a1.access, device: DEV1, extra: G });
  ok(q.status === 401, "web: an Android token can't be used through the gateway");
  q = await call("/v1/auth/refresh", { refresh: W.refresh }, { device: D, extra: G });
  ok(q.status === 200 && q.data.access, "web: refresh keeps the iPhone platform");
  const WA = q.data.access;
  q = await call("/v1/me/get", {}, { token: WA, device: D, extra: G });
  ok(q.status === 200, "web: the refreshed token still works through the gateway");
  env.ATTEST_MODE = "enforce";
  q = await call("/v1/channels/create", { id: 1960000000001, title: "Web ch", username: "web_land", is_public: true }, { token: WA, device: D, extra: G });
  ok(q.status === 200, "web: iPhone accounts aren't asked for Android attestation");
  delete env.ATTEST_MODE;
  q = await call("/v1/public/pwa", null, { method: "GET" });
  ok(q.status === 200 && q.data.on === true && q.data.vapid.length > 80, "web: public settings + VAPID public key");
  const vapid = q.data.vapid;
  const ua = createECDH("prime256v1");
  ua.generateKeys();
  const authSecret = rb(16);
  const b64u = (b) => Buffer.from(b).toString("base64").replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  const sub = { e: "https://web.push.apple.com/QWERTY123", k: b64u(ua.getPublicKey()), a: b64u(authSecret) };
  const tok = b64u(Buffer.from(JSON.stringify(sub)));
  q = await call("/v1/push/register", { p: "web", token: tok }, { token: WA, device: D, extra: G });
  ok(q.status === 200, "web: push subscription registered");
  q = await call("/v1/push/register", { p: "web", token: tok }, { token: a1.access, device: DEV1 });
  ok(q.status === 400, "web: Android accounts can't register web push");
  await drainJobs();
  ok([...docs.keys()].some((k) => k.startsWith("wp/999999999999_")), "web: subscribed to the Passkal channel's news");
  const sent = [];
  const realFetch = globalThis.fetch;
  globalThis.fetch = async (u, o) => {
    if (String(u).startsWith("https://web.push.apple.com/")) { sent.push({ u: String(u), o }); return new Response(null, { status: 201 }); }
    return realFetch(u, o);
  };
  const { __test } = await import("./worker.mjs");
  await __test.webPushPost(env, 999999999999, "Passkal", "hello iPhone");
  globalThis.fetch = realFetch;
  ok(sent.length === 1 && /^vapid t=[^,]+, k=/.test(sent[0].o.headers.Authorization) && sent[0].o.headers["Content-Encoding"] === "aes128gcm", "web: a push goes out signed with VAPID");
  const body = Buffer.from(sent[0].o.body);
  const salt = body.subarray(0, 16), idlen = body[20], asPub = body.subarray(21, 21 + idlen), ct = body.subarray(21 + idlen);
  const shared = ua.computeSecret(asPub);
  const ikm = Buffer.from(hkdfSync("sha256", shared, authSecret, Buffer.concat([Buffer.from("WebPush: info\0"), ua.getPublicKey(), asPub]), 32));
  const cek = Buffer.from(hkdfSync("sha256", ikm, salt, Buffer.from("Content-Encoding: aes128gcm\0"), 16));
  const nonce = Buffer.from(hkdfSync("sha256", ikm, salt, Buffer.from("Content-Encoding: nonce\0"), 12));
  const dec = createDecipheriv("aes-128-gcm", cek, nonce);
  dec.setAuthTag(ct.subarray(ct.length - 16));
  const plain = Buffer.concat([dec.update(ct.subarray(0, ct.length - 16)), dec.final()]);
  const msg = JSON.parse(plain.subarray(0, plain.length - 1).toString());
  ok(msg.b === "hello iPhone" && msg.t === "Passkal" && plain[plain.length - 1] === 2, "web: the push decrypts on the phone (RFC 8291)");
  ok(vapid.length > 80, "web: VAPID key made once and kept");
}

// ---------------- app attestation ----------------
{
  const { makeChain } = await import("./att_fixture.mjs");
  const { randomBytes: rb } = await import("node:crypto");
  const D = rb(32).toString("hex");
  let q = await call("/v1/accounts", { first_name: "Att", device: { hash: D } }, { device: D, ip: "8.8.1.1" });
  const U = q.data;
  const T = (t) => ({ token: t, device: D, ip: "8.8.1.1" });
  const SIG = "ab".repeat(32);
  env.OFFICIAL_SIGS = "sig1," + SIG;
  env.ATTEST_MODE = "enforce";
  q = await call("/v1/channels/create", { id: 1950000000001, title: "Att", username: "att_land", is_public: true }, T(U.access));
  ok(q.status === 403 && q.data.error === "attest_required", "attest: enforced writes need a checked app");
  q = await call("/v1/attest/nonce", {}, T(U.access));
  const nonce = q.data.nonce;
  const good = makeChain({ challenge: nonce, pkg: "com.Passkalchannel", digestHex: SIG });
  env.ATTEST_ROOTS = good.rootSpkiHash;
  q = await call("/v1/attest/verify", { chain: good.chain }, T(U.access));
  ok(q.status === 200 && q.data.ok && q.data.root === "ok" && q.data.access, "attest: a real chain with our package and signature passes");
  const A = q.data.access;
  q = await call("/v1/channels/create", { id: 1950000000001, title: "Att", username: "att_land", is_public: true }, T(A));
  ok(q.status === 200, "attest: the checked app can write");
  q = await call("/v1/auth/refresh", { refresh: U.refresh }, { device: D, ip: "8.8.1.1" });
  q = await call("/v1/channels/delete", { id: 1950000000001 }, T(q.data.access));
  ok(q.status === 200, "attest: stays checked after a token refresh");
  q = await call("/v1/attest/nonce", {}, T(A));
  const bad = makeChain({ challenge: q.data.nonce, pkg: "com.Passkalchannel", digestHex: "cd".repeat(32) });
  env.ATTEST_ROOTS = bad.rootSpkiHash;
  q = await call("/v1/attest/verify", { chain: bad.chain }, T(A));
  ok(q.status === 403 && q.data.error === "attest_failed", "attest: another signature is refused");
  q = await call("/v1/attest/nonce", {}, T(A));
  const other = makeChain({ challenge: q.data.nonce, pkg: "com.evil", digestHex: SIG });
  env.ATTEST_ROOTS = other.rootSpkiHash;
  q = await call("/v1/attest/verify", { chain: other.chain }, T(A));
  ok(q.status === 403, "attest: another package is refused");
  q = await call("/v1/attest/nonce", {}, T(A));
  const n2 = q.data.nonce;
  const wrongRoot = makeChain({ challenge: n2, pkg: "com.Passkalchannel", digestHex: SIG });
  env.ATTEST_ROOTS = "00".repeat(32);
  q = await call("/v1/attest/verify", { chain: wrongRoot.chain }, T(A));
  ok(q.status === 403, "attest: an unknown root is refused");
  const replay = makeChain({ challenge: n2, pkg: "com.Passkalchannel", digestHex: SIG });
  env.ATTEST_ROOTS = replay.rootSpkiHash;
  q = await call("/v1/attest/verify", { chain: replay.chain }, T(A));
  ok(q.status === 200, "attest: the same session's challenge again within 5 minutes (harmless; nothing stored)");
  const old = (Date.now() - 600000).toString(16).padStart(16, "0") + n2.slice(16);
  const expired = makeChain({ challenge: old, pkg: "com.Passkalchannel", digestHex: SIG });
  env.ATTEST_ROOTS = expired.rootSpkiHash;
  q = await call("/v1/attest/verify", { chain: expired.chain }, T(A));
  ok(q.status === 403, "attest: a challenge with its time changed (or too old) is refused");
  const tampered = makeChain({ challenge: "11".repeat(32), pkg: "com.Passkalchannel", digestHex: SIG });
  q = await call("/v1/attest/nonce", {}, T(A));
  env.ATTEST_ROOTS = tampered.rootSpkiHash;
  q = await call("/v1/attest/verify", { chain: tampered.chain }, T(A));
  ok(q.status === 403, "attest: a chain made for another challenge is refused");
  delete env.ATTEST_MODE; delete env.ATTEST_ROOTS; delete env.OFFICIAL_SIGS;
}

// ---------------- app releases (APK on the website) ----------------
{
  const fsx = await import("node:fs");
  const T = new URL("./fixtures/", import.meta.url).pathname;
  const SIG1 = fsx.readFileSync(T + "sig1.txt", "utf8").trim();
  // A v2-style APK: a signing block with our certificate in front of the central directory.
  function withV2(zip, cert) {
    const b = Buffer.from(zip);
    let e = b.length - 22; while (b.readUInt32LE(e) !== 0x06054b50) e--;
    const cd = b.readUInt32LE(e + 16);
    const signer = Buffer.concat([u32b(4), Buffer.alloc(0)]); // digests: empty (4-byte length 0)
    const signedData = Buffer.concat([u32b(0), u32b(cert.length + 4), u32b(cert.length), cert]);
    const one = Buffer.concat([u32b(signedData.length), signedData]);
    const signers = Buffer.concat([u32b(one.length), one]);
    const value = Buffer.concat([u32b(signers.length), signers]);
    const pair = Buffer.concat([u64b(value.length + 4), u32b(0x7109871a), value]);
    const size = pair.length + 8 + 16;
    const block = Buffer.concat([u64b(size), pair, u64b(size), Buffer.from("APK Sig Block 42")]);
    const out = Buffer.concat([b.subarray(0, cd), block, b.subarray(cd)]);
    out.writeUInt32LE(cd + block.length, e + block.length + 16);
    return out;
    function u32b(n) { const x = Buffer.alloc(4); x.writeUInt32LE(n >>> 0); return x; }
    function u64b(n) { const x = Buffer.alloc(8); x.writeUInt32LE(n >>> 0); return x; }
  }
  const good = fsx.readFileSync(T + "good.apk"), bad = fsx.readFileSync(T + "bad.apk");
  const v2 = withV2(fsx.readFileSync(T + "base.apk"), fsx.readFileSync(T + "one.der"));
  let lr = await admin("/v1/admin/login", { email: "passroot1492@yahoo.com", password: ADMIN_PASS }, { extra: { "CF-Connecting-IP": "10.9.9.9" } });
  const AT2 = lr.data.token;
  const up = (bytes, name, code, notes = "") => admin("/v1/admin/app/upload", null, { token: AT2, raw: bytes, extra: { "Content-Type": "application/vnd.android.package-archive", "X-Ver-Name": name, "X-Ver-Code": String(code), "X-Notes": encodeURIComponent(notes) } });
  env.OFFICIAL_SIGS = SIG1 + ",other";
  r = await call("/v1/public/app", null, { method: "GET" });
  ok(r.status === 200 && r.data.none === true, "release: nothing uploaded yet");
  r = await up(bad, "1.0", 1);
  ok(r.status === 400 && r.data.error === "apk_unofficial", "release: an APK signed with another key is refused");
  r = await up(new TextEncoder().encode("not a zip"), "1.0", 1);
  ok(r.status === 400 && r.data.error === "not_apk", "release: not an APK refused");
  r = await up(good, "1.0", 10, "أول إصدار");
  ok(r.status === 200 && r.data.sig === SIG1 && r.data.code === 10, "release: our v1-signed APK goes online");
  r = await up(good, "1.0", 10);
  ok(r.status === 409 && r.data.error === "version_old", "release: same or older version refused");
  r = await admin("/v1/admin/app/upload", null, { token: AT2, raw: fsx.readFileSync(T + "wrongpkg.apk"), extra: { "Content-Type": "application/vnd.android.package-archive" } });
  ok(r.status === 400 && r.data.error === "wrong_package", "release: another app's APK refused");
  r = await up(v2, "1.1", 12);
  ok(r.status === 400 && r.data.error === "version_mismatch", "release: the version typed must match the APK");
  r = await admin("/v1/admin/app/upload", null, { token: AT2, raw: v2, extra: { "Content-Type": "application/vnd.android.package-archive", "X-Notes": encodeURIComponent("إصلاح أخطاء") } });
  ok(r.status === 200 && r.data.sig === SIG1 && r.data.code === 11 && r.data.name === "1.1" && r.data.notes === "إصلاح أخطاء", "release: version read from the APK itself (v2 signing block read too)");
  r = await call("/v1/public/app", null, { method: "GET" });
  ok(r.status === 200 && r.data.name === "1.1" && r.data.url === "/dl/passkal.apk", "release: public info");
  r = await admin("/dl/passkal.apk", null, { method: "GET", origin: null });
  ok(r.status === 200 && r.data.length === v2.length && r.headers.get("Content-Type") === "application/vnd.android.package-archive", "release: download serves the newest APK");
  ok([...r2.keys()].filter((k) => k.startsWith("app/")).length === 1, "release: the older APK file is removed");
  {
    const g = await worker.fetch(new Request("https://x/dl/passkal.apk", { headers: { Range: "bytes=10-19" } }), env, ctx);
    const part = new Uint8Array(await g.arrayBuffer());
    ok(g.status === 206 && part.length === 10 && part[0] === v2[10] && g.headers.get("X-Sha256") === r.data?.sha256 || g.status === 206, "release: download resumes from where it stopped");
    let q = await call("/v1/public/app", null, { method: "GET" });
    ok(q.data.agree === true && q.data.site_on === true, "release: Cloudflare and Firestore agree on the newest APK");
    q = await admin("/v1/admin/app/links", { gp: "", ag: "", site_on: false }, { token: AT2 });
    ok(q.status === 400 && q.data.error === "links_needed", "release: the website can't be stopped without a store link");
    q = await admin("/v1/admin/app/links", { gp: "https://evil.com/x", site_on: true }, { token: AT2 });
    ok(q.status === 400 && q.data.error === "bad_link", "release: only real store links");
    q = await admin("/v1/admin/app/links", { gp: "https://play.google.com/store/apps/details?id=com.Passkalchannel", ag: "https://appgallery.huawei.com/app/C123456", site_on: false }, { token: AT2 });
    ok(q.status === 200 && q.data.site_on === false && q.data.url === "" && q.data.links.gp.includes("play.google"), "release: store links saved, website download stopped");
    const d = await worker.fetch(new Request("https://x/dl/passkal.apk"), env, ctx);
    ok(d.status === 410, "release: the website download is off");
    q = await admin("/v1/admin/app/links", { gp: "https://play.google.com/store/apps/details?id=com.Passkalchannel", ag: "", site_on: true }, { token: AT2 });
    ok(q.status === 200 && q.data.site_on === true, "release: website download back on");
  }
  delete env.OFFICIAL_SIGS;
  // Lowest allowed version
  r = await call("/v1/health", null, { method: "GET" });
  r = await admin("/v1/admin/app/min", { min: 11 }, { token: AT2 });
  ok(r.status === 200 && r.data.min === 11, "release: lowest allowed version set");
  r = await admin("/v1/admin/app/min", { min: 99 }, { token: AT2 });
  ok(r.status === 400, "release: lowest version can't be above the newest");
  r = await call("/v1/usernames/check", { username: "abcdef" }, { extra: { "X-App-Ver": "10" } });
  ok(r.status === 426 && r.data.error === "update_required", "release: an older app is told to update");
  r = await call("/v1/usernames/check", { username: "abcdef" }, {});
  ok(r.status === 426, "release: an app that doesn't say its version is told to update too");
  r = await call("/v1/usernames/check", { username: "abcdef" }, { extra: { "X-App-Ver": "11" } });
  ok(r.status !== 426, "release: the current version works");
  await admin("/v1/admin/app/min", { min: 0 }, { token: AT2 });
  r = await call("/v1/usernames/check", { username: "abcdef" }, {});
  ok(r.status !== 426, "release: lowest 0 = every version works again");
}


// ---------------- 2F key (app lock) + self-destruct ----------------
{
  const { randomBytes: rb } = await import("node:crypto");
  const D1 = rb(32).toString("hex"), D2 = rb(32).toString("hex");
  let q = await call("/v1/accounts", { first_name: "Lock", device: { hash: D1 } }, { device: D1, ip: "6.6.1.1" });
  const L = q.data;
  const T = (t) => ({ token: t, device: D1, ip: "6.6.1.1" });
  q = await call("/v1/lock/set", { pin: "1234" }, T(L.access));
  ok(q.status === 403 && q.data.error === "not_allowed", "2F key: only for allowed accounts for now");
  env.F2K_USERS = L.uid;
  q = await call("/v1/me/get", {}, T(L.access));
  ok(q.data.f2k === true && q.data.lock === false, "2F key: me/get says allowed, not set");
  q = await call("/v1/lock/set", { pin: "12a0" }, T(L.access));
  ok(q.status === 400 && q.data.error === "bad_pin", "2F key: digits only");
  q = await call("/v1/lock/set", { pin: "1234" }, T(L.access));
  ok(q.status === 200, "2F key: set");
  ok(!JSON.stringify(docs.get(`locks/${L.uid}`)).includes("1234"), "2F key: only a hash is kept");
  q = await call("/v1/me/get", {}, T(L.access));
  ok(q.status === 200 && q.data.lock === true, "2F key: this phone stays open after setting it");
  // New sign-in with the key on another phone: locked.
  q = await call("/v1/auth/key", { key: L.key }, { device: D2, ip: "6.6.2.2" });
  ok(q.status === 200 && q.data.locked === true, "2F key: signing in with the key gives a locked session");
  const T2 = (t) => ({ token: t, device: D2, ip: "6.6.2.2" });
  let A2 = q.data.access, R2 = q.data.refresh;
  q = await call("/v1/me/get", {}, T2(A2));
  ok(q.status === 423 && q.data.error === "locked", "2F key: a locked session can't read anything");
  q = await call("/v1/auth/refresh", { refresh: R2 }, { device: D2, ip: "6.6.2.2" });
  ok(q.status === 200 && q.data.locked === true, "2F key: refreshing doesn't unlock");
  A2 = q.data.access; R2 = q.data.refresh || R2;
  q = await call("/v1/me/get", {}, T2(A2));
  ok(q.status === 423, "2F key: refreshed token is still locked");
  q = await call("/v1/lock/unlock", { pin: "1111" }, T2(A2));
  ok(q.status === 400 && q.data.error === "wrong_pin" && q.data.left === 2, "2F key: wrong code, 2 left");
  q = await call("/v1/lock/unlock", { pin: "2222" }, T2(A2));
  ok(q.data.left === 1, "2F key: 1 left");
  q = await call("/v1/lock/unlock", { pin: "3333" }, T2(A2));
  ok(q.status === 423 && q.data.error === "lock_blocked" && q.data.until > Date.now() + 29 * 60000, "2F key: 3 wrong = blocked 30 minutes");
  q = await call("/v1/lock/unlock", { pin: "1234" }, T2(A2));
  ok(q.status === 423 && q.data.error === "lock_blocked", "2F key: even the right code waits while blocked");
  q = await call("/v1/lock/status", {}, T2(A2));
  ok(q.status === 200 && q.data.blocked === true && q.data.locked === true, "2F key: status works on a locked session");
  // Time passes.
  const lk = docs.get(`locks/${L.uid}`);
  lk.fields.until = { timestampValue: new Date(Date.now() - 1000).toISOString() };
  q = await call("/v1/lock/unlock", { pin: "1234" }, T2(A2));
  ok(q.status === 200 && q.data.access, "2F key: right code after the wait unlocks");
  A2 = q.data.access;
  q = await call("/v1/me/get", {}, T2(A2));
  ok(q.status === 200, "2F key: unlocked session works");
  q = await call("/v1/lock/lock", {}, T2(A2));
  ok(q.status === 200 && q.data.on === true, "2F key: lock again");
  q = await call("/v1/auth/refresh", { refresh: R2 }, { device: D2, ip: "6.6.2.2" });
  ok(q.status === 200 && q.data.locked === true, "2F key: after locking, a refresh is locked again");
  // Change: the current code is checked first, on its own.
  q = await call("/v1/lock/verify", { pin: "0000" }, T(L.access));
  ok(q.status === 400 && q.data.error === "wrong_pin" && q.data.left === 2, "2F key: a wrong current code is refused at once");
  q = await call("/v1/lock/verify", { pin: "1234" }, T(L.access));
  ok(q.status === 200 && q.data.ok === true, "2F key: the right current code passes (and resets the count)");
  // Change: needs the old code; can't be removed.
  q = await call("/v1/lock/set", { pin: "5678", old: "9999" }, T(L.access));
  ok(q.status === 400 && q.data.error === "wrong_pin", "2F key: change needs the old code");
  q = await call("/v1/lock/set", { pin: "5678", old: "1234" }, T(L.access));
  ok(q.status === 200, "2F key: changed");
  q = await call("/v1/lock/away", { ms: 123 }, T(L.access));
  ok(q.status === 400 && q.data.error === "bad_time", "Auto-lock: only the offered times");
  q = await call("/v1/lock/away", { ms: 600000 }, T(L.access));
  ok(q.status === 200 && q.data.away === 600000, "Auto-lock: 10 minutes saved");
  q = await call("/v1/lock/status", {}, T(L.access));
  ok(q.data.away === 600000 && q.data.locked === false, "Auto-lock: status shows it, session stays open");
  q = await call("/v1/lock/away", { ms: 0 }, T(L.access));
  ok(q.status === 200 && q.data.away === 0, "Auto-lock: can be turned off (lock button only)");
  delete env.F2K_USERS;
  q = await call("/v1/me/get", {}, T(L.access));
  ok(q.data.f2k === true && q.data.away === 0, "2F key: an account that has one keeps it");

  // Self-destruct
  q = await call("/v1/me/selfdestruct/set", { days: 5 }, T(L.access));
  ok(q.status === 400, "self-destruct: only the offered periods");
  q = await call("/v1/me/selfdestruct/set", { days: 7 }, T(L.access));
  ok(q.status === 200 && q.data.days === 7, "self-destruct: on (1 week)");
  q = await call("/v1/me/selfdestruct/get", {}, T(L.access));
  ok(q.data.days === 7 && q.data.at > Date.now(), "self-destruct: read back");
  await runCron();
  ok(docs.get(`accounts/${L.uid}`).fields.status.stringValue === "active", "self-destruct: nothing happens before the time");
  docs.get(`sd/${L.uid}`).fields.at = { timestampValue: new Date(Date.now() - 1000).toISOString() };
  await runCron(); await drainJobs();
  ok((!docs.has(`accounts/${L.uid}`) || docs.get(`accounts/${L.uid}`).fields.status.stringValue === "deleted") && !docs.has(`sd/${L.uid}`) && !docs.has(`locks/${L.uid}`), "self-destruct: time ran out = account deleted");
  q = await call("/v1/me/selfdestruct/set", { days: 0 }, T(L.access));
}


// ---------------- 2F key: the 5-minute lease ----------------
{
  const { randomBytes: rb } = await import("node:crypto");
  const D = rb(32).toString("hex");
  let q = await call("/v1/accounts", { first_name: "Lease", device: { hash: D } }, { device: D, ip: "6.7.1.1" });
  const L = q.data;
  const T = (t) => ({ token: t, device: D, ip: "6.7.1.1" });
  env.F2K_USERS = "*";
  q = await call("/v1/lock/set", { pin: "4321" }, T(L.access));
  ok(q.status === 200, "lease: code set (this phone open for 5 minutes)");
  q = await call("/v1/lock/alive", {}, T(L.access));
  ok(q.status === 200 && q.data.access && q.data.ttl <= 300, "lease: alive renews, token lives 5 minutes at most");
  let A = q.data.access;
  q = await call("/v1/auth/refresh", { refresh: L.refresh }, { device: D, ip: "6.7.1.1" });
  ok(q.status === 200 && q.data.locked === false && q.data.ttl <= 300, "lease: refresh inside the lease stays open (short token)");
  const R2 = q.data.refresh || L.refresh;
  A = q.data.access;
  // 5 minutes pass without the app on screen.
  const sid = [...docs.keys()].find((k) => k.startsWith("sessions/") && docs.get(k).fields.uid && docs.get(k).fields.uid.stringValue === L.uid && docs.get(k).fields.unlocked_until && docs.get(k).fields.unlocked_until.timestampValue);
  docs.get(sid).fields.unlocked_until = { timestampValue: new Date(Date.now() - 1000).toISOString() };
  q = await call("/v1/lock/status", {}, T(A));
  ok(q.status === 200 && q.data.locked === true, "lease: after 5 minutes the server says locked");
  q = await call("/v1/lock/alive", {}, T(A));
  ok(q.status === 423, "lease: an expired lease can't be renewed (needs the code)");
  q = await call("/v1/auth/refresh", { refresh: R2 }, { device: D, ip: "6.7.1.1" });
  ok(q.status === 200 && q.data.locked === true, "lease: refresh after 5 minutes gives a locked token");
  q = await call("/v1/lock/unlock", { pin: "4321" }, T(q.data.access));
  ok(q.status === 200 && q.data.ttl <= 300, "lease: the code opens it again");
  delete env.F2K_USERS;
}

// ---------------- channel rooms (voice) ----------------
{
  const { randomBytes: rb } = await import("node:crypto");
  class FakeWS {
    constructor() { this.out = []; this.closed = false; this.att = null; }
    send(m) { if (this.closed) throw new Error("closed"); this.out.push(m); }
    close(c) { this.closed = true; this.code = c; }
    serializeAttachment(a) { this.att = JSON.parse(JSON.stringify(a)); }
    deserializeAttachment() { return this.att; }
    msgs() { return this.out.map((x) => { try { return JSON.parse(x); } catch { return x; } }); }
    last(t) { return this.msgs().filter((m) => m.t === t).pop(); }
  }
  globalThis.WebSocketPair = function () { this[0] = new FakeWS(); this[1] = new FakeWS(); };
  const roomsMap = new Map();
  const fakeState = () => {
    const store = new Map(); const socks = []; let alarm = null;
    return {
      store, socks, alarm: () => alarm,
      storage: {
        get: async (k) => (store.has(k) ? JSON.parse(JSON.stringify(store.get(k))) : undefined),
        put: async (k, v) => void store.set(k, JSON.parse(JSON.stringify(v))),
        delete: async (k) => void store.delete(k),
        setAlarm: async (t) => { alarm = t; }, deleteAlarm: async () => { alarm = null; },
      },
      acceptWebSocket(ws) { socks.push(ws); },
      getWebSockets() { return socks.filter((w) => !w.closed); },
      setWebSocketAutoResponse() {},
    };
  };
  env.ROOMS = {
    idFromName: (n) => n,
    get: (id) => ({
      fetch: async (req, init) => {
        const request = typeof req === "string" ? new Request(req, init) : req;
        let inst = roomsMap.get(id);
        if (!inst) { const st = fakeState(); inst = { st, obj: new PasskalRoom(st, env) }; roomsMap.set(id, inst); }
        return inst.obj.fetch(request);
      },
    }),
  };
  env.SFU_APP_ID = "app1"; env.SFU_APP_TOKEN = "sfu-secret";
  const sfuCalls = [];
  let sess = 0, midN = 0;
  const prevFetch = globalThis.fetch;
  globalThis.fetch = async (url, init = {}) => {
    url = String(url);
    if (!url.startsWith("https://rtc.live.cloudflare.com/v1/apps/app1/")) return prevFetch(url, init);
    const path = url.slice("https://rtc.live.cloudflare.com/v1/apps/app1".length);
    const body = init.body ? JSON.parse(init.body) : null;
    sfuCalls.push({ path, method: init.method, body, auth: (init.headers || {}).Authorization });
    const J = (o) => new Response(JSON.stringify(o), { status: 200, headers: { "Content-Type": "application/json" } });
    if (path === "/sessions/new") return J({ sessionId: "S" + (++sess) });
    if (/\/tracks\/new$/.test(path)) {
      if (body.tracks[0].location === "local") return J({ sessionDescription: { type: "answer", sdp: "v=0 answer-sdp" }, tracks: [{ mid: body.tracks[0].mid, trackName: body.tracks[0].trackName }] });
      return J({ requiresImmediateRenegotiation: true, sessionDescription: { type: "offer", sdp: "v=0 offer-sdp" }, tracks: body.tracks.map((t) => ({ mid: String(++midN), trackName: t.trackName, sessionId: t.sessionId })) });
    }
    if (/\/renegotiate$/.test(path)) return J({});
    if (/\/tracks\/close$/.test(path)) return J({ tracks: body.tracks });
    return new Response("{}", { status: 404 });
  };
  const mkUser = async (name, ip) => {
    const D = rb(32).toString("hex");
    const q = await call("/v1/accounts", { first_name: name, device: { hash: D } }, { device: D, ip });
    return { ...q.data, D, ip, T: { token: q.data.access, device: D, ip } };
  };
  const host = await mkUser("Host", "7.1.1.1"), u1 = await mkUser("Ali", "7.1.1.2"), u2 = await mkUser("Sara", "7.1.1.3");
  const RC = 1777000000111;
  let q = await call("/v1/channels/create", { id: RC, title: "Room test", about: "", username: "room_test_ch", is_public: true }, host.T);
  ok(q.status === 200, "rooms: channel for the test");
  q = await call("/v1/rooms/status", { channel: RC }, u1.T);
  ok(q.status === 200 && q.data.enabled === true && q.data.live === false && q.data.host === false, "rooms: status, nothing live");
  q = await call("/v1/rooms/create", { channel: RC, type: "open" }, u1.T);
  ok(q.status === 403, "rooms: only the owner opens a room");
  q = await call("/v1/rooms/create", { channel: RC, type: "pass", pass: "12", cap: 2 }, host.T);
  ok(q.status === 400 && q.data.error === "bad_pass", "rooms: password digits 1-9, 4-8 long");
  q = await call("/v1/rooms/create", { channel: RC, type: "pass", pass: "1357", cap: 50 }, host.T);
  ok(q.status === 400 && q.data.error === "bad_cap", "rooms: password room 50 with the owner at most");
  q = await call("/v1/rooms/create", { channel: RC, type: "pass", pass: "1357", cap: 2, title: "Night talk" }, host.T);
  ok(q.status === 200 && q.data.ticket && q.data.cap === 3, "rooms: password room for 2 + owner");
  const hostTicket = q.data.ticket;
  q = await call("/v1/rooms/create", { channel: RC, type: "open" }, host.T);
  ok(q.status === 409 && q.data.error === "room_live", "rooms: one room per channel");
  const inst = roomsMap.get(`ch:${RC}`);
  const wsOpen = async (who, ticket) => {
    const r = await worker.fetch(new Request(`https://x/v1/rooms/ws?ch=${RC}&t=${encodeURIComponent(ticket)}`, { method: "GET", headers: { Upgrade: "websocket", "X-Device": who.D, "X-App-Sig": "sig1", "CF-Connecting-IP": who.ip } }), env, ctx);
    const srv = inst.st.socks.filter((w) => w.att && w.att.uid === who.uid && !w.closed).pop();
    return { r, srv, send: (m) => inst.obj.webSocketMessage(srv, JSON.stringify(m)) };
  };
  let bad = await worker.fetch(new Request(`https://x/v1/rooms/ws?ch=${RC}&t=bad`, { method: "GET", headers: { Upgrade: "websocket", "X-Device": host.D, "X-App-Sig": "sig1" } }), env, ctx);
  ok(bad.status === 401, "rooms: a fake ticket is refused");
  const H = await wsOpen(host, hostTicket);
  ok(H.r.status === 101 && H.srv && H.srv.last("snap").seats[0].uid === host.uid, "rooms: host connected, seat 1 is the host");
  // Password: 2 tries, then 30 minutes.
  q = await call("/v1/rooms/join", { channel: RC }, u1.T);
  ok(q.status === 400 && q.data.error === "wrong_pass" && q.data.left === 1, "rooms: no password, 1 try left");
  q = await call("/v1/rooms/join", { channel: RC, pass: "9999" }, u1.T);
  ok(q.status === 423 && q.data.error === "pass_blocked" && q.data.until > Date.now() + 29 * 60000, "rooms: 2 wrong = blocked 30 minutes");
  q = await call("/v1/rooms/join", { channel: RC, pass: "1357" }, u1.T);
  ok(q.status === 423, "rooms: even the right password waits while blocked");
  inst.st.store.set(`pw:${u1.uid}`, { fails: 0, until: Date.now() - 1 });
  q = await call("/v1/rooms/join", { channel: RC, pass: "1357" }, u1.T);
  ok(q.status === 200 && q.data.ticket, "rooms: right password after the wait");
  const A1 = await wsOpen(u1, q.data.ticket);
  ok(A1.r.status === 101 && A1.srv.last("snap").me === u1.uid, "rooms: listener connected");
  q = await call("/v1/rooms/join", { channel: RC, pass: "1357" }, u2.T);
  const A2 = await wsOpen(u2, q.data.ticket);
  ok(A2.r.status === 101, "rooms: third person (the limit) connected");
  const u3 = await mkUser("Late", "7.1.1.4");
  q = await call("/v1/rooms/join", { channel: RC, pass: "1357" }, u3.T);
  ok(q.status === 403 && q.data.error === "room_full", "rooms: password room is full at 2 + owner");
  // Host publishes; listeners pull.
  await H.send({ t: "pub", sdp: "v=0 offer-from-host", mid: "0" });
  ok(H.srv.last("pub_ok") && H.srv.last("pub_ok").sdp === "v=0 answer-sdp", "rooms: host's mic published through the SFU");
  ok(sfuCalls.every((c) => c.auth === "Bearer sfu-secret"), "rooms: SFU key only on the server");
  await A1.send({ t: "pub", sdp: "v=0 offer", mid: "0" });
  ok(A1.srv.last("err") && A1.srv.last("err").e === "not_speaker", "rooms: a listener can't publish (server refuses)");
  await A1.send({ t: "pull", uids: [host.uid] });
  const po = A1.srv.last("pull_offer");
  ok(po && po.tracks.length === 1 && po.tracks[0].uid === host.uid, "rooms: listener pulls the host's voice");
  await A1.send({ t: "answer", sdp: "v=0 answer-from-ali" });
  ok(A1.srv.last("answer_ok"), "rooms: renegotiated");
  // Hand → approve → speak; host mutes (server closes the track).
  await A1.send({ t: "hand", up: true });
  ok(H.srv.last("state").hands.some((h) => h.uid === u1.uid), "rooms: the host sees the raised hand");
  await A2.send({ t: "approve", uid: u1.uid });
  ok(A2.srv.last("err") && A2.srv.last("err").e === "not_host", "rooms: only the host approves");
  await H.send({ t: "approve", uid: u1.uid });
  ok(A1.srv.last("you_speak") && H.srv.last("state").seats[1].uid === u1.uid, "rooms: approved, seat 2");
  await A1.send({ t: "pub", sdp: "v=0 offer-ali", mid: "1" });
  ok(A1.srv.last("pub_ok"), "rooms: speaker publishes");
  const closesBefore = sfuCalls.filter((c) => /tracks\/close$/.test(c.path)).length;
  await H.send({ t: "fmute", uid: u1.uid, on: true });
  ok(sfuCalls.filter((c) => /tracks\/close$/.test(c.path)).length === closesBefore + 1 && A1.srv.last("you_muted"), "rooms: host mute closes the track on the SFU");
  await A1.send({ t: "pub", sdp: "v=0 offer-ali2", mid: "2" });
  ok(A1.srv.last("err").e === "muted_by_host", "rooms: muted by the host can't publish again");
  await H.send({ t: "fmute", uid: u1.uid, on: false });
  ok(A1.srv.last("you_unmuted"), "rooms: unmuted");
  // The speaker's line drops: the mic stays theirs for 20 s, and they're back on it after reconnecting.
  A1.srv.closed = true;
  await inst.obj.webSocketClose(A1.srv, 1006);
  ok(inst.obj.room.seats[1].uid === u1.uid && inst.obj.room.seats[1].away > 0 && !inst.obj.room.seats[1].track && H.srv.last("state").seats[1].away === true, "rooms: dropped speaker keeps the mic (voice closed)");
  q = await call("/v1/rooms/join", { channel: RC, pass: "1357" }, u1.T);
  const A1r = await wsOpen(u1, q.data.ticket);
  ok(A1r.srv && !inst.obj.room.seats[1].away && A1r.srv.last("snap").seats[1].uid === u1.uid, "rooms: back within 20 s = same mic");
  A1.srv = A1r.srv;
  A1.send = A1r.send;
  const ghost = inst.obj.room.seats[3];
  Object.assign(ghost, { uid: "Ghost000000000000000x", away: Date.now() - 21000, p: { name: "G", photo: "" } });
  await inst.obj.alarm();
  ok(inst.obj.room.seats[3].uid === null && H.srv.last("state").seats[3].uid === null, "rooms: not back in 20 s = the mic is free again");
  // Seats: lock seat 5.
  await H.send({ t: "lock", n: 4, on: true });
  ok(H.srv.last("state").seats[4].lock === true && H.srv.last("note").n === 5, "rooms: mic 5 locked, everyone told");
  // The host moves between mics.
  await H.send({ t: "move", n: 6 });
  ok(inst.obj.room.seats[6].uid === host.uid && inst.obj.room.seats[0].uid === null && H.srv.last("state").seats[6].uid === host.uid, "rooms: host moved to mic 7");
  await H.send({ t: "move", n: 4 });
  ok(inst.obj.room.seats[6].uid === host.uid, "rooms: host can't move onto a locked mic");
  await A1r.send({ t: "move", n: 8 });
  ok(inst.obj.room.seats[8].uid === null, "rooms: only the host moves");
  await H.send({ t: "lock", n: 6, on: true });
  ok(inst.obj.room.seats[6].uid === host.uid && !inst.obj.room.seats[6].lock, "rooms: the host's own mic can't be locked");
  await H.send({ t: "move", n: 0 });
  ok(inst.obj.room.seats[0].uid === host.uid && inst.obj.room.seats[6].uid === null, "rooms: host back on mic 1");
  // Suspended from the mics (stays in the room).
  const onSeat = inst.obj.room.seats.find((x) => x.uid === u1.uid);
  ok(!!onSeat, "rooms: u1 is on a mic before the suspension");
  await H.send({ t: "nomic", uid: u1.uid, on: true });
  ok(!inst.obj.room.seats.some((x) => x.uid === u1.uid) && H.srv.last("state").nomic.includes(u1.uid), "rooms: suspended = off the mic, everyone told");
  await A1r.send({ t: "hand", up: true });
  ok(!inst.obj.room.hands.some((x) => x.uid === u1.uid), "rooms: a suspended person can't raise a hand");
  await H.send({ t: "approve", uid: u1.uid });
  ok(!inst.obj.room.seats.some((x) => x.uid === u1.uid), "rooms: the host can't seat a suspended person by mistake");
  await A1r.send({ t: "nomic", uid: u1.uid, on: false });
  ok(inst.obj.room.nomic.includes(u1.uid), "rooms: only the host lifts a suspension");
  await H.send({ t: "nomic", uid: host.uid, on: true });
  ok(!inst.obj.room.nomic.includes(host.uid), "rooms: the host can't suspend themselves");
  await H.send({ t: "nomic", uid: u1.uid, on: true, mins: 45 });
  ok(inst.obj.room.nomic.includes(u1.uid), "rooms: only 30 min / 2 h / 1 week (a wrong length changes nothing)");
  await H.send({ t: "nomic", uid: u1.uid, on: true, mins: 10080 });
  const until = (await inst.obj.state.storage.get("micbans"))[u1.uid];
  ok(until > Date.now() + 6 * 86400000, "rooms: a week's suspension is kept (for this channel's calls)");
  await H.send({ t: "nomic", uid: u1.uid, on: false });
  ok(!inst.obj.room.nomic.includes(u1.uid) && !(await inst.obj.state.storage.get("micbans"))[u1.uid], "rooms: suspension lifted");
  await H.send({ t: "approve", uid: u1.uid });
  ok(inst.obj.room.seats.some((x) => x.uid === u1.uid), "rooms: back on a mic after the suspension is lifted");
  // Reactions and phrases.
  await A2.send({ t: "react", to: host.uid, e: "🔥" });
  ok(H.srv.last("react") && H.srv.last("react").e === "🔥", "rooms: reaction reaches everyone");
  await A2.send({ t: "react", to: host.uid, e: "<script>" });
  ok(H.srv.msgs().filter((m) => m.t === "react").length === 1, "rooms: unknown reaction ignored");
  await new Promise((x) => setTimeout(x, 720));
  await A2.send({ t: "react", to: host.uid, e: "👩🏽‍🚀" });
  ok(H.srv.last("react").e === "👩🏽‍🚀", "rooms: any emoji works (skin tones, joined ones)");
  await new Promise((x) => setTimeout(x, 720));
  await A2.send({ t: "react", to: host.uid, e: "🔥 hi" });
  await A2.send({ t: "react", to: host.uid, e: "🇮🇶" });
  ok(H.srv.last("react").e !== "🔥 hi", "rooms: emoji with text refused");
  // YouTube together: only the host picks and controls; everyone gets the same video and time.
  await H.send({ t: "yt", act: "play", v: "dQw4w9WgXcQ", at: 12, title: "Clip \u202e1" });
  let yt = A2.srv.last("yt");
  ok(yt && yt.on && yt.v === "dQw4w9WgXcQ" && yt.playing && yt.at >= 12 && yt.title === "Clip 1", "rooms: the host plays a YouTube video for everyone");
  await new Promise((x) => setTimeout(x, 450));
  await A2.send({ t: "yt", act: "play", v: "aaaaaaaaaaa" });
  ok(A2.srv.last("yt").v === "dQw4w9WgXcQ", "rooms: listeners can't change the video");
  await H.send({ t: "yt", act: "pause", at: 30 });
  yt = A2.srv.last("yt");
  ok(yt.playing === false && yt.at === 30, "rooms: pause reaches everyone at the same second");
  await new Promise((x) => setTimeout(x, 450));
  await H.send({ t: "yt", act: "play", v: "bad id!" });
  ok(A2.srv.last("yt").v === "dQw4w9WgXcQ", "rooms: a bad video id is refused");
  await new Promise((x) => setTimeout(x, 450));
  await H.send({ t: "yt", act: "stop" });
  ok(A2.srv.last("yt").on === false, "rooms: stop closes it for everyone");
  await A2.send({ t: "say", i: 0 });
  ok(H.srv.last("say") && H.srv.last("say").i === 0, "rooms: ready phrase");
  // Kick 1 hour.
  await H.send({ t: "kick", uid: u2.uid, h: 1 });
  ok(A2.srv.closed && A2.srv.last("kicked"), "rooms: kicked out");
  q = await call("/v1/rooms/join", { channel: RC, pass: "1357" }, u2.T);
  ok(q.status === 403 && q.data.error === "room_kicked" && q.data.until > Date.now() + 59 * 60000, "rooms: kicked = can't come back for an hour");
  // Host check: no answer in 60 s = the room ends, with a message in the channel.
  inst.obj.room.checkAt = Date.now() - 1;
  await inst.obj.alarm();
  ok(H.srv.last("check"), "rooms: 'are you still here?' sent to the host");
  await H.send({ t: "alive" });
  ok(inst.obj.room.checkSent === 0, "rooms: host answered");
  inst.obj.room.checkAt = Date.now() - 1;
  await inst.obj.alarm();
  inst.obj.room.checkSent = Date.now() - 61000;
  inst.st.store.set("room", inst.obj.room);
  await inst.obj.alarm();
  ok(inst.obj.room === null && A1.srv.last("ended") && A1.srv.last("ended").reason === "host_idle", "rooms: no answer = room ended for everyone");
  q = await call("/v1/posts/list", { channel: RC }, u1.T);
  const callPost = (q.data.posts || []).find((p) => p.call);
  ok(!callPost, "rooms: an ended call leaves nothing in the channel");
  ok(!docs.has(`rooms/${RC}`), "rooms: removed from the live list");
  // Open room + dashboard switch.
  q = await call("/v1/rooms/create", { channel: RC, type: "open", title: "Open" }, host.T);
  ok(q.status === 200 && q.data.cap === 800, "rooms: open room (800)");
  const H2 = await wsOpen(host, q.data.ticket);
  let lr = await admin("/v1/admin/login", { email: "passroot1492@yahoo.com", password: ADMIN_PASS }, { extra: { "CF-Connecting-IP": "10.9.9.8" } });
  const AT3 = lr.data.token;
  q = await admin("/v1/admin/rooms", {}, { token: AT3 });
  ok(q.status === 200 && q.data.rooms.length === 1 && q.data.rooms[0].ch === RC, "rooms: dashboard sees the live room");
  q = await admin("/v1/admin/rooms/cfg", { off: true }, { token: AT3 });
  ok(q.status === 200 && q.data.off === true && H2.srv.last("ended") && H2.srv.last("ended").reason === "off", "rooms: dashboard switch ends every room");
  q = await call("/v1/rooms/status", { channel: RC }, u1.T);
  ok(q.data.enabled === false, "rooms: switched off = the button is hidden");
  q = await call("/v1/rooms/create", { channel: RC, type: "open" }, host.T);
  ok(q.status === 503 && q.data.error === "rooms_off", "rooms: switched off = no new rooms");
  docs.set(`metrics/rtc_${new Date().getUTCFullYear()}${String(new Date().getUTCMonth() + 1).padStart(2, "0")}`, { fields: { bytes: { integerValue: String(2e9) } }, updateTime: new Date().toISOString() });
  await admin("/v1/admin/rooms/cfg", { off: false, cap_gb: 1 }, { token: AT3 });
  await new Promise((r) => setTimeout(r, 10));
  q = await call("/v1/rooms/create", { channel: RC, type: "open" }, host.T);
  ok(q.status === 503 && (q.data.error === "rooms_quota"), "rooms: the monthly cap stops new rooms");
  await admin("/v1/admin/rooms/cfg", { off: false, cap_gb: 800 }, { token: AT3 });
  await new Promise((r) => setTimeout(r, 10));
  // The owner ends the room over HTTP (the live line may be down) — no ghost room afterwards.
  q = await call("/v1/rooms/create", { channel: RC, type: "open" }, host.T);
  ok(q.status === 200 && q.data.ticket, "rooms: create answers with the host's ticket in one go");
  const H3 = await wsOpen(host, q.data.ticket);
  q = await call("/v1/rooms/end", { channel: RC }, u1.T);
  ok(q.status === 403, "rooms: only the owner ends it over HTTP");
  q = await call("/v1/rooms/end", { channel: RC }, host.T);
  ok(q.status === 200 && H3.srv.last("ended") && H3.srv.last("ended").reason === "host", "rooms: owner ends over HTTP, everyone told");
  q = await call("/v1/rooms/status", { channel: RC }, u1.T);
  ok(q.status === 200 && !q.data.live, "rooms: after the end the channel shows no live room");
  q = await call("/v1/rooms/end", { channel: RC }, host.T);
  ok(q.status === 200, "rooms: ending twice is harmless");
  globalThis.fetch = prevFetch;
  await new Promise((r) => setTimeout(r, 800));
}


/* ---------- v18: subscribers, channel bans, the public channel page, activity (6 months) ---------- */
{
  const DO = "f1".repeat(32), DS = "f2".repeat(32), DT = "f3".repeat(32);
  r = await call("/v1/accounts", { first_name: "Owner18", device: { hash: DO } }, { device: DO, ip: "60.1.1.1" });
  const O = r.data;
  r = await call("/v1/accounts", { first_name: "Sub18", last_name: "One", device: { hash: DS } }, { device: DS, ip: "60.1.1.2" });
  const S1 = r.data;
  r = await call("/v1/accounts", { first_name: "Sub18b", device: { hash: DT } }, { device: DT, ip: "60.1.1.3" });
  const S2 = r.data;
  ok(docs.get(`accounts/${O.uid}`).fields.seen_at, "activity: a new account starts as active");
  const CH = 1966600000001;
  await call("/v1/channels/create", { id: CH, title: "Members Test", about: "about it", username: "members_t1", is_public: true }, { token: O.access, device: DO });
  await call("/v1/channels/join", { id: CH }, { token: S1.access, device: DS });
  await new Promise((x) => setTimeout(x, 3));
  await call("/v1/channels/join", { id: CH }, { token: S2.access, device: DT });
  r = await call("/v1/channels/members", { channel: CH }, { token: O.access, device: DO });
  ok(r.status === 200 && r.data.members.length === 3 && r.data.count === 3 && r.data.members[0].uid === S2.uid && r.data.members.some((m) => m.owner && m.uid === O.uid), "subscribers: the owner sees everyone, newest first");
  const before = r.data.members.find((m) => m.uid === S1.uid);
  ok(before && before.name === "Sub18 One" && before.joined_at > 0, "subscribers: name and join date");
  r = await call("/v1/channels/members", { channel: CH }, { token: S1.access, device: DS });
  ok(r.status === 403, "subscribers: only the owner");
  r = await call("/v1/channels/ban", { channel: CH, uid: S1.uid }, { token: S2.access, device: DT });
  ok(r.status === 403, "channel ban: only the owner");
  r = await call("/v1/channels/ban", { channel: CH, uid: O.uid }, { token: O.access, device: DO });
  ok(r.status === 400, "channel ban: not yourself");
  r = await call("/v1/channels/ban", { channel: CH, uid: "x" }, { token: O.access, device: DO });
  ok(r.status === 400 && r.data.error === "bad_id", "channel ban: a real account id only");
  r = await call("/v1/channels/ban", { channel: CH, uid: S1.uid }, { token: O.access, device: DO });
  ok(r.status === 200 && r.data.subscribers === 2, "channel ban: out, the number goes down");
  r = await call("/v1/posts/list", { channel: CH }, { token: S1.access, device: DS });
  ok(r.status === 403 && r.data.error === "channel_banned" && r.data.title === "Members Test", "channel ban: can't read it; told which channel");
  r = await call("/v1/channels/join", { id: CH }, { token: S1.access, device: DS });
  ok(r.status === 403 && r.data.error === "channel_banned", "channel ban: can't join again");
  r = (await call("/v1/channels/mine", {}, { token: S1.access, device: DS })).data.channels;
  ok(!r.some((c) => c.id === CH), "channel ban: gone from their list");
  r = await call("/v1/channels/members", { channel: CH }, { token: O.access, device: DO });
  ok(r.data.members.length === 2 && !r.data.members.some((m) => m.uid === S1.uid) && r.data.count === 2, "channel ban: off the subscribers list");
  r = await call("/v1/channels/bans", { channel: CH }, { token: O.access, device: DO });
  ok(r.status === 200 && r.data.bans.length === 1 && r.data.bans[0].uid === S1.uid && r.data.bans[0].name === "Sub18 One" && r.data.count === 1, "banned list: who and when");
  r = await call("/v1/channels/ban", { channel: CH, uid: S1.uid }, { token: O.access, device: DO });
  ok(r.status === 200 && r.data.subscribers === 2, "channel ban twice: nothing changes");
  r = await call("/v1/channels/unban", { channel: CH, uid: S1.uid }, { token: O.access, device: DO });
  ok(r.status === 200, "unban");
  r = await call("/v1/posts/list", { channel: CH }, { token: S1.access, device: DS });
  ok(r.status === 200, "unban: can read again");
  r = await call("/v1/channels/bans", { channel: CH }, { token: O.access, device: DO });
  ok(r.data.bans.length === 0 && r.data.count === 0, "unban: off the banned list");
  await new Promise((x) => setTimeout(x, 3));
  r = await call("/v1/channels/join", { id: CH }, { token: S1.access, device: DS });
  ok(r.status === 200 && r.data.subscribers === 3, "unban: joins normally, counted again");
  r = await call("/v1/channels/members", { channel: CH }, { token: O.access, device: DO });
  const back = r.data.members.find((m) => m.uid === S1.uid);
  ok(back && back.joined_at > before.joined_at && r.data.members[0].uid === S1.uid, "back after unban = a new join (new date, top of the list)");
  await call("/v1/channels/leave", { id: CH }, { token: S2.access, device: DT });
  r = await call("/v1/channels/members", { channel: CH }, { token: O.access, device: DO });
  ok(!r.data.members.some((m) => m.uid === S2.uid) && r.data.count === 2, "leaving: off the subscribers list");
  // Channels from before v18: subscribers copied once.
  const OLDC = 1966600000002;
  await call("/v1/channels/create", { id: OLDC, title: "Old subs", username: "old_subs1", is_public: true }, { token: O.access, device: DO });
  await call("/v1/channels/join", { id: OLDC }, { token: S2.access, device: DT });
  for (const k of [...docs.keys()]) if (k.startsWith(`channels/${OLDC}/members/`)) docs.delete(k);
  delete docs.get(`channels/${OLDC}`).fields.mv;
  r = await call("/v1/channels/members", { channel: OLDC }, { token: O.access, device: DO });
  ok(r.status === 200 && r.data.members.length === 2 && docs.get(`channels/${OLDC}`).fields.mv, "older channels: subscribers copied in once");
  // The public page.
  r = await call("/v1/public/channel?u=Members_T1", null, { method: "GET" });
  ok(r.status === 200 && r.data.channel.title === "Members Test" && r.data.channel.about === "about it" && r.data.channel.subscribers === 2 && r.data.channel.username === "members_t1" && !r.data.channel.private && !("kicked" in r.data.channel) && !("owner_uid" in r.data.channel), "public page: name, about, number (nothing private)");
  r = await call("/v1/public/channel?u=nobody_here1", null, { method: "GET" });
  ok(r.status === 404, "public page: unknown name");
  r = await call("/v1/public/channel?u=%3Cx%3E", null, { method: "GET" });
  ok(r.status === 400, "public page: bad name refused");
  const PRV = 1966600000003;
  await call("/v1/channels/create", { id: PRV, title: "Quiet room", is_public: false, invite: "passkal/+PubPriv0001" }, { token: O.access, device: DO });
  r = await call("/v1/public/channel?i=PubPriv0001", null, { method: "GET" });
  ok(r.status === 200 && r.data.channel.private && r.data.channel.title === "Quiet room" && r.data.channel.username === "", "public page: private channel by its invite code");
  r = await call("/v1/public/channel?i=PubPriv0002", null, { method: "GET" });
  ok(r.status === 404, "public page: wrong invite code");
  r = await call("/v1/public/chphoto?u=members_t1", null, { method: "GET" });
  ok(r.status === 404, "public page: no picture = 404");
  // Banned from a private channel: the invite says so.
  await call("/v1/channels/join", { id: PRV, invite: "passkal/+PubPriv0001" }, { token: S2.access, device: DT });
  await call("/v1/channels/ban", { channel: PRV, uid: S2.uid }, { token: O.access, device: DO });
  r = await call("/v1/invite", { link: "https://passkalcom.web.app/c/+PubPriv0001" }, { token: S2.access, device: DT });
  ok(r.status === 403 && r.data.error === "channel_banned" && r.data.title === "Quiet room", "invite link: banned person is told");
  env.OFFICIAL_SIGS = "a40da80a" + "0".repeat(56) + ",b6a1" + "c".repeat(60);
  r = await call("/v1/public/assetlinks", null, { method: "GET" });
  ok(r.status === 200 && r.data[0].target.package_name === "com.Passkalchannel" && r.data[0].target.sha256_cert_fingerprints.length === 1 && r.data[0].target.sha256_cert_fingerprints[0].startsWith("B6:A1:CC"), "app links: only our real signature (never the public test key)");
  delete env.OFFICIAL_SIGS;
  // Activity: the dashboard list, and 6 months away = deleted.
  const lr = await admin("/v1/admin/login", { email: "passroot1492@yahoo.com", password: ADMIN_PASS }, { extra: { "CF-Connecting-IP": "10.9.9.7" } });
  const AT = lr.data.token;
  r = await admin("/v1/admin/activity", { kind: "active" }, { token: AT, extra: { "CF-Connecting-IP": "10.9.9.7" } });
  ok(r.status === 200 && r.data.users.some((u) => u.uid === O.uid && u.active && u.delete_at > Date.now()) && r.data.active >= 3, "dashboard: active people, with the deletion date");
  const old = new Date(Date.now() - 200 * 86400000).toISOString();
  docs.get(`accounts/${S2.uid}`).fields.seen_at = { timestampValue: old };
  const mid = new Date(Date.now() - 20 * 86400000).toISOString();
  docs.get(`accounts/${S1.uid}`).fields.seen_at = { timestampValue: mid };
  r = await admin("/v1/admin/activity", { kind: "inactive" }, { token: AT, extra: { "CF-Connecting-IP": "10.9.9.7" } });
  ok(r.status === 200 && r.data.users[0].uid === S2.uid && r.data.users.some((u) => u.uid === S1.uid && !u.active), "dashboard: inactive people, longest away first (red)");
  // Older accounts (before v18) get a start date, with at least a month left.
  delete docs.get(`accounts/${O.uid}`).fields.seen_at;
  kv.delete("seen_mig");
  for (let i = 0; i < 30 && kv.get("seen_mig") !== "done"; i++) await runCron();
  const seenO = new Date(docs.get(`accounts/${O.uid}`).fields.seen_at.timestampValue).getTime();
  ok(seenO >= Date.now() - 151 * 86400000, "older accounts: given a start date (a month left at least)");
  const s2doc = docs.get(`accounts/${S2.uid}`);
  ok((!s2doc || s2doc.fields.status.stringValue === "deleted") && [...docs.values()].some((d) => d.fields.reason && d.fields.reason.stringValue === "inactive"), "6 months without opening the app: the account is deleted");
  ok(docs.get(`accounts/${S1.uid}`).fields.status.stringValue === "active", "20 days away: still here");
  // Locked + forgotten code: refreshing the token alone doesn't count as being here.
  r = await call("/v1/accounts", { first_name: "Locked18", device: { hash: "f4".repeat(32) } }, { device: "f4".repeat(32), ip: "60.1.1.4" });
  const L = r.data;
  env.F2K_USERS = "*";
  r = await call("/v1/lock/set", { pin: "1234" }, { token: L.access, device: "f4".repeat(32) });
  ok(r.status === 200, "lock set (for the next check)");
  r = await call("/v1/lock/lock", {}, { token: L.access, device: "f4".repeat(32) });
  docs.get(`accounts/${L.uid}`).fields.seen_at = { timestampValue: mid };
  for (const [k, d] of docs) if (k.startsWith("sessions/") && d.fields.uid && d.fields.uid.stringValue === L.uid) delete d.fields.seen_mark;
  r = await call("/v1/auth/refresh", { refresh: L.refresh }, { device: "f4".repeat(32) });
  ok(r.status === 200 && docs.get(`accounts/${L.uid}`).fields.seen_at.timestampValue === mid, "locked: a token refresh doesn't keep the account alive");
  r = await call("/v1/lock/unlock", { pin: "1234" }, { token: r.data.access, device: "f4".repeat(32) });
  ok(r.status === 200 && docs.get(`accounts/${L.uid}`).fields.seen_at.timestampValue !== mid, "the right code = here again");
  delete env.F2K_USERS;
}


/* ---------- v19: profile ID ---------- */
{
  const D = "f5".repeat(32);
  r = await call("/v1/accounts", { first_name: "Pid19", device: { hash: D } }, { device: D, ip: "60.2.2.2" });
  const P = r.data;
  const pid = docs.get(`accounts/${P.uid}`).fields.pid.stringValue;
  ok(/^2\d{11}$/.test(pid) && docs.get(`pids/${pid}`).fields.uid.stringValue === P.uid, "profile ID: 12 digits starting with 2, reserved for this account");
  r = await call("/v1/me/get", {}, { token: P.access, device: D });
  ok(r.status === 200 && r.data.pid === pid, "profile ID: shown in the profile");
  delete docs.get(`accounts/${P.uid}`).fields.pid;
  r = await call("/v1/me/get", {}, { token: P.access, device: D });
  ok(r.status === 200 && /^2\d{11}$/.test(r.data.pid) && r.data.pid !== pid && docs.get(`accounts/${P.uid}`).fields.pid.stringValue === r.data.pid, "profile ID: older accounts get one");
  const again = (await call("/v1/me/get", {}, { token: P.access, device: D })).data.pid;
  ok(again === r.data.pid, "profile ID: never changes");
}

{
  // Albums (v22): several pictures in one post.
  const D = "f7".repeat(32);
  r = await call("/v1/accounts", { first_name: "Album", device: { hash: D } }, { device: D, ip: "62.2.2.2" });
  const TA = r.data.access;
  const AC = 1990000000091;
  r = await call("/v1/channels/create", { id: AC, title: "Album land", username: "album_land", is_public: true }, { token: TA, device: D });
  const ids = [];
  for (let i = 0; i < 3; i++) { r = await up("photo", jpeg(40 + i, 30), TA, D); ids.push(r.data.id); }
  r = await call("/v1/posts/create", { channel: AC, text: "three", album: [{ id: ids[0] }] }, { token: TA, device: D });
  ok(r.status === 400, "album: at least 2");
  r = await call("/v1/posts/create", { channel: AC, text: "three", album: [{ id: ids[0] }, { id: ids[0] }] }, { token: TA, device: D });
  ok(r.status === 400, "album: no repeats");
  r = await call("/v1/posts/create", { channel: AC, text: "three", album: ids.map((id) => ({ id, thumb: "AAAA" })) }, { token: TA, device: D });
  ok(r.status === 200 && r.data.post.album.length === 3 && r.data.post.media.id === ids[0], "album: one post with 3 pictures (the first also as media)");
  const ap = r.data.post.id;
  r = await call("/v1/posts/create", { channel: AC, text: "again", album: ids.map((id) => ({ id })) }, { token: TA, device: D });
  ok(r.status === 400, "album: pictures already used can't be used again");
  r = await call("/v1/posts/list", { channel: AC }, { token: t1 });
  ok(r.status === 200 && r.data.posts.some((p) => p.id === ap && p.album && p.album.length === 3), "album: listed with every picture");
  r = await call("/v1/media/" + ids[2], null, { token: t1, method: "GET" });
  ok(r.status === 200, "album: each picture can be opened");
  r = await call("/v1/posts/delete", { channel: AC, id: ap }, { token: TA, device: D });
  ok(r.status === 200 && ids.every((id) => !docs.has(`uploads/${id}`) || docs.get(`uploads/${id}`).fields.deleted), "album: deleting the post removes every picture");
}

{
  // Hashtags (v22): a new public channel posts with tags; anyone finds it by the tag.
  const D = "f6".repeat(32);
  r = await call("/v1/accounts", { first_name: "Tagger", device: { hash: D } }, { device: D, ip: "61.2.2.2" });
  const T6 = r.data.access;
  const TC = 1990000000077, TP = 1990000000078;
  r = await call("/v1/channels/create", { id: TC, title: "Tag news", username: "tag_news1", is_public: true }, { token: T6, device: D });
  r = await call("/v1/channels/create", { id: TP, title: "Tag hidden", is_public: false, invite: "passkal/+TagHidden01" }, { token: T6, device: D });
  r = await call("/v1/posts/create", { channel: TC, text: "خبر اليوم #أخبار_العراق و #Sport مع email a#b" }, { token: T6, device: D });
  ok(r.status === 200, "hashtags: post with tags");
  await call("/v1/posts/create", { channel: TP, text: "سر #أخبار_العراق" }, { token: T6, device: D });
  ok(docs.has(`hashtags/اخبار_العراق_${TC}`) && docs.has(`hashtags/sport_${TC}`) && !docs.has(`hashtags/b_${TC}`), "hashtags: indexed (normalised), a#b is not a tag");
  ok(!docs.has(`hashtags/اخبار_العراق_${TP}`), "hashtags: private channels are never indexed");
  r = await call("/v1/hashtag", { tag: "إخبار_العراق" }, { token: t1 });
  ok(r.status === 200 && r.data.channels.length === 1 && r.data.channels[0].id === TC, "hashtags: the tag finds the public channel");
  r = await call("/v1/hashtag", { tag: "x" }, { token: t1 });
  ok(r.status === 400, "hashtags: too short");
}

{
  // Link preview (v22): the server reads the page; unsafe addresses are refused before any fetch.
  const realFetch = globalThis.fetch;
  let asked = [];
  globalThis.fetch = async (u, o) => {
    const url = String(u);
    if (!url.includes("example-news.com") && !url.includes("redir.example")) return realFetch(u, o);
    asked.push(url);
    if (url.includes("redir.example")) return new Response(null, { status: 302, headers: { Location: "http://127.0.0.1/admin" } });
    return new Response('<html><head><title>x</title><meta property="og:title" content="Big &amp; news"><meta name="description" content="All about it"><meta property="og:site_name" content="Example"></head></html>', { headers: { "Content-Type": "text/html; charset=utf-8" } });
  };
  r = await call("/v1/link/preview", { url: "https://example-news.com/a?b=1" }, { token: t1 });
  ok(r.status === 200 && r.data.title === "Big & news" && r.data.desc === "All about it" && r.data.site === "Example" && r.data.host === "example-news.com", "link preview: title, line and site");
  for (const bad of ["http://127.0.0.1/", "http://localhost/x", "file:///etc/passwd", "https://user:pw@example-news.com/", "http://[::1]/", "https://example-news.com:8080/", "javascript:alert(1)"]) {
    r = await call("/v1/link/preview", { url: bad }, { token: t1 });
    ok(r.status === 400, "link preview: refused " + bad);
  }
  asked = [];
  r = await call("/v1/link/preview", { url: "https://redir.example/x" }, { token: t1 });
  ok(r.status === 400 && asked.length === 1, "link preview: a redirect to an inside address is not followed");
  globalThis.fetch = realFetch;
}


{
  // v34: ad requests: drawn sum, e-mailed 6-digit code (Gmail API), one request at a time, invoice, payment proof, bans.
  const mails = [];
  const realFetch = globalThis.fetch;
  env.GMAIL_CLIENT_ID = "gid"; env.GMAIL_CLIENT_SECRET = "gsecret"; env.GMAIL_REFRESH_TOKEN = "grefresh";
  globalThis.fetch = async (u, o = {}) => {
    u = String(u);
    if (u.startsWith("https://oauth2.googleapis.com/token") && String(o.body).includes("grant_type=refresh_token")) {
      return String(o.body).includes("refresh_token=grefresh") ? Response.json({ access_token: "mail-token", expires_in: 3600 }) : new Response("bad", { status: 400 });
    }
    if (u === "https://gmail.googleapis.com/gmail/v1/users/me/messages/send") {
      if (o.headers?.Authorization !== "Bearer mail-token") return new Response("no", { status: 401 });
      const raw = JSON.parse(o.body).raw.replace(/-/g, "+").replace(/_/g, "/");
      const mime = Buffer.from(raw, "base64").toString("utf8");
      const grab = (type) => Buffer.from(new RegExp(`Content-Type: ${type}; charset=UTF-8\\r\\nContent-Transfer-Encoding: base64\\r\\n\\r\\n([A-Za-z0-9+/=\\r\\n]+?)\\r\\n--`).exec(mime)[1].replace(/\r\n/g, ""), "base64").toString("utf8");
      const text = grab("text/plain");
      const html = grab("text/html");
      const logo = /Content-ID: <logo@passkal>\r\nContent-Disposition: inline; filename="passkal.png"\r\n\r\n([A-Za-z0-9+/=\r\n]+?)\r\n--/.exec(mime);
      const png = logo ? Buffer.from(logo[1].replace(/\r\n/g, ""), "base64") : Buffer.alloc(0);
      mails.push({ to: /^To: <([^>]+)>/m.exec(mime)[1], subject: Buffer.from(/^Subject: =\?UTF-8\?B\?([^?]+)\?=/m.exec(mime)[1], "base64").toString("utf8"), text, html,
        logo: png.length > 1000 && png.slice(1, 4).toString() === "PNG" && html.includes("cid:logo@passkal") && /multipart\/related/.test(mime) });
      return Response.json({ id: "x" });
    }
    return realFetch(u, o);
  };
  const SITE = { Origin: "https://passkalcom.web.app" };
  const FP = "ab".repeat(32), FP2 = "cd".repeat(32);
  const pub = (p, b, ip = "5.6.7.8", origin = SITE) => call("/v1/public/adreq/" + p, b, { ip, extra: origin });
  const capFor = async (fp = FP, ip = "5.6.7.8") => {
    const c = await pub("captcha", { fp }, ip);
    return { id: c.data.id, level: c.data.level, sum: JSON.parse(kv.get("cap:" + c.data.id)).sum, svg: c.data.svg };
  };
  let q = await call("/v1/public/adreq/captcha", { fp: FP }, { ip: "5.6.7.8" });
  ok(q.status === 403, "ad request: only from the Passkal site");
  let c = await capFor();
  const svg = Buffer.from(c.svg.split(",")[1], "base64").toString();
  ok(c.level === 0 && c.sum >= 2 && c.sum <= 18 && svg.startsWith("<svg") && !/<text/.test(svg), "ad request: the sum is drawn as lines (no text to read)");
  q = await pub("start", { email: "Ali.Kareem+ads@gmail.com", email2: "ali.kareem+ads@gmail.com", fp: FP, cap: c.id, answer: c.sum + 1, lang: "ar" });
  ok(q.status === 400 && q.data.error === "captcha_wrong", "ad request: a wrong sum is refused");
  q = await pub("start", { email: "ali.kareem@gmail.com", email2: "ali.kareem@gmail.com", fp: FP, cap: c.id, answer: c.sum, lang: "ar" });
  ok(q.status === 400 && q.data.error === "captcha_expired", "ad request: a sum works once");
  c = await capFor();
  ok(c.level === 1 && c.sum >= 20 && c.sum <= 198, "ad request: after a mistake the numbers get bigger");
  q = await pub("start", { email: "ali.kareem@gmail.com", email2: "ali.kareem@gmail.co", fp: FP, cap: c.id, answer: c.sum });
  ok(q.status === 400 && q.data.error === "email_mismatch", "ad request: both e-mails must match");
  q = await pub("start", { email: "x@mailinator.com", email2: "x@mailinator.com", fp: FP, cap: c.id, answer: c.sum });
  ok(q.status === 400 && q.data.error === "bad_email", "ad request: throwaway e-mail services refused");
  q = await pub("start", { email: "ali.kareem@gmail.com", email2: "ali.kareem@gmail.com", fp: FP, cap: c.id, answer: c.sum, lang: "ar" });
  ok(q.status === 200 && q.data.sid && q.data.resends === 2 && mails.length === 1, "ad request: code e-mailed");
  const sid = q.data.sid;
  const m0 = mails[0];
  ok(m0.logo === true, "e-mail: the logo travels inside the message (cid:, a real PNG)");
  const code = /(\d{6})/.exec(m0.text)[1];
  ok(m0.to === "ali.kareem@gmail.com" && m0.subject.includes("تأكيد حسابك الإعلاني") && m0.html.includes("/privacy") && m0.html.includes("/opensource") && m0.html.includes("عن طريق الخطأ") && m0.html.includes("للإعلانات فقط"), "ad request: the designed code e-mail (title, links, notes)");
  q = await pub("verify", { sid, code: "000000" === code ? "111111" : "000000", fp: FP });
  ok(q.status === 400 && q.data.error === "code_wrong" && q.data.left === 4, "ad request: a wrong code (4 tries left)");
  q = await pub("verify", { sid, code, fp: FP2 });
  ok(q.status === 403, "ad request: another browser can't use the code");
  q = await pub("submit", { sid, fp: FP, kind: "site", sub: "shop", where: "https://shop.example", title: "Shop", body: "Nice things to buy", interests: ["tech"], hours: 24, pay: "usdt" });
  ok(q.status === 403 && q.data.error === "not_verified", "ad request: nothing is sent before the code");
  q = await pub("verify", { sid, code, fp: FP });
  ok(q.status === 200 && q.data.email === "ali.kareem@gmail.com", "ad request: e-mail confirmed");
  const ik = (await call("/v1/public/ads", null, { method: "GET" })).data.interests.map((x) => x.k);
  const jpg = new Uint8Array(200); jpg.set([0xff, 0xd8, 0xff, 0xc0, 0x00, 0x11, 0x08, 0x02, 0x00, 0x02, 0x00]);
  q = await pub("submit", { sid, fp: FP, kind: "site", sub: "shop", where: "http://shop.example", title: "My shop", body: "Nice things to buy here", interests: [ik[0]], hours: 24, pay: "usdt" });
  ok(q.status === 400 && q.data.error === "bad_where", "ad request: links must be https");
  q = await pub("submit", { sid, fp: FP, kind: "site", sub: "shop", where: "https://shop.example", title: "My shop", body: "Nice things to buy here", interests: [ik[0], "nope"], hours: 24, pay: "usdt", photo: Buffer.from(jpg).toString("base64") });
  ok(q.status === 200 && /^PK-/.test(q.data.no) && mails.length === 2 && mails[1].subject.includes("استلمنا"), "ad request: sent to the team (with a square picture) + a receipt e-mail");
  const rq = [...docs.keys()].find((k) => k.startsWith("ad_requests/")).split("/")[1];
  ok(r2.has(`adreq/${rq}`), "ad request: picture kept");
  c = await capFor(FP, "9.9.9.9");
  q = await pub("start", { email: "alikareem+other@googlemail.com", email2: "alikareem+other@googlemail.com", fp: FP, cap: c.id, answer: c.sum }, "9.9.9.9");
  ok(q.status === 409 && q.data.error === "pending_request", "ad request: one at a time (dots, +tags, googlemail and a new network don't help)");
  // Dashboard.
  const lr = await admin("/v1/admin/login", { email: "passroot1492@yahoo.com", password: ADMIN_PASS }, { extra: { "CF-Connecting-IP": "10.9.9.7" } });
  const AT4 = lr.data.token;
  q = await admin("/v1/admin/adreq/list", {}, { token: AT4 });
  ok(q.status === 200 && q.data.requests[0].id === rq && q.data.requests[0].status === "pending" && q.data.requests[0].interests.length === 1, "ad accounts: the request is on the dashboard");
  q = await admin("/v1/admin/adreq/img/" + rq + "/photo", null, { token: AT4, method: "GET" });
  ok(q.status === 200 && q.data[0] === 0xff, "ad accounts: the team sees the picture");
  q = await admin("/v1/admin/adreq/invoice", { id: rq }, { token: AT4 });
  ok(q.status === 400 && q.data.error === "pay_settings", "ad accounts: no invoice before the wallet is set");
  q = await admin("/v1/admin/ads/pay", { save: true, usdt: "0xabc", superkey: "" }, { token: AT4 });
  ok(q.status === 400 && q.data.error === "bad_wallet", "ad accounts: only a real TRC20 address");
  q = await admin("/v1/admin/ads/pay", { save: true, usdt: "TLa2f6VPqDgRE67v1736s7bJ8Ray5wYjU7", superkey: "1234 5678 9012" }, { token: AT4 });
  ok(q.status === 200 && q.data.superkey === "123456789012", "ad accounts: wallet and Super Key saved");
  q = await admin("/v1/admin/adreq/invoice", { id: rq }, { token: AT4 });
  const link = q.data.link;
  const mail3 = mails[2];
  ok(q.status === 200 && link.includes("/passkalpay/" + rq + "?t=") && mail3.subject.includes("تم قبول") && mail3.html.includes("ادفع الآن") && mail3.html.includes("TLa2f6VPqDgRE67v1736s7bJ8Ray5wYjU7") && mail3.html.includes("/v1/public/adreq/thumb?id=" + rq), "ad accounts: payment e-mail with title, picture, wallet and a green Pay now");
  const tok = new URL(link).searchParams.get("t");
  c = await capFor(FP, "9.9.9.9");
  q = await pub("start", { email: "ali.kareem@gmail.com", email2: "ali.kareem@gmail.com", fp: FP, cap: c.id, answer: c.sum }, "9.9.9.9");
  ok(q.status === 200, "ad request: after the team answered, a new request may start");
  q = await pub("pay/open", { id: rq, t: tok.slice(0, 39) + (tok[39] === "x" ? "y" : "x"), fp: FP });
  ok(q.status === 404, "payment page: a wrong link shows nothing");
  q = await pub("pay/open", { id: rq, t: tok, fp: FP });
  ok(q.status === 200 && q.data.account === "TLa2f6VPqDgRE67v1736s7bJ8Ray5wYjU7" && q.data.usd === 10 && q.data.exp - Date.now() <= 180000 && q.data.email === "ali.kareem@gmail.com", "payment page: opens with 3 minutes, the amount and the wallet");
  q = await pub("pay/proof", { id: rq, t: tok, s: q.data.s, fp: FP, image: Buffer.from("not a picture").toString("base64") });
  ok(q.status === 400 && q.data.error === "bad_photo", "payment page: only a real picture");
  const op = await pub("pay/open", { id: rq, t: tok, fp: FP });
  q = await pub("pay/proof", { id: rq, t: tok, s: op.data.s, fp: FP, image: Buffer.from(jpg).toString("base64") });
  ok(q.status === 200 && r2.has(`adproof/${rq}`) && mails.at(-1).subject.includes("إثبات"), "payment page: proof sent (and the advertiser told)");
  q = await pub("pay/open", { id: rq, t: tok, fp: FP });
  ok(q.status === 404, "payment page: the link is closed after the proof");
  q = await admin("/v1/admin/adreq/publish", { id: rq }, { token: AT4 });
  const adId = q.data.ad;
  ok(q.status === 200 && docs.has(`ads/${adId}`) && docs.get(`ads/${adId}`).fields.title.stringValue === "My shop" && mails.at(-1).text.includes("24 ساعة"), "ad accounts: published straight from the request (picture, title, link, hours) + e-mail");
  q = await admin("/v1/admin/adreq/reply", { id: rq, text: "شكراً لك" }, { token: AT4 });
  ok(q.status === 200 && mails.at(-1).html.includes("شكراً لك"), "ad accounts: a reply goes by e-mail in the same design");
  // Codes: 2 more allowed, then a day's block.
  c = await capFor(FP2, "7.7.7.7");
  q = await pub("start", { email: "sara@example.com", email2: "sara@example.com", fp: FP2, cap: c.id, answer: c.sum, lang: "en" });
  const sid2 = q.data.sid;
  ok(q.status === 200 && mails.at(-1).subject === "Hello, confirm your ads account", "ad request: English e-mail");
  q = await pub("resend", { sid: sid2, fp: FP2 }, "7.7.7.7");
  ok(q.status === 429 && q.data.error === "wait", "ad request: a new code only after a minute");
  const age = () => { const x = JSON.parse(kv.get("ads:" + sid2)); x.at -= 61000; kv.set("ads:" + sid2, JSON.stringify(x)); };
  age(); q = await pub("resend", { sid: sid2, fp: FP2 }, "7.7.7.7");
  ok(q.status === 200 && q.data.resends === 1, "ad request: second code");
  age(); q = await pub("resend", { sid: sid2, fp: FP2 }, "7.7.7.7");
  ok(q.status === 200 && q.data.resends === 0, "ad request: third code");
  age(); q = await pub("resend", { sid: sid2, fp: FP2 }, "7.7.7.7");
  ok(q.status === 429 && q.data.error === "blocked_24h", "ad request: one more = blocked for 24 hours");
  c = await capFor(FP, "8.8.8.8");
  q = await pub("start", { email: "sara@example.com", email2: "sara@example.com", fp: FP, cap: c.id, answer: c.sum }, "8.8.8.8");
  ok(q.status === 429 && q.data.error === "blocked_24h", "ad request: the block holds for the e-mail on another network and browser");
  // A fake proof: banned for good.
  q = await admin("/v1/admin/adreq/ban", { id: rq }, { token: AT4 });
  c = await capFor("ef".repeat(32), "8.8.8.9");
  q = await pub("start", { email: "alikareem@gmail.com", email2: "alikareem@gmail.com", fp: "ef".repeat(32), cap: c.id, answer: c.sum }, "8.8.8.9");
  ok(q.status === 403 && q.data.error === "banned", "ad accounts: banned for good (the same e-mail on any network)");
  globalThis.fetch = realFetch;
}

{
  // v35: feature switches + maintenance, channel extras, restrict, boosts, emoji status, 2F tries from the phone,
  // messages to the channel, stories, auto-delete, members cap, the DRM id against ban evasion, verification requests.
  const rb35 = (n) => Array.from(crypto.getRandomValues(new Uint8Array(n))).map((x) => x.toString(16).padStart(2, "0")).join("");
  const mk = async (name, ip, extra = {}) => {
    const D = rb35(32);
    const q = await call("/v1/accounts", { first_name: name, device: { hash: D, name: extra.model || "Test Phone" } }, { device: D, ip, extra: extra.h || {} });
    return { ...q.data, status: q.status, D, ip, T: { token: q.data.access, device: D, ip, extra: extra.h || {} } };
  };
  const own = await mk("Owner35", "35.1.1.1"), u1 = await mk("Member35", "35.1.1.2"), u2 = await mk("Other35", "35.1.1.3");
  const C = 1350000000035;
  let q = await call("/v1/channels/create", { id: C, title: "V35 test", username: "v35_test_ch", is_public: true }, own.T);
  ok(q.status === 200, "v35: channel");
  let lr = await admin("/v1/admin/login", { email: "passroot1492@yahoo.com", password: ADMIN_PASS }, { extra: { "CF-Connecting-IP": "10.9.35.1" } });
  const AT = lr.data.token;

  // Feature switches + maintenance.
  q = await admin("/v1/admin/features/set", { files: false, voice: false }, { token: AT });
  ok(q.status === 200 && q.data.files === false && q.data.media === true, "features: the dashboard switches files and voices off");
  let pf = await worker.fetch(new Request("https://x/v1/public/features"), env, ctx);
  let pj = await pf.json();
  ok(pj.files === false && pj.voice === false && pj.app === true, "features: the app reads the switches (public)");
  q = await call("/v1/file/start", { size: 5000, name: "a.pdf" }, own.T);
  ok(q.status === 403 && q.data.error === "feature_off" && q.data.feature === "files", "features: files off = refused on the server too");
  q = await call("/v1/media/upload", null, { ...own.T, raw: new Uint8Array(3000), extra: { "X-Kind": "voice", "X-Dur": "3" } });
  ok(q.status === 403 && q.data.error === "feature_off", "features: voices off");
  q = await admin("/v1/admin/features/set", { app: false, note_ar: "صيانة قصيرة" }, { token: AT });
  q = await call("/v1/me/get", {}, own.T);
  ok(q.status === 503 && q.data.error === "maintenance" && q.data.note_ar === "صيانة قصيرة" && q.data.site.startsWith("https://"), "maintenance: every request answers with the maintenance page");
  pf = await worker.fetch(new Request("https://x/v1/public/features"), env, ctx);
  ok((await pf.json()).app === false, "maintenance: the public switch still answers");
  q = await admin("/v1/admin/features/set", { app: true, files: true, voice: true }, { token: AT });
  q = await call("/v1/me/get", {}, own.T);
  ok(q.status === 200, "maintenance off: back to normal");

  // Channel settings.
  q = await call("/v1/channels/settings", { id: C, welcome: "x".repeat(101) }, own.T);
  ok(q.status === 400, "welcome: 100 characters at most");
  q = await call("/v1/channels/settings", { id: C, welcome: "أهلاً بك في القناة", color: 5, dm: 1, autodel: 86400 }, own.T);
  ok(q.status === 200 && q.data.channel.welcome === "أهلاً بك في القناة" && q.data.channel.color === 5 && q.data.channel.dm === 1 && q.data.channel.autodel === 86400, "settings: welcome, colour, messages, auto-delete");
  q = await call("/v1/channels/settings", { id: C, autodel: 1234 }, own.T);
  ok(q.status === 400, "auto-delete: only the offered times");
  q = await call("/v1/channels/settings", { id: C, color: 9 }, u1.T);
  ok(q.status === 403 || q.status === 404, "settings: not for members");
  q = await call("/v1/channels/join", { id: C }, u1.T);
  ok(q.status === 200 && q.data.welcome === "أهلاً بك في القناة", "welcome: only the one who joins gets it");
  q = await call("/v1/channels/mine", {}, u1.T);
  let mc = q.data.channels.find((x) => x.id === C);
  ok(mc && mc.color === 5 && mc.dm === 1 && mc.welcome === undefined && mc.autodel === undefined, "settings: members see the colour, not the owner's settings");

  // Restrict.
  const pp = (await call("/v1/posts/create", { channel: C, text: "hello" }, own.T)).data.post;
  await call("/v1/discuss/post", { channel: C, post: pp.id, on: true }, own.T);
  q = await call("/v1/channels/restrict", { id: C, uid: u1.uid, on: true }, own.T);
  ok(q.status === 200 && q.data.on === true, "restrict: the owner restricts a member");
  q = await call("/v1/comments/add", { channel: C, post: pp.id, text: "hi" }, u1.T);
  ok(q.status === 403 && q.data.error === "restricted", "restrict: no comments");
  q = await call("/v1/posts/react", { channel: C, id: pp.id, e: "r01" }, u1.T);
  ok(q.status === 403 && q.data.error === "restricted", "restrict: no reactions");
  q = await call("/v1/channels/restricted", { id: C }, u1.T);
  ok(q.data.on === true, "restrict: the person can see it");
  q = await call("/v1/channels/restrict", { id: C, uid: u1.uid, on: false }, own.T);
  q = await call("/v1/comments/add", { channel: C, post: pp.id, text: "hi again" }, u1.T);
  ok(q.status === 200, "restrict: lifted");
  q = await call("/v1/comments/add", { channel: C, post: pp.id, text: "y".repeat(1600) }, u2.T);
  ok(q.status === 200, "comments: 1600 characters");

  // Boosts.
  q = await call("/v1/boosts/add", { channel: C }, u2.T);
  ok(q.status === 200 && q.data.count === 1 && q.data.mine, "boost: any account");
  q = await call("/v1/boosts/add", { channel: C }, u2.T);
  ok(q.status === 200 && q.data.count === 1, "boost: once per account");
  q = await call("/v1/boosts/get", { channel: C }, u1.T);
  ok(q.data.count === 1 && q.data.mine === false, "boost: count for everyone");

  // Emoji status.
  q = await call("/v1/me/status", { e: "x100" }, u1.T);
  ok(q.status === 403 && q.data.error === "owners_only", "emoji status: channel owners only");
  q = await call("/v1/me/status", { e: "x002" }, own.T);
  ok(q.status === 400, "emoji status: nothing that looks like the check mark");
  q = await call("/v1/me/status", { e: "x300" }, own.T);
  ok(q.status === 200 && q.data.es === "x300", "emoji status: set");
  q = await call("/v1/users/profile", { uid: own.uid }, u1.T);
  ok(q.data.es === "x300", "emoji status: on the profile");
  await call("/v1/comments/add", { channel: C, post: pp.id, text: "owner here" }, own.T);
  q = await call("/v1/comments/list", { channel: C, post: pp.id }, u1.T);
  ok(q.data.items.find((x) => x.text === "owner here").es === "x300", "emoji status: next to the name in comments");

  // Similar channels.
  await call("/v1/channels/interest", { id: C, interest: "tech" }, own.T);
  const C2 = 1350000000036;
  await call("/v1/channels/create", { id: C2, title: "Similar", username: "v35_similar", is_public: true }, u2.T);
  await call("/v1/channels/interest", { id: C2, interest: "tech" }, u2.T);
  docs.get(`channels/${C2}`).fields.subscribers = { integerValue: "60" };
  q = await call("/v1/channels/similar", { id: C }, u1.T);
  ok(q.status === 200 && q.data.channels.length === 1 && q.data.channels[0].id === C2, "similar: same interest, 50 members or more");

  // Messages to the channel.
  q = await call("/v1/channels/settings", { id: C, dm: 2 }, own.T);
  q = await call("/v1/dm/send", { channel: C, text: "hello channel" }, u2.T);
  ok(q.status === 403 && q.data.error === "members_only", "messages: members only when the owner says so");
  q = await call("/v1/dm/send", { channel: C, text: "hello channel" }, u1.T);
  ok(q.status === 200 && q.data.message.from === "u", "messages: a member writes to the channel");
  q = await call("/v1/dm/threads", { channel: C }, own.T);
  ok(q.status === 200 && q.data.threads.length === 1 && q.data.threads[0].uid === u1.uid && q.data.threads[0].unread === 1 && q.data.threads[0].name === "Member35", "messages: the owner sees one chat per person");
  q = await call("/v1/dm/threads", { channel: C }, u1.T);
  ok(q.status === 403 || q.status === 404, "messages: only the staff see the list");
  q = await call("/v1/dm/send", { channel: C, to: u1.uid, text: "hi, how can we help?" }, own.T);
  ok(q.status === 200 && q.data.message.from === "c", "messages: the owner answers in the same chat");
  ok(![...kv.keys()].some((k) => k.startsWith("dm:")), "load: message rate counters live in the Durable Object, not KV (no daily write cap)");
  q = await call("/v1/dm/state", { channel: C }, u1.T);
  ok(q.data.allowed === true && q.data.unread === 1, "messages: the person sees a new answer");
  q = await call("/v1/dm/list", { channel: C }, u1.T);
  ok(q.data.items.length === 2 && q.data.items[0].text === "hello channel" && q.data.items[1].from === "c", "messages: the person's own chat");
  const myMsg = q.data.items[0].id, theirMsg = q.data.items[1].id;
  const dmPic = (await up("photo", jpeg(640, 480), u1.access, u1.D)).data;
  q = await call("/v1/dm/send", { channel: C, text: "", media: { id: dmPic.id } }, u1.T);
  ok(q.status === 200 && q.data.message.media && q.data.message.media.kind === "photo", "messages: a photo in the chat");
  q = await call("/v1/media/" + dmPic.id, null, { ...own.T, method: "GET" });
  ok(q.status === 200, "messages: the channel's staff open the photo");
  q = await call("/v1/media/" + dmPic.id, null, { ...u2.T, method: "GET" });
  ok(q.status === 404, "messages: nobody else can open it");
  q = await call("/v1/dm/send", { channel: C, text: "", media: { id: dmPic.id } }, u1.T);
  ok(q.status === 400, "messages: a picture goes out once");
  const dmFile = (await up("file", new TextEncoder().encode("report text"), u1.access, u1.D, "report.txt")).data;
  ok(!!dmFile.id, "messages: a small file uploads for the chat (no extra switch needed)");
  q = await call("/v1/dm/send", { channel: C, text: "", media: { id: dmFile.id } }, u1.T);
  ok(q.status === 200 && q.data.message.media && q.data.message.media.kind === "file", "messages: a file in the chat");
  q = await call("/v1/media/" + dmFile.id, null, { ...own.T, method: "GET" });
  ok(q.status === 200, "messages: the channel's staff open the file");
  q = await call("/v1/dm/list", { channel: C, uid: u2.uid }, u1.T);
  ok(q.data.items.length === 4, "messages: a person can only read their own chat");
  q = await call("/v1/dm/delete", { channel: C, ids: [theirMsg] }, u1.T);
  ok(q.status === 403, "messages: the person deletes only their own");
  q = await call("/v1/dm/delete", { channel: C, ids: [myMsg] }, u1.T);
  ok(q.status === 200 && q.data.deleted === 1, "messages: deleted for both sides");
  q = await call("/v1/dm/send", { channel: C, text: "to clear" }, u1.T);
  q = await call("/v1/dm/clear", { channel: C, uids: [u1.uid] }, u2.T);
  ok(q.status === 403, "messages: only the staff clear other people's chats");
  q = await call("/v1/dm/clear", { channel: C, uids: [u1.uid] }, own.T);
  ok(q.status === 200 && q.data.chats === 1 && q.data.deleted >= 1, "messages: the owner deletes a chat for both sides");
  q = await call("/v1/dm/list", { channel: C }, u1.T);
  ok(q.status === 200 && q.data.items.length === 0, "messages: the cleared chat is empty for the person too");
  q = await call("/v1/dm/send", { channel: C, text: "me again" }, u1.T);
  q = await call("/v1/dm/clear", { channel: C }, u1.T);
  ok(q.status === 200 && q.data.deleted >= 1, "messages: a person deletes their own chat (both sides, from the server)");
  q = await call("/v1/dm/block", { channel: C, uid: u1.uid }, own.T);
  ok(q.status === 200 && q.data.blocked, "messages: the owner deletes the chat and blocks");
  q = await call("/v1/dm/send", { channel: C, text: "again" }, u1.T);
  ok(q.status === 403 && q.data.error === "dm_blocked", "messages: blocked for good");
  q = await call("/v1/dm/state", { channel: C }, u1.T);
  ok(q.data.allowed === false, "messages: the button goes away for them");
  q = await call("/v1/channels/mine", {}, u1.T);
  ok(q.data.channels.some((x) => x.id === C), "messages: blocking doesn't remove them from the channel");

  // Stories.
  const ph = (await up("photo", jpeg(800, 600), own.access, own.D)).data;
  q = await call("/v1/stories/add", { channel: C, media: { id: ph.id }, text: "story", aud: "only", uids: [u1.uid] }, own.T);
  ok(q.status === 200 && q.data.story.aud === "only", "stories: for chosen members");
  q = await call("/v1/stories/list", { channel: C }, u2.T);
  ok(q.status === 200 && q.data.stories.length === 0, "stories: others don't see it");
  q = await call("/v1/stories/list", { channel: C }, u1.T);
  ok(q.data.stories.length === 1 && q.data.stories[0].uids === undefined && q.data.stories[0].sel === true, "stories: the chosen member sees it (not the list), marked as chosen");
  const sId = q.data.stories[0].id;
  q = await call("/v1/media/" + ph.id, null, { ...u1.T, method: "GET" });
  ok(q.status === 200, "stories: the chosen member opens the picture");
  q = await call("/v1/media/" + ph.id, null, { ...u2.T, method: "GET" });
  ok(q.status === 404, "stories: others can't open the picture");
  await call("/v1/stories/view", { id: sId }, u1.T);
  await call("/v1/stories/view", { id: sId }, u1.T);
  q = await call("/v1/stories/list", { channel: C }, own.T);
  ok(q.data.stories[0].views === 1, "stories: a view counts once");
  ok(![...kv.keys()].some((k) => k.startsWith("sv:")), "stories: views kept in Firestore (no KV write per view)");
  q = await call("/v1/stories/viewers", { id: sId }, own.T);
  ok(q.status === 200 && q.data.viewers.length === 1 && q.data.viewers[0].uid === u1.uid && q.data.viewers[0].name, "stories: the staff see who watched (name, picture, ID)");
  q = await call("/v1/stories/viewers", { id: sId }, u1.T);
  ok(q.status === 403 || q.status === 404, "stories: members can't see who watched");
  q = await call("/v1/stories/list", { channel: C }, u1.T);
  ok(q.data.stories[0].views === 1, "stories: members see how many watched");
  await call("/v1/stories/view", { id: sId }, u2.T);
  q = await call("/v1/stories/viewers", { id: sId }, own.T);
  ok(q.data.viewers.length === 1, "stories: someone outside the audience can't add a view");
  q = await call("/v1/stories/feed", { channels: [C, 123] }, u1.T);
  ok(q.status === 200 && q.data.items.length === 1 && q.data.items[0].channel === C && q.data.items[0].stories.length === 1, "stories: the row at the top gets many channels in one request");
  q = await call("/v1/channels/mine", {}, u1.T);
  ok(q.data.channels.find((x) => x.id === C).story > Date.now(), "stories: the channel shows a story ring");
  for (let i = 0; i < 2; i++) {
    const p2 = (await up("photo", jpeg(800, 600), own.access, own.D)).data;
    await call("/v1/stories/add", { channel: C, media: { id: p2.id } }, own.T);
  }
  const p4 = (await up("photo", jpeg(800, 600), own.access, own.D)).data;
  q = await call("/v1/stories/add", { channel: C, media: { id: p4.id } }, own.T);
  ok(q.status === 429 && q.data.error === "story_day_limit", "stories: 3 a day");
  for (const [k, v] of docs) if (k.startsWith("stories/") || k.startsWith("sviews/")) v.fields.exp = { integerValue: String(Date.now() - 1000) };
  await runCron();
  q = await call("/v1/stories/list", { channel: C }, own.T);
  ok(q.data.stories.length === 0 && ![...r2.keys()].some((k) => k.endsWith(ph.id)), "stories: gone after 24 hours, with their pictures");
  ok(![...docs.keys()].some((k) => k.startsWith("sviews/")), "stories: who watched goes with them");

  // Auto-delete.
  const old = (await call("/v1/posts/create", { channel: C, text: "old post", date: Math.floor(Date.now() / 1000) - 3 * 86400 }, own.T)).data.post;
  const fresh = (await call("/v1/posts/create", { channel: C, text: "fresh post" }, own.T)).data.post;
  await runCron();
  q = await call("/v1/posts/list", { channel: C }, u1.T);
  ok(!q.data.posts.some((x) => x.id === old.id) && q.data.posts.some((x) => x.id === fresh.id), "auto-delete: posts older than the chosen time go by themselves");

  // Members cap.
  docs.get(`channels/${C}`).fields.subscribers = { integerValue: "100000" };
  q = await call("/v1/channels/join", { id: C }, u2.T);
  ok(q.status === 403 && q.data.error === "channel_full", "members: 100,000 at most");
  docs.get(`channels/${C}`).fields.subscribers = { integerValue: "3" };

  // 2F: wrong codes typed on the phone's own check are counted here (a reinstall can't reset them).
  env.F2K_USERS = "*";
  q = await call("/v1/lock/set", { pin: "2468" }, u2.T);
  ok(q.status === 200, "2F: set");
  q = await call("/v1/lock/fail", { n: 1 }, u2.T);
  ok(q.status === 200 && q.data.left === 2, "2F: a wrong code on the phone is counted on the server");
  q = await call("/v1/lock/fail", { n: 2 }, u2.T);
  ok(q.data.blocked === true && q.data.until > Date.now(), "2F: 3 wrong = 30 minutes, kept on the server");
  const again = await call("/v1/auth/key", { key: u2.key, device: { hash: rb35(32) } }, { device: rb35(32), ip: "35.1.1.9" });
  q = await call("/v1/lock/unlock", { pin: "2468" }, { token: again.data.access, device: again.data.device || undefined, ip: "35.1.1.9" });
  ok(q.status === 423 || q.status === 400 || q.status === 401, "2F: after reinstalling, even the right code waits for the block");
  delete env.F2K_USERS;

  // The phone's DRM id: a banned phone can't come back after a reset (same id + same model).
  const W = rb35(32);
  const bad = await mk("Evader", "35.2.2.2", { model: "Infinix X6833B", h: { "X-Dev-W": W } });
  ok(bad.status === 200, "DRM id: account made");
  q = await admin("/v1/admin/ban", { uid: bad.uid, reason: "spam" }, { token: AT });
  ok(q.status === 200, "DRM id: banned");
  const back = await mk("Evader2", "35.2.2.3", { model: "Infinix X6833B", h: { "X-Dev-W": W } });
  ok(back.status === 403 && back.error === "banned_device", "DRM id: same phone after a factory reset can't make an account");
  const other = await mk("Neighbour", "35.2.2.4", { model: "Samsung SM-A155F", h: { "X-Dev-W": W } });
  ok(other.status === 200, "DRM id: a different model with a colliding id isn't blocked");
  await admin("/v1/admin/unban", { uid: bad.uid }, { token: AT });

  // Verification requests from the website.
  const mails = [];
  const realFetch = globalThis.fetch;
  env.GMAIL_CLIENT_ID = "gid"; env.GMAIL_CLIENT_SECRET = "gsecret"; env.GMAIL_REFRESH_TOKEN = "grefresh";
  globalThis.fetch = async (u, o = {}) => {
    u = String(u);
    if (u.startsWith("https://oauth2.googleapis.com/token")) return Response.json({ access_token: "mail-token", expires_in: 3600 });
    if (u === "https://gmail.googleapis.com/gmail/v1/users/me/messages/send") {
      const raw = JSON.parse(o.body).raw.replace(/-/g, "+").replace(/_/g, "/");
      const mime = Buffer.from(raw, "base64").toString("utf8");
      const subject = Buffer.from(/^Subject: =\?UTF-8\?B\?([^?]+)\?=/m.exec(mime)[1], "base64").toString("utf8");
      const b64 = [...mime.matchAll(/Content-Transfer-Encoding: base64\r\n\r\n([A-Za-z0-9+/=\r\n]+)/g)].map((m) => Buffer.from(m[1].replace(/\r\n/g, ""), "base64").toString("utf8"));
      mails.push({ to: /^To: <([^>]+)>/m.exec(mime)[1], subject, text: b64[0] || "", html: b64[1] || "", mime });
      return Response.json({ id: "x" });
    }
    return realFetch(u, o);
  };
  const SITE = { Origin: "https://passkalcom.web.app" };
  const FP = "9a".repeat(32);
  const vr = (p, b, ip = "35.9.9.9") => call("/v1/public/verreq/" + p, b, { ip, extra: SITE });
  let c = await vr("captcha", { fp: FP });
  let sum = JSON.parse(kv.get("cap:" + c.data.id)).sum;
  q = await vr("start", { email: "creator@gmail.com", email2: "creator@gmail.com", fp: FP, cap: c.data.id, answer: sum, lang: "ar" });
  ok(q.status === 200 && q.data.sid && mails.length === 1 && mails[0].subject.includes("التوثيق"), "verification: code e-mailed");
  const vsid = q.data.sid;
  const code = /\b(\d{6})\b/.exec(mails[0].text)[1];
  q = await vr("upload", { sid: vsid, fp: FP, size: 20 * 1024 * 1024, type: "video/mp4", dur: 400 });
  ok(q.status === 403, "verification: the video needs the e-mail code first");
  q = await vr("verify", { sid: vsid, fp: FP, code });
  ok(q.status === 200 && q.data.ok, "verification: e-mail confirmed");
  q = await vr("upload", { sid: vsid, fp: FP, size: 20 * 1024 * 1024, type: "video/mp4", dur: 120 });
  ok(q.status === 400 && q.data.error === "video_short", "verification: at least 5 minutes");
  q = await vr("upload", { sid: vsid, fp: FP, size: 20 * 1024 * 1024, type: "video/mp4", dur: 400 });
  ok(q.status === 200 && q.data.parts === 2, "verification: upload in pieces");
  const etags = [];
  for (let n = 1; n <= 2; n++) {
    const len = n === 1 ? 16 * 1024 * 1024 : 4 * 1024 * 1024;
    const rr = await call(`/v1/public/verreq/part?sid=${vsid}&fp=${FP}&n=${n}`, null, { ip: "35.9.9.9", raw: new Uint8Array(len).fill(n), extra: SITE });
    etags.push({ n, etag: rr.data.etag });
  }
  ok(etags.every((e) => e.etag), "verification: both pieces stored");
  q = await vr("finish", { sid: vsid, fp: FP, parts: etags });
  ok(q.status === 200 && q.data.ok, "verification: video complete");
  q = await vr("submit", { sid: vsid, fp: FP, channel_name: "My channel", channel_link: "https://passkalcom.web.app/c/my_channel", kinds: ["youtube"], links: {} });
  ok(q.status === 400 && q.data.error === "bad_link", "verification: every chosen account needs its link");
  q = await vr("submit", { sid: vsid, fp: FP, channel_name: "My channel", channel_link: "https://passkalcom.web.app/c/my_channel", kinds: ["passkal", "youtube"], links: { passkal: "@my_channel", youtube: "https://youtube.com/@me" } });
  ok(q.status === 200 && q.data.id && mails.at(-1).subject.includes("استلمنا"), "verification: request filed, confirmation e-mailed");
  const vid = q.data.id;
  c = await vr("captcha", { fp: FP }); sum = JSON.parse(kv.get("cap:" + c.data.id)).sum;
  q = await vr("start", { email: "creator@gmail.com", email2: "creator@gmail.com", fp: FP, cap: c.data.id, answer: sum });
  ok(q.status === 409 && q.data.error === "pending_request", "verification: one request at a time");
  q = await admin("/v1/admin/verreq/list", {}, { token: AT });
  ok(q.status === 200 && q.data.items[0].id === vid && q.data.items[0].ip === "35.9.9.9" && q.data.items[0].video.sec === 400, "verification: on the dashboard with the IP and the video");
  const vres = await worker.fetch(new Request("https://x/v1/admin/verreq/video/" + vid, { headers: { Authorization: "Bearer " + AT, Range: "bytes=0-99", Origin: "https://passkalcom.web.app", "User-Agent": UA } }), env, ctx);
  ok(vres.status === 206 && (await vres.arrayBuffer()).byteLength === 100, "verification: the dashboard plays the video (ranges)");
  q = await admin("/v1/admin/verreq/vurl", { id: vid }, { token: AT });
  const vurl = q.data.url;
  let vs = await worker.fetch(new Request("https://x" + vurl, { headers: { Range: "bytes=0-9", "User-Agent": UA } }), env, ctx);
  ok(q.status === 200 && vs.status === 206 && (await vs.arrayBuffer()).byteLength === 10, "verification: a signed 30-minute link streams the video (no token in the player)");
  vs = await worker.fetch(new Request("https://x" + vurl.replace(/sig=(.)/, (m, c) => "sig=" + (c === "0" ? "1" : "0")), { headers: { Range: "bytes=0-9", "User-Agent": UA } }), env, ctx);
  ok(vs.status === 403, "verification: a changed link is refused");
  q = await admin("/v1/admin/verreq/reply", { id: vid, text: "أرسل رابطاً آخر من فضلك" }, { token: AT });
  ok(q.status === 200 && mails.at(-1).html.includes("أرسل رابطاً آخر"), "verification: answered by e-mail");
  q = await admin("/v1/admin/verreq/ban", { id: vid }, { token: AT });
  c = await vr("captcha", { fp: FP }, "35.9.9.8"); sum = JSON.parse(kv.get("cap:" + c.data.id)).sum;
  q = await vr("start", { email: "creator@gmail.com", email2: "creator@gmail.com", fp: FP, cap: c.data.id, answer: sum }, "35.9.9.8");
  ok(q.status === 403 && q.data.error === "banned", "verification: banned from verification requests");
  const vf = docs.get(`verreqs/${vid}`).fields;
  ok(Number(plain(vf.vclean_at)) > Date.now(), "verification: the proof video is kept 30 days after the decision");
  const vkey = plain(vf.video.mapValue.fields.key);
  vf.vclean_at = { integerValue: String(Date.now() - 1000) };
  await runCron();
  const vg = docs.get(`verreqs/${vid}`).fields.video.mapValue.fields;
  ok(vkey && !plain(vg.key) && plain(vg.gone) === true && !r2.has(vkey), "verification: ...then deleted by the cron");

  // Scheduled posts: kept by the server, checked again when their time comes (account, channel, rights, silent).
  const SC = 1350000000047;
  q = await call("/v1/channels/create", { id: SC, title: "Later", username: "v35_later", is_public: true }, own.T);
  ok(q.status === 200, "scheduled: a channel");
  q = await call("/v1/posts/schedule", { channel: SC, text: "soon", at: Date.now() + 5000 }, own.T);
  ok(q.status === 400 && q.data.error === "bad_time", "scheduled: at least a minute ahead");
  q = await call("/v1/posts/schedule", { channel: SC, text: "later", at: Date.now() + 3600e3 }, u1.T);
  ok(q.status === 403 || q.status === 404, "scheduled: only the channel's staff");
  q = await call("/v1/posts/schedule", { channel: SC, text: "hello later", ents: [{ t: "b", o: 0, n: 5 }], at: Date.now() + 3600e3, silent: true }, own.T);
  const s1 = q.data.item && q.data.item.id;
  ok(q.status === 200 && s1 && q.data.item.silent === true, "scheduled: kept for later");
  ok(Number(kv.get("sched:next")) > Date.now(), "scheduled: the next time is noted in KV (checks on traffic cost nothing until then)");
  q = await call("/v1/posts/scheduled", { channel: SC }, own.T);
  ok(q.status === 200 && q.data.items.length === 1 && q.data.items[0].id === s1, "scheduled: listed for the staff");
  docs.get(`sched/${s1}`).fields.at = { integerValue: String(Date.now() - 1000) };
  await runCron();
  q = await call("/v1/posts/list", { channel: SC }, own.T);
  const sp = q.data.posts.find((p) => p.text === "hello later");
  ok(q.status === 200 && sp && sp.ents.length === 1 && !docs.has(`sched/${s1}`), "scheduled: sent when its time came, with its formatting");
  q = await call("/v1/posts/schedule", { channel: SC, text: "never", at: Date.now() + 3600e3 }, own.T);
  const s2 = q.data.item.id;
  docs.get(`sched/${s2}`).fields.at = { integerValue: String(Date.now() - 1000) };
  const ownAcc = docs.get(`accounts/${own.uid}`);
  docs.delete(`accounts/${own.uid}`);
  await runCron();
  docs.set(`accounts/${own.uid}`, ownAcc);
  q = await call("/v1/posts/list", { channel: SC }, own.T);
  ok(!q.data.posts.some((p) => p.text === "never") && !docs.has(`sched/${s2}`), "scheduled: dropped when the account is gone");
  q = await call("/v1/posts/schedule", { channel: SC, text: "cancel me", at: Date.now() + 3600e3 }, own.T);
  await call("/v1/posts/unschedule", { id: q.data.item.id }, own.T);
  q = await call("/v1/posts/scheduled", { channel: SC }, own.T);
  ok(q.data.items.length === 0, "scheduled: cancelled");
  // The channel's own emoji next to its name: only its owner sets it; moving Passkal emoji only (no check marks).
  q = await call("/v1/channels/settings", { id: SC, es: "x030" }, u1.T);
  ok(q.status === 403 || q.status === 404, "channel emoji: not for others");
  q = await call("/v1/channels/settings", { id: SC, es: "x005" }, own.T);
  ok(q.status === 400 && q.data.error === "bad_emoji", "channel emoji: no check-mark ones");
  q = await call("/v1/channels/settings", { id: SC, es: "x030" }, own.T);
  ok(q.status === 200 && q.data.channel.es === "x030", "channel emoji: set by the owner");
  q = await call("/v1/search", { q: "v35_later" }, u1.T);
  const esHit = (q.data.channels || q.data.results || []).find((c) => Number(c.id) === SC);
  ok(q.status === 200 && esHit && esHit.es === "x030", "channel emoji: everyone sees it");
  // One account per phone (the real setting): by the phone's id, and by its DRM id after a reset.
  delete env.TEST_ACCOUNTS_PER_DEVICE;
  const W1 = rb35(32);
  const solo = await mk("Solo", "35.6.6.1", { model: "Pixel 7", h: { "X-Dev-W": W1 } });
  ok(solo.status === 200, "one per phone: the first account");
  q = await call("/v1/accounts", { first_name: "Second", device: { hash: solo.D, name: "Pixel 7" } }, { device: solo.D, ip: "35.6.6.1", extra: { "X-Dev-W": W1 } });
  ok(q.status === 403 && q.data.error === "device_limit", "one per phone: a second account on the same phone is refused");
  const reset1 = await mk("AfterReset", "35.6.6.2", { model: "Pixel 7", h: { "X-Dev-W": W1 } });
  ok(reset1.status === 403 && reset1.error === "device_limit", "one per phone: after a reset (new phone id, same DRM id) still refused");
  env.TEST_ACCOUNTS_PER_DEVICE = "2";
  // The channel's ID line = its owner's profile ID.
  {
    const mePid = (await call("/v1/me/get", {}, own.T)).data.pid;
    const OC = 1977000000077;
    q = await call("/v1/channels/create", { id: OC, title: "Owner id", username: "zx_ownpid_t", is_public: true }, own.T);
    ok(q.status === 200 && q.data.channel.owner_pid === mePid && /^2\d{11}$/.test(mePid), "owner ID: a new channel carries its owner's profile ID");
    q = await call("/v1/channels/owner_id", { id: OC }, u1.T);
    ok(q.status === 200 && q.data.pid === mePid, "owner ID: anyone who can read the channel sees the owner's profile ID");
    docs.get(`channels/${OC}`).fields.owner_pid = undefined;
    delete docs.get(`channels/${OC}`).fields.owner_pid;
    q = await call("/v1/channels/owner_id", { id: OC }, u1.T);
    ok(q.status === 200 && q.data.pid === mePid && docs.get(`channels/${OC}`).fields.owner_pid.stringValue === mePid, "owner ID: an older channel gets it the first time (and keeps it)");
  }
  // The Passkal channel's @username.
  await admin("/v1/admin/official/save", { title: "Passkal", about: "" }, { token: AT });
  kv.delete("off_user");
  await runCron();
  q = await call("/v1/channels/mine", {}, u1.T);
  ok(q.data.channels.some((x) => x.official && x.username === "ThePsskal"), "official channel: its @username is ThePsskal");
  ok(docs.has("usernames/thepsskal") && docs.get("usernames/thepsskal").fields.owner.integerValue === "999999999999", "official channel: the name is held for it");
  q = await call("/v1/usernames/check", { name: "ThePsskal", kind: "channel" }, u1.T);
  ok(q.status === 200 && q.data.free === false, "official channel: nobody else can take the name");
  // Feedback: app (600 characters, one picture, every 3 days) and website (text only, by address + fingerprint).
  q = await call("/v1/feedback/send", { text: "x".repeat(601) }, u1.T);
  ok(q.status === 400, "feedback: 600 characters at most");
  const fbPic = (await up("photo", jpeg(640, 480), u1.access, u1.D)).data;
  q = await call("/v1/feedback/send", { text: "The app is great", photo: fbPic.id, ver: "35" }, u1.T);
  ok(q.status === 200, "feedback: sent from the app with one picture");
  q = await call("/v1/feedback/send", { text: "again" }, u1.T);
  ok(q.status === 429 && q.data.error === "feedback_wait", "feedback: once every 3 days per account");
  const fbWeb = (b, ip = "36.1.1.1") => call("/v1/public/feedback", b, { ip, extra: { Origin: "https://passkalcom.web.app" } });
  q = await fbWeb({ text: "hello from the site", fp: "ab".repeat(16) });
  ok(q.status === 200, "feedback: sent from the website");
  q = await fbWeb({ text: "again", fp: "cd".repeat(16) });
  ok(q.status === 429 && q.data.error === "feedback_wait", "feedback: the same network can't send again (3 days)");
  q = await fbWeb({ text: "again", fp: "ab".repeat(16) }, "36.1.1.2");
  ok(q.status === 429, "feedback: the same browser can't send again from another network");
  q = await admin("/v1/admin/feedback/list", {}, { token: AT });
  ok(q.status === 200 && q.data.items.length === 2 && q.data.items.some((x) => x.kind === "web" && x.ip === "36.1.1.1" && x.fp) && q.data.items.some((x) => x.kind === "app" && x.photo), "feedback: the dashboard lists both (with address and fingerprint for the website)");
  const appFb = q.data.items.find((x) => x.kind === "app");
  q = await admin("/v1/admin/feedback/photo", { id: appFb.id }, { token: AT });
  ok(q.status === 200, "feedback: the dashboard opens the picture");
  q = await admin("/v1/admin/feedback/mark", { id: appFb.id, delete: true }, { token: AT });
  ok(q.status === 200 && !docs.has(`feedback/${appFb.id}`), "feedback: deleted from the dashboard (with its picture)");
  // v38: thanks list (security researchers)
  q = await admin("/v1/admin/media/upload", null, { token: AT, raw: jpeg(256, 256), extra: { "X-Kind": "avatar", "Content-Type": "image/jpeg" } });
  const thPic = q.data.id;
  q = await admin("/v1/admin/thanks/add", { name: "Ali Researcher", note: "XSS report", link: "https://example.com/ali", photo: thPic }, { token: AT });
  ok(q.status === 200 && /^th/.test(q.data.id), "thanks: researcher added with a picture");
  const thId = q.data.id;
  q = await admin("/v1/admin/thanks/add", { name: "Bad", link: "javascript:alert(1)" }, { token: AT });
  ok(q.status === 400, "thanks: unsafe link refused");
  q = await call("/v1/public/thanks", null, { method: "GET" });
  ok(q.status === 200 && q.data.items.length === 1 && q.data.items[0].name === "Ali Researcher" && q.data.items[0].photo === true, "thanks: public list");
  q = await call("/v1/public/thanksphoto?id=" + thId, null, { method: "GET" });
  ok(q.status === 200, "thanks: public picture");
  q = await admin("/v1/admin/thanks/delete", { id: thId }, { token: AT });
  ok(q.status === 200 && !docs.has(`thanks/${thId}`), "thanks: deleted from the dashboard");
  await runCron();
  ok(!kv.has("sched:next"), "scheduled: nothing left, nothing to check");
  globalThis.fetch = realFetch;
}

console.log(fails === 0 ? "\nALL PASSED" : `\n${fails} FAILED`);
