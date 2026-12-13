
/* ---------------- bans: 3 days to change our mind, then everything goes ---------------- */
//
// Ban:    signed out at once; the key, the phone id and (network + phone model together) can't
//         sign in or make accounts; the channels show "deleted for breaking the rules" to everyone;
//         nothing is deleted yet (that is the 3-day backup) and the channel names stay reserved.
// Unban within 3 days: everything comes back exactly as it was.
// After 3 days (cron): channels, posts, pictures, subscriptions, sessions and the account are
//         wiped for good; the channel names are blocked forever; the phone stays blocked. The
//         dashboard can still lift the phone block (for a mistake), but the account can't return.

async function adminBan(b, admin, env, fs) {
  const uid = uidOf(b.uid);
  const reason = cleanText(b.reason, 200) || "";
  const acc = await fs.get(`accounts/${uid}`);
  if (!acc) throw new ApiError(404, "not_found");
  if (acc.data.status === "banned") throw new ApiError(409, "already");
  const a = acc.data;
  const chans = (await fs.query("channels", { field: "owner_uid", op: "EQUAL", value: uid }, 50)).filter((c) => !c.data.removed);
  const devices = uniq([a.device_hash, ...(Array.isArray(a.devices_used) ? a.devices_used : [])]).filter((d) => /^[0-9a-f]{64}$/.test(d)).slice(0, 10);
  const devDocs = await fs.batchGet(devices.map((d) => `devices/${d}`));
  const ips = uniq([a.last_ip, a.ip_first, ...devDocs.map((d) => d && d.data.last_ip)]).filter((x) => x && x !== "0.0.0.0").slice(0, 4);
  const models = uniq([a.device_name, ...devDocs.map((d) => d && d.data.name)]).filter(Boolean).slice(0, 4);
  const ipm = [];
  for (const ip of ips) for (const m of models) ipm.push(await hmacHex(env.PEPPER, `ipm|${ip}|${String(m).toLowerCase().trim()}`));
  // v35: the phone's DRM id with each of its models (survives reinstalling, usually a factory reset too).
  const wm = [];
  for (const w of (Array.isArray(a.wdevs) ? a.wdevs : []).filter((x) => /^[0-9a-f]{64}$/.test(x)).slice(0, 5)) {
    for (const m of models) { const p = await wBlockPath(env, w, m); if (p) wm.push(p.slice("blocks/".length)); }
  }
  const now = new Date();
  const purgeAt = new Date(now.getTime() + BAN_DAYS * 86400000);
  const name = [a.first_name, a.last_name].filter(Boolean).join(" ");

  const writes = [
    fs.merge(`accounts/${uid}`, { status: "banned", banned_at: now }),
    fs.set(`bans/${uid}`, {
      uid, name, reason, status: "pending", banned_at: now, purge_at: purgeAt, by: admin.email,
      devices, ipm, wm, ips, models, key_hash: a.key_hash || "", channels: chans.map((c) => Number(c.id)),
      usernames: chans.map((c) => c.data.username).filter(Boolean),
    }),
    ...devices.map((d) => fs.set(`blocks/d_${d}`, { uid, kind: "device", at: now })),
    ...ipm.map((h) => fs.set(`blocks/im_${h}`, { uid, kind: "ip_model", at: now })),
    ...wm.map((h) => fs.set(`blocks/${h}`, { uid, kind: "drm_model", at: now })),
    ...chans.map((c) => fs.merge(`channels/${c.id}`, { banned: true })),
  ];
  if (a.key_hash) writes.push(fs.merge(`key_index/${a.key_hash}`, { uid, banned: true }));
  await fs.commit(writes);
  // Signed out everywhere, now.
  const sessions = await fs.query("sessions", { field: "uid", op: "EQUAL", value: uid }, 200);
  if (sessions.length) await fs.commit(sessions.map((s) => fs.merge(`sessions/${s.id}`, { revoked: true })));
  await pushDrop(fs, uid); // no more notifications on the banned phone
  await banList(env, "add", uid);
  searchCache.clear();
  await audit(fs, admin, "ban", uid, reason);
  return json({ ok: true, purge_at: purgeAt.getTime(), channels: chans.length, devices: devices.length, ip_model: ipm.length });
}

