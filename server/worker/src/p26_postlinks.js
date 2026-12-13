
/* ---------------- v37: post links (passkalcom.web.app/p/<code>) ---------------- */

const POST_LINK_RE = /^[A-Za-z0-9]{12}$/;
const POST_LINK_HOUR = 120;

/**
 * A post's own link: a random code made the first time someone who may read the post asks for it,
 * then always the same one. The code says nothing about the channel or the post.
 */
async function postLink(b, who, env) {
  const id = channelId(b.channel);
  const pid = Number(b.id);
  if (!Number.isInteger(pid) || pid <= 0) throw new ApiError(400, "bad_id");
  const fs = await firestore(env);
  await readable(fs, id, who.uid);
  const post = await fs.get(`channels/${id}/posts/${pid}`);
  if (!post) throw new ApiError(404, "not_found");
  if (POST_LINK_RE.test(String(post.data.link || ""))) return json({ code: post.data.link });
  await limitCount(env, `plink:${who.uid}:${hour()}`, POST_LINK_HOUR, 3600);
  for (let i = 0; i < 3; i++) {
    const code = randomId(12);
    try {
      await fs.commit([
        fs.create(`postlinks/${code}`, { channel: id, post: pid, at: new Date() }),
        fs.merge(`channels/${id}/posts/${pid}`, { link: code }, { updateTime: post.updateTime }),
      ]);
      return json({ code });
    } catch (e) {
      const again = await fs.get(`channels/${id}/posts/${pid}`);
      if (!again) throw new ApiError(404, "not_found");
      if (POST_LINK_RE.test(String(again.data.link || ""))) return json({ code: again.data.link });
      post.updateTime = again.updateTime;
    }
  }
  throw new ApiError(503, "busy");
}

/** The app opened a post link: which channel and post (only for someone who may read it). */
async function postLinkOpen(b, who, env) {
  const code = String(b.code || "");
  if (!POST_LINK_RE.test(code)) throw new ApiError(400, "bad_link");
  const fs = await firestore(env);
  const l = await fs.get(`postlinks/${code}`);
  if (!l) throw new ApiError(404, "not_found");
  const id = Number(l.data.channel), pid = Number(l.data.post);
  const ch = await readable(fs, id, who.uid).catch((e) => {
    if (e instanceof ApiError && e.status === 403) return null;
    throw e;
  });
  if (!ch) return json({ private: true });
  const post = await fs.get(`channels/${id}/posts/${pid}`);
  if (!post || post.data.link !== code) throw new ApiError(404, "not_found");
  return json({ channel: id, post: pid, username: ch.data.is_public ? ch.data.username || "" : "" });
}

/** The link's channel + post, for the web page (public channels only). */
async function postLinkFind(fs, url) {
  const code = String(url.searchParams.get("c") || "");
  if (!POST_LINK_RE.test(code)) throw new ApiError(400, "bad_link");
  const l = await fs.get(`postlinks/${code}`);
  if (!l) return null;
  const id = Number(l.data.channel), pid = Number(l.data.post);
  const [ch, post] = await fs.batchGet([`channels/${id}`, `channels/${id}/posts/${pid}`]);
  if (!ch || !post || post.data.link !== code) return null;
  if (ch.data.removed || ch.data.banned) return null;
  return { id, pid, ch, post };
}

function postLinkMedia(d) {
  const list = Array.isArray(d.album) && d.album.length > 1 ? d.album : d.media ? [d.media] : [];
  return list.filter((m) => m && typeof m === "object").slice(0, 10).map((m) => ({
    kind: String(m.kind || ""), w: Number(m.w || 0), h: Number(m.h || 0), dur: Number(m.dur || 0),
    thumb: String(m.thumb || "").slice(0, 6000), round: !!m.round, name: m.kind === "file" ? String(m.name || "").slice(0, 120) : "",
    size: m.kind === "file" ? Number(m.size || 0) : 0,
  }));
}

async function publicPost(request, env, url, ctx) {
  return edgeCached(url, async () => {
    pubLimit(request.headers.get("CF-Connecting-IP") || "0.0.0.0");
    const fs = await firestore(env);
    const f = await postLinkFind(fs, url);
    if (!f) return json({ error: "not_found" }, 404);
    const c = f.ch.data;
    if (!c.is_public && f.id !== OFFICIAL_ID) return json({ private: true });
    const d = f.post.data;
    const official = f.id === OFFICIAL_ID;
    return json({
      channel: {
        title: c.title || "", username: official ? OFFICIAL_USERNAME : c.username || "", verified: !!c.verified || official,
        photo: !!c.photo_key, subscribers: Number(c.subscribers || 0),
      },
      post: {
        text: maskSpoilers(String(d.text || ""), d.ents).slice(0, 4096), ents: (Array.isArray(d.ents) ? d.ents : []).filter((e) => e && ["b", "i", "u", "x", "c", "p", "q", "l"].includes(e.t)),
        date: Number(d.date || 0), views: Number(d.views || 0), edited: !!d.edited, media: postLinkMedia(d),
      },
    });
  }, ctx, 60);
}

