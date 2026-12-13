
/* ---------------- channels ---------------- */

/**
 * What the app gets for a channel. A deleted one ("tombstone") comes back with only its id and
 * removed = "deleted" | "violation", so the people who had it see "Deleted channel".
 */
function channelOut(id, d, uid) {
  const removed = d.removed || (d.banned ? "violation" : "");
  if (removed) {
    return {
      id: Number(id), title: "", about: "", username: "", is_public: true, invite: "", subscribers: 0,
      verified: false, owned: false, official: false, removed, created_at: 0, photo: "", last_text: "", last_at: 0, last_pid: 0,
    };
  }
  const official = Number(id) === OFFICIAL_ID;
  return {
    id: Number(id), title: d.title, about: d.about || "", username: official ? OFFICIAL_USERNAME : d.username || "",
    // v36: the owner's own profile ID (the same number as on their profile); none for the Passkal channel.
    owner_pid: official ? "" : String(d.owner_pid || ""),
    is_public: !!d.is_public, invite: d.is_public ? "" : (d.owner_uid === uid ? d.invite || "" : ""),
    subscribers: official ? 0 : Number(d.subscribers || 0), verified: official || !!d.verified,
    owned: !official && d.owner_uid === uid, official, removed: "",
    ...(!official && d.owner_uid !== uid && adminsOf(d)[uid] ? { perms: cleanPerms(adminsOf(d)[uid].p) } : {}),
    ...(!official && d.owner_uid === uid ? { interest: d.interest || "" } : {}),
    created_at: Math.floor(new Date(d.created_at).getTime() / 1000) || 0,
    photo: d.photo_key || "", photos: Array.isArray(d.photos) ? d.photos.map(String).slice(0, CHANNEL_EXTRA_PHOTOS) : [],
    last_text: d.last_text || "", last_at: Number(d.last_at || 0),
    last_pid: lastPidOf(d), rev: Number(d.rev || 0), ...rxSettings(d), ...channelExtras(d, uid),
  };
}

/** Newest post number (kept up to date when posts are deleted; older channels: from next_post). */
function lastPidOf(d) {
  return d.last_pid != null ? Math.max(0, Number(d.last_pid)) : Math.max(0, Number(d.next_post || 1) - 1);
}

/**
 * The code at the end of a private channel's link. New links look like passkal/+AbC123…;
 * older ones (passkal.com/+…, https://passkal.com/+…) still work.
 */
function inviteCode(link) {
  const m = /\+([A-Za-z0-9]{8,32})$/.exec(String(link || "").trim());
  return m ? m[1] : "";
}

/** Writes that move a private channel's invite code. */
function inviteSwap(fs, oldLink, newLink, id) {
  const a = inviteCode(oldLink), b = inviteCode(newLink);
  const w = [];
  if (a === b) return w;
  if (b) w.push(fs.create(`invites/${b}`, { channel: id }));
  if (a) w.push(fs.del(`invites/${a}`));
  return w;
}

function channelFields(b) {
  const title = cleanName(b.title, false, TITLE_MAX);
  if (!title) throw new ApiError(400, "bad_title");
  const about = cleanText(b.about, ABOUT_MAX);
  if (about === null) throw new ApiError(400, "bad_text");
  const isPublic = b.is_public !== false;
  const username = isPublic ? String(b.username || "") : "";
  if (isPublic && (!username || usernameProblem(username) || isReserved(username.toLowerCase()))) {
    throw new ApiError(400, "username_taken");
  }
  const invite = isPublic ? "" : String(b.invite || "").slice(0, 80);
  if (!isPublic && !inviteCode(invite)) throw new ApiError(400, "bad_invite");
  const words = tokens(`${title} ${about} ${username.replace(/_/g, " ")}`);
  return { title, about, username, is_public: isPublic, invite, terms: termsOf(words, username), tags: tagsOf(words) };
}

function firstPost(b, current) {
  const n = Number(b.first_post);
  return Number.isSafeInteger(n) && n > current && n < 10000000 ? n : current;
}

function channelId(v) {
  const id = Number(v);
  if (!Number.isSafeInteger(id) || id < 1e9 || id > 9e15) throw new ApiError(400, "bad_id");
  return id;
}

let officialCache = { at: 0, doc: null };

/** v36: the Passkal channel's @username (reserved: every name ending in "passkal" is taken for anyone else). */
const OFFICIAL_USERNAME = "ThePsskal";

/** Once: the Passkal channel gets its @username (search, links /c/ThePasskal). */
async function officialUsername(env, fs) {
  if ((await env.LIMITS.get("off_user")) === OFFICIAL_USERNAME) return 0;
  const d = await fs.get(`channels/${OFFICIAL_ID}`);
  if (!d) return 0;
  await fs.commit([
    fs.set(`usernames/${OFFICIAL_USERNAME.toLowerCase()}`, { kind: "channel", owner: OFFICIAL_ID, by: ADMIN_UID }),
    fs.merge(`channels/${OFFICIAL_ID}`, { username: OFFICIAL_USERNAME }, null, { rev: 1 }),
  ]);
  await env.LIMITS.put("off_user", OFFICIAL_USERNAME);
  officialCache.at = 0;
  return 1;
}

/**
 * v36: the channel's owner ID = the owner's profile ID. Kept on the channel (new channels get it when they are
 * made); an older channel gets it the first time someone asks. Anyone who may read the channel may see it.
 */
async function channelOwnerId(b, who, env) {
  const id = channelId(b.id);
  const fs = await firestore(env);
  const ch = await readable(fs, id, who.uid);
  if (id === OFFICIAL_ID || ch.data.official) return json({ pid: "" });
  if (ch.data.owner_pid) return json({ pid: String(ch.data.owner_pid) });
  const acc = await fs.get(`accounts/${ch.data.owner_uid}`);
  const pid = acc ? await pidEnsure(fs, ch.data.owner_uid, acc) : "";
  if (pid) await fs.commit([fs.merge(`channels/${id}`, { owner_pid: String(pid) })]).catch(() => {});
  return json({ pid: String(pid || "") });
}

async function officialDoc(fs, fresh = false) {
  if (!fresh && Date.now() - officialCache.at < 30000) return officialCache.doc;
  const d = await fs.get(`channels/${OFFICIAL_ID}`);
  officialCache = { at: Date.now(), doc: d };
  return d;
}

async function channelsMine(who, env, ctx) {
  const fs = await firestore(env);
  const [subs, official] = await Promise.all([
    fs.query("subscriptions", { field: "uid", op: "EQUAL", value: who.uid }, 300),
    officialDoc(fs),
  ]);
  const ids = subs.map((d) => String(d.data.channel));
  const docs = await fs.batchGet(ids.map((id) => `channels/${id}`));
  const list = [];
  docs.forEach((d, i) => { if (d && Number(ids[i]) !== OFFICIAL_ID) list.push(channelOut(ids[i], d.data, who.uid)); });
  // The Passkal channel: everyone has it, nobody has to join it.
  if (official && !official.data.removed) list.unshift(channelOut(OFFICIAL_ID, official.data, who.uid));
  // Channels from before the chat list followed deletes: put their newest post right (in the background).
  const old = [];
  docs.forEach((d, i) => { if (d && !d.data.removed && d.data.last_pid == null) old.push(Number(ids[i])); });
  if (official && !official.data.removed && official.data.last_pid == null) old.push(OFFICIAL_ID);
  if (old.length && ctx) later(ctx, fixLast(env, [...new Set(old)].slice(0, 5)));
  return json({ channels: list });
}

/** One-time repair: the newest post that really exists (a deleted one stayed in the list before). */
async function fixLast(env, ids) {
  const fs = await firestore(env);
  for (const id of ids) {
    const ch = await fs.get(`channels/${id}`);
    if (!ch || ch.data.removed || ch.data.last_pid != null) continue;
    const top = (await fs.query("posts", null, 1, { parent: `channels/${id}`, orderBy: "pid", desc: true }))[0];
    const f = top
      ? { last_pid: Number(top.id), last_text: lastTextOf(top.data.text, top.data.ents, top.data.media), last_at: Number(top.data.date || 0) }
      : { last_pid: 0, last_text: "", last_at: 0 };
    try {
      await fs.commit([fs.merge(`channels/${id}`, f, { updateTime: ch.updateTime }, { rev: 1 })]);
    } catch (e) {
      if (!(e instanceof ApiError)) throw e; // someone posted at that moment: their post already set it right
    }
  }
}

