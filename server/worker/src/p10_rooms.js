
/* ---------------- channel rooms: live voice (Cloudflare Realtime SFU + one Durable Object per channel) ---------------- */
// Zero trust: the phone never holds the SFU keys and never decides anything. The Worker checks who may
// open or join a room (owner / readers of the channel / password / kicks / limits) and hands out a
// 60-second ticket; the room's Durable Object (PasskalRoom) keeps the state, talks to the SFU for every
// track (publish = only people on a seat; pull = only tracks of people on a seat), mutes and kicks by
// closing tracks on the SFU itself, and ends the room. Nothing is recorded: no audio is ever stored.

const ROOM_SEATS = 10;
const ROOM_OPEN_MAX = 800;
const ROOM_PASS_MAX = 50;
const ROOM_PASS_TRIES = 2;
const ROOM_PASS_BLOCK_MS = 30 * 60 * 1000;
const ROOM_HOST_CHECK_MS = 5 * 60 * 1000;
const ROOM_HOST_REPLY_MS = 60 * 1000;
const ROOM_HOST_GONE_MS = 30 * 1000;
// A speaker whose line dropped keeps the mic this long (a network blip doesn't throw them off).
const ROOM_SEAT_GRACE_MS = 20 * 1000;
const ROOM_MAX_MS = 12 * 3600 * 1000;
const ROOM_AUDIO_BPS = 4000; // ~32 kbit/s per audio stream, for the monthly estimate
const ROOM_TITLE_MAX = 60;
const ROOM_PHRASES = 6;
const ROOM_EMOJI = new Set(["❤️", "😂", "👏", "🔥", "😮", "😢", "👍", "🎉", "😍", "🙏", "💯", "🤣"]);
const ROOM_CFG_KEY = "rooms_cfg";
const MIC_BAN_MINS = [30, 120, 10080];
const SFU_BASE = "https://rtc.live.cloudflare.com/v1/apps/";
let roomCfgCache = { at: 0, v: null };
let rtcUsageCache = { at: 0, month: "", v: 0 };

/** One emoji (any, with skin tones / joins / flags), nothing else: no text rides along. */
function roomEmojiOk(e) {
  if (!e || e.length > 32) return false;
  return /^(?:\p{Extended_Pictographic}|\p{Regional_Indicator}{2})(?:\u{FE0F}|\u{20E3}|[\u{1F3FB}-\u{1F3FF}]|[\u{E0020}-\u{E007F}]|\u200D(?:\p{Extended_Pictographic}))*$/u.test(e);
}

function roomsReady(env) {
  return !!(env.ROOMS && env.SFU_APP_ID && env.SFU_APP_TOKEN);
}

async function roomsCfg(env, fresh) {
  if (!fresh && Date.now() - roomCfgCache.at < 30000 && roomCfgCache.v) return roomCfgCache.v;
  let v = { off: false, cap_gb: 800 };
  try {
    const got = JSON.parse((await env.LIMITS.get(ROOM_CFG_KEY)) || "null");
    if (got) v = { off: !!got.off, cap_gb: Number(got.cap_gb) > 0 ? Number(got.cap_gb) : 800 };
  } catch {}
  roomCfgCache = { at: Date.now(), v };
  return v;
}

function rtcMonth() {
  const d = new Date();
  return `${d.getUTCFullYear()}${String(d.getUTCMonth() + 1).padStart(2, "0")}`;
}

async function rtcUsage(fs, fresh) {
  const month = rtcMonth();
  if (!fresh && rtcUsageCache.month === month && Date.now() - rtcUsageCache.at < 60000) return rtcUsageCache.v;
  const d = await fs.get(`metrics/rtc_${month}`);
  const v = Number((d && d.data.bytes) || 0);
  rtcUsageCache = { at: Date.now(), month, v };
  return v;
}

async function rtcAdd(fs, bytes) {
  const b = Math.round(bytes);
  if (b <= 0) return;
  const month = rtcMonth();
  await fs.commit([fs.merge(`metrics/rtc_${month}`, { month }, null, { bytes: b })]);
}

async function roomsAllowed(env, fs) {
  const cfg = await roomsCfg(env);
  if (!roomsReady(env) || cfg.off) throw new ApiError(503, "rooms_off");
  if ((await rtcUsage(fs)) >= cfg.cap_gb * 1e9) throw new ApiError(503, "rooms_quota");
}

function roomStub(env, ch) {
  return env.ROOMS.get(env.ROOMS.idFromName(`ch:${ch}`));
}

/** Worker → room: one call, errors come back as ApiError (with their extra fields). */
async function roomCall(env, ch, path, data) {
  const r = await roomStub(env, ch).fetch(`https://room${path}`, { method: "POST", body: JSON.stringify(data || {}) });
  const j = await r.json().catch(() => ({}));
  if (r.status >= 400) {
    const { error, ...extra } = j;
    const e = new ApiError(r.status, error || "server");
    e.extra = extra;
    throw e;
  }
  return j;
}

async function roomProfile(fs, uid) {
  const acc = await fs.get(`accounts/${uid}`);
  if (!acc || acc.data.status !== "active") throw new ApiError(403, "banned");
  const a = acc.data;
  return { name: [a.first_name, a.last_name].filter(Boolean).join(" ").slice(0, 64) || "Passkal", photo: a.photo_key || "", pid: String(a.pid || "").slice(0, 20) };
}

function roomPassHash(env, ch, pass) {
  return hmac(env.PEPPER, `room|${ch}|${pass}`).then((b) => hex(b));
}

