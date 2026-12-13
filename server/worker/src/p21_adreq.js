/* ---------------- ad requests from passkalcom.web.app/passkalads (v34) ---------------- */
//
// 1. The page asks for a sum (captcha): drawn as lines (no text a robot can read), single use, and each
//    wrong answer makes the next numbers bigger (up to ten million).
// 2. A 6-digit code goes to the e-mail (sent from PasskalSupport@gmail.com through the Gmail API). It lives
//    3 minutes; 2 more codes may be asked, then the e-mail, the network address and the browser are
//    blocked for 24 hours. 5 wrong codes end the try.
// 3. The checked request reaches the dashboard. Until the team answers, the same e-mail / network /
//    browser can't send another one. Gmail-style tricks (dots, +tags) count as the same e-mail.
// 4. The team answers, sends a payment invoice ("Pay now"), publishes the ad, or bans for good
//    (a fake payment proof): e-mail + network + browser.
// 5. The payment page: the link lives 24 hours; once opened, 3 minutes to send the proof (camera or a
//    picture). After the proof the link is closed.
// Nothing here trusts the page: every rule is checked again on the server.

const ADREQ_BODY = 6 * 1024 * 1024;
const ADREQ_CODE_MS = 3 * 60 * 1000;
const ADREQ_SESSION_S = 30 * 60;
const ADREQ_SENDS = 3;
const ADREQ_TRIES = 5;
const ADREQ_PAY_MS = 24 * 3600 * 1000;
const ADREQ_PAY_SESSION_MS = 3 * 60 * 1000;
const ADREQ_PHOTO_MAX = 600 * 1024;
const ADREQ_PROOF_MAX = 4 * 1024 * 1024;
const ADREQ_SITE = "https://passkalcom.web.app";
const ADREQ_KINDS = ["channel", "site", "tech"];
const ADREQ_SUBS = {
  site: ["shop", "food", "realestate", "crypto", "place", "instagram", "facebook", "education", "arts", "other"],
  tech: ["app", "service", "device", "other"],
};
const DISPOSABLE = ["mailinator.com", "guerrillamail.com", "10minutemail.com", "tempmail.com", "temp-mail.org", "yopmail.com", "trashmail.com", "sharklasers.com", "getnada.com", "dispostable.com", "maildrop.cc", "throwawaymail.com", "fakeinbox.com", "mintemail.com", "emailondeck.com", "moakt.com", "tempr.email", "discard.email", "mohmal.com", "burnermail.io"];

/* ---------- keys: the same e-mail however it's written; network and browser only as hashes ---------- */

