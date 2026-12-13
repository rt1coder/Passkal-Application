/* ---------------- private channels: invite links, join requests, the channel registry ---------------- */
// invites/{code} = { channel, kind: "main" | "temp", max (0 = no limit), used, until (null = no time limit), off }.
// The main link is the channel's own (made with the channel, changed in "edit"); the owner can add up to
// LINK_ACTIVE_MAX temporary ones. A link that is off, past its time or full is dead: anyone opening it
// gets "not found" (the same as a deleted channel), never the channel.
// With "approve" on, a private link doesn't let people in: it files a request the owner accepts or refuses.
// A refused-with-ban person (7 days) also only ever sees "not found".

const LINK_ACTIVE_MAX = 20;
const LINK_USES_MAX = 100000; // this number means "no limit"
const LINK_MINUTES_MAX = 5000;
const LINK_LIST_MAX = 60;
const REQ_BAN_MS = 7 * 24 * 60 * 60 * 1000;
const REQ_PAGE = 100;
const JOINS_PAGE = 200;

function linkDead(inv) {
  if (!inv) return true;
  const d = inv.data || {};
  if (d.off) return true;
  if (d.until && new Date(d.until).getTime() <= Date.now()) return true;
  const max = Number(d.max || 0);
  return max > 0 && Number(d.used || 0) >= max;
}

function linkOut(code, d, main) {
  const max = Number(d.max || 0);
  const until = d.until ? new Date(d.until).getTime() : 0;
  return {
    code, main, max, used: Number(d.used || 0), until, off: !!d.off,
    created: d.created_at ? new Date(d.created_at).getTime() : 0,
    dead: linkDead({ data: d }),
  };
}

function newLinkCode() {
  const abc = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
  const r = crypto.getRandomValues(new Uint8Array(20));
  let s = "";
  for (const x of r) s += abc[x % abc.length];
  return s;
}

async function reqBanned(fs, id, uid) {
  const b = await fs.get(`channels/${id}/req_bans/${uid}`);
  return !!(b && b.data.until && new Date(b.data.until).getTime() > Date.now());
}

/** The writes that put [uid] into channel [id] (and count the link they came by). */
function joinWrites(fs, id, uid, code, now) {
  const w = [
    fs.create(`subscriptions/${uid}_${id}`, { uid, channel: id, joined_at: now }),
    fs.increment(`channels/${id}`, "subscribers", 1),
    fs.set(`channels/${id}/members/${uid}`, { uid, joined_at: now }),
  ];
  if (code) w.push(fs.set(`channels/${id}/link_joins/${code}_${uid}`, { code, uid, at: now }));
  return w;
}

/**
 * Joining a private channel by a link (called from channelJoin). Returns a Response when it's handled
 * here (a request was filed), or null when the join itself should go on (its writes added to [writes]).
 */
async function privateJoin(fs, b, who, id, ch, now) {
  const code = inviteCode(b.invite);
  if (!code) throw new ApiError(403, "private");
  const inv = await fs.get(`invites/${code}`);
  if (!inv || Number(inv.data.channel) !== id || linkDead(inv)) throw new ApiError(404, "link_dead");
  if (await reqBanned(fs, id, who.uid)) throw new ApiError(404, "link_dead");
  if (ch.data.approve) {
    await fs.commit([fs.set(`channels/${id}/requests/${who.uid}`, { uid: who.uid, at: now, code })]);
    return { requested: true };
  }
  const w = joinWrites(fs, id, who.uid, code, now);
  // The link's counter moves only if nobody else used its last place at the same moment.
  w.push(fs.transform(`invites/${code}`, [{ fieldPath: "used", increment: { integerValue: "1" } }], { updateTime: inv.updateTime }));
  return { writes: w };
}

async function ownedPrivate(fs, b, who) {
  const id = channelId(b.channel);
  if (id === OFFICIAL_ID) throw new ApiError(403, "not_owner");
  const ch = await staffChannel(fs, id, who.uid, "invite");
  if (ch.data.is_public) throw new ApiError(400, "not_private");
  return { id, ch };
}

