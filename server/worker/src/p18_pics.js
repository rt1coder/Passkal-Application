/* ---------------- pictures like Telegram (an account's or a channel's) ----------------
 * "Change picture" never throws the old one away: the new picture becomes the main one and the old
 * main one moves next to it (up to 9 besides the main one; the oldest beyond that is deleted).
 * Any picture can be made the main one again, or deleted (deleting the main one makes the next main).
 * One write per change, checked against the document's version (two phones can't mix it up).
 */

const PIC_EXTRA = 9;

function picList(d) {
  return Array.isArray(d.photos) ? d.photos.map(String).slice(0, PIC_EXTRA) : [];
}

/** The new main picture, the others in order, and what to delete from storage. */
function picChange(d, op, key, keepOld) {
  const main = String(d.photo_key || "");
  let photos = picList(d);
  if (op === "add") {
    photos = photos.filter((x) => x !== key && x !== main);
    if (main && main !== key && keepOld) photos = [main, ...photos];
    const drop = photos.slice(PIC_EXTRA);
    if (main && main !== key && !keepOld) drop.push(main);
    return { photo_key: key, photos: photos.slice(0, PIC_EXTRA), drop };
  }
  if (op === "main") {
    if (!photos.includes(key)) throw new ApiError(404, "not_found");
    photos = photos.filter((x) => x !== key);
    if (main && keepOld) photos = [main, ...photos];
    const drop = main && !keepOld ? [main] : [];
    return { photo_key: key, photos: photos.slice(0, PIC_EXTRA), drop };
  }
  if (op === "del") {
    if (key === main) return { photo_key: photos[0] || "", photos: photos.slice(1), drop: [key] };
    if (!photos.includes(key)) throw new ApiError(404, "not_found");
    return { photo_key: main, photos: photos.filter((x) => x !== key), drop: [key] };
  }
  throw new ApiError(400, "bad_request");
}

function picArgs(b) {
  const op = String(b.op || "");
  const key = String(b.key || "");
  if (!["add", "main", "del"].includes(op) || !/^m[A-Za-z0-9]{31}$/.test(key)) throw new ApiError(400, "bad_media");
  return { op, key };
}

/** Your pictures: add (becomes the main one), make one the main one, or delete one. */
async function mePic(b, who, env) {
  const { op, key } = picArgs(b);
  const fs = await firestore(env);
  const acc = await fs.get(`accounts/${who.uid}`);
  if (!acc) throw new ApiError(404, "not_found");
  if (op === "add") await ownPicture(fs, key, who.uid);
  // v35: one profile picture: a new one replaces it (older ones are deleted), removing it leaves none.
  const main = String(acc.data.photo_key || "");
  const all = [main, ...(Array.isArray(acc.data.photos) ? acc.data.photos.map(String) : [])].filter((x) => x);
  if (op !== "add" && !all.includes(key)) throw new ApiError(404, "not_found");
  const keep = op === "add" || op === "main" ? key : "";
  const c = { photo_key: keep, photos: [], drop: [...new Set(all.filter((x) => x !== keep))] };
  await commitOr(fs, [fs.merge(`accounts/${who.uid}`, { photo_key: c.photo_key, photos: c.photos }, { updateTime: acc.updateTime })], "busy");
  if (c.drop.length) await dropMedia(env, fs, c.drop);
  return json({ ok: true, photo: c.photo_key, photos: c.photos });
}

/** A channel's pictures (the owner, or an admin allowed to change the channel's info). */
async function channelPic(b, who, env) {
  const { op, key } = picArgs(b);
  const id = channelId(b.id);
  const fs = await firestore(env);
  const ch = await staffChannel(fs, id, who.uid, "info");
  if (op === "add") await ownPicture(fs, key, who.uid, true);
  // A moving (GIF) picture is only ever the main one: when another takes its place, it goes.
  const main = String(ch.data.photo_key || "");
  let keepOld = true;
  if (main && op !== "del") {
    const up = await fs.get(`uploads/${mediaIdOf(main)}`);
    if (up && up.data.mime === "image/gif") keepOld = false;
  }
  const c = picChange(ch.data, op, key, keepOld);
  await fs.commit([fs.merge(`channels/${id}`, { photo_key: c.photo_key, photos: c.photos }, { updateTime: ch.updateTime }, { rev: 1 })]);
  if (c.drop.length) await dropMedia(env, fs, c.drop);
  return json({ channel: channelOut(id, { ...ch.data, photo_key: c.photo_key, photos: c.photos }, who.uid) });
}
