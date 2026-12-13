/* ---------------- iPhone web app (PWA): gateway trust, web push, settings ---------------- */

const PWA_CFG_KEY = "pwa_cfg";
const WEB_TOKEN_MAX = 1400;
const WEB_SEND_NOW = 40;

function gatewayOf(request, env) {
  const key = String(env.PWA_GATE_KEY || "");
  if (key.length < 32) return null;
  const got = request.headers.get("X-Pwa-Gate") || "";
  if (!got || !safeEqual(got, key)) return null;
  return {
    pf: "ios",
    ip: String(request.headers.get("X-Client-IP") || "0.0.0.0").slice(0, 64),
    country: String(request.headers.get("X-Client-Country") || "XX").slice(0, 4),
  };
}

async function pwaConfig(env) {
  try {
    return JSON.parse((await env.LIMITS.get(PWA_CFG_KEY)) || "null") || { on: true, note: "" };
  } catch {
    return { on: true, note: "" };
  }
}

async function pwaPublic(env) {
  const c = await pwaConfig(env);
  return json({ on: c.on !== false, note: c.note || "", vapid: await vapidPublic(env) });
}

async function adminPwa(b, admin, env, fs) {
  const on = b.on !== false;
  const note = String(b.note || "").replace(/[\u0000-\u001f<>]/g, "").trim().slice(0, 300);
  await env.LIMITS.put(PWA_CFG_KEY, JSON.stringify({ on, note, at: Date.now() }));
  await audit(fs, admin, "pwa", on ? "on" : "off", note);
  return json({ on, note });
}

function b64u(bytes) {
  let s = "";
  for (const x of bytes) s += String.fromCharCode(x);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function unb64u(s) {
  const t = String(s).replace(/-/g, "+").replace(/_/g, "/");
  const pad = t.length % 4 ? "=".repeat(4 - (t.length % 4)) : "";
  return Uint8Array.from(atob(t + pad), (c) => c.charCodeAt(0));
}

let vapidMem = null;

async function vapidKeys(env) {
  if (vapidMem) return vapidMem;
  let jwk = null;
  if (env.VAPID_PRIVATE_JWK) {
    try { jwk = JSON.parse(env.VAPID_PRIVATE_JWK); } catch {}
  }
  if (!jwk) {
    try { jwk = JSON.parse((await env.LIMITS.get("vapid_jwk")) || "null"); } catch {}
  }
  if (!jwk) {
    const kp = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
    jwk = await crypto.subtle.exportKey("jwk", kp.privateKey);
    await env.LIMITS.put("vapid_jwk", JSON.stringify(jwk));
  }
  const priv = await crypto.subtle.importKey("jwk", jwk, { name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]);
  const pub = new Uint8Array(65);
  pub[0] = 4;
  pub.set(unb64u(jwk.x), 1);
  pub.set(unb64u(jwk.y), 33);
  vapidMem = { priv, pub };
  return vapidMem;
}

async function vapidPublic(env) {
  try {
    return b64u((await vapidKeys(env)).pub);
  } catch {
    return "";
  }
}

async function vapidAuth(env, endpoint) {
  const k = await vapidKeys(env);
  const aud = new URL(endpoint).origin;
  const head = b64u(new TextEncoder().encode(JSON.stringify({ typ: "JWT", alg: "ES256" })));
  const body = b64u(new TextEncoder().encode(JSON.stringify({ aud, exp: Math.floor(Date.now() / 1000) + 12 * 3600, sub: String(env.VAPID_SUBJECT || "mailto:support@passkal.app") })));
  const sig = new Uint8Array(await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, k.priv, new TextEncoder().encode(`${head}.${body}`)));
  return `vapid t=${head}.${body}.${b64u(sig)}, k=${b64u(k.pub)}`;
}

async function hkdf(salt, ikm, info, len) {
  const key = await crypto.subtle.importKey("raw", ikm, "HKDF", false, ["deriveBits"]);
  return new Uint8Array(await crypto.subtle.deriveBits({ name: "HKDF", hash: "SHA-256", salt, info }, key, len * 8));
}

function concat(...parts) {
  const n = parts.reduce((s, p) => s + p.length, 0);
  const out = new Uint8Array(n);
  let o = 0;
  for (const p of parts) { out.set(p, o); o += p.length; }
  return out;
}

