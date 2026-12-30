#!/usr/bin/env bash
# Publish engine packs to the private validbv/NarcicEngines repo.
# Needs GH_TOKEN = ENGINES_WRITE_TOKEN secret: a fine-grained token with
# Contents: Read and write on NarcicEngines ONLY. This token lives only
# in CI secrets; it must never ship in the APK (the app carries the
# separate read-only ENGINES_TOKEN).
set -euo pipefail
if [ -z "${GH_TOKEN:-}" ]; then
  echo "::error::ENGINES_WRITE_TOKEN secret is missing; engine packs cannot be published to NarcicEngines and in-app download will 404"
  exit 1
fi
ls dist/engine-*.zip dist/manifest.json >/dev/null
TAG="${ENGINES_PACK_TAG:-packs}"
if gh release view "$TAG" --repo validbv/NarcicEngines >/dev/null 2>&1; then
  gh release upload "$TAG" dist/engine-*.zip dist/manifest.json \
    --repo validbv/NarcicEngines --clobber
else
  gh release create "$TAG" dist/engine-*.zip dist/manifest.json \
    --repo validbv/NarcicEngines \
    --title "Engine packs" \
    --notes "Downloadable NarcicGateway engine packs. The app reads the latest release."
fi
echo "engine packs published to validbv/NarcicEngines release $TAG"
