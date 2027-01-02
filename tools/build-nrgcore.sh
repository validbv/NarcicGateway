#!/usr/bin/env bash
set -e -u -x

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export GOTOOLCHAIN=local
export PATH="$HOME/go/bin:$PATH"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
ANDROID_API=24
PSI_DIR="$ROOT/reference/psiphon-tunnel-core/MobileLibrary/Android"
LANTERN_DIR="$ROOT/reference/lantern"
RADIANCE_DIR="$ROOT/reference/radiance"

pick_newest() { ls -d "$1"/*/ 2>/dev/null | sort -V | tail -1 | sed 's:/*$::'; }

export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$(pick_newest "$ANDROID_HOME/ndk")}"
[ -d "$ANDROID_NDK_HOME" ] || { echo "no NDK under $ANDROID_HOME/ndk" >&2; exit 1; }

ANDROID_JAR="$(ls "$ANDROID_HOME"/platforms/*/android.jar 2>/dev/null | sort -V | tail -1)"
[ -f "$ANDROID_JAR" ] || { echo "no android.jar under $ANDROID_HOME/platforms" >&2; exit 1; }

if [ -z "${JAVA_HOME:-}" ] || [ ! -x "${JAVA_HOME:-}/bin/javac" ]; then
  for candidate in \
      /usr/lib/jvm/java-21-openjdk /usr/lib64/jvm/java-21-openjdk \
      /usr/lib/jvm/java-17-openjdk /usr/lib64/jvm/java-17-openjdk \
      $(ls -d "$HOME"/.gradle/jdks/*/ 2>/dev/null | sort -V) ; do
    if [ -x "$candidate/bin/javac" ]; then JAVA_HOME="$candidate"; break; fi
  done
fi
[ -x "${JAVA_HOME:-}/bin/javac" ] || { echo "no JDK with javac found; set JAVA_HOME" >&2; exit 1; }
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"

export TMPDIR="${NRGCORE_TMPDIR:-$HOME/.cache/nrgcore-build-tmp}"
export GOTMPDIR="$TMPDIR"
mkdir -p "$TMPDIR"

command -v gomobile >/dev/null || {
  echo "gomobile not on PATH. Install it with:" >&2
  echo "  go install golang.org/x/mobile/cmd/gomobile@latest && gomobile init" >&2
  exit 1
}

echo ">>> ndk=$ANDROID_NDK_HOME"
echo ">>> jdk=$JAVA_HOME"
echo ">>> android.jar=$ANDROID_JAR"

# Lantern's stack brings go-libutp, the only C++ in libgojni.so, so clang++
# links the NDK's shared STL and libgojni.so gains a DT_NEEDED on
# libc++_shared.so, which Android does not ship. Upstream Lantern links
# libc++ statically (-static-libstdc++), but that cannot work here: this
# bind also links cronet-go's libcronet.a (with_naive_outbound), which
# bundles Chromium's noexception libc++abi (cxa_noexception.o), and the
# NDK's static libc++abi.a then collides with it at link time (duplicate
# __cxa_* / __cxxabiv1 symbols, run #37). Lantern never hits this because
# its tag set has no naive outbound, so cronet is not linked there.
# Instead keep the shared STL and package the NDK's libc++_shared.so next
# to libgojni.so in the AAR (below), the standard NDK arrangement.
export CGO_LDFLAGS="-Wl,-z,max-page-size=16384,-z,common-page-size=16384"
LDFLAGS="-checklinkname=0 -s -w -X runtime.godebugDefault=multipathtcp=0,tlssha1=1 -extldflags=-Wl,-z,max-page-size=16384,-z,common-page-size=16384"

SINGBOX_TAGS="$(paste -sd, "$ROOT/tools/singbox-tags.txt")"

TARGETS="${TARGETS:-android/arm64,android/arm,android/amd64,android/386}"

RAW="$ROOT/app/libs/nrgcore-raw.aar"
OUT="$ROOT/app/libs/nrgcore.aar"
mkdir -p "$ROOT/app/libs"

echo ">>> gomobile bind (Xray + sing-box + Psiphon + Lantern + DNSTT + VayDNS + MasterDNS) with $(go version)"
cd "$ROOT/vendor/AndroidLibXrayLite"

# The newest AndroidLibXrayLite go.mod no longer lists golang.org/x/mobile, and gomobile bind
# refuses to run without it ("missing golang.org/x/mobile dependency"). Add it only when missing.
# Deliberately not "go mod tidy": the go.mod keeps modules that only gomobile imports.
# Always record the tool directive: with the Lantern replaces below,
# x/mobile can be present in the module graph (so `go list -m` succeeds)
# while gomobile bind still rejects it as not a direct dependency.
go get -tool golang.org/x/mobile/cmd/gobind@v0.0.0-20261011034528-197770444867
go get golang.org/x/mobile/bind@v0.0.0-20261011034528-197770444867

# In Go >= 1.27, psiphon-tls panics in init() because crypto/tls.ConnectionState has changed layout.
# Download psiphon-tls, patch unsafe.go to bypass the panic, and replace it so nrgcore loads safely.
PSI_PATCH_DIR="$ROOT/vendor/psiphon-tls-patched"
# Drop a replace left by a previous run of this script (CI retries in the
# same checkout): otherwise `go list -m` resolves psiphon-tls to the patch
# dir itself and the cp below copies the empty dir onto itself.
go mod edit -dropreplace github.com/Psiphon-Labs/psiphon-tls 2>/dev/null || true
rm -rf "$PSI_PATCH_DIR"
mkdir -p "$PSI_PATCH_DIR"
go mod download github.com/Psiphon-Labs/psiphon-tls || true
PSI_MOD_DIR="$(go list -m -f '{{.Dir}}' github.com/Psiphon-Labs/psiphon-tls 2>/dev/null || true)"
if [ -n "$PSI_MOD_DIR" ] && [ -d "$PSI_MOD_DIR" ]; then
  cp -r "$PSI_MOD_DIR"/* "$PSI_PATCH_DIR"/
  chmod -R u+w "$PSI_PATCH_DIR"
  sed -i 's/if err != nil {/if false \&\& err != nil {/g' "$PSI_PATCH_DIR/unsafe.go"
  go mod edit -replace github.com/Psiphon-Labs/psiphon-tls="$PSI_PATCH_DIR"
fi
GOPATH_DIR="$(go env GOPATH)"
for f in $(find "$GOPATH_DIR/pkg/mod/github.com/"*psiphon*tls* -name "unsafe.go" 2>/dev/null); do
  chmod +w "$f" 2>/dev/null || true
  sed -i 's/if err != nil {/if false \&\& err != nil {/g' "$f" 2>/dev/null || true
done

# Lantern (Radiance) joins this same bind, like Psiphon: a second gomobile AAR
# would duplicate the go.* classes and libgojni.so. The mobile package comes
# from the pinned clones in tools/core-sources.txt (tools/fetch-cores.sh), and
# the `novpn` tag keeps Radiance proxy-only (mixed SOCKS/HTTP on
# LocalPorts.LANTERN_SOCKS, no TUN of its own). novpn is passed to every
# package in the bind; it is unknown to the others, which should make it a
# no-op for them, but that has to be confirmed on the first real build.
#
# RISK, sing-box alignment: lantern/radiance do not build against stock
# sing-box. Their go.mod files carry replaces (not inherited by this module)
# swapping sing-box for getlantern/sing-box-minimal plus a set of getlantern
# forks of sing, sing-tun, sing-quic, sing-shadowsocks, utls, yamux, wazero,
# outline-sdk and water. Repeating those replaces here therefore also swaps
# the sing-box that libbox above is built from. If libbox then fails to build
# (missing features behind tools/singbox-tags.txt, e.g. with_clash_api) or
# misbehaves, the fix is to align on one sing-box: either teach
# sing-box-minimal the tags libbox needs, or carry the Lantern patches in the
# sing-box this project already pins. Do not drop a replace silently: the
# comments in lantern's go.mod say several of them are load-bearing.
[ -d "$LANTERN_DIR/lantern-core/mobile" ] || {
  echo "no Lantern sources at $LANTERN_DIR; run: bash tools/fetch-cores.sh reference/lantern reference/radiance" >&2
  exit 1
}
[ -d "$RADIANCE_DIR" ] || {
  echo "no Radiance sources at $RADIANCE_DIR; run: bash tools/fetch-cores.sh reference/lantern reference/radiance" >&2
  exit 1
}
go mod edit \
  -require=github.com/getlantern/lantern@v0.0.0 \
  -replace="github.com/getlantern/lantern=$LANTERN_DIR" \
  -replace="github.com/getlantern/radiance=$RADIANCE_DIR" \
  -replace=github.com/sagernet/sing-box=github.com/getlantern/sing-box-minimal@v1.14.2-lantern.9 \
  -replace=github.com/metacubex/utls=github.com/getlantern/utls-metacubex@v1.8.7-lantern.1 \
  -replace=github.com/sagernet/sing-quic=github.com/getlantern/sing-quic@v0.7.1-lantern \
  -replace=github.com/hashicorp/yamux=github.com/getlantern/yamux@v0.1.3-0.20261209132750-fc6505c7aee1 \
  -replace=github.com/sagernet/sing=github.com/getlantern/sing@v0.9.7-lantern.9 \
  -replace=github.com/sagernet/sing-shadowsocks=github.com/getlantern/sing-shadowsocks@v0.2.8-lantern.7 \
  -replace=github.com/sagernet/sing-tun=github.com/getlantern/sing-tun@v0.9.6-lantern \
  -replace=github.com/sagernet/gvisor=github.com/sagernet/gvisor@v0.0.0-20260727.0-sing-box-mod.1 \
  -replace=google.golang.org/genproto@v0.0.0-20211118181313-81c1377c94b1=google.golang.org/genproto@v0.0.0-20250715232539-7130f93afb79 \
  -replace=github.com/tetratelabs/wazero=github.com/getlantern/wazero@v1.11.0-water.1 \
  -replace=golang.getoutline.org/sdk/x=github.com/getlantern/outline-sdk/x@v0.3.0-lantern.4 \
  -replace=golang.getoutline.org/sdk=github.com/getlantern/outline-sdk@v0.1.1-lantern.2 \
  -replace=github.com/refraction-networking/water=github.com/getlantern/water@v0.7.1-alpha.0.20260309190745-bd547c14b4aa

# AndroidLibXrayLite's go.mod/go.sum know nothing of the Lantern/Radiance
# dependency tree, so in the default readonly mode gomobile bind dies at
# module loading ("updates to go.mod needed"). Let go complete go.mod/go.sum
# itself. The exclude resolves an ambiguous import that then surfaces:
# oauth2/google imports cloud.google.com/go/compute/metadata, which exists
# both in the ancient cloud.google.com/go v0.26.0 (pulled into the module
# graph by old grpc requirements) and in its own submodule v0.9.0 (required
# by lantern). Excluding v0.26.0 leaves only the submodule.
go mod edit -exclude=cloud.google.com/go@v0.26.0
export GOFLAGS=-mod=mod

# sing-box-minimal v1.14.2-lantern.9 is an older sing-box generation than
# this project pins, so three shared deps must match ITS go.mod, not ours
# (run #34 compile errors):
# - sing-openvpn: minimal sets PacketHeadroom on the data-channel options;
#   the CluvexStudio fork (reference/sing-openvpn, replaced in
#   AndroidLibXrayLite's go.mod) only has IncomingPacketHeadroom. Use the
#   upstream revision minimal requires. TRADEOFF: the fork's OpenVPN fixes
#   (per-session outbound queues, CA purpose / Netscape cert type, suiteb
#   TLS groups, renegotiation fixes) are not in this build until the fork
#   merges the PacketHeadroom API.
# - wireguard-go: minimal's transport/wireguard calls device.InputPacket;
#   the pinned v0.0.8-dev renamed it to InputPackets. Use v0.0.7.
# - tailscale: the pinned mod.5.0.20261028 build expects the newer
#   wireguard-go device API (NewPeerConfig.PresharedKey); use the mod.5
#   build lantern/minimal require, which matches wireguard-go v0.0.7.
go mod edit \
  -replace=github.com/sagernet/sing-openvpn=github.com/sagernet/sing-openvpn@v0.0.0-20260729104525-103eb5fe5eb6 \
  -replace=github.com/sagernet/wireguard-go=github.com/sagernet/wireguard-go@v0.0.7 \
  -replace=github.com/sagernet/tailscale=github.com/sagernet/tailscale@v1.102.1-sing-box-1.14-mod.5

# Psiphon's pion-webrtc fork is built on pion/transport/v4, but Lantern's
# stack selects pion/srtp v3.1.3, whose Config.BufferFactory is typed with
# transport/v5's packetio. The only crossing point is dtlstransport.go
# passing SettingEngine.BufferFactory into srtp.Config. Copy the fork (like
# psiphon-tls above) and wrap that one assignment with a type conversion;
# BufferPacketType is an int in both transport versions. The wrapper is
# only installed when a factory is set, preserving srtp's nil check.
go mod edit -dropreplace github.com/Psiphon-Labs/pion-webrtc/v4 2>/dev/null || true
PSI_WEBRTC_PATCH_DIR="$ROOT/vendor/pion-webrtc-patched"
rm -rf "$PSI_WEBRTC_PATCH_DIR"
go mod download github.com/Psiphon-Labs/pion-webrtc/v4
PSI_WEBRTC_MOD_DIR="$(go list -m -f '{{.Dir}}' github.com/Psiphon-Labs/pion-webrtc/v4)"
cp -r "$PSI_WEBRTC_MOD_DIR" "$PSI_WEBRTC_PATCH_DIR"
chmod -R u+w "$PSI_WEBRTC_PATCH_DIR"
python3 - "$PSI_WEBRTC_PATCH_DIR/dtlstransport.go" <<'PYEOF'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
t = p.read_text()
t = t.replace('"fmt"\n', '"fmt"\n\t"io"\n', 1)
t = t.replace(
    '"github.com/pion/rtcp"\n',
    '"github.com/pion/rtcp"\n\t"github.com/pion/transport/v4/packetio"'
    '\n\tpacketio5 "github.com/pion/transport/v5/packetio"\n', 1)
old = "\t\tBufferFactory: t.api.settingEngine.BufferFactory,\n"
assert old in t, "BufferFactory assignment not found"
t = t.replace(old, "", 1)
anchor = "\tif t.api.settingEngine.replayProtection.SRTP != nil {"
assert anchor in t, "replayProtection anchor not found"
add = (
    "\tif t.api.settingEngine.BufferFactory != nil {\n"
    "\t\tsrtpConfig.BufferFactory = func(packetType packetio5.BufferPacketType, ssrc uint32) io.ReadWriteCloser {\n"
    "\t\t\treturn t.api.settingEngine.BufferFactory(packetio.BufferPacketType(packetType), ssrc)\n"
    "\t\t}\n"
    "\t}\n"
)
t = t.replace(anchor, add + anchor, 1)
p.write_text(t)
PYEOF
go mod edit -replace=github.com/Psiphon-Labs/pion-webrtc/v4="$PSI_WEBRTC_PATCH_DIR"

# The Xray fork's singbox DNS transport implements the newer sing-box
# lifecycle signature Start(StartStage, *adapter.Scope); sing-box-minimal
# has no adapter.Scope and its Lifecycle is Start(StartStage). Adjust the
# fetched clone in place (idempotent: a no-op once patched / on retry).
sed -i 's/func (t \*lookupTransport) Start(adapter.StartStage, \*adapter.Scope) error/func (t *lookupTransport) Start(adapter.StartStage) error/' \
  "$ROOT/vendor/xray-core/proxy/singbox/dns.go"

gomobile bind -v -x -trimpath -androidapi "$ANDROID_API" -target="$TARGETS" -tags="$SINGBOX_TAGS,novpn" -ldflags="$LDFLAGS" -o "$RAW" \
  github.com/2dust/AndroidLibXrayLite \
  github.com/sagernet/sing-box/experimental/libbox \
  github.com/Psiphon-Labs/psiphon-tunnel-core/MobileLibrary/psi \
  github.com/getlantern/lantern/lantern-core/mobile \
  github.com/getlantern/lantern/lantern-core/utils \
  zeddns \
  masterdnsvpn-go/mobile

echo ">>> inject ca.psiphon.PsiphonTunnel"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
unzip -o "$RAW" -d "$WORK/psi" >/dev/null

# Package the NDK's libc++_shared.so beside libgojni.so for every ABI in
# the AAR (see CGO_LDFLAGS above): libgojni.so DT_NEEDEDs it via go-libutp,
# Android does not ship it, and without it libgojni.so fails to load and
# every gomobile engine dies with it.
NDK_SYSROOT_LIB="$(ls -d "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/sysroot/usr/lib 2>/dev/null | head -1)"
[ -n "$NDK_SYSROOT_LIB" ] || { echo "no NDK sysroot lib dir under $ANDROID_NDK_HOME" >&2; exit 1; }
for abi_dir in "$WORK"/psi/jni/*/; do
  [ -d "$abi_dir" ] || continue
  case "$(basename "$abi_dir")" in
    arm64-v8a)   triple=aarch64-linux-android ;;
    armeabi-v7a) triple=arm-linux-androideabi ;;
    x86_64)      triple=x86_64-linux-android ;;
    x86)         triple=i686-linux-android ;;
    *) echo "::error::unknown ABI dir $abi_dir" >&2; exit 1 ;;
  esac
  cp "$NDK_SYSROOT_LIB/$triple/libc++_shared.so" "$abi_dir/"
  echo ">>> packaged libc++_shared.so for $(basename "$abi_dir")"
