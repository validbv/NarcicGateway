#!/usr/bin/env bash
# Sync the validbv fork of patterniha/Xray-core and report the pin to use.
# The fork carries Narcic's autoselect outbound on top of patterniha; sync
# merges upstream patterniha, never the old Cluvex core.
set -euo pipefail
FORK="https://github.com/validbv/Xray-core.git"
UPSTREAM="https://github.com/patterniha/Xray-core.git"
XTLS="https://github.com/XTLS/Xray-core.git"
WORK="${XRAY_FORK_DIR:-$HOME/.cache/narcic-xray-fork}"
if [ ! -d "$WORK/.git" ]; then git clone "$FORK" "$WORK"; fi
cd "$WORK"
git remote get-url upstream >/dev/null 2>&1 || git remote add upstream "$UPSTREAM"
git remote get-url xtls >/dev/null 2>&1 || git remote add xtls "$XTLS"
git fetch upstream
git fetch xtls --tags
echo "fork HEAD:     $(git rev-parse HEAD)"
echo "upstream HEAD: $(git rev-parse upstream/main 2>/dev/null || git rev-parse upstream/HEAD)"
echo "ahead/behind upstream: $(git rev-list --left-right --count HEAD...upstream/main 2>/dev/null || echo unknown)"
LATEST_XTLS="$(git tag --list 'v*' --sort=-v:refname | head -1)"
echo "latest XTLS tag fetched: $LATEST_XTLS"
echo "ahead/behind $LATEST_XTLS: $(git rev-list --left-right --count HEAD...$LATEST_XTLS)"
if [ "${1:-}" = "--check" ]; then exit 0; fi
git merge --no-edit upstream/main
echo "synced fork commit: $(git rev-parse HEAD)"
echo "Pin this commit for vendor/xray-core in tools/core-sources.txt after tests pass:"
go build ./...
go vet ./proxy/autoselect ./app/proxyman/... ./app/metrics ./infra/conf
go test ./proxy/autoselect -count=1 -race
go test ./app/proxyman/... ./app/metrics ./infra/conf -count=1
go test ./transport/internet/decoy ./main/commands/all/tls -count=1
echo "Tests passed. Push the fork and bump the pin as explicit owner-approved steps."
