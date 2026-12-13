/* ---------------- app attestation (Android key attestation, checked here) ---------------- */

const ATT_OID = "1.3.6.1.4.1.11129.2.1.17";
const GOOGLE_ATTEST_ROOTS = "feb2ea7551ee316ed4bb443c8293b884dbfdea40b603ee3e4f4a897e4580fbae,3ee44512a1af2beb39c889490c60ea3f82e43f5d5a5532f5ab9419f676cd07ec";

function derRead(b, o) {
  const tag = b[o];
  let p = o + 1;
  let tagNum = tag & 0x1f;
  if (tagNum === 0x1f) {
    tagNum = 0;
    while (b[p] & 0x80) tagNum = (tagNum << 7) | (b[p++] & 0x7f);
    tagNum = (tagNum << 7) | (b[p++] & 0x7f);
  }
  let len = b[p++];
  if (len & 0x80) {
    const n = len & 0x7f;
    if (n > 4) throw new Error("der");
    len = 0;
    for (let i = 0; i < n; i++) len = len * 256 + b[p++];
  }
  if (p + len > b.length) throw new Error("der");
  return { tag, cls: tag >> 6, cons: !!(tag & 0x20), num: tagNum, start: o, body: p, end: p + len };
}

function derKids(b, t) {
  const out = [];
  let o = t.body;
  while (o < t.end) {
    const k = derRead(b, o);
    out.push(k);
    o = k.end;
  }
  return out;
}

function derOid(b, t) {
  const v = b.subarray(t.body, t.end);
  const parts = [Math.floor(v[0] / 40), v[0] % 40];
  let n = 0;
  for (let i = 1; i < v.length; i++) {
    n = n * 128 + (v[i] & 0x7f);
    if (!(v[i] & 0x80)) { parts.push(n); n = 0; }
  }
  return parts.join(".");
}

function derInt(b, t) {
  let n = 0;
  for (let i = t.body; i < t.end; i++) n = n * 256 + b[i];
  return n;
}

function certParts(der) {
  const cert = derRead(der, 0);
  const [tbs, alg, sig] = derKids(der, cert);
  const tk = derKids(der, tbs);
  let i = 0;
  if (tk[0].cls === 2 && tk[0].num === 0) i = 1;
  const spki = tk[i + 5];
  let ext = null;
  for (const k of tk.slice(i + 6)) if (k.cls === 2 && k.num === 3) ext = k;
  const algOid = derOid(der, derKids(der, alg)[0]);
  return {
    tbs: der.subarray(tbs.start, tbs.end), alg: algOid, sig: der.subarray(sig.body + 1, sig.end),
    spki: der.subarray(spki.start, spki.end), spkiAlg: derOid(der, derKids(der, derKids(der, spki)[0])[0]),
    spkiCurve: (() => { try { const a = derKids(der, derKids(der, spki)[0]); return a[1] && a[1].tag === 0x06 ? derOid(der, a[1]) : ""; } catch { return ""; } })(),
    ext, der,
  };
}

function ecdsaRaw(sig, size) {
  const s = derRead(sig, 0);
  const [r, q] = derKids(sig, s);
  const fix = (t) => {
    let v = sig.subarray(t.body, t.end);
    while (v.length > size && v[0] === 0) v = v.subarray(1);
    const out = new Uint8Array(size);
    out.set(v, size - v.length);
    return out;
  };
  const out = new Uint8Array(size * 2);
  out.set(fix(r), 0);
  out.set(fix(q), size);
  return out;
}

async function certSignedBy(child, parent) {
  const hash = child.alg === "1.2.840.10045.4.3.3" || child.alg === "1.2.840.113549.1.1.12" ? "SHA-384" : child.alg === "1.2.840.10045.4.3.4" || child.alg === "1.2.840.113549.1.1.13" ? "SHA-512" : "SHA-256";
  try {
    if (parent.spkiAlg === "1.2.840.10045.2.1") {
      const curve = parent.spkiCurve === "1.3.132.0.34" ? "P-384" : parent.spkiCurve === "1.3.132.0.35" ? "P-521" : "P-256";
      const size = curve === "P-384" ? 48 : curve === "P-521" ? 66 : 32;
      const key = await crypto.subtle.importKey("spki", parent.spki, { name: "ECDSA", namedCurve: curve }, false, ["verify"]);
      return await crypto.subtle.verify({ name: "ECDSA", hash }, key, ecdsaRaw(child.sig, size), child.tbs);
    }
    if (parent.spkiAlg === "1.2.840.113549.1.1.1") {
      const key = await crypto.subtle.importKey("spki", parent.spki, { name: "RSASSA-PKCS1-v1_5", hash }, false, ["verify"]);
      return await crypto.subtle.verify({ name: "RSASSA-PKCS1-v1_5" }, key, child.sig, child.tbs);
    }
  } catch {
    return false;
  }
  return false;
}

