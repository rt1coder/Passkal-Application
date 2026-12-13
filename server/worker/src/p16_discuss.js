/* ---------------- discussions (comments under each post) ----------------
 * The owner turns them on for a channel (Settings → Discussions). Each post then has its own thread,
 * kept in ONE document (channels/{id}/threads/{post}): one read per open / refresh, no indexes.
 * A thread holds at most 300 comments of up to 1600 characters (and about 220,000 characters in all). Comments show the writer's own account
 * (name, picture, ID), never their channel. Turning discussions off deletes every thread.
 */

const CMT_MAX = 1600;
const CMT_THREAD_CHARS = 220000; // one thread is one document (1 MB at most): its text stays well under that
const CMT_THREAD_MAX = 300;
const CMT_SLOW = [0, 3, 5, 10800];
const CMT_GAP_MS = 1500;

function cmtText(v) {
  const t = String(v == null ? "" : v).replace(/[\u0000-\u0008\u000b-\u001f\u007f‎‏‪-‮⁦-⁩]/g, "").replace(/\n{3,}/g, "\n\n").trim();
  if ([...t].length > CMT_MAX) throw new ApiError(400, "too_long");
  return t;
}

function cmtOut(c, uid) {
  return {
    id: c.id, uid: c.uid, name: c.name || "", photo: c.photo || "", pid: c.pid || "", text: c.text || "", e: c.e || "",
    rp: c.rp || null, at: Number(c.at || 0), rx: c.rx || {}, mine: (c.ru && c.ru[uid]) || "",
    ents: Array.isArray(c.ents) ? c.ents : [], v: !!c.v, es: c.es || "",
  };
}

/** Comments are on for each post the owner chose (post.cmt_on). */
async function discussChannel(fs, b, who) {
  const id = channelId(b.channel);
  const pid = Number(b.post);
  if (!Number.isInteger(pid) || pid <= 0) throw new ApiError(400, "bad_id");
  const [ch, post] = await Promise.all([readable(fs, id, who.uid), fs.get(`channels/${id}/posts/${pid}`)]);
  if (!post) throw new ApiError(404, "not_found");
  if (!post.data.cmt_on) throw new ApiError(403, "discuss_off");
  return { id, ch, post };
}

/** Owner only (never an admin): comments on or off for ONE post. Off = its comments are deleted. */
async function discussPost(b, who, env) {
  const fs = await firestore(env);
  const id = channelId(b.channel);
  const pid = Number(b.post);
  if (!Number.isInteger(pid) || pid <= 0) throw new ApiError(400, "bad_id");
  await ownedChannel(fs, id, who.uid);
  const post = await fs.get(`channels/${id}/posts/${pid}`);
  if (!post) throw new ApiError(404, "not_found");
  const on = !!b.on;
  if (on) {
    await fs.commit([
      fs.merge(`channels/${id}/posts/${pid}`, { cmt_on: true }, { updateTime: post.updateTime }),
      fs.merge(`channels/${id}`, { discuss: true }, null, { rev: 1 }),
    ]);
  } else {
    await fs.commit([
      fs.del(`channels/${id}/threads/${pid}`),
      fs.merge(`channels/${id}/posts/${pid}`, { cmt_on: false, cmt_n: 0, cmt_faces: [] }, { updateTime: post.updateTime }),
      fs.merge(`channels/${id}`, {}, null, { rev: 1 }),
    ]);
  }
  return json({ ok: true, post: pid, on });
}

async function threadOf(fs, id, pid) {
  if (!Number.isInteger(pid) || pid <= 0) throw new ApiError(400, "bad_id");
  return fs.get(`channels/${id}/threads/${pid}`);
}

/** Reads, changes and writes one thread safely (three tries if someone else wrote at the same time). */
async function threadChange(fs, id, pid, change) {
  for (let i = 0; i < 3; i++) {
    const t = await threadOf(fs, id, pid);
    const d = t ? t.data : { post: pid, items: [], closed: false, rev: 0 };
    const extra = await change(d);
    if (extra === false) return d;
    d.rev = Number(d.rev || 0) + 1;
    const path = `channels/${id}/threads/${pid}`;
    const w = t ? fs.set(path, d, { updateTime: t.updateTime }) : fs.create(path, d);
    try {
      await fs.commit([w, ...(extra || [])]);
      return d;
    } catch (e) {
      if (!(e instanceof ApiError && e.code === "busy")) throw e;
    }
  }
  throw new ApiError(409, "busy");
}

