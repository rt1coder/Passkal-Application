
/* ---------------- app releases: the APK on the official website ---------------- */
// The dashboard uploads an APK; the server checks it is signed with OUR key (OFFICIAL_SIGS) before it goes
// online, keeps it on R2, and serves it at /dl/passkal.apk. "Lowest allowed version" turns older or
// unknown copies off: they get "update_required" and the app shows a download screen.

const APK_MAX = 95 * 1024 * 1024;
const REL_KEY = "app_release";
const REL_NOTES_MAX = 500;
let relCache = { at: 0, v: null };

async function releaseMeta(env, fresh) {
  if (!fresh && Date.now() - relCache.at < 60000) return relCache.v;
  let v = null;
  try {
    v = JSON.parse((await env.LIMITS.get(REL_KEY)) || "null");
  } catch {}
  relCache = { at: Date.now(), v };
  return v;
}

/** Called with every app request: too old a version is turned away (only once a lowest version is set). */
async function checkVersion(request, env) {
  const m = await releaseMeta(env);
  const min = (m && m.min) || 0;
  if (!min) return;
  const code = Number(request.headers.get("X-App-Ver") || 0);
  if (!Number.isFinite(code) || code < min) throw new ApiError(426, "update_required");
}

function releaseOut(m) {
  const links = m.links || {};
  return {
    name: m.name, code: m.code, size: m.size, sha256: m.sha256, sig: m.sig, notes: m.notes || "", at: m.at, min: m.min || 0,
    url: m.site_on === false ? "" : "/dl/passkal.apk", pkg: m.pkg || "", site_on: m.site_on !== false,
    links: { gp: links.gp || "", ag: links.ag || "" },
  };
}

let mirrorCache = { at: 0, sha: null };

async function releaseMirror(env) {
  if (Date.now() - mirrorCache.at < 60000) return mirrorCache.sha;
  try {
    const fs = await firestore(env);
    const d = await fs.get("config/release");
    mirrorCache = { at: Date.now(), sha: d ? String(d.data.sha256 || "") : "" };
  } catch {
    mirrorCache = { at: Date.now(), sha: null };
  }
  return mirrorCache.sha;
}

async function releaseGet(env) {
  const m = await releaseMeta(env, true);
  if (!m) return json({ none: true });
  const mirror = await releaseMirror(env);
  return json({ ...releaseOut(m), agree: mirror === null ? null : mirror === m.sha256 });
}

async function releaseDownload(env, request) {
  const m = await releaseMeta(env, true);
  if (!m) return json({ error: "not_found" }, 404);
  if (m.site_on === false) return json({ error: "site_off", links: releaseOut(m).links }, 410);
  const base = {
    "Content-Type": "application/vnd.android.package-archive",
    "Content-Disposition": `attachment; filename="Passkal-${m.name.replace(/[^0-9A-Za-z._-]/g, "")}.apk"`,
    "Cache-Control": "public, max-age=300",
    "X-Content-Type-Options": "nosniff",
    "Accept-Ranges": "bytes",
    "ETag": `"${m.sha256}"`,
    "X-Sha256": m.sha256,
  };
  const r = request ? parseRange(request.headers.get("Range"), m.size) : null;
  if (r === "bad") return new Response(null, { status: 416, headers: { ...base, "Content-Range": `bytes */${m.size}` } });
  if (request && request.method === "HEAD") return new Response(null, { status: 200, headers: { ...base, "Content-Length": String(m.size) } });
  if (r) {
    const obj = await env.MEDIA.get(m.file, { range: { offset: r.start, length: r.end - r.start + 1 } });
    if (!obj) return json({ error: "not_found" }, 404);
    return new Response(obj.body, { status: 206, headers: { ...base, "Content-Length": String(r.end - r.start + 1), "Content-Range": `bytes ${r.start}-${r.end}/${m.size}` } });
  }
  const obj = await env.MEDIA.get(m.file);
  if (!obj) return json({ error: "not_found" }, 404);
  return new Response(obj.body, { headers: { ...base, "Content-Length": String(m.size) } });
}

async function releaseSaveMirror(fs, m) {
  await fs.commit([fs.set("config/release", { code: m.code, name: m.name, sha256: m.sha256, sig: m.sig, size: m.size, min: m.min || 0, site_on: m.site_on !== false, at: new Date(m.at || Date.now()) })]);
  mirrorCache = { at: 0, sha: null };
}

