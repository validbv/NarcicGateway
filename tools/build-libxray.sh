#!/usr/bin/env bash
# Build the separated patterniha Xray core as libxray.so for every Android ABI
# the APK ships. The app executes it from nativeLibraryDir as a child process;
# it is not a JNI library and must not be loaded with System.loadLibrary.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/vendor/xray-core"
OUT="${OUT:-$ROOT/app/src/main/jniLibs}"
ANDROID_API="${ANDROID_API:-24}"
export GOTOOLCHAIN=local
export CGO_ENABLED=1

[ -d "$SRC/main" ] || {
  echo "no Xray sources at $SRC; run: bash tools/fetch-cores.sh vendor/xray-core" >&2
  exit 1
}

pick_newest() { ls -d "$1"/*/ 2>/dev/null | sort -V | tail -1 | sed 's:/*$::'; }
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$(pick_newest "$ANDROID_HOME/ndk")}"
[ -d "$ANDROID_NDK_HOME" ] || { echo "no NDK under $ANDROID_HOME/ndk" >&2; exit 1; }
BIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
[ -d "$BIN" ] || BIN="$(ls -d "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin | head -1)"

echo ">>> libxray from $SRC ($(git -C "$SRC" rev-parse HEAD 2>/dev/null || echo unknown))"
echo ">>> ndk=$ANDROID_NDK_HOME api=$ANDROID_API go=$(go version)"

for spec in \
    "arm64:arm64-v8a:aarch64-linux-android${ANDROID_API}-clang" \
    "arm:armeabi-v7a:armv7a-linux-androideabi${ANDROID_API}-clang" \
    "amd64:x86_64:x86_64-linux-android${ANDROID_API}-clang"; do
  arch="${spec%%:*}"; rest="${spec#*:}"; abi="${rest%%:*}"; cc="${rest#*:}"
  mkdir -p "$OUT/$abi"
  echo ">>> $abi ($arch) with $cc"
  (
    cd "$SRC"
    GOOS=android GOARCH="$arch" GOARM=7 CC="$BIN/$cc" \
      go build -trimpath -buildmode=pie \
        -ldflags="-s -w -checklinkname=0 -extldflags=-Wl,-z,max-page-size=16384,-z,common-page-size=16384" \
        -o "$OUT/$abi/libxray.so" ./main
  )
  chmod +x "$OUT/$abi/libxray.so"
  if command -v readelf >/dev/null 2>&1; then
    readelf -h "$OUT/$abi/libxray.so" | grep -Eq '^[[:space:]]*Type:[[:space:]]+DYN \(' || {
      echo "::error::$abi libxray.so is not a PIE/shared object" >&2; exit 1;
    }
    if readelf -d "$OUT/$abi/libxray.so" | grep -qE '\(RELR\)|0x0*6fffe000 '; then
      echo "::error::$abi libxray.so uses RELR relocations" >&2; exit 1
    fi
  fi
  ls -lh "$OUT/$abi/libxray.so"
done

echo ">>> libxray.so written under $OUT"