/** Is there a room here, and how many are in it (the channel screen asks when it opens). */
async function roomsStatus(b, who, env) {
  const ch = channelId(b.channel);
  const fs = await firestore(env);
  const [chDoc, cfg] = await Promise.all([readable(fs, ch, who.uid), roomsCfg(env)]);
  if (!roomsReady(env) || cfg.off || ch === OFFICIAL_ID) return json({ enabled: false, live: false });
  const st = await roomCall(env, ch, "/status", {});
  return json({ enabled: true, host: canDo(chDoc, who.uid, "live"), ...st });
}

/** The owner opens a room: open (800 at most) or with a password (2-50 people with the owner). */
async function roomsCreate(b, who, env, ctx) {
  const ch = channelId(b.channel);
  if (ch === OFFICIAL_ID) throw new ApiError(403, "not_owner");
  const fs = await firestore(env);
  const [, , me] = await Promise.all([staffChannel(fs, ch, who.uid, "live"), roomsAllowed(env, fs), roomProfile(fs, who.uid)]);
  const type = b.type === "pass" ? "pass" : "open";
  let cap = ROOM_OPEN_MAX;
  let pass = "";
  if (type === "pass") {
    if (typeof b.pass !== "string" || !/^[1-9]{4,8}$/.test(b.pass)) throw new ApiError(400, "bad_pass");
    const others = Number(b.cap);
    if (!Number.isInteger(others) || others < 1 || others > ROOM_PASS_MAX - 1) throw new ApiError(400, "bad_cap");
    cap = others + 1;
    pass = await roomPassHash(env, ch, b.pass);
  }
  const title = cleanText(b.title || "", ROOM_TITLE_MAX) || "";
  const j = await roomCall(env, ch, "/create", { ch, owner: who.uid, title, type, pass, cap, name: me.name, photo: me.photo, pid: me.pid });
  later(ctx, fs.commit([fs.set(`rooms/${ch}`, { live: true, ch, owner: who.uid, type, title, cap, started: new Date() })]).catch(() => {}));
  // v35: every phone with the channel open sees the call start at once (live line, no waiting for a poll).
  liveCache.delete(ch);
  later(ctx, pulseNotify(env, ch, "room"));
  return json({ ticket: j.ticket, type, title, cap });
}

/** Anyone who may read the channel: a ticket for the room (password rooms check it here, 2 tries). */
async function roomsJoin(b, who, env) {
  const ch = channelId(b.channel);
  const fs = await firestore(env);
  const [chDoc, cfg, me] = await Promise.all([readable(fs, ch, who.uid), roomsCfg(env), roomProfile(fs, who.uid)]);
  if (!roomsReady(env) || cfg.off) throw new ApiError(503, "rooms_off");
  const role = canDo(chDoc, who.uid, "live") ? "owner" : "user";
  const pass = typeof b.pass === "string" && /^[1-9]{4,8}$/.test(b.pass) ? await roomPassHash(env, ch, b.pass) : (b.pass ? "x" : "");
  const j = await roomCall(env, ch, "/join", { uid: who.uid, ...me, role, pass });
  return json({ ticket: j.ticket, type: j.type, title: j.title });
}

/** The owner ends the room (also works when their live connection is down). */
async function roomsEnd(b, who, env) {
  const ch = channelId(b.channel);
  const fs = await firestore(env);
  await staffChannel(fs, ch, who.uid, "live");
  if (!roomsReady(env)) return json({ ok: true });
  await roomCall(env, ch, "/end", { reason: "host" });
  return json({ ok: true });
}

/** The live connection (WebSocket) goes straight to the room; the room checks the ticket. */
async function roomsWs(request, env, url) {
  if (request.headers.get("Upgrade") !== "websocket") return json({ error: "upgrade" }, 426);
  if (!roomsReady(env)) return json({ error: "rooms_off" }, 503);
  const ch = channelId(url.searchParams.get("ch"));
  return roomStub(env, ch).fetch(request);
}

/* ---------- dashboard ---------- */

async function adminRooms(env, fs) {
  const cfg = await roomsCfg(env, true);
  const live = await fs.query("rooms", { field: "live", op: "EQUAL", value: true }, 100);
  const rooms = [];
  for (const d of live) {
    let st = { live: false };
    try { st = await roomCall(env, d.data.ch, "/status", {}); } catch {}
    if (!st.live) {
      try { await fs.commit([fs.del(`rooms/${d.id}`)]); } catch {}
      continue;
    }
    const ch = await fs.get(`channels/${d.data.ch}`);
    rooms.push({ ch: d.data.ch, title: (ch && ch.data.title) || "", owner: d.data.owner, type: st.type, count: st.count, cap: st.cap, started: st.started, speakers: st.speakers || 0 });
  }
  const used = await rtcUsage(fs, true);
  return json({ ready: roomsReady(env), off: cfg.off, cap_gb: cfg.cap_gb, used_bytes: used, month: rtcMonth(), rooms });
}

async function adminRoomsCfg(b, admin, env, fs) {
  const cur = await roomsCfg(env, true);
  const off = b.off === undefined ? cur.off : !!b.off;
  let cap = b.cap_gb === undefined ? cur.cap_gb : Number(b.cap_gb);
  if (!Number.isFinite(cap) || cap < 1 || cap > 100000) throw new ApiError(400, "bad_cap");
  await env.LIMITS.put(ROOM_CFG_KEY, JSON.stringify({ off, cap_gb: cap }));
  roomCfgCache = { at: 0, v: null };
  await audit(fs, admin, "rooms_cfg", "", `${off ? "off" : "on"} ${cap}GB`);
  // Turned off: every live room ends now (the apps hide the room button).
  if (off && roomsReady(env)) {
    const live = await fs.query("rooms", { field: "live", op: "EQUAL", value: true }, 100);
    for (const d of live) {
      try { await roomCall(env, d.data.ch, "/end", { reason: "off" }); } catch {}
    }
  }
  return adminRooms(env, fs);
}