/** Owner: every link of the channel (the main one first), with how many came in and whether it still works. */
async function linksList(b, who, env) {
  const fs = await firestore(env);
  const { id, ch } = await ownedPrivate(fs, b, who);
  const rows = await fs.query("invites", { field: "channel", op: "EQUAL", value: id }, LINK_LIST_MAX);
  const main = inviteCode(ch.data.invite);
  const out = rows.filter((r) => r.data.kind === "temp" || r.id === main).map((r) => linkOut(r.id, r.data, r.id === main));
  out.sort((x, y) => (y.main ? 1 : 0) - (x.main ? 1 : 0) || y.created - x.created);
  // A temporary link that has run out (time, people or turned off) is shown this once (its fireworks),
  // then deleted for good: the link and the list of who came in by it.
  const dead = rows.filter((r) => r.data.kind === "temp" && r.id !== main && linkDead(r)).slice(0, 10);
  if (dead.length) {
    try {
      const writes = dead.map((r) => fs.del(`invites/${r.id}`));
      for (const r of dead.slice(0, 3)) {
        const js = await fs.query("link_joins", { field: "code", op: "EQUAL", value: r.id }, 100, { parent: `channels/${id}` });
        js.forEach((j) => writes.push(fs.del(`channels/${id}/link_joins/${j.id}`)));
      }
      await fs.commit(writes.slice(0, 400));
    } catch {}
  }
  return json({ links: out, approve: !!ch.data.approve });
}

/** Owner: a new temporary link. max: 1..100000 (100000 = no limit); minutes: 0 (no time limit) or 1..5000. */
async function linkCreate(b, who, env) {
  const fs = await firestore(env);
  const { id } = await ownedPrivate(fs, b, who);
  const max = Number(b.max);
  const minutes = Number(b.minutes);
  if (!Number.isInteger(max) || max < 1 || max > LINK_USES_MAX) throw new ApiError(400, "bad_max");
  if (!Number.isInteger(minutes) || minutes < 0 || minutes > LINK_MINUTES_MAX) throw new ApiError(400, "bad_minutes");
  const rows = await fs.query("invites", { field: "channel", op: "EQUAL", value: id }, LINK_LIST_MAX);
  const live = rows.filter((r) => r.data.kind === "temp" && !linkDead(r));
  if (live.length >= LINK_ACTIVE_MAX) throw new ApiError(403, "link_limit");
  // Old dead links are cleared out once there are many.
  const dead = rows.filter((r) => r.data.kind === "temp" && linkDead(r));
  const now = new Date();
  const code = newLinkCode();
  const d = { channel: id, kind: "temp", max: max >= LINK_USES_MAX ? 0 : max, used: 0, until: minutes > 0 ? new Date(Date.now() + minutes * 60000) : null, off: false, created_at: now, by: who.uid };
  const writes = [fs.create(`invites/${code}`, d)];
  if (rows.length >= LINK_LIST_MAX - 5) dead.slice(0, 10).forEach((r) => writes.push(fs.del(`invites/${r.id}`)));
  await commitOr(fs, writes, "busy");
  return json({ link: linkOut(code, d, false) });
}

/** Owner: a temporary link stops working at once (the main link is changed from "edit channel"). */
async function linkRevoke(b, who, env) {
  const fs = await firestore(env);
  const { id } = await ownedPrivate(fs, b, who);
  const code = String(b.code || "");
  if (!/^[A-Za-z0-9]{8,32}$/.test(code)) throw new ApiError(400, "bad_request");
  const inv = await fs.get(`invites/${code}`);
  if (!inv || Number(inv.data.channel) !== id || inv.data.kind !== "temp") throw new ApiError(404, "not_found");
  await fs.commit([fs.merge(`invites/${code}`, { off: true })]);
  return json({ link: linkOut(code, { ...inv.data, off: true }, false) });
}

