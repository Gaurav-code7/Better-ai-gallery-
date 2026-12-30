#!/usr/bin/env bash
# Clones Gaurav-code7/Tts_gen and downloads the matching ONNX Runtime Android AAR
# (headers + arm64-v8a / x86_64 libonnxruntime.so) for the native TTS JNI bridge.
set -euo pipefail

TTS_REPO="${TTS_REPO:-https://github.com/Gaurav-code7/Tts_gen.git}"
TTS_REF="${TTS_REF:-main}"
# NOTE: 1.20.1 does not exist on Maven Central (404); 1.20.0 is the closest
# published release and ships the headers/ + jni/<abi> layout expected below.
ORT_VERSION="${ORT_VERSION:-1.20.0}"

TTS_TARGET="app/src/main/cpp/tts_engine"
ORT_TARGET="app/src/main/cpp/onnxruntime-android"
JNILIBS_TARGET="app/src/main/jniLibs"

# 1. Fetch Tts_gen source repository
rm -rf "$TTS_TARGET"
git clone --depth 1 --branch "$TTS_REF" "$TTS_REPO" "$TTS_TARGET"

test -f "$TTS_TARGET/CMakeLists.txt"
test -f "$TTS_TARGET/include/tts_engine.h"
echo "Tts_gen ($TTS_REF) ready at $TTS_TARGET"

# 2. Fetch ONNX Runtime Android AAR (official Maven Central artifact)
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

AAR_URL="https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/${ORT_VERSION}/onnxruntime-android-${ORT_VERSION}.aar"
AAR_FILE="$TMP_DIR/onnxruntime-android.aar"

echo "Downloading ONNX Runtime Android v${ORT_VERSION}..."
curl -fSL "$AAR_URL" -o "$AAR_FILE"

mkdir -p "$TMP_DIR/unpacked"
unzip -q "$AAR_FILE" -d "$TMP_DIR/unpacked"

rm -rf "$ORT_TARGET"
mkdir -p "$ORT_TARGET/include"

if [ -d "$TMP_DIR/unpacked/headers" ]; then
  cp -r "$TMP_DIR/unpacked/headers/"* "$ORT_TARGET/include/"
fi

for ABI in arm64-v8a x86_64; do
  SRC_SO="$TMP_DIR/unpacked/jni/${ABI}/libonnxruntime.so"
  if [ -f "$SRC_SO" ]; then
    mkdir -p "$ORT_TARGET/${ABI}/lib" "$JNILIBS_TARGET/${ABI}"
    ln -sf "../../include" "$ORT_TARGET/${ABI}/include"
    cp "$SRC_SO" "$ORT_TARGET/${ABI}/lib/libonnxruntime.so"
    cp "$SRC_SO" "$JNILIBS_TARGET/${ABI}/libonnxruntime.so"
    echo "  ok  ${ABI}/libonnxruntime.so"
  else
    echo "  warn  missing ${ABI}/libonnxruntime.so in AAR"
  fi
done

echo "ONNX Runtime Android v${ORT_VERSION} ready at $ORT_TARGET"