async function channelCreate(b, who, env) {
  const id = channelId(b.id);
  if (id === OFFICIAL_ID) throw new ApiError(409, "busy");
  const f = channelFields(b);
  const fs = await firestore(env);
  const acc = await fs.get(`accounts/${who.uid}`);
  if (!acc) throw new ApiError(404, "not_found");
  const count = Number(acc.data.channels_count || 0);
  if (count >= CHANNELS_PER_ACCOUNT) throw new ApiError(403, "channel_limit");
  const now = new Date();
  f.photo_key = await ownPicture(fs, b.photo, who.uid, true);
  const writes = [
    fs.create(`channels/${id}`, { ...f, owner_uid: who.uid, owner_pid: String(acc.data.pid || ""), subscribers: 1, verified: false, created_at: now, next_post: firstPost(b, 1), mv: 1 }),
    ...inviteSwap(fs, "", f.invite, id),
    fs.create(`subscriptions/${who.uid}_${id}`, { uid: who.uid, channel: id, joined_at: now }),
    fs.set(`channels/${id}/members/${who.uid}`, { uid: who.uid, joined_at: now }),
    fs.merge(`accounts/${who.uid}`, { channels_count: count + 1 }, { updateTime: acc.updateTime }),
  ];
  if (f.username) writes.push(fs.create(`usernames/${f.username.toLowerCase()}`, { kind: "channel", owner: id, by: who.uid }));
  await commitOr(fs, writes, f.username ? "username_taken" : "busy");
  await registryAdd(fs, id, f, who.uid, now);
  return json({ channel: channelOut(id, { ...f, owner_uid: who.uid, owner_pid: String(acc.data.pid || ""), subscribers: 1, created_at: now }, who.uid) });
}

async function ownedChannel(fs, id, uid) {
  const ch = await fs.get(`channels/${id}`);
  if (!ch || ch.data.removed) throw new ApiError(404, "not_found");
  if (ch.data.banned) throw new ApiError(410, "removed_violation");
  if (ch.data.owner_uid !== uid) throw new ApiError(403, "not_owner");
  return ch;
}

const CHANNEL_EXTRA_PHOTOS = 9;

/**
 * The channel's other pictures (up to 9, so 10 with the main one): shown one after another on its page.
 * Each must be the owner's own uploaded picture (no GIF). Removed ones are deleted from storage.
 */
async function channelPhotos(b, who, env) {
  const id = channelId(b.id);
  const list = Array.isArray(b.photos) ? b.photos.map(String) : null;
  if (!list || list.length > CHANNEL_EXTRA_PHOTOS || new Set(list).size !== list.length || list.some((x) => !/^m[A-Za-z0-9]{31}$/.test(x))) throw new ApiError(400, "bad_media");
  const fs = await firestore(env);
  const ch = await staffChannel(fs, id, who.uid, "info");
  const old = Array.isArray(ch.data.photos) ? ch.data.photos.map(String) : [];
  const fresh = list.filter((x) => !old.includes(x));
  const docs = await fs.batchGet(fresh.map((x) => `uploads/${x}`));
  docs.forEach((d) => {
    if (!d || d.data.uid !== who.uid || d.data.kind !== "avatar" || d.data.mime === "image/gif") throw new ApiError(400, "bad_media");
  });
  await fs.commit([fs.merge(`channels/${id}`, { photos: list }, { updateTime: ch.updateTime })]);
  const gone = old.filter((x) => !list.includes(x) && x !== ch.data.photo_key);
  if (gone.length) await dropMedia(env, fs, gone);
  return json({ channel: channelOut(id, { ...ch.data, photos: list }, who.uid) });
}

async function channelUpdate(b, who, env) {
  const id = channelId(b.id);
  const fs = await firestore(env);
  const ch = await staffChannel(fs, id, who.uid, "info");
  // An admin changes the name, description and picture; the link and the type stay the owner's.
  const owner = ch.data.owner_uid === who.uid;
  const f = channelFields(owner ? b : { ...b, is_public: !!ch.data.is_public, username: ch.data.username || "", invite: ch.data.invite || "" });
  f.photo_key = b.photo === ch.data.photo_key ? String(ch.data.photo_key || "") : await ownPicture(fs, b.photo, who.uid, true);
  const writes = usernameSwap(fs, ch.data.username || "", f.username, { kind: "channel", owner: id, by: who.uid });
  writes.push(...inviteSwap(fs, ch.data.invite || "", f.invite, id));
  // Post numbers continue after the ones already on the owner's phone.
  const next = firstPost(b, Number(ch.data.next_post || 1));
  if (next > Number(ch.data.next_post || 1)) f.next_post = next;
  if (f.is_public) f.approve = false;
  writes.push(fs.merge(`channels/${id}`, f, { updateTime: ch.updateTime }));
  await commitOr(fs, writes, "username_taken");
  if (ch.data.photo_key && ch.data.photo_key !== f.photo_key) await dropMedia(env, fs, [ch.data.photo_key]);
  return json({ channel: channelOut(id, { ...ch.data, ...f }, who.uid) });
}

/**
 * Only the owner can delete a channel, and it goes for good: everyone who had it sees "Deleted
 * channel" at once; its posts, pictures, name and invite link are wiped right after.
 */
async function channelDelete(b, who, env, ctx) {
  const id = channelId(b.id);
  const fs = await firestore(env);
  const ch = await ownedChannel(fs, id, who.uid);
  const acc = await fs.get(`accounts/${who.uid}`);
  const writes = tombWrites(fs, id, ch, "deleted", "free");
  if (acc) writes.push(fs.merge(`accounts/${who.uid}`, { channels_count: Math.max(0, Number(acc.data.channels_count || 1) - 1) }));
  await fs.commit(writes);
  later(ctx, runJobs(env, null, 30));
  return json({ ok: true });
}

/**
 * A channel becomes a tombstone (only its id, the kind of removal and when). Its name is freed
 * ("free") or kept from everyone forever ("ban"); a cleaning job wipes posts and pictures.
 */
function tombWrites(fs, id, ch, kind, nameRule) {
  const d = ch.data;
  const now = new Date();
  const w = [
    fs.set(`channels/${id}`, { removed: kind, removed_at: now, owner_uid: d.owner_uid || "", subscribers: Number(d.subscribers || 0) }),
    fs.set(`jobs/c_${id}`, { kind: "channel", channel: Number(id), photo_key: d.photo_key || "", photos: Array.isArray(d.photos) ? d.photos : [], created_at: now }),
  ];
  if (d.owner_uid) w.push(fs.del(`subscriptions/${d.owner_uid}_${id}`));
  if (d.username) {
    const lower = String(d.username).toLowerCase();
    w.push(nameRule === "ban" ? fs.set(`usernames/${lower}`, { kind: "banned", at: now }) : fs.del(`usernames/${lower}`));
  }
  if (inviteCode(d.invite)) w.push(fs.del(`invites/${inviteCode(d.invite)}`));
  return w;
}

async function channelJoin(b, who, env, join, ctx) {
  const id = channelId(b.id);
  if (id === OFFICIAL_ID) return json({ ok: true, subscribers: 0 }); // everyone has it; it can't be left
  const fs = await firestore(env);
  const ch = await fs.get(`channels/${id}`);
  if (!ch) throw new ApiError(404, "not_found");
  const sub = `subscriptions/${who.uid}_${id}`;
  // A deleted channel: "remove from my list" just drops your copy.
  if (ch.data.removed) {
    if (join) throw new ApiError(410, `removed_${ch.data.removed}`);
    await fs.commit([fs.del(sub)]);
    return json({ ok: true, subscribers: 0 });
  }
  if (ch.data.banned) {
    if (join) throw new ApiError(410, "removed_violation");
    await fs.commit([fs.del(sub)]);
    return json({ ok: true, subscribers: 0 });
  }
  if (ch.data.owner_uid === who.uid) return json({ ok: true, subscribers: Number(ch.data.subscribers || 0) });
  if (join) {
    // Banned by the owner: no way back in until they lift it.
    if (kickedFrom(ch, who.uid)) throw bannedError(ch);
    if (Number(ch.data.subscribers || 0) >= CHANNEL_MEMBERS_MAX) throw new ApiError(403, "channel_full");
    const now = new Date();
    if (!ch.data.is_public) {
      // Private channels: only by a link that still works; with "approve" on, a request is filed instead.
      if (await fs.get(sub)) return json({ ok: true, subscribers: Number(ch.data.subscribers || 0) });
      const r = await privateJoin(fs, b, who, id, ch, now);
      if (r.requested) return json({ ok: true, requested: true, subscribers: Number(ch.data.subscribers || 0) });
      await commitOr(fs, r.writes, "busy");
    } else {
      await commitOr(fs, [
        fs.create(sub, { uid: who.uid, channel: id, joined_at: now }), fs.increment(`channels/${id}`, "subscribers", 1),
        fs.set(`channels/${id}/members/${who.uid}`, { uid: who.uid, joined_at: now }),
      ], "already");
    }
  } else {
    await commitOr(fs, [fs.del(sub, { exists: true }), fs.increment(`channels/${id}`, "subscribers", -1), fs.del(`channels/${id}/members/${who.uid}`)], "not_joined");
    // An admin who leaves stops being an admin.
    if (adminsOf(ch.data)[who.uid]) await adminDrop(fs, id, who.uid, "left", who.uid);
  }
  later(ctx, pushFollow(env, who.uid, id, join));
  // v35: the welcome message goes only to the person who just joined (shown on the phone for 3 minutes, never posted).
  return json({ ok: true, subscribers: Math.max(0, Number(ch.data.subscribers || 0) + (join ? 1 : -1)), ...(join && ch.data.welcome ? { welcome: String(ch.data.welcome) } : {}) });
}

/* ---------------- search ---------------- */

