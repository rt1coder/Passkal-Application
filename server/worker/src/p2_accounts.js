
/* ---------------- accounts & sign-in ---------------- */

async function createAccount(b, env, meta, device) {
  const first = cleanName(b.first_name);
  const last = cleanName(b.last_name, true);
  if (!first) throw new ApiError(400, "bad_name");
  if (b.device && b.device.hash !== device) throw new ApiError(400, "bad_device");
  const deviceName = String((b.device && b.device.name) || "").replace(/[\u0000-\u001F<>]/g, "").slice(0, 60);
  const ip = meta.ip;

  await limitCount(env, `acc:${ip}:${day()}`, NEW_ACCOUNTS_PER_IP_PER_DAY, 86400);

  const fs = await firestore(env);
  const w = meta.w || "";
  const [dev, wd, ...blocks] = await fs.batchGet([`devices/${device}`, w ? `wdev/${w}` : `wdev/none`, ...(await blockPaths(env, device, ip, deviceName))]);
  // A banned phone (its id, or the same network + the same phone model together) can't start over.
  if (blocks.some(Boolean)) throw new ApiError(403, "banned_device");
  // v35: the phone's DRM id (survives a reinstall and usually a factory reset) — banned with this model = no new account.
  const wOn = !!w && wUnique(wd);
  if (wOn) {
    const wb = await wBlockPath(env, w, deviceName);
    if (wb && await fs.get(wb)) throw new ApiError(403, "banned_device");
  }
  // Only accounts that still exist count: a deleted (or removed) account frees its place on the phone.
  const live = await liveAccounts(fs, dev);
  const made = live.length;
  // (The offline tests may raise the limit; production has no such setting: one account.)
  const perPhone = Number(env.TEST_ACCOUNTS_PER_DEVICE) || ACCOUNTS_PER_DEVICE;
  if (made >= perPhone) throw new ApiError(403, "device_limit");
  const wLive = wOn ? await liveAccounts(fs, wd) : [];
  if (wOn && wLive.length >= perPhone) throw new ApiError(403, "device_limit");

  const key = hex(randomBytes(32));
  const keyHash = await hmacHex(env.PEPPER, key);
  const uid = randomId(20);
  const pid = newPid();
  const now = new Date();
  const session = await newSession(env, uid, device, ip, meta.pf || "android");

  const writes = [
    fs.create(`accounts/${uid}`, {
      first_name: first, last_name: last, key_hash: keyHash, device_hash: device,
      created_at: now, seen_at: now, status: "active", channels_count: 0,
      ip_first: ip, last_ip: ip, country: meta.country, last_country: meta.country,
      device_name: deviceName, devices_used: [device], last_login: now, pid, ...(w ? { wdevs: [w] } : {}),
    }),
    fs.create(`pids/${pid}`, { uid }),
    fs.create(`key_index/${keyHash}`, { uid }),
    session.write(fs),
    fs.set(`devices/${device}`, {
      name: deviceName || (dev && dev.data.name) || "",
      accounts_created: made + 1,
      total_created: Number((dev && dev.data.total_created) || (dev && dev.data.accounts_created) || 0) + 1,
      account_ids: [...live, uid],
      first_seen: (dev && dev.data.first_seen) || now,
      last_seen: now, last_ip: ip,
    }, dev ? { updateTime: dev.updateTime } : { exists: false }),
  ];
  if (w) {
    const models = [...new Set([...((wd && wd.data.models) || []), String(deviceName || "").toLowerCase().trim()].filter(Boolean))].slice(0, 6);
    writes.push(fs.set(`wdev/${w}`, { account_ids: [...wLive, uid].slice(-10), models, last_seen: now }));
  }
  await fs.commit(writes); // all or nothing; a second phone racing for the last slot gets "busy"
  return json({
    key, uid, first_name: first, last_name: last,
    access: await accessToken(env, uid, session.sid, device, false, ACCESS_TTL, false, meta.pf), ttl: ACCESS_TTL, refresh: session.token,
  });
}

/** The accounts made on this phone that still exist (not deleted by their owner or removed by the dashboard). */
async function liveAccounts(fs, dev) {
  const ids = ((dev && dev.data.account_ids) || []).filter((x) => /^[A-Za-z0-9]{20}$/.test(String(x))).slice(-20);
  if (!ids.length) return [];
  const docs = await fs.batchGet(ids.map((id) => `accounts/${id}`));
  return ids.filter((id, i) => docs[i] && !["deleted", "purged"].includes(docs[i].data.status));
}