/** Owner: discussions on or off for this channel. Off = every comment is deleted, here and everywhere. */
async function discussSet(b, who, env) {
  const fs = await firestore(env);
  const id = channelId(b.channel);
  const ch = await ownedChannel(fs, id, who.uid);
  const on = !!b.on;
  if (on) {
    await fs.commit([fs.merge(`channels/${id}`, { discuss: true }, { updateTime: ch.updateTime }, { rev: 1 })]);
    return json({ discuss: true, slow: Number(ch.data.discuss_slow || 0) });
  }
  await fs.commit([fs.merge(`channels/${id}`, { discuss: false, discuss_slow: 0 }, { updateTime: ch.updateTime }, { rev: 1 })]);
  // Every post with comments on, every thread, and the counts on the posts.
  const onPosts = await fs.query("posts", { field: "cmt_on", op: "EQUAL", value: true }, 500, { parent: `channels/${id}` });
  if (onPosts.length) await fs.commit(onPosts.map((p) => fs.merge(`channels/${id}/posts/${p.id}`, { cmt_on: false, cmt_n: 0, cmt_faces: [] })));
  for (let round = 0; round < 10; round++) {
    const ts = await fs.query("threads", null, 300, { parent: `channels/${id}` });
    if (!ts.length) break;
    const writes = ts.map((t) => fs.del(`channels/${id}/threads/${t.id}`));
    ts.forEach((t) => writes.push(fs.merge(`channels/${id}/posts/${t.id}`, { cmt_n: 0, cmt_faces: [] })));
    try { await fs.commit(writes); } catch (e) { await fs.commit(ts.map((t) => fs.del(`channels/${id}/threads/${t.id}`))); }
    if (ts.length < 300) break;
  }
  return json({ discuss: false });
}

/** Owner: time between one person's comments: 0, 3 s, 5 s or 3 hours. */
async function discussSlow(b, who, env) {
  const fs = await firestore(env);
  const id = channelId(b.channel);
  const ch = await staffChannel(fs, id, who.uid, "cmt");
  const secs = Number(b.secs);
  if (!CMT_SLOW.includes(secs)) throw new ApiError(400, "bad_time");
  await fs.commit([fs.merge(`channels/${id}`, { discuss_slow: secs }, { updateTime: ch.updateTime })]);
  return json({ slow: secs });
}

/** A post's comments (oldest first). With rev = the one you have and nothing changed: { same: true }. */
async function commentsList(b, who, env) {
  const fs = await firestore(env);
  const { id, ch } = await discussChannel(fs, b, who);
  const pid = Number(b.post);
  const t = await threadOf(fs, id, pid);
  const d = t ? t.data : { items: [], closed: false, rev: 0 };
  const rev = Number(d.rev || 0);
  const base = { rev, closed: !!d.closed, slow: Number(ch.data.discuss_slow || 0), owner: canDo(ch, who.uid, "cmt"), own: ch.data.owner_uid === who.uid, oid: ch.data.owner_uid || "", me: who.uid };
  if (b.rev !== undefined && Number(b.rev) === rev && rev > 0) return json({ same: true, ...base });
  return json({ ...base, items: (d.items || []).map((c) => cmtOut(c, who.uid)) });
}

async function commentAdd(b, who, env) {
  const fs = await firestore(env);
  const pid = Number(b.post);
  const text = cmtText(b.text);
  const e = String(b.e || "");
  const emo = PK_IDS.includes(e) ? e : "";
  if (!text && !emo) throw new ApiError(400, "empty");
  // The channel, the post and who you are: read together (one wait instead of three).
  const [{ id, ch }, acc, rst] = await Promise.all([discussChannel(fs, b, who), fs.get(`accounts/${who.uid}`), fs.get(`restricts/${channelId(b.channel)}_${who.uid}`)]);
  if (rst) throw new ApiError(403, "restricted");
  const a = acc ? acc.data : {};
  const me = {
    name: [a.first_name, a.last_name].filter(Boolean).join(" ").slice(0, 64) || "Passkal",
    photo: a.photo_key || "", pid: String(a.pid || ""), v: !!a.verified, ...(a.es ? { es: String(a.es) } : {}),
  };
  // Formatting (bold, quote, code…), checked like a post's.
  const ents = text ? cleanEnts(b.ents, text) : [];
  const slow = Number(ch.data.discuss_slow || 0) * 1000;
  const isOwner = canDo(ch, who.uid, "cmt");
  let made = null;
  await threadChange(fs, id, pid, (d) => {
    if (d.closed) throw new ApiError(403, "comments_closed");
    const items = d.items || (d.items = []);
    if (items.length >= CMT_THREAD_MAX) throw new ApiError(409, "thread_full");
    if (items.reduce((n, c) => n + String(c.text || "").length, 0) + text.length > CMT_THREAD_CHARS) throw new ApiError(409, "thread_full");
    const now = Date.now();
    const mine = items.filter((c) => c.uid === who.uid);
    const last = mine[mine.length - 1];
    if (last && now - Number(last.at) < CMT_GAP_MS) throw new ApiError(429, "slow_down");
    if (!isOwner && last && slow > 0 && now - Number(last.at) < slow) throw new ApiError(429, "slow_mode");
    // The same comment twice (by the same person, in this thread) is refused.
    const same = (text.toLowerCase() + "|" + emo);
    if (mine.some((c) => (String(c.text || "").toLowerCase() + "|" + (c.e || "")) === same)) throw new ApiError(409, "duplicate");
    let rp = null;
    if (b.reply) {
      const to = items.find((c) => c.id === String(b.reply));
      if (to) rp = { id: to.id, name: to.name, text: String(to.text || (to.e ? "✨" : "")).slice(0, 80) };
    }
    made = { id: randomId(10), uid: who.uid, ...me, text, e: emo, rp, at: now, rx: {}, ru: {}, ...(ents.length ? { ents } : {}) };
    items.push(made);
    // The post shows how many comments, and the last three faces.
    const faces = [];
    for (let i = items.length - 1; i >= 0 && faces.length < 3; i--) {
      const k = items[i].photo || "";
      if (!faces.includes(k) && (k || !faces.includes(""))) faces.push(k);
    }
    return [fs.merge(`channels/${id}/posts/${pid}`, { cmt_n: items.length, cmt_faces: faces })];
  });
  return json({ comment: cmtOut(made, who.uid) });
}

