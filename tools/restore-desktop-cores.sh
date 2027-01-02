#!/usr/bin/env bash
# Restore desktop core sources removed from main by the engine-pack separation
# commit 7b9c512 ("Move engine packs to NarcicEngines", 2026-12-30). Android
# downloads those engines as packs, but the desktop build still compiles them
# from source: NarcissusDriver, WarpEngineHost and UrnetworkDriver expect the
# resulting binaries in the desktop bundle. The exact pre-separation tree is
# checked out from the pinned parent commit; nothing is vendored back into
# main, so the APK-only Gateway tree stays as the separation intended.
set -euo pipefail

PIN="4adb43185061acbddd56ff224bcbe8f0b37f6a77"
PATHS=(
  tools/narcissus-core
  tools/warp-core
  tools/build-narcissus.sh
  tools/build-urnetwork-core.sh
)

missing=0
for p in "${PATHS[@]}"; do
  [ -e "$p" ] || missing=1
done
if [ "$missing" = "0" ]; then
  echo "desktop core sources already present"
  exit 0
fi

# actions/checkout is shallow by default; fetch just the pinned commit.
if ! git cat-file -e "$PIN^{commit}" 2>/dev/null; then
  git fetch --depth=1 origin "$PIN"
fi
git checkout "$PIN" -- "${PATHS[@]}"

for p in "${PATHS[@]}"; do
  if [ ! -e "$p" ]; then
    echo "::error::restore failed, still missing: $p"
    exit 1
  fi
done
echo "restored desktop core sources from $PIN:"
printf '  %s\n' "${PATHS[@]}"
