import { readFileSync } from "node:fs";
import { tokenizer } from "acorn";
const toks = (f) => {
  const s = readFileSync(f, "utf8");
  const out = [];
  let prevEnd = 0;
  for (const t of tokenizer(s, { ecmaVersion: "latest", sourceType: "module" })) {
    const nl = /\n/.test(s.slice(prevEnd, t.start).replace(/\/\*[\s\S]*?\*\//g, (m) => (m.includes("\n") ? "\n" : " ")).replace(/\/\/[^\n]*/g, ""));
    out.push(t.type.label + "\u0001" + (t.value === undefined ? "" : String(t.value)) + "\u0001" + (nl && out.length ? 1 : 0));
    prevEnd = t.end;
  }
  return out;
};
const a = toks(process.argv[2]), b = toks(process.argv[3]);
let diff = -1;
for (let i = 0; i < Math.max(a.length, b.length); i++) if (a[i] !== b[i]) { diff = i; break; }
console.log("tokens:", a.length, b.length, diff < 0 ? "IDENTICAL (same code, same line breaks between tokens)" : "DIFF at " + diff + " " + a[diff] + " | " + b[diff]);