async function adminUnban(b, admin, env, fs) {
  const uid = uidOf(b.uid);
  const ban = await fs.get(`bans/${uid}`);
  if (!ban) throw new ApiError(404, "not_found");
  const d = ban.data;
  const blocks = [...(d.devices || []).map((x) => `blocks/d_${x}`), ...(d.ipm || []).map((x) => `blocks/im_${x}`), ...(d.wm || []).map((x) => `blocks/${x}`)];
  const now = new Date();
  if (d.status === "pending") {
    // Within the 3 days: everything back as it was.
    const chans = await fs.batchGet((d.channels || []).map((id) => `channels/${id}`));
    const writes = [
      ...blocks.map((p) => fs.del(p)),
      fs.merge(`bans/${uid}`, { status: "lifted", lifted_at: now, lifted_by: admin.email }),
    ];
    const acc = await fs.get(`accounts/${uid}`);
    if (acc) writes.push(fs.merge(`accounts/${uid}`, { status: "active" }));
    if (d.key_hash) writes.push(fs.merge(`key_index/${d.key_hash}`, { uid, banned: false }));
    chans.forEach((c, i) => { if (c && !c.data.removed) writes.push(fs.merge(`channels/${d.channels[i]}`, { banned: false })); });
    await fs.commit(writes);
    await banList(env, "remove", uid);
    searchCache.clear();
    await audit(fs, admin, "unban", uid, "restored");
    return json({ ok: true, restored: true });
  }
  if (d.status === "final" || d.status === "purging") {
    // Too late for the account (it is gone); only the phone block can be lifted, for a mistake.
    const writes = [...blocks.map((p) => fs.del(p)), fs.merge(`bans/${uid}`, { status: "unblocked", lifted_at: now, lifted_by: admin.email })];
    if (d.key_hash) writes.push(fs.del(`key_index/${d.key_hash}`));
    await fs.commit(writes);
    await banList(env, "remove", uid);
    await audit(fs, admin, "unblock_device", uid, "");
    return json({ ok: true, restored: false });
  }
  throw new ApiError(409, "already");
}

/** Bans whose 3 days are over: the channels become tombstones, cleaning jobs do the rest. */
async function startPurges(env, fs, limit) {
  const pend = await fs.query("bans", { field: "status", op: "EQUAL", value: "pending" }, 20);
  const now = Date.now();
  let started = 0;
  for (const ban of pend) {
    if (fs.calls > limit - 6) break;
    if (new Date(ban.data.purge_at).getTime() > now) continue;
    const uid = ban.id;
    const ids = ban.data.channels || [];
    const chans = await fs.batchGet(ids.map((id) => `channels/${id}`));
    const writes = [];
    chans.forEach((c, i) => { if (c && !c.data.removed) writes.push(...tombWrites(fs, ids[i], c, "violation", "ban")); });
    writes.push(fs.set(`jobs/a_${uid}`, { kind: "account", uid, created_at: new Date() }));
    writes.push(fs.merge(`bans/${uid}`, { status: "final", purged_at: new Date() }));
    const acc = await fs.get(`accounts/${uid}`);
    if (acc) writes.push(fs.merge(`accounts/${uid}`, { status: "purging" }));
    for (let i = 0; i < writes.length; i += 400) await fs.commit(writes.slice(i, i + 400));
    started++;
  }
  return started;
}

/* ---------------- cleaning jobs (resumable: each run does what fits, the next run continues) ---------------- */

/**
 * jobs/c_<channel>: wipe a deleted channel's posts and pictures, then its picture.
 * jobs/a_<uid>:     wipe an account: its notifications, subscriptions, sessions, reactions, uploads, then the account.
 * jobs/p_<id>:      put one phone token on (or take it off) a list of channel topics.
 * [limit] = how many requests to Google this run may make (Cloudflare allows 50 on the free plan).
 */
async function runJobs(env, fsIn, limit = 40) {
  const fs = fsIn || (await firestore(env));
  const jobs = await fs.query("jobs", null, 10);
  let done = 0;
  for (const job of jobs) {
    while (fs.calls < limit - 5) {
      const k = job.data.kind;
      const finished = k === "channel" ? await channelJobStep(env, fs, job) : k === "push" ? await pushJobStep(env, fs, job, limit) : k === "wpsend" ? await webJobStep(env, fs, job) : await accountJobStep(env, fs, job);
      if (finished) {
        done++;
        break;
      }
    }
    if (fs.calls >= limit - 5) break;
  }
  return done;
}

async function channelJobStep(env, fs, job) {
  const id = Number(job.data.channel);
  const rx = await fs.query("myrx", { field: "ch", op: "EQUAL", value: id }, 200);
  if (rx.length) {
    await fs.commit(rx.map((d) => fs.del(`myrx/${d.id}`)));
    return false;
  }
  for (const sub of ["members", "bans"]) {
    const rows = await fs.query(sub, null, 300, { parent: `channels/${id}` });
    if (rows.length) {
      await fs.commit(rows.map((r) => fs.del(`channels/${id}/${sub}/${r.id}`)));
      return false;
    }
  }
  const posts = await fs.query("posts", null, 100, { parent: `channels/${id}` });
  if (posts.length) {
    await dropMedia(env, fs, posts.map((p) => p.data.media && p.data.media.id).filter(Boolean));
    await fs.commit(posts.map((p) => fs.del(`channels/${id}/posts/${p.id}`)));
    return false;
  }
  if (job.data.photo_key) await dropMedia(env, fs, [job.data.photo_key]);
  if (Array.isArray(job.data.photos) && job.data.photos.length) await dropMedia(env, fs, job.data.photos.map(String).slice(0, 9));
  await fs.commit([fs.del(`jobs/${job.id}`)]);
  return true;
}

