#!/usr/bin/env bash
# Fails if an APK is missing anything the app needs at runtime.
# Usage: scripts/verify_apk.sh <apk> <expected-abi> [<expected-abi>...]
#
# NOTE on matching style: this script runs under `set -o pipefail`, where
# `echo "$LISTING" | grep -q PATTERN` breaks: grep -q exits on the first
# match and closes the pipe, the echo then dies with SIGPIPE ("write
# error: Broken pipe"), pipefail turns the pipeline into a failure, and
# the caller reports a false "missing file" error. All membership checks
# below therefore use bash substring matching instead of echo|grep -q.
set -euo pipefail

APK="$1"; shift
ABIS=("$@")

[ -f "$APK" ] || { echo "ERROR: $APK does not exist" >&2; exit 1; }

echo "Verifying $APK"
LISTING="$(unzip -l "$APK")"

contains() {
  # contains HAYSTACK NEEDLE — bash substring test, no pipes involved.
  case "$1" in
    *"$2"*) return 0 ;;
    *) return 1 ;;
  esac
}

require() {
  contains "$LISTING" "$1" || { echo "ERROR: $APK is missing $1" >&2; exit 1; }
  echo "  ok  $1"
}

for abi in "${ABIS[@]}"; do
  require "lib/${abi}/libllamajni.so"
  if contains "$LISTING" "lib/${abi}/libttsjni.so"; then
    require "lib/${abi}/libtts_engine.so"
    require "lib/${abi}/libonnxruntime.so"
  fi
done
require "assets/chat.html"
require "assets/katex/katex.min.js"
require "assets/katex/katex.min.css"
require "assets/marked.min.js"
require "assets/purify.min.js"

# KaTeX draws nothing legible without its own fonts, and a missing font file
# looks like a rendering bug rather than a packaging one.
# (grep -c consumes the whole listing, so the pipe stays safe here.)
FONTS="$(printf '%s\n' "$LISTING" | grep -c 'assets/katex/fonts/.*\.woff2' || true)"
[ "$FONTS" -ge 10 ] || { echo "ERROR: only $FONTS KaTeX fonts packaged" >&2; exit 1; }
echo "  ok  ${FONTS} KaTeX fonts"

# The renderer previously called an auto-render plugin that was never bundled,
# so every equation silently fell through and printed as raw LaTeX. Rendering
# must be done by this file itself.
CHAT="$(unzip -p "$APK" assets/chat.html)"
contains "$CHAT" 'katex.renderToString' || {
  echo "ERROR: chat.html never calls katex.renderToString; equations cannot render" >&2
  exit 1
}
if contains "$CHAT" 'renderMathInElement'; then
  echo "ERROR: chat.html still depends on the auto-render plugin" >&2
  exit 1
fi
for fn in addMessage updateLast finishLast scrollToEnd selfTest; do
  contains "$CHAT" "function $fn" || {
    echo "ERROR: chat.html is missing the $fn bridge function" >&2; exit 1; }
done
echo "  ok  chat.html renders maths locally and exposes every bridge function"

# A dependency on libc++_shared.so that is not packaged is the classic cause of
# UnsatisfiedLinkError on a device that looks fine in CI.
READELF="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
for abi in "${ABIS[@]}"; do
  SO_PATH="${TMPDIR:-/tmp}/libllamajni-${abi}.so"
  unzip -p "$APK" "lib/${abi}/libllamajni.so" > "$SO_PATH"
  DEPS="$("$READELF" -d "$SO_PATH")"
  if contains "$DEPS" 'libc++_shared.so'; then
    contains "$LISTING" "lib/${abi}/libc++_shared.so" || {
      echo "ERROR: ${abi} needs libc++_shared.so but it is not packaged" >&2; exit 1; }
  fi
  echo "  ok  ${abi} linker dependencies"
done

echo "APK verified"