/** The two "is this phone banned?" documents: by phone id, and by network + phone model together. */
async function blockPaths(env, device, ip, model) {
  const out = [`blocks/d_${device}`];
  if (ip && model) out.push(`blocks/im_${await hmacHex(env.PEPPER, `ipm|${ip}|${String(model).toLowerCase().trim()}`)}`);
  return out;
}

async function keyLogin(b, env, meta, device) {
  const key = String(b.key || "").toLowerCase();
  if (!/^[0-9a-f]{64}$/.test(key)) throw new ApiError(400, "bad_key");
  const ip = meta.ip;
  const failKey = `kf:${ip}:${hour()}`;
  const fails = Number((await env.LIMITS.get(failKey)) || 0);
  if (fails >= KEY_FAILS_PER_IP_PER_HOUR) throw new ApiError(429, "rate_limited");
  const deviceName = String((b.device && b.device.name) || "").replace(/[\u0000-\u001F<>]/g, "").slice(0, 60);

  const fs = await firestore(env);
  const keyHash = await hmacHex(env.PEPPER, key);
  const [idx, ...blocks] = await fs.batchGet([`key_index/${keyHash}`, ...(await blockPaths(env, device, ip, deviceName))]);
  if (!idx) {
    await env.LIMITS.put(failKey, String(fails + 1), { expirationTtl: 3700 });
    throw new ApiError(404, "not_found");
  }
  // A banned key: the box turns red with the ban message (also after the account is gone).
  if (idx.data.banned) throw new ApiError(403, "banned");
  const uid = idx.data.uid;
  const acc = await fs.get(`accounts/${uid}`);
  if (!acc) throw new ApiError(404, "not_found");
  if (acc.data.status !== "active") throw new ApiError(403, "banned");
  if (blocks.some(Boolean)) throw new ApiError(403, "banned_device");
  const w = meta.w || "";
  if (w) {
    const wd = await fs.get(`wdev/${w}`);
    if (wUnique(wd)) {
      const wb = await wBlockPath(env, w, deviceName);
      if (wb && await fs.get(wb)) throw new ApiError(403, "banned_device");
    }
  }

  const session = await newSession(env, uid, device, ip, meta.pf || "android");
  const { locked } = await sessionLock(fs, uid, null);
  await sdSeen(fs, uid);
  const now = new Date();
  await fs.commit([
    session.write(fs),
    fs.merge(`devices/${device}`, { last_seen: now, last_ip: ip, ...(deviceName ? { name: deviceName } : {}) }),
    {
      // Signing in counts as being here only past the lock (a forgotten code doesn't keep the account alive).
      ...fs.merge(`accounts/${uid}`, { last_ip: ip, last_country: meta.country, last_login: now, ...(locked ? {} : { seen_at: now }), ...(deviceName ? { device_name: deviceName } : {}) }),
      updateTransforms: [
        { fieldPath: "devices_used", appendMissingElements: { values: [{ stringValue: device }] } },
        ...(w ? [{ fieldPath: "wdevs", appendMissingElements: { values: [{ stringValue: w }] } }] : []),
      ],
    },
  ]);
  return json({
    uid, first_name: acc.data.first_name, last_name: acc.data.last_name || "", locked,
    access: await accessToken(env, uid, session.sid, device, locked, ACCESS_TTL, false, meta.pf), ttl: ACCESS_TTL, refresh: session.token,
  });
}

