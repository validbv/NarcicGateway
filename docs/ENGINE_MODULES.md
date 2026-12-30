# Engine modules (downloadable packs)

Owner decision: keep Xray, sing-box, Lantern, WARP, Narcic TG and Tor in
the main APK. Other engines become downloadable packs hosted in a
separate repository, **validbv/NarcicEngines**, with its own releases.
The app downloads a pack only when the user picks that engine, shows a
«نیاز به دانلود» badge until then, verifies SHA-256 from
`manifest.json`, and can delete the pack again.

## Size inventory (main 291ea60, before stage 1)

- Release v4.4.1 arm64 APK: about 143–160 MB depending on asset;
  universal about 297 MB.
- `app/libs/nrgcore.aar` is one combined gomobile bind:
  Xray + sing-box (libbox) + Psiphon + Lantern + DNSTT/VayDNS/MasterDNS.
  Psiphon cannot leave the APK until this bind is split (stage 2).
- Standalone native binaries in `jniLibs/<abi>/` (child processes):
  libtor + libwebtunnel (Tor, kept), libwarp (WARP, kept),
  libgeph, liburnetwork, libnarcissus (Firefox), libopera (Opera),
  plus small helpers (hev, openconnect, zeptun, snispoof, DNS clients,
  soar). CI now prints every `.so` size (`native size inventory`) so
  the exact per-engine breakdown is in each build log.
- Windscribe, TunnelBear, Outline, Proton, SoftEther and Argo are
  config/Kotlin engines running on shared cores (WireGuard/OpenVPN/
  sing-box/Xray); they have no separate native binary, so removing
  them would save almost nothing. They stay listed; a later stage can
  gate them behind a pack flag if the owner still wants it.

## Stage 1 (this change)

- Packs: Geph, URnetwork, Firefox VPN, Opera — the four standalone
  cores. CI zips each per ABI as `engine-<id>-<abi>.zip`, writes
  `manifest.json` with SHA-256 + size, removes the `.so` files from
  `jniLibs` before assembling, and uploads packs + manifest with the
  release assets. Copy those assets to a validbv/NarcicEngines release
  (the app reads
  the GitHub API (private repo, see below)).
- App: `EnginePacks` downloads with progress, verifies SHA-256,
  installs to `filesDir/engine-packs/<id>/`, deletes on request, and
  runs downloaded cores through the system linker (Android W^X blocks
  direct exec from app storage; Geph already had this fallback).
  Bundled copies still work as fallback if present.
- Engines list: pack engines show «نیاز به دانلود» / downloading
  percent; tapping the row downloads instead of selecting.

## Remaining stages

1. Create validbv/NarcicEngines (connector cannot create repos:
   403 Resource not accessible by integration) and publish the first
   pack release; optionally add a cross-repo upload token secret so CI
   publishes packs there directly. Template in `engines-repo/`.
2. Split Psiphon out of nrgcore into its own gomobile AAR pack
   (DexClassLoader + native lib), then remove it from the main bind.
3. Device-verify each downloaded pack connects (linker exec) before
   calling the size drop done.

## Workflow patch still needed (connector has no workflows permission)

In `.github/workflows/android-release.yml`, after the native artifacts
are copied into `app/src/main/jniLibs`, add:

```yaml
          python3 tools/package-engine-packs.py
```

and drop `libnarcissus liburnetwork libgeph` from the missing-lib
warning list and the `libopera.so` hard-fail check. Until this patch
lands and the first NarcicEngines release is published, the cores stay
bundled and the app uses them as fallback, so nothing breaks.

## Private NarcicEngines + ENGINES_TOKEN (2026-12-30)

Owner made validbv/NarcicEngines **private** and created a fine-grained
token (Contents: read-only, only NarcicEngines), stored as the
`ENGINES_TOKEN` Actions secret in NarcicGateway. The app now:

- lists the latest release via
  `GET https://api.github.com/repos/validbv/NarcicEngines/releases/latest`
- downloads `manifest.json` and each `engine-<id>-<abi>.zip` from the
  release asset API endpoint (`Accept: application/octet-stream`),
- sends `Authorization: Bearer <token>` only to `api.github.com`
  (never to the signed-storage redirect target, never logged).

The token reaches the app only at build time: `app/build.gradle.kts`
reads env `ENGINES_TOKEN` into `BuildConfig.ENGINES_TOKEN` (empty when
unset, e.g. local builds). It is never committed. Note the token is
extractable from the APK; it is read-only and scoped to NarcicEngines
only, so worst case is someone downloading the engine packs.

### Workflow patch still needed (connector has no workflows permission)

In `.github/workflows/android-release.yml`, give both gradle build
steps the secret. Step `Test and build` becomes:

```yaml
      - name: Test and build
        env:
          ENGINES_TOKEN: ${{ secrets.ENGINES_TOKEN }}
        run: bash tools/gradle-ci.sh :app:testDebugUnitTest :app:assembleRelease -Pnarcicgeteway.includeDefaultSubs=false
```

and step `Build with default subscriptions` gains one env line:

```yaml
        env:
          ENGINES_TOKEN: ${{ secrets.ENGINES_TOKEN }}
          VAULT_WORKER_URL: ${{ secrets.VAULT_WORKER_URL }}
```

Without this patch the APK is built with an empty token and pack
download from the private repo fails with HTTP 404.

### Publishing packs to NarcicEngines