async function adminRoomsEnd(b, admin, env, fs) {
  const ch = channelId(b.channel);
  await roomCall(env, ch, "/end", { reason: "admin" });
  await audit(fs, admin, "room_end", "", String(ch));
  return adminRooms(env, fs);
}

function ytOut(y) {
  if (!y) return { on: false };
  const pos = y.playing ? y.at + (Date.now() - y.ts) / 1000 : y.at;
  return { on: true, v: y.v, at: Math.round(pos * 10) / 10, playing: !!y.playing, title: y.title || "", now: Date.now() };
}

function roomDur(sec) {
  const h = Math.floor(sec / 3600), m = Math.floor((sec % 3600) / 60), s = sec % 60;
  const p = (n) => String(n).padStart(2, "0");
  return h > 0 ? `${h}:${p(m)}:${p(s)}` : `${p(m)}:${p(s)}`;
}

/* ---------- the room itself ---------- */

function roomAtt(ws) {
  try {
    return ws.deserializeAttachment() || null;
  } catch {
    return null;
  }
}

export class PasskalRoom {
  constructor(state, env) {
    this.state = state;
    this.env = env;
    this.room = undefined;
    this.pending = [];
    this.flushTimer = null;
    // Voice sessions started early (while the phone is still connecting), by person.
    this.early = new Map();
    try {
      // Keep-alive pings are answered without waking the room (free).
      state.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
    } catch {}
  }

  async load() {
    if (this.room === undefined) this.room = (await this.state.storage.get("room")) || null;
    return this.room;
  }

  async save() {
    if (this.room) await this.state.storage.put("room", this.room);
  }

  /** Mic suspensions of this channel's calls: { uid: until (ms) }, the finished ones dropped. */
  async micBans() {
    const all = (await this.state.storage.get("micbans")) || {};
    const now = Date.now();
    let changed = false;
    for (const k of Object.keys(all)) if (!(all[k] > now)) { delete all[k]; changed = true; }
    if (changed) await this.state.storage.put("micbans", all);
    if (this.room) this.room.nomic = Object.keys(all);
    return all;
  }

  peers() {
    const out = [];
    for (const ws of this.state.getWebSockets()) {
      const a = roomAtt(ws);
      if (a && !a.gone) out.push({ ws, a });
    }
    return out;
  }

  send(ws, m) {
    try {
      ws.send(JSON.stringify(m));
    } catch {}
  }

  broadcast(m) {
    const s = JSON.stringify(m);
    for (const p of this.peers()) {
      try {
        p.ws.send(s);
      } catch {}
    }
  }

  toUid(uid, m) {
    for (const p of this.peers()) if (p.a.uid === uid) this.send(p.ws, m);
  }

  seatOf(uid) {
    return this.room.seats.find((s) => s.uid === uid) || null;
  }

  profiles() {
    const map = {};
    for (const p of this.peers()) map[p.a.uid] = { name: p.a.name, photo: p.a.photo, pid: p.a.pid || "" };
    return map;
  }

  seatsOut() {
    const prof = this.profiles();
    return this.room.seats.map((s, i) => ({
      n: i, uid: s.uid, lock: s.lock, fm: s.fm, mic: s.mic, live: !!s.track, away: !!s.away,
      name: s.uid ? (prof[s.uid] || s.p || {}).name || "" : "", photo: s.uid ? (prof[s.uid] || s.p || {}).photo || "" : "",
      pid: s.uid ? (prof[s.uid] || s.p || {}).pid || "" : "",
    }));
  }

  stateMsg() {
    const r = this.room;
    return { t: "state", seats: this.seatsOut(), hands: r.hands, count: this.peers().length, nomic: r.nomic || [] };
  }

  snapshot(uid) {
    const r = this.room;
    const onSeat = new Set(r.seats.map((s) => s.uid).filter(Boolean));
    const people = [];
    for (const p of this.peers()) {
      if (onSeat.has(p.a.uid) || people.some((x) => x.uid === p.a.uid)) continue;
      if (people.length >= 100) break;
      people.push({ uid: p.a.uid, name: p.a.name, photo: p.a.photo, pid: p.a.pid || "" });
    }
    return {
      t: "snap", me: uid, owner: r.owner, title: r.title, type: r.type, cap: r.cap, started: r.started,
      seats: this.seatsOut(), hands: r.hands, count: this.peers().length, people, yt: ytOut(r.yt), nomic: r.nomic || [],
    };
  }

  /** Joins and leaves are sent together (at most every 0.7 s), so 800 people don't flood the phones. */
  queue(evt) {
    this.pending.push(evt);
    if (this.flushTimer) return;
    this.flushTimer = setTimeout(() => {
      this.flushTimer = null;
      const add = [], del = [];
      for (const e of this.pending) {
        if (e.t === "join") add.push(e.p);
        else del.push(e.uid);
      }
      this.pending = [];
      if (this.room) this.broadcast({ t: "people", add: add.slice(0, 60), del: del.slice(0, 200), count: this.peers().length });
    }, 700);
  }

  async sfu(path, method, body) {
    const r = await fetch(`${SFU_BASE}${this.env.SFU_APP_ID}${path}`, {
      method,
      headers: { Authorization: `Bearer ${this.env.SFU_APP_TOKEN}`, "Content-Type": "application/json" },
      body: body ? JSON.stringify(body) : undefined,
    });
    const j = await r.json().catch(() => ({}));
    if (r.status >= 400 || j.errorCode) throw new ApiError(502, "sfu", { why: String(j.errorCode || r.status) });
    return j;
  }

  async ensureSession(ws, a) {
    if (a.sid) return a.sid;
    const early = this.early.get(a.uid);
    this.early.delete(a.uid);
    let sid = early ? await early.catch(() => "") : "";
    if (!sid) sid = (await this.sfu("/sessions/new", "POST", null)).sessionId;
    a.sid = sid;
    ws.serializeAttachment(a);
    return a.sid;
  }

