
/* ---------------- push notifications: FCM (phones with Google) and Push Kit (Huawei) ---------------- */
//
// One topic per channel, named with a secret (HMAC): nobody can guess a private channel's topic and
// listen to it from their own app. The server alone puts a phone's token on a topic:
//   register  -> the phone's token joins the topics of the channels it follows (+ Passkal), minus muted
//   join/leave/mute -> one topic on/off
//   new post  -> one message to the channel's topic on each service (never one per follower)
//   log out / delete / ban -> the token leaves every topic
// Push follows the account that is open on the phone: switching accounts moves the token.
// Secrets: FCM uses FIREBASE_SA (already there); Push Kit needs HMS_APP_SECRET (and HMS_APP_ID).

const PUSH_TOKEN_RE = /^[A-Za-z0-9_:.+/=-]{20,600}$/;
const PUSH_MUTED_MAX = 300;
const PUSH_TOPICS_MAX = 400;
const PUSH_STEP = 8; // topic calls per job step
const HMS_DEFAULT_APP_ID = "120042633";
const FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging";

function pushOn(env, p) {
  if (p === "fcm") return !!env.FIREBASE_SA && env.PUSH_FCM !== "off";
  if (p === "hms") return !!env.HMS_APP_SECRET && env.PUSH_HMS !== "off";
  if (p === "web") return env.PUSH_WEB !== "off";
  return false;
}
const hmsAppId = (env) => String(env.HMS_APP_ID || HMS_DEFAULT_APP_ID);

async function pushTopic(env, id) {
  return "p" + (await hmacHex(`${env.JWT_SECRET}|push-topic-v1`, String(id))).slice(0, 32);
}

let hmsToken = null;
async function hmsAccess(env) {
  const now = Math.floor(Date.now() / 1000);
  if (hmsToken && hmsToken.exp - 60 > now) return hmsToken.value;
  try {
    const kept = JSON.parse((await env.LIMITS.get("hms_token")) || "null");
    if (kept && kept.exp - 120 > now) {
      hmsToken = kept;
      return kept.value;
    }
  } catch {}
  const r = await fetch("https://oauth-login.cloud.huawei.com/oauth2/v3/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: `grant_type=client_credentials&client_id=${encodeURIComponent(hmsAppId(env))}&client_secret=${encodeURIComponent(env.HMS_APP_SECRET)}`,
  });
  if (!r.ok) {
    count("push_hms_auth_err");
    throw new Error(`hms_auth_${r.status}`);
  }
  const d = await r.json();
  hmsToken = { value: d.access_token, exp: now + Number(d.expires_in || 3600) };
  try { await env.LIMITS.put("hms_token", JSON.stringify(hmsToken), { expirationTtl: 3300 }); } catch {}
  return hmsToken.value;
}

/**
 * One call to FCM or Push Kit. kind: "send" (body = the message) | "sub" | "unsub" (body = {topicId, token}).
 * [budget]: anything with a `calls` counter (the Firestore client) so cleaning jobs stay inside the
 * Worker's subrequest limit. Never throws: a failed push must not break the request that caused it.
 */
async function pushCall(env, budget, p, kind, body) {
  try {
    let url;
    let payload;
    let headers;
    if (p === "fcm") {
      const sa = JSON.parse(env.FIREBASE_SA);
      headers = { Authorization: `Bearer ${await googleAccess(sa, env, FCM_SCOPE)}`, "Content-Type": "application/json" };
      if (kind === "send") {
        url = `https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`;
        payload = body;
      } else {
        url = `https://iid.googleapis.com/iid/v1:${kind === "sub" ? "batchAdd" : "batchRemove"}`;
        headers.access_token_auth = "true";
        payload = { to: `/topics/${await pushTopic(env, body.topicId)}`, registration_tokens: [body.token] };
      }
    } else if (p === "hms") {
      headers = { Authorization: `Bearer ${await hmsAccess(env)}`, "Content-Type": "application/json" };
      const base = `https://push-api.cloud.huawei.com/v1/${hmsAppId(env)}`;
      if (kind === "send") {
        url = `${base}/messages:send`;
        payload = body;
      } else {
        url = `${base}/topic:${kind === "sub" ? "subscribe" : "unsubscribe"}`;
        payload = { topic: await pushTopic(env, body.topicId), tokenArray: [body.token] };
      }
    } else if (p === "web") {
      if (kind === "send") return false;
      return await webSub(env, budget, body.topicId, body.token, kind === "sub");
    } else {
      return false;
    }
    if (budget) budget.calls = (budget.calls || 0) + 1;
    const r = await fetch(url, { method: "POST", headers, body: JSON.stringify(payload) });
    let ok = r.ok;
    if (ok && p === "hms") {
      // Push Kit answers 200 with its own code; 80000000 = success.
      const d = await r.json().catch(() => ({}));
      ok = String(d.code || "") === "80000000";
    }
    count(`push_${p}_${kind}_${ok ? "ok" : "err"}`);
    return ok;
  } catch (e) {
    count(`push_${p}_${kind}_err`);
    console.error("push", p, kind, e && e.message);
    return false;
  }
}

