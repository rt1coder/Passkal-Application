/* ---------------- voice messages and videos (R2) ---------------- */

const VOICE_MAX = 2 * 1024 * 1024;
const VOICE_SEC_MAX = 180;
const VIDEO_MAX = 300 * 1024 * 1024;
const VIDEO_SEC_MAX = 20 * 60;
const VIDEO_PART = 8 * 1024 * 1024;
const VIDEO_PER_DAY = 10;
const VIDEO_URL_TTL = 6 * 3600;
const VIDEO_SLOTS = 20;

function isMp4(b) {
  return b.length >= 12 && b[4] === 0x66 && b[5] === 0x74 && b[6] === 0x79 && b[7] === 0x70;
}

function videoCap(env) {
  const gb = Number(env.VIDEO_CAP_GB || 9);
  return Math.max(0, Number.isFinite(gb) ? gb : 9) * 1024 * 1024 * 1024;
}

async function voiceUpload(request, who, env) {
  const len = Number(request.headers.get("Content-Length") || 0);
  if (len > VOICE_MAX) throw new ApiError(413, "too_big");
  const buf = await request.arrayBuffer();
  if (buf.byteLength === 0) throw new ApiError(400, "empty");
  if (buf.byteLength > VOICE_MAX) throw new ApiError(413, "too_big");
  const bytes = new Uint8Array(buf);
  if (!isMp4(bytes)) throw new ApiError(400, "bad_media");
  const dur = Math.round(Number(request.headers.get("X-Dur") || 0));
  if (!Number.isFinite(dur) || dur < 1 || dur > VOICE_SEC_MAX + 2) throw new ApiError(400, "bad_media");
  const wave = String(request.headers.get("X-Wave") || "");
  if (wave.length > 200 || !/^[A-Za-z0-9+/=]*$/.test(wave)) throw new ApiError(400, "bad_media");
  const fs = await firestore(env);
  const id = "m" + randomId(31);
  await env.MEDIA.put(`voice/${id}`, bytes, { httpMetadata: { contentType: "audio/mp4" } });
  await fs.commit([fs.create(`uploads/${id}`, {
    uid: who.uid, kind: "voice", name: "voice.m4a", size: bytes.byteLength, mime: "audio/mp4", w: 0, h: 0, dur: Math.min(dur, VOICE_SEC_MAX), wave,
    used: false, created_at: new Date(),
  })]);
  return json({ id, kind: "voice", name: "voice.m4a", size: bytes.byteLength, mime: "audio/mp4", w: 0, h: 0, dur: Math.min(dur, VOICE_SEC_MAX) });
}

async function storageUsed(fs) {
  const d = await fs.get("stats/storage");
  return Math.max(0, Number((d && d.data.video_bytes) || 0));
}

async function videoStart(b, who, env) {
  await featureNeed(env, b.round ? "round" : "media");
  const size = Math.floor(Number(b.size));
  const dur = Math.round(Number(b.dur));
  const w = Math.floor(Number(b.w || 0)), h = Math.floor(Number(b.h || 0));
  if (!Number.isSafeInteger(size) || size < 1024 || size > VIDEO_MAX) throw new ApiError(413, "too_big");
  if (!Number.isFinite(dur) || dur < 1 || dur > VIDEO_SEC_MAX) throw new ApiError(400, "video_too_long");
  if (w < 0 || h < 0 || w > 4096 || h > 4096) throw new ApiError(400, "bad_media");
  const busyKey = `vu:${who.uid}`;
  if (await softGet(env, busyKey)) throw new ApiError(429, "video_busy", { retry: 20 });
  const slots = Number((await softGet(env, "vslots")) || 0);
  if (slots >= VIDEO_SLOTS) throw new ApiError(429, "video_busy", { retry: 30 });
  const fs = await firestore(env);
  const [acc, st] = await fs.batchGet([`accounts/${who.uid}`, "stats/storage"]);
  if (!acc) throw new ApiError(404, "not_found");
  const today = day();
  const used = Number(acc.data.videos_day) === today ? Number(acc.data.videos_count || 0) : 0;
  if (used >= VIDEO_PER_DAY) throw new ApiError(429, "video_day_limit");
  const total = Math.max(0, Number((st && st.data.video_bytes) || 0)) + Math.max(0, Number((st && st.data.file_bytes) || 0));
  if (total + size > videoCap(env)) throw new ApiError(507, "storage_full");
  const id = "m" + randomId(31);
  const key = `video/${id}`;
  const mp = await env.MEDIA.createMultipartUpload(key, { httpMetadata: { contentType: "video/mp4" } });
  await fs.commit([
    fs.create(`uploads/${id}`, {
      uid: who.uid, kind: "video", name: "video.mp4", size, mime: "video/mp4", w, h, dur, wave: "",
      // v34: a round video message: square and at most a minute.
      round: b.round === true && w > 0 && w === h && dur <= 60,
      used: false, ready: false, up: mp.uploadId, created_at: new Date(),
    }),
    fs.merge(`accounts/${who.uid}`, { videos_day: today, videos_count: used + 1 }, { updateTime: acc.updateTime }),
    fs.merge("stats/storage", {}, null, { video_bytes: size }),
  ]);
  await softPut(env, busyKey, id, 2 * 3600);
  await softAdd(env, "vslots", 1, 3600);
  return json({ id, part: VIDEO_PART, parts: Math.ceil(size / VIDEO_PART) });
}

