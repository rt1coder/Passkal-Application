/* ---------------- files: up to 3 GB (apps up to 1 GB), sent in 8 MB pieces to R2 ---------------- */
//
// What is closed here (known attacks on messengers):
// - A program dressed as a video or a picture (Telegram "EvilVideo", 2024): the type comes from the bytes,
//   never from what the phone says. A name that says .mp4 / .jpg / .pdf / .docx must carry those bytes.
//   A program (APK, EXE, ELF, DEX, a ZIP holding an Android app) must carry its real name.
// - Names turned around with hidden direction marks (RLO "photo_gnp.js", 2017): every hidden mark,
//   control character and look-alike space is removed; slashes and dots at the ends too.
// - A risky type missing from a list (Telegram Desktop ".pyzw", 2024): the app warns for every type that
//   is not on a short list of plain documents, instead of keeping a list of bad ones.
// - Files changed on the phone by other apps (Media File Jacking, 2019): the app keeps files in its own
//   private storage only and hands them out read-only.
// - Downloads are always served as plain bytes ("attachment", nosniff, sandbox): nothing runs in a browser.

const BIGFILE_MAX = 3 * 1024 * 1024 * 1024;
const FILE_APK_MAX = 1024 * 1024 * 1024;
const FILE_PART = 8 * 1024 * 1024;
const FILES_PER_DAY = 10;
const FILE_SLOTS = 20;

const APK_EXT = ["apk", "apks", "xapk", "apkm", "aab"];
const ZIP_EXT = [...APK_EXT, "zip", "jar", "docx", "xlsx", "pptx", "odt", "ods", "odp", "odg", "epub", "ipa", "kmz", "cbz", "aar", "whl", "nupkg", "xpi", "vsix", "3mf", "pyz", "pyzw", "appx", "msix", "sketch", "xd", "procreate"];
const TEXT_EXT = ["txt", "md", "csv", "tsv", "json", "xml", "html", "htm", "css", "js", "mjs", "cjs", "ts", "tsx", "jsx", "kt", "kts", "java", "py", "rb", "go", "rs", "c", "h", "cpp", "hpp", "cc", "cs", "php", "swift", "dart", "sh", "bat", "cmd", "ps1", "yml", "yaml", "ini", "conf", "cfg", "log", "sql", "svg", "srt", "vtt", "lrc", "tex", "toml", "gradle", "properties", "env", "vue", "lua", "r", "pl"];
const EXT_GROUP = {
  pdf: "pdf", png: "png", jpg: "jpg", jpeg: "jpg", gif: "gif", webp: "webp", rar: "rar", "7z": "7z", gz: "gz", tgz: "gz",
  mp3: "mp3", ogg: "ogg", oga: "ogg", opus: "ogg", flac: "flac", wav: "wav", m4a: "mp4", aac: "mp3", mp4: "mp4", m4v: "mp4", mov: "mp4",
  "3gp": "mp4", heic: "mp4", heif: "mp4", avif: "mp4", mkv: "mkv", webm: "mkv", avi: "avi", doc: "ole", xls: "ole", ppt: "ole", msi: "ole", msg: "ole",
  exe: "mz", dll: "mz", scr: "mz", com: "mz", so: "elf", dex: "dex", sqlite: "sqlite", db: "sqlite",
};
for (const e of ZIP_EXT) EXT_GROUP[e] = "zip";
for (const e of TEXT_EXT) EXT_GROUP[e] = "text";
// These always have clear first bytes: a name with one of them and other bytes is refused.
const STRICT = ["pdf", "png", "jpg", "gif", "webp", "zip", "rar", "7z", "gz", "ole", "mz", "elf", "dex", "sqlite"];
// Containers of programs: they must carry their own name.
const PROGRAM = ["zip", "mz", "elf", "dex", "ole"];