/** The first line of a new post (hidden text stays dots), on both services, to the channel's topic. */
async function pushPost(env, id, title, text, ents, media) {
  const fcm = pushOn(env, "fcm");
  const hms = pushOn(env, "hms");
  const web = pushOn(env, "web");
  if (!fcm && !hms && !web) return;
  const topic = await pushTopic(env, id);
  const line = maskSpoilers(text || "", ents || []).split("\n").map((s) => s.trim()).find(Boolean) || "";
  const body = line ? [...line].slice(0, 120).join("") : media && media.kind === "photo" ? "🖼" : "📎";
  const name = [...String(title || "Passkal")].slice(0, 40).join("");
  const tasks = [];
  if (web) tasks.push(webPushPost(env, id, name, body).catch((e) => console.error("webpush", e && e.message)));
  if (fcm) {
    tasks.push(pushCall(env, null, "fcm", "send", {
      message: {
        topic,
        notification: { title: name, body },
        data: { c: String(id) },
        android: { priority: "HIGH", ttl: "86400s", notification: { channel_id: "passkal_posts", tag: `c${id}` } },
      },
    }));
  }
  if (hms) {
    const android = { ttl: "86400s", notification: { click_action: { type: 3 }, tag: `c${id}`, importance: "NORMAL", foreground_show: true } };
    if (env.HMS_CATEGORY !== "none") android.category = env.HMS_CATEGORY || "SUBSCRIPTION";
    tasks.push(pushCall(env, null, "hms", "send", {
      validate_only: false,
      message: { topic, data: JSON.stringify({ c: String(id) }), notification: { title: name, body }, android },
    }));
  }
  await Promise.all(tasks);
}

/** Channels whose news this account should get: what it follows (not its own, not deleted) + Passkal, minus muted. */
async function pushTopicsOf(fs, uid, muted) {
  const subs = await fs.query("subscriptions", { field: "uid", op: "EQUAL", value: uid }, PUSH_TOPICS_MAX);
  const ids = uniq(subs.map((s) => Number(s.data.channel)).filter((id) => Number.isSafeInteger(id) && id !== OFFICIAL_ID));
  const chans = ids.length ? await fs.batchGet(ids.map((id) => `channels/${id}`)) : [];
  const keep = ids.filter((id, i) => chans[i] && !chans[i].data.removed && !chans[i].data.banned && chans[i].data.owner_uid !== uid);
  keep.push(OFFICIAL_ID);
  const m = new Set((muted || []).map(Number));
  return keep.filter((id) => !m.has(id));
}

/** Writes that take an account's token off every topic (a job) and forget it. */
async function pushDropWrites(fs, uid, doc, keepDoc = false) {
  const d = doc.data;
  const w = [];
  if (d.t) {
    const topics = await pushTopicsOf(fs, uid, []);
    w.push(fs.set(`jobs/p_${randomId(16)}`, { kind: "push", op: "remove", p: d.p, t: d.t, topics, i: 0, created_at: new Date() }));
  }
  if (d.th) w.push(fs.del(`push_t/${d.th}`));
  if (!keepDoc) w.push(fs.del(`push/${uid}`));
  return w;
}

/** Log out / account deleted / banned: this account's phone stops getting its channels' news. */
async function pushDrop(fs, uid) {
  const doc = await fs.get(`push/${uid}`);
  if (!doc) return false;
  await fs.commit(await pushDropWrites(fs, uid, doc));
  return true;
}

