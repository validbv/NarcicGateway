#!/usr/bin/env bash
# Builds the URnetwork core for the desktop (Linux / Windows / macOS).
#
# The thin Go wrapper is MLM VPN's third_party/urnetwork-core (GPLv3, see NOTICE):
# it is fetched at build time at a pinned commit and never committed to this repo,
# exactly as the Android job in .github/workflows/android-natives.yml does. The SDK
# underneath it (github.com/urnetwork/sdk and siblings) is MPL-2.0. Keep the pinned
# commits below in step with the Android job.
#
# Desktop patches applied to the fetched copy (the corresponding source is the
# pinned commit plus this script):
#   * tunfd.go (the Android TUN-descriptor socket, SCM_RIGHTS) is unix-only; on
#     Windows it is replaced by a stub that refuses -tun-sock. The desktop always
#     drives the core in SOCKS5 mode and carries TUN itself (hev/zeptun).
#   * deviceSpec reports the real OS (runtime.GOOS) instead of "android", and the
#     client version / default device description name this app.
#   * Provide stays OFF: the build fails unless the wrapper still sets
#     ProvideModeNone and disables the provide extender, so this device never
#     relays traffic for other URnetwork users.
#
# Usage:
#   OUT=path/to/urnetwork[.exe] GOOS=linux|windows|darwin GOARCH=amd64|arm64 \
#   CGO_ENABLED=0|1 [CC=...] [WORK=dir] bash tools/build-urnetwork-core.sh
set -euo pipefail

