/* ---------------- channel interests, targeted ads, verification ----------------
 * Every new channel picks ONE interest (required). It is kept on the channel and in the
 * "interested channels" table ad_interests/<channel> { channel, interest, at }, with a count per
 * interest in stats/interests. An ad picks the interests it is for: it is shown only in channels
 * with one of them (an ad with none is shown everywhere). Nothing about the reader is used.
 * The dashboard verifies channels (the gold badge) and sets the dollar price in dinars.
 */

const INTERESTS = [
  ["tech", "تكنولوجيا", "Technology"], ["programming", "برمجة", "Programming"], ["security", "الأمن السيبراني", "Cyber security"],
  ["design", "تصميم وفوتوشوب", "Design"], ["games", "ألعاب", "Games"], ["mobile", "هواتف وأجهزة", "Phones & devices"],
  ["news", "أخبار", "News"], ["politics", "سياسة", "Politics"], ["sports", "رياضة", "Sports"],
  ["cooking", "طبخ", "Cooking"], ["fashion", "أزياء وملابس", "Fashion"], ["beauty", "جمال وعناية", "Beauty"],
  ["health", "صحة ولياقة", "Health & fitness"], ["education", "تعليم (جامعة، كلية، مدرسة، معهد)", "Education"],
  ["arts", "فنون جميلة", "Fine arts"], ["books", "كتب وثقافة", "Books & culture"], ["religion", "ديني", "Religion"],
  ["entertainment", "ترفيه", "Entertainment"], ["music", "موسيقى", "Music"], ["photography", "تصوير", "Photography"],
  ["cars", "سيارات", "Cars"], ["travel", "سفر وسياحة", "Travel"], ["business", "أعمال وتجارة", "Business"],
  ["realestate", "عقارات", "Real estate"], ["crypto", "عملات رقمية", "Crypto"], ["jobs", "وظائف", "Jobs"],
  ["kids", "عائلة وأطفال", "Family & kids"], ["other", "أخرى", "Other"],
];
const INTEREST_KEYS = INTERESTS.map((x) => x[0]);
const AD_PRICES = { 24: 10, 48: 20, 72: 35 };
const AD_MAIL = "PasskalSupport@gmail.com";

function interestArg(v) {
  const k = String(v || "");
  if (!INTEREST_KEYS.includes(k)) throw new ApiError(400, "bad_interest");
  return k;
}

/** Owner: the channel's interest (required once after creating it; can be changed later). */
async function channelInterest(b, who, env) {
  const id = channelId(b.id);
  const k = interestArg(b.interest);
  const fs = await firestore(env);
  const ch = await ownedChannel(fs, id, who.uid);
  const old = String(ch.data.interest || "");
  if (old === k) return json({ ok: true, interest: k });
  const inc = { [k]: 1 };
  if (old && INTEREST_KEYS.includes(old)) inc[old] = -1;
  await fs.commit([
    fs.merge(`channels/${id}`, { interest: k }, { updateTime: ch.updateTime }),
    fs.set(`ad_interests/${id}`, { channel: id, interest: k, at: new Date() }),
    fs.merge("stats/interests", {}, null, inc),
  ]);
  interestCache.set(id, { k, at: Date.now() });
  return json({ ok: true, interest: k });
}

const interestCache = new Map();

async function interestOf(fs, id) {
  const hit = interestCache.get(id);
  if (hit && Date.now() - hit.at < 600000) return hit.k;
  const ch = await fs.get(`channels/${id}`);
  const k = ch ? String(ch.data.interest || "") : "";
  if (interestCache.size > 5000) interestCache.clear();
  interestCache.set(id, { k, at: Date.now() });
  return k;
}

/** Every ad for this channel (made for its interest first, then those for every channel). */
function adsFor(list, k) {
  const now = Date.now();
  const live = list.filter((a) => a.until > now);
  const mine = live.filter((a) => a.interests.length && k && a.interests.includes(k)).sort((a, b2) => b2.until - a.until);
  const all = live.filter((a) => !a.interests.length).sort((a, b2) => b2.until - a.until);
  return (mine.length ? mine : all).slice(0, 8);
}

/** The ad for this channel: one made for its interest, otherwise one for every channel, or none. */
function adFor(list, k) {
  const now = Date.now();
  const live = list.filter((a) => a.until > now);
  const mine = live.filter((a) => a.interests.length && k && a.interests.includes(k));
  const all = live.filter((a) => !a.interests.length);
  const pick = (mine.length ? mine : all).sort((a, b2) => b2.until - a.until);
  return pick[0] || null;
}