async function adminAppLinks(b, admin, env, fs) {
  const m = await releaseMeta(env, true);
  if (!m) throw new ApiError(400, "no_release");
  const gp = String(b.gp || "").trim();
  const ag = String(b.ag || "").trim();
  if (gp && !/^https:\/\/play\.google\.com\/store\/apps\/details\?id=[A-Za-z0-9._]{3,100}(&[A-Za-z0-9=_.-]{0,60})?$/.test(gp)) throw new ApiError(400, "bad_link");
  if (ag && !/^https:\/\/appgallery\.(huawei\.com|cloud\.huawei\.com)\/[A-Za-z0-9#/?=&._-]{1,200}$/.test(ag)) throw new ApiError(400, "bad_link");
  const siteOn = b.site_on !== false;
  if (!siteOn && !gp && !ag) throw new ApiError(400, "links_needed");
  m.links = { gp, ag };
  m.site_on = siteOn;
  await env.LIMITS.put(REL_KEY, JSON.stringify(m));
  relCache = { at: 0, v: null };
  await releaseSaveMirror(fs, m);
  await audit(fs, admin, "app_links", siteOn ? "site_on" : "site_off", [gp, ag].filter(Boolean).join(" ").slice(0, 300));
  return json(releaseOut(m));
}

/* ---------- reading versionCode / versionName / package from the APK's binary AndroidManifest.xml ---------- */

async function apkManifest(b) {
  let eocd = -1;
  for (let i = b.length - 22; i >= Math.max(0, b.length - 65557); i--) {
    if (u32(b, i) === 0x06054b50) { eocd = i; break; }
  }
  if (eocd < 0) return null;
  const cdSize = u32(b, eocd + 12), cdOff = u32(b, eocd + 16);
  let p = cdOff;
  const stop = cdOff + cdSize;
  while (p + 46 <= stop && u32(b, p) === 0x02014b50) {
    const method = u16(b, p + 10), csize = u32(b, p + 20), nlen = u16(b, p + 28), xlen = u16(b, p + 30), clen = u16(b, p + 32);
    const local = u32(b, p + 42);
    const name = new TextDecoder().decode(b.subarray(p + 46, p + 46 + nlen));
    p += 46 + nlen + xlen + clen;
    if (name !== "AndroidManifest.xml") continue;
    if (u32(b, local) !== 0x04034b50) return null;
    const data = local + 30 + u16(b, local + 26) + u16(b, local + 28);
    let raw = b.subarray(data, data + csize);
    if (method === 8) raw = await inflateRaw(raw);
    else if (method !== 0) return null;
    return axmlManifest(raw);
  }
  return null;
}

function axmlManifest(x) {
  if (x.length < 8 || u16(x, 0) !== 0x0003) return null;
  let strings = [], resIds = [];
  let o = u16(x, 2);
  while (o + 8 <= x.length) {
    const type = u16(x, o), hsize = u16(x, o + 2), size = u32(x, o + 4);
    if (size < 8 || o + size > x.length) return null;
    if (type === 0x0001) strings = axmlStrings(x, o);
    else if (type === 0x0180) for (let i = o + hsize; i + 4 <= o + size; i += 4) resIds.push(u32(x, i));
    else if (type === 0x0102) {
      const nameIdx = u32(x, o + 20);
      if (strings[nameIdx] !== "manifest") return null;
      const attrStart = u16(x, o + 24), attrSize = u16(x, o + 26), count = u16(x, o + 28);
      const out = { pkg: "", code: 0, name: "" };
      for (let i = 0; i < count; i++) {
        const a = o + 16 + attrStart + i * attrSize;
        const an = u32(x, a + 4), raw = u32(x, a + 8), dtype = x[a + 15], data = u32(x, a + 16);
        const key = strings[an] || "";
        const rid = resIds[an] || 0;
        if (key === "versionCode" || rid === 0x0101021b) out.code = dtype === 0x03 ? Number(strings[data] || 0) : data;
        else if (key === "versionName" || rid === 0x0101021c) out.name = raw !== 0xffffffff ? strings[raw] || "" : dtype === 0x03 ? strings[data] || "" : String(data);
        else if (key === "package") out.pkg = raw !== 0xffffffff ? strings[raw] || "" : "";
      }
      return out;
    }
    o += size;
  }
  return null;
}

function axmlStrings(x, o) {
  const count = u32(x, o + 8), flags = u32(x, o + 16), start = u32(x, o + 20);
  const utf8 = (flags & 0x100) !== 0;
  const offs = o + u16(x, o + 2);
  const base = o + start;
  const out = [];
  for (let i = 0; i < count; i++) {
    let p = base + u32(x, offs + i * 4);
    try {
      if (utf8) {
        let n = x[p++]; if (n & 0x80) n = ((n & 0x7f) << 8) | x[p++];
        let bl = x[p++]; if (bl & 0x80) bl = ((bl & 0x7f) << 8) | x[p++];
        out.push(new TextDecoder().decode(x.subarray(p, p + bl)));
      } else {
        let n = u16(x, p); p += 2;
        if (n & 0x8000) { n = ((n & 0x7fff) << 16) | u16(x, p); p += 2; }
        let sstr = "";
        for (let k = 0; k < n; k++) sstr += String.fromCharCode(u16(x, p + k * 2));
        out.push(sstr);
      }
    } catch {
      out.push("");
    }
  }
  return out;
}

/** Dashboard: upload a new version (raw APK body; name / code / notes in headers). */
async function adminAppUpload(request, admin, env, fs) {
  const hName = (() => { try { return decodeURIComponent(request.headers.get("X-Ver-Name") || ""); } catch { return ""; } })().trim();
  const hCode = Number(request.headers.get("X-Ver-Code") || 0);
  let notes = "";
  try { notes = decodeURIComponent(request.headers.get("X-Notes") || ""); } catch {}
  notes = notes.replace(/[\u0000-\u0008\u000B-\u001F<>]/g, "").trim().slice(0, REL_NOTES_MAX);
  const len = Number(request.headers.get("Content-Length") || 0);
  if (len > APK_MAX) throw new ApiError(413, "too_big");
  const buf = new Uint8Array(await request.arrayBuffer());
  if (buf.length === 0) throw new ApiError(400, "empty");
  if (buf.length > APK_MAX) throw new ApiError(413, "too_big");
  if (!(buf[0] === 0x50 && buf[1] === 0x4b && buf[2] === 3 && buf[3] === 4)) throw new ApiError(400, "not_apk");
  const sig = await apkSigner(buf);
  if (!sig) throw new ApiError(400, "apk_unsigned");
  const allowed = String(env.OFFICIAL_SIGS || "").split(",").map((x) => x.trim()).filter(Boolean);
  if (allowed.length && !allowed.includes(sig)) throw new ApiError(400, "apk_unofficial");
  const man = await apkManifest(buf);
  if (!man || !man.code) throw new ApiError(400, "bad_apk");
  const wantPkg = String(env.APP_PACKAGE || "com.Passkalchannel");
  if (man.pkg && man.pkg !== wantPkg) throw new ApiError(400, "wrong_package");
  const code = man.code;
  const name = String(man.name || hName || String(code)).replace(/[^0-9A-Za-z._-]/g, "").slice(0, 20) || String(code);
  if (hCode && hCode !== code) throw new ApiError(400, "version_mismatch");
  if (!Number.isInteger(code) || code < 1 || code > 2100000000) throw new ApiError(400, "bad_version");

  const old = await releaseMeta(env, true);
  if (old && code <= old.code) throw new ApiError(409, "version_old");
  const sha256 = hex(new Uint8Array(await crypto.subtle.digest("SHA-256", buf)));
  const file = `app/passkal-${code}-${sha256.slice(0, 12)}.apk`;
  await env.MEDIA.put(file, buf, { httpMetadata: { contentType: "application/vnd.android.package-archive" } });
  const meta = { name, code, size: buf.length, sha256, sig, notes, at: Date.now(), file, min: (old && old.min) || 0, pkg: man.pkg || wantPkg,
    links: (old && old.links) || { gp: "", ag: "" }, site_on: !(old && old.site_on === false) };
  await env.LIMITS.put(REL_KEY, JSON.stringify(meta));
  relCache = { at: 0, v: null };
  await releaseSaveMirror(fs, meta);
  // Only the newest APK is kept: every older copy in storage is deleted now.
  let removed = 0;
  try {
    const stale = new Set();
    if (old && old.file && old.file !== file) stale.add(old.file);
    let cursor;
    for (let i = 0; i < 10; i++) {
      const page = await env.MEDIA.list({ prefix: "app/", cursor });
      for (const o of page.objects || []) if (o.key !== file) stale.add(o.key);
      if (!page.truncated) break;
      cursor = page.cursor;
    }
    if (stale.size) await env.MEDIA.delete([...stale]);
    removed = stale.size;
  } catch {}
  await audit(fs, admin, "app_upload", name, String(code));
  return json({ ...releaseOut(meta), removed });
}

/** Dashboard: lowest version still allowed to use the app (0 = all). */
async function adminAppMin(b, admin, env, fs) {
  const m = await releaseMeta(env, true);
  if (!m) throw new ApiError(400, "no_release");
  const min = Number(b.min);
  if (!Number.isInteger(min) || min < 0 || min > m.code) throw new ApiError(400, "bad_version");
  m.min = min;
  await env.LIMITS.put(REL_KEY, JSON.stringify(m));
  relCache = { at: 0, v: null };
  await releaseSaveMirror(fs, m);
  await audit(fs, admin, "app_min", "", String(min));
  return json(releaseOut(m));
}

/* ---------- reading the APK's signing certificate (v2/v3 block, else v1 META-INF/*.RSA|DSA|EC) ---------- */

function u16(b, o) { return b[o] | (b[o + 1] << 8); }
function u32(b, o) { return (b[o] | (b[o + 1] << 8) | (b[o + 2] << 16) | (b[o + 3] << 24)) >>> 0; }

async function apkSigner(b) {
  // End of central directory (last 64 KB + 22 bytes).
  let eocd = -1;
  for (let i = b.length - 22; i >= Math.max(0, b.length - 65557); i--) {
    if (u32(b, i) === 0x06054b50) { eocd = i; break; }
  }
  if (eocd < 0) return null;
  const cdSize = u32(b, eocd + 12), cdOff = u32(b, eocd + 16);
  if (cdOff + cdSize > b.length) return null;
  const der = v2Cert(b, cdOff) || await v1Cert(b, cdOff, cdSize);
  if (!der) return null;
  return hex(new Uint8Array(await crypto.subtle.digest("SHA-256", der)));
}

function v2Cert(b, cdOff) {
  if (cdOff < 32) return null;
  const magic = new TextDecoder().decode(b.subarray(cdOff - 16, cdOff));
  if (magic !== "APK Sig Block 42") return null;
  const size = u32(b, cdOff - 24); // low 32 bits are enough under 4 GB
  const start = cdOff - size - 8;
  if (start < 0) return null;
  let p = start + 8;
  const end = cdOff - 24;
  const found = {};
  while (p + 12 <= end) {
    const len = u32(b, p); // u64 length, low part
    const id = u32(b, p + 8);
    const val = p + 12, valEnd = p + 8 + len;
    if (len < 4 || valEnd > end) break;
    if (id === 0x7109871a || id === 0xf05368c0) found[id] = [val, valEnd];
    p = valEnd;
  }
  const pick = found[0xf05368c0] || found[0x7109871a];
  if (!pick) return null;
  try {
    let q = pick[0];
    q += 4; // signers sequence length
    q += 4; // first signer length
    q += 4; // signed data length
    const digestsLen = u32(b, q); q += 4 + digestsLen;
    q += 4; // certificates sequence length
    const certLen = u32(b, q); q += 4;
    if (certLen < 16 || q + certLen > pick[1]) return null;
    return b.slice(q, q + certLen);
  } catch {
    return null;
  }
}

async function v1Cert(b, cdOff, cdSize) {
  let p = cdOff;
  const stop = cdOff + cdSize;
  while (p + 46 <= stop && u32(b, p) === 0x02014b50) {
    const method = u16(b, p + 10), csize = u32(b, p + 20), nlen = u16(b, p + 28), xlen = u16(b, p + 30), clen = u16(b, p + 32);
    const local = u32(b, p + 42);
    const name = new TextDecoder().decode(b.subarray(p + 46, p + 46 + nlen));
    p += 46 + nlen + xlen + clen;
    if (!/^META-INF\/[^/]+\.(RSA|DSA|EC)$/i.test(name)) continue;
    if (u32(b, local) !== 0x04034b50) return null;
    const data = local + 30 + u16(b, local + 26) + u16(b, local + 28);
    let raw = b.subarray(data, data + csize);
    if (method === 8) raw = await inflateRaw(raw);
    else if (method !== 0) return null;
    return pkcs7FirstCert(raw);
  }
  return null;
}

async function inflateRaw(bytes) {
  const ds = new DecompressionStream("deflate-raw");
  const out = new Response(new Blob([bytes]).stream().pipeThrough(ds));
  return new Uint8Array(await out.arrayBuffer());
}

/** DER: ContentInfo → [0] → SignedData → certificates [0] → first Certificate (its full bytes). */
function pkcs7FirstCert(d) {
  function tlv(o) {
    const tag = d[o];
    let len = d[o + 1], hl = 2;
    if (len & 0x80) {
      const n = len & 0x7f;
      len = 0;
      for (let i = 0; i < n; i++) len = len * 256 + d[o + 2 + i];
      hl = 2 + n;
    }
    return { tag, start: o, body: o + hl, end: o + hl + len };
  }
  try {
    const ci = tlv(0); if (ci.tag !== 0x30) return null;
    const oid = tlv(ci.body);
    const ex = tlv(oid.end); if (ex.tag !== 0xa0) return null;
    const sd = tlv(ex.body); if (sd.tag !== 0x30) return null;
    let x = tlv(sd.body); // version
    x = tlv(x.end); // digest algorithms
    x = tlv(x.end); // content info
    x = tlv(x.end); // certificates [0]
    if (x.tag !== 0xa0) return null;
    const cert = tlv(x.body);
    if (cert.tag !== 0x30 || cert.end > d.length) return null;
    return d.slice(cert.start, cert.end);
  } catch {
    return null;
  }
}