function normEmail(e) {
  let s = String(e || "").trim().toLowerCase();
  if (s.length > 120 || /[\s\r\n<>"',;:\\()[\]]/.test(s)) return "";
  const m = /^([a-z0-9._%+-]{1,64})@([a-z0-9.-]{1,180}\.[a-z]{2,24})$/.exec(s);
  if (!m || m[2].includes("..") || m[1].startsWith(".") || m[1].endsWith(".")) return "";
  return s;
}

function emailKey(e) {
  const [local, domain] = e.split("@");
  let l = local.split("+")[0];
  const d = domain === "googlemail.com" ? "gmail.com" : domain;
  if (d === "gmail.com") l = l.replace(/\./g, "");
  return `${l}@${d}`;
}

async function adKeys(env, email, ip, fp) {
  const f = /^[0-9a-f]{64}$/.test(String(fp || "")) ? String(fp) : "";
  return {
    eh: email ? (await hmacHex(env.PEPPER, `adreq|e|${emailKey(email)}`)).slice(0, 40) : "",
    ih: (await hmacHex(env.PEPPER, `adreq|i|${ip}`)).slice(0, 40),
    fh: f ? (await hmacHex(env.PEPPER, `adreq|f|${f}`)).slice(0, 40) : "",
  };
}

async function adLimit(env, key, max, ttl) {
  const n = Number((await env.LIMITS.get(key)) || 0);
  if (n >= max) throw new ApiError(429, "slow_down", { retry: ttl });
  await env.LIMITS.put(key, String(n + 1), { expirationTtl: ttl });
}

/** Banned for good, blocked for a day, or a request still waiting: the first that applies. */
async function adGate(env, k) {
  const list = [k.eh && ["e", k.eh], ["i", k.ih], k.fh && ["f", k.fh]].filter(Boolean);
  for (const [t, h] of list) if (await env.LIMITS.get(`adb:${t}:${h}`)) throw new ApiError(403, "banned");
  for (const [t, h] of list) if (await env.LIMITS.get(`adh:${t}:${h}`)) throw new ApiError(429, "blocked_24h");
  for (const [t, h] of list) if (await env.LIMITS.get(`adp:${t}:${h}`)) throw new ApiError(409, "pending_request");
}

async function adMark(env, prefix, k, value, ttl) {
  const opts = ttl ? { expirationTtl: ttl } : undefined;
  for (const [t, h] of [["e", k.eh], ["i", k.ih], ["f", k.fh]]) if (h) await env.LIMITS.put(`${prefix}:${t}:${h}`, value, opts);
}

async function adUnmark(env, prefix, k) {
  for (const [t, h] of [["e", k.eh], ["i", k.ih], ["f", k.fh]]) if (h) await env.LIMITS.delete(`${prefix}:${t}:${h}`);
}

/* ---------- captcha: a sum drawn as strokes ---------- */

const GLYPH = {
  0: [[[1, 0], [9, 0], [9, 16], [1, 16], [1, 0]]], 1: [[[3, 3], [6, 0], [6, 16]], [[3, 16], [9, 16]]],
  2: [[[1, 2], [3, 0], [8, 0], [9, 3], [9, 6], [1, 16], [9, 16]]], 3: [[[1, 0], [9, 0], [5, 7], [9, 10], [9, 14], [7, 16], [1, 16]]],
  4: [[[7, 16], [7, 0], [1, 11], [10, 11]]], 5: [[[9, 0], [1, 0], [1, 7], [7, 7], [9, 10], [9, 14], [7, 16], [1, 16]]],
  6: [[[8, 0], [3, 0], [1, 4], [1, 14], [3, 16], [8, 16], [9, 13], [9, 10], [7, 8], [1, 8]]], 7: [[[1, 0], [9, 0], [4, 16]]],
  8: [[[5, 8], [1, 5], [1, 2], [3, 0], [7, 0], [9, 2], [9, 5], [5, 8], [1, 11], [1, 14], [3, 16], [7, 16], [9, 14], [9, 11], [5, 8]]],
  9: [[[9, 8], [3, 8], [1, 6], [1, 2], [3, 0], [7, 0], [9, 3], [9, 12], [7, 16], [2, 16]]],
  "+": [[[5, 4], [5, 12]], [[1, 8], [9, 8]]], "=": [[[1, 5], [9, 5]], [[1, 11], [9, 11]]], "?": [[[1, 3], [3, 0], [7, 0], [9, 3], [5, 8], [5, 11]], [[5, 15], [5, 16]]],
};

function rnd(n) { return crypto.getRandomValues(new Uint32Array(1))[0] % n; }
function rndf() { return crypto.getRandomValues(new Uint32Array(1))[0] / 4294967296; }

function captchaSvg(text) {
  const W = 30 + text.length * 26, H = 64;
  let out = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${W} ${H}" width="${W}" height="${H}"><rect width="${W}" height="${H}" rx="10" fill="#f3efe4"/>`;
  for (let i = 0; i < 7; i++) {
    out += `<path d="M${rnd(W)} ${rnd(H)} Q${rnd(W)} ${rnd(H)} ${rnd(W)} ${rnd(H)}" stroke="#${["9aa0a6", "c9a227", "7a869a"][rnd(3)]}" stroke-width="${1 + rnd(2)}" fill="none" opacity="0.7"/>`;
  }
  let x = 16;
  for (const ch of text) {
    const g = GLYPH[ch];
    if (!g) { x += 12; continue; }
    const rot = (rndf() - 0.5) * 26, sk = (rndf() - 0.5) * 18, y = 18 + rnd(10), sc = 1.45 + rndf() * 0.35;
    out += `<g transform="translate(${x} ${y}) rotate(${rot.toFixed(1)} 5 8) skewX(${sk.toFixed(1)}) scale(${sc.toFixed(2)})" stroke="#1a1b1e" stroke-width="${(1.5 + rndf() * 0.6).toFixed(2)}" fill="none" stroke-linecap="round" stroke-linejoin="round">`;
    for (const line of g) out += `<path d="M${line.map((p) => `${(p[0] + (rndf() - 0.5) * 0.9).toFixed(1)} ${(p[1] * 0.62 + (rndf() - 0.5) * 0.9).toFixed(1)}`).join(" L")}"/>`;
    out += "</g>";
    x += 22 + rnd(6);
  }
  for (let i = 0; i < 40; i++) out += `<circle cx="${rnd(W)}" cy="${rnd(H)}" r="${(0.6 + rndf()).toFixed(1)}" fill="#5f6368" opacity="0.5"/>`;
  return out + "</svg>";
}

async function adWrong(env, k) {
  for (const h of [k.ih, k.fh].filter(Boolean)) {
    const key = `capw:${h}`;
    const n = Number((await env.LIMITS.get(key)) || 0);
    await env.LIMITS.put(key, String(Math.min(n + 1, 20)), { expirationTtl: 3600 });
  }
}

async function adCaptcha(b, env, ip) {
  const k = await adKeys(env, "", ip, b.fp);
  if (!k.fh) throw new ApiError(400, "bad_device");
  await adLimit(env, `rl:cap:${k.ih}`, 40, 600);
  let wrong = 0;
  for (const h of [k.ih, k.fh]) wrong = Math.max(wrong, Number((await env.LIMITS.get(`capw:${h}`)) || 0));
  // 0 wrong: 1..9; then 10..99, 100..999 … up to 1..10,000,000.
  const level = Math.min(wrong, 6);
  const lo = level === 0 ? 1 : 10 ** level, hi = level === 6 ? 10000000 : 10 ** (level + 1) - 1;
  const a = lo + rnd(hi - lo + 1), c = lo + rnd(hi - lo + 1);
  const id = randomId(24);
  await env.LIMITS.put(`cap:${id}`, JSON.stringify({ sum: a + c, fh: k.fh }), { expirationTtl: 300 });
  const svg = captchaSvg(`${a}+${c}=?`);
  return json({ id, level, svg: "data:image/svg+xml;base64," + btoa(svg) });
}

async function adCaptchaCheck(env, k, id, answer) {
  if (!/^[A-Za-z0-9]{24}$/.test(String(id || ""))) throw new ApiError(400, "captcha_wrong");
  const key = `cap:${id}`;
  const raw = await env.LIMITS.get(key);
  await env.LIMITS.delete(key);
  const d = raw ? JSON.parse(raw) : null;
  if (!d) throw new ApiError(400, "captcha_expired");
  if (d.fh !== k.fh || String(d.sum) !== String(answer).trim()) {
    await adWrong(env, k);
    throw new ApiError(400, "captcha_wrong");
  }
}

/* ---------- e-mail (Gmail API, from PasskalSupport@gmail.com) ---------- */

const gmailTok = { t: "", exp: 0 };

async function gmailAccess(env) {
  if (!env.GMAIL_CLIENT_ID || !env.GMAIL_CLIENT_SECRET || !env.GMAIL_REFRESH_TOKEN) throw new ApiError(503, "mail_off");
  if (gmailTok.t && Date.now() < gmailTok.exp) return gmailTok.t;
  const r = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ client_id: env.GMAIL_CLIENT_ID, client_secret: env.GMAIL_CLIENT_SECRET, refresh_token: env.GMAIL_REFRESH_TOKEN, grant_type: "refresh_token" }).toString(),
  });
  const d = await r.json().catch(() => ({}));
  if (!r.ok || !d.access_token) throw new ApiError(503, "mail_off");
  gmailTok.t = d.access_token;
  gmailTok.exp = Date.now() + Math.max(60, Number(d.expires_in || 3600) - 300) * 1000;
  return gmailTok.t;
}