/** The owner deletes any comment; a writer deletes their own. Gone for everyone. */
async function commentDelete(b, who, env) {
  const fs = await firestore(env);
  const { id, ch } = await discussChannel(fs, b, who);
  const pid = Number(b.post);
  const cid = String(b.id || "");
  const owner = canDo(ch, who.uid, "cmt");
  await threadChange(fs, id, pid, (d) => {
    const items = d.items || [];
    const c = items.find((x) => x.id === cid);
    if (!c) return false;
    if (!owner && c.uid !== who.uid) throw new ApiError(403, "not_owner");
    d.items = items.filter((x) => x.id !== cid);
    return [fs.merge(`channels/${id}/posts/${pid}`, { cmt_n: d.items.length })];
  });
  return json({ ok: true });
}

/** Owner: delete every comment of a post. */
async function commentsClear(b, who, env) {
  const fs = await firestore(env);
  const id = channelId(b.channel);
  await staffChannel(fs, id, who.uid, "cmt");
  const pid = Number(b.post);
  if (!Number.isInteger(pid) || pid <= 0) throw new ApiError(400, "bad_id");
  await fs.commit([fs.del(`channels/${id}/threads/${pid}`), fs.merge(`channels/${id}/posts/${pid}`, { cmt_n: 0, cmt_faces: [] })]);
  return json({ ok: true });
}

/** Owner: stop (or allow again) comments on one post. Those already written stay. */
async function commentsClose(b, who, env) {
  const fs = await firestore(env);
  const id = channelId(b.channel);
  // Stopping / allowing a post's comments: the owner only, whatever rights an admin has.
  await ownedChannel(fs, id, who.uid);
  const pid = Number(b.post);
  const post = await fs.get(`channels/${id}/posts/${pid}`);
  if (!post) throw new ApiError(404, "not_found");
  if (!post.data.cmt_on) throw new ApiError(403, "discuss_off");
  await threadChange(fs, id, pid, (d) => { d.closed = !!b.on; });
  return json({ closed: !!b.on });
}

/** One reaction per person per comment (the same again takes it away). The channel's reactions only. */
async function commentReact(b, who, env) {
  const fs = await firestore(env);
  const { id, ch } = await discussChannel(fs, b, who);
  const pid = Number(b.post);
  const cid = String(b.id || "");
  const e = String(b.e || "");
  const allowed = rxAllowed(rxSettings(ch.data));
  if (e && !allowed.has(e)) throw new ApiError(400, "bad_reaction");
  if (e && await restricted(fs, id, who.uid)) throw new ApiError(403, "restricted");
  let out = null;
  await threadChange(fs, id, pid, (d) => {
    const c = (d.items || []).find((x) => x.id === cid);
    if (!c) throw new ApiError(404, "not_found");
    c.rx = c.rx || {};
    c.ru = c.ru || {};
    const had = c.ru[who.uid] || "";
    if (had) {
      c.rx[had] = Math.max(0, Number(c.rx[had] || 0) - 1);
      if (!c.rx[had]) delete c.rx[had];
      delete c.ru[who.uid];
    }
    if (e && e !== had) {
      if (Object.keys(c.ru).length >= 500) throw new ApiError(409, "too_many");
      c.rx[e] = Number(c.rx[e] || 0) + 1;
      c.ru[who.uid] = e;
    }
    out = cmtOut(c, who.uid);
  });
  return json({ comment: out });
}