  /** Starts this person's voice session now, so their first listen / speak skips one step. */
  warmSession(uid) {
    if (this.early.has(uid) || this.early.size > 200) return;
    const p = this.sfu("/sessions/new", "POST", null).then((j) => String(j.sessionId || "")).catch(() => "");
    p.catch(() => {});
    this.early.set(uid, p);
  }

  /** The SFU stops forwarding this seat's voice (mute / down / kick): enforced here, not by the phone. */
  async closeSeatTrack(seat) {
    if (seat.sid && seat.mid) {
      try {
        await this.sfu(`/sessions/${seat.sid}/tracks/close`, "PUT", { tracks: [{ mid: seat.mid }], force: true });
      } catch {}
    }
    seat.sid = "";
    seat.mid = "";
    seat.track = "";
    seat.mic = false;
  }

  async clearSeat(seat) {
    await this.closeSeatTrack(seat);
    seat.uid = null;
    seat.fm = false;
    seat.p = null;
    seat.away = 0;
  }

  async fetch(request) {
    const url = new URL(request.url);
    try {
      // v35: the same object also serves as a "pulse" hub (instant updates) under its own names (pulse-0 … pulse-3).
      if (url.pathname.startsWith("/pulse/")) return await this.pulse(request, url);
      // v36: counters (rate limits, upload slots) under the names lim-0 … lim-7.
      if (url.pathname.startsWith("/lim/")) return json(await limServe(this, url.pathname.slice(5), await request.json().catch(() => ({}))));
      if (request.headers.get("Upgrade") === "websocket") return await this.accept(url);
      const b = await request.json().catch(() => ({}));
      if (url.pathname === "/status") return json(await this.status());
      if (url.pathname === "/create") return json(await this.create(b));
      if (url.pathname === "/join") return json(await this.join(b));
      if (url.pathname === "/end") {
        await this.end(String(b.reason || "admin"));
        return json({ ok: true });
      }
      return json({ error: "not_found" }, 404);
    } catch (e) {
      if (e instanceof ApiError) return json({ error: e.code, ...(e.extra || {}) }, e.status);
      console.error("room", e && e.message);
      return json({ error: "server" }, 500);
    }
  }

  async status() {
    await this.load();
    const r = this.room;
    if (!r) return { live: false };
    return { live: true, type: r.type, title: r.title, cap: r.cap, started: r.started, count: this.peers().length, speakers: r.seats.filter((s) => s.track).length };
  }

  async create(b) {
    await this.load();
    if (this.room) throw new ApiError(409, "room_live");
    const micBanned = Object.keys(await this.micBans());
    const now = Date.now();
    const seats = [];
    for (let i = 0; i < ROOM_SEATS; i++) seats.push({ uid: i === 0 ? b.owner : null, lock: false, fm: false, mic: false, sid: "", mid: "", track: "", p: null });
    this.room = {
      ch: b.ch, owner: b.owner, title: b.title || "", type: b.type === "pass" ? "pass" : "open", pass: b.pass || "", cap: Number(b.cap) || ROOM_OPEN_MAX,
      started: now, peak: 0, seats, hands: [], nomic: micBanned, checkAt: now + ROOM_HOST_CHECK_MS, checkSent: 0, hostGone: now, usage: 0, usageAt: now, flushed: now,
    };
    await this.save();
    await this.arm();
    return this.join({ uid: b.owner, name: b.name, photo: b.photo, pid: b.pid, role: "owner" });
  }

  async join(b) {
    await this.load();
    const r = this.room;
    if (!r) throw new ApiError(404, "no_room");
    const uid = String(b.uid || "");
    const now = Date.now();
    const owner = b.role === "owner" && uid === r.owner;
    if (!owner) {
      const k = await this.state.storage.get(`kick:${uid}`);
      if (k && k > now) throw new ApiError(403, "room_kicked", { until: k });
      if (r.type === "pass") {
        const p = (await this.state.storage.get(`pw:${uid}`)) || { fails: 0, until: 0 };
        if (p.until > now) throw new ApiError(423, "pass_blocked", { until: p.until });
        if (!b.pass || !safeEqual(String(b.pass), r.pass)) {
          const fails = (p.until ? 0 : Number(p.fails || 0)) + 1;
          if (fails >= ROOM_PASS_TRIES) {
            const until = now + ROOM_PASS_BLOCK_MS;
            await this.state.storage.put(`pw:${uid}`, { fails: 0, until });
            throw new ApiError(423, "pass_blocked", { until });
          }
          await this.state.storage.put(`pw:${uid}`, { fails, until: 0 });
          throw new ApiError(400, "wrong_pass", { left: ROOM_PASS_TRIES - fails });
        }
        if (p.fails || p.until) await this.state.storage.delete(`pw:${uid}`);
      }
      const others = this.peers().filter((p) => p.a.uid !== uid).length;
      if (others >= r.cap) throw new ApiError(403, "room_full");
    }
    const ticket = await jwtSign(`${this.env.JWT_SECRET}|room`, {
      ch: r.ch, st: r.started, uid, name: String(b.name || "").slice(0, 64), photo: String(b.photo || "").slice(0, 64), pid: String(b.pid || "").slice(0, 20),
      role: owner ? "owner" : "user", exp: Math.floor(now / 1000) + 60,
    });
    return { ticket, type: r.type, title: r.title };
  }

