# Xray core: patterniha fork and update path

Owner decision (2027-01-01): Xray is to be separated from the combined
nrgcore bind, the complete patterniha core is to be used, and patterniha
is to be forked into the validbv account so future updates can be synced:
`validbv/Xray-core`, upstream `patterniha/Xray-core`.

## Current pins and version relation

- NarcicGateway main before this change pins
  `valid7996/Xray-core` at `5cc0cdebad47b4d45e9ecc747a415855da5fbc9e`
  (Decoy222 ported from PattNG 2.4.9-P86 onto Cluvex/Xray 26.11.9).
  That core is not patterniha's core: it also carries Cluvex
  sing-box/cronet integration, a `singbox` outbound, an `autoselect`
  outbound and `proxy/singbox/dns.go`.
- PattNG on the owner's phone ran Xray 26.12.22 and gave internet with
  Decoy222 where Narcic got `no answer after the decoy sent`.
- `patterniha/AndroidLibXrayLite` `b20ccb2015c5856dd9e3c1b2c2718c84949e8179`
  replaces `github.com/xtls/xray-core` with
  `github.com/patterniha/xray-core` at
  `0ede5d30e0907e4c3a922daf79ebcaf1e8118040`
  ("Patterniha/Xray-core v26.12.30", 2026-12-31).
- Relation to official XTLS: patterniha HEAD contains XTLS `v26.12.22`
  completely (74 patterniha commits ahead, 0 behind) and is based on
  XTLS commit `15d4c8414e515fec8ea223de5e550379624339a9` (2026-12-31).
  It is 9 commits behind official `v26.12.31`
  (`b1ed35bdafa1625a8764fe8df95009fc66df0841`): the missing commits are
  the version bump, three README entries, a routing log fix, XDRIVE db
  backend + fixes, the own WebSocket implementation, and an HTTP/2
  PING/WINDOW_UPDATE change. A trial merge of `v26.12.31` into
  patterniha HEAD conflicts in `app/dns/nameserver_doh.go`,
  `common/version/version.go`, `infra/conf/transport_test.go` and
  `transport/internet/websocket/dialer.go`, so the fork must not claim
  to be "the latest core" until that merge is done and tested.
  Sync order: first sync `patterniha/Xray-core`, then optionally merge
  the newest XTLS tag and resolve those conflicts with Decoy222 tests.

## Fork

`validbv/Xray-core` exists as a fork of `patterniha/Xray-core`
(created 2027-01-01). Narcic's `autoselect` outbound was ported onto
it in `validbv/Xray-core#1`, with autoselect status in metrics
`/debug/vars` and pin/kick on metrics HTTP
(`/autoselect/pin`, `/autoselect/kick`) for the separated process.
That PR merged as `042aa0bb60a92c775280c91b17dec085b156cee2`; the
separation branch pins that merge in `tools/core-sources.txt`.
Last-good `main`/`backup/last-good-871cf9a` still pins
`valid7996/Xray-core@5cc0cde` and is the rollback state.

## Separation architecture

Implemented on `feat/xray-separation-patterniha` (draft PR #41):
Xray runs as a standalone native executable (`libxray.so` in jniLibs,
built per ABI by `tools/build-libxray.sh` and the `xray` natives CI
job), config file + loopback SOCKS inbound, TUN always through the
hev/zeptun bridge, traffic stats and autoselect status/pin/kick
through tag-only metrics (no API/metrics TCP listener and no pprof
port; the only way in is a per-session authenticated loopback SOCKS
inbound routed exclusively to the metrics outbound, and stats are
cumulative-counter diffs throttled to one request per 900 ms instead
of a statsquery subprocess per tick), delay
through the SOCKS inbound, and runtimeReport/cryptoAcceleration in
the app layer. `libv2ray` is removed from the nrgcore gomobile bind;
sing-box/cronet/Lantern/Psiphon stay in nrgcore.

Migrated Narcic features that lived in the Cluvex core:

- `autoselect` outbound: ported into the fork (above).
- `singbox` outbound: rewritten by `XraySeparatedConfig` to loopback
  SOCKS outbounds into `SingBoxBridge`; all sing-box fragments in one
  Xray config merge into one libbox instance with namespaced tags,
  and `dialerProxy` carriers become Xray SOCKS inbounds that the
  sing-box leaves detour through. There is no `singbox` outbound or
  sing-box DNS transport inside the separated core.
- libv2ray extras: runtimeReport/cryptoAcceleration rebuilt from
  process state, Xray API system stats and CPU features; delay and
  autoselect helpers go through SOCKS/metrics as above. Bridge,
  carrier and probe SOCKS hops use random per-session credentials.
  A raw-JSON `api` section is dropped and a raw `metrics` section is
  replaced by the tag-only metrics above, so raw configs cannot open
  an unauthenticated listener; internal tags are made collision-free
  against user inbound/outbound/api/metrics tags. WireGuard endpoints
  with split peer `allowed_ips` get route rules sending only those
  CIDRs to the endpoint and the rest direct, matching the old singbox
  outbound instead of blackholing non-allowed destinations.

Known limitations, stated plainly:

- Real browser-dialer runtime services (OkHttp/WebView) are still
  not implemented; `browserDialerMode` is preserved in
  profile/link/UI and raw JSON, but does not change dial behavior.
- libbox has one global command socket/service, so the main sing-box
  engine and a sing-box bridge cannot run at the same time; the
  second start fails explicitly (`LibboxSessionOwner`).
- Direct TUN fd passing to Xray is gone: Xray always bridges TUN
  through hev/zeptun, even if `useHevTun` is off.
- Final connection proof is the owner's device test; terminal tests
  and a green build do not prove phone connection.

Desktop does not move to the patterniha pin: desktop sing-box,
per-app TUN and probe run the combined core's `singbox` subcommand
(and cronet), which patterniha does not have. `tools/core-sources.txt`
therefore keeps a separate `vendor/xray-core-desktop` pin on the old
combined core (`valid7996/Xray-core@5cc0cde`); the shipped desktop
binary is still the prebuilt xray-r9 from `tools/cores.txt`, and the
desktop-natives workflow must fetch the desktop pin when it is next
rebuilt. If that core is missing, desktop sing-box fails explicitly
instead of silently starting the wrong binary.

## Update procedure

```bash
bash tools/update-xray-core.sh            # sync fork, update pin, run core tests
bash tools/update-xray-core.sh --check    # only report fork/upstream/XTLS relation
```

The script merges `patterniha/Xray-core` into a local clone of the
fork, prints the exact commit to pin in `tools/core-sources.txt`, and
runs build/vet plus autoselect/proxyman/metrics/infra/conf and
Decoy222/TLS tests. Pushing the synced fork and bumping the pin stay
explicit owner-approved steps.

## Core option inventory

patterniha/Xray-core `infra/conf` defines 476 distinct JSON option
names. Raw-JSON profiles in Narcic carry all of them unchanged.
Profile/link/UI support for the PattNG option set is inventoried in
`docs/PATTNG_OPTIONS.md`.