OUT="${OUT:?OUT is required}"
GOOS="${GOOS:-$(go env GOOS)}"
GOARCH="${GOARCH:-$(go env GOARCH)}"
CGO_ENABLED="${CGO_ENABLED:-0}"
WORK="${WORK:-$(mktemp -d)}"
mkdir -p "$WORK" "$(dirname "$OUT")"
case "$OUT" in
  /*|[A-Za-z]:/*) ;;
  *) OUT="$PWD/$OUT" ;;
esac

MLM_COMMIT="fa64b25dd61237a3f6738f1494deb20cf756eee7"
clone_pinned() {
  if [ -d "$3/.git" ]; then
    ( cd "$3" && git checkout -q "$2" )
    return
  fi
  git init -q "$3" && ( cd "$3" && git remote add origin "$1" &&
    git fetch -q --depth 1 origin "$2" && git checkout -q "$2" )
}
clone_pinned https://github.com/mlmvpn/mlmvpn_android.git "$MLM_COMMIT" "$WORK/mlm"
CORE="$WORK/core"
rm -rf "$CORE"
cp -r "$WORK/mlm/third_party/urnetwork-core" "$CORE"
clone_pinned https://github.com/urnetwork/sdk.git a3048a4e77717748b332e9be2196970ffa82debe "$WORK/sdk"
clone_pinned https://github.com/urnetwork/connect.git f4bd8db532b9fd9a48dbba401d65a867b41b6fc0 "$WORK/connect"
clone_pinned https://github.com/urnetwork/glog.git e4773a4579a56a710f4a90b68580d2e82263b114 "$WORK/glog"
clone_pinned https://github.com/urnetwork/goidenticons.git 31288024c2457a39d37cad58d3749fd8f6df1aa6 "$WORK/goidenticons"
clone_pinned https://github.com/urnetwork/gvisor.git 9666f1a857f1042853a0a50da2e5e338832b7136 "$WORK/gvisor"
clone_pinned https://github.com/urnetwork/quic-go.git dea870c3e5e6f20e98f0ff2ba38c06d877d1e521 "$WORK/quic-go"
clone_pinned https://github.com/urnetwork/proxy.git 44b5d06a1b53fb333a7eb85a09b3302f6e57ac6c "$WORK/proxy"
clone_pinned https://github.com/urnetwork/userwireguard.git 342f0aa665469b97e4e3373ff80b167920c015ce "$WORK/userwireguard"
# The wrapper's go.mod is missing replaces for these three: only the main
# module's replaces apply in Go, the ones in sdk/go.mod are ignored.
printf '%s\n' 'replace github.com/urnetwork/quic-go => ../quic-go' \
  'replace github.com/urnetwork/proxy => ../proxy' \
  'replace github.com/urnetwork/userwireguard => ../userwireguard' >> "$CORE/go.mod"

# ── desktop patches ──────────────────────────────────────────────────────────
# Provide must stay off (see header). Fail loudly if a future pin changes this.
grep -q 'device.SetProvideMode(sdk.ProvideModeNone)' "$CORE/run.go" || {
  echo "::error::urnetwork wrapper no longer sets ProvideModeNone; refusing to build" >&2; exit 1; }
grep -q 'settings.ProvideExtenderEnabled = false' "$CORE/run.go" || {
  echo "::error::urnetwork wrapper no longer disables the provide extender; refusing to build" >&2; exit 1; }
grep -q 'settings.DefaultProvideExtender = false' "$CORE/run.go" || {
  echo "::error::urnetwork wrapper no longer defaults provide extender off; refusing to build" >&2; exit 1; }

# Report the real desktop OS as the device spec instead of "android".
sed -i.bak 's/const deviceSpec = "android"/var deviceSpec = runtime.GOOS/' "$CORE/run.go"
grep -q 'var deviceSpec = runtime.GOOS' "$CORE/run.go" || {
  echo "::error::deviceSpec patch did not apply" >&2; exit 1; }
sed -i.bak 's#^\t"path/filepath"$#\t"path/filepath"\n\t"runtime"#' "$CORE/run.go"
grep -q '"runtime"' "$CORE/run.go" || { echo "::error::runtime import patch did not apply" >&2; exit 1; }

# Name this client instead of the Android one.
sed -i.bak 's/const appVersion = "mlmvpn-android"/const appVersion = "narcicgeteway-desktop"/' "$CORE/main.go"
grep -q 'narcicgeteway-desktop' "$CORE/main.go" || {
  echo "::error::appVersion patch did not apply" >&2; exit 1; }
sed -i.bak 's/"desc", "MLMVPN"/"desc", "NarcicGetway"/' "$CORE/main.go"
rm -f "$CORE"/*.bak

# The TUN-descriptor socket is unix-only (SCM_RIGHTS); stub it on Windows.
{ printf '//go:build !windows\n\n'; cat "$CORE/tunfd.go"; } > "$CORE/tunfd.go.new"
mv "$CORE/tunfd.go.new" "$CORE/tunfd.go"
cat > "$CORE/tunfd_windows.go" <<'EOF'
//go:build windows

package main

import (
	"errors"

	"github.com/urnetwork/sdk"
)

// The desktop drives this core in SOCKS5 mode on every OS and carries TUN
// itself; the Android TUN-descriptor socket does not exist on Windows.
func serveTun(device *sdk.DeviceLocal, path string) error {
	return errors.New("tun socket is not supported on windows; use -socks")
}
EOF

export GOFLAGS='-mod=mod'
# connect's go.mod requires go >= 1.27.4 even though the wrapper says 1.26.5;
# pin the toolchain the Android job builds with (setup-go 1.27.4 there).
export GOTOOLCHAIN="${GOTOOLCHAIN:-go1.27.4}"
# The link step needs far more scratch than a small /tmp may have.
export GOTMPDIR="${GOTMPDIR:-$WORK/gotmp}"
mkdir -p "$GOTMPDIR"
LDFLAGS="-s -w -checklinkname=0"
if [ "$GOOS" = "windows" ] && [ "$CGO_ENABLED" = "1" ]; then
  # Static mingw runtime: the shipped .exe must not need libwinpthread-1.dll
  # or friends next to it.
  LDFLAGS="$LDFLAGS -linkmode external -extldflags '-static'"
fi
echo "building urnetwork core: GOOS=$GOOS GOARCH=$GOARCH CGO_ENABLED=$CGO_ENABLED CC=${CC:-} -> $OUT"
( cd "$CORE" && CGO_ENABLED="$CGO_ENABLED" GOOS="$GOOS" GOARCH="$GOARCH" \
    go build -trimpath -buildvcs=false -ldflags "$LDFLAGS" -o "$OUT" . )
[ -f "$OUT" ] || { echo "::error::urnetwork core was not built" >&2; exit 1; }
chmod +x "$OUT" 2>/dev/null || true
ls -lh "$OUT"
