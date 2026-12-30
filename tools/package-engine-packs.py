#!/usr/bin/env python3
"""Package stage-1 engine packs and remove their cores from jniLibs.

Run in CI after native artifacts are copied into app/src/main/jniLibs,
before assembling the APK. Writes dist/engine-<id>-<abi>.zip and
dist/manifest.json (SHA-256 + size) for the validbv/NarcicEngines
release, and prints the native size inventory.
"""
import hashlib, json, os, zipfile

PACKS = {"geph": "libgeph.so", "urnetwork": "liburnetwork.so",
         "firefox": "libnarcissus.so", "opera": "libopera.so"}
ABIS = ("arm64-v8a", "armeabi-v7a", "x86_64")

os.makedirs("dist", exist_ok=True)
print("native size inventory (bytes):")
for root, _, files in os.walk("app/src/main/jniLibs"):
    for f in sorted(files):
        p = os.path.join(root, f)
        print(os.path.getsize(p), p)
if os.path.isfile("app/libs/nrgcore.aar"):
    print(os.path.getsize("app/libs/nrgcore.aar"), "app/libs/nrgcore.aar")

manifest = {"version": 1, "packs": {}}
for pid, lib in PACKS.items():
    manifest["packs"][pid] = {}
    for abi in ABIS:
        src = f"app/src/main/jniLibs/{abi}/{lib}"
        if not os.path.isfile(src):
            print(f"::warning::{src} missing; no {pid} pack for {abi}")
            continue
        name = f"engine-{pid}-{abi}.zip"
        with zipfile.ZipFile(f"dist/{name}", "w", zipfile.ZIP_DEFLATED) as z:
            z.write(src, f"{abi}/{lib}")
        data = open(f"dist/{name}", "rb").read()
        manifest["packs"][pid][abi] = {
            "url": f"https://github.com/validbv/NarcicEngines/releases/latest/download/{name}",
            "sha256": hashlib.sha256(data).hexdigest(),
            "size": len(data),
        }
        os.remove(src)
        print(f"pack {name}: {len(data)} bytes (removed {src} from APK)")
open("dist/manifest.json", "w").write(json.dumps(manifest, indent=2))
print(json.dumps(manifest, indent=2))
