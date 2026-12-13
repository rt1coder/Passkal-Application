#!/bin/bash
# Makes worker.clean.js: the same worker with every comment removed (nothing else changes).
# 1) acorn (a JavaScript parser) finds the exact place of each comment, so text inside strings and
#    templates is never touched; 2) the two files are compared token by token (same code, same line
#    breaks between tokens); 3) the full test suite runs against the clean file.
# Needs acorn once: npm i --no-save acorn@8
set -e
cd "$(dirname "$0")"
bash build.sh >/dev/null
node tools/strip.mjs worker.js worker.clean.js
node --check worker.clean.js
node tools/same.mjs worker.js worker.clean.js | tee /dev/stderr | grep -q IDENTICAL
T=$(mktemp -d)
cp test.mjs att_fixture.mjs "$T"/ && cp -r fixtures "$T"/ 2>/dev/null || true
cp worker.clean.js "$T"/worker.mjs
(cd "$T" && node test.mjs | tail -1)
rm -rf "$T"
