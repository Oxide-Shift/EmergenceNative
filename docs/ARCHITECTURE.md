# Emergence Native architecture — step 1

Decision date: 2026-11-26. **User requirements:** our own Android-first monorepo, four separately installed game apps, one frontend, Gears 3 first, 12 GB AYN Thor as primary target. This replaces the earlier one-package/splits plan. COGBox is a reference, not the project being forked.

## Packages and ownership

| App | Package | Explicit launch component | Current state |
|---|---|---|---|
| Emergence Native | `org.emergencenative.frontend` | `.MainActivity` | Built skeleton |
| Gears of War | `org.emergencenative.gow1` | `.GameActivity` | Manifest scaffold only |
| Gears of War 2 | `org.emergencenative.gow2` | `.GameActivity` | Manifest scaffold only |
| Gears of War 3 | `org.emergencenative.gow3` | `.GameActivity` | First engine target; manifest scaffold only |
| Judgment | `org.emergencenative.gowj` | `.GameActivity` | Manifest scaffold only |
| Capability probe | `org.emergencenative.thorprobe` | `.MainActivity` | Built ARM64 development APK |

**VERIFIED implementation:** the frontend declares only these four game packages in `<queries>`, checks installed application information on resume, labels each Installed/Not installed, and uses `ComponentName(package, package + ".GameActivity")`. Play is enabled only if the installed app is enabled and its explicit activity resolves. Launch failure refreshes the status. No QUERY_ALL_PACKAGES, storage or Internet permission is requested. Installed does not mean game files are ready or gameplay works. See [manifest](../frontend/AndroidManifest.xml) and [MainActivity](../frontend/src/org/emergencenative/frontend/MainActivity.java).

**PROPOSED next contract:** each game exposes a small read-only status provider at `content://<package>.status/v1/status`. Return only `schemaVersion`, `engineVersion`, `setupState` (missing/importing/preparing/ready/error), `running` and a coarse error code. Do not expose paths, saves, account IDs, raw crash logs, or arbitrary query/update operations. Because this metadata is nonsensitive, a narrow exported provider can support independently signed owner builds; protect any future write/control API with signature permission. Restrict to a single fixed URI, reject unsupported projection/selection parameters, and never attach files. The frontend checks package/version and treats provider failure as status unknown. The skeleton does not implement providers yet.

**PROPOSED launch lifecycle:** launch a selected app only through its explicit exported GameActivity; make internal services/activities non-exported. No generic arbitrary-component launch interface. Each game owns its runtime process and Android lifecycle. A later game-status handshake prevents the frontend from starting two games simultaneously; independent packages alone do not enforce that. Returning to the library should ask the game to exit safely, preserving completed checkpoint writes. Resume means normal game checkpoints initially, not snapshot save states.

## Per-game storage

**PROPOSED:** each game uses its own Android private directory: `files/game/` for validated owner imports, `files/updates/` for matching updates, `files/saves/` and `files/profile/` for persistent progress, `cache/shaders/<engine-driver-identity>/` for disposable caches, and `files/logs/` for bounded local diagnostics. Import through the Storage Access Framework into staging and atomically promote only validated complete imports. Keep enough temporary free space and never delete saves as part of cache cleanup. Private storage is isolated between packages; the frontend sees metadata, not game files. A user-approved SAF export/import is the save backup route. Uninstalling a game app normally removes its private files; warn and offer export before an intentional uninstall. Removing the frontend does not remove game packages.

**PROPOSED:** keep game-derived native output and original content local to the owner. No disc, XEX, title update, generated game code, fonts or artwork from a game is committed or supplied by this step. The native engines will ultimately contain the owner's translated game logic; this step has no such engine. A future distribution/signing design must distinguish public platform code from private generated output.

## Why separate packages

**DECISION:** each title installs, updates, rolls back and uninstalls independently, with separate storage and signing continuity. The frontend stays small and can launch any installed subset. This avoids same-package split version/signature coordination and permits different SDK/renderer revisions per game. Costs: duplicated common libraries, multiple Android app entries, per-app imports and a small status protocol. Share source/build fixes, not live C++ objects or an initial cross-game runtime ABI. No reason found to override the user's separate-package requirement.

## Source layout

- `platform/`: shared Android lifecycle/input/audio/driver/diagnostic interfaces; scope documented, no game runtime implemented yet.
- `sdk/upstream/`: clean pinned upstream rexglue submodule. `sdk/patches/`: versioned local adaptations, applied explicitly for builds.
- `renderer/`: selected built-in Xenos/Vulkan integration plan; no COGBox renderer port.
- `games/gow3/`, `gowj/`, `gow2/`, `gow1/`: separate package scaffolds, private generated output excluded.
- `frontend/`: Java Android library/launcher skeleton.
- `games/gow3/codegen/`: the Gears 3 TU6 manifest template, the reference hook list and the template decision (step 2).
- `tests/runtime/`: game-free ARM64 runtime tests (step 2).
- `tools/`: Windows-hosted reproducible builds, storage/cleanup tooling and owner-run device and codegen scripts.
- `docs/`: decisions, real logs, evidence and next steps.
- `build/`, `cache/`, `tmp/`, `scratch/`, `out/`, `private/`, `toolchain/`: ignored local areas, all inside the repository folder (the fast root). Large write-once files live in the bulk root on the external drive. See [STORAGE.md](STORAGE.md).

**VERIFIED delivery boundary:** frontend and probe are build-verified only. No game app is built. No device connection was attempted. Shared libraries and owner-generated modules must be qualified separately before any Gears performance claim.
