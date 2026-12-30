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
  `https://github.com/validbv/NarcicEngines/releases/latest/download/manifest.json`).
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
