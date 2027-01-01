# Xray separation: last-good checkpoint and rollback

Owner condition (2027-01-01): continue the separation only while the
last healthy build is preserved and the way back is never lost.

## Last-good checkpoint (do not overwrite)

- NarcicGateway `main`: `871cf9ad2d6ae470942d1e64e539c54bdc663880`
  (merge of PR #40, PattNG core options complete).
- Backup branch: `backup/last-good-871cf9a` points at the same commit.
- Core pin: `valid7996/Xray-core@5cc0cdebad47b4d45e9ecc747a415855da5fbc9e`
  in `tools/core-sources.txt`.
- App version: 4.4.1 / versionCode 164.
- The existing mixed v4.4.1 release, its tag and assets are untouched;
  no build, release, tag or asset is overwritten or deleted by this work.

## Separation branch

All separation work happens on `feat/xray-separation-patterniha`
(draft PR #41). That branch pins the merged fork
`validbv/Xray-core@042aa0bb60a92c775280c91b17dec085b156cee2`;
`main` and the backup branch above do not. `main` is only updated by
merging that branch's PR after hard terminal tests pass; the final
proof is the owner's device test.

## Rollback

1. If the separation PR has not merged: close it and delete
   `feat/xray-separation-patterniha`; `main` is already the last-good
   state.
2. If it has merged and misbehaves: revert the merge commit
   (`git revert -m 1 <merge-commit>`) or reset `main` to
   `backup/last-good-871cf9a` (`871cf9ad`), which restores the
   `valid7996/Xray-core@5cc0cde` pin and the combined nrgcore bind.
3. The fork `validbv/Xray-core` (upstream `patterniha/Xray-core`) can
   stay; nothing in the last-good build references it.

## Target architecture

- `autoselect` outbound ported into the `validbv/Xray-core` fork.
- sing-box stays in nrgcore; Xray reaches it through a local SOCKS
  bridge (no singbox outbound inside the separated core).
- `runtimeReport` / `cryptoAcceleration` rebuilt in the app layer
  from process state, metrics memstats and CPU features.
- Xray runs as standalone `libxray.so` in jniLibs; libv2ray leaves the
  nrgcore gomobile bind; sing-box/cronet/Lantern/Psiphon stay.
- TUN always through the hev/zeptun bridge to the Xray SOCKS inbound;
  stats/autoselect through tag-only metrics behind an authenticated
  loopback SOCKS inbound (no API/metrics listener, no pprof port);
  delay through the SOCKS inbound.
- The app itself stays `addDisallowedApplication` so the child process
  (same UID) never routes into its own TUN.
