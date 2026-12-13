import { readFileSync, writeFileSync } from "node:fs";
import { parse } from "acorn";
const [, , input, output] = process.argv;
const src = readFileSync(input, "utf8");
const comments = [];
const ast = parse(src, { ecmaVersion: "latest", sourceType: "module", onComment: (block, text, start, end) => comments.push([start, end, block]) });
const quasis = [];
(function walk(n) {
  if (!n || typeof n.type !== "string") return;
  if (n.type === "TemplateElement") quasis.push([n.start, n.end]);
  for (const k in n) {
    const v = n[k];
    if (Array.isArray(v)) v.forEach(walk);
    else if (v && typeof v === "object" && typeof v.type === "string") walk(v);
  }
})(ast);
const inTpl = new Uint8Array(src.length + 1);
for (const [s, e] of quasis) for (let i = s; i < e; i++) inTpl[i] = 1;
const word = (c) => c !== undefined && !/\s/.test(c);
let out = "";
const prot = [];
let at = 0;
const push = (str, p) => { out += str; for (let i = 0; i < str.length; i++) prot.push(p ? p[i] : 0); };
for (const [s, e, block] of comments) {
  const piece = src.slice(at, s);
  push(piece, Array.from(inTpl.subarray(at, s)));
  at = e;
  const body = src.slice(s, e);
  if (block && body.includes("\n")) push("\n");
  else if (word(out[out.length - 1]) && word(src[e])) push(" ");
}
push(src.slice(at), Array.from(inTpl.subarray(at, src.length)));
const lines = [];
let start = 0;
for (let i = 0; i <= out.length; i++) {
  if (i === out.length || out[i] === "\n") {
    const nlProtected = i < out.length && prot[i];
    let line = out.slice(start, i);
    const lineProt = prot.slice(start, i).some(Boolean);
    if (!nlProtected && !lineProt) {
      line = line.replace(/[ \t]+$/, "");
      if (line.trim() !== "") lines.push(line);
    } else lines.push(line);
    start = i + 1;
  }
}
writeFileSync(output, lines.join("\n") + "\n");
console.log(`comments removed: ${comments.length}, template parts kept: ${quasis.length}, lines: ${src.split("\n").length} -> ${lines.length}`);