/** Owner: who came in by a link. */
async function linkJoins(b, who, env) {
  const fs = await firestore(env);
  const { id } = await ownedPrivate(fs, b, who);
  const code = String(b.code || "");
  if (!/^[A-Za-z0-9]{8,32}$/.test(code)) throw new ApiError(400, "bad_request");
  const rows = await fs.query("link_joins", { field: "code", op: "EQUAL", value: code }, JOINS_PAGE, { parent: `channels/${id}` });
  const accs = await fs.batchGet(rows.map((r) => `accounts/${r.data.uid}`));
  const out = [];
  rows.forEach((r, i) => {
    const a = accs[i] && accs[i].data;
    if (!a || a.status !== "active") return;
    out.push({ uid: r.data.uid, name: personName(a), photo: a.photo_key || "", at: ms(r.data.at) });
  });
  out.sort((x, y) => y.at - x.at);
  return json({ people: out });
}

/** Owner: the people asking to join, newest first. */
async function requestsList(b, who, env) {
  const fs = await firestore(env);
  const { id, ch } = await ownedPrivate(fs, b, who);
  const rows = await fs.query("requests", null, REQ_PAGE, { parent: `channels/${id}`, orderBy: "at", desc: true });
  const accs = await fs.batchGet(rows.map((r) => `accounts/${r.id}`));
  const out = [];
  const gone = [];
  rows.forEach((r, i) => {
    const a = accs[i] && accs[i].data;
    if (!a || a.status !== "active") return void gone.push(r.id);
    out.push({ uid: r.id, name: personName(a), photo: a.photo_key || "", at: ms(r.data.at) });
  });
  if (gone.length) await fs.commit(gone.map((u) => fs.del(`channels/${id}/requests/${u}`))).catch(() => {});
  return json({ requests: out, approve: !!ch.data.approve });
}

/** Owner: accept, refuse, or refuse and keep them out for 7 days (they only ever see "not found"). */
async function requestDecide(b, who, env, ctx) {
  const fs = await firestore(env);
  const { id, ch } = await ownedPrivate(fs, b, who);
  const uid = uidArg(b.uid);
  const act = String(b.act || "");
  if (!["accept", "reject", "ban"].includes(act)) throw new ApiError(400, "bad_request");
  const req = await fs.get(`channels/${id}/requests/${uid}`);
  if (!req) throw new ApiError(404, "not_found");
  const now = new Date();
  if (act === "accept") {
    if (kickedFrom(ch, uid)) throw new ApiError(403, "banned_user");
    if (Number(ch.data.subscribers || 0) >= CHANNEL_MEMBERS_MAX) throw new ApiError(403, "channel_full");
    const sub = await fs.get(`subscriptions/${uid}_${id}`);
    const writes = [fs.del(`channels/${id}/requests/${uid}`)];
    const code = String(req.data.code || "");
    if (!sub) {
      writes.push(...joinWrites(fs, id, uid, /^[A-Za-z0-9]{8,32}$/.test(code) ? code : "", now));
      if (/^[A-Za-z0-9]{8,32}$/.test(code)) {
        const inv = await fs.get(`invites/${code}`);
        if (inv && Number(inv.data.channel) === id) writes.push(fs.transform(`invites/${code}`, [{ fieldPath: "used", increment: { integerValue: "1" } }]));
      }
    }
    await commitOr(fs, writes, "busy");
    if (!sub) later(ctx, pushFollow(env, uid, id, true));
    return json({ ok: true, subscribers: Number(ch.data.subscribers || 0) + (sub ? 0 : 1) });
  }
  const writes = [fs.del(`channels/${id}/requests/${uid}`)];
  if (act === "ban") writes.push(fs.set(`channels/${id}/req_bans/${uid}`, { uid, until: new Date(Date.now() + REQ_BAN_MS), by: who.uid }));
  await fs.commit(writes);
  return json({ ok: true });
}

/** Owner: turn "approve before joining" on or off (private channels only). */
async function approveSet(b, who, env) {
  const fs = await firestore(env);
  const { id, ch } = await ownedPrivate(fs, b, who);
  const on = b.on === true;
  await fs.commit([fs.merge(`channels/${id}`, { approve: on }, { updateTime: ch.updateTime })]);
  return json({ ok: true, approve: on });
}

/* ---------- the registry of created channels (kept even after a channel is deleted) ---------- */