async function accountJobStep(env, fs, job) {
  const uid = job.data.uid;
  if (await pushDrop(fs, uid)) return false; // first: its phone leaves every topic
  const subs = await fs.query("subscriptions", { field: "uid", op: "EQUAL", value: uid }, 100);
  if (subs.length) {
    const chans = await fs.batchGet(subs.map((s) => `channels/${s.data.channel}`));
    const writes = [];
    subs.forEach((s, i) => {
      writes.push(fs.del(`subscriptions/${s.id}`));
      if (Number(s.data.channel) !== OFFICIAL_ID) writes.push(fs.del(`channels/${s.data.channel}/members/${uid}`));
      const c = chans[i];
      if (c && !c.data.removed && c.data.owner_uid !== uid && Number(s.data.channel) !== OFFICIAL_ID) {
        writes.push(fs.increment(`channels/${s.data.channel}`, "subscribers", -1));
      }
    });
    await fs.commit(writes);
    return false;
  }
  const sessions = await fs.query("sessions", { field: "uid", op: "EQUAL", value: uid }, 200);
  if (sessions.length) {
    await fs.commit(sessions.map((s) => fs.del(`sessions/${s.id}`)));
    return false;
  }
  const rx = await fs.query("myrx", { field: "uid", op: "EQUAL", value: uid }, 200);
  if (rx.length) {
    await fs.commit(rx.map((d) => fs.del(`myrx/${d.id}`)));
    return false;
  }
  const ups = await fs.query("uploads", { field: "uid", op: "EQUAL", value: uid }, 100);
  if (ups.length) {
    await dropMedia(env, fs, ups.map((u) => u.id));
    return false;
  }
  // Last: the account (a banned key keeps its "banned" mark in key_index, without the account).
  await fs.commit([fs.del(`accounts/${uid}`), fs.del(`jobs/${job.id}`)]);
  return true;
}

/** Tombstones older than 30 days: their last subscriptions, then the tombstone itself. */
async function cleanTombs(env, fs, limit) {
  const old = new Date(Date.now() - TOMB_DAYS * 86400000);
  const tombs = await fs.query("channels", { field: "removed_at", op: "LESS_THAN", value: old }, 10);
  for (const t of tombs) {
    if (fs.calls > limit - 3) break;
    const subs = await fs.query("subscriptions", { field: "channel", op: "EQUAL", value: Number(t.id) }, 300);
    const writes = subs.map((s) => fs.del(`subscriptions/${s.id}`));
    if (subs.length < 300) writes.push(fs.del(`channels/${t.id}`));
    if (writes.length) await fs.commit(writes);
  }
}

/** Every 10 minutes (Cloudflare Cron Trigger). */
async function cron(env) {
  const limit = Number(env.SUBREQ_LIMIT || 40);
  const fs = await firestore(env);
  const out = { purges: 0, jobs: 0 };
  try {
    out.purges = await startPurges(env, fs, limit);
    if (fs.calls < limit - 10) out.sd = await sdSweep(env, fs, limit);
    if (fs.calls < limit - 12) out.inactive = await inactiveSweep(env, fs, limit);
    if (fs.calls < limit - 6) out.seen = await seenBackfill(env, fs);
    if (fs.calls < limit - 6) out.pid = await pidBackfill(env, fs, limit);
    if (fs.calls < limit - 4) out.offUser = await officialUsername(env, fs);
    if (fs.calls < limit - 6) out.videos = await videoSweep(env, fs, limit);
    if (fs.calls < limit - 6) out.files = await fileSweep(env, fs, limit);
    if (fs.calls < limit - 8) out.stories = await storySweep(env, fs, limit);
    if (fs.calls < limit - 10) out.autodel = await autodelSweep(env, fs, limit);
    if (fs.calls < limit - 8) out.vrvideo = await vrVideoSweep(env, fs, limit);
    if (fs.calls < limit - 12) out.sched = await schedFire(env, null, 4);
    out.jobs = await runJobs(env, fs, limit);
    if (fs.calls < limit - 3) await cleanTombs(env, fs, limit);
  } catch (e) {
    count("cron_err");
    console.error("cron", e && e.message);
  }
  count("cron_runs");
  await flushMetrics(env, fs, true);
  return out;
}