async function webPushEncrypt(p256dh, authSecret, payload) {
  const ua = unb64u(p256dh);
  const auth = unb64u(authSecret);
  const eph = await crypto.subtle.generateKey({ name: "ECDH", namedCurve: "P-256" }, true, ["deriveBits"]);
  const asPub = new Uint8Array(await crypto.subtle.exportKey("raw", eph.publicKey));
  const uaKey = await crypto.subtle.importKey("raw", ua, { name: "ECDH", namedCurve: "P-256" }, false, []);
  const shared = new Uint8Array(await crypto.subtle.deriveBits({ name: "ECDH", public: uaKey }, eph.privateKey, 256));
  const enc = new TextEncoder();
  const ikm = await hkdf(auth, shared, concat(enc.encode("WebPush: info\0"), ua, asPub), 32);
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const cek = await hkdf(salt, ikm, enc.encode("Content-Encoding: aes128gcm\0"), 16);
  const nonce = await hkdf(salt, ikm, enc.encode("Content-Encoding: nonce\0"), 12);
  const key = await crypto.subtle.importKey("raw", cek, "AES-GCM", false, ["encrypt"]);
  const plain = concat(enc.encode(payload), new Uint8Array([2]));
  const ct = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv: nonce }, key, plain));
  const rs = new Uint8Array([0, 0, 16, 0]);
  return concat(salt, rs, new Uint8Array([65]), asPub, ct);
}

function webToken(t) {
  try {
    const o = JSON.parse(new TextDecoder().decode(unb64u(t)));
    if (!/^https:\/\/[A-Za-z0-9.-]+(:\d+)?\//.test(o.e || "") || !o.k || !o.a) return null;
    const host = new URL(o.e).hostname;
    if (!/(^|\.)push\.apple\.com$|(^|\.)googleapis\.com$|(^|\.)mozilla\.com$|(^|\.)notify\.windows\.com$/.test(host)) return null;
    return o;
  } catch {
    return null;
  }
}

async function webPushSend(env, token, data) {
  const o = webToken(token);
  if (!o) return 410;
  try {
    const body = await webPushEncrypt(o.k, o.a, JSON.stringify(data));
    const r = await fetch(o.e, {
      method: "POST",
      headers: { Authorization: await vapidAuth(env, o.e), "Content-Encoding": "aes128gcm", "Content-Type": "application/octet-stream", TTL: "86400", Urgency: "normal" },
      body,
    });
    count(`push_web_send_${r.ok ? "ok" : "err"}`);
    return r.status;
  } catch (e) {
    count("push_web_send_err");
    return 0;
  }
}

async function webSubKey(token) {
  return (await sha256Hex(`wp|${token}`)).slice(0, 32);
}

async function webSub(env, fs, topicId, token, on) {
  const k = `wp/${topicId}_${await webSubKey(token)}`;
  if (fs) fs.calls = (fs.calls || 0) + 1;
  const client = fs && fs.commit ? fs : await firestore(env);
  await client.commit([on ? client.set(k, { ch: Number(topicId), t: token, at: new Date() }) : client.del(k)]);
  return true;
}

async function webPushPost(env, id, name, body) {
  const fs = await firestore(env);
  const subs = await fs.query("wp", { field: "ch", op: "EQUAL", value: Number(id) }, WEB_SEND_NOW + 1, { orderBy: "__name__" });
  const now = subs.slice(0, WEB_SEND_NOW);
  const gone = [];
  await Promise.all(now.map(async (d) => {
    const st = await webPushSend(env, d.data.t, { t: name, b: body, c: String(id) });
    if (st === 404 || st === 410) gone.push(fs.del(`wp/${d.id}`));
  }));
  if (gone.length) await fs.commit(gone);
  if (subs.length > WEB_SEND_NOW) {
    await fs.commit([fs.set(`jobs/w_${randomId(16)}`, { kind: "wpsend", ch: Number(id), after: now[now.length - 1].id, title: name, body, created_at: new Date() })]);
  }
}

async function webJobStep(env, fs, job) {
  const d = job.data;
  const room = Math.max(1, Math.min(WEB_SEND_NOW, 30));
  const subs = await fs.query("wp", { field: "ch", op: "EQUAL", value: Number(d.ch) }, room, { orderBy: "__name__", after: d.after });
  const gone = [];
  for (const s of subs) {
    const st = await webPushSend(env, s.data.t, { t: d.title, b: d.body, c: String(d.ch) });
    fs.calls = (fs.calls || 0) + 1;
    if (st === 404 || st === 410) gone.push(fs.del(`wp/${s.id}`));
  }
  if (subs.length < room) {
    await fs.commit([...gone, fs.del(`jobs/${job.id}`)]);
    return true;
  }
  await fs.commit([...gone, fs.merge(`jobs/${job.id}`, { after: subs[subs.length - 1].id })]);
  return false;
}
export const __test = { webPushPost };