async function ownPendingVideo(fs, id, uid) {
  const doc = await fs.get(`uploads/${mediaIdOf(id)}`);
  if (!doc || doc.data.uid !== uid || doc.data.kind !== "video") throw new ApiError(404, "not_found");
  if (doc.data.ready) throw new ApiError(409, "already_done");
  return doc;
}

async function videoPart(request, who, env) {
  const id = request.headers.get("X-Id") || "";
  const n = Number(request.headers.get("X-Part") || 0);
  if (!Number.isInteger(n) || n < 1 || n > 1000) throw new ApiError(400, "bad_request");
  const len = Number(request.headers.get("Content-Length") || 0);
  if (len > VIDEO_PART + 1024) throw new ApiError(413, "too_big");
  const fs = await firestore(env);
  const doc = await ownPendingVideo(fs, id, who.uid);
  const parts = Math.ceil(Number(doc.data.size) / VIDEO_PART);
  if (n > parts) throw new ApiError(400, "bad_request");
  const buf = await request.arrayBuffer();
  if (buf.byteLength === 0 || buf.byteLength > VIDEO_PART) throw new ApiError(413, "too_big");
  if (n < parts && buf.byteLength !== VIDEO_PART) throw new ApiError(400, "bad_part");
  if (n === 1 && !isMp4(new Uint8Array(buf, 0, Math.min(16, buf.byteLength)))) throw new ApiError(400, "bad_media");
  const mp = env.MEDIA.resumeMultipartUpload(`video/${id}`, doc.data.up);
  const part = await mp.uploadPart(n, buf);
  return json({ n, etag: part.etag });
}

async function videoFinish(b, who, env) {
  const fs = await firestore(env);
  const doc = await ownPendingVideo(fs, String(b.id || ""), who.uid);
  const id = mediaIdOf(b.id);
  const want = Math.ceil(Number(doc.data.size) / VIDEO_PART);
  const parts = Array.isArray(b.parts) ? b.parts.map((p) => ({ partNumber: Number(p.n), etag: String(p.etag || "") })) : [];
  parts.sort((x, y) => x.partNumber - y.partNumber);
  if (parts.length !== want || parts.some((p, i) => p.partNumber !== i + 1 || !p.etag)) throw new ApiError(400, "bad_parts");
  const mp = env.MEDIA.resumeMultipartUpload(`video/${id}`, doc.data.up);
  const obj = await mp.complete(parts);
  const real = Number((obj && obj.size) || 0);
  const diff = real - Number(doc.data.size);
  await fs.commit([
    fs.merge(`uploads/${id}`, { ready: true, size: real, up: null }, { updateTime: doc.updateTime }),
    ...(diff ? [fs.merge("stats/storage", {}, null, { video_bytes: diff })] : []),
  ]);
  await videoRelease(env, who.uid);
  return json({ id, size: real, ready: true });
}

async function videoAbort(b, who, env) {
  const fs = await firestore(env);
  const doc = await fs.get(`uploads/${mediaIdOf(String(b.id || ""))}`);
  if (doc && doc.data.uid === who.uid && doc.data.kind === "video" && !doc.data.ready) {
    try { await env.MEDIA.resumeMultipartUpload(`video/${doc.id}`, doc.data.up).abort(); } catch {}
    await fs.commit([fs.del(`uploads/${doc.id}`), fs.merge("stats/storage", {}, null, { video_bytes: -Number(doc.data.size || 0) })]);
  }
  await videoRelease(env, who.uid);
  return json({ ok: true });
}

async function videoRelease(env, uid) {
  await softDel(env, `vu:${uid}`);
  await softAdd(env, "vslots", -1, 3600);
}

async function videoToken(env, id, exp) {
  return hex(await hmac(env.PEPPER, `vid|${id}|${exp}`)).slice(0, 40);
}