async function refresh(b, env, device, meta) {
  const parts = String(b.refresh || "").split(".");
  if (parts.length !== 2 || !/^[A-Za-z0-9]{24}$/.test(parts[0])) throw new ApiError(401, "token_expired");
  const [sid, secret] = parts;
  const fs = await firestore(env);
  const s = await fs.get(`sessions/${sid}`);
  if (!s || s.data.revoked || new Date(s.data.expires_at) < new Date() || s.data.device_hash !== device) {
    throw new ApiError(401, "token_expired");
  }
  if (await isBanned(env, s.data.uid)) throw new ApiError(403, "banned");
  const { locked, ttl: lockTtl } = await sessionLock(fs, s.data.uid, s.data);
  await sdSeen(fs, s.data.uid);
  const presented = await sha256Hex(secret);
  if (!safeEqual(presented, s.data.refresh_hash)) {
    // The token just replaced, within a minute: the app asked twice at the same moment (not theft).
    // Give a fresh access token and keep the newest refresh token the app already has.
    const recent = Date.now() - new Date(s.data.rotated_at || 0).getTime() < 60000;
    if (recent && s.data.prev_hash && safeEqual(presented, s.data.prev_hash)) {
      return json({ access: await accessToken(env, s.data.uid, sid, device, locked, lockTtl, !!s.data.att, s.data.pf), ttl: Math.max(30, lockTtl) });
    }
    // An old refresh token used again later = it was copied. Close the session.
    await fs.commit([fs.merge(`sessions/${sid}`, { revoked: true })]);
    throw new ApiError(401, "token_expired");
  }
  const fresh = hex(randomBytes(32));
  try {
    await fs.commit([fs.merge(`sessions/${sid}`, {
      refresh_hash: await sha256Hex(fresh), prev_hash: presented, rotated_at: new Date(), last_used: new Date(), ip: meta.ip,
    }, { updateTime: s.updateTime })]);
    if (!locked) await seenMark(fs, s.data.uid, sid, s.data);
  } catch (e) {
    // Another request rotated it this very moment: this one just gets an access token.
    if (e instanceof ApiError && e.code === "busy") {
      return json({ access: await accessToken(env, s.data.uid, sid, device, locked, lockTtl, !!s.data.att, s.data.pf), ttl: Math.max(30, lockTtl) });
    }
    throw e;
  }
  return json({
    access: await accessToken(env, s.data.uid, sid, device, locked, lockTtl, !!s.data.att, s.data.pf), ttl: Math.max(30, lockTtl), refresh: `${sid}.${fresh}`, locked,
  });
}

async function logout(who, env) {
  const fs = await firestore(env);
  await fs.commit([fs.merge(`sessions/${who.sid}`, { revoked: true })]);
  await pushDrop(fs, who.uid); // this phone stops getting this account's news
  return json({ ok: true });
}

async function usernameCheck(b, who, env) {
  const name = String(b.name || "");
  const lower = name.toLowerCase();
  if (usernameProblem(name) || isReserved(lower)) return json({ free: false });
  const fs = await firestore(env);
  const doc = await fs.get(`usernames/${lower}`);
  if (!doc) return json({ free: true });
  // The name of the channel you're editing is free for you (a banned name never is).
  const mine = b.kind === "channel" && doc.data.kind === "channel" && String(doc.data.owner) === String(b.channel || "") && doc.data.by === who.uid;
  return json({ free: mine });
}

/* ---------------- banned accounts (a short list, read once per 30 s per server copy) ---------------- */

let banCache = { at: 0, set: new Set() };

async function bannedSet(env) {
  if (Date.now() - banCache.at < 30000) return banCache.set;
  let list = [];
  try {
    list = JSON.parse((await env.LIMITS.get("banned_uids")) || "[]");
  } catch {}
  banCache = { at: Date.now(), set: new Set(Array.isArray(list) ? list : []) };
  return banCache.set;
}

async function isBanned(env, uid) {
  return (await bannedSet(env)).has(uid);
}

async function banList(env, op, uid) {
  let list = [];
  try {
    list = JSON.parse((await env.LIMITS.get("banned_uids")) || "[]");
  } catch {}
  const set = new Set(Array.isArray(list) ? list : []);
  if (op === "add") set.add(uid);
  else set.delete(uid);
  const out = [...set].slice(-5000);
  await env.LIMITS.put("banned_uids", JSON.stringify(out));
  banCache = { at: Date.now(), set: new Set(out) };
}

/* ---------------- profile (name, pictures, bio, one channel of your own; no @username) ---------------- */

const BIO_MAX = 120;
// v35: a profile has one picture (channels keep several).
const ACC_EXTRA_PHOTOS = 0;

function accPhotos(a) {
  return Array.isArray(a.photos) ? a.photos.map(String).slice(0, ACC_EXTRA_PHOTOS) : [];
}