async function search(b, who, env) {
  const q = norm(String(b.q || "").slice(0, SEARCH_MAX));
  if (q.replace(/[@\s]/g, "").length < 2) return json({ channels: [] });
  const fs = await firestore(env);
  const qTokens = tokens(q);
  const qUser = q.replace(/^@/, "").replace(/\s/g, "");
  const found = new Map();
  const add = (docs) => docs.forEach((d) => { if (d && d.data.is_public && !d.data.removed && !d.data.banned) found.set(d.id, d.data); });
  const groups = groupsOf(qTokens);
  const cached = searchCache.get(q);
  if (cached && Date.now() - cached.at < 15000) {
    cached.docs.forEach((d) => found.set(d.id, d.data));
  } else {
    // All at the same time: exact @username, the starts of the 3 longest words (and of each word minus its
    // last letter, for a typo at the end), and the word book.
    const longWords = [...new Set(qTokens)].sort((a, b2) => b2.length - a.length).slice(0, 3);
    const longest = longWords[0];
    const byUser = /^[a-z][a-z0-9_]{4,14}$/.test(qUser) ? (async () => {
      const u = await fs.get(`usernames/${qUser}`);
      if (!u || u.data.kind !== "channel") return [];
      const ch = await fs.get(`channels/${u.data.owner}`);
      return ch ? [{ ...ch, id: String(u.data.owner) }] : [];
    })() : Promise.resolve([]);
    const starts = new Set();
    for (const w of longWords) {
      starts.add(w.slice(0, 10));
      if (w.length >= 4) starts.add(w.slice(0, Math.min(10, w.length - 1)));
    }
    const byWord = starts.size
      ? Promise.all([...starts].slice(0, 5).map((t) => fs.query("channels", { field: "terms", op: "ARRAY_CONTAINS", value: t }, 40))).then((r) => r.flat())
      : Promise.resolve([]);
    const byGroup = groups.length ? fs.query("channels", { field: "tags", op: "ARRAY_CONTAINS_ANY", value: groups.slice(0, 10) }, 50) : Promise.resolve([]);
    for (const docs of await Promise.all([byUser, byWord, byGroup])) add(docs);
    if (searchCache.size > 500) searchCache.clear();
    searchCache.set(q, { at: Date.now(), docs: [...found].map(([id, data]) => ({ id, data })) });
  }

  const extra = new Set(groups.flatMap((g) => DICT[g].flatMap((w) => tokens(w))));
  const scored = [];
  for (const [id, d] of found) {
    const title = norm(d.title), user = String(d.username || "").toLowerCase(), about = norm(d.about || "");
    const titleWords = tokens(d.title);
    const words = tokens(`${d.title} ${d.about || ""} ${user.replace(/_/g, " ")}`);
    // How many of the typed words this channel has (whole word > word start > a near miss / typo).
    const hit = (list) => qTokens.reduce((n, t) => n + (list.includes(t) ? 1 : list.some((w) => w.startsWith(t)) ? 0.8 : list.some((w) => near(w, t)) ? 0.5 : 0), 0);
    const inTitle = qTokens.length ? hit(titleWords) / qTokens.length : 0;
    const inAll = qTokens.length ? hit(words) / qTokens.length : 0;
    let s = 0;
    if (user && user === qUser) s = 1000;
    else if (user && qUser.length >= 2 && user.startsWith(qUser)) s = 500;
    else if (title === q) s = 400;
    else if (title.startsWith(q)) s = 300;
    else if (title.includes(q)) s = 200;
    else if (inTitle >= 1) s = 170;
    else if (inAll >= 1) s = 150;
    else if (inTitle >= 0.5) s = 100 + 40 * inTitle;
    else if (about.includes(q)) s = 60;
    else if (inAll >= 0.5) s = 50 + 20 * inAll;
    else if (words.some((w) => extra.has(w))) s = 40;
    else if ((d.tags || []).some((t) => groups.includes(t))) s = 30;
    if (s > 0) {
      const subs = Math.log10(1 + Math.max(0, Number(d.subscribers || 0)));
      scored.push({ s: s + Math.min(9, subs * 1.5) + (d.verified ? 5 : 0), c: channelOut(id, d, who.uid) });
    }
  }
  scored.sort((a, b2) => b2.s - a.s);
  return json({ channels: scored.slice(0, 30).map((x) => x.c) });
}

const searchCache = new Map();

/** Same as the app's SearchNorm: lower case, Arabic letters unified, no diacritics, only letters/digits. */
function norm(text) {
  let out = "";
  for (const c of String(text).slice(0, 200).toLowerCase()) {
    if (/[ً-ْٰـ]/.test(c)) continue;
    if ("أإآٱ".includes(c)) out += "ا";
    else if (c === "ة") out += "ه";
    else if (c === "ى" || c === "ئ") out += "ي";
    else if (c === "ؤ") out += "و";
    else out += /[\p{L}\p{N}_@]/u.test(c) ? c : " ";
  }
  return out.trim().replace(/\s+/g, " ");
}

/** A typo away: one letter changed, added, dropped or two swapped (words of 4+ letters; 7+ may have two). */
function near(a, b) {
  if (b.length < 4 || Math.abs(a.length - b.length) > 2) return false;
  const max = b.length >= 7 ? 2 : 1;
  const w = a.length >= b.length + 1 && a.startsWith(b.slice(0, Math.max(2, b.length - 2))) ? a.slice(0, b.length) : a;
  const n = w.length, m = b.length;
  let prev2 = null, prev = Array.from({ length: m + 1 }, (_, j) => j);
  for (let i = 1; i <= n; i++) {
    const cur = [i];
    let best = i;
    for (let j = 1; j <= m; j++) {
      const c = w[i - 1] === b[j - 1] ? 0 : 1;
      let v = Math.min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + c);
      if (prev2 && i > 1 && j > 1 && w[i - 1] === b[j - 2] && w[i - 2] === b[j - 1]) v = Math.min(v, prev2[j - 2] + 1);
      cur.push(v);
      if (v < best) best = v;
    }
    if (best > max) return false;
    prev2 = prev;
    prev = cur;
  }
  return prev[m] <= max;
}

function tokens(text) {
  const out = [];
  for (const w of norm(text).split(" ")) {
    const t = w.replace(/^[@_]+|[@_]+$/g, "");
    if (!t) continue;
    out.push(t);
    if (t.length > 4 && t.startsWith("ال")) out.push(t.slice(2));
    // "والأخبار", "بالعراق", "للرياضة" → also "اخبار", "عراق", "رياضه".
    if (t.length > 5 && /^(وال|بال|فال|كال)/.test(t)) out.push(t.slice(3));
    else if (t.length > 4 && t.startsWith("لل")) out.push(t.slice(2));
  }
  return out;
}

/** Every word start (2 to 10 letters) + the username's starts: what a search can match on. */
function termsOf(words, username) {
  const set = new Set();
  const all = [...words, ...(username ? [username.toLowerCase()] : [])];
  for (const w of all) for (let n = 2; n <= Math.min(10, w.length); n++) set.add(w.slice(0, n));
  return [...set].slice(0, 200);
}

/** Word-book groups the words belong to (a word of 3+ letters may be typed half). */
function groupsOf(words) {
  const out = [];
  for (const [g, list] of Object.entries(DICT_TOKENS())) {
    if (words.some((t) => list.has(t) || (t.length >= 3 && [...list].some((w) => w.startsWith(t))))) out.push(g);
  }
  return out;
}

function tagsOf(words) {
  const out = [];
  for (const [g, list] of Object.entries(DICT_TOKENS())) {
    if (words.some((w) => w.length >= 3 && [...list].some((d) => w === d || (d.length >= 4 && w.startsWith(d))))) out.push(g);
  }
  return out;
}

let dictTokens = null;
function DICT_TOKENS() {
  if (!dictTokens) {
    dictTokens = {};
    for (const [g, words] of Object.entries(DICT)) dictTokens[g] = new Set(words.flatMap((w) => tokens(w)));
  }
  return dictTokens;
}

/* ---------------- who may read a channel ---------------- */

async function readable(fs, id, uid) {
  const ch = await fs.get(`channels/${id}`);
  if (!ch) throw new ApiError(404, "not_found");
  if (ch.data.removed) throw new ApiError(410, `removed_${ch.data.removed}`);
  if (ch.data.banned) throw new ApiError(410, "removed_violation");
  if (kickedFrom(ch, uid)) throw bannedError(ch);
  if (ch.data.is_public || ch.data.owner_uid === uid) return ch;
  if (!(await fs.get(`subscriptions/${uid}_${id}`))) throw new ApiError(403, "private");
  return ch;
}

/* ---------------- posts ---------------- */

function postOut(id, d, allowed) {
  const rx = {};
  if (allowed) for (const k of Object.keys(d)) {
    if (k.startsWith("rx_") && k !== "rx_mode" && k !== "rx_list" && allowed.has(k.slice(3)) && Number(d[k]) > 0) rx[k.slice(3)] = Number(d[k]);
  }
  return {
    id: Number(id), text: d.text || "", date: Number(d.date || 0), edited: !!d.edited, rx,
    views: Number(d.views || 0), media: d.media || null, ents: Array.isArray(d.ents) ? d.ents : [],
    ...(Array.isArray(d.album) && d.album.length > 1 ? { album: d.album } : {}),
    ...(d.call ? { call: d.call } : {}),
  };
}

