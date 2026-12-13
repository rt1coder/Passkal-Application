import gate, { __test } from "./worker.js";
let fails = 0;
const ok = (c, m) => { console.log((c ? "PASS " : "FAIL ") + m); if (!c) fails++; };
const IOS = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1";
const AND = "Mozilla/5.0 (Linux; Android 14; SM-S918B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36";
const CRIOS = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) CriOS/131.0 Mobile/15E148 Safari/604.1";
let pwaOn = true;
let seen = null;
const env = {
  PWA_GATE_KEY: "k".repeat(40),
  MAIN: { fetch: async (req) => {
    const u = new URL(req.url);
    if (u.pathname === "/v1/public/pwa") return new Response(JSON.stringify({ on: pwaOn, note: "صيانة" }), { headers: { "Content-Type": "application/json" } });
    seen = { url: req.url, headers: Object.fromEntries(req.headers), body: req.body ? await req.text() : "" };
    return new Response(JSON.stringify({ ok: true }), { headers: { "Content-Type": "application/json" } });
  } },
};
const call = (path, { method = "POST", ua = IOS, origin = "https://passkalcom.web.app", headers = {}, body = "{}" } = {}) =>
  gate.fetch(new Request("https://pwa.example" + path, { method, headers: { "User-Agent": ua, ...(origin ? { Origin: origin } : {}), "CF-Connecting-IP": "9.9.9.9", ...headers }, body: method === "POST" ? body : undefined }), env, {});
let r = await call("/v1/me/get", { headers: { "X-App-Sig": "fake", "X-Pwa-Gate": "steal", Authorization: "Bearer t" } });
ok(r.status === 200 && seen.headers["x-pwa-gate"] === env.PWA_GATE_KEY && seen.headers["x-client-ip"] === "9.9.9.9" && !seen.headers["x-app-sig"] && seen.headers.authorization === "Bearer t", "gate: forwards with the secret gate key and the real IP, drops forged headers");
ok(r.headers.get("Access-Control-Allow-Origin") === "https://passkalcom.web.app", "gate: CORS only for the Passkal site");
r = await call("/v1/me/get", { ua: AND });
ok(r.status === 403 && (await r.json()).error === "ios_only", "gate: Android browsers are refused");
r = await call("/v1/me/get", { ua: CRIOS });
ok(r.status === 403, "gate: Chrome on iPhone is refused (Safari only)");
r = await call("/v1/me/get", { origin: "https://evil.example" });
ok(r.status === 403, "gate: other websites can't use it");
r = await call("/v1/admin/stats");
ok(r.status === 404, "gate: no way to the dashboard API");
r = await call("/v1/v/mABC?e=1&t=2", { method: "GET", origin: null, ua: AND });
ok(r.status === 200, "gate: signed video links work (they carry their own proof)");
seen = null;
r = await gate.fetch(new Request("https://pwa.example/v1/rooms/ws?dev=" + "a".repeat(64) + "&tok=abc&ch=5", { headers: { "User-Agent": IOS, Origin: "https://passkalcom.web.app", Upgrade: "websocket" } }), env, {});
ok(seen && seen.headers["x-device"] === "a".repeat(64) && seen.headers.authorization === "Bearer abc" && !seen.url.includes("tok=") && seen.url.includes("ch=5"), "gate: room connection gets its device and token as headers");
pwaOn = false;
__test.reset();
r = await call("/v1/me/get");
ok(r.status === 503 && (await r.json()).error === "maintenance", "gate: dashboard switch puts the iPhone app in maintenance");
r = await call("/v1/public/pwa", { method: "GET" });
ok(r.status === 200, "gate: the maintenance page can still read the switch");
pwaOn = true;
__test.reset();
let last;
for (let i = 0; i < 160; i++) last = await call("/v1/me/get");
ok(last.status === 429, "gate: too many requests from one address are slowed down");
console.log(fails ? `\n${fails} FAILED` : "\nALL PASSED");
process.exit(fails ? 1 : 0);