/** The channel someone shows on their profile: only while it is theirs, public and not removed. */
async function linkedChannel(fs, a, uid) {
  const id = Number(a.link_ch || 0);
  if (!id) return null;
  const ch = await fs.get(`channels/${id}`);
  if (!ch || ch.data.removed || ch.data.banned || !ch.data.is_public || ch.data.owner_uid !== (uid || ch.data.owner_uid)) return null;
  return { id, title: ch.data.title || "", username: ch.data.username || "", photo: ch.data.photo_key || "", subscribers: Number(ch.data.subscribers || 0), verified: !!ch.data.verified };
}

/** Your other pictures (up to 9 more): your own uploads, no GIF. Removed ones are deleted from storage. */
async function mePhotos(b, who, env) {
  const list = Array.isArray(b.photos) ? b.photos.map(String) : null;
  if (!list || list.length > ACC_EXTRA_PHOTOS || new Set(list).size !== list.length || list.some((x) => !/^m[A-Za-z0-9]{31}$/.test(x))) throw new ApiError(400, "bad_media");
  const fs = await firestore(env);
  const acc = await fs.get(`accounts/${who.uid}`);
  if (!acc) throw new ApiError(404, "not_found");
  const old = accPhotos(acc.data);
  const fresh = list.filter((x) => !old.includes(x));
  const docs = await fs.batchGet(fresh.map((x) => `uploads/${x}`));
  docs.forEach((d) => {
    if (!d || d.data.uid !== who.uid || d.data.kind !== "avatar" || d.data.mime === "image/gif") throw new ApiError(400, "bad_media");
  });
  await commitOr(fs, [fs.merge(`accounts/${who.uid}`, { photos: list }, { updateTime: acc.updateTime })], "busy");
  const gone = old.filter((x) => !list.includes(x) && x !== acc.data.photo_key);
  if (gone.length) await dropMedia(env, fs, gone);
  return json({ ok: true, photos: list });
}

/** Show one of your channels on your profile (it must be yours and public), or none (0). */
async function meChannel(b, who, env) {
  const fs = await firestore(env);
  const acc = await fs.get(`accounts/${who.uid}`);
  if (!acc) throw new ApiError(404, "not_found");
  let id = 0;
  if (Number(b.channel)) {
    id = channelId(b.channel);
    const ch = await ownedChannel(fs, id, who.uid);
    if (!ch.data.is_public) throw new ApiError(400, "channel_private");
  }
  await commitOr(fs, [fs.merge(`accounts/${who.uid}`, { link_ch: id }, { updateTime: acc.updateTime })], "busy");
  return json({ ok: true, channel: id ? await linkedChannel(fs, { link_ch: id }, who.uid) : null });
}

/** Someone's profile (from a comment or a room): name, pictures, bio, ID and their channel. */
async function userProfile(b, who, env) {
  const fs = await firestore(env);
  let uid = "";
  if (b.pid) {
    const digits = String(b.pid).replace(/\D/g, "");
    if (!digits || digits.length > 16) throw new ApiError(400, "bad_id");
    const p = await fs.get(`pids/${digits}`);
    if (!p) throw new ApiError(404, "not_found");
    uid = String(p.data.uid || "");
  } else uid = uidArg(b.uid);
  const acc = await fs.get(`accounts/${uid}`);
  if (!acc || acc.data.status !== "active") throw new ApiError(404, "not_found");
  const a = acc.data;
  return json({
    uid, name: personName(a) || "Passkal", photo: a.photo_key || "", photos: accPhotos(a), bio: a.bio || "", pid: a.pid || "",
    verified: !!a.verified, channel: await linkedChannel(fs, a, uid), es: a.es || "",
  });
}

async function meGet(who, env) {
  const fs = await firestore(env);
  const acc = await fs.get(`accounts/${who.uid}`);
  if (!acc) throw new ApiError(404, "not_found");
  const a = acc.data;
  const lk = await fs.get(`locks/${who.uid}`);
  const on = !!(lk && lk.data.hash);
  const pid = a.pid || (await pidEnsure(fs, who.uid, acc));
  const link = await linkedChannel(fs, a);
  return json({ name: [a.first_name, a.last_name].filter(Boolean).join(" "), username: "", bio: a.bio || "", photo: a.photo_key || "", photos: accPhotos(a), channel: link, verified: !!a.verified, es: a.es || "", owner: Number(a.channels_count || 0) > 0, lock: on, f2k: on || f2kAllowed(env, who.uid), pid, away: awayOf(lk) });
}

