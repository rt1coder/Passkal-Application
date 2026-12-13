const ORIGIN_DEFAULT = "https://passkalcom.web.app";
const RATE_MAX = 150;
const RATE_WINDOW = 60000;
const hits = new Map();
let cfg = { at: 0, v: null };

function origin(env) {
  return String(env.PWA_ORIGIN || ORIGIN_DEFAULT).replace(/\/$/, "");
}

function cors(env, res, extra) {
  const r = new Response(res.body, res);
  r.headers.set("Access-Control-Allow-Origin", origin(env));
  r.headers.set("Vary", "Origin");
  r.headers.set("Access-Control-Expose-Headers", "Content-Range, Content-Length, Accept-Ranges, X-Sha256");
  if (extra) for (const [k, v] of Object.entries(extra)) r.headers.set(k, v);
  return r;
}

function out(env, data, status) {
  return cors(env, new Response(JSON.stringify(data), { status, headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" } }));
}

function isIos(ua) {
  const u = String(ua || "");
  if (/Android|CriOS|FxiOS|EdgiOS|OPiOS|YaBrowser|SamsungBrowser|Windows|Linux x86|CrOS/i.test(u)) return false;
  return /(iPhone|iPad|iPod)/.test(u) && /AppleWebKit/.test(u) || /Macintosh/.test(u) && /Safari/.test(u) && /Version\//.test(u);
}

function limited(ip) {
  const now = Date.now();
  if (hits.size > 20000) for (const [k, v] of hits) if (now - v.t > RATE_WINDOW) hits.delete(k);
  const h = hits.get(ip);
  if (!h || now - h.t > RATE_WINDOW) {
    hits.set(ip, { t: now, n: 1 });
    return false;
  }
  h.n++;
  return h.n > RATE_MAX;
}

async function main(env, req) {
  if (env.MAIN && typeof env.MAIN.fetch === "function") return env.MAIN.fetch(req);
  return fetch(req);
}

function mainUrl(env, path, search) {
  return String(env.MAIN_URL || "https://passkalapp.passkalapp.workers.dev").replace(/\/$/, "") + path + (search || "");
}

async function config(env) {
  if (cfg.v && Date.now() - cfg.at < 15000) return cfg.v;
  try {
    const r = await main(env, new Request(mainUrl(env, "/v1/public/pwa"), { method: "GET" }));
    const v = await r.json();
    cfg = { at: Date.now(), v };
    return v;
  } catch {
    return cfg.v || { on: true };
  }
}

const DROP = ["x-pwa-gate", "x-client-ip", "x-client-country", "x-app-sig", "x-app-ver", "cookie", "host", "origin", "referer"];

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    const path = url.pathname;
    if (request.method === "OPTIONS") {
      return cors(env, new Response(null, { status: 204 }), {
        "Access-Control-Allow-Methods": "GET, POST, HEAD, OPTIONS",
        "Access-Control-Allow-Headers": "Authorization, Content-Type, X-Device, X-Request-Id, X-Lang, X-Kind, X-Name, X-Dur, X-Wave, X-Id, X-Part, Range",
        "Access-Control-Max-Age": "600",
      });
    }
    if (path === "/health") return out(env, { ok: true }, 200);
    if (!path.startsWith("/v1/")) return out(env, { error: "not_found" }, 404);
    const publicGet = (request.method === "GET" || request.method === "HEAD") && (path.startsWith("/v1/v/") || path.startsWith("/v1/public/"));
    if (path.startsWith("/v1/admin/")) return out(env, { error: "not_found" }, 404);
    const ip = request.headers.get("CF-Connecting-IP") || "0.0.0.0";
    if (limited(ip)) return out(env, { error: "rate_limited" }, 429);
    const c = await config(env);
    if (c && c.on === false && path !== "/v1/public/pwa") return out(env, { error: "maintenance", note: c.note || "" }, 503);
    if (!publicGet) {
      const o = request.headers.get("Origin");
      const ws = request.headers.get("Upgrade") === "websocket";
      if (!ws && o !== origin(env)) return out(env, { error: "forbidden" }, 403);
      if (ws && o && o !== origin(env)) return out(env, { error: "forbidden" }, 403);
      if (!isIos(request.headers.get("User-Agent"))) return out(env, { error: "ios_only" }, 403);
    }
    const headers = new Headers();
    for (const [k, v] of request.headers) if (!DROP.includes(k.toLowerCase()) && !k.toLowerCase().startsWith("cf-")) headers.set(k, v);
    if (path === "/v1/rooms/ws") {
      const dev = url.searchParams.get("dev") || "";
      const tok = url.searchParams.get("tok") || "";
      if (dev) headers.set("X-Device", dev);
      if (tok) headers.set("Authorization", "Bearer " + tok);
      url.searchParams.delete("dev");
      url.searchParams.delete("tok");
    }
    headers.set("X-Pwa-Gate", String(env.PWA_GATE_KEY || ""));
    headers.set("X-Client-IP", ip);
    headers.set("X-Client-Country", String((request.cf && request.cf.country) || "XX"));
    headers.set("X-App-Ver", "0");
    const init = { method: request.method, headers, redirect: "manual" };
    if (request.method !== "GET" && request.method !== "HEAD") {
      init.body = request.body;
      init.duplex = "half";
    }
    const fwd = new Request(mainUrl(env, path, url.search), init);
    const res = await main(env, fwd);
    if (res.status === 101) return res;
    return cors(env, res);
  },
};

export const __test = { isIos, reset: () => { hits.clear(); cfg = { at: 0, v: null }; } };