done

# Fail here, not on a user's phone, if any packaged .so DT_NEEDEDs a
# libc++_shared.so that is not sitting next to it in the AAR.
LLVM_READELF="$(ls "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-readelf 2>/dev/null | head -1)"
if [ -n "$LLVM_READELF" ]; then
  for so in "$WORK"/psi/jni/*/*.so; do
    [ -f "$so" ] || continue
    if "$LLVM_READELF" -d "$so" | grep -q 'libc++_shared\.so' \
        && [ ! -f "$(dirname "$so")/libc++_shared.so" ]; then
      echo "::error::$so depends on libc++_shared.so, which is not packaged beside it" >&2
      exit 1
    fi
  done
  echo ">>> libc++_shared.so dependency satisfied in AAR"
fi

"$JAVA_HOME/bin/javac" -d "$WORK" -bootclasspath "$ANDROID_JAR" -source 1.8 -target 1.8 \
  -classpath "$WORK/psi/classes.jar" "$PSI_DIR/PsiphonTunnel/PsiphonTunnel.java"
( cd "$WORK" && "$JAVA_HOME/bin/jar" uf psi/classes.jar ca/psiphon/*.class )

cat > "$WORK/psi/AndroidManifest.xml" <<'EOF'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="ca.psiphon">
    <uses-sdk android:minSdkVersion="24" />
</manifest>
EOF
rm -rf "$WORK/psi/res/xml" 2>/dev/null || true

printf -- '-keep class psi.** { *; }\n-keep class ca.psiphon.** { *; }\n-keep class libbox.** { *; }\n-keep class mobile.** { *; }\n' >> "$WORK/psi/proguard.txt"

rm -f "$OUT.tmp"
( cd "$WORK/psi" && zip -r "$OUT.tmp" ./ >/dev/null )
mv -f "$OUT.tmp" "$OUT"
rm -f "$RAW"
echo ">>> wrote $OUT"
ls -la "$OUT"