const MIME_BY_EXT = {
  pdf: "application/pdf", zip: "application/zip", rar: "application/vnd.rar", "7z": "application/x-7z-compressed", gz: "application/gzip",
  apk: "application/vnd.android.package-archive", doc: "application/msword", docx: "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
  xls: "application/vnd.ms-excel", xlsx: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", ppt: "application/vnd.ms-powerpoint",
  pptx: "application/vnd.openxmlformats-officedocument.presentationml.presentation", odt: "application/vnd.oasis.opendocument.text",
  epub: "application/epub+zip", txt: "text/plain", md: "text/markdown", csv: "text/csv", json: "application/json", xml: "text/xml",
  png: "image/png", jpg: "image/jpeg", jpeg: "image/jpeg", gif: "image/gif", webp: "image/webp", svg: "image/svg+xml",
  mp3: "audio/mpeg", ogg: "audio/ogg", opus: "audio/ogg", flac: "audio/flac", wav: "audio/wav", m4a: "audio/mp4", aac: "audio/aac",
  mp4: "video/mp4", mkv: "video/x-matroska", webm: "video/webm", mov: "video/quicktime", avi: "video/x-msvideo",
};

function fileExt(n) {
  const m = /\.([A-Za-z0-9]{1,10})$/.exec(String(n || ""));
  return m ? m[1].toLowerCase() : "";
}