function b64Utf8(s) {
  const bytes = new TextEncoder().encode(s);
  let bin = "";
  for (let i = 0; i < bytes.length; i += 0x8000) bin += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
  return btoa(bin);
}

const wrap76 = (s) => s.replace(/(.{76})/g, "$1\r\n");

function esc(s) {
  return String(s == null ? "" : s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
}

async function sendMail(env, to, subject, text, html) {
  if (!normEmail(to)) throw new ApiError(400, "bad_email");
  const token = await gmailAccess(env);
  const from = normEmail(env.AD_MAIL_FROM || AD_MAIL) || "passkalsupport@gmail.com";
  const boundary = "pk" + randomId(24);
  const outer = "pr" + randomId(24);
  // v35: the logo travels inside the message (cid:), so it always shows, even when remote pictures are blocked.
  const mime = [
    `From: =?UTF-8?B?${b64Utf8("Passkal Support")}?= <${from}>`,
    `To: <${to}>`,
    `Subject: =?UTF-8?B?${b64Utf8(subject)}?=`,
    "MIME-Version: 1.0",
    `Content-Type: multipart/related; boundary="${outer}"; type="multipart/alternative"`,
    "",
    `--${outer}`,
    `Content-Type: multipart/alternative; boundary="${boundary}"`,
    "",
    `--${boundary}`,
    "Content-Type: text/plain; charset=UTF-8",
    "Content-Transfer-Encoding: base64",
    "",
    wrap76(b64Utf8(text)),
    `--${boundary}`,
    "Content-Type: text/html; charset=UTF-8",
    "Content-Transfer-Encoding: base64",
    "",
    wrap76(b64Utf8(html)),
    `--${boundary}--`,
    `--${outer}`,
    'Content-Type: image/png; name="passkal.png"',
    "Content-Transfer-Encoding: base64",
    `Content-ID: <${MAIL_LOGO_CID}>`,
    'Content-Disposition: inline; filename="passkal.png"',
    "",
    wrap76(MAIL_LOGO_PNG),
    `--${outer}--`,
    "",
  ].join("\r\n");
  const raw = b64Utf8(mime).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  const r = await fetch("https://gmail.googleapis.com/gmail/v1/users/me/messages/send", {
    method: "POST",
    headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
    body: JSON.stringify({ raw }),
  });
  if (!r.ok) {
    if (r.status === 401) gmailTok.t = "";
    throw new ApiError(503, "mail_failed");
  }
}

const MAIL_TEXT = {
  ar: {
    dir: "rtl", hello: "مرحباً", privacy: "سياسة الخصوصية", terms: "شروط الاستخدام", os: "مفتوح المصدر", site: "الموقع", dl: "تحميل Passkal",
    only: "هذا البريد مخصص للإعلانات فقط، ولا يُستخدم لاستعادة أي حساب.",
    wrong: "إذا وصلتك هذه الرسالة عن طريق الخطأ، فتجاهلها ولن يحدث أي شيء.",
    codeTitle: "مرحباً، تأكيد حسابك الإعلاني", codeIntro: "ها هو كود التحقق الخاص بك، يُستخدم لمرة واحدة فقط وينتهي بعد 3 دقائق:",
    codeWarn: "لا تشارك هذا الكود مع أي أحد. فريق Passkal لن يطلبه منك أبداً.",
    gotTitle: "استلمنا طلب إعلانك", gotIntro: "شكراً لك. وصل طلب إعلانك إلى فريق Passkal وسنرد عليك على هذا البريد بعد المراجعة.",
    replyTitle: "رد فريق Passkal على طلب إعلانك", payTitle: "مرحباً بك، تم قبول إعلانك على Passkal", payIntro: "راجع فريق Passkal طلبك ووافق عليه. أكمل الدفع لنشر إعلانك:",
    payNow: "ادفع الآن", payLink: "الرابط صالح 24 ساعة، وبعد فتحه لديك 3 دقائق لإرسال إثبات الدفع.", amount: "المبلغ", method: "طريقة الدفع", account: "الحساب",
    usdt: "USDT (شبكة TRC20)", card: "ماستر كارد (سوبر كي)", request: "رقم الطلب", adTitle: "الإعلان", proofTitle: "استلمنا إثبات الدفع",
    proofIntro: "وصل إثبات الدفع. سيتم نشر إعلانك خلال 15 دقيقة إلى ساعة إذا كان كل شيء على ما يرام.", msgTitle: "رسالة من فريق Passkal",
  },
  en: {
    dir: "ltr", hello: "Hello", privacy: "Privacy policy", terms: "Terms of use", os: "Open source", site: "Website", dl: "Download Passkal",
    only: "This e-mail is for ads only and is never used to recover any account.",
    wrong: "If you got this message by mistake, just ignore it and nothing will happen.",
    codeTitle: "Hello, confirm your ads account", codeIntro: "Here is your verification code. It works once and ends in 3 minutes:",
    codeWarn: "Don't share this code with anyone. The Passkal team will never ask you for it.",
    gotTitle: "We got your ad request", gotIntro: "Thank you. Your ad request reached the Passkal team. We'll answer on this e-mail after the review.",
    replyTitle: "The Passkal team answered your ad request", payTitle: "Welcome, your ad on Passkal is accepted", payIntro: "The Passkal team reviewed and accepted your request. Complete the payment to publish your ad:",
    payNow: "Pay now", payLink: "The link works for 24 hours; once opened you have 3 minutes to send the payment proof.", amount: "Amount", method: "Payment method", account: "Account",
    usdt: "USDT (TRC20 network)", card: "MasterCard (Super Key)", request: "Request number", adTitle: "Ad", proofTitle: "We got your payment proof",
    proofIntro: "Your payment proof arrived. Your ad will be published within 15 minutes to an hour if everything is fine.", msgTitle: "A message from the Passkal team",
  },
};

/** The designed e-mail: logo, title, body, an optional code or button, and the same links and notes. */
function adMailHtml(lang, title, bodyHtml, extra, brand = "Ads", note = "") {
  const t = MAIL_TEXT[lang] || MAIL_TEXT.ar;
  const align = t.dir === "rtl" ? "right" : "left";
  const link = (href, label) => `<a href="${ADREQ_SITE}${href}" style="color:#B7860B;text-decoration:none;margin:0 8px">${esc(label)}</a>`;
  return `<!doctype html><html lang="${lang}" dir="${t.dir}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width"></head>
<body style="margin:0;padding:0;background:#F3EFE4">
<table role="presentation" width="100%" cellspacing="0" cellpadding="0" style="background:#F3EFE4;padding:24px 0"><tr><td align="center">
<table role="presentation" width="560" cellspacing="0" cellpadding="0" style="max-width:560px;width:100%;background:#FFFFFF;border-radius:20px;overflow:hidden;font-family:Tahoma,'Noto Sans Arabic',Arial,sans-serif;direction:${t.dir}">
<tr><td style="background:#18191B;padding:22px 28px;text-align:${align}">
<img src="cid:${MAIL_LOGO_CID}" width="44" height="44" alt="Passkal" style="vertical-align:middle;border-radius:50%;display:inline-block">
<span style="color:#FFFFFF;font-size:20px;font-weight:700;vertical-align:middle;margin:0 10px">Passkal${brand ? ` <span style="color:#E3B341">${brand}</span>` : ""}</span>
</td></tr>
<tr><td style="padding:28px 28px 8px;text-align:${align}">
<h1 style="margin:0 0 14px;font-size:22px;color:#1A1B1E">${esc(title)}</h1>
<div style="font-size:15px;line-height:1.8;color:#3C4043">${bodyHtml}</div>
${extra || ""}
</td></tr>
<tr><td style="padding:18px 28px 6px;text-align:${align}"><p style="margin:0;font-size:13px;color:#5F6368;line-height:1.7">${esc(note || t.only)}<br>${esc(t.wrong)}</p></td></tr>
<tr><td style="padding:16px 28px 26px;text-align:center;border-top:1px solid #EEE;font-size:13px">
${link("/privacy", t.privacy)}${link("/terms", t.terms)}${link("/opensource", t.os)}${link("/", t.site)}${link("/download", t.dl)}
</td></tr>
</table>
<p style="font-family:Arial,sans-serif;font-size:12px;color:#9AA0A6;margin:14px 0 0">© 2026 Passkal</p>
</td></tr></table></body></html>`;
}

function mailLang(l) { return l === "en" ? "en" : "ar"; }

async function mailCode(env, email, code, lang) {
  const t = MAIL_TEXT[lang];
  const box = `<div style="margin:18px 0;text-align:center"><span style="display:inline-block;direction:ltr;font-family:'Courier New',monospace;font-size:34px;font-weight:700;letter-spacing:10px;color:#1A1B1E;background:#F7F3E8;border:1px solid #E6DCC3;border-radius:14px;padding:14px 22px">${code}</span></div><p style="font-size:13px;color:#B3261E;margin:0">${esc(t.codeWarn)}</p>`;
  await sendMail(env, email, t.codeTitle, `${t.codeTitle}\n\n${t.codeIntro}\n\n${code}\n\n${t.codeWarn}\n\n${t.only}\n${t.wrong}`, adMailHtml(lang, t.codeTitle, esc(t.codeIntro), box));
}

function payRows(lang, r, cfg) {
  const t = MAIL_TEXT[lang];
  const account = r.pay === "usdt" ? (cfg.usdt || "") : (cfg.superkey || "");
  const rows = [[t.request, r.no], [t.adTitle, r.title], [t.amount, `$${r.usd}${r.iqd ? ` (${Number(r.iqd).toLocaleString("en-US")} IQD)` : ""}`], [t.method, r.pay === "usdt" ? t.usdt : t.card], [t.account, account]];
  return { rows, account };
}

function rowsHtml(rows) {
  return `<table role="presentation" width="100%" cellspacing="0" cellpadding="0" style="margin:14px 0;border-collapse:collapse">${rows.map(([k, v]) => `<tr><td style="padding:8px 0;color:#5F6368;font-size:14px;width:38%;vertical-align:top">${esc(k)}</td><td style="padding:8px 0;color:#1A1B1E;font-size:15px;font-weight:700;word-break:break-all">${esc(v)}</td></tr>`).join("")}</table>`;
}

/* ---------- the page's steps ---------- */

function adOrigin(request, env) {
  const origin = request.headers.get("Origin");
  if (!origin || !allowedOrigin(env, origin)) throw new ApiError(403, "origin");
}

async function adStart(b, env, ip) {
  const email = normEmail(b.email);
  if (!email) throw new ApiError(400, "bad_email");
  if (normEmail(b.email2) !== email) throw new ApiError(400, "email_mismatch");
  if (DISPOSABLE.includes(email.split("@")[1])) throw new ApiError(400, "bad_email");
  const k = await adKeys(env, email, ip, b.fp);
  if (!k.fh) throw new ApiError(400, "bad_device");
  await adLimit(env, `rl:ads:${k.ih}`, 12, 3600);
  await adCaptchaCheck(env, k, b.cap, b.answer);
  await adGate(env, k);
  const lang = mailLang(b.lang);
  const sid = randomId(32);
  const code = String(100000 + rnd(900000));
  const now = Date.now();
  const s = { email, eh: k.eh, ih: k.ih, fh: k.fh, ch: await hmacHex(env.PEPPER, `adcode|${sid}|${code}`), exp: now + ADREQ_CODE_MS, at: now, tries: 0, sends: 1, ok: false, lang };
  await mailCode(env, email, code, lang);
  await env.LIMITS.put(`ads:${sid}`, JSON.stringify(s), { expirationTtl: ADREQ_SESSION_S });
  return json({ sid, exp: s.exp, left: ADREQ_CODE_MS, resends: ADREQ_SENDS - 1 });
}

async function adSession(env, sid, fp, ip) {
  if (!/^[A-Za-z0-9]{32}$/.test(String(sid || ""))) throw new ApiError(400, "expired");
  const raw = await env.LIMITS.get(`ads:${sid}`);
  if (!raw) throw new ApiError(400, "expired");
  const s = JSON.parse(raw);
  const k = await adKeys(env, s.email, ip, fp);
  // The browser that started is the only one that may go on (a new network is fine: phones move).
  if (!k.fh || k.fh !== s.fh) throw new ApiError(403, "bad_device");
  return { s, k };
}

async function adResend(b, env, ip) {
  const { s, k } = await adSession(env, b.sid, b.fp, ip);
  if (s.ok) throw new ApiError(409, "already_done");
  if (Date.now() - s.at < 60000) throw new ApiError(429, "wait", { retry: Math.ceil((60000 - (Date.now() - s.at)) / 1000) });
  if (s.sends >= ADREQ_SENDS) {
    // A third extra code: a day's block for the e-mail, the network and the browser.
    await adMark(env, "adh", { eh: s.eh, ih: k.ih, fh: s.fh }, "1", 86400);
    await env.LIMITS.delete(`ads:${b.sid}`);
    throw new ApiError(429, "blocked_24h");
  }
  const code = String(100000 + rnd(900000));
  const now = Date.now();
  s.ch = await hmacHex(env.PEPPER, `adcode|${b.sid}|${code}`);
  s.exp = now + ADREQ_CODE_MS;
  s.at = now;
  s.sends += 1;
  s.tries = 0;
  await mailCode(env, s.email, code, s.lang);
  await env.LIMITS.put(`ads:${b.sid}`, JSON.stringify(s), { expirationTtl: ADREQ_SESSION_S });
  return json({ exp: s.exp, left: ADREQ_CODE_MS, resends: ADREQ_SENDS - s.sends });
}

async function adVerify(b, env, ip) {
  const { s, k } = await adSession(env, b.sid, b.fp, ip);
  if (s.ok) return json({ ok: true, email: s.email });
  if (Date.now() > s.exp) throw new ApiError(400, "code_expired");
  const code = String(b.code || "").trim();
  const good = /^\d{6}$/.test(code) && safeEqual(await hmacHex(env.PEPPER, `adcode|${b.sid}|${code}`), s.ch);
  if (!good) {
    s.tries += 1;
    if (s.tries >= ADREQ_TRIES) {
      await env.LIMITS.delete(`ads:${b.sid}`);
      await adWrong(env, k);
      throw new ApiError(400, "too_many_tries");
    }
    await env.LIMITS.put(`ads:${b.sid}`, JSON.stringify(s), { expirationTtl: ADREQ_SESSION_S });
    throw new ApiError(400, "code_wrong", { left: ADREQ_TRIES - s.tries });
  }
  s.ok = true;
  s.ch = "";
  await env.LIMITS.put(`ads:${b.sid}`, JSON.stringify(s), { expirationTtl: ADREQ_SESSION_S });
  return json({ ok: true, email: s.email });
}

function b64Bytes(s, max) {
  const str = String(s || "").replace(/^data:image\/[a-z]+;base64,/, "");
  if (!str || str.length > Math.ceil(max * 4 / 3) + 8 || !/^[A-Za-z0-9+/=]+$/.test(str)) return null;
  try {
    const bin = atob(str);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out.length > max ? null : out;
  } catch {
    return null;
  }
}

/** Width and height of a JPEG (its SOF marker), or null when it isn't one. */
function adJpegSize(b) {
  if (b.length < 4 || b[0] !== 0xff || b[1] !== 0xd8) return null;
  let i = 2;
  while (i + 9 < b.length) {
    if (b[i] !== 0xff) return null;
    const m = b[i + 1];
    const len = (b[i + 2] << 8) | b[i + 3];
    if (m >= 0xc0 && m <= 0xcf && m !== 0xc4 && m !== 0xc8 && m !== 0xcc) return { h: (b[i + 5] << 8) | b[i + 6], w: (b[i + 7] << 8) | b[i + 8] };
    i += 2 + len;
  }
  return null;
}

function picKind(b) {
  if (b.length > 3 && b[0] === 0xff && b[1] === 0xd8 && b[2] === 0xff) return "image/jpeg";
  if (b.length > 8 && b[0] === 0x89 && b[1] === 0x50 && b[2] === 0x4e && b[3] === 0x47) return "image/png";
  if (b.length > 12 && String.fromCharCode(...b.subarray(0, 4)) === "RIFF" && String.fromCharCode(...b.subarray(8, 12)) === "WEBP") return "image/webp";
  return null;
}

/** The ad picture: square, re-drawn by Cloudflare Images when it's there (512 × 512 JPEG), or checked as is. */
async function adPhoto(env, bytes) {
  let out = bytes;
  if (env.IMAGES && typeof env.IMAGES.input === "function") {
    try {
      const res = await env.IMAGES.input(new Blob([bytes]).stream()).transform({ width: 512, height: 512, fit: "cover" }).output({ format: "image/jpeg", quality: 86 });
      out = new Uint8Array(await res.response().arrayBuffer());
    } catch {
      out = bytes;
    }
  }
  const size = adJpegSize(out);
  if (!size || size.w !== size.h || size.w < 256 || size.w > 1080 || out.length > ADREQ_PHOTO_MAX) throw new ApiError(400, "bad_photo");
  return out;
}

async function adDetails(b, fs) {
  const kind = String(b.kind || "");
  if (!ADREQ_KINDS.includes(kind)) throw new ApiError(400, "bad_kind");
  const sub = String(b.sub || "");
  if (ADREQ_SUBS[kind] && !ADREQ_SUBS[kind].includes(sub)) throw new ApiError(400, "bad_kind");
  let where = String(b.where || "").trim();
  if (kind === "channel") {
    const m = /^@?([A-Za-z][A-Za-z0-9_]{4,14})$/.exec(where);
    if (!m) throw new ApiError(400, "bad_where");
    where = "@" + m[1];
  } else if (sub === "place") {
    if (where.length < 8 || where.length > 200 || /[\u0000-\u001F<>]/.test(where)) throw new ApiError(400, "bad_where");
    if (/^https?:/i.test(where) && !safeLink(where, 200)) throw new ApiError(400, "bad_where");
  } else if (!/^https:\/\//i.test(where) || !safeLink(where, 200)) throw new ApiError(400, "bad_where");
  const title = cleanName(b.title, false, AD_TITLE_MAX);
  if (!title || title.length < 3) throw new ApiError(400, "bad_title");
  const text = cleanText(b.body, AD_BODY_MAX);
  if (!text || text.length < 10) throw new ApiError(400, "bad_text");
  const interests = [...new Set((Array.isArray(b.interests) ? b.interests : []).map(String))].filter((x) => INTEREST_KEYS.includes(x));
  if (!interests.length) throw new ApiError(400, "bad_interests");
  const hours = Number(b.hours);
  if (!AD_HOURS.includes(hours)) throw new ApiError(400, "bad_hours");
  const pay = String(b.pay || "");
  if (!["card", "usdt"].includes(pay)) throw new ApiError(400, "bad_pay");
  const cfg = await fs.get("config/ads");
  const rate = Number((cfg && cfg.data.rate) || 0);
  const usd = AD_PRICES[hours];
  return { kind, sub, where, title, body: text, interests, hours, pay, usd, iqd: rate ? Math.round(usd * rate) : 0 };
}

async function adSubmit(b, env, ip) {
  const { s, k } = await adSession(env, b.sid, b.fp, ip);
  if (!s.ok) throw new ApiError(403, "not_verified");
  const fs = await firestore(env);
  await adGate(env, { eh: s.eh, ih: k.ih, fh: s.fh });
  const d = await adDetails(b, fs);
  let photo = null;
  if (b.photo) {
    const raw = b64Bytes(b.photo, ADREQ_PHOTO_MAX);
    if (!raw || picKind(raw) !== "image/jpeg") throw new ApiError(400, "bad_photo");
    photo = await adPhoto(env, raw);
  }
  const id = "rq" + randomId(18);
  const no = "PK-" + Date.now().toString(36).toUpperCase().slice(-6) + "-" + String(100 + rnd(900));
  if (photo) await env.MEDIA.put(`adreq/${id}`, photo, { httpMetadata: { contentType: "image/jpeg" } });
  await fs.commit([fs.create(`ad_requests/${id}`, {
    no, email: s.email, eh: s.eh, ih: k.ih, fh: s.fh, lang: s.lang, ...d, photo: !!photo, status: "pending", created_at: new Date(),
  })]);
  await adMark(env, "adp", { eh: s.eh, ih: k.ih, fh: s.fh }, id, 30 * 86400);
  await env.LIMITS.delete(`ads:${b.sid}`);
  const t = MAIL_TEXT[s.lang];
  const rows = rowsHtml([[t.request, no], [t.adTitle, d.title], [t.amount, `$${d.usd}`], [t.method, d.pay === "usdt" ? t.usdt : t.card]]);
  try {
    await sendMail(env, s.email, t.gotTitle, `${t.gotTitle}\n\n${t.gotIntro}\n\n${t.request}: ${no}\n\n${t.only}`, adMailHtml(s.lang, t.gotTitle, esc(t.gotIntro), rows));
  } catch {}
  return json({ ok: true, no, email: s.email });
}

/* ---------- the payment page ---------- */

async function adPayDoc(fs, id, t) {
  if (!/^rq[A-Za-z0-9]{18}$/.test(String(id || "")) || !/^[A-Za-z0-9]{40}$/.test(String(t || ""))) throw new ApiError(404, "not_found");
  const doc = await fs.get(`ad_requests/${id}`);
  if (!doc || !doc.data.pay_t || !safeEqual(doc.data.pay_t, t)) throw new ApiError(404, "not_found");
  return doc;
}

async function adPayOpen(b, env, ip) {
  const k = await adKeys(env, "", ip, b.fp);
  await adLimit(env, `rl:pay:${k.ih}`, 30, 600);
  const fs = await firestore(env);
  const doc = await adPayDoc(fs, b.id, b.t);
  const r = doc.data;
  if (r.status === "proof" || r.status === "published") return json({ done: true, email: r.email });
  if (r.status !== "invoiced" || Date.now() > ms(r.pay_exp)) throw new ApiError(410, "link_closed");
  const cfg = await fs.get("config/ads_pay");
  const c = cfg ? cfg.data : {};
  const s = randomId(24);
  const exp = Date.now() + ADREQ_PAY_SESSION_MS;
  await env.LIMITS.put(`aps:${doc.id}`, JSON.stringify({ s, exp }), { expirationTtl: 240 });
  return json({ title: r.title, no: r.no, usd: r.usd, iqd: r.iqd || 0, pay: r.pay, account: r.pay === "usdt" ? (c.usdt || "") : (c.superkey || ""), email: r.email, s, exp, left: ADREQ_PAY_SESSION_MS, lang: r.lang || "ar", photo: !!r.photo });
}

async function adPayProof(b, env, ip) {
  const k = await adKeys(env, "", ip, b.fp);
  await adLimit(env, `rl:proof:${k.ih}`, 10, 600);
  const fs = await firestore(env);
  const doc = await adPayDoc(fs, b.id, b.t);
  if (doc.data.status !== "invoiced" || Date.now() > ms(doc.data.pay_exp)) throw new ApiError(410, "link_closed");
  const raw = await env.LIMITS.get(`aps:${doc.id}`);
  const sess = raw ? JSON.parse(raw) : null;
  if (!sess || !safeEqual(sess.s, String(b.s || "")) || Date.now() > sess.exp) throw new ApiError(410, "session_over");
  const bytes = b64Bytes(b.image, ADREQ_PROOF_MAX);
  const kind = bytes && picKind(bytes);
  if (!kind) throw new ApiError(400, "bad_photo");
  await env.MEDIA.put(`adproof/${doc.id}`, bytes, { httpMetadata: { contentType: kind } });
  await fs.commit([fs.merge(`ad_requests/${doc.id}`, { status: "proof", proof_at: new Date(), proof_ih: k.ih, proof_fh: k.fh, pay_t: null }, { updateTime: doc.updateTime })]);
  await env.LIMITS.delete(`aps:${doc.id}`);
  const lang = doc.data.lang === "en" ? "en" : "ar";
  const t = MAIL_TEXT[lang];
  try {
    await sendMail(env, doc.data.email, t.proofTitle, `${t.proofTitle}\n\n${t.proofIntro}\n\n${t.request}: ${doc.data.no}`, adMailHtml(lang, t.proofTitle, esc(t.proofIntro), rowsHtml([[t.request, doc.data.no], [t.adTitle, doc.data.title]])));
  } catch {}
  return json({ ok: true, email: doc.data.email });
}

/** The ad's picture inside the payment e-mail (only with that request's payment link). */
async function adThumb(url, env) {
  const fs = await firestore(env);
  const doc = await adPayDoc(fs, url.searchParams.get("id"), url.searchParams.get("t"));
  if (!doc.data.photo) throw new ApiError(404, "not_found");
  const obj = await env.MEDIA.get(`adreq/${doc.id}`);
  if (!obj) throw new ApiError(404, "not_found");
  return new Response(obj.body, { headers: { "Content-Type": "image/jpeg", "X-Content-Type-Options": "nosniff", "Cache-Control": "private, max-age=3600" } });
}

async function adreqPublic(request, env, path, url) {
  if (path === "/v1/public/adreq/thumb" && request.method === "GET") return adThumb(url, env);
  if (request.method !== "POST") throw new ApiError(405, "method");
  adOrigin(request, env);
  const ip = request.headers.get("CF-Connecting-IP") || "0.0.0.0";
  const b = await body(request, ADREQ_BODY);
  switch (path) {
    case "/v1/public/adreq/captcha": return adCaptcha(b, env, ip);
    case "/v1/public/adreq/start": return adStart(b, env, ip);
    case "/v1/public/adreq/resend": return adResend(b, env, ip);
    case "/v1/public/adreq/verify": return adVerify(b, env, ip);
    case "/v1/public/adreq/submit": return adSubmit(b, env, ip);
    case "/v1/public/adreq/pay/open": return adPayOpen(b, env, ip);
    case "/v1/public/adreq/pay/proof": return adPayProof(b, env, ip);
  }
  throw new ApiError(404, "not_found");
}

/* ---------- dashboard: "Ad accounts" ---------- */

function adreqOut(d) {
  const r = d.data;
  return {
    id: d.id, no: r.no, email: r.email, lang: r.lang, kind: r.kind, sub: r.sub, where: r.where, title: r.title, body: r.body, interests: r.interests || [],
    hours: r.hours, pay: r.pay, usd: r.usd, iqd: r.iqd || 0, photo: !!r.photo, status: r.status, created: ms(r.created_at),
    replied: ms(r.replied_at), invoiced: ms(r.invoiced_at), pay_exp: ms(r.pay_exp), proof: ms(r.proof_at), ad: r.ad || "", reply: r.reply || "",
  };
}

async function adminAdreqList(fs) {
  const list = await fs.query("ad_requests", null, 100, { orderBy: "created_at", desc: true });
  const cfg = await fs.get("config/ads_pay");
  return json({ requests: list.map(adreqOut), settings: { usdt: (cfg && cfg.data.usdt) || "", superkey: (cfg && cfg.data.superkey) || "" } });
}

async function adreqGet(fs, id) {
  if (!/^rq[A-Za-z0-9]{18}$/.test(String(id || ""))) throw new ApiError(400, "bad_id");
  const doc = await fs.get(`ad_requests/${id}`);
  if (!doc) throw new ApiError(404, "not_found");
  return doc;
}

/** Any answer from the team lifts the "one request at a time" hold for that e-mail / network / browser. */
async function adreqAnswered(env, r) {
  await adUnmark(env, "adp", { eh: r.eh, ih: r.ih, fh: r.fh });
}

async function adminAdreqReply(b, admin, env, fs) {
  const doc = await adreqGet(fs, b.id);
  const text = cleanText(b.text, 2000);
  if (!text || text.length < 2) throw new ApiError(400, "bad_text");
  const lang = doc.data.lang === "en" ? "en" : "ar";
  const t = MAIL_TEXT[lang];
  const title = b.kind === "message" ? t.msgTitle : t.replyTitle;
  const html = esc(text).replace(/\n/g, "<br>");
  await sendMail(env, doc.data.email, title, `${title}\n\n${text}\n\n${t.request}: ${doc.data.no}\n\n${t.only}`, adMailHtml(lang, title, html, rowsHtml([[t.request, doc.data.no], [t.adTitle, doc.data.title]])));
  const status = b.reject === true ? "rejected" : (doc.data.status === "pending" ? "replied" : doc.data.status);
  await fs.commit([fs.merge(`ad_requests/${doc.id}`, { status, reply: text.slice(0, 500), replied_at: new Date() })]);
  await adreqAnswered(env, doc.data);
  await audit(fs, admin, b.kind === "message" ? "adreq_message" : "adreq_reply", doc.id, doc.data.no);
  return json({ ok: true, status });
}

async function adminAdsPay(b, admin, fs) {
  if (b.save !== true) {
    const cfg = await fs.get("config/ads_pay");
    return json({ usdt: (cfg && cfg.data.usdt) || "", superkey: (cfg && cfg.data.superkey) || "" });
  }
  const usdt = String(b.usdt || "").trim();
  const superkey = String(b.superkey || "").replace(/[\s-]/g, "");
  if (usdt && !/^T[1-9A-HJ-NP-Za-km-z]{33}$/.test(usdt)) throw new ApiError(400, "bad_wallet");
  if (superkey && !/^\d{8,20}$/.test(superkey)) throw new ApiError(400, "bad_superkey");
  await fs.commit([fs.set("config/ads_pay", { usdt, superkey, at: new Date() })]);
  await audit(fs, admin, "ads_pay", "config", `${usdt ? "usdt" : ""} ${superkey ? "superkey" : ""}`);
  return json({ ok: true, usdt, superkey });
}

async function adminAdreqInvoice(b, admin, env, fs, request) {
  const doc = await adreqGet(fs, b.id);
  const r = doc.data;
  if (["published", "banned"].includes(r.status)) throw new ApiError(409, "already_done");
  const cfgDoc = await fs.get("config/ads_pay");
  const cfg = cfgDoc ? cfgDoc.data : {};
  if ((r.pay === "usdt" && !cfg.usdt) || (r.pay !== "usdt" && !cfg.superkey)) throw new ApiError(400, "pay_settings");
  const tok = randomId(40);
  const exp = new Date(Date.now() + ADREQ_PAY_MS);
  const lang = r.lang === "en" ? "en" : "ar";
  const t = MAIL_TEXT[lang];
  const link = `${ADREQ_SITE}/passkalpay/${doc.id}?t=${tok}`;
  const base = new URL(request.url).origin;
  const thumb = r.photo ? `<div style="text-align:center;margin:8px 0 4px"><img src="${base}/v1/public/adreq/thumb?id=${doc.id}&t=${tok}" width="120" height="120" alt="" style="border-radius:16px;border:1px solid #EEE"></div>` : "";
  const { rows } = payRows(lang, r, cfg);
  const button = `<div style="text-align:center;margin:22px 0 8px"><a href="${link}" style="display:inline-block;background:#1E8E3E;color:#FFFFFF;font-size:17px;font-weight:700;text-decoration:none;padding:14px 38px;border-radius:28px">${esc(t.payNow)}</a></div><p style="font-size:13px;color:#5F6368;text-align:center;margin:0">${esc(t.payLink)}</p>`;
  await sendMail(env, r.email, t.payTitle, `${t.payTitle}\n\n${t.payIntro}\n\n${rows.map((x) => `${x[0]}: ${x[1]}`).join("\n")}\n\n${t.payNow}: ${link}\n${t.payLink}`, adMailHtml(lang, t.payTitle, esc(t.payIntro), thumb + rowsHtml(rows) + button));
  await fs.commit([fs.merge(`ad_requests/${doc.id}`, { status: "invoiced", pay_t: tok, pay_exp: exp, invoiced_at: new Date() })]);
  await adreqAnswered(env, r);
  await audit(fs, admin, "adreq_invoice", doc.id, r.no);
  return json({ ok: true, link, exp: exp.getTime() });
}

/** Publish straight from the request: picture, title, details, link and hours already filled in. */
async function adminAdreqPublish(b, admin, env, fs) {
  const doc = await adreqGet(fs, b.id);
  const r = doc.data;
  if (r.status === "published") throw new ApiError(409, "already_done");
  if (r.status === "banned") throw new ApiError(409, "banned");
  let photo = b.photo ? mediaIdOf(String(b.photo)) : "";
  if (!b.photo) {
    if (!r.photo) throw new ApiError(400, "need_photo");
    const obj = await env.MEDIA.get(`adreq/${doc.id}`);
    if (!obj) throw new ApiError(400, "need_photo");
    const bytes = new Uint8Array(await obj.arrayBuffer());
    const size = adJpegSize(bytes) || { w: 512, h: 512 };
    const up = await storeUpload(env, fs, ADMIN_UID, "ad", { bytes, mime: "image/jpeg", name: "ad.jpg", w: size.w, h: size.h });
    photo = up.id;
  }
  const hours = AD_HOURS.includes(Number(b.hours)) ? Number(b.hours) : r.hours;
  const link = r.kind === "channel" ? `${ADREQ_SITE}/c/${r.where.replace(/^@/, "")}` : (/^https:\/\//i.test(r.where) ? r.where : "");
  const made = await adminAdCreate({ title: r.title, body: r.body, link, hours, interests: r.interests, photo }, admin, fs);
  const out = await made.json();
  const lang = r.lang === "en" ? "en" : "ar";
  const text = lang === "en"
    ? `Welcome, your ad was accepted. It will show inside Passkal and end after ${hours} hours.`
    : `مرحباً بك، تم قبول إعلانك. سوف يظهر داخل Passkal وينتهي بعد ${hours} ساعة.`;
  await fs.commit([fs.merge(`ad_requests/${doc.id}`, { status: "published", ad: out.id, published_at: new Date(), pay_t: null })]);
  await adreqAnswered(env, r);
  let mailed = true;
  if (b.mail !== false) {
    try {
      const t = MAIL_TEXT[lang];
      await sendMail(env, r.email, t.msgTitle, `${text}\n\n${t.request}: ${r.no}`, adMailHtml(lang, t.msgTitle, esc(text), rowsHtml([[t.request, r.no], [t.adTitle, r.title]])));
    } catch {
      mailed = false;
    }
  }
  return json({ ok: true, ad: out.id, mailed, text });
}

/** A fake payment proof (or abuse): banned for good — e-mail, network and browser. */
async function adminAdreqBan(b, admin, env, fs) {
  const doc = await adreqGet(fs, b.id);
  const r = doc.data;
  const keys = [{ eh: r.eh, ih: r.ih, fh: r.fh }];
  if (r.proof_ih || r.proof_fh) keys.push({ eh: "", ih: r.proof_ih || "", fh: r.proof_fh || "" });
  for (const k of keys) await adMark(env, "adb", k, doc.id);
  await adUnmark(env, "adp", { eh: r.eh, ih: r.ih, fh: r.fh });
  await fs.commit([fs.merge(`ad_requests/${doc.id}`, { status: "banned", banned_at: new Date(), pay_t: null })]);
  await audit(fs, admin, "adreq_ban", doc.id, r.no);
  return json({ ok: true });
}

async function adminAdreqImage(env, id, which) {
  const obj = await env.MEDIA.get(`${which === "proof" ? "adproof" : "adreq"}/${id}`);
  if (!obj) throw new ApiError(404, "not_found");
  return new Response(obj.body, { headers: { "Content-Type": (obj.httpMetadata && obj.httpMetadata.contentType) || "image/jpeg", "X-Content-Type-Options": "nosniff", "Cache-Control": "no-store", "Content-Security-Policy": "sandbox; default-src 'none'" } });
}

/* v35: Passkal's mark (the origami bird in its dark circle), 112 px, sent inside every e-mail. */
const MAIL_LOGO_CID = "logo@passkal";
const MAIL_LOGO_PNG = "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";