/** A picture of a post in a public channel, for its web page. */
async function publicPostPhoto(request, env, url, ctx) {
  return edgeCached(url, async () => {
    pubLimit(request.headers.get("CF-Connecting-IP") || "0.0.0.0");
    const i = Number(url.searchParams.get("i") || 0);
    if (!Number.isInteger(i) || i < 0 || i > 9) return json({ error: "not_found" }, 404);
    const fs = await firestore(env);
    const f = await postLinkFind(fs, url);
    if (!f || (!f.ch.data.is_public && f.id !== OFFICIAL_ID)) return json({ error: "not_found" }, 404);
    const d = f.post.data;
    const list = Array.isArray(d.album) && d.album.length > 1 ? d.album : d.media ? [d.media] : [];
    const m = list[i];
    if (!m || m.kind !== "photo" || !m.id) return json({ error: "not_found" }, 404);
    const key = mediaIdOf(m.id);
    const up = await fs.get(`uploads/${key}`);
    if (!up || up.data.kind !== "photo" || Number(up.data.channel) !== f.id) return json({ error: "not_found" }, 404);
    const obj = await env.MEDIA.get(`photo/${key}`);
    if (!obj) return json({ error: "not_found" }, 404);
    const bytes = obj.arrayBuffer ? await obj.arrayBuffer() : obj.body;
    const mime = /^image\/(jpeg|png|webp)$/.test(up.data.mime || "") ? up.data.mime : "image/jpeg";
    return new Response(bytes, { headers: { "Content-Type": mime, "X-Content-Type-Options": "nosniff", "Content-Security-Policy": "sandbox; default-src 'none'" } });
  }, ctx, 3600);
}

/* ---------------- v38: thanks list (security researchers), passkalcom.web.app/Thankspasskal ---------------- */

const THANKS_MAX = 200;

function thanksOut(d, id) {
  return { id, name: String(d.name || ""), note: String(d.note || ""), link: String(d.link || ""), photo: !!d.photo, at: ms(d.at) };
}

async function thanksList(fs) {
  const rows = await fs.query("thanks", null, THANKS_MAX, { orderBy: "at", desc: true });
  return rows.map((r) => thanksOut(r.data, r.id));
}

async function adminThanksList(fs) {
  return json({ items: await thanksList(fs) });
}

async function adminThanksAdd(b, admin, fs) {
  const name = cleanName(b.name, false, 60);
  if (!name) throw new ApiError(400, "bad_name");
  const note = String(b.note || "").replace(/[\u0000-\u001F\u007F]/g, " ").trim().slice(0, 200);
  const link = String(b.link || "").trim();
  if (link && !safeLink(link, 200)) throw new ApiError(400, "bad_link");
  let photo = "";
  const writes = [];
  if (b.photo) {
    photo = mediaIdOf(b.photo);
    const up = await fs.get(`uploads/${photo}`);
    if (!up || up.data.uid !== ADMIN_UID || up.data.kind !== "avatar") throw new ApiError(400, "bad_media");
    writes.push(fs.merge(`uploads/${photo}`, { used: true }));
  }
  const id = "th" + randomId(18);
  writes.push(fs.create(`thanks/${id}`, { name, note, link, photo, at: new Date(), by: admin.email || "" }));
  await fs.commit(writes);
  return json({ ok: true, id });
}

async function adminThanksDelete(b, admin, env, fs) {
  const id = String(b.id || "");
  if (!/^th[A-Za-z0-9]{18}$/.test(id)) throw new ApiError(400, "bad_id");
  const d = await fs.get(`thanks/${id}`);
  if (!d) throw new ApiError(404, "not_found");
  await fs.commit([fs.del(`thanks/${id}`)]);
  if (d.data.photo) await dropMedia(env, fs, [d.data.photo]);
  return json({ ok: true });
}

async function thanksPublic(request, env, url, ctx) {
  return edgeCached(url, async () => {
    pubLimit(request.headers.get("CF-Connecting-IP") || "0.0.0.0");
    const fs = await firestore(env);
    return json({ items: await thanksList(fs) });
  }, ctx, 120);
}

async function thanksPhoto(request, env, url, ctx) {
  return edgeCached(url, async () => {
    pubLimit(request.headers.get("CF-Connecting-IP") || "0.0.0.0");
    const id = String(url.searchParams.get("id") || "");
    if (!/^th[A-Za-z0-9]{18}$/.test(id)) return json({ error: "not_found" }, 404);
    const fs = await firestore(env);
    const d = await fs.get(`thanks/${id}`);
    if (!d || !d.data.photo) return json({ error: "not_found" }, 404);
    const obj = await env.MEDIA.get(`avatar/${d.data.photo}`);
    if (!obj) return json({ error: "not_found" }, 404);
    const bytes = obj.arrayBuffer ? await obj.arrayBuffer() : obj.body;
    return new Response(bytes, { headers: { "Content-Type": "image/jpeg", "X-Content-Type-Options": "nosniff", "Content-Security-Policy": "sandbox; default-src 'none'" } });
  }, ctx, 3600);
}
