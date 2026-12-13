
/* ---------------- v36: feedback (app and website) ---------------- */
// The app: up to 600 characters and at most one picture, once every 3 days per account. The website: text only,
// once every 3 days per network address and per browser fingerprint (no spam); the address, fingerprint, country
// and browser are kept with it. Both land in the dashboard's "Feedback" page.

const FEEDBACK_MAX = 600;
const FEEDBACK_EVERY_MS = 3 * 86400 * 1000;

function feedbackText(v) {
  const t = cleanText(v, FEEDBACK_MAX);
  if (t === null) throw new ApiError(400, "too_long");
  if (!t) throw new ApiError(400, "empty");
  return t;
}

async function feedbackAdd(b, who, env) {
  const text = feedbackText(b.text);
  const fs = await firestore(env);
  const acc = await fs.get(`accounts/${who.uid}`);
  if (!acc) throw new ApiError(404, "not_found");
  const now = Date.now();
  if (now - Number(acc.data.fb_at || 0) < FEEDBACK_EVERY_MS) throw new ApiError(429, "feedback_wait");
  let photo = null;
  if (b.photo) {
    const mid = mediaIdOf(String(b.photo));
    const up = await fs.get(`uploads/${mid}`);
    if (!up || up.data.uid !== who.uid || up.data.used || up.data.kind !== "photo") throw new ApiError(400, "bad_media");
    photo = { id: mid, doc: up };
  }
  const id = "f" + randomId(19);
  const writes = [
    fs.create(`feedback/${id}`, {
      kind: "app", uid: who.uid, name: personName(acc.data) || "", pid: String(acc.data.pid || ""), text, photo: photo ? photo.id : "",
      ver: String(b.ver || "").slice(0, 20), device: String(b.device || "").slice(0, 60), at: now, done: false,
    }),
    fs.merge(`accounts/${who.uid}`, { fb_at: now }, { updateTime: acc.updateTime }),
  ];
  if (photo) writes.push(fs.merge(`uploads/${photo.id}`, { used: true, feedback: id }, { updateTime: photo.doc.updateTime }));
  await fs.commit(writes);
  return json({ ok: true });
}

/** The website's feedback form (no account): text only. */
async function feedbackWeb(request, env) {
  if (request.method !== "POST") throw new ApiError(405, "method");
  adOrigin(request, env);
  const ip = request.headers.get("CF-Connecting-IP") || "0.0.0.0";
  const b = await body(request, 16 * 1024);
  const text = feedbackText(b.text);
  const fp = String(b.fp || "").replace(/[^A-Za-z0-9]/g, "").slice(0, 64);
  if (fp.length < 8) throw new ApiError(400, "bad_request");
  const ipKey = `fbw:i:${await sha256Hex(ip + (env.PEPPER || ""))}`;
  const fpKey = `fbw:f:${fp}`;
  const ttl = Math.floor(FEEDBACK_EVERY_MS / 1000);
  if (await softGet(env, ipKey) || await softGet(env, fpKey)) throw new ApiError(429, "feedback_wait");
  await softPut(env, ipKey, "1", ttl);
  await softPut(env, fpKey, "1", ttl);
  const cf = request.cf || {};
  const fs = await firestore(env);
  const id = "f" + randomId(19);
  await fs.commit([fs.create(`feedback/${id}`, {
    kind: "web", ip, fp, country: String(cf.country || "XX"), ua: String(request.headers.get("User-Agent") || "").slice(0, 200),
    lang: b.lang === "en" ? "en" : "ar", text, at: Date.now(), done: false,
  })]);
  return json({ ok: true });
}

/* ---------- dashboard ---------- */

async function adminFeedbackList(b, fs) {
  const rows = await fs.query("feedback", null, 150, { orderBy: "at", desc: true });
  return json({
    items: rows.map((r) => ({
      id: r.id, kind: r.data.kind, text: r.data.text || "", at: Number(r.data.at || 0), done: !!r.data.done,
      uid: r.data.uid || "", name: r.data.name || "", pid: r.data.pid || "", photo: !!r.data.photo, ver: r.data.ver || "", device: r.data.device || "",
      ip: r.data.ip || "", fp: r.data.fp || "", country: r.data.country || "", ua: r.data.ua || "",
    })),
  });
}

async function adminFeedbackPhoto(b, env, fs) {
  const id = String(b.id || "");
  if (!/^f[A-Za-z0-9]{19}$/.test(id)) throw new ApiError(400, "bad_id");
  const d = await fs.get(`feedback/${id}`);
  if (!d || !d.data.photo) throw new ApiError(404, "not_found");
  const o = await env.MEDIA.get(`photo/${d.data.photo}`);
  if (!o) throw new ApiError(404, "not_found");
  return new Response(o.body, { headers: { "Content-Type": "image/jpeg", "Cache-Control": "private, no-store", "X-Content-Type-Options": "nosniff" } });
}

async function adminFeedbackMark(b, admin, env, fs) {
  const id = String(b.id || "");
  if (!/^f[A-Za-z0-9]{19}$/.test(id)) throw new ApiError(400, "bad_id");
  const d = await fs.get(`feedback/${id}`);
  if (!d) throw new ApiError(404, "not_found");
  if (b.delete) {
    await fs.commit([fs.del(`feedback/${id}`)]);
    if (d.data.photo) await dropMedia(env, fs, [d.data.photo]);
    return json({ ok: true, deleted: true });
  }
  await fs.commit([fs.merge(`feedback/${id}`, { done: !!b.done })]);
  return json({ ok: true });
}