`ENGINES_TOKEN` is read-only, so CI cannot upload packs to
NarcicEngines. The pack zips + `manifest.json` are produced in `dist/`
and uploaded with the NarcicGateway release assets; copy them into a
release in validbv/NarcicEngines (any tag; the app reads the latest
release). A write-scoped token would be needed for CI to publish
directly — deliberately not used, since that token would ship in the
APK.

## Fix 2026-12-30: pack download HTTP 404 on device

Device log (build #85): `engine-pack opera/urnetwork/geph/firefox
download failed: HTTP 404`, UI showed downloading then stopped.
Root cause: CI uploaded packs only with the NarcicGateway release
assets, while the app reads the latest release of the private
validbv/NarcicEngines, which had no release/assets yet, and the app's
read-only token cannot upload. App now shows a clear
"Download failed - tap to retry" badge (error preserved across
refresh, one automatic retry for transient failures, no retry loop on
404) and falls back to the NarcicGateway release assets if the token
can read them.

### Required: ENGINES_WRITE_TOKEN secret + workflow publish step

Owner creates a SECOND fine-grained token (Contents: Read and write,
only validbv/NarcicEngines) and stores it in NarcicGateway Actions
secrets as `ENGINES_WRITE_TOKEN`. It is CI-only and never ships in the
APK; the app keeps the read-only `ENGINES_TOKEN`.

Workflow patch (connector has no workflows permission; apply in the
browser): in `.github/workflows/android-release.yml`, immediately
after the `Publish Android APKs to GitHub Release` step, add:

```yaml
      - name: Publish engine packs to NarcicEngines
        if: ${{ inputs.release_tag != '' }}
        env:
          GH_TOKEN: ${{ secrets.ENGINES_WRITE_TOKEN }}
        run: bash tools/publish-engine-packs.sh
```

`tools/publish-engine-packs.sh` creates/updates the `packs` release in
validbv/NarcicEngines with `dist/engine-*.zip` + `dist/manifest.json`
(--clobber) and fails the build loudly if the secret is missing, so a
release can never again ship with packs the app cannot download.

## Owner decision 2026-12-30: separate ALL engines except Xray/sing-box

Supersedes the earlier keep-list. Inventory:

| Engine | Form | Pack status |
|---|---|---|
| Xray, sing-box | nrgcore gomobile | **kept in APK** |
| Geph, URnetwork, Firefox, Opera | standalone .so | pack (stage 1) |
| WARP | libwarp.so child process | **pack now** (linker exec) |
| Tor + WebTunnel | libtor.so + libwebtunnel.so | **pack now** (exec via linker; JNI dlopen from writable storage is blocked, so downloaded Tor runs as child process) |
| Lantern, Psiphon, DNSTT/VayDNS/MasterDNS | inside combined nrgcore AAR with Xray/sing-box | **blocked**: split nrgcore into per-engine gomobile AAR packs (DexClassLoader + native lib), remove from main bind |
| Narcic TG | pure Kotlin, no native binary | blocked on dynamic feature/dex pack; size saving negligible |
| Windscribe, TunnelBear, Outline, Proton, SoftEther, Argo | Kotlin/config on shared cores (WireGuard/OpenVPN/Xray/sing-box) + small helpers | no separate binary; gate behind pack flag / dex pack later, saving negligible |

`tools/package-engine-packs.py` now packs geph/urnetwork/firefox/
opera/warp/tor per ABI, writes manifest.json, removes the .so files
from jniLibs before assembling, and prints the native size inventory.
Downloaded packs always run through the system linker
(`/system/bin/linker64 <so>`): Android W^X denies direct exec from
app storage (device error=13, Firefox 2026-12-30).

Remaining exact blockers:
1. nrgcore split for Lantern/Psiphon/DNS (gomobile bind per engine,
   AAR pack download + DexClassLoader, native lib extraction).
2. Narcic TG + config engines: dynamic feature/dex pack mechanism.
3. CI must publish packs to NarcicEngines (ENGINES_WRITE_TOKEN +
   publish step) and stop warning/failing on removed libwarp/libtor/
   libwebtunnel in jniLibs checks (workflow edit via browser).
4. Device-verify WARP and Tor downloaded packs connect.

## Engine audit 2026-12-30 (main c176613)

- Pack catalog now also includes config/catalog packs for Windscribe,
  TunnelBear, Outline, Argo and SoftEther (catalog.json marker, same
  download/badge/delete flow). Their Kotlin/config code stays in the
  APK on shared cores (WireGuard/OpenVPN/Xray/sing-box/SoftEther
  bridge), so APK size saving is negligible; separation is gating,
  not code removal. Built-in catalogs are tiny (Windscribe ~9 KB,
  Argo ~13 KB source); SoftEther/Outline/TunnelBear fetch servers
  online. Real code removal needs dynamic feature/dex packs.
- Fixed: Opera availability gate used canExecute(), false for
  downloaded packs in app storage (linker exec only needs readable).
- Fixed: Warp row was filtered out of the engines list, making its
  download badge unreachable after WARP became a pack.
- Broken/blocked: NarcicEngines pack script did not pack warp/tor and
  its engine-natives has no opera/tor jobs, so opera/tor packs cannot
  publish from there yet; Gateway natives still bundles libtor +
  libwebtunnel into the APK. Lantern/Psiphon/DNS remain in nrgcore.