  async accept(url) {
    await this.load();
    const r = this.room;
    if (!r) return json({ error: "no_room" }, 404);
    const p = await jwtVerify(`${this.env.JWT_SECRET}|room`, url.searchParams.get("t") || "");
    if (!p || p.exp < Math.floor(Date.now() / 1000) || p.ch !== r.ch || p.st !== r.started) return json({ error: "bad_ticket" }, 401);
    if (p.role !== "owner") {
      const k = await this.state.storage.get(`kick:${p.uid}`);
      if (k && k > Date.now()) return json({ error: "room_kicked" }, 403);
    }
    // One connection per person: an older one (another phone, a reconnect) is replaced.
    for (const old of this.peers()) {
      if (old.a.uid !== p.uid) continue;
      old.a.gone = true;
      try {
        old.ws.serializeAttachment(old.a);
        old.ws.close(4002, "replaced");
      } catch {}
    }
    const pair = new WebSocketPair();
    const client = pair[0], server = pair[1];
    this.state.acceptWebSocket(server, [p.uid]);
    const a = { uid: p.uid, name: p.name, photo: p.photo, pid: String(p.pid || "").slice(0, 20), role: p.role, sid: "", at: Date.now(), lr: 0, ls: 0 };
    server.serializeAttachment(a);
    if (p.role === "owner") {
      r.hostGone = 0;
      r.checkSent = 0;
      r.checkAt = Date.now() + ROOM_HOST_CHECK_MS;
    }
    const seat = this.seatOf(p.uid);
    if (seat) {
      seat.p = { name: p.name, photo: p.photo, pid: a.pid };
      seat.away = 0;
    }
    // Anyone who will speak or has someone to hear gets their voice session started right away.
    this.early.delete(p.uid);
    if (seat || r.seats.some((s) => s.track)) this.warmSession(p.uid);
    r.peak = Math.max(r.peak || 0, this.peers().length);
    await this.save();
    await this.arm();
    this.send(server, this.snapshot(p.uid));
    if (!seat) this.queue({ t: "join", p: { uid: p.uid, name: p.name, photo: p.photo, pid: a.pid } });
    else this.broadcast(this.stateMsg());
    try {
      return new Response(null, { status: 101, webSocket: client });
    } catch {
      return { status: 101, webSocket: client }; // tests (Node can't build a 101 Response)
    }
  }

  /* ---------- v35 pulse hub: phones stay connected; a new post / message / story pings them at once ---------- */

  async pulse(request, url) {
    if (url.pathname === "/pulse/ws") {
      if (request.headers.get("Upgrade") !== "websocket") return json({ error: "upgrade" }, 426);
      const uid = url.searchParams.get("uid") || "";
      if (!/^[A-Za-z0-9]{20}$/.test(uid)) return json({ error: "bad_request" }, 400);
      // At most 3 open connections per person (older ones close).
      const mine = this.state.getWebSockets("u:" + uid);
      for (let i = 0; i < mine.length - 2; i++) { try { mine[i].close(4002, "replaced"); } catch {} }
      const pair = new WebSocketPair();
      this.state.acceptWebSocket(pair[1], ["p", "u:" + uid]);
      pair[1].serializeAttachment({ pulse: 1, uid, subs: [] });
      return new Response(null, { status: 101, webSocket: pair[0] });
    }
    if (url.pathname === "/pulse/notify") {
      const b = await request.json().catch(() => ({}));
      const ch = Number(b.ch || 0);
      const msg = JSON.stringify({ t: "n", ch, k: String(b.k || "post").slice(0, 12) });
      const list = b.uid ? this.state.getWebSockets("u:" + String(b.uid)) : this.state.getWebSockets("p");
      let n = 0;
      for (const ws of list) {
        let a = null;
        try { a = ws.deserializeAttachment(); } catch {}
        if (!a || !a.pulse) continue;
        if (!b.uid && !(a.subs || []).includes(ch)) continue;
        try { ws.send(msg); n++; } catch {}
      }
      return json({ ok: true, n });
    }
    return json({ error: "not_found" }, 404);
  }

  pulseMsg(ws, a, msg) {
    let m;
    try { m = JSON.parse(msg); } catch { return; }
    if (m && m.t === "sub" && Array.isArray(m.ch)) {
      a.subs = [...new Set(m.ch.map(Number).filter((x) => Number.isSafeInteger(x) && x > 0))].slice(0, 500);
      try { ws.serializeAttachment(a); } catch {}
      try { ws.send(JSON.stringify({ t: "ok", n: a.subs.length })); } catch {}
    }
  }

  async webSocketMessage(ws, msg) {
    if (typeof msg !== "string" || msg.length > 30000) return;
    if (msg === "ping") return this.send(ws, "pong");
    let pa = null;
    try { pa = ws.deserializeAttachment(); } catch {}
    if (pa && pa.pulse) return this.pulseMsg(ws, pa, msg);
    let m;
    try {
      m = JSON.parse(msg);
    } catch {
      return;
    }
    await this.load();
    if (!this.room) {
      try { ws.close(4000, "ended"); } catch {}
      return;
    }
    const a = roomAtt(ws);
    if (!a || a.gone || !m || typeof m.t !== "string") return;
    try {
      await this.handle(ws, a, m);
    } catch (e) {
      this.send(ws, { t: "err", op: m.t, e: e instanceof ApiError ? e.code : "server", ...(e.extra || {}) });
    }
  }

