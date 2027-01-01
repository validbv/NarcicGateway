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

## Fork blocker

Creating the fork through the GitHub connector failed on 2027-01-01:

```text
POST https://api.github.com/repos/patterniha/Xray-core/forks:
403 Resource not accessible by integration
```

`validbv/Xray-core` does not exist yet and no duplicate was created.
The owner (or a browser session on the validbv account) must fork
`patterniha/Xray-core` into `validbv` once, keeping the name
`Xray-core`; GitHub then keeps `patterniha/Xray-core` as upstream and
the "Sync fork" button / `tools/update-xray-core.sh` can update it.
Until the fork exists, `tools/core-sources.txt` must not point at
`validbv/Xray-core`, because every core fetch would fail.

## Separation architecture

Today Android has one gomobile AAR, `nrgcore.aar`, binding
AndroidLibXrayLite (libv2ray) + sing-box libbox + Psiphon + Lantern +
DNSTT/VayDNS/MasterDNS. A second gomobile AAR in the same APK would
duplicate the `go.*` classes and `libgojni.so`, so separation is one of:

1. Xray as a standalone native executable (`libxray.so` in jniLibs, run
   through the system linker like Tor/WARP), config file + SOCKS
   inbound, TUN through the existing hev bridge, stats through the
   Xray API inbound, delay through the SOCKS inbound. This is the
   cleanest update path: the fork builds one binary per ABI and
   nrgcore keeps sing-box/cronet/Lantern/Psiphon untouched.
2. Xray as a downloadable gomobile pack loaded with DexClassLoader
   (the stage-2 plan in `docs/ENGINE_MODULES.md`), keeping the
   libv2ray API and TUN fd passing.

Either way these Narcic features, which today live inside the Cluvex
core and do not exist in patterniha's core, must be migrated first or
they break silently:

- `autoselect` outbound (AutoSelect groups in XrayJsonBuilder).
- `singbox` outbound (sing-box servers/chains inside Xray, and the
  sing-box DNS transport `proxy/singbox/dns.go`).
- libv2ray extras: runtimeReport, cryptoAcceleration, autoselect
  delay helpers, browser-dialer reconcile (patterniha's
  AndroidLibXrayLite has reconcileBrowserDialer; the OkHttp/WebView
  dialer services themselves still have to be implemented in Narcic).

Desktop already runs Xray as a separate binary from
`vendor/xray-core`, so only the pin changes there.

## Update procedure

```bash
bash tools/update-xray-core.sh            # sync fork, update pin, run core tests
bash tools/update-xray-core.sh --check    # only report fork/upstream/XTLS relation
```

The script refuses to run while `validbv/Xray-core` does not exist,
merges `patterniha/Xray-core` into a local clone of the fork, prints
the exact commit to pin in `tools/core-sources.txt`, and runs the
Decoy222/dialMode test packages. Pushing the synced fork and bumping
the pin stay explicit owner-approved steps.

## Core option inventory

patterniha/Xray-core `infra/conf` defines 476 distinct JSON option
names. Raw-JSON profiles in Narcic carry all of them unchanged.
Profile/link/UI support for the PattNG option set is inventoried in
`docs/PATTNG_OPTIONS.md`.