async function registryAdd(fs, id, d, uid, now) {
  try {
    const acc = await fs.get(`accounts/${uid}`);
    await fs.commit([fs.set(`channel_log/${id}`, {
      id: Number(id), title: String(d.title || "").slice(0, 64), username: d.username || "", is_public: !!d.is_public,
      owner_uid: uid, owner_pid: (acc && acc.data.pid) || "", created_at: now,
    })]);
  } catch (e) {
    console.error("registry", e && e.message);
  }
}

/** Dashboard: newest created channels (with whether each still exists). */
async function adminChannelsLog(b, fs) {
  const rows = await fs.query("channel_log", null, 100, { orderBy: "created_at", desc: true });
  const chs = await fs.batchGet(rows.map((r) => `channels/${r.id}`));
  return json({
    channels: rows.map((r, i) => {
      const c = chs[i] && chs[i].data;
      const state = !c ? "gone" : c.removed ? String(c.removed) : c.banned ? "violation" : "live";
      return {
        id: Number(r.data.id || r.id), title: c && !c.removed ? c.title || r.data.title : r.data.title, username: r.data.username || "",
        is_public: !!r.data.is_public, owner_pid: r.data.owner_pid || "", created_at: ms(r.data.created_at), state,
        subscribers: c ? Number(c.subscribers || 0) : 0,
      };
    }),
  });
}

/* ---------- hashtags: hashtags/{tag}_{channel} = { tag, channel, at } (public channels only) ---------- */

const TAGS_PER_POST = 10;
const TAG_LIST_MAX = 200;
const tagCache = new Map();

function tagKey(raw) {
  return String(raw || "").toLowerCase()
    .replace(/[ً-ٰٟـ]/g, "")
    .replace(/[أإآٱ]/g, "ا").replace(/ى/g, "ي").replace(/ة/g, "ه")
    .replace(/[^\p{L}\p{N}_]/gu, "").slice(0, 32);
}

function tagsIn(text) {
  const out = new Set();
  const re = /(^|[^\p{L}\p{N}_&/])#([\p{L}\p{N}_]{2,32})/gu;
  let m;
  while ((m = re.exec(String(text || ""))) && out.size < TAGS_PER_POST) {
    const k = tagKey(m[2]);
    if (k.length >= 2) out.add(k);
  }
  return [...out];
}

/** After a post (or an edit) in a public channel: its hashtags point at the channel. Never fails the post. */
async function tagIndex(fs, id, chData, text) {
  if (!chData || !chData.is_public || Number(id) === OFFICIAL_ID) return;
  const tags = tagsIn(text);
  if (!tags.length) return;
  const now = new Date();
  try {
    await fs.commit(tags.map((t) => fs.set(`hashtags/${t}_${id}`, { tag: t, channel: Number(id), at: now })));
  } catch (e) {
    console.error("tags", e && e.message);
  }
}

/** A hashtag → the public channels that used it, newest use first. */
async function hashtagChannels(b, who, env) {
  const tag = tagKey(b.tag);
  if (tag.length < 2) throw new ApiError(400, "bad_tag");
  const hit = tagCache.get(tag);
  if (hit && Date.now() - hit.at < 60000) return json({ channels: hit.list });
  const fs = await firestore(env);
  const rows = await fs.query("hashtags", { field: "tag", op: "EQUAL", value: tag }, TAG_LIST_MAX);
  rows.sort((x, y) => new Date(y.data.at).getTime() - new Date(x.data.at).getTime());
  const ids = [...new Set(rows.map((r) => Number(r.data.channel)))].slice(0, 100);
  const chs = ids.length ? await fs.batchGet(ids.map((i) => `channels/${i}`)) : [];
  const list = [];
  chs.forEach((c, i) => {
    if (!c || !c.data.is_public || c.data.removed || c.data.banned) return;
    list.push(channelOut(ids[i], c.data, ""));
  });
  if (tagCache.size > 500) tagCache.clear();
  tagCache.set(tag, { at: Date.now(), list });
  return json({ channels: list });
}

/* ---------- link preview: the server reads the page (text only), never the phone ---------- */

const PREVIEW_MAX_BYTES = 200 * 1024;
const PREVIEW_TIMEOUT_MS = 4000;
const PREVIEW_PER_MIN = 20;
const previewCache = new Map();
const previewHits = new Map();

