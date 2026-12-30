# NarcicEngines

Downloadable engine packs for NarcicGateway. Each release contains:

- `manifest.json` — pack id -> ABI -> {url, sha256, size}
- `engine-<id>-<abi>.zip` — contains `<abi>/lib<name>.so`

The app reads
`https://github.com/validbv/NarcicEngines/releases/latest/download/manifest.json`,
downloads the pack for the device ABI, verifies SHA-256, and installs it.
Packs are produced by the NarcicGateway android-release workflow
(stage 1: geph, urnetwork, firefox, opera).
