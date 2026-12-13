/* ---------------- v35 ----------------
 * Feature switches + maintenance (dashboard), channel extras (welcome message, colour, room picture,
 * auto-delete, restrict, messages to the channel, stories, boosts, similar channels), emoji status,
 * 2F tries typed on the phone's own check, the phone's DRM id against ban evasion, and verification
 * requests from the website (e-mail code, captcha, a proof video uploaded in parts).
 */

const WELCOME_MAX = 100;
const CHANNEL_COLORS = 16; // 0..15 like the app's palette; -1 = default
const CHANNEL_MEMBERS_MAX = 100000;
const AUTODEL_CHOICES = [0, ...[1, 2, 3, 4, 5, 6].map((d) => d * 86400), ...[1, 2, 3].map((w) => w * 7 * 86400), ...[1, 2, 3, 4, 5, 6].map((m) => m * 30 * 86400), 365 * 86400];
const DM_TEXT_MAX = 1600;
const DM_PAGE = 100;
const DM_PER_MIN = 30;
const STORY_TEXT_MAX = 300;
const STORIES_PER_DAY = 3;
const STORY_MS = 24 * 3600 * 1000;
const STORY_VIDEO_SEC = 180;
const STORY_AUD_MAX = 500;
const SIMILAR_MIN_MEMBERS = 50;
// Emoji status: animated Passkal emoji only; none that look like a check mark (x001–x024) and no still stickers (x259–x263).
const ES_OK = new Set(PK_IDS.filter((x) => { const n = Number(x.slice(1)); return n > 24 && (n < 259 || n > 263); }));

/* ---------- feature switches + maintenance (kept in KV, read at most every 20 s per server copy) ---------- */

const FEATURE_DEFAULTS = { files: true, media: true, voice: true, round: true, app: true, emoji2: true, note_ar: "", note_en: "", site: "https://passkalcom.web.app" };
let featCache = { at: 0, v: null };

async function featuresOf(env, fresh = false) {
  if (!fresh && featCache.v && Date.now() - featCache.at < 20000) return featCache.v;
  let v = { ...FEATURE_DEFAULTS };
  try {
    const raw = await env.LIMITS.get("features_v35");
    if (raw) v = { ...v, ...JSON.parse(raw) };
  } catch {}
  featCache = { at: Date.now(), v };
  return v;
}

function featuresOut(f) {
  return { files: f.files !== false, media: f.media !== false, voice: f.voice !== false, round: f.round !== false, app: f.app !== false, emoji2: f.emoji2 !== false, note_ar: f.note_ar || "", note_en: f.note_en || "", site: f.site || FEATURE_DEFAULTS.site };
}

/** Everything but the public pages, the dashboard and crash logs answers "maintenance" while the app is switched off. */
async function maintenanceGate(env, path) {
  if (!path.startsWith("/v1/") || path.startsWith("/v1/public/") || path.startsWith("/v1/admin/") || path === "/v1/health" || path === "/v1/logs") return;
  const f = await featuresOf(env);
  if (f.app === false) throw new ApiError(503, "maintenance", { note_ar: f.note_ar || "", note_en: f.note_en || "", site: f.site || FEATURE_DEFAULTS.site });
}

async function featureNeed(env, key) {
  const f = await featuresOf(env);
  if (f[key] === false) throw new ApiError(403, "feature_off", { feature: key });
}

async function featuresPublic(env) {
  return json(featuresOut(await featuresOf(env)));
}

