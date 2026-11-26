#!/usr/bin/env bash
# Builds Narcissus Firefox VPN core (Go, from tools/narcissus-core/cmd/arman-vpn-core) as an Android PIE executable for every ABI.
#   NDK_ROOT=/path/to/ndk bash tools/build-narcissus.sh   (output: app/src/main/jniLibs/<abi>/libnarcissus.so)
#   OUT=/some/dir bash tools/build-narcissus.sh             (output: $OUT/<abi>/libnarcissus.so)
set -Eeuo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)
go_command=${GO:-go}
if [[ -z ${NDK_ROOT:-} ]]; then
    : "${ANDROID_HOME:?Set ANDROID_HOME or NDK_ROOT}"
    NDK_ROOT="$ANDROID_HOME/ndk/$(ls -1 "$ANDROID_HOME/ndk" | sort -V | tail -1)"
fi
host=${NDK_HOST:-linux-x86_64}
api=${ANDROID_API:-24}
out=${OUT:-$root/app/src/main/jniLibs}
toolchain="$NDK_ROOT/toolchains/llvm/prebuilt/$host/bin"

cd "$root/tools/narcissus-core"
python3 "$root/tools/android_go_toolchain.py" "$("$go_command" env GOVERSION)"
"$go_command" mod download
"$go_command" mod verify

for spec in 'arm64-v8a arm64 aarch64-linux-android' 'armeabi-v7a arm armv7a-linux-androideabi' 'x86_64 amd64 x86_64-linux-android'; do
    read -r abi arch target <<< "$spec"
    cc="$toolchain/$target$api-clang"
    [[ -x $cc ]] || { printf 'Missing Android compiler: %s\n' "$cc" >&2; exit 1; }
    mkdir -p "$out/$abi"
    printf 'Building Narcissus for %s\n' "$abi"
    CGO_ENABLED=1 GOOS=android GOARCH="$arch" GOARM=7 CC="$cc" \
        "$go_command" build -mod=readonly -trimpath -buildvcs=false -buildmode=pie \
        -ldflags '-s -w -linkmode external -extldflags "-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"' \
        -o "$out/$abi/libnarcissus.so" ./cmd/arman-vpn-core
    chmod +x "$out/$abi/libnarcissus.so"
done
