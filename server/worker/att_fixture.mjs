import { generateKeyPairSync, createSign, createHash } from "node:crypto";

const len = (n) => n < 128 ? Buffer.from([n]) : n < 256 ? Buffer.from([0x81, n]) : Buffer.from([0x82, n >> 8, n & 255]);
const tlv = (tag, body) => Buffer.concat([Buffer.isBuffer(tag) ? tag : Buffer.from([tag]), len(body.length), body]);
const seq = (...x) => tlv(0x30, Buffer.concat(x));
const set = (...x) => tlv(0x31, Buffer.concat(x));
const int = (n) => { let h = n.toString(16); if (h.length % 2) h = "0" + h; let b = Buffer.from(h, "hex"); if (b[0] & 0x80) b = Buffer.concat([Buffer.from([0]), b]); return tlv(0x02, b); };
const enumv = (n) => tlv(0x0a, Buffer.from([n]));
const oct = (b) => tlv(0x04, b);
const bits = (b) => tlv(0x03, Buffer.concat([Buffer.from([0]), b]));
const oid = (s) => {
  const p = s.split(".").map(Number);
  const out = [p[0] * 40 + p[1]];
  for (const n of p.slice(2)) {
    const st = [n & 0x7f];
    let v = n >> 7;
    while (v) { st.unshift((v & 0x7f) | 0x80); v >>= 7; }
    out.push(...st);
  }
  return tlv(0x06, Buffer.from(out));
};
const utf8 = (s) => tlv(0x0c, Buffer.from(s));
const name = (cn) => seq(set(seq(oid("2.5.4.3"), utf8(cn))));
const utc = (d) => tlv(0x17, Buffer.from(d.toISOString().replace(/[-:T]/g, "").slice(2, 14) + "Z"));
const ctx = (n, body, cons = true) => tlv(n < 31 ? 0x80 | (cons ? 0x20 : 0) | n : Buffer.from([0xbf, ...(n > 127 ? [0x80 | (n >> 7), n & 0x7f] : [n])]), body);

export function makeChain({ challenge, pkg, digestHex, level = 1 }) {
  const root = generateKeyPairSync("ec", { namedCurve: "P-256" });
  const leaf = generateKeyPairSync("ec", { namedCurve: "P-256" });
  const spki = (k) => k.publicKey.export({ type: "spki", format: "der" });
  const ecdsa = seq(oid("1.2.840.10045.4.3.2"));
  const validity = seq(utc(new Date(Date.now() - 86400000)), utc(new Date(Date.now() + 86400000 * 365)));
  const sign = (tbs, key) => { const s = createSign("SHA256"); s.update(tbs); return s.sign(key.privateKey); };
  const rootTbs = seq(ctx(0, int(2)), int(1), ecdsa, name("Test Root"), validity, name("Test Root"), spki(root));
  const rootCert = seq(rootTbs, ecdsa, bits(sign(rootTbs, root)));
  const appId = seq(set(seq(oct(Buffer.from(pkg)), int(1))), set(oct(Buffer.from(digestHex, "hex"))));
  const sw = seq(ctx(709, oct(appId)));
  const kd = seq(int(3), enumv(level), int(4), enumv(level), oct(Buffer.from(challenge, "hex")), oct(Buffer.alloc(0)), sw, seq());
  const ext = seq(seq(oid("1.3.6.1.4.1.11129.2.1.17"), oct(kd)));
  const leafTbs = seq(ctx(0, int(2)), int(2), ecdsa, name("Test Root"), validity, name("Android Keystore Key"), spki(leaf), ctx(3, ext));
  const leafCert = seq(leafTbs, ecdsa, bits(sign(leafTbs, root)));
  const rootSpkiHash = createHash("sha256").update(spki(root)).digest("hex");
  return { chain: [leafCert.toString("base64"), rootCert.toString("base64")], rootSpkiHash };
}
