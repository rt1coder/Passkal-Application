#!/usr/bin/env bash
# Builds the public website for release: copies hosting/ to $1 and strips comments/whitespace from JS and CSS.
# Usage: tools/hosting_release.sh /path/to/out   (needs esbuild; ESBUILD=/path/to/esbuild to override)
set -euo pipefail
OUT="$1"
E="${ESBUILD:-esbuild}"
SRC="$(cd "$(dirname "$0")/.." && pwd)/hosting"
mkdir -p "$OUT"
cp -r "$SRC/." "$OUT/"
cd "$OUT/public"
find . -type f \( -name "*.js" -o -name "*.css" \) | while read -r f; do
  "$E" "$f" --legal-comments=none --minify-whitespace --charset=utf8 --log-level=error --outfile="$f" --allow-overwrite
done
find . -name "*.js" -exec node --check {} \;
echo "hosting ready in $OUT"