/** A file name with nothing hidden in it: no direction marks, control or invisible characters, no paths. */
function cleanFileName(n) {
  let s = String(n || "");
  try { s = s.normalize("NFC"); } catch {}
  s = s.replace(/[\u0000-\u001F\u007F-\u009F­͏؜ᅟᅠ឴឵᠋-᠎​-‏‪-‮⁠-⁯ㅤ︀-️﻿ﾠ￹-￻]/g, "");
  s = s.replace(/[ -   　 ]/g, " ");
  s = s.replace(/[/\\:*?"<>|]/g, "_").replace(/\s+/g, " ").trim();
  s = s.replace(/^[.\s_]+/, "").replace(/[.\s]+$/, "");
  if (s.length > 120) {
    const e = fileExt(s);
    const keep = e ? "." + e : "";
    s = s.slice(0, 120 - keep.length).trim() + keep;
  }
  return s || "file";
}

function startsWith(b, arr, at = 0) {
  if (b.length < at + arr.length) return false;
  for (let i = 0; i < arr.length; i++) if (b[at + i] !== arr[i]) return false;
  return true;
}

/** What the first bytes really are (null = nothing known: text, or a format without a clear start). */
function magicOf(b) {
  const a = (s) => [...s].map((c) => c.charCodeAt(0));
  if (startsWith(b, a("%PDF"))) return "pdf";
  if (startsWith(b, [0x89, 0x50, 0x4e, 0x47])) return "png";
  if (startsWith(b, [0xff, 0xd8, 0xff])) return "jpg";
  if (startsWith(b, a("GIF8"))) return "gif";
  if (startsWith(b, a("RIFF")) && startsWith(b, a("WEBP"), 8)) return "webp";
  if (startsWith(b, a("RIFF")) && startsWith(b, a("WAVE"), 8)) return "wav";
  if (startsWith(b, a("RIFF")) && startsWith(b, a("AVI "), 8)) return "avi";
  if (startsWith(b, [0x50, 0x4b, 0x03, 0x04]) || startsWith(b, [0x50, 0x4b, 0x05, 0x06]) || startsWith(b, [0x50, 0x4b, 0x07, 0x08])) return "zip";
  if (startsWith(b, a("Rar!\x1a\x07"))) return "rar";
  if (startsWith(b, [0x37, 0x7a, 0xbc, 0xaf, 0x27, 0x1c])) return "7z";
  if (startsWith(b, [0x1f, 0x8b])) return "gz";
  if (startsWith(b, a("OggS"))) return "ogg";
  if (startsWith(b, a("fLaC"))) return "flac";
  if (startsWith(b, a("ID3")) || (b.length > 2 && b[0] === 0xff && (b[1] & 0xe0) === 0xe0 && b[1] !== 0xff)) return "mp3";
  if (startsWith(b, a("ftyp"), 4)) return "mp4";
  if (startsWith(b, [0x1a, 0x45, 0xdf, 0xa3])) return "mkv";
  if (startsWith(b, [0xd0, 0xcf, 0x11, 0xe0, 0xa1, 0xb1, 0x1a, 0xe1])) return "ole";
  if (startsWith(b, [0x7f, 0x45, 0x4c, 0x46])) return "elf";
  if (startsWith(b, a("dex\n"))) return "dex";
  if (startsWith(b, a("SQLite format 3\0"))) return "sqlite";
  if (startsWith(b, a("MZ")) && b.length > 0x40) {
    const pe = b[0x3c] | (b[0x3d] << 8) | (b[0x3e] << 16);
    if (pe > 0 && pe + 4 <= b.length && startsWith(b, a("PE\0\0"), pe)) return "mz";
  }
  return null;
}

/** An Android app inside a ZIP: the names of its first entries (read from the local headers, cheap). */
function looksLikeApk(b) {
  let at = 0;
  let manifest = false, code = false;
  for (let i = 0; i < 64 && at + 30 <= b.length; i++) {
    if (!startsWith(b, [0x50, 0x4b, 0x03, 0x04], at)) break;
    const flags = b[at + 6] | (b[at + 7] << 8);
    const csize = (b[at + 18] | (b[at + 19] << 8) | (b[at + 20] << 16)) + b[at + 21] * 16777216;
    const nlen = b[at + 26] | (b[at + 27] << 8);
    const xlen = b[at + 28] | (b[at + 29] << 8);
    if (at + 30 + nlen > b.length) break;
    let name = "";
    for (let k = 0; k < nlen; k++) name += String.fromCharCode(b[at + 30 + k]);
    if (name === "AndroidManifest.xml") manifest = true;
    if (/^classes\d*\.dex$/.test(name) || name === "resources.arsc") code = true;
    if (manifest && code) return true;
    if ((flags & 8) && csize === 0) break;
    at += 30 + nlen + xlen + csize;
  }
  return manifest;
}

/** The first piece decides: do the bytes match the name? */
function checkFileStart(name, b) {
  const ext = fileExt(name);
  const want = EXT_GROUP[ext];
  const got = magicOf(b);
  if (want === "text") {
    const head = b.subarray(0, Math.min(b.length, 8192));
    if (got || head.includes(0)) throw new ApiError(400, "type_mismatch");
    return;
  }
  if (want) {
    if (got && got !== want && !(want === "mp3" && got === "mp4")) throw new ApiError(400, "type_mismatch");
    if (!got && STRICT.includes(want)) throw new ApiError(400, "type_mismatch");
    if (want === "zip" && !APK_EXT.includes(ext) && looksLikeApk(b)) throw new ApiError(400, "type_mismatch");
    return;
  }
  if (got && PROGRAM.includes(got)) throw new ApiError(400, "type_mismatch");
}

function storageCap(env) {
  const gb = Number(env.STORAGE_CAP_GB || env.VIDEO_CAP_GB || 9);
  return Math.max(0, Number.isFinite(gb) ? gb : 9) * 1024 * 1024 * 1024;
}

async function fileStart(b, who, env) {
  if (env.FILES_ON === "0") throw new ApiError(403, "files_off");
  await featureNeed(env, "files");
  const size = Math.floor(Number(b.size));
  const name = cleanFileName(b.name);
  const ext = fileExt(name);
  const apk = APK_EXT.includes(ext);
  if (!Number.isSafeInteger(size) || size < 1) throw new ApiError(400, "empty");
  if (size > (apk ? FILE_APK_MAX : BIGFILE_MAX)) throw new ApiError(413, apk ? "apk_too_big" : "too_big");
  const busyKey = `fu:${who.uid}`;
  if (await softGet(env, busyKey)) throw new ApiError(429, "file_busy", { retry: 20 });
  const slots = Number((await softGet(env, "fslots")) || 0);
  if (slots >= FILE_SLOTS) throw new ApiError(429, "file_busy", { retry: 30 });
  const fs = await firestore(env);
  const [acc, st] = await fs.batchGet([`accounts/${who.uid}`, "stats/storage"]);
  if (!acc) throw new ApiError(404, "not_found");
  const today = day();
  const used = Number(acc.data.files_day) === today ? Number(acc.data.files_count || 0) : 0;
  if (used >= FILES_PER_DAY) throw new ApiError(429, "file_day_limit");
  const total = Math.max(0, Number((st && st.data.video_bytes) || 0)) + Math.max(0, Number((st && st.data.file_bytes) || 0));
  if (total + size > storageCap(env)) throw new ApiError(507, "storage_full");
  const id = "m" + randomId(31);
  const mp = await env.MEDIA.createMultipartUpload(`file/${id}`, { httpMetadata: { contentType: "application/octet-stream", contentDisposition: "attachment" } });
  const mime = MIME_BY_EXT[ext] || "application/octet-stream";
  await fs.commit([
    fs.create(`uploads/${id}`, {
      uid: who.uid, kind: "file", big: true, name, ext, apk, size, mime, w: 0, h: 0,
      used: false, ready: false, checked: false, up: mp.uploadId, created_at: new Date(),
    }),
    fs.merge(`accounts/${who.uid}`, { files_day: today, files_count: used + 1 }, { updateTime: acc.updateTime }),
    fs.merge("stats/storage", {}, null, { file_bytes: size }),
  ]);
  await softPut(env, busyKey, id, 6 * 3600);
  await softAdd(env, "fslots", 1, 6 * 3600);
  return json({ id, name, part: FILE_PART, parts: Math.ceil(size / FILE_PART) });
}

async function ownPendingFile(fs, id, uid) {
  const doc = await fs.get(`uploads/${mediaIdOf(id)}`);
  if (!doc || doc.data.uid !== uid || doc.data.kind !== "file" || !doc.data.big) throw new ApiError(404, "not_found");
  if (doc.data.ready) throw new ApiError(409, "already_done");
  return doc;
}

async function fileDrop(env, fs, doc) {
  try { await env.MEDIA.resumeMultipartUpload(`file/${doc.id}`, doc.data.up).abort(); } catch {}
  await fs.commit([fs.del(`uploads/${doc.id}`), fs.merge("stats/storage", {}, null, { file_bytes: -Number(doc.data.size || 0) })]);
}

async function filePart(request, who, env) {
  const id = request.headers.get("X-Id") || "";
  const n = Number(request.headers.get("X-Part") || 0);
  if (!Number.isInteger(n) || n < 1 || n > 1000) throw new ApiError(400, "bad_request");
  const len = Number(request.headers.get("Content-Length") || 0);
  if (len > FILE_PART + 1024) throw new ApiError(413, "too_big");
  const fs = await firestore(env);
  const doc = await ownPendingFile(fs, id, who.uid);
  const parts = Math.ceil(Number(doc.data.size) / FILE_PART);
  if (n > parts) throw new ApiError(400, "bad_request");
  if (n > 1 && !doc.data.checked) throw new ApiError(400, "bad_parts");
  const buf = await request.arrayBuffer();
  if (buf.byteLength === 0 || buf.byteLength > FILE_PART) throw new ApiError(413, "too_big");
  if (n < parts && buf.byteLength !== FILE_PART) throw new ApiError(400, "bad_part");
  if (n === parts && buf.byteLength !== Number(doc.data.size) - (parts - 1) * FILE_PART) throw new ApiError(400, "bad_part");
  if (n === 1) {
    try {
      checkFileStart(doc.data.name, new Uint8Array(buf));
    } catch (e) {
      await fileDrop(env, fs, doc);
      await fileRelease(env, who.uid);
      throw e;
    }
    if (!doc.data.checked) await fs.commit([fs.merge(`uploads/${doc.id}`, { checked: true }, { updateTime: doc.updateTime })]);
  }
  const mp = env.MEDIA.resumeMultipartUpload(`file/${doc.id}`, doc.data.up);
  const part = await mp.uploadPart(n, buf);
  return json({ n, etag: part.etag });
}

async function fileFinish(b, who, env) {
  const fs = await firestore(env);
  const doc = await ownPendingFile(fs, String(b.id || ""), who.uid);
  if (!doc.data.checked) throw new ApiError(400, "bad_parts");
  const want = Math.ceil(Number(doc.data.size) / FILE_PART);
  const parts = Array.isArray(b.parts) ? b.parts.map((p) => ({ partNumber: Number(p.n), etag: String(p.etag || "") })) : [];
  parts.sort((x, y) => x.partNumber - y.partNumber);
  if (parts.length !== want || parts.some((p, i) => p.partNumber !== i + 1 || !p.etag)) throw new ApiError(400, "bad_parts");
  const mp = env.MEDIA.resumeMultipartUpload(`file/${doc.id}`, doc.data.up);
  const obj = await mp.complete(parts);
  const real = Number((obj && obj.size) || 0);
  if (real !== Number(doc.data.size)) {
    try { await env.MEDIA.delete(`file/${doc.id}`); } catch {}
    await fs.commit([fs.del(`uploads/${doc.id}`), fs.merge("stats/storage", {}, null, { file_bytes: -Number(doc.data.size || 0) })]);
    await fileRelease(env, who.uid);
    throw new ApiError(400, "bad_parts");
  }
  await fs.commit([fs.merge(`uploads/${doc.id}`, { ready: true, up: null }, { updateTime: doc.updateTime })]);
  await fileRelease(env, who.uid);
  const d = doc.data;
  return json({ id: doc.id, kind: "file", name: d.name, size: real, mime: d.mime, apk: !!d.apk, ready: true });
}

async function fileAbort(b, who, env) {
  const fs = await firestore(env);
  const doc = await fs.get(`uploads/${mediaIdOf(String(b.id || ""))}`);
  if (doc && doc.data.uid === who.uid && doc.data.kind === "file" && doc.data.big && !doc.data.ready) await fileDrop(env, fs, doc);
  await fileRelease(env, who.uid);
  return json({ ok: true });
}

async function fileRelease(env, uid) {
  await softDel(env, `fu:${uid}`);
  await softAdd(env, "fslots", -1, 6 * 3600);
}

/** Big files that were never finished (a day old): their pieces and counts go. */
async function fileSweep(env, fs, limit) {
  const old = await fs.query("uploads", { field: "ready", op: "EQUAL", value: false }, 20);
  const cut = Date.now() - 24 * 3600 * 1000;
  let n = 0;
  for (const d of old) {
    if (fs.calls > limit - 4) break;
    if (d.data.kind !== "file" || !d.data.big || new Date(d.data.created_at).getTime() > cut) continue;
    await fileDrop(env, fs, d);
    n++;
  }
  // Finished but never posted (the app was removed, the channel deleted…): after 2 days the space comes back.
  if (fs.calls < limit - 6) {
    const idle = await fs.query("uploads", { field: "used", op: "EQUAL", value: false }, 30);
    const old = Date.now() - 48 * 3600 * 1000;
    for (const d of idle) {
      if (fs.calls > limit - 4) break;
      const big = (d.data.kind === "file" && d.data.big) || d.data.kind === "video";
      if (!big || d.data.ready !== true || new Date(d.data.created_at).getTime() > old) continue;
      try { await env.MEDIA.delete(`${d.data.kind}/${d.id}`); } catch {}
      const field = d.data.kind === "video" ? "video_bytes" : "file_bytes";
      await fs.commit([fs.del(`uploads/${d.id}`), fs.merge("stats/storage", {}, null, { [field]: -Number(d.data.size || 0) })]);
      n++;
    }
  }
  return n;
}
