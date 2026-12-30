#!/usr/bin/env python3
"""Zip downloadable engine packs out of jniLibs and remove them from the APK.

Owner decision 2026-12-30: keep ONLY Xray and sing-box in the main APK.
Every standalone native engine binary becomes a pack in the private
validbv/NarcicEngines releases: engine-<id>-<abi>.zip containing
<abi>/<lib>.so files, plus manifest.json with SHA-256 + size per pack.

Lantern/Psiphon/DNS tunnels are inside the combined nrgcore gomobile
AAR with Xray/sing-box and cannot be packed here until that bind is
split. Narcic TG and config engines have no native binary to pack.
"""
import hashlib
import json
import pathlib
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
JNILIBS = ROOT / "app/src/main/jniLibs"
DIST = ROOT / "dist"

CONFIG_PACKS = ["windscribe", "tunnelbear", "outline", "argo", "softether"]

PACKS = {
    "geph": ["libgeph.so"],
    "urnetwork": ["liburnetwork.so"],
    "firefox": ["libnarcissus.so"],
    "opera": ["libopera.so"],
    "warp": ["libwarp.so"],
    "tor": ["libtor.so", "libwebtunnel.so"],
}


def main() -> None:
    DIST.mkdir(exist_ok=True)
    manifest = {"packs": {}}
    # Size inventory of every native lib before removal.
    for so in sorted(JNILIBS.rglob("*.so")):
        print(f"native {so.relative_to(JNILIBS)} {so.stat().st_size}")
    for abi_dir in sorted(p for p in JNILIBS.iterdir() if p.is_dir()):
        abi = abi_dir.name
        for pack_id, libs in PACKS.items():
            present = [abi_dir / lib for lib in libs if (abi_dir / lib).is_file()]
            if not present:
                print(f"pack {pack_id} {abi}: no binaries, skipped")
                continue
            missing = [lib for lib in libs if not (abi_dir / lib).is_file()]
            if missing:
                raise SystemExit(f"pack {pack_id} {abi}: missing {missing}")
            zip_path = DIST / f"engine-{pack_id}-{abi}.zip"
            with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as zf:
                for lib_path in present:
                    zf.write(lib_path, f"{abi}/{lib_path.name}")
            data = zip_path.read_bytes()
            manifest["packs"].setdefault(pack_id, {})[abi] = {
                "name": zip_path.name,
                "sha256": hashlib.sha256(data).hexdigest(),
                "size": len(data),
            }
            for lib_path in present:
                lib_path.unlink()
            print(f"pack {pack_id} {abi}: {zip_path.name} {len(data)} bytes")
    # Config/catalog packs: Kotlin engines with no native binary. The
    # zip carries catalog.json (engine metadata); downloading it gates
    # selection in the app. Size saving is negligible by design.
    for pack_id in CONFIG_PACKS:
        catalog = json.dumps(
            {"engine": pack_id, "kind": "config", "version": 1}, indent=2
        ).encode()
        for abi in ("arm64-v8a", "armeabi-v7a", "x86_64"):
            zip_path = DIST / f"engine-{pack_id}-{abi}.zip"
            with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as zf:
                zf.writestr(f"{abi}/catalog.json", catalog)
            data = zip_path.read_bytes()
            manifest["packs"].setdefault(pack_id, {})[abi] = {
                "name": zip_path.name,
                "sha256": hashlib.sha256(data).hexdigest(),
                "size": len(data),
            }
            print(f"config pack {pack_id} {abi}: {zip_path.name} {len(data)} bytes")
    (DIST / "manifest.json").write_text(json.dumps(manifest, indent=2))
    print("manifest.json written:", sorted(manifest["packs"]))


if __name__ == "__main__":
    main()