  async handle(ws, a, m) {
    const r = this.room;
    const now = Date.now();
    const host = a.role === "owner" && a.uid === r.owner;
    const sdpOk = (s) => typeof s === "string" && s.length > 10 && s.length < 30000;
    switch (m.t) {
      case "sync":
        return this.send(ws, this.snapshot(a.uid));

      // ---- voice (SFU) ----
      case "pub": {
        const seat = this.seatOf(a.uid);
        if (!seat) throw new ApiError(403, "not_speaker");
        if (seat.fm) throw new ApiError(403, "muted_by_host");
        if (!sdpOk(m.sdp) || typeof m.mid !== "string" || m.mid.length > 32) throw new ApiError(400, "bad_sdp");
        // One publish every 1.5 s at most (each one costs a call to the SFU).
        if (now - (a.lp || 0) < 1500) throw new ApiError(429, "slow_down");
        a.lp = now;
        ws.serializeAttachment(a);
        if (seat.track) await this.closeSeatTrack(seat);
        const sid = await this.ensureSession(ws, a);
        const name = `mic${now.toString(36)}`;
        const j = await this.sfu(`/sessions/${sid}/tracks/new`, "POST", {
          sessionDescription: { type: "offer", sdp: m.sdp },
          tracks: [{ location: "local", mid: m.mid, trackName: name }],
        });
        const t = (j.tracks || [])[0] || {};
        if (t.errorCode || !j.sessionDescription) throw new ApiError(502, "sfu", { why: String(t.errorCode || "no_answer") });
        // Still on the seat (the host may have acted meanwhile)?
        if (this.seatOf(a.uid) !== seat || seat.fm) throw new ApiError(403, "not_speaker");
        seat.sid = sid;
        seat.mid = m.mid;
        seat.track = name;
        seat.mic = true;
        await this.save();
        this.send(ws, { t: "pub_ok", sdp: j.sessionDescription.sdp });
        this.broadcast(this.stateMsg());
        this.broadcast({ t: "track", uid: a.uid });
        return;
      }
      case "pull": {
        // At most 30 pulls a minute per person (each one costs a call to the SFU).
        if (now - (a.pw || 0) > 60000) { a.pw = now; a.pn = 0; }
        a.pn = (a.pn || 0) + 1;
        ws.serializeAttachment(a);
        if (a.pn > 30) throw new ApiError(429, "slow_down");
        const want = Array.isArray(m.uids) ? m.uids.slice(0, ROOM_SEATS).map(String) : [];
        const seats = r.seats.filter((s) => s.uid && s.track && s.uid !== a.uid && want.includes(s.uid));
        if (!seats.length) return this.send(ws, { t: "pull_none" });
        const sid = await this.ensureSession(ws, a);
        const j = await this.sfu(`/sessions/${sid}/tracks/new`, "POST", {
          tracks: seats.map((s) => ({ location: "remote", sessionId: s.sid, trackName: s.track })),
        });
        const tracks = [];
        (j.tracks || []).forEach((t, i) => {
          const s = seats.find((x) => x.track === t.trackName && x.sid === t.sessionId) || seats[i];
          if (s && t.mid && !t.errorCode) tracks.push({ mid: t.mid, uid: s.uid });
        });
        if (j.requiresImmediateRenegotiation && j.sessionDescription) return this.send(ws, { t: "pull_offer", sdp: j.sessionDescription.sdp, tracks });
        return this.send(ws, { t: "pull_ok", tracks });
      }
      case "answer": {
        if (!sdpOk(m.sdp) || !a.sid) throw new ApiError(400, "bad_sdp");
        await this.sfu(`/sessions/${a.sid}/renegotiate`, "PUT", { sessionDescription: { type: "answer", sdp: m.sdp } });
        return this.send(ws, { t: "answer_ok" });
      }
      case "unpub": {
        const seat = this.seatOf(a.uid);
        if (seat && seat.track) {
          await this.closeSeatTrack(seat);
          await this.save();
          this.broadcast(this.stateMsg());
        }
        return;
      }
      case "mic": {
        const seat = this.seatOf(a.uid);
        if (!seat) return;
        if (seat.fm && m.on) throw new ApiError(403, "muted_by_host");
        seat.mic = !!m.on && !!seat.track;
        await this.save();
        return this.broadcast(this.stateMsg());
      }

      // ---- asking to speak ----
      case "yt": {
        if (a.uid !== r.owner) return;
        if (now - (a.ly || 0) < 400) return;
        a.ly = now;
        ws.serializeAttachment(a);
        const at = Math.max(0, Math.min(36000, Number(m.at) || 0));
        if (m.act === "stop") {
          if (!r.yt) return;
          r.yt = null;
        } else if (m.act === "play" || m.act === "load") {
          const v = String(m.v || "");
          if (!/^[A-Za-z0-9_-]{11}$/.test(v)) return;
          const title = String(m.title || "").replace(/[\u0000-\u001f\u200e\u200f\u202a-\u202e\u2066-\u2069]/g, "").trim().slice(0, 80);
          r.yt = { v, at, ts: now, playing: m.act === "play", title };
        } else if (m.act === "pause" || m.act === "seek" || m.act === "resume") {
          if (!r.yt) return;
          r.yt.at = at;
          r.yt.ts = now;
          if (m.act === "pause") r.yt.playing = false;
          if (m.act === "resume") r.yt.playing = true;
        } else return;
        await this.save();
        return this.broadcast({ t: "yt", ...ytOut(r.yt) });
      }
      case "hand": {
        if (this.seatOf(a.uid)) return;
        const mb = await this.micBans();
        if (mb[a.uid]) return this.send(ws, { t: "note", k: "mic_suspended", until: mb[a.uid] });
        if (now - (a.lh || 0) < 1000) return;
        a.lh = now;
        ws.serializeAttachment(a);
        r.hands = r.hands.filter((h) => h.uid !== a.uid);
        if (m.up && r.hands.length < 200) r.hands.push({ uid: a.uid, name: a.name, photo: a.photo, pid: a.pid || "" });
        await this.save();
        return this.broadcast(this.stateMsg());
      }

      // ---- everyone: reactions and ready phrases ----
      case "react": {
        const to = String(m.to || "").slice(0, 40);
        const e = String(m.e || "");
        if (!(ROOM_EMOJI.has(e) || roomEmojiOk(e) || (/^x\d{3}$/.test(e) && Number(e.slice(1)) >= 1 && Number(e.slice(1)) <= PK_COUNT))) return;
        if (now - (a.lr || 0) < 700) return;
        a.lr = now;
        ws.serializeAttachment(a);
        return this.broadcast({ t: "react", from: a.uid, to, e });
      }
      case "say": {
        const i = Number(m.i);
        if (!Number.isInteger(i) || i < 0 || i >= ROOM_PHRASES) return;
        if (now - (a.ls || 0) < 3000) return;
        a.ls = now;
        ws.serializeAttachment(a);
        return this.broadcast({ t: "say", uid: a.uid, name: a.name, i });
      }
      case "leave": {
        await this.left(ws, a, true);
        try { ws.close(1000, "bye"); } catch {}
        return;
      }
      case "down": {
        // Yourself, or the host moves someone back to the listeners.
        const uid = String(m.uid || a.uid);
        if (uid !== a.uid && !host) throw new ApiError(403, "not_host");
        if (uid === r.owner) return;
        const seat = this.seatOf(uid);
        if (!seat) return;
        await this.clearSeat(seat);
        await this.save();
        this.toUid(uid, { t: "you_down" });
        return this.broadcast(this.stateMsg());
      }
    }

    // ---- the host only ----
    if (!host) throw new ApiError(403, "not_host");
    switch (m.t) {
      case "alive":
        r.checkSent = 0;
        r.checkAt = now + ROOM_HOST_CHECK_MS;
        await this.save();
        return this.arm();
      case "end":
        return this.end("host");
      case "approve": {
        const uid = String(m.uid || "");
        if (this.seatOf(uid)) return;
        if ((await this.micBans())[uid]) throw new ApiError(403, "mic_suspended");
        const peer = this.peers().find((p) => p.a.uid === uid);
        if (!peer) throw new ApiError(404, "not_here");
        const seat = r.seats.find((s) => !s.uid && !s.lock);
        if (!seat) throw new ApiError(409, "seats_full");
        seat.uid = uid;
        seat.fm = false;
        seat.mic = false;
        seat.p = { name: peer.a.name, photo: peer.a.photo, pid: peer.a.pid || "" };
        r.hands = r.hands.filter((h) => h.uid !== uid);
        await this.save();
        this.toUid(uid, { t: "you_speak" });
        return this.broadcast(this.stateMsg());
      }
      case "fmute": {
        const uid = String(m.uid || "");
        const seat = this.seatOf(uid);
        if (!seat || uid === r.owner) return;
        seat.fm = !!m.on;
        if (seat.fm) await this.closeSeatTrack(seat);
        await this.save();
        this.toUid(uid, { t: seat.fm ? "you_muted" : "you_unmuted" });
        return this.broadcast(this.stateMsg());
      }
      case "kick": {
        const uid = String(m.uid || "");
        const h = Number(m.h);
        if (!uid || uid === r.owner || (h !== 1 && h !== 24)) throw new ApiError(400, "bad_kick");
        const until = now + h * 3600 * 1000;
        await this.state.storage.put(`kick:${uid}`, until);
        const seat = this.seatOf(uid);
        if (seat) await this.clearSeat(seat);
        r.hands = r.hands.filter((x) => x.uid !== uid);
        await this.save();
        for (const p of this.peers()) {
          if (p.a.uid !== uid) continue;
          this.send(p.ws, { t: "kicked", until, h });
          p.a.gone = true;
          try {
            p.ws.serializeAttachment(p.a);
            p.ws.close(4003, "kicked");
          } catch {}
        }
        this.queue({ t: "left", uid });
        return this.broadcast(this.stateMsg());
      }
      case "nomic": {
        // The host suspends someone from the mics for 30 minutes, 2 hours or a week (kept for this channel's
        // calls, not only this one). They can still come in and listen, but can't ask to speak.
        const uid = String(m.uid || "");
        if (!uid || uid === r.owner) throw new ApiError(400, "bad_uid");
        const bans = await this.micBans();
        if (m.on) {
          const mins = m.mins === undefined ? 30 : Number(m.mins);
          if (!MIC_BAN_MINS.includes(mins)) throw new ApiError(400, "bad_time");
          if (!bans[uid] && Object.keys(bans).length >= 500) throw new ApiError(409, "too_many");
          bans[uid] = Date.now() + mins * 60000;
          const seat = this.seatOf(uid);
          if (seat) {
            await this.clearSeat(seat);
            this.toUid(uid, { t: "you_down" });
          }
          r.hands = r.hands.filter((x) => x.uid !== uid);
          this.toUid(uid, { t: "note", k: "mic_suspended", until: bans[uid] });
        } else delete bans[uid];
        await this.state.storage.put("micbans", bans);
        r.nomic = Object.keys(bans);
        await this.save();
        return this.broadcast(this.stateMsg());
      }
      case "move": {
        // The host sits on another free, open mic; their voice (and everything else) moves with them.
        const n = Number(m.n);
        if (!Number.isInteger(n) || n < 0 || n >= ROOM_SEATS) throw new ApiError(400, "bad_seat");
        const to = r.seats[n];
        const from = this.seatOf(a.uid);
        if (!from || from === to) return;
        if (to.uid || to.lock) throw new ApiError(409, "seat_taken");
        for (const k of ["uid", "fm", "mic", "sid", "mid", "track", "p", "away"]) to[k] = from[k];
        from.uid = null;
        from.fm = false;
        from.mic = false;
        from.sid = "";
        from.mid = "";
        from.track = "";
        from.p = null;
        from.away = 0;
        await this.save();
        return this.broadcast(this.stateMsg());
      }
      case "lock": {
        const n = Number(m.n);
        if (!Number.isInteger(n) || n < 0 || n >= ROOM_SEATS) throw new ApiError(400, "bad_seat");
        const seat = r.seats[n];
        if (seat.uid === r.owner) throw new ApiError(400, "bad_seat");
        const on = !!m.on;
        if (on && seat.uid) {
          const uid = seat.uid;
          await this.clearSeat(seat);
          this.toUid(uid, { t: "you_down" });
        }
        seat.lock = on;
        await this.save();
        this.broadcast(this.stateMsg());
        return this.broadcast({ t: "note", k: on ? "seat_locked" : "seat_open", n: n + 1 });
      }
    }
    throw new ApiError(400, "bad_op");
  }