async function videoUrl(b, who, env, request) {
  const id = mediaIdOf(String(b.id || ""));
  const fs = await firestore(env);
  const doc = await fs.get(`uploads/${id}`);
  if (!doc || !["video", "voice"].includes(doc.data.kind)) throw new ApiError(404, "not_found");
  if (doc.data.kind === "video" && !doc.data.ready) throw new ApiError(409, "not_ready");
  if (doc.data.channel) await readable(fs, doc.data.channel, who.uid);
  else if (doc.data.uid !== who.uid && !(await mediaV35(env, id, { d: doc.data }, who))) throw new ApiError(404, "not_found");
  const exp = Math.floor(Date.now() / 1000) + VIDEO_URL_TTL;
  const t = await videoToken(env, id, exp);
  const origin = new URL(request.url).origin;
  return json({ url: `${origin}/v1/v/${id}?e=${exp}&t=${t}`, exp, kind: doc.data.kind, size: doc.data.size });
}

function parseRange(h, size) {
  const m = /^bytes=(\d*)-(\d*)$/.exec(String(h || "").trim());
  if (!m || (m[1] === "" && m[2] === "")) return null;
  let start, end;
  if (m[1] === "") {
    const n = Number(m[2]);
    start = Math.max(0, size - n);
    end = size - 1;
  } else {
    start = Number(m[1]);
    end = m[2] === "" ? size - 1 : Math.min(Number(m[2]), size - 1);
  }
  if (!(start >= 0 && end >= start && start < size)) return "bad";
  return { start, end };
}

async function videoStream(request, env, url, path) {
  const id = path.slice("/v1/v/".length);
  if (!/^m[A-Za-z0-9]{31}$/.test(id)) return json({ error: "not_found" }, 404);
  const exp = Number(url.searchParams.get("e") || 0);
  const t = String(url.searchParams.get("t") || "");
  if (!exp || exp < Math.floor(Date.now() / 1000) || !safeEqual(t, await videoToken(env, id, exp))) return json({ error: "expired" }, 403);
  const head = await env.MEDIA.head(`video/${id}`) || await env.MEDIA.head(`voice/${id}`);
  if (!head) return json({ error: "not_found" }, 404);
  const key = head.key || `video/${id}`;
  const size = Number(head.size || 0);
  const type = key.startsWith("voice/") ? "audio/mp4" : "video/mp4";
  const base = {
    "Content-Type": type, "Accept-Ranges": "bytes", "Cache-Control": "private, max-age=21600",
    "X-Content-Type-Options": "nosniff", "Access-Control-Allow-Origin": "*",
  };
  const r = parseRange(request.headers.get("Range"), size);
  if (r === "bad") return new Response(null, { status: 416, headers: { ...base, "Content-Range": `bytes */${size}` } });
  if (request.method === "HEAD") return new Response(null, { status: 200, headers: { ...base, "Content-Length": String(size) } });
  if (!r) {
    const obj = await env.MEDIA.get(key);
    if (!obj) return json({ error: "not_found" }, 404);
    return new Response(obj.body, { status: 200, headers: { ...base, "Content-Length": String(size) } });
  }
  const length = r.end - r.start + 1;
  const obj = await env.MEDIA.get(key, { range: { offset: r.start, length } });
  if (!obj) return json({ error: "not_found" }, 404);
  return new Response(obj.body, { status: 206, headers: { ...base, "Content-Length": String(length), "Content-Range": `bytes ${r.start}-${r.end}/${size}` } });
}

async function videoSweep(env, fs, limit) {
  const old = await fs.query("uploads", { field: "ready", op: "EQUAL", value: false }, 20);
  const cut = Date.now() - 24 * 3600 * 1000;
  let n = 0;
  for (const d of old) {
    if (fs.calls > limit - 4) break;
    if (d.data.kind !== "video" || new Date(d.data.created_at).getTime() > cut) continue;
    try { await env.MEDIA.resumeMultipartUpload(`video/${d.id}`, d.data.up).abort(); } catch {}
    await fs.commit([fs.del(`uploads/${d.id}`), fs.merge("stats/storage", {}, null, { video_bytes: -Number(d.data.size || 0) })]);
    n++;
  }
  return n;
}

async function storageInfo(env) {
  const fs = await firestore(env);
  const st = await fs.get("stats/storage");
  const used = Math.max(0, Number((st && st.data.video_bytes) || 0));
  const files = Math.max(0, Number((st && st.data.file_bytes) || 0));
  return json({ video_bytes: used, file_bytes: files, cap: videoCap(env) });
}