/**
 * Formatting inside a message: bold (b), spoiler (s) and links (l). Positions count UTF-16 units
 * (the same as Kotlin / JavaScript strings). Links: https only, 30 characters at most, never
 * overlapping another link. Anything else is refused.
 */
function cleanEnts(v, text) {
  if (v == null) return [];
  if (!Array.isArray(v) || v.length > ENTS_MAX) throw new ApiError(400, "bad_format");
  const out = [];
  const links = [];
  const emojis = [];
  for (const e of v) {
    if (!e || typeof e !== "object") throw new ApiError(400, "bad_format");
    const t = String(e.t || ""), o = Number(e.o), n = Number(e.n);
    // b bold · i italic · u underline · x crossed out · c code · p code block · q quote · s spoiler · l link · e emoji
    if (!["b", "i", "u", "x", "c", "p", "q", "s", "l", "e"].includes(t) || !Number.isSafeInteger(o) || !Number.isSafeInteger(n) || o < 0 || n < 1 || o + n > text.length) {
      throw new ApiError(400, "bad_format");
    }
    const x = { t, o, n };
    // A code block may say its language (only a short name, for the colours).
    if (t === "p" && e.g != null) {
      const g = String(e.g).toLowerCase();
      if (!/^[a-z0-9+#.-]{1,16}$/.test(g)) throw new ApiError(400, "bad_format");
      x.g = g;
    }
    if (t === "e") {
      // An animated emoji sits on a short stand-in emoji; two never overlap.
      const i = String(e.i || "");
      if (!PK_IDS.includes(i) || n > 16 || emojis.some((m) => o < m.o + m.n && m.o < o + n)) throw new ApiError(400, "bad_format");
      x.i = i;
      emojis.push(x);
    }
    if (t === "l") {
      const u = String(e.u || "");
      if (!safeLink(u, LINK_MAX)) throw new ApiError(400, "bad_link");
      if (links.some((l) => o < l.o + l.n && l.o < o + n)) throw new ApiError(400, "bad_format");
      x.u = u;
      links.push(x);
    }
    out.push(x);
  }
  return out;
}

/** The chat-list preview never shows hidden (spoiler) words: they become ▒. */
function maskSpoilers(text, ents) {
  const sp = (ents || []).filter((e) => e.t === "s");
  if (!sp.length) return text;
  const c = text.split("");
  for (const e of sp) for (let i = e.o; i < e.o + e.n && i < c.length; i++) if (!/\s/.test(c[i])) c[i] = "▒";
  return c.join("");
}

/** https://… only: no spaces, quotes or angle brackets, a real host with a dot, [max] characters at most. */
function safeLink(u, max) {
  if (typeof u !== "string" || u.length > max || !/^https:\/\/[^\s<>"'`\\]+$/.test(u)) return false;
  try {
    const p = new URL(u);
    return p.protocol === "https:" && /\./.test(p.hostname) && !p.username && !p.password;
  } catch {
    return false;
  }
}

/**
 * v36: many channels in one request (the app's warm-up when it opens): each one answered exactly as
 * /v1/posts/list would (a channel that didn't change costs one read). 15 at most per request.
 */
async function postsBatch(b, who, env) {
  const items = Array.isArray(b.items) ? b.items.slice(0, 15) : [];
  const results = await Promise.all(items.map(async (it) => {
    const channel = Number(it && it.channel);
    try {
      const q = { channel };
      if (it.rev != null) q.rev = Number(it.rev);
      const r = await postsList(q, who, env);
      const d = await r.json();
      return { channel, status: r.status, data: d };
    } catch (e) {
      if (e instanceof ApiError) return { channel, status: e.status, data: { error: e.code, ...(e.extra || {}) } };
      return { channel, status: 500, data: { error: "server" } };
    }
  }));
  return json({ results });
}

async function postsList(b, who, env) {
  const id = channelId(b.channel);
  const fs = await firestore(env);
  const ch = await readable(fs, id, who.uid);
  const before = Number(b.before || 0);
  // Nothing new since the app's copy (same version of the channel): one read, nothing sent back.
  if (!before && b.rev != null && Number(b.rev) === Number(ch.data.rev || 0)) return json({ same: true, rev: Number(ch.data.rev || 0) });
  const [posts, my] = await Promise.all([
    fs.query("posts", before > 0 ? { field: "pid", op: "LESS_THAN", value: before } : null, POSTS_PAGE,
      { parent: `channels/${id}`, orderBy: "pid", desc: true }),
    fs.get(`myrx/${who.uid}_${id}`),
  ]);
  const set = rxSettings(ch.data);
  const allowed = rxAllowed(set);
  const mine = {};
  const talk = !!ch.data.discuss;
  const out = posts.map((p) => {
    const o = postOut(p.id, p.data, allowed);
    // Comments on for this post: how many, and the last three faces.
    if (p.data.cmt_on) {
      o.cmt = Number(p.data.cmt_n || 0);
      o.faces = Array.isArray(p.data.cmt_faces) ? p.data.cmt_faces.slice(0, 3) : [];
    }
    const m = my && my.data[`p${p.id}`];
    if (m && allowed.has(m)) mine[o.id] = m;
    return o;
  });
  // Pinned posts (up to 3, newest pin first): sent with the first page, even when they are older.
  let pins = [];
  const pinIds = pinsOf(ch.data);
  if (!before && pinIds.length) {
    const docs = await fs.batchGet(pinIds.map((x) => `channels/${id}/posts/${x}`));
    pins = docs.filter(Boolean).map((d) => postOut(d.id, d.data, allowed));
  }
  return json({ posts: out, more: posts.length === POSTS_PAGE, mine, rev: Number(ch.data.rev || 0), pins, discuss: talk, ...set });
}

const PINS_MAX = 3;
function pinsOf(d) {
  return Array.isArray(d.pins) ? d.pins.map(Number).filter((x) => Number.isInteger(x) && x > 0).slice(0, PINS_MAX) : [];
}

/** The owner pins a post on top of the channel (3 at most), or unpins it. */
async function postPin(b, who, env) {
  const id = channelId(b.channel);
  const pid = Number(b.id);
  if (!Number.isInteger(pid) || pid <= 0) throw new ApiError(400, "bad_id");
  const fs = await firestore(env);
  const ch = await staffChannel(fs, id, who.uid, "pin");
  let pins = pinsOf(ch.data).filter((x) => x !== pid);
  if (b.on) {
    const post = await fs.get(`channels/${id}/posts/${pid}`);
    if (!post) throw new ApiError(404, "not_found");
    if (pins.length >= PINS_MAX) throw new ApiError(409, "pins_full");
    pins = [pid, ...pins];
  }
  await fs.commit([fs.merge(`channels/${id}`, { pins }, { updateTime: ch.updateTime }, { rev: 1 })]);
  return json({ pins });
}

async function postCreate(b, who, env, ctx) {
  const id = channelId(b.channel);
  const text = cleanText(b.text, MESSAGE_MAX);
  if (text === null) throw new ApiError(400, "bad_text");
  const ents = cleanEnts(b.ents, text);
  const fs = await firestore(env);
  const ch = await staffChannel(fs, id, who.uid, "post");
  let mediaDoc = null;
  // An album: 2 to 10 pictures / videos in one post (8 photos and 2 videos at most).
  let album = null;
  if (Array.isArray(b.album)) {
    if (b.album.length < 2 || b.album.length > ALBUM_MAX) throw new ApiError(400, "bad_media");
    const ids = b.album.map((x) => mediaIdOf(x && x.id));
    if (ids.some((x) => !x) || new Set(ids).size !== ids.length) throw new ApiError(400, "bad_media");
    const docs = await fs.batchGet(ids.map((x) => `uploads/${x}`));
    let photos = 0, videos = 0;
    docs.forEach((d) => {
      if (!d || d.data.uid !== who.uid || d.data.used) throw new ApiError(400, "bad_media");
      if (d.data.kind === "photo") photos++;
      else if (d.data.kind === "video" && d.data.ready) videos++;
      else throw new ApiError(400, "bad_media");
    });
    if (photos > ALBUM_PHOTOS || videos > ALBUM_VIDEOS) throw new ApiError(400, "album_too_big");
    album = docs.map((d, i) => ({ doc: d, id: b.album[i].id, thumb: b.album[i].thumb }));
  } else if (b.media && b.media.id) {
    mediaDoc = await fs.get(`uploads/${mediaIdOf(b.media.id)}`);
    if (!mediaDoc || mediaDoc.data.uid !== who.uid || mediaDoc.data.used || !["photo", "file", "voice", "video"].includes(mediaDoc.data.kind) || (mediaDoc.data.kind === "video" && !mediaDoc.data.ready) || mediaDoc.data.ready === false) {
      throw new ApiError(400, "bad_media");
    }
  }
  // v36: two posts in one channel at the same instant: the one that lost the race reads the channel again
  // and takes the next number itself (up to 4 tries, short random waits), instead of sending "busy" back.
  let post = null;
  let chNow = ch;
  for (let i = 0; ; i++) {
    try {
      post = await writePost(fs, id, chNow, { text, ents, mediaDoc, mediaId: b.media && b.media.id, thumb: b.media && b.media.thumb, date: b.date, by: who.uid, album });
      break;
    } catch (e) {
      if (!(e instanceof ApiError && e.code === "busy") || i >= 3) throw e;
      await new Promise((r) => setTimeout(r, 40 + Math.floor(Math.random() * 120) * (i + 1)));
      chNow = await fs.get(`channels/${id}`);
      if (!chNow || chNow.data.removed) throw new ApiError(404, "not_found");
    }
  }
  later(ctx, tagIndex(fs, id, ch.data, text));
  // Old posts brought in with their own date (moving a channel) don't ring anyone's phone.
  // v35: a silent post (🔕) reaches everyone without ringing any phone.
  if (post.date >= Math.floor(Date.now() / 1000) - 120 && !b.silent) later(ctx, pushPost(env, id, ch.data.title, text, ents, post.media));
  return json({ post });
}

/** One new post (also the dashboard's posts in the Passkal channel). */
async function writePost(fs, id, ch, { text, ents, mediaDoc, mediaId, thumb, date, by, call, album }) {
  const one = (doc, mid, th) => {
    const t = String(th || "");
    if (t.length > 4000 || !/^[A-Za-z0-9+/=]*$/.test(t)) throw new ApiError(400, "bad_media");
    const m = doc.data;
    const o = { id: mid, kind: m.kind, name: m.name, size: m.size, mime: m.mime, w: Number(m.w || 0), h: Number(m.h || 0), thumb: t };
    if (m.dur) o.dur = Number(m.dur);
    if (m.wave) o.wave = String(m.wave);
    if (m.apk) o.apk = true;
    if (m.round && m.kind === "video") o.round = true;
    return o;
  };
  let media = null;
  let items = null;
  if (album) {
    items = album.map((x) => one(x.doc, x.id, x.thumb));
    media = items[0];
  } else if (mediaDoc) {
    media = one(mediaDoc, mediaId, thumb);
  }
  if (!text && !media) throw new ApiError(400, "empty");
  const pid = Number(ch.data.next_post || 1);
  const now = Math.floor(Date.now() / 1000);
  // Posts written before the server existed keep their own date (within the last two years).
  const when = Number.isSafeInteger(date) && date <= now && date > now - 63072000 ? date : now;
  const writes = [
    fs.create(`channels/${id}/posts/${pid}`, { pid, text, ents, media, ...(items ? { album: items } : {}), date: when, edited: false, views: 0, by, ...(call ? { call } : {}) }),
    fs.merge(`channels/${id}`, { next_post: pid + 1, last_pid: pid, last_text: lastTextOf(text, ents, media), last_at: Math.max(when, Number(ch.data.last_at || 0)) }, { updateTime: ch.updateTime }, { rev: 1 }),
  ];
  if (mediaDoc) writes.push(fs.merge(`uploads/${mediaIdOf(mediaId)}`, { used: true, channel: id, post: pid }, { updateTime: mediaDoc.updateTime }));
  if (album) album.forEach((x) => writes.push(fs.merge(`uploads/${mediaIdOf(x.id)}`, { used: true, channel: id, post: pid }, { updateTime: x.doc.updateTime })));
  await fs.commit(writes); // two posts at the same moment: one gets "busy" and the app sends it again
  return postOut(pid, { text, ents, media, ...(items ? { album: items } : {}), date: when, edited: false, views: 0, ...(call ? { call } : {}) });
}

async function postEdit(b, who, env) {
  const id = channelId(b.channel);
  const fs = await firestore(env);
  const ch = await staffChannel(fs, id, who.uid, "post").catch(() => staffChannel(fs, id, who.uid, "edit"));
  return json({ post: await editPostDoc(fs, id, b, MESSAGE_MAX, canDo(ch, who.uid, "edit") ? "" : who.uid) });
}

async function editPostDoc(fs, id, b, max, onlyBy = "") {
  const pid = Number(b.id);
  const text = cleanText(b.text, max);
  if (text === null || !Number.isSafeInteger(pid)) throw new ApiError(400, "bad_text");
  const ents = cleanEnts(b.ents, text);
  const p = await fs.get(`channels/${id}/posts/${pid}`);
  if (!p) throw new ApiError(404, "not_found");
  // An admin without "edit others" changes only their own posts.
  if (onlyBy && p.data.by !== onlyBy) throw new ApiError(403, "not_owner");
  if (!text && !p.data.media) throw new ApiError(400, "empty");
  const ch = await fs.get(`channels/${id}`);
  const writes = [fs.merge(`channels/${id}/posts/${pid}`, { text, ents, edited: true }, { updateTime: p.updateTime })];
  // The newest post changed: the chat list shows the new words (on every phone).
  const chFields = ch && pid >= lastPidOf(ch.data) ? { last_text: lastTextOf(text, ents, p.data.media) } : {};
  if (ch) writes.push(fs.merge(`channels/${id}`, chFields, null, { rev: 1 }));
  await fs.commit(writes);
  if (ch) await tagIndex(fs, id, ch.data, text);
  return postOut(pid, { ...p.data, text, ents, edited: true }, rxAllowed(rxSettings(ch ? ch.data : {})));
}

const ALBUM_MAX = 10;
const ALBUM_PHOTOS = 8;
const ALBUM_VIDEOS = 2;

/** Every file a post holds (one, or an album's). */
function mediaIdsOf(d) {
  const out = [];
  if (d.media && d.media.id) out.push(d.media.id);
  if (Array.isArray(d.album)) d.album.forEach((m) => { if (m && m.id && !out.includes(m.id)) out.push(m.id); });
  return out;
}

/** What the chat list shows for a post: its words (hidden text stays hidden), or 🖼 / 📎. */
function lastTextOf(text, ents, media) {
  return maskSpoilers(text || "", ents || []).slice(0, 200) || (media && media.kind === "photo" ? "🖼" : media && media.kind === "voice" ? "🎤" : media && media.kind === "video" ? "🎬" : media ? "📎" : "");
}

async function postDelete(b, who, env) {
  const id = channelId(b.channel);
  const pid = Number(b.id);
  const fs = await firestore(env);
  const ch = await staffChannel(fs, id, who.uid, "post").catch(() => staffChannel(fs, id, who.uid, "del"));
  if (!canDo(ch, who.uid, "del")) {
    const p = await fs.get(`channels/${id}/posts/${pid}`);
    if (p && p.data.by !== who.uid) throw new ApiError(403, "not_owner");
  }
  await deletePostDoc(env, fs, id, pid);
  return json({ ok: true });
}

async function postDeleteMany(b, who, env) {
  const id = channelId(b.channel);
  const ids = Array.isArray(b.ids) ? [...new Set(b.ids.map(Number).filter((n) => Number.isInteger(n) && n > 0))].slice(0, 50) : [];
  if (!ids.length) throw new ApiError(400, "bad_request");
  const fs = await firestore(env);
  const staff = await staffChannel(fs, id, who.uid, "post").catch(() => staffChannel(fs, id, who.uid, "del"));
  const anyPost = canDo(staff, who.uid, "del");
  const docs = await fs.batchGet([...ids.map((pid) => `channels/${id}/posts/${pid}`), `channels/${id}`]);
  const ch = docs.pop();
  const gone = [];
  const media = [];
  docs.forEach((p, i) => {
    if (!p) return;
    if (!anyPost && p.data.by !== who.uid) throw new ApiError(403, "not_owner");
    gone.push(ids[i]);
    mediaIdsOf(p.data).forEach((m) => media.push(m));
  });
  if (!gone.length) return json({ ok: true, deleted: 0 });
  const writes = gone.flatMap((pid) => [fs.del(`channels/${id}/posts/${pid}`), fs.del(`channels/${id}/threads/${pid}`)]);
  docs.forEach((p) => { if (p && gone.includes(Number(p.id)) && POST_LINK_RE.test(String(p.data.link || ""))) writes.push(fs.del(`postlinks/${p.data.link}`)); });
  if (ch && !ch.data.removed) {
    let fields = {};
    if (gone.some((pid) => pid >= lastPidOf(ch.data))) {
      const left = (await fs.query("posts", { field: "pid", op: "LESS_THAN", value: Math.max(...gone) + 1 }, 60,
        { parent: `channels/${id}`, orderBy: "pid", desc: true })).filter((d) => !gone.includes(Number(d.id)));
      const prev = left[0];
      fields = prev
        ? { last_pid: Number(prev.id), last_text: lastTextOf(prev.data.text, prev.data.ents, prev.data.media), last_at: Number(prev.data.date || 0) }
        : { last_pid: 0, last_text: "", last_at: 0 };
    }
    writes.push(fs.merge(`channels/${id}`, fields, null, { rev: 1 }));
  }
  await fs.commit(writes);
  if (media.length) await dropMedia(env, fs, media);
  return json({ ok: true, deleted: gone.length });
}

async function deletePostDoc(env, fs, id, pid) {
  const [p, ch] = await fs.batchGet([`channels/${id}/posts/${pid}`, `channels/${id}`]);
  if (!p) return false;
  const writes = [fs.del(`channels/${id}/posts/${pid}`), fs.del(`channels/${id}/threads/${pid}`)];
  if (POST_LINK_RE.test(String(p.data.link || ""))) writes.push(fs.del(`postlinks/${p.data.link}`));
  if (ch && !ch.data.removed) {
    let fields = {};
    if (pid >= lastPidOf(ch.data)) {
      // The newest post went: the chat list shows the one before it (or nothing), on every phone.
      const prev = (await fs.query("posts", { field: "pid", op: "LESS_THAN", value: pid }, 1,
        { parent: `channels/${id}`, orderBy: "pid", desc: true }))[0];
      fields = prev
        ? { last_pid: Number(prev.id), last_text: lastTextOf(prev.data.text, prev.data.ents, prev.data.media), last_at: Number(prev.data.date || 0) }
        : { last_pid: 0, last_text: "", last_at: 0 };
    }
    writes.push(fs.merge(`channels/${id}`, fields, null, { rev: 1 }));
  }
  await fs.commit(writes);
  const gone = mediaIdsOf(p.data);
  if (gone.length) await dropMedia(env, fs, gone);
  return true;
}

/* ---------------- reactions ---------------- */

/** The channel's choice: all reactions (default), only some, or none. */
function rxSettings(d) {
  const mode = d.rx_mode === "off" || d.rx_mode === "some" ? d.rx_mode : "all";
  const list = mode === "some" && Array.isArray(d.rx_list) ? d.rx_list.filter((c) => RX_CODES.includes(c)).slice(0, RX_SOME_MAX) : [];
  return { rx_mode: mode === "some" && list.length === 0 ? "off" : mode, rx_list: list };
}

function rxAllowed(set) {
  return new Set(set.rx_mode === "all" ? RX_CODES : set.rx_mode === "some" ? set.rx_list : []);
}

/** One reaction per account per post: the same one again takes it away, another one replaces it. */
async function postReact(b, who, env) {
  const id = channelId(b.channel);
  const pid = Number(b.id);
  const e = String(b.e || "");
  if (!Number.isSafeInteger(pid) || pid < 1 || (e && !RX_CODES.includes(e))) throw new ApiError(400, "bad_reaction");
  await limitCount(env, `rx:${who.uid}:${Math.floor(Date.now() / 60000)}`, RX_PER_MINUTE, 60);
  const fs = await firestore(env);
  const ch = await readable(fs, id, who.uid);
  const allowed = rxAllowed(rxSettings(ch.data));
  if (e && !allowed.has(e)) throw new ApiError(403, "reaction_off");
  const [post, my, rst] = await fs.batchGet([`channels/${id}/posts/${pid}`, `myrx/${who.uid}_${id}`, `restricts/${id}_${who.uid}`]);
  if (rst && e) throw new ApiError(403, "restricted");
  if (!post) throw new ApiError(404, "not_found");
  const key = `p${pid}`;
  const prev = my ? String(my.data[key] || "") : "";
  if (prev !== e) {
    const writes = [
      my ? fs.merge(`myrx/${who.uid}_${id}`, { [key]: e }, { updateTime: my.updateTime })
        : fs.create(`myrx/${who.uid}_${id}`, { uid: who.uid, ch: id, [key]: e }),
    ];
    if (prev && Number(post.data[`rx_${prev}`] || 0) > 0) writes.push(fs.increment(`channels/${id}/posts/${pid}`, `rx_${prev}`, -1));
    if (e) writes.push(fs.increment(`channels/${id}/posts/${pid}`, `rx_${e}`, 1));
    await commitOr(fs, writes, "busy"); // two taps at the same moment: the app sends it again
  }
  const now = await fs.get(`channels/${id}/posts/${pid}`);
  return json({ ok: true, mine: e && allowed.has(e) ? e : "", rx: now ? postOut(pid, now.data, allowed).rx : {} });
}

/** Channel owner: all reactions, only some (up to 12, in this order), or none. */
async function channelReactions(b, who, env) {
  const id = channelId(b.id);
  const mode = ["all", "some", "off"].includes(b.mode) ? b.mode : null;
  if (!mode) throw new ApiError(400, "bad_reaction");
  const list = mode === "some" ? [...new Set((Array.isArray(b.list) ? b.list : []).map(String))].filter((c) => RX_CODES.includes(c)) : [];
  if (mode === "some" && (list.length === 0 || list.length > RX_SOME_MAX)) throw new ApiError(400, "bad_reaction");
  const fs = await firestore(env);
  const ch = await staffChannel(fs, id, who.uid, "info");
  await fs.commit([fs.merge(`channels/${id}`, { rx_mode: mode, rx_list: list }, { updateTime: ch.updateTime }, { rev: 1 })]);
  return json({ ok: true, ...rxSettings({ rx_mode: mode, rx_list: list }) });
}

/** Counts each account once per post. */
async function postsView(b, who, env) {
  const id = channelId(b.channel);
  const ids = (Array.isArray(b.ids) ? b.ids : []).map(Number).filter((n) => Number.isSafeInteger(n) && n > 0).slice(0, 50);
  if (ids.length === 0) return json({ ok: true });
  const fs = await firestore(env);
  await readable(fs, id, who.uid);
  const seen = await fs.batchGet(ids.map((pid) => `views/${who.uid}_${id}_${pid}`));
  const fresh = ids.filter((_, i) => !seen[i]);
  if (fresh.length === 0) return json({ ok: true });
  const posts = await fs.batchGet(fresh.map((pid) => `channels/${id}/posts/${pid}`));
  const writes = [];
  fresh.forEach((pid, i) => {
    if (!posts[i]) return;
    writes.push(fs.create(`views/${who.uid}_${id}_${pid}`, { at: new Date() }));
    writes.push(fs.increment(`channels/${id}/posts/${pid}`, "views", 1));
  });
  if (writes.length) {
    try {
      await fs.commit(writes);
    } catch (e) {
      if (!(e instanceof ApiError && e.code === "busy")) throw e;
    }
  }
  return json({ ok: true });
}

/* ---------------- pictures & files (R2) ---------------- */

const mediaIdOf = (id) => {
  const s = String(id || "");
  if (!/^m[A-Za-z0-9]{31}$/.test(s)) throw new ApiError(400, "bad_media");
  return s;
};

/** Raw upload: the body is the file. Headers: X-Kind (photo | file | avatar), X-Name (file name, URI-encoded). */
async function mediaUpload(request, who, env) {
  const kind = request.headers.get("X-Kind") || "";
  if (kind === "voice") { await featureNeed(env, "voice"); return voiceUpload(request, who, env); }
  if (kind === "photo") await featureNeed(env, "media");
  if (kind === "file") await featureNeed(env, "files");
  if (kind === "gif") return json(await storeUpload(env, await firestore(env), who.uid, "avatar", await readGif(request)));
  if (!["photo", "file", "avatar"].includes(kind)) throw new ApiError(400, "bad_media");
  // Files are switched off for now: pictures only.
  if (kind === "file" && env.FILES_ON === "0") throw new ApiError(403, "files_off");
  const got = await readUpload(request, kind, FILE_MAX, env);
  const fs = await firestore(env);
  if (kind === "photo") {
    // 20 photos a day for each account, across all of its channels.
    const acc = await fs.get(`accounts/${who.uid}`);
    if (!acc) throw new ApiError(404, "not_found");
    const today = day();
    const used = Number(acc.data.photos_day) === today ? Number(acc.data.photos_count || 0) : 0;
    if (used >= PHOTOS_PER_DAY) throw new ApiError(429, "photo_day_limit");
    await commitOr(fs, [fs.merge(`accounts/${who.uid}`, { photos_day: today, photos_count: used + 1 }, { updateTime: acc.updateTime })], "busy");
  }
  return json(await storeUpload(env, fs, who.uid, kind, got));
}

/** Reads and checks an upload: pictures must be real JPEGs (the app re-draws every picture), no videos. */
/**
 * Size rules for pictures (the app always re-draws and shrinks them first; these are the hard limits):
 * a post picture up to 2560 px and 4 MB, a profile/channel picture up to 1280 px and 1 MB.
 * A bigger picture is shrunk here by the Images binding when it is set up (IMAGES); without it, it is refused.
 */
const PIC_SIDE = { photo: 2560, avatar: 1280 };
const PIC_BYTES = { photo: 4 * 1024 * 1024, avatar: 1024 * 1024 };

async function shrinkPicture(env, bytes, side) {
  if (!env || !env.IMAGES || typeof env.IMAGES.input !== "function") return null;
  try {
    const out = await env.IMAGES.input(new Blob([bytes]).stream())
      .transform({ width: side, height: side, fit: "scale-down" })
      .output({ format: "image/jpeg", quality: 85 });
    return new Uint8Array(await out.response().arrayBuffer());
  } catch (e) {
    console.error("shrink", e && e.message);
    return null;
  }
}

async function readUpload(request, kind, max, env) {
  const len = Number(request.headers.get("Content-Length") || 0);
  if (len > max) throw new ApiError(413, "too_big");
  const buf = await request.arrayBuffer();
  if (buf.byteLength === 0) throw new ApiError(400, "empty");
  if (buf.byteLength > max) throw new ApiError(413, "too_big");
  let bytes = new Uint8Array(buf);
  let name = "";
  try {
    name = decodeURIComponent(request.headers.get("X-Name") || "");
  } catch {}
  name = name.replace(/[\u0000-\u001F\u007F​-‏‪-‮⁠-⁯﻿/\\]/g, "").trim().slice(0, 100) || "file";
  let mime = "application/octet-stream", w = 0, h = 0;
  if (kind !== "file") {
    let size = jpegSize(bytes);
    if (!size) throw new ApiError(400, "not_a_picture");
    if (size.w * size.h > 40000000) throw new ApiError(413, "too_big");
    const side = PIC_SIDE[kind] || PHOTO_SIDE_MAX;
    const most = PIC_BYTES[kind] || max;
    if (size.w > side || size.h > side || bytes.byteLength > most) {
      const small = await shrinkPicture(env, bytes, side);
      const s2 = small && jpegSize(small);
      if (!small || !s2 || s2.w > side || s2.h > side || small.byteLength > most) throw new ApiError(413, "too_big");
      bytes = small;
      size = s2;
    }
    w = size.w;
    h = size.h;
    mime = "image/jpeg";
    name = `${kind}.jpg`;
  } else {
    if (isVideo(bytes)) throw new ApiError(400, "video_not_allowed");
    mime = String(request.headers.get("Content-Type") || mime).slice(0, 100);
    if (!/^[a-z]+\/[A-Za-z0-9.+-]+$/.test(mime) || mime.startsWith("video/")) mime = "application/octet-stream";
  }
  return { bytes, name, mime, w, h };
}

async function storeUpload(env, fs, uid, kind, got) {
  const id = "m" + randomId(31);
  await env.MEDIA.put(`${kind}/${id}`, got.bytes, { httpMetadata: { contentType: got.mime } });
  await fs.commit([fs.create(`uploads/${id}`, { uid, kind, name: got.name, size: got.bytes.byteLength, mime: got.mime, w: got.w, h: got.h, used: false, created_at: new Date() })]);
  return { id, kind, name: got.name, size: got.bytes.byteLength, mime: got.mime, w: got.w, h: got.h };
}

// Upload facts never change after the upload (kept 10 minutes), and a "may read" answer holds for a minute:
// kept in this isolate so a screen full of pictures doesn't cost Firestore reads per picture.
const mediaMetaMem = new Map();
const mediaOkMem = new Map();

function mediaForget(uid) {
  for (const k of mediaOkMem.keys()) if (k.startsWith(`${uid}|`)) mediaOkMem.delete(k);
}

async function mediaGet(id, who, env, request) {
  const key = mediaIdOf(id);
  const now = Date.now();
  let meta = mediaMetaMem.get(key);
  if (!meta || now - meta.at > 600000) {
    const fs = await firestore(env);
    const doc = await fs.get(`uploads/${key}`);
    if (!doc) throw new ApiError(404, "not_found");
    meta = { at: now, d: doc.data };
    if (mediaMetaMem.size > 3000) mediaMetaMem.clear();
    mediaMetaMem.set(key, meta);
  }
  const d = meta.d;
  // Profile / channel pictures and ads: anyone signed in. Post files: whoever may read that channel.
  if (d.kind !== "avatar" && d.kind !== "ad") {
    if (d.channel) {
      const ok = `${who.uid}|${d.channel}`;
      const t = mediaOkMem.get(ok);
      if (!t || now - t > 60000) {
        await readable(await firestore(env), d.channel, who.uid);
        if (mediaOkMem.size > 5000) mediaOkMem.clear();
        mediaOkMem.set(ok, now);
      }
    } else if (d.uid !== who.uid && !(await mediaV35(env, key, meta, who))) throw new ApiError(404, "not_found");
  }
  if (d.kind === "file" && d.ready === false) throw new ApiError(404, "not_found");
  return mediaBytes(env, d, id, request);
}

/**
 * The bytes, always as a download: files are plain bytes (never a page that could run), and a cut
 * download goes on from where it stopped (Range).
 */
async function mediaBytes(env, d, id, request) {
  const base = {
    "Content-Type": d.kind === "file" ? "application/octet-stream" : (d.mime || "application/octet-stream"),
    "Cache-Control": "private, max-age=31536000, immutable",
    "X-Content-Type-Options": "nosniff",
    "Content-Disposition": "attachment",
    "Content-Security-Policy": "sandbox; default-src 'none'",
    "Accept-Ranges": "bytes",
  };
  const range = request && d.kind === "file" ? request.headers.get("Range") : null;
  if (range) {
    const head = await env.MEDIA.head(`${d.kind}/${id}`);
    if (!head) throw new ApiError(404, "not_found");
    const size = Number(head.size || 0);
    const r = parseRange(range, size);
    if (r === "bad") return new Response(null, { status: 416, headers: { ...base, "Content-Range": `bytes */${size}` } });
    if (r) {
      const length = r.end - r.start + 1;
      const part = await env.MEDIA.get(`${d.kind}/${id}`, { range: { offset: r.start, length } });
      if (!part) throw new ApiError(404, "not_found");
      return new Response(part.body, { status: 206, headers: { ...base, "Content-Length": String(length), "Content-Range": `bytes ${r.start}-${r.end}/${size}` } });
    }
  }
  const obj = await env.MEDIA.get(`${d.kind}/${id}`);
  if (!obj) throw new ApiError(404, "not_found");
  return new Response(obj.body, { headers: { ...base, "Content-Length": String(obj.size || d.size || 0) } });
}

/** A picture you uploaded yourself as kind "avatar" (or "" for none). Moving GIFs only for channels. */
async function ownPicture(fs, v, uid, gifOk = false) {
  if (!v) return "";
  const doc = await fs.get(`uploads/${mediaIdOf(v)}`);
  if (!doc || doc.data.uid !== uid || doc.data.kind !== "avatar") throw new ApiError(400, "bad_media");
  if (doc.data.mime === "image/gif" && !gifOk) throw new ApiError(400, "gif_channel_only");
  return String(v);
}

async function dropMedia(env, fs, ids) {
  const list = ids.filter((x) => /^m[A-Za-z0-9]{31}$/.test(String(x)));
  if (list.length === 0) return;
  const docs = await fs.batchGet(list.map((x) => `uploads/${x}`));
  const keys = [];
  const writes = [];
  let videoBytes = 0;
  let fileBytes = 0;
  docs.forEach((d, i) => {
    if (!d) return;
    keys.push(`${d.data.kind}/${list[i]}`);
    writes.push(fs.del(`uploads/${list[i]}`));
    if (d.data.kind === "video") videoBytes += Number(d.data.size || 0);
    if (d.data.kind === "file" && d.data.big) fileBytes += Number(d.data.size || 0);
  });
  if (videoBytes) writes.push(fs.merge("stats/storage", {}, null, { video_bytes: -videoBytes }));
  if (fileBytes) writes.push(fs.merge("stats/storage", {}, null, { file_bytes: -fileBytes }));
  if (keys.length) await env.MEDIA.delete(keys);
  for (let i = 0; i < writes.length; i += 400) await fs.commit(writes.slice(i, i + 400));
}

/** Width / height from a JPEG's frame header, or null when it isn't a real JPEG. */
function jpegSize(b) {
  if (b.length < 4 || b[0] !== 0xff || b[1] !== 0xd8 || b[2] !== 0xff) return null;
  let i = 2;
  while (i + 9 < b.length) {
    if (b[i] !== 0xff) return null;
    const m = b[i + 1];
    if (m === 0xd8 || m === 0x01 || (m >= 0xd0 && m <= 0xd7)) { i += 2; continue; }
    const len = (b[i + 2] << 8) | b[i + 3];
    if (len < 2) return null;
    if ((m >= 0xc0 && m <= 0xc3) || (m >= 0xc5 && m <= 0xc7) || (m >= 0xc9 && m <= 0xcb) || (m >= 0xcd && m <= 0xcf)) {
      const h = (b[i + 5] << 8) | b[i + 6];
      const w = (b[i + 7] << 8) | b[i + 8];
      return w > 0 && h > 0 ? { w, h } : null;
    }
    i += 2 + len;
  }
  return null;
}

/**
 * Moving channel pictures (GIF only, never for posts or profiles). The whole file is walked block by block
 * with hard limits before it is kept, so a broken or booby-trapped GIF never reaches anyone's phone:
 * up to 2 MB, 640 px a side, 300 frames, every frame inside the picture, LZW code size 2-8, no data after the end.
 */
const GIF_MAX_BYTES = 2 * 1024 * 1024;
const GIF_MAX_SIDE = 640;
const GIF_MAX_FRAMES = 300;

function gifCheck(b) {
  const n = b.length;
  if (n < 14 || n > GIF_MAX_BYTES) return null;
  const sig = String.fromCharCode(b[0], b[1], b[2], b[3], b[4], b[5]);
  if (sig !== "GIF87a" && sig !== "GIF89a") return null;
  const w = b[6] | (b[7] << 8), h = b[8] | (b[9] << 8);
  if (w < 1 || h < 1 || w > GIF_MAX_SIDE || h > GIF_MAX_SIDE) return null;
  let i = 13;
  if (b[10] & 0x80) i += 3 * (1 << ((b[10] & 7) + 1));
  if (i > n) return null;
  const subBlocks = () => {
    for (;;) {
      if (i >= n) return false;
      const len = b[i++];
      if (len === 0) return true;
      i += len;
      if (i > n) return false;
    }
  };
  let frames = 0;
  for (;;) {
    if (i >= n) return null;
    const t = b[i++];
    if (t === 0x3b) break;
    if (t === 0x21) {
      if (i >= n) return null;
      const label = b[i++];
      if (label === 0xf9) {
        if (i + 6 > n || b[i] !== 4 || b[i + 5] !== 0) return null;
        i += 6;
      } else if (!subBlocks()) return null;
    } else if (t === 0x2c) {
      if (i + 9 > n) return null;
      const x = b[i] | (b[i + 1] << 8), y = b[i + 2] | (b[i + 3] << 8), fw = b[i + 4] | (b[i + 5] << 8), fh = b[i + 6] | (b[i + 7] << 8);
      const pk = b[i + 8];
      i += 9;
      if (fw < 1 || fh < 1 || x + fw > w || y + fh > h) return null;
      if (pk & 0x80) i += 3 * (1 << ((pk & 7) + 1));
      if (i >= n) return null;
      const code = b[i++];
      if (code < 2 || code > 8) return null;
      if (!subBlocks()) return null;
      if (++frames > GIF_MAX_FRAMES) return null;
    } else return null;
  }
  if (frames < 1) return null;
  for (; i < n; i++) if (b[i] !== 0) return null;
  return { w, h, frames };
}

async function readGif(request) {
  const len = Number(request.headers.get("Content-Length") || 0);
  if (len > GIF_MAX_BYTES) throw new ApiError(413, "too_big");
  const buf = await request.arrayBuffer();
  if (buf.byteLength === 0) throw new ApiError(400, "empty");
  if (buf.byteLength > GIF_MAX_BYTES) throw new ApiError(413, "too_big");
  const bytes = new Uint8Array(buf);
  const g = gifCheck(bytes);
  if (!g) throw new ApiError(400, "bad_gif");
  return { bytes, name: "avatar.gif", mime: "image/gif", w: g.w, h: g.h };
}

/** Videos by their first bytes (whatever the file is called): MP4/MOV/3GP, MKV/WebM, AVI, FLV, MPEG, WMV. */
function isVideo(b) {
  const at = (o, s) => [...s].every((c, k) => b[o + k] === c.charCodeAt(0));
  if (b.length >= 12 && at(4, "ftyp")) {
    const brand = String.fromCharCode(b[8], b[9], b[10], b[11]);
    return !/^(heic|heix|hevc|heim|heis|mif1|msf1|avif|avis|crx )/.test(brand);
  }
  if (b.length >= 4 && b[0] === 0x1a && b[1] === 0x45 && b[2] === 0xdf && b[3] === 0xa3) return true;
  if (b.length >= 12 && at(0, "RIFF") && at(8, "AVI ")) return true;
  if (b.length >= 3 && at(0, "FLV")) return true;
  if (b.length >= 4 && b[0] === 0 && b[1] === 0 && b[2] === 1 && (b[3] === 0xba || b[3] === 0xb3)) return true;
  if (b.length >= 4 && b[0] === 0x30 && b[1] === 0x26 && b[2] === 0xb2 && b[3] === 0x75) return true;
  if (b.length >= 377 && b[0] === 0x47 && b[188] === 0x47 && b[376] === 0x47) return true;
  return false;
}

/* ---------------- invite links, reports ---------------- */

async function inviteOpen(b, who, env) {
  const code = inviteCode(b.link);
  if (!code) throw new ApiError(400, "bad_invite");
  const fs = await firestore(env);
  const inv = await fs.get(`invites/${code}`);
  if (!inv || linkDead(inv)) throw new ApiError(404, "not_found");
  const id = Number(inv.data.channel);
  const ch = await fs.get(`channels/${id}`);
  if (!ch || ch.data.removed || ch.data.banned || ch.data.is_public) throw new ApiError(404, "not_found");
  if (inv.data.kind !== "temp" && inviteCode(ch.data.invite) !== code) throw new ApiError(404, "not_found");
  if (kickedFrom(ch, who.uid)) throw bannedError(ch);
  const member = ch.data.owner_uid === who.uid || !!(await fs.get(`subscriptions/${who.uid}_${id}`));
  if (!member && (await reqBanned(fs, id, who.uid))) throw new ApiError(404, "not_found");
  const requested = !member && !!ch.data.approve && !!(await fs.get(`channels/${id}/requests/${who.uid}`));
  // The link that was opened is the one used to join (a temporary link counts its own people).
  return json({ channel: { ...channelOut(id, ch.data, who.uid), invite: `passkal/+${code}` }, member, approve: !!ch.data.approve, requested });
}

/** A report keeps who sent it only to stop repeats; the dashboard never shows it. */
async function reportCreate(b, who, env) {
  const id = channelId(b.channel);
  // v35: the official channel can be reported like any other.
  const group = String(b.group || ""), reason = String(b.reason || "");
  if (!/^[a-z]{3,12}$/.test(group) || !/^[a-z_]{3,24}$/.test(reason)) throw new ApiError(400, "bad_request");
  const note = cleanText(b.note, REPORT_NOTE_MAX);
  if (note === null) throw new ApiError(400, "bad_text");
  const fs = await firestore(env);
  await readable(fs, id, who.uid);
  // A person (from a comment): who, kept with the report for the dashboard.
  const target = /^[A-Za-z0-9_-]{6,64}$/.test(String(b.user || "")) ? String(b.user) : "";
  await commitOr(fs, [fs.create(`reports/${who.uid}_${id}_${day()}${target ? "_u" + target.slice(0, 16) : ""}`, {
    reporter_uid: who.uid, channel_id: id, group, reason, note, created_at: new Date(), status: "new",
    ...(target ? { target_uid: target } : {}),
  })], "already");
  return json({ ok: true });
}

/* ---------------- ads (shown in every channel; nothing about you is collected) ---------------- */

let adCache = { at: 0, list: null };

function adOut(id, d) {
  return {
    id, title: d.title || "", body: d.body || "", link: d.link || "", photo: d.photo || "",
    until: new Date(d.until).getTime() || 0, interests: Array.isArray(d.interests) ? d.interests.map(String) : [],
  };
}

/** Every live ad (read at most once a minute). */
async function liveAds(fs) {
  if (Date.now() - adCache.at < 60000 && Array.isArray(adCache.list)) return adCache.list;
  const list = await fs.query("ads", { field: "status", op: "EQUAL", value: "active" }, 30);
  const now = Date.now();
  adCache = { at: Date.now(), list: list.map((d) => adOut(d.id, d.data)).filter((a) => a.until > now) };
  return adCache.list;
}

/**
 * The ad for this channel: one made for the channel's interest, else one for every channel.
 * Only the channel's interest is used, never anything about the reader; nobody is counted.
 */
async function adCurrent(b, who, env) {
  const fs = await firestore(env);
  const list = await liveAds(fs);
  let k = "";
  if (b && b.channel) {
    try { k = await interestOf(fs, channelId(b.channel)); } catch (e) { k = ""; }
  }
  // Several of the same kind: the app shows one, changes it every 10 minutes, and when you hide one
  // the next takes its place.
  const ads = adsFor(list, k).map(({ interests, ...out }) => out);
  return json({ ad: ads[0] || null, ads });
}

const AD_REPORT_REASONS = ["repeat", "spam", "scam", "adult", "misleading", "other"];

/** Someone reports an ad (once per ad per account; asking again only changes the reason). */
async function adReport(b, who, env) {
  const id = String(b.id || "");
  if (!/^ad[A-Za-z0-9]{18}$/.test(id)) throw new ApiError(400, "bad_id");
  const reason = String(b.reason || "");
  if (!AD_REPORT_REASONS.includes(reason)) throw new ApiError(400, "bad_reason");
  const fs = await firestore(env);
  const ad = await fs.get(`ads/${id}`);
  if (!ad) throw new ApiError(404, "not_found");
  const key = (await sha256Hex(`adr|${id}|${who.uid}`)).slice(0, 32);
  await fs.commit([fs.set(`ad_reports/${key}`, { ad: id, reason, at: new Date(), status: "new" })]);
  return json({ ok: true });
}

/* ---------------- privacy policy + terms of use (Arabic + English, set from the dashboard) ---------------- */

const docCache = { privacy: { at: 0, data: null }, terms: { at: 0, data: null } };

async function legalGet(env, name) {
  const c = docCache[name];
  if (!c.data || Date.now() - c.at > 60000) {
    const fs = await firestore(env);
    const d = await fs.get(`config/${name}`);
    c.at = Date.now();
    c.data = d ? { ar: d.data.ar || "", en: d.data.en || "", updated: new Date(d.data.updated_at).getTime() || 0 } : { ar: "", en: "", updated: 0 };
    // v35: the texts of 10 December 2026 until the dashboard saves something newer.
    if (c.data.updated < LEGAL_V35_AT && LEGAL_V35[name]) c.data = { ar: LEGAL_V35[name].ar, en: LEGAL_V35[name].en, updated: LEGAL_V35_AT };
  }
  return json(c.data);
}
function privacyGet(env) { return legalGet(env, "privacy"); }
function termsGet(env) { return legalGet(env, "terms"); }