  async left(ws, a, bye = false) {
    if (!a || a.gone) return;
    a.gone = true;
    this.early.delete(a.uid);
    try { ws.serializeAttachment(a); } catch {}
    await this.load();
    const r = this.room;
    if (!r) return;
    const still = this.peers().some((p) => p.a.uid === a.uid);
    if (still) return;
    let changed = false;
    if (a.uid === r.owner) {
      // The host's app closed: the room ends unless they're back within 30 s.
      r.hostGone = Date.now();
      changed = true;
    } else {
      const seat = this.seatOf(a.uid);
      if (seat) {
        // Left on purpose: the mic is free. Line dropped: it stays theirs for 20 s (network blip).
        if (bye) await this.clearSeat(seat);
        else {
          await this.closeSeatTrack(seat);
          seat.away = Date.now();
        }
        changed = true;
      }
      const before = r.hands.length;
      r.hands = r.hands.filter((h) => h.uid !== a.uid);
      if (r.hands.length !== before) changed = true;
    }
    if (changed) {
      await this.save();
      await this.arm();
      this.broadcast(this.stateMsg());
    }
    this.queue({ t: "left", uid: a.uid });
  }

  async webSocketClose(ws, code) {
    let pa = null;
    try { pa = ws.deserializeAttachment(); } catch {}
    if (pa && pa.pulse) { try { ws.close(1000, "bye"); } catch {} return; }
    await this.left(ws, roomAtt(ws));
    try { ws.close(1000, "bye"); } catch {}
  }

