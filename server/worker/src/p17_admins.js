/* ---------------- channel admins ----------------
 * The owner makes someone an admin (found by their account ID; they must already be in the channel)
 * and picks what they may do. The rights live in the channel document itself (channels/<id>.admins =
 * { uid: { p: [rights], by, at } }) so every check costs no extra read. The full table is kept too:
 *   channels/<id>/admins/<uid>    { uid, perms, by, added_at, updated_at }
 *   channels/<id>/admin_log/<id>  { kind: add | edit | remove | left | banned, uid, perms, by, at }
 * Admins can never add admins; only the owner adds, changes or dismisses them. An admin who leaves
 * the channel or is banned stops being an admin.
 */

const ADMIN_PERMS = ["info", "post", "edit", "del", "pin", "invite", "live", "ban", "cmt"];
const ADMINS_MAX = 50;

function adminsOf(d) {
  return d && d.admins && typeof d.admins === "object" && !Array.isArray(d.admins) ? d.admins : {};
}

/** "owner", the admin's rights, or null. */
function rightsOf(ch, uid) {
  if (!uid || !ch) return null;
  if (ch.data.owner_uid === uid) return "owner";
  const a = adminsOf(ch.data)[uid];
  return a && Array.isArray(a.p) ? a.p.filter((x) => ADMIN_PERMS.includes(x)) : null;
}

function canDo(ch, uid, perm) {
  const r = rightsOf(ch, uid);
  return r === "owner" || (Array.isArray(r) && r.includes(perm));
}

/** The channel, when this account is its owner or an admin with [perm]. */
async function staffChannel(fs, id, uid, perm) {
  const ch = await fs.get(`channels/${id}`);
  if (!ch || ch.data.removed) throw new ApiError(404, "not_found");
  if (ch.data.banned) throw new ApiError(410, "removed_violation");
  if (!canDo(ch, uid, perm)) throw new ApiError(403, "not_owner");
  return ch;
}

function cleanPerms(v) {
  const list = Array.isArray(v) ? [...new Set(v.map(String))] : [];
  return ADMIN_PERMS.filter((p) => list.includes(p));
}

/** Writes that take [uid] out of the admins (when they leave, are banned or dismissed). */
function adminDropWrites(fs, id, ch, uid, kind, by) {
  const admins = { ...adminsOf(ch.data) };
  if (!admins[uid]) return [];
  delete admins[uid];
  return [
    fs.merge(`channels/${id}`, { admins }, { updateTime: ch.updateTime }),
    fs.del(`channels/${id}/admins/${uid}`),
    fs.create(`channels/${id}/admin_log/${randomId(20)}`, { kind, uid, perms: [], by: by || uid, at: new Date() }),
  ];
}

/** Takes [uid] out of the admins (a fresh read; tries again if the channel changed meanwhile). */
async function adminDrop(fs, id, uid, kind, by) {
  for (let i = 0; i < 3; i++) {
    const ch = await fs.get(`channels/${id}`);
    if (!ch) return;
    const w = adminDropWrites(fs, id, ch, uid, kind, by);
    if (!w.length) return;
    try {
      await commitOr(fs, w, "busy");
      return;
    } catch (e) {
      if (!(e instanceof ApiError && e.code === "busy")) throw e;
    }
  }
}

/** The owner first, then the admins (only the owner can see the list). */
async function adminsList(b, who, env) {
  const id = channelId(b.channel);
  const fs = await firestore(env);
  const ch = await fs.get(`channels/${id}`);
  if (!ch || ch.data.removed || ch.data.banned) throw new ApiError(404, "not_found");
  // Only the owner sees the admins and their rights (an admin sees neither).
  if (ch.data.owner_uid !== who.uid) throw new ApiError(403, "not_owner");
  const admins = adminsOf(ch.data);
  const uids = [ch.data.owner_uid, ...Object.keys(admins)].filter(Boolean);
  const accs = await fs.batchGet(uids.map((u) => `accounts/${u}`));
  const out = [];
  uids.forEach((u, i) => {
    const a = accs[i];
    if (!a) return;
    const owner = u === ch.data.owner_uid;
    out.push({
      uid: u, name: personName(a.data) || "Passkal", photo: a.data.photo_key || "", pid: a.data.pid || "", owner,
      perms: owner ? ADMIN_PERMS : cleanPerms(admins[u].p), at: owner ? 0 : ms(admins[u].at),
    });
  });
  return json({ admins: out, me: who.uid, owner: ch.data.owner_uid === who.uid, all: ADMIN_PERMS });
}