async function pushRegister(b, who, env, ctx) {
  const p = b.p === "hms" || b.p === "fcm" || (b.p === "web" && who.pf === "ios") ? b.p : "";
  const t = String(b.token || "");
  if (!p) throw new ApiError(400, "bad_token");
  if (p === "web" ? !(t.length <= WEB_TOKEN_MAX && /^[A-Za-z0-9_-]+$/.test(t) && webToken(t)) : !PUSH_TOKEN_RE.test(t)) throw new ApiError(400, "bad_token");
  await limitCount(env, `push:${who.uid}:${hour()}`, 30, 3600);
  const fs = await firestore(env);
  const th = (await sha256Hex(`push|${t}`)).slice(0, 40);
  const [mine, idx] = await fs.batchGet([`push/${who.uid}`, `push_t/${th}`]);
  // First time: the channels already muted on the phone come along (later the server keeps them).
  const fromPhone = Array.isArray(b.muted) ? b.muted.slice(0, PUSH_MUTED_MAX).map(Number).filter((x) => Number.isSafeInteger(x) && x > 0) : [];
  const muted = mine && Array.isArray(mine.data.muted) ? mine.data.muted.map(Number).filter(Number.isSafeInteger) : uniq(fromPhone);
  if (mine && mine.data.t === t && mine.data.p === p && idx && idx.data.uid === who.uid) {
    return json({ ok: true, muted, on: pushOn(env, p) });
  }
  const writes = [];
  // This account had another phone/token: that one stops.
  if (mine && mine.data.t && mine.data.t !== t) writes.push(...(await pushDropWrites(fs, who.uid, mine, true)));
  // This phone was getting another account's news (account switched): that stops.
  if (idx && idx.data.uid && idx.data.uid !== who.uid) {
    const other = await fs.get(`push/${idx.data.uid}`);
    if (other && other.data.t === t) {
      const ow = await pushDropWrites(fs, idx.data.uid, other);
      writes.push(...ow.filter((x) => !(x.delete && x.delete.endsWith(`push_t/${th}`))));
    }
  }
  const topics = await pushTopicsOf(fs, who.uid, muted);
  writes.push(fs.set(`push/${who.uid}`, { p, t, th, muted, at: new Date() }));
  writes.push(fs.set(`push_t/${th}`, { uid: who.uid, at: new Date() }));
  writes.push(fs.set(`jobs/p_${randomId(16)}`, { kind: "push", op: "add", p, t, topics, i: 0, created_at: new Date() }));
  await fs.commit(writes);
  later(ctx, runJobs(env, null, 30));
  return json({ ok: true, muted, on: pushOn(env, p) });
}

/** Mute / unmute one channel's notifications (also kept on the server, so a new phone keeps it). */
async function pushMute(b, who, env) {
  const id = Number(b.channel) === OFFICIAL_ID ? OFFICIAL_ID : channelId(b.channel);
  const on = !!b.muted;
  const fs = await firestore(env);
  const mine = await fs.get(`push/${who.uid}`);
  const set = new Set((mine && Array.isArray(mine.data.muted) ? mine.data.muted : []).map(Number));
  if (on) set.add(id);
  else set.delete(id);
  if (set.size > PUSH_MUTED_MAX) throw new ApiError(400, "too_many");
  const muted = [...set];
  await fs.commit([fs.merge(`push/${who.uid}`, { muted })]);
  if (mine && mine.data.t && pushOn(env, mine.data.p)) {
    let follow = true;
    if (!on && id !== OFFICIAL_ID) {
      const [sub, ch] = await fs.batchGet([`subscriptions/${who.uid}_${id}`, `channels/${id}`]);
      follow = !!sub && !!ch && !ch.data.removed && !ch.data.banned && ch.data.owner_uid !== who.uid;
    }
    if (follow) await pushCall(env, fs, mine.data.p, on ? "unsub" : "sub", { topicId: id, token: mine.data.t });
  }
  return json({ ok: true, muted });
}

/** After join / leave: one topic on or off (in the background). */
async function pushFollow(env, uid, id, join) {
  const fs = await firestore(env);
  const mine = await fs.get(`push/${uid}`);
  if (!mine || !mine.data.t || !pushOn(env, mine.data.p)) return;
  if (join && (mine.data.muted || []).map(Number).includes(id)) return;
  await pushCall(env, fs, mine.data.p, join ? "sub" : "unsub", { topicId: id, token: mine.data.t });
}

/** Cleaning-job step: a few topics per step, resumable. */
async function pushJobStep(env, fs, job, limit) {
  const d = job.data;
  const ids = Array.isArray(d.topics) ? d.topics : [];
  let i = Number(d.i || 0);
  const room = Math.max(1, Math.min(PUSH_STEP, limit - 6 - (fs.calls || 0)));
  const end = Math.min(ids.length, i + room);
  const on = pushOn(env, d.p);
  for (; i < end; i++) if (on) await pushCall(env, fs, d.p, d.op === "add" ? "sub" : "unsub", { topicId: Number(ids[i]), token: d.t });
  if (i >= ids.length) {
    await fs.commit([fs.del(`jobs/${job.id}`)]);
    return true;
  }
  await fs.commit([fs.merge(`jobs/${job.id}`, { i })]);
  return false;
}