  async webSocketError(ws) {
    let pa = null;
    try { pa = ws.deserializeAttachment(); } catch {}
    if (pa && pa.pulse) return;
    await this.left(ws, roomAtt(ws));
  }

  toOwner(m) {
    this.toUid(this.room.owner, m);
  }

  /** Estimated SFU traffic: everyone hears every live mic (~4 KB/s each). */
  accrue(r, now) {
    const dt = Math.max(0, (now - (r.usageAt || now)) / 1000);
    const mics = r.seats.filter((s) => s.track).length;
    r.usage = (r.usage || 0) + this.peers().length * mics * ROOM_AUDIO_BPS * dt;
    r.usageAt = now;
  }

  async arm() {
    const r = this.room;
    if (!r) return;
    const now = Date.now();
    let next = now + 60000;
    if (r.hostGone) next = Math.min(next, r.hostGone + ROOM_HOST_GONE_MS + 500);
    if (r.checkSent) next = Math.min(next, r.checkSent + ROOM_HOST_REPLY_MS + 500);
    else next = Math.min(next, r.checkAt);
    for (const s of r.seats) if (s.uid && s.away) next = Math.min(next, s.away + ROOM_SEAT_GRACE_MS + 300);
    try {
      await this.state.storage.setAlarm(Math.max(now + 1000, next));
    } catch {}
  }

  async alarm() {
    await this.load();
    const r = this.room;
    if (!r) return;
    const now = Date.now();
    if (r.hostGone && now - r.hostGone > ROOM_HOST_GONE_MS) return this.end("host_left");
    if (r.checkSent && now - r.checkSent > ROOM_HOST_REPLY_MS) return this.end("host_idle");
    if (now - r.started > ROOM_MAX_MS) return this.end("limit");
    // Speakers who didn't come back in time: the mic is free again.
    let freed = false;
    for (const s of r.seats) {
      if (!s.uid || !s.away || now - s.away < ROOM_SEAT_GRACE_MS) continue;
      if (this.peers().some((p) => p.a.uid === s.uid)) { s.away = 0; continue; }
      await this.clearSeat(s);
      freed = true;
    }
    this.accrue(r, now);
    if (now - r.flushed > 300000 && r.usage > 0) {
      try {
        await rtcAdd(await firestore(this.env), r.usage);
        r.usage = 0;
        r.flushed = now;
      } catch {}
    }
    // Every 2 minutes: "are you still here?" to the host (the app answers by itself while people talk).
    if (!r.checkSent && now >= r.checkAt) {
      r.checkSent = now;
      this.toOwner({ t: "check", wait: ROOM_HOST_REPLY_MS });
    }
    await this.save();
    await this.arm();
    if (freed) this.broadcast(this.stateMsg());
  }

  async end(reason) {
    await this.load();
    const r = this.room;
    if (!r) return;
    const now = Date.now();
    this.accrue(r, now);
    const dur = Math.max(0, Math.round((now - r.started) / 1000));
    this.room = null;
    await this.state.storage.delete("room");
    try { await this.state.storage.deleteAlarm(); } catch {}
    const msg = JSON.stringify({ t: "ended", reason, dur });
    for (const ws of this.state.getWebSockets()) {
      const a = roomAtt(ws);
      try {
        if (a) {
          a.gone = true;
          ws.serializeAttachment(a);
        }
        ws.send(msg);
        ws.close(4000, "ended");
      } catch {}
    }
    try {
      const fs = await firestore(this.env);
      await rtcAdd(fs, r.usage);
      await fs.commit([fs.del(`rooms/${r.ch}`)]);
    } catch (e) {
      console.error("room end", e && e.message);
    }
    // v35: ended (by its owner or by itself after 5 quiet minutes): the call button stops at once everywhere.
    liveCache.delete(r.ch);
    try { await pulseNotify(this.env, r.ch, "room"); } catch {}
  }
}