/** Owner: find someone by their account ID (they must be in the channel to become an admin). */
async function adminFind(b, who, env) {
  const id = channelId(b.channel);
  if (id === OFFICIAL_ID) throw new ApiError(403, "not_owner");
  const digits = String(b.pid || "").replace(/\D/g, "");
  if (digits.length < 4 || digits.length > 16) throw new ApiError(400, "bad_id");
  const fs = await firestore(env);
  const ch = await ownedChannel(fs, id, who.uid);
  const p = await fs.get(`pids/${digits}`);
  if (!p || !p.data.uid) throw new ApiError(404, "not_found");
  const uid = String(p.data.uid);
  const [acc, sub] = await fs.batchGet([`accounts/${uid}`, `subscriptions/${uid}_${id}`]);
  if (!acc || acc.data.status !== "active") throw new ApiError(404, "not_found");
  const a = adminsOf(ch.data)[uid];
  return json({
    uid, name: personName(acc.data) || "Passkal", photo: acc.data.photo_key || "", pid: acc.data.pid || digits,
    owner: uid === ch.data.owner_uid, member: !!sub && !kickedFrom(ch, uid), perms: a ? cleanPerms(a.p) : null,
  });
}

/** Owner: make someone an admin, or change an admin's rights. Works at once. */
async function adminSet(b, who, env) {
  const id = channelId(b.channel);
  if (id === OFFICIAL_ID) throw new ApiError(403, "not_owner");
  const uid = uidArg(b.uid);
  const perms = cleanPerms(b.perms);
  if (Array.isArray(b.perms) && b.perms.map(String).includes("add")) throw new ApiError(403, "admins_cant_add");
  const fs = await firestore(env);
  const ch = await ownedChannel(fs, id, who.uid);
  if (uid === ch.data.owner_uid) throw new ApiError(400, "bad_request");
  const admins = { ...adminsOf(ch.data) };
  const was = admins[uid];
  if (!was && Object.keys(admins).length >= ADMINS_MAX) throw new ApiError(403, "admins_full");
  const [acc, sub] = await fs.batchGet([`accounts/${uid}`, `subscriptions/${uid}_${id}`]);
  if (!acc || acc.data.status !== "active") throw new ApiError(404, "not_found");
  if (!sub || kickedFrom(ch, uid)) throw new ApiError(403, "not_member");
  const now = new Date();
  admins[uid] = { p: perms, by: who.uid, at: was && was.at ? was.at : now };
  await commitOr(fs, [
    fs.merge(`channels/${id}`, { admins }, { updateTime: ch.updateTime }),
    fs.set(`channels/${id}/admins/${uid}`, { uid, perms, by: who.uid, added_at: was && was.at ? was.at : now, updated_at: now }),
    fs.create(`channels/${id}/admin_log/${randomId(20)}`, { kind: was ? "edit" : "add", uid, perms, by: who.uid, at: now }),
  ], "busy");
  return json({ ok: true, uid, perms });
}

/** Owner: dismiss an admin at once. An admin may also step down by themselves. */
async function adminRemove(b, who, env) {
  const id = channelId(b.channel);
  const uid = uidArg(b.uid);
  const fs = await firestore(env);
  const ch = await fs.get(`channels/${id}`);
  if (!ch || ch.data.removed || ch.data.banned) throw new ApiError(404, "not_found");
  if (ch.data.owner_uid !== who.uid && uid !== who.uid) throw new ApiError(403, "not_owner");
  const writes = adminDropWrites(fs, id, ch, uid, uid === who.uid ? "left" : "remove", who.uid);
  if (writes.length) await commitOr(fs, writes, "busy");
  return json({ ok: true });
}