async function adminFeaturesSet(b, admin, env, fs) {
  const cur = await featuresOf(env, true);
  const next = { ...cur };
  for (const k of ["files", "media", "voice", "round", "app", "emoji2"]) if (typeof b[k] === "boolean") next[k] = b[k];
  if (b.note_ar !== undefined) next.note_ar = String(b.note_ar || "").slice(0, 300);
  if (b.note_en !== undefined) next.note_en = String(b.note_en || "").slice(0, 300);
  if (b.site !== undefined) {
    const s = String(b.site || "").trim();
    next.site = /^https:\/\/[^\s<>"']{3,200}$/.test(s) ? s : FEATURE_DEFAULTS.site;
  }
  await env.LIMITS.put("features_v35", JSON.stringify(next));
  featCache = { at: Date.now(), v: next };
  await audit(fs, admin, "features", "app", JSON.stringify(featuresOut(next)).slice(0, 200));
  return json(featuresOut(next));
}

/* ---------- channel settings: welcome message, colour, room picture, messages, auto-delete ---------- */

function channelExtras(d, uid) {
  const staff = d.owner_uid === uid || !!adminsOf(d)[uid];
  const story = Number(d.story_exp || 0);
  return {
    color: Number.isInteger(d.color) ? d.color : -1,
    rbg: d.rbg || "",
    dm: Number(d.dm || 0),
    boosts: Number(d.boosts || 0),
    // v35: the channel's own moving emoji next to its name (set by the owner, like a mark).
    ...(d.es && ES_OK.has(String(d.es)) ? { es: String(d.es) } : {}),
    ...(story > Date.now() ? { story } : {}),
    ...(staff ? { welcome: d.welcome || "", autodel: Number(d.autodel || 0) } : {}),
  };
}

async function channelSettings(b, who, env) {
  const id = channelId(b.id);
  const fs = await firestore(env);
  const ch = await staffChannel(fs, id, who.uid, "info");
  const owner = ch.data.owner_uid === who.uid;
  const f = {};
  if (b.welcome !== undefined) {
    const w = cleanText(String(b.welcome || "").replace(/\n{2,}/g, "\n"), WELCOME_MAX);
    if (w === null) throw new ApiError(400, "bad_text");
    f.welcome = w;
  }
  if (b.color !== undefined) {
    const c = Number(b.color);
    if (!Number.isInteger(c) || c < -1 || c >= CHANNEL_COLORS) throw new ApiError(400, "bad_color");
    f.color = c;
  }
  if (b.rbg !== undefined) {
    f.rbg = b.rbg ? await ownPicture(fs, b.rbg, who.uid) : "";
  }
  if (b.dm !== undefined) {
    if (!owner) throw new ApiError(403, "not_owner");
    const v = Number(b.dm);
    if (![0, 1, 2].includes(v)) throw new ApiError(400, "bad_request");
    f.dm = v;
  }
  if (b.es !== undefined) {
    if (!owner) throw new ApiError(403, "not_owner");
    const e = String(b.es || "");
    if (e && !ES_OK.has(e)) throw new ApiError(400, "bad_emoji");
    f.es = e;
  }
  if (b.autodel !== undefined) {
    if (!owner) throw new ApiError(403, "not_owner");
    const v = Number(b.autodel);
    if (!AUTODEL_CHOICES.includes(v)) throw new ApiError(400, "bad_time");
    f.autodel = v;
    f.ad_on = v > 0;
    f.ad_run = 0;
  }
  if (!Object.keys(f).length) throw new ApiError(400, "bad_request");
  await fs.commit([fs.merge(`channels/${id}`, f, { updateTime: ch.updateTime }, { rev: 1 })]);
  if (f.rbg !== undefined && ch.data.rbg && ch.data.rbg !== f.rbg) await dropMedia(env, fs, [ch.data.rbg]);
  return json({ channel: channelOut(id, { ...ch.data, ...f }, who.uid) });
}

/* ---------- restrict: no comments, reactions or messages from this person in this channel ---------- */

async function restricted(fs, id, uid) {
  return !!(await fs.get(`restricts/${id}_${uid}`));
}

async function channelRestrict(b, who, env) {
  const id = channelId(b.id);
  const uid = uidArg(b.uid);
  const fs = await firestore(env);
  const ch = await staffChannel(fs, id, who.uid, "ban");
  if (uid === ch.data.owner_uid || uid === who.uid) throw new ApiError(400, "bad_request");
  if (b.on) await fs.commit([fs.set(`restricts/${id}_${uid}`, { channel: id, uid, by: who.uid, at: new Date() })]);
  else await fs.commit([fs.del(`restricts/${id}_${uid}`)]);
  return json({ ok: true, on: !!b.on });
}

async function restrictState(b, who, env) {
  const id = channelId(b.id);
  const uid = b.uid ? uidArg(b.uid) : who.uid;
  const fs = await firestore(env);
  if (uid !== who.uid) await staffChannel(fs, id, who.uid, "ban");
  return json({ on: await restricted(fs, id, uid) });
}

/* ---------- boosts: any account, once per channel ---------- */

async function boostAdd(b, who, env) {
  const id = channelId(b.channel);
  if (id === OFFICIAL_ID) throw new ApiError(400, "bad_request");
  const fs = await firestore(env);
  const ch = await readable(fs, id, who.uid);
  if (await fs.get(`boosts/${id}_${who.uid}`)) return json({ ok: true, mine: true, count: Number(ch.data.boosts || 0) });
  await commitOr(fs, [
    fs.create(`boosts/${id}_${who.uid}`, { channel: id, uid: who.uid, at: new Date() }),
    fs.merge(`channels/${id}`, {}, null, { boosts: 1 }),
  ], "already");
  return json({ ok: true, mine: true, count: Number(ch.data.boosts || 0) + 1 });
}

async function boostGet(b, who, env) {
  const id = channelId(b.channel);
  const fs = await firestore(env);
  const [ch, mine] = await fs.batchGet([`channels/${id}`, `boosts/${id}_${who.uid}`]);
  if (!ch || ch.data.removed) throw new ApiError(404, "not_found");
  return json({ count: Number(ch.data.boosts || 0), mine: !!mine });
}

/* ---------- similar channels (shown under a channel you just joined) ---------- */

async function channelsSimilar(b, who, env) {
  const id = channelId(b.id);
  const fs = await firestore(env);
  const ch = await fs.get(`channels/${id}`);
  if (!ch || ch.data.removed) return json({ channels: [] });
  const interest = String(ch.data.interest || "");
  if (!interest) return json({ channels: [] });
  const rows = await fs.query("channels", { field: "interest", op: "EQUAL", value: interest }, 40);
  const list = rows
    .filter((r) => Number(r.id) !== id && r.data.is_public && !r.data.removed && !r.data.banned && Number(r.data.subscribers || 0) >= SIMILAR_MIN_MEMBERS)
    .sort((x, y) => Number(y.data.subscribers || 0) - Number(x.data.subscribers || 0))
    .slice(0, 6)
    .map((r) => ({ id: Number(r.id), title: r.data.title || "", username: r.data.username || "", photo: r.data.photo_key || "", subscribers: Number(r.data.subscribers || 0), verified: !!r.data.verified }));
  return json({ channels: list });
}

/* ---------- emoji status (free for channel owners) ---------- */

async function meStatus(b, who, env) {
  const e = String(b.e || "");
  if (e && !ES_OK.has(e)) throw new ApiError(400, "bad_emoji");
  const fs = await firestore(env);
  const acc = await fs.get(`accounts/${who.uid}`);
  if (!acc) throw new ApiError(404, "not_found");
  if (e && !(Number(acc.data.channels_count || 0) > 0)) throw new ApiError(403, "owners_only");
  await fs.commit([fs.merge(`accounts/${who.uid}`, { es: e })]);
  return json({ ok: true, es: e });
}

/* ---------- 2F: wrong codes typed on the phone's own check count here too (a reinstall can't reset them) ---------- */

async function lockFail(b, who, env) {
  const fs = await firestore(env);
  const doc = await fs.get(`locks/${who.uid}`);
  if (!doc || !doc.data.hash) return json({ ok: true, on: false });
  const st = lockState(doc);
  if (st.blocked) return json({ ok: true, on: true, blocked: true, until: st.until, left: 0 });
  const n = Math.max(1, Math.min(LOCK_TRIES, Math.floor(Number(b.n) || 1)));
  const fails = (doc.data.until ? 0 : Number(doc.data.fails || 0)) + n;
  if (fails >= LOCK_TRIES) {
    const until = Date.now() + LOCK_BLOCK_MS;
    await fs.commit([fs.merge(`locks/${who.uid}`, { fails: 0, until: new Date(until) })]);
    return json({ ok: true, on: true, blocked: true, until, left: 0 });
  }
  await fs.commit([fs.merge(`locks/${who.uid}`, { fails, until: null })]);
  return json({ ok: true, on: true, blocked: false, until: 0, left: LOCK_TRIES - fails });
}

/* ---------- the phone's DRM (Widevine) id: a second phone signature that survives a reinstall ----------
 * The app sends only a salted SHA-256 of it (X-Dev-W). Some phone batches share one id, so an id seen
 * with 3 different phone models or more is ignored, and the block is always "this id + this model". */

function devW(request) {
  const w = request.headers.get("X-Dev-W") || "";
  return /^[0-9a-f]{64}$/.test(w) ? w : "";
}

async function wBlockPath(env, w, model) {
  if (!w || !model) return "";
  return `blocks/wm_${await hmacHex(env.PEPPER, `wm|${w}|${String(model).toLowerCase().trim()}`)}`;
}

function wUnique(doc) {
  const models = (doc && Array.isArray(doc.data.models)) ? doc.data.models : [];
  return models.length < 3;
}

/* ---------- messages to the channel (one private thread per person) ---------- */

function dmTid(id, uid) { return `${id}_${uid}`; }

function dmOut(id, d) {
  return { id, from: d.from, text: d.text || "", ents: Array.isArray(d.ents) ? d.ents : [], media: d.media || null, at: Number(d.at || 0) };
}

async function dmMedia(fs, m, uid) {
  if (!m || !m.id) return null;
  const mid = mediaIdOf(m.id);
  const doc = await fs.get(`uploads/${mid}`);
  if (!doc || doc.data.uid !== uid || doc.data.used || !["photo", "file", "voice", "video"].includes(doc.data.kind) || doc.data.ready === false || (doc.data.kind === "video" && !doc.data.ready)) throw new ApiError(400, "bad_media");
  const t = String(m.thumb || "");
  if (t.length > 4000 || !/^[A-Za-z0-9+/=]*$/.test(t)) throw new ApiError(400, "bad_media");
  const o = { id: mid, kind: doc.data.kind, name: doc.data.name || "", size: Number(doc.data.size || 0), mime: doc.data.mime || "", w: Number(doc.data.w || 0), h: Number(doc.data.h || 0), thumb: t };
  if (doc.data.dur) o.dur = Number(doc.data.dur);
  if (doc.data.wave) o.wave = String(doc.data.wave);
  return { o, doc };
}

/** Who may write: the person (to the channel), or the channel's staff (back to [uid]). */
async function dmAccess(fs, id, who, uidArgIn, write) {
  const ch = await fs.get(`channels/${id}`);
  if (!ch || ch.data.removed || ch.data.banned) throw new ApiError(404, "not_found");
  const staff = canDo(ch, who.uid, "post");
  if (staff && uidArgIn) return { ch, staff: true, uid: uidArg(uidArgIn) };
  const mode = Number(ch.data.dm || 0);
  if (write) {
    if (mode === 0) throw new ApiError(403, "dm_off");
    if (kickedFrom(ch, who.uid)) throw bannedError(ch);
    const [blk, rst, sub] = await fs.batchGet([`dmblocks/${id}_${who.uid}`, `restricts/${id}_${who.uid}`, `subscriptions/${who.uid}_${id}`]);
    if (blk) throw new ApiError(403, "dm_blocked");
    if (rst) throw new ApiError(403, "restricted");
    if (mode === 2 && !sub) throw new ApiError(403, "members_only");
    if (!ch.data.is_public && !sub) throw new ApiError(403, "private");
  }
  return { ch, staff: false, uid: who.uid };
}

async function dmSend(b, who, env) {
  const id = channelId(b.channel);
  const text = cleanText(b.text, DM_TEXT_MAX);
  if (text === null) throw new ApiError(400, "bad_text");
  const fs = await firestore(env);
  const { ch, staff, uid } = await dmAccess(fs, id, who, b.to, true);
  await limitCount(env, `dm:${who.uid}:${Math.floor(Date.now() / 60000)}`, DM_PER_MIN, 60);
  const ents = text ? cleanEnts(b.ents, text) : [];
  const md = await dmMedia(fs, b.media, who.uid);
  if (!text && !md) throw new ApiError(400, "empty");
  const tid = dmTid(id, uid);
  const at = Date.now();
  const mid = `${at.toString(36)}${randomId(6)}`;
  const msg = { from: staff ? "c" : "u", by: who.uid, text, ents, media: md ? md.o : null, at };
  const writes = [fs.create(`dm/${tid}/m/${mid}`, msg)];
  const head = { channel: id, uid, last_text: (text || (md ? `[${md.o.kind}]` : "")).slice(0, 80), last_at: at, last_from: msg.from };
  if (!staff) {
    const acc = await fs.get(`accounts/${who.uid}`);
    const a = acc ? acc.data : {};
    Object.assign(head, { name: personName(a) || "Passkal", photo: a.photo_key || "", pid: String(a.pid || "") });
  }
  writes.push(fs.merge(`dm/${tid}`, head, null, staff ? { n_user: 1 } : { n_staff: 1 }));
  if (md) writes.push(fs.merge(`uploads/${md.o.id}`, { used: true, dm: tid }, { updateTime: md.doc.updateTime }));
  await fs.commit(writes);
  // The other side hears at once: the person (an answer) or the channel's staff (a new message).
  if (staff) await pulseNotify(env, id, "dm", uid);
  else {
    const staffIds = [ch.data.owner_uid, ...Object.keys(adminsOf(ch.data))].filter(Boolean).slice(0, 10);
    await Promise.all(staffIds.map((x) => pulseNotify(env, id, "dmin", x)));
  }
  return json({ message: dmOut(mid, msg) });
}

async function dmThreads(b, who, env) {
  const id = channelId(b.channel);
  const fs = await firestore(env);
  await staffChannel(fs, id, who.uid, "post");
  const rows = await fs.query("dm", { field: "channel", op: "EQUAL", value: id }, 300);
  const list = rows.map((r) => ({
    uid: r.data.uid, name: r.data.name || "", photo: r.data.photo || "", pid: r.data.pid || "",
    last_text: r.data.last_text || "", last_at: Number(r.data.last_at || 0), last_from: r.data.last_from || "u", unread: Number(r.data.n_staff || 0),
  })).sort((x, y) => y.last_at - x.last_at).slice(0, 200);
  return json({ threads: list });
}

async function dmList(b, who, env) {
  const id = channelId(b.channel);
  const fs = await firestore(env);
  const { staff, uid } = await dmAccess(fs, id, who, b.uid, false);
  const tid = dmTid(id, uid);
  const after = Number(b.after || 0);
  const opt = { parent: `dm/${tid}`, orderBy: "at", desc: !after };
  const rows = after > 0
    ? await fs.query("m", { field: "at", op: "GREATER_THAN", value: after }, DM_PAGE, { parent: `dm/${tid}`, orderBy: "at" })
    : await fs.query("m", null, DM_PAGE, opt);
  const items = rows.map((r) => dmOut(r.id, r.data)).sort((x, y) => x.at - y.at);
  const head = await fs.get(`dm/${tid}`);
  if (head) {
    const field = staff ? "n_staff" : "n_user";
    if (Number(head.data[field] || 0) > 0) await fs.commit([fs.merge(`dm/${tid}`, { [field]: 0 })]);
  }
  return json({ items, blocked: !staff && !!(await fs.get(`dmblocks/${id}_${uid}`)) });
}

/** Unread replies for the person (the channel page shows a number on the message button). */
async function dmState(b, who, env) {
  const id = channelId(b.channel);
  const fs = await firestore(env);
  const [ch, head, blk, sub] = await fs.batchGet([`channels/${id}`, `dm/${dmTid(id, who.uid)}`, `dmblocks/${id}_${who.uid}`, `subscriptions/${who.uid}_${id}`]);
  if (!ch || ch.data.removed) throw new ApiError(404, "not_found");
  const mode = Number(ch.data.dm || 0);
  const allowed = mode === 1 ? true : mode === 2 ? !!sub : false;
  return json({ allowed: allowed && !blk, unread: head ? Number(head.data.n_user || 0) : 0 });
}

async function dmWipe(env, fs, tid, ids) {
  const docs = ids ? await fs.batchGet(ids.map((x) => `dm/${tid}/m/${x}`)) : await fs.query("m", null, 300, { parent: `dm/${tid}` });
  const media = [];
  const writes = [];
  docs.forEach((d, i) => {
    if (!d) return;
    const mid = ids ? ids[i] : d.id;
    if (d.data.media && d.data.media.id) media.push(d.data.media.id);
    writes.push(fs.del(`dm/${tid}/m/${mid}`));
  });
  for (let i = 0; i < writes.length; i += 400) await fs.commit(writes.slice(i, i + 400));
  if (media.length) await dropMedia(env, fs, media);
  return writes.length;
}

/** Delete messages for both sides: the staff any message, the person their own. */
async function dmDelete(b, who, env) {
  const id = channelId(b.channel);
  const ids = Array.isArray(b.ids) ? [...new Set(b.ids.map(String))].filter((x) => /^[a-z0-9]{6,16}[A-Za-z0-9]{6}$/.test(x)).slice(0, 100) : [];
  if (!ids.length) throw new ApiError(400, "bad_request");
  const fs = await firestore(env);
  const { staff, uid } = await dmAccess(fs, id, who, b.uid, false);
  const tid = dmTid(id, uid);
  if (!staff) {
    const docs = await fs.batchGet(ids.map((x) => `dm/${tid}/m/${x}`));
    if (docs.some((d) => d && d.data.by !== who.uid)) throw new ApiError(403, "not_owner");
  }
  const n = await dmWipe(env, fs, tid, ids);
  return json({ ok: true, deleted: n });
}

/**
 * v36: delete whole chats for both sides, from the server (messages, their pictures/videos/files, the chat itself).
 * The staff may clear several people's chats at once (uids); a person clears their own chat with the channel.
 */
async function dmClear(b, who, env) {
  const id = channelId(b.channel);
  const fs = await firestore(env);
  const ch = await fs.get(`channels/${id}`);
  if (!ch) throw new ApiError(404, "not_found");
  const staff = canDo(ch, who.uid, "post");
  let uids;
  if (Array.isArray(b.uids)) {
    if (!staff) throw new ApiError(403, "forbidden");
    uids = [...new Set(b.uids.map(String))].filter((x) => /^[A-Za-z0-9]{20}$/.test(x)).slice(0, 50);
  } else uids = [who.uid];
  if (!uids.length) throw new ApiError(400, "bad_request");
  let n = 0;
  for (const uid of uids) {
    const tid = dmTid(id, uid);
    for (let i = 0; i < 5; i++) {
      const k = await dmWipe(env, fs, tid, null);
      n += k;
      if (k < 300) break;
    }
    await fs.commit([fs.del(`dm/${tid}`)]);
    if (staff) await pulseNotify(env, id, "dm", uid);
  }
  if (!staff) await pulseNotify(env, id, "dmin");
  return json({ ok: true, chats: uids.length, deleted: n });
}

/** Staff: delete the whole thread on both sides and block the person from writing again (it stays a member). */
async function dmBlock(b, who, env) {
  const id = channelId(b.channel);
  const uid = uidArg(b.uid);
  const fs = await firestore(env);
  await staffChannel(fs, id, who.uid, "post");
  const tid = dmTid(id, uid);
  let n = 0;
  for (let i = 0; i < 5; i++) {
    const k = await dmWipe(env, fs, tid, null);
    n += k;
    if (k < 300) break;
  }
  const writes = [fs.del(`dm/${tid}`)];
  if (b.block !== false) writes.push(fs.set(`dmblocks/${id}_${uid}`, { channel: id, uid, by: who.uid, at: new Date() }));
  await fs.commit(writes);
  return json({ ok: true, deleted: n, blocked: b.block !== false });
}

/* ---------- channel stories (24 hours, never posted in the channel) ---------- */

function storyOut(id, d, staff) {
  return {
    id, channel: Number(d.channel), media: d.media, text: d.text || "", ents: Array.isArray(d.ents) ? d.ents : [], at: Number(d.at), exp: Number(d.exp),
    // v36: everyone sees how many saw it; only the staff see who (storyViewers) and the audience.
    shots: !!d.shots, sel: d.aud === "only", views: Number(d.views || 0), ...(staff ? { aud: d.aud, uids: d.uids || [] } : {}),
  };
}

/** Message and story pictures / videos / files: the two sides of a chat, and whoever may see the story. */
async function mediaV35(env, key, meta, who) {
  const fs = await firestore(env);
  let d = meta.d;
  if (!d.dm && !d.story) {
    const doc = await fs.get(`uploads/${key}`);
    if (!doc) return false;
    d = doc.data;
    meta.d = d;
  }
  if (d.dm) {
    const m = /^(\d{10,16})_([A-Za-z0-9]{20})$/.exec(String(d.dm));
    if (!m) return false;
    if (m[2] === who.uid) return true;
    const ch = await fs.get(`channels/${m[1]}`);
    return !!ch && !ch.data.removed && canDo(ch, who.uid, "post");
  }
  if (d.story) {
    const st = await fs.get(`stories/${String(d.story).replace(/[^A-Za-z0-9]/g, "")}`);
    if (!st || Number(st.data.exp || 0) < Date.now()) return false;
    let ch;
    try { ch = await readable(fs, Number(st.data.channel), who.uid); } catch (e) { return false; }
    return storySees(st.data, who.uid, canDo(ch, who.uid, "post"));
  }
  return false;
}

function storySees(d, uid, staff) {
  if (staff) return true;
  const list = Array.isArray(d.uids) ? d.uids : [];
  if (d.aud === "only") return list.includes(uid);
  if (d.aud === "except") return !list.includes(uid);
  return true;
}

async function storyAdd(b, who, env) {
  const id = channelId(b.channel);
  const fs = await firestore(env);
  const ch = await staffChannel(fs, id, who.uid, "post");
  const text = cleanText(b.text, STORY_TEXT_MAX);
  if (text === null) throw new ApiError(400, "bad_text");
  const ents = text ? cleanEnts(b.ents, text) : [];
  const md = await dmMedia(fs, b.media, who.uid);
  if (!md || !["photo", "video"].includes(md.o.kind)) throw new ApiError(400, "bad_media");
  if (md.o.kind === "video" && Number(md.o.dur || 0) > STORY_VIDEO_SEC) throw new ApiError(400, "video_too_long");
  const aud = ["all", "except", "only"].includes(b.aud) ? b.aud : "all";
  const uids = aud === "all" ? [] : (Array.isArray(b.uids) ? [...new Set(b.uids.map(String))].filter((x) => /^[A-Za-z0-9]{20}$/.test(x)).slice(0, STORY_AUD_MAX) : []);
  if (aud === "only" && !uids.length) throw new ApiError(400, "bad_request");
  const key = `stq:${id}:${day()}`;
  if (!(await limHit(env, key, STORIES_PER_DAY, 90000))) throw new ApiError(429, "story_day_limit");
  const at = Date.now();
  const sid = `s${randomId(19)}`;
  const d = { channel: id, by: who.uid, media: md.o, text, ents, aud, uids, shots: !!b.shots, at, exp: at + STORY_MS, views: 0 };
  await fs.commit([
    fs.create(`stories/${sid}`, d),
    fs.merge(`uploads/${md.o.id}`, { used: true, story: sid }, { updateTime: md.doc.updateTime }),
    fs.merge(`channels/${id}`, { story_exp: Math.max(at + STORY_MS, Number(ch.data.story_exp || 0)) }, null, { rev: 1 }),
  ]);
  await pulseNotify(env, id, "story");
  return json({ story: storyOut(sid, d, true) });
}

async function storiesList(b, who, env) {
  const id = channelId(b.channel);
  const fs = await firestore(env);
  const ch = await readable(fs, id, who.uid);
  const staff = canDo(ch, who.uid, "post");
  const now = Date.now();
  const rows = await fs.query("stories", { field: "channel", op: "EQUAL", value: id }, 30);
  const list = rows.filter((r) => Number(r.data.exp) > now && storySees(r.data, who.uid, staff))
    .sort((x, y) => Number(x.data.at) - Number(y.data.at)).map((r) => storyOut(r.id, r.data, staff));
  return json({ stories: list });
}

async function storyView(b, who, env) {
  const sid = String(b.id || "");
  if (!/^s[A-Za-z0-9]{19}$/.test(sid)) throw new ApiError(400, "bad_id");
  // v36: one view per person, kept in Firestore (no KV write), so the staff can see who watched.
  const fs = await firestore(env);
  const st = await fs.get(`stories/${sid}`);
  if (!st || Number(st.data.exp) <= Date.now()) return json({ ok: true });
  const ch = await readable(fs, Number(st.data.channel), who.uid).catch(() => null);
  if (!ch || !storySees(st.data, who.uid, canDo(ch, who.uid, "post"))) return json({ ok: true });
  await fs.commit([
    fs.create(`sviews/${sid}_${who.uid}`, { sid, uid: who.uid, at: Date.now(), exp: Number(st.data.exp) }),
    fs.merge(`stories/${sid}`, {}, { exists: true }, { views: 1 }),
  ]).catch(() => {});
  return json({ ok: true });
}

/** v36: who watched a story (the channel's staff only): picture, name and ID of each, newest first. */
async function storyViewers(b, who, env) {
  const sid = String(b.id || "");
  if (!/^s[A-Za-z0-9]{19}$/.test(sid)) throw new ApiError(400, "bad_id");
  const fs = await firestore(env);
  const st = await fs.get(`stories/${sid}`);
  if (!st) throw new ApiError(404, "not_found");
  await staffChannel(fs, Number(st.data.channel), who.uid, "post");
  const rows = (await fs.query("sviews", { field: "sid", op: "EQUAL", value: sid }, 200)).sort((x, y) => Number(y.data.at) - Number(x.data.at));
  const accs = rows.length ? await fs.batchGet(rows.map((r) => `accounts/${r.data.uid}`)) : [];
  const list = rows.map((r, i) => {
    const a = accs[i] && accs[i].data;
    return { uid: r.data.uid, at: Number(r.data.at), name: a ? personName(a) || "Passkal" : "Passkal", photo: a ? a.photo_key || "" : "", pid: a ? String(a.pid || "") : "" };
  });
  return json({ viewers: list, views: Number(st.data.views || 0) });
}

/**
 * v36: the stories row at the top of the list: the stories of many channels in one request (the ones the app
 * knows have a story now). Each channel is checked as in /v1/stories/list (may read it, audience).
 */
async function storiesFeed(b, who, env) {
  const ids = Array.isArray(b.channels) ? [...new Set(b.channels.map(Number))].filter((x) => Number.isSafeInteger(x) && x > 0).slice(0, 20) : [];
  const fs = await firestore(env);
  const now = Date.now();
  const out = await Promise.all(ids.map(async (id) => {
    try {
      const ch = await readable(fs, id, who.uid);
      if (Number(ch.data.story_exp || 0) <= now) return null;
      const staff = canDo(ch, who.uid, "post");
      const rows = await fs.query("stories", { field: "channel", op: "EQUAL", value: id }, 30);
      const list = rows.filter((r) => Number(r.data.exp) > now && storySees(r.data, who.uid, staff))
        .sort((x, y) => Number(x.data.at) - Number(y.data.at)).map((r) => storyOut(r.id, r.data, staff));
      return list.length ? { channel: id, stories: list } : null;
    } catch {
      return null;
    }
  }));
  return json({ items: out.filter(Boolean) });
}

async function storyDelete(b, who, env) {
  const sid = String(b.id || "");
  if (!/^s[A-Za-z0-9]{19}$/.test(sid)) throw new ApiError(400, "bad_id");
  const fs = await firestore(env);
  const s = await fs.get(`stories/${sid}`);
  if (!s) return json({ ok: true });
  await staffChannel(fs, Number(s.data.channel), who.uid, "post");
  await fs.commit([fs.del(`stories/${sid}`)]);
  if (s.data.media && s.data.media.id) await dropMedia(env, fs, [s.data.media.id]);
  return json({ ok: true });
}

/** Cron: stories past their 24 hours go, with their picture or video. */
async function storySweep(env, fs, limit) {
  if (fs.calls > limit - 6) return 0;
  const due = await fs.query("stories", { field: "exp", op: "LESS_THAN", value: Date.now() }, 20);
  if (!due.length) return 0;
  await fs.commit(due.map((s) => fs.del(`stories/${s.id}`)));
  const media = due.map((s) => s.data.media && s.data.media.id).filter(Boolean);
  if (media.length && fs.calls < limit - 3) await dropMedia(env, fs, media);
  // v36: who watched them goes too.
  if (fs.calls < limit - 2) {
    const old = await fs.query("sviews", { field: "exp", op: "LESS_THAN", value: Date.now() }, 200);
    if (old.length) await fs.commit(old.map((v) => fs.del(`sviews/${v.id}`)));
  }
  return due.length;
}

/* ---------- auto-delete: a channel's posts older than the chosen time go by themselves ----------
 * Checked at fire time: the channel must still exist and its owner must still be active (deleted or
 * banned owners are handled by their own clean-up). Up to 40 posts per run, in one write. */

async function autodelSweep(env, fs, limit) {
  if (fs.calls > limit - 8) return 0;
  const rows = (await fs.query("channels", { field: "ad_on", op: "EQUAL", value: true }, 50))
    .sort((x, y) => Number(x.data.ad_run || 0) - Number(y.data.ad_run || 0)).slice(0, 2);
  let n = 0;
  for (const ch of rows) {
    if (fs.calls > limit - 8) break;
    const id = Number(ch.id);
    const secs = Number(ch.data.autodel || 0);
    if (ch.data.removed || ch.data.banned || !AUTODEL_CHOICES.includes(secs) || secs === 0) {
      await fs.commit([fs.merge(`channels/${id}`, { ad_on: false })]);
      continue;
    }
    const owner = ch.data.owner_uid ? await fs.get(`accounts/${ch.data.owner_uid}`) : null;
    if (!owner || owner.data.status !== "active") {
      await fs.commit([fs.merge(`channels/${id}`, { ad_run: Date.now() })]);
      continue;
    }
    const cutoff = Math.floor(Date.now() / 1000) - secs;
    const old = await fs.query("posts", { field: "date", op: "LESS_THAN", value: cutoff }, 40, { parent: `channels/${id}` });
    const writes = [];
    const media = [];
    for (const p of old) {
      writes.push(fs.del(`channels/${id}/posts/${p.id}`), fs.del(`channels/${id}/threads/${p.id}`));
      media.push(...mediaIdsOf(p.data));
    }
    const pids = old.map((p) => Number(p.id));
    const fields = { ad_run: Date.now() };
    if (pids.length && pids.includes(lastPidOf(ch.data))) {
      const keep = await fs.query("posts", { field: "date", op: "GREATER_THAN_OR_EQUAL", value: cutoff }, 1, { parent: `channels/${id}`, orderBy: "date", desc: true });
      const prev = keep[0];
      Object.assign(fields, prev ? { last_pid: Number(prev.id), last_text: lastTextOf(prev.data.text, prev.data.ents, prev.data.media), last_at: Number(prev.data.date || 0) } : { last_pid: 0, last_text: "", last_at: 0 });
    }
    writes.push(fs.merge(`channels/${id}`, fields, null, pids.length ? { rev: 1 } : undefined));
    for (let i = 0; i < writes.length; i += 400) await fs.commit(writes.slice(i, i + 400));
    if (media.length && fs.calls < limit - 3) await dropMedia(env, fs, media);
    n += pids.length;
  }
  return n;
}

/* ---------- verification requests (website /verification) ----------
 * Same safety as the ad requests: captcha, a 6-digit code by e-mail (3 minutes, 2 extra codes), one
 * request at a time per e-mail / network / browser. Then the proof video (at least 5 minutes, uncut)
 * goes up in 16 MB pieces straight into storage; the dashboard watches it and answers by e-mail.
 * A ban here stops verification requests only (the e-mail, the network and the browser). */

const VR_KINDS = ["passkal", "youtube", "instagram", "tiktok"];
const VR_VIDEO_MAX = 2 * 1024 * 1024 * 1024;
const VR_PART = 16 * 1024 * 1024;
const VR_MIN_SEC = 300;
const VR_TYPES = ["video/mp4", "video/webm", "video/quicktime", "video/x-matroska", "video/3gpp"];

const VR_TEXT = {
  ar: {
    codeTitle: "رمز التحقق لطلب التوثيق", codeIntro: "هذا رمز التحقق الخاص بطلب توثيقك. يعمل مرة واحدة وينتهي بعد 3 دقائق:",
    gotTitle: "استلمنا طلب التوثيق", gotIntro: "شكراً لك. وصلنا طلبك وفيديو الإثبات، وسيراجعه فريق Passkal ويرد عليك على هذا البريد. قد نطلب تفاصيل إثبات أخرى.",
    only: "هذا البريد مخصص لطلب التوثيق فقط، ولا يُستخدم لاستعادة أي حساب.",
    replyTitle: "رد فريق Passkal على طلب التوثيق", okTitle: "تم توثيق قناتك", okIntro: "تمت الموافقة على طلب التوثيق. التوثيق يبيّن أن لديك جمهوراً حقيقياً، لكنه لا يعفيك من سياسة المنصة، ويمكن سحبه إذا ثبتت مخالفة.",
  },
  en: {
    codeTitle: "Your verification request code", codeIntro: "Here is the code for your verification request. It works once and ends in 3 minutes:",
    gotTitle: "We received your verification request", gotIntro: "Thank you. Your request and proof video arrived; the Passkal team will review them and answer at this e-mail. We may ask for more proof.",
    only: "This e-mail is only for your verification request and is never used to recover any account.",
    replyTitle: "The Passkal team answered your verification request", okTitle: "Your channel is verified", okIntro: "Your verification request was approved. Verification shows you have a real audience, but it doesn't exempt you from the platform's policy, and it can be removed if a violation is proven.",
  },
};

function vrMail(lang, title, intro, extraHtml) {
  return adMailHtml(lang, title, `<p style="margin:0 0 14px">${esc(intro)}</p>`, extraHtml || "", "", VR_TEXT[lang].only);
}

async function vrGate(env, k) {
  const list = [k.eh && ["e", k.eh], ["i", k.ih], k.fh && ["f", k.fh]].filter(Boolean);
  for (const [t, h] of list) if (await env.LIMITS.get(`vrb:${t}:${h}`)) throw new ApiError(403, "banned");
  for (const [t, h] of list) if (await env.LIMITS.get(`vrh:${t}:${h}`)) throw new ApiError(429, "blocked_24h");
  for (const [t, h] of list) if (await env.LIMITS.get(`vrp:${t}:${h}`)) throw new ApiError(409, "pending_request");
}

async function vrMark(env, prefix, k, value, ttl) {
  const opts = ttl ? { expirationTtl: ttl } : undefined;
  for (const [t, h] of [["e", k.eh], ["i", k.ih], ["f", k.fh]]) if (h) await env.LIMITS.put(`${prefix}:${t}:${h}`, value, opts);
}

async function vrStart(b, env, ip) {
  const email = normEmail(b.email);
  if (!email) throw new ApiError(400, "bad_email");
  if (normEmail(b.email2) !== email) throw new ApiError(400, "email_mismatch");
  if (DISPOSABLE.includes(email.split("@")[1])) throw new ApiError(400, "bad_email");
  const k = await adKeys(env, email, ip, b.fp);
  if (!k.fh) throw new ApiError(400, "bad_device");
  await adLimit(env, `rl:vr:${k.ih}`, 12, 3600);
  await adCaptchaCheck(env, k, b.cap, b.answer);
  await vrGate(env, k);
  const lang = mailLang(b.lang);
  const sid = randomId(32);
  const code = String(100000 + rnd(900000));
  const now = Date.now();
  const s = { email, eh: k.eh, ih: k.ih, fh: k.fh, ch: await hmacHex(env.PEPPER, `vrcode|${sid}|${code}`), exp: now + ADREQ_CODE_MS, at: now, tries: 0, sends: 1, ok: false, lang };
  const t = VR_TEXT[lang];
  await sendMail(env, email, t.codeTitle, `${t.codeIntro} ${code}`, vrMail(lang, t.codeTitle, t.codeIntro, `<div style="font-size:30px;font-weight:700;letter-spacing:8px;text-align:center;margin:18px 0">${code}</div>`));
  await env.LIMITS.put(`vrs:${sid}`, JSON.stringify(s), { expirationTtl: 3 * 3600 });
  return json({ sid, exp: s.exp, left: ADREQ_CODE_MS, resends: ADREQ_SENDS - 1 });
}

async function vrSession(env, sid, fp, ip) {
  if (!/^[A-Za-z0-9]{32}$/.test(String(sid || ""))) throw new ApiError(400, "expired");
  const raw = await env.LIMITS.get(`vrs:${sid}`);
  if (!raw) throw new ApiError(400, "expired");
  const s = JSON.parse(raw);
  const k = await adKeys(env, s.email, ip, fp);
  if (!k.fh || k.fh !== s.fh) throw new ApiError(403, "bad_device");
  return { s, k };
}

async function vrSave(env, sid, s) {
  await env.LIMITS.put(`vrs:${sid}`, JSON.stringify(s), { expirationTtl: 3 * 3600 });
}

async function vrResend(b, env, ip) {
  const { s, k } = await vrSession(env, b.sid, b.fp, ip);
  if (s.ok) throw new ApiError(409, "already_done");
  if (Date.now() - s.at < 60000) throw new ApiError(429, "wait", { retry: Math.ceil((60000 - (Date.now() - s.at)) / 1000) });
  if (s.sends >= ADREQ_SENDS) {
    await vrMark(env, "vrh", { eh: s.eh, ih: k.ih, fh: s.fh }, "1", 86400);
    await env.LIMITS.delete(`vrs:${b.sid}`);
    throw new ApiError(429, "blocked_24h");
  }
  const code = String(100000 + rnd(900000));
  const now = Date.now();
  Object.assign(s, { ch: await hmacHex(env.PEPPER, `vrcode|${b.sid}|${code}`), exp: now + ADREQ_CODE_MS, at: now, sends: s.sends + 1, tries: 0 });
  const t = VR_TEXT[s.lang];
  await sendMail(env, s.email, t.codeTitle, `${t.codeIntro} ${code}`, vrMail(s.lang, t.codeTitle, t.codeIntro, `<div style="font-size:30px;font-weight:700;letter-spacing:8px;text-align:center;margin:18px 0">${code}</div>`));
  await vrSave(env, b.sid, s);
  return json({ exp: s.exp, left: ADREQ_CODE_MS, resends: ADREQ_SENDS - s.sends });
}

async function vrVerify(b, env, ip) {
  const { s, k } = await vrSession(env, b.sid, b.fp, ip);
  if (s.ok) return json({ ok: true, email: s.email });
  if (Date.now() > s.exp) throw new ApiError(400, "code_expired");
  const code = String(b.code || "").trim();
  const good = /^\d{6}$/.test(code) && safeEqual(await hmacHex(env.PEPPER, `vrcode|${b.sid}|${code}`), s.ch);
  if (!good) {
    s.tries += 1;
    if (s.tries >= ADREQ_TRIES) {
      await env.LIMITS.delete(`vrs:${b.sid}`);
      await adWrong(env, k);
      throw new ApiError(400, "too_many_tries");
    }
    await vrSave(env, b.sid, s);
    throw new ApiError(400, "code_wrong", { left: ADREQ_TRIES - s.tries });
  }
  s.ok = true;
  s.ch = "";
  await vrSave(env, b.sid, s);
  return json({ ok: true, email: s.email });
}

async function vrUpStart(b, env, ip) {
  const { s } = await vrSession(env, b.sid, b.fp, ip);
  if (!s.ok) throw new ApiError(403, "not_verified");
  if (s.done) throw new ApiError(409, "already_done");
  const size = Math.floor(Number(b.size));
  const type = String(b.type || "").toLowerCase();
  const dur = Number(b.dur || 0);
  if (!Number.isSafeInteger(size) || size < 1024 * 1024 || size > VR_VIDEO_MAX) throw new ApiError(413, "too_big");
  if (!VR_TYPES.includes(type)) throw new ApiError(400, "bad_type");
  if (Number.isFinite(dur) && dur > 0 && dur < VR_MIN_SEC) throw new ApiError(400, "video_short");
  if (s.up && s.up.id) {
    try { await env.MEDIA.resumeMultipartUpload(s.up.key, s.up.id).abort(); } catch {}
  }
  const key = `verreq/${b.sid}`;
  const up = await env.MEDIA.createMultipartUpload(key, { httpMetadata: { contentType: type } });
  s.up = { id: up.uploadId, key, size, type, dur: Number.isFinite(dur) ? Math.round(dur) : 0 };
  await vrSave(env, b.sid, s);
  return json({ part: VR_PART, parts: Math.ceil(size / VR_PART) });
}

async function vrUpPart(request, env, url, ip) {
  const sid = url.searchParams.get("sid") || "";
  const fp = url.searchParams.get("fp") || "";
  const n = Number(url.searchParams.get("n"));
  const { s } = await vrSession(env, sid, fp, ip);
  if (!s.ok || !s.up || !s.up.id) throw new ApiError(403, "not_verified");
  const total = Math.ceil(s.up.size / VR_PART);
  if (!Number.isInteger(n) || n < 1 || n > total) throw new ApiError(400, "bad_part");
  const want = n < total ? VR_PART : s.up.size - VR_PART * (total - 1);
  const len = request.headers.get("Content-Length");
  if (len != null && Number(len) !== want) throw new ApiError(400, "bad_part");
  const buf = await request.arrayBuffer();
  if (buf.byteLength !== want) throw new ApiError(400, "bad_part");
  const part = await env.MEDIA.resumeMultipartUpload(s.up.key, s.up.id).uploadPart(n, buf);
  return json({ n, etag: part.etag });
}

/** Seconds from an MP4 / MOV "mvhd" box, if it can be found in the first or last part of the file. */
async function mp4Seconds(env, key, size) {
  const read = async (offset, length) => {
    const o = await env.MEDIA.get(key, { range: { offset, length } });
    if (!o) return null;
    return new Uint8Array(o.arrayBuffer ? await o.arrayBuffer() : await new Response(o.body).arrayBuffer());
  };
  const scan = (u) => {
    for (let i = 4; i + 24 < u.length; i++) {
      if (u[i] === 0x6d && u[i + 1] === 0x76 && u[i + 2] === 0x68 && u[i + 3] === 0x64) {
        const v = u[i + 4];
        const dv = new DataView(u.buffer, u.byteOffset);
        if (v === 0) { const ts = dv.getUint32(i + 16); const d = dv.getUint32(i + 20); if (ts) return d / ts; }
        else if (v === 1 && i + 36 < u.length) { const ts = dv.getUint32(i + 24); const d = Number(dv.getBigUint64(i + 28)); if (ts) return d / ts; }
      }
    }
    return null;
  };
  try {
    const head = await read(0, Math.min(size, 1024 * 1024));
    let sec = head ? scan(head) : null;
    if (sec == null && size > 1024 * 1024) {
      const tail = await read(Math.max(0, size - 4 * 1024 * 1024), Math.min(size, 4 * 1024 * 1024));
      sec = tail ? scan(tail) : null;
    }
    return sec;
  } catch { return null; }
}

async function vrUpFinish(b, env, ip) {
  const { s } = await vrSession(env, b.sid, b.fp, ip);
  if (!s.ok || !s.up || !s.up.id) throw new ApiError(403, "not_verified");
  const total = Math.ceil(s.up.size / VR_PART);
  const parts = Array.isArray(b.parts) ? b.parts.map((p) => ({ partNumber: Number(p.n), etag: String(p.etag || "") })) : [];
  if (parts.length !== total || parts.some((p, i) => p.partNumber !== i + 1 || !p.etag)) throw new ApiError(400, "bad_part");
  await env.MEDIA.resumeMultipartUpload(s.up.key, s.up.id).complete(parts);
  const head = await env.MEDIA.head(s.up.key);
  if (!head || Number(head.size) !== s.up.size) {
    await env.MEDIA.delete(s.up.key);
    throw new ApiError(400, "bad_part");
  }
  const sec = await mp4Seconds(env, s.up.key, s.up.size);
  if (sec != null && sec < VR_MIN_SEC) {
    await env.MEDIA.delete(s.up.key);
    s.up = null;
    await vrSave(env, b.sid, s);
    throw new ApiError(400, "video_short");
  }
  s.video = { key: s.up.key, size: s.up.size, type: s.up.type, sec: sec != null ? Math.round(sec) : s.up.dur || 0 };
  s.up = { done: true };
  await vrSave(env, b.sid, s);
  return json({ ok: true, sec: s.video.sec });
}

function vrLink(v) {
  const s = String(v || "").trim();
  return /^https:\/\/[^\s<>"']{4,300}$/.test(s) || /^@?[A-Za-z][A-Za-z0-9_]{3,31}$/.test(s) ? s.slice(0, 300) : "";
}

async function vrSubmit(b, env, ip) {
  const { s, k } = await vrSession(env, b.sid, b.fp, ip);
  if (!s.ok) throw new ApiError(403, "not_verified");
  if (s.done) throw new ApiError(409, "already_done");
  if (!s.video) throw new ApiError(400, "no_video");
  const name = cleanText(b.channel_name, 60);
  const link = vrLink(b.channel_link);
  if (!name || !link) throw new ApiError(400, "bad_channel");
  const kinds = Array.isArray(b.kinds) ? [...new Set(b.kinds.map(String))].filter((x) => VR_KINDS.includes(x)) : [];
  if (!kinds.length) throw new ApiError(400, "bad_kinds");
  const links = {};
  for (const kd of kinds) {
    const l = vrLink(b.links && b.links[kd]);
    if (!l) throw new ApiError(400, "bad_link", { kind: kd });
    links[kd] = l;
  }
  await vrGate(env, k);
  const fs = await firestore(env);
  const id = `vr${randomId(18)}`;
  await fs.commit([fs.create(`verreqs/${id}`, {
    email: s.email, eh: s.eh, ih: k.ih, fh: s.fh, ip, lang: s.lang, channel_name: name, channel_link: link, kinds, links,
    video: s.video, status: "new", at: new Date(), replies: [],
  })]);
  s.done = true;
  await vrSave(env, b.sid, s);
  await vrMark(env, "vrp", { eh: s.eh, ih: k.ih, fh: s.fh }, id, 30 * 86400);
  const t = VR_TEXT[s.lang];
  try { await sendMail(env, s.email, t.gotTitle, t.gotIntro, vrMail(s.lang, t.gotTitle, t.gotIntro, "")); } catch {}
  return json({ ok: true, id });
}

async function verreqPublic(request, env, path, url) {
  adOrigin(request, env);
  const ip = request.headers.get("CF-Connecting-IP") || "0.0.0.0";
  if (path === "/v1/public/verreq/part") {
    if (request.method !== "PUT" && request.method !== "POST") throw new ApiError(405, "method");
    return vrUpPart(request, env, url, ip);
  }
  if (request.method !== "POST") throw new ApiError(405, "method");
  const b = await body(request, 64 * 1024);
  switch (path) {
    case "/v1/public/verreq/captcha": return adCaptcha(b, env, ip);
    case "/v1/public/verreq/start": return vrStart(b, env, ip);
    case "/v1/public/verreq/resend": return vrResend(b, env, ip);
    case "/v1/public/verreq/verify": return vrVerify(b, env, ip);
    case "/v1/public/verreq/upload": return vrUpStart(b, env, ip);
    case "/v1/public/verreq/finish": return vrUpFinish(b, env, ip);
    case "/v1/public/verreq/submit": return vrSubmit(b, env, ip);
  }
  throw new ApiError(404, "not_found");
}

/* ---------- dashboard: verification requests ---------- */

function vrOut(d) {
  const r = d.data;
  return {
    id: d.id, email: r.email, ip: r.ip || "", lang: r.lang, channel_name: r.channel_name, channel_link: r.channel_link, kinds: r.kinds || [], links: r.links || {},
    video: r.video ? { size: Number(r.video.size || 0), sec: Number(r.video.sec || 0), type: r.video.type || "" } : null,
    status: r.status, at: new Date(r.at).getTime() || 0, replies: (r.replies || []).slice(-10),
  };
}

async function adminVerreqList(fs) {
  const rows = await fs.query("verreqs", null, 100, { orderBy: "at", desc: true });
  return json({ items: rows.map(vrOut) });
}

async function vrGet(fs, id) {
  if (!/^vr[A-Za-z0-9]{18}$/.test(String(id || ""))) throw new ApiError(400, "bad_id");
  const d = await fs.get(`verreqs/${id}`);
  if (!d) throw new ApiError(404, "not_found");
  return d;
}

async function adminVerreqVideo(env, fs, id, request) {
  const d = await vrGet(fs, id);
  const v = d.data.video;
  if (!v || !v.key) throw new ApiError(404, "not_found");
  const head = { "Content-Type": v.type || "video/mp4", "Accept-Ranges": "bytes", "Cache-Control": "private, no-store", "X-Content-Type-Options": "nosniff" };
  const r = parseRange(request.headers.get("Range"), Number(v.size));
  if (r === "bad") return new Response(null, { status: 416, headers: { ...head, "Content-Range": `bytes */${v.size}` } });
  if (r) {
    const o = await env.MEDIA.get(v.key, { range: { offset: r.start, length: r.end - r.start + 1 } });
    if (!o) throw new ApiError(404, "not_found");
    return new Response(o.body, { status: 206, headers: { ...head, "Content-Range": `bytes ${r.start}-${r.end}/${v.size}`, "Content-Length": String(r.end - r.start + 1) } });
  }
  const o = await env.MEDIA.get(v.key);
  if (!o) throw new ApiError(404, "not_found");
  return new Response(o.body, { status: 200, headers: { ...head, "Content-Length": String(v.size) } });
}

async function adminVerreqVurl(b, env) {
  const id = String(b.id || "");
  if (!/^vr[A-Za-z0-9]{18}$/.test(id)) throw new ApiError(400, "bad_id");
  const exp = Date.now() + 30 * 60000;
  const sig = (await hmacHex(env.PEPPER, `vrv|${id}|${exp}`)).slice(0, 40);
  return json({ url: `/v1/admin/verreq/vs/${id}?exp=${exp}&sig=${sig}`, exp });
}

async function vrUnpend(env, r) {
  for (const [t, h] of [["e", r.eh], ["i", r.ih], ["f", r.fh]]) if (h) await env.LIMITS.delete(`vrp:${t}:${h}`);
}

async function adminVerreqReply(b, admin, env, fs) {
  const d = await vrGet(fs, b.id);
  const text = cleanText(b.text, 3000);
  if (!text) throw new ApiError(400, "bad_text");
  const r = d.data;
  const t = VR_TEXT[mailLang(r.lang)];
  await sendMail(env, r.email, t.replyTitle, text, vrMail(mailLang(r.lang), t.replyTitle, text, ""));
  const replies = [...(r.replies || []), { at: Date.now(), text: text.slice(0, 500), by: admin.email }].slice(-20);
  await fs.commit([fs.merge(`verreqs/${d.id}`, { replies, status: r.status === "new" ? "answered" : r.status })]);
  if (b.close) await vrUnpend(env, r);
  await audit(fs, admin, "verreq_reply", d.id, r.email);
  return json({ ok: true });
}

async function adminVerreqApprove(b, admin, env, fs) {
  const d = await vrGet(fs, b.id);
  const r = d.data;
  const t = VR_TEXT[mailLang(r.lang)];
  await fs.commit([fs.merge(`verreqs/${d.id}`, { status: "approved", done_at: new Date(), ...(r.video && r.video.key ? { vclean_at: Date.now() + VR_VIDEO_KEEP_MS } : {}) })]);
  await vrUnpend(env, r);
  try { await sendMail(env, r.email, t.okTitle, t.okIntro, vrMail(mailLang(r.lang), t.okTitle, t.okIntro, "")); } catch {}
  await audit(fs, admin, "verreq_ok", d.id, r.channel_link || "");
  return json({ ok: true });
}

async function adminVerreqBan(b, admin, env, fs) {
  const d = await vrGet(fs, b.id);
  const r = d.data;
  for (const [t, h] of [["e", r.eh], ["i", r.ih], ["f", r.fh]]) if (h) await env.LIMITS.put(`vrb:${t}:${h}`, d.id);
  await vrUnpend(env, r);
  const keep = r.video && r.video.key && !b.drop_video;
  await fs.commit([fs.merge(`verreqs/${d.id}`, { status: "banned", done_at: new Date(), ...(keep ? { vclean_at: Date.now() + VR_VIDEO_KEEP_MS } : {}) })]);
  if (r.video && r.video.key && b.drop_video) await env.MEDIA.delete(r.video.key);
  await audit(fs, admin, "verreq_ban", d.id, r.email);
  return json({ ok: true });
}

/** Proof videos are kept 30 days after the decision (in case of a dispute), then deleted (privacy policy). */
const VR_VIDEO_KEEP_MS = 30 * 24 * 3600 * 1000;

async function vrVideoSweep(env, fs, limit) {
  if (fs.calls > limit - 6) return 0;
  const due = await fs.query("verreqs", { field: "vclean_at", op: "LESS_THAN", value: Date.now() }, 10);
  let n = 0;
  for (const r of due) {
    if (r.data.video && r.data.video.key) { try { await env.MEDIA.delete(r.data.video.key); } catch {} }
    n++;
  }
  if (due.length) await fs.commit(due.map((r) => fs.merge(`verreqs/${r.id}`, { vclean_at: null, video: { ...(r.data.video || {}), key: "", gone: true } })));
  return n;
}

/* ---------- rooms: a cheap "still live?" for the channel strip (every few seconds, no database read) ---------- */

const liveCache = new Map();

async function roomsLive(b, who, env) {
  const ch = channelId(b.channel);
  if (!roomsReady(env) || ch === OFFICIAL_ID) return json({ live: false, count: 0 });
  const hit = liveCache.get(ch);
  if (hit && Date.now() - hit.at < 3000) return json(hit.v);
  const cfg = await roomsCfg(env);
  if (cfg.off) return json({ live: false, count: 0 });
  const st = await roomCall(env, ch, "/status", {});
  const v = { live: !!st.live, count: Number(st.count || 0), type: st.type || "open" };
  liveCache.set(ch, { at: Date.now(), v });
  if (liveCache.size > 2000) liveCache.clear();
  return json(v);
}

/* ---------- pulse: instant updates (no polling) ---------- */

const PULSE_SHARDS = 4;

function pulseShard(uid) {
  let h = 0;
  for (const c of String(uid)) h = (h * 31 + c.charCodeAt(0)) >>> 0;
  return h % PULSE_SHARDS;
}

function pulseStub(env, n) {
  return env.ROOMS.get(env.ROOMS.idFromName(`pulse-${n}`));
}

async function pulseWs(request, env, url, device) {
  if (request.headers.get("Upgrade") !== "websocket") return json({ error: "upgrade" }, 426);
  if (!env.ROOMS) return json({ error: "pulse_off" }, 503);
  const who = await auth(request, env, device);
  return pulseStub(env, pulseShard(who.uid)).fetch(new Request(`https://pulse/pulse/ws?uid=${who.uid}`, request));
}

/** Something changed in channel [ch] (or for person [uid]): every connected phone that follows it hears at once. */
async function pulseNotify(env, ch, k, uid) {
  if (!env.ROOMS) return;
  const shards = uid ? [pulseShard(uid)] : [...Array(PULSE_SHARDS).keys()];
  await Promise.all(shards.map((n) => pulseStub(env, n).fetch("https://pulse/pulse/notify", { method: "POST", body: JSON.stringify({ ch, k, ...(uid ? { uid } : {}) }) }).catch(() => {})));
}

/* ---------------- v35: scheduled posts (checked again by the server when their time comes) ---------------- */

const SCHED_MAX = 20;
const SCHED_FAR_MS = 30 * 24 * 3600 * 1000;
let schedSeen = 0;

function schedOut(d) {
  return { id: d.id, text: d.data.text || "", ents: Array.isArray(d.data.ents) ? d.data.ents : [], at: Number(d.data.at || 0), silent: !!d.data.silent };
}

/** A post for later: text (with its formatting), the time, silent or not. Only staff who may post. */
async function schedAdd(b, who, env) {
  const id = channelId(b.channel);
  const text = cleanText(b.text, MESSAGE_MAX);
  if (!text) throw new ApiError(400, "bad_text");
  const ents = cleanEnts(b.ents, text);
  const at = Number(b.at);
  const now = Date.now();
  if (!Number.isSafeInteger(at) || at < now + 50 * 1000 || at > now + SCHED_FAR_MS) throw new ApiError(400, "bad_time");
  const fs = await firestore(env);
  await staffChannel(fs, id, who.uid, "post");
  const have = await fs.query("sched", { field: "channel", op: "EQUAL", value: id }, SCHED_MAX + 1);
  if (have.length >= SCHED_MAX) throw new ApiError(409, "sched_full");
  const sid = "s" + randomId(15);
  const doc = { channel: id, by: who.uid, text, ents, at, silent: !!b.silent, made: now };
  await fs.commit([fs.create(`sched/${sid}`, doc)]);
  // The earliest time anything is due is kept in KV, so the checks on traffic cost nothing until then.
  const next = Number(await env.LIMITS.get("sched:next")) || 0;
  if (!next || at < next) await env.LIMITS.put("sched:next", String(at));
  return json({ item: schedOut({ id: sid, data: doc }) });
}

async function schedList(b, who, env, ctx) {
  const id = channelId(b.channel);
  const fs = await firestore(env);
  await staffChannel(fs, id, who.uid, "post");
  // Anything already due goes out first.
  await schedFire(env, ctx);
  const rows = await fs.query("sched", { field: "channel", op: "EQUAL", value: id }, SCHED_MAX + 5);
  return json({ items: rows.map(schedOut).sort((x, y) => x.at - y.at) });
}

async function schedDel(b, who, env) {
  const sid = String(b.id || "");
  if (!/^s[A-Za-z0-9]{15}$/.test(sid)) throw new ApiError(400, "bad_request");
  const fs = await firestore(env);
  const d = await fs.get(`sched/${sid}`);
  if (!d) return json({ ok: true });
  await staffChannel(fs, Number(d.data.channel), who.uid, "post");
  await fs.commit([fs.del(`sched/${sid}`)]);
  return json({ ok: true });
}

/**
 * Posts whose time has come. Each is taken first (deleted with the version that was read, so two runs never send
 * it twice), then checked again as if sent now: the account must still exist and not be banned, the channel must
 * still exist and the person must still be allowed to post there (postCreate checks both), and its own silent
 * choice is kept. Anything that fails is dropped quietly.
 */
async function schedFire(env, ctx, max = 3) {
  const fs = await firestore(env);
  // A few at a time (each post is several store calls; a run stays well inside the Worker's limits).
  const due = await fs.query("sched", { field: "at", op: "LESS_THAN", value: Date.now() + 1000 }, max);
  let sent = 0;
  for (const d of due) {
    try {
      await fs.commit([fs.del(`sched/${d.id}`, { updateTime: d.updateTime })]);
    } catch {
      continue;
    }
    try {
      const by = String(d.data.by || "");
      const acc = by ? await fs.get(`accounts/${by}`) : null;
      if (!acc || await isBanned(env, by)) continue;
      await postCreate({ channel: Number(d.data.channel), text: d.data.text || "", ents: d.data.ents || [], silent: !!d.data.silent }, { uid: by }, env, ctx);
      await pulseNotify(env, Number(d.data.channel), "post");
      sent++;
    } catch (e) {
      console.error("sched", e && e.code);
    }
  }
  // When the next one is due (nothing left: no checks at all until a new one is scheduled).
  try {
    const rest = await fs.query("sched", null, 1, { orderBy: "at" });
    if (rest.length) await env.LIMITS.put("sched:next", String(Number(rest[0].data.at) || Date.now()));
    else await env.LIMITS.delete("sched:next");
  } catch (e) {
    console.error("sched next", e && e.code);
  }
  return sent;
}

/**
 * Called on traffic (at most every 30 s in one place) and by the cron, so posts go out on time. It reads only the
 * KV note of the next due time; the store is asked only when something is really due.
 */
function schedTick(env, ctx) {
  const now = Date.now();
  if (now - schedSeen < 30000) return;
  schedSeen = now;
  later(ctx, (async () => {
    const next = Number(await env.LIMITS.get("sched:next")) || 0;
    if (next && next <= Date.now()) await schedFire(env, ctx);
  })());
}