function previewUrlOk(raw) {
  let u;
  try { u = new URL(String(raw || "")); } catch { return null; }
  if (u.protocol !== "https:" && u.protocol !== "http:") return null;
  if (u.username || u.password) return null;
  if (u.port && u.port !== "80" && u.port !== "443") return null;
  const h = u.hostname.toLowerCase();
  if (!h.includes(".") || h.length > 253) return null;
  if (/^[0-9.]+$/.test(h) || h.includes(":") || h.startsWith("[")) return null;
  if (/(^|\.)(localhost|local|internal|lan|home|corp|intranet)$/.test(h)) return null;
  if (String(raw).length > 300) return null;
  u.hash = "";
  return u;
}

function htmlText(s) {
  return String(s || "")
    .replace(/&amp;/g, "&").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&quot;/g, '"').replace(/&#39;|&#x27;|&apos;/g, "'")
    .replace(/&#(\d{1,6});/g, (m, n) => { const c = Number(n); return c > 31 && c < 0x110000 ? String.fromCodePoint(c) : " "; })
    .replace(/[\u0000-\u001f\u007f‪-‮⁦-⁩]/g, " ")
    .replace(/\s+/g, " ").trim();
}

function metaOf(html, names) {
  for (const n of names) {
    const re = new RegExp(`<meta[^>]+(?:property|name)=["']${n}["'][^>]*>`, "i");
    const tag = re.exec(html);
    if (tag) {
      const c = /content=["']([^"']*)["']/i.exec(tag[0]);
      if (c && c[1].trim()) return htmlText(c[1]);
    }
  }
  return "";
}

async function linkPreview(b, who) {
  const now = Date.now();
  const h = previewHits.get(who.uid);
  if (!h || now - h.t > 60000) {
    if (previewHits.size > 5000) previewHits.clear();
    previewHits.set(who.uid, { t: now, n: 1 });
  } else if (++h.n > PREVIEW_PER_MIN) {
    throw new ApiError(429, "rate_limited");
  }
  let u = previewUrlOk(b.url);
  if (!u) throw new ApiError(400, "bad_url");
  const key = u.toString();
  const hit = previewCache.get(key);
  if (hit && now - hit.at < 6 * 3600 * 1000) return json(hit.data);
  let res = null;
  const ac = new AbortController();
  const timer = setTimeout(() => ac.abort(), PREVIEW_TIMEOUT_MS);
  try {
    for (let hop = 0; hop < 4; hop++) {
      res = await fetch(u.toString(), {
        redirect: "manual", signal: ac.signal,
        headers: { "User-Agent": "PasskalPreview/1.0 (+https://passkalcom.web.app)", Accept: "text/html" },
      });
      if (res.status >= 300 && res.status < 400 && res.headers.get("Location")) {
        u = previewUrlOk(new URL(res.headers.get("Location"), u).toString());
        if (!u) throw new ApiError(400, "bad_url");
        continue;
      }
      break;
    }
    if (!res || !res.ok || !/text\/html|application\/xhtml/i.test(res.headers.get("Content-Type") || "")) throw new ApiError(404, "no_preview");
    const reader = res.body.getReader();
    const chunks = [];
    let got = 0;
    while (got < PREVIEW_MAX_BYTES) {
      const { done, value } = await reader.read();
      if (done) break;
      chunks.push(value);
      got += value.length;
    }
    try { await reader.cancel(); } catch {}
    const bytes = new Uint8Array(Math.min(got, PREVIEW_MAX_BYTES));
    let o = 0;
    for (const c of chunks) { const n = Math.min(c.length, bytes.length - o); if (n <= 0) break; bytes.set(c.subarray(0, n), o); o += n; }
    const html = new TextDecoder("utf-8", { fatal: false }).decode(bytes);
    const head = html.slice(0, 150000);
    let title = metaOf(head, ["og:title", "twitter:title"]);
    if (!title) { const t = /<title[^>]*>([\s\S]{1,400}?)<\/title>/i.exec(head); title = t ? htmlText(t[1]) : ""; }
    const desc = metaOf(head, ["og:description", "twitter:description", "description"]);
    const site = metaOf(head, ["og:site_name", "application-name"]);
    // The page's picture (its address only; the phone asks /v1/link/image, never the site itself).
    let image = "";
    const img = metaOf(head, ["og:image", "twitter:image"]);
    if (img) {
      try { const iu = previewUrlOk(new URL(img, u).toString()); if (iu) image = iu.toString().slice(0, 500); } catch {}
    }
    const data = { title: title.slice(0, 120), desc: desc.slice(0, 200), site: site.slice(0, 60), host: u.hostname.replace(/^www\./, ""), image };
    if (!data.title) throw new ApiError(404, "no_preview");
    if (previewCache.size > 500) previewCache.clear();
    previewCache.set(key, { at: now, data });
    return json(data);
  } catch (e) {
    if (e instanceof ApiError) throw e;
    throw new ApiError(404, "no_preview");
  } finally {
    clearTimeout(timer);
  }
}

const PREVIEW_IMG_MAX = 300 * 1024;

/**
 * A link's picture, fetched by the server (the reader's address never reaches the site): a JPEG / PNG /
 * WebP / GIF of 300 KB at most, checked by its first bytes, sent back as base64.
 */
async function linkImage(b, who) {
  const now = Date.now();
  const h = previewHits.get(who.uid);
  if (h && now - h.t <= 60000 && ++h.n > PREVIEW_PER_MIN * 2) throw new ApiError(429, "rate_limited");
  let u = previewUrlOk(b.url);
  if (!u) throw new ApiError(400, "bad_url");
  const ac = new AbortController();
  const timer = setTimeout(() => ac.abort(), PREVIEW_TIMEOUT_MS);
  try {
    let res = null;
    for (let hop = 0; hop < 3; hop++) {
      res = await fetch(u.toString(), { redirect: "manual", signal: ac.signal, headers: { "User-Agent": "PasskalPreview/1.0 (+https://passkalcom.web.app)", Accept: "image/*" } });
      if (res.status >= 300 && res.status < 400 && res.headers.get("Location")) {
        u = previewUrlOk(new URL(res.headers.get("Location"), u).toString());
        if (!u) throw new ApiError(400, "bad_url");
        continue;
      }
      break;
    }
    if (!res || !res.ok) throw new ApiError(404, "no_preview");
    const len = Number(res.headers.get("Content-Length") || 0);
    if (len > PREVIEW_IMG_MAX) throw new ApiError(413, "too_big");
    const reader = res.body.getReader();
    const chunks = [];
    let got = 0;
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      got += value.length;
      if (got > PREVIEW_IMG_MAX) { try { await reader.cancel(); } catch {} throw new ApiError(413, "too_big"); }
      chunks.push(value);
    }
    const bytes = new Uint8Array(got);
    let o = 0;
    for (const c of chunks) { bytes.set(c, o); o += c.length; }
    const mime = imageKind(bytes);
    if (!mime) throw new ApiError(415, "not_a_picture");
    let bin = "";
    for (let i = 0; i < bytes.length; i += 0x8000) bin += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
    return json({ mime, data: btoa(bin) });
  } catch (e) {
    if (e instanceof ApiError) throw e;
    throw new ApiError(404, "no_preview");
  } finally {
    clearTimeout(timer);
  }
}

/** What the first bytes say the picture is (nothing else is accepted). */
function imageKind(b) {
  if (b.length > 3 && b[0] === 0xff && b[1] === 0xd8 && b[2] === 0xff) return "image/jpeg";
  if (b.length > 8 && b[0] === 0x89 && b[1] === 0x50 && b[2] === 0x4e && b[3] === 0x47) return "image/png";
  if (b.length > 12 && b[0] === 0x52 && b[1] === 0x49 && b[2] === 0x46 && b[3] === 0x46 && b[8] === 0x57 && b[9] === 0x45 && b[10] === 0x42 && b[11] === 0x50) return "image/webp";
  if (b.length > 6 && b[0] === 0x47 && b[1] === 0x49 && b[2] === 0x46) return "image/gif";
  return "";
}
