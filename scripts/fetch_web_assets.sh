#!/usr/bin/env bash
# Bundles the offline chat renderer: KaTeX for mathematics, marked for
# markdown, DOMPurify for sanitising model output. Nothing is loaded from the
# network at runtime.
set -euo pipefail

ASSETS="app/src/main/assets"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

KATEX_VER="0.16.22"
MARKED_VER="12.0.2"
PURIFY_VER="3.1.7"
HLJS_VER="11.10.0"

mkdir -p "$ASSETS/katex/fonts" "$ASSETS/hljs"

echo "Fetching KaTeX v${KATEX_VER}"
curl -fsSL "https://github.com/KaTeX/KaTeX/releases/download/v${KATEX_VER}/katex.tar.gz" -o "$TMP/katex.tar.gz"
tar -xzf "$TMP/katex.tar.gz" -C "$TMP"
cp "$TMP/katex/katex.min.css"                 "$ASSETS/katex/katex.min.css"
cp "$TMP/katex/katex.min.js"                  "$ASSETS/katex/katex.min.js"
cp "$TMP/katex/contrib/auto-render.min.js"    "$ASSETS/katex/auto-render.min.js"
cp "$TMP/katex/fonts/"*.woff2                 "$ASSETS/katex/fonts/"

echo "Fetching marked v${MARKED_VER}"
curl -fsSL "https://cdn.jsdelivr.net/npm/marked@${MARKED_VER}/marked.min.js" -o "$ASSETS/marked.min.js"

echo "Fetching DOMPurify v${PURIFY_VER}"
curl -fsSL "https://cdn.jsdelivr.net/npm/dompurify@${PURIFY_VER}/dist/purify.min.js" -o "$ASSETS/purify.min.js"

echo "Fetching highlight.js v${HLJS_VER}"
curl -fsSL "https://cdnjs.cloudflare.com/ajax/libs/highlight.js/${HLJS_VER}/highlight.min.js" -o "$ASSETS/hljs/highlight.min.js"
curl -fsSL "https://cdnjs.cloudflare.com/ajax/libs/highlight.js/${HLJS_VER}/styles/atom-one-dark.min.css" -o "$ASSETS/hljs/atom-one-dark.min.css"

for f in "$ASSETS/katex/katex.min.css" "$ASSETS/katex/katex.min.js" \
         "$ASSETS/katex/auto-render.min.js" "$ASSETS/marked.min.js" "$ASSETS/purify.min.js" \
         "$ASSETS/hljs/highlight.min.js" "$ASSETS/hljs/atom-one-dark.min.css"; do
  [ -s "$f" ] || { echo "ERROR: missing asset $f" >&2; exit 1; }
done

FONTS="$(find "$ASSETS/katex/fonts" -name '*.woff2' | wc -l | tr -d ' ')"
[ "$FONTS" -ge 10 ] || { echo "ERROR: only $FONTS KaTeX fonts bundled" >&2; exit 1; }

echo "Offline chat assets bundled (${FONTS} fonts)"