/** For the Passkal Ads page (public): prices, the dollar in dinars, the interests, the mail. */
async function adsPublic(env) {
  const fs = await firestore(env, { quiet: true });
  const cfg = await fs.get("config/ads");
  return json({
    rate: Number(cfg && cfg.data.rate) || 0, rate_at: cfg ? ms(cfg.data.updated_at) : 0,
    prices: AD_PRICES, mail: AD_MAIL,
    interests: INTERESTS.map(([k, ar, en]) => ({ k, ar, en })),
  });
}

/** Dashboard: today's dollar price in Iraqi dinars (for 1 $). */
async function adminAdsRate(b, admin, fs) {
  const rate = Math.round(Number(b.rate));
  if (!Number.isFinite(rate) || rate < 500 || rate > 10000) throw new ApiError(400, "bad_rate");
  await fs.commit([fs.set("config/ads", { rate, updated_at: new Date() })]);
  await audit(fs, admin, "ads_rate", String(rate), "");
  return json({ ok: true, rate });
}

/** Dashboard: how many channels are in each interest (the "interested channels" table). */
async function adminInterests(fs) {
  const st = await fs.get("stats/interests");
  const d = st ? st.data : {};
  const cfg = await fs.get("config/ads");
  return json({
    interests: INTERESTS.map(([k, ar]) => ({ k, ar, n: Math.max(0, Number(d[k] || 0)) })),
    rate: Number(cfg && cfg.data.rate) || 0,
  });
}

/** Dashboard: verify a channel (the gold badge), or take it back. By id or @username. */
async function adminVerify(b, admin, fs) {
  let id = 0;
  const u = String(b.username || "").replace(/^@/, "").toLowerCase();
  if (u) {
    const n = await fs.get(`usernames/${u}`);
    if (!n || n.data.kind !== "channel") throw new ApiError(404, "not_found");
    id = Number(n.data.owner);
  } else id = channelId(b.id);
  const ch = await fs.get(`channels/${id}`);
  if (!ch || ch.data.removed) throw new ApiError(404, "not_found");
  if (b.on === undefined) return json({ channel: adminChannelRow(id, ch.data) });
  const on = !!b.on;
  await fs.commit([fs.merge(`channels/${id}`, { verified: on, verified_at: on ? new Date() : null }, null, { rev: 1 })]);
  searchCache.clear();
  await audit(fs, admin, on ? "verify" : "unverify", String(id), ch.data.title || "");
  return json({ ok: true, channel: adminChannelRow(id, { ...ch.data, verified: on }) });
}

/** Dashboard: verify a person's account (the gold badge next to their name), by their account ID. */
async function adminVerifyUser(b, admin, fs) {
  let uid = String(b.uid || "");
  if (!uid) {
    const digits = String(b.pid || "").replace(/\D/g, "");
    if (!digits || digits.length > 16) throw new ApiError(400, "bad_id");
    const p = await fs.get(`pids/${digits}`);
    if (!p) throw new ApiError(404, "not_found");
    uid = String(p.data.uid || "");
  }
  const acc = await fs.get(`accounts/${uid}`);
  if (!acc) throw new ApiError(404, "not_found");
  const row = (d) => ({ uid, name: personName(d) || "Passkal", pid: d.pid || "", photo: d.photo_key || "", verified: !!d.verified, status: d.status || "active" });
  if (b.on === undefined) return json({ user: row(acc.data) });
  const on = !!b.on;
  await fs.commit([fs.merge(`accounts/${uid}`, { verified: on, verified_at: on ? new Date() : null })]);
  await audit(fs, admin, on ? "verify_user" : "unverify_user", uid, personName(acc.data) || "");
  return json({ ok: true, user: row({ ...acc.data, verified: on }) });
}

async function adminVerifiedUsers(fs) {
  const list = await fs.query("accounts", { field: "verified", op: "EQUAL", value: true }, 200);
  return json({ users: list.map((d) => ({ uid: d.id, name: personName(d.data) || "Passkal", pid: d.data.pid || "", photo: d.data.photo_key || "" })) });
}

async function adminVerified(fs) {
  const list = await fs.query("channels", { field: "verified", op: "EQUAL", value: true }, 200);
  return json({ channels: list.filter((c) => !c.data.removed).map((c) => adminChannelRow(c.id, c.data)) });
}