function attestRecord(c) {
  if (!c.ext) return null;
  const b = c.der;
  const seq = derKids(b, c.ext)[0];
  for (const e of derKids(b, seq)) {
    const kids = derKids(b, e);
    if (derOid(b, kids[0]) !== ATT_OID) continue;
    const oct = kids[kids.length - 1];
    const inner = b.subarray(oct.body, oct.end);
    const kd = derKids(inner, derRead(inner, 0));
    const out = {
      version: derInt(inner, kd[0]), level: derInt(inner, kd[1]), challenge: inner.subarray(kd[4].body, kd[4].end),
      pkgs: [], digests: [],
    };
    for (const list of [kd[6], kd[7]]) {
      for (const item of derKids(inner, list)) {
        if (item.cls !== 2 || item.num !== 709) continue;
        const o = derKids(inner, item)[0];
        const app = inner.subarray(o.body, o.end);
        const top = derKids(app, derRead(app, 0));
        for (const pi of derKids(app, top[0])) {
          const f = derKids(app, pi);
          out.pkgs.push(new TextDecoder().decode(app.subarray(f[0].body, f[0].end)));
        }
        for (const d of derKids(app, top[1])) out.digests.push(hex(app.subarray(d.body, d.end)));
      }
    }
    return out;
  }
  return null;
}

async function attestNonce(who, env) {
  // No storage: the nonce carries its own time and a keyed check tied to this session (5 minutes).
  const t = Date.now().toString(16).padStart(16, "0");
  return json({ nonce: t + (await attestMac(env, who.sid, t)) });
}

async function attestMac(env, sid, t) {
  return (await hmacHex(env.PEPPER, `attest|${sid}|${t}`)).slice(0, 48);
}

async function attestNonceOk(env, sid, n) {
  if (!/^[0-9a-f]{64}$/.test(n)) return false;
  const t = n.slice(0, 16);
  const age = Date.now() - parseInt(t, 16);
  if (!(age >= -60000 && age <= 300000)) return false;
  return (await attestMac(env, sid, t)) === n.slice(16);
}

async function attestVerify(b, who, env, device) {
  const chain = Array.isArray(b.chain) ? b.chain.slice(0, 8) : [];
  if (chain.length < 2) throw new ApiError(400, "attest_bad");
  let certs;
  try {
    certs = chain.map((x) => certParts(Uint8Array.from(atob(String(x)), (ch) => ch.charCodeAt(0))));
  } catch {
    throw new ApiError(400, "attest_bad");
  }
  const fail = (why) => { count("att_fail_" + why); return new ApiError(403, "attest_failed"); };
  for (let i = 0; i < certs.length - 1; i++) if (!(await certSignedBy(certs[i], certs[i + 1]))) throw fail("chain");
  const root = certs[certs.length - 1];
  const rootHash = hex(new Uint8Array(await crypto.subtle.digest("SHA-256", root.spki)));
  const roots = (String(env.ATTEST_ROOTS || GOOGLE_ATTEST_ROOTS) + "," + String(env.ATTEST_EXTRA_ROOTS || "")).split(",").map((x) => x.trim().toLowerCase()).filter(Boolean);
  const rootOk = roots.length === 0 ? null : roots.includes(rootHash);
  if (rootOk === false) throw fail("root");
  let rec = null;
  for (const c of certs) { try { rec = attestRecord(c); } catch { rec = null; } if (rec) break; }
  if (!rec) throw fail("record");
  if (!(await attestNonceOk(env, who.sid, hex(rec.challenge)))) throw fail("challenge");
  const pkg = String(env.APP_PACKAGE || "com.Passkalchannel");
  if (rec.pkgs.length && !rec.pkgs.includes(pkg)) throw fail("package");
  const sigs = String(env.OFFICIAL_SIGS || "").split(",").map((x) => x.trim().toLowerCase()).filter(Boolean);
  if (sigs.length && !rec.digests.some((d) => sigs.includes(d))) throw fail("signature");
  if (env.ATTEST_REQUIRE_HW === "1" && rec.level < 1) throw fail("level");
  count("att_ok");
  const fs = await firestore(env);
  await fs.commit([fs.merge(`sessions/${who.sid}`, { att: 1, att_at: new Date(), att_level: rec.level, att_root: rootOk === true ? "ok" : "unchecked" })]);
  return json({ ok: true, level: rec.level, root: rootOk === true ? "ok" : "unchecked", access: await accessToken(env, who.uid, who.sid, device, false, ACCESS_TTL, true, who.pf), ttl: ACCESS_TTL });
}

function needAttest(env, who) {
  if (String(env.ATTEST_MODE || "off") !== "enforce") return;
  if (who.pf === "ios") return;
  if (!who.at) throw new ApiError(403, "attest_required");
}