async function meUpdate(b, who, env) {
  const name = cleanName(b.name, false, PERSON_NAME_MAX);
  if (!name) throw new ApiError(400, "bad_name");
  const fs = await firestore(env);
  const acc = await fs.get(`accounts/${who.uid}`);
  if (!acc) throw new ApiError(404, "not_found");
  const old = acc.data.username || "";
  const photo = await ownPicture(fs, b.photo, who.uid);
  // The bio: kept as it is when the app doesn't send one (older versions).
  const bio = b.bio === undefined ? acc.data.bio || "" : cleanText(String(b.bio).replace(/\n{2,}/g, "\n"), BIO_MAX);
  if (bio === null) throw new ApiError(400, "bad_text");
  // An old @username (from before) is freed.
  const writes = old ? [fs.del(`usernames/${old.toLowerCase()}`)] : [];
  writes.push(fs.merge(`accounts/${who.uid}`, { first_name: name, last_name: "", username: "", bio, photo_key: photo }, { updateTime: acc.updateTime }));
  await commitOr(fs, writes, "busy");
  if (acc.data.photo_key && acc.data.photo_key !== photo && !accPhotos(acc.data).includes(acc.data.photo_key)) await dropMedia(env, fs, [acc.data.photo_key]);
  return json({ ok: true, name, username: "", bio, photo });
}

/** Commit; a failed "nobody has it" check becomes [code] (e.g. username_taken). */
async function commitOr(fs, writes, code) {
  try {
    await fs.commit(writes);
  } catch (e) {
    if (e instanceof ApiError && e.code === "busy") throw new ApiError(409, code);
    throw e;
  }
}

/** Writes that move a name: reserve the new one (only if nobody has it), free the old one. */
function usernameSwap(fs, oldName, newName, owner) {
  const writes = [];
  if (oldName.toLowerCase() === newName.toLowerCase()) return writes;
  if (newName) writes.push(fs.create(`usernames/${newName.toLowerCase()}`, owner));
  if (oldName) writes.push(fs.del(`usernames/${oldName.toLowerCase()}`));
  return writes;
}

/* ---------------- deleting your account ---------------- */

async function meDelete(b, who, env, meta, ctx) {
  const reason = String(b.reason || "");
  if (!DELETE_REASONS.has(reason)) throw new ApiError(400, "reason_needed");
  const fs = await firestore(env);
  const acc = await fs.get(`accounts/${who.uid}`);
  if (!acc) throw new ApiError(404, "not_found");
  await accountWipe(env, fs, who.uid, acc, reason, meta);
  later(ctx, runJobs(env, null, 30));
  return json({ ok: true });
}

/** Deletes an account (you asked, or self-destruct): channels gone now, the rest by cleaning jobs. */
async function accountWipe(env, fs, uid, acc, reason, meta) {
  const who = { uid };
  // Why people leave, and from where (country from the IP): kept, without the account.
  const created = new Date(acc.data.created_at).getTime() || Date.now();
  await fs.commit([fs.create(`deletions/${randomId(20)}`, {
    reason, ip: meta.ip, country: meta.country, city: meta.city,
    created_at: new Date(), account_days: Math.max(0, Math.floor((Date.now() - created) / 86400000)),
    channels: Number(acc.data.channels_count || 0),
  })]);
  // Your channels: gone at once for everyone ("deleted channel"); posts and pictures are wiped
  // right after (cleaning jobs). Your key stops working now.
  const mine = await fs.query("channels", { field: "owner_uid", op: "EQUAL", value: who.uid }, 50);
  const writes = [];
  for (const ch of mine) if (!ch.data.removed) writes.push(...tombWrites(fs, ch.id, ch, "deleted", "free"));
  if (acc.data.username) writes.push(fs.del(`usernames/${String(acc.data.username).toLowerCase()}`));
  writes.push(fs.del(`key_index/${acc.data.key_hash}`));
  writes.push(fs.merge(`accounts/${who.uid}`, { status: "deleted", key_hash: "" }));
  writes.push(fs.set(`jobs/a_${who.uid}`, { kind: "account", uid: who.uid, created_at: new Date() }));
  writes.push(fs.del(`locks/${who.uid}`), fs.del(`sd/${who.uid}`));
  for (let i = 0; i < writes.length; i += 400) await fs.commit(writes.slice(i, i + 400));
}
