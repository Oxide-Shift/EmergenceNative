# Owner-run code generation: Gears of War 3, Title Update 6

**Status: run once on 2026-11-27, at the owner's request, and it worked.** The steps below are how to repeat it. Nothing here uploads, publishes or commits anything; inputs and outputs are ignored by git.

## Result of the first run

| Item | Result |
|---|---|
| Title update | Extracted from `TU_16L625B_000001C000000.00000000001GB` (STFS, 104 files); `default.xexp` is 1,908,736 bytes |
| Disc | Extracted from `<your disc image>` (GDFX, 2,592 files, 7.93 GB) in 276 s; `default.xex` is 21,938,176 bytes |
| Version check | The loader reported `XEX patch applied successfully, base version 0.0.0.11, new version 0.0.6.11`, title ID `4D5308AB`: exactly the version the manifest was written for |
| Code generation | `Codegen summary: 458 written, 0 unchanged, 0 deleted`, 51.9 s |
| Unresolved branches, warnings, errors in the log | **None** |
| Output | 227 `.cpp`, 228 `.h`, `sources.cmake`, stamps: **237 MB** in `private\work\gow3-tu6\generated\` |
| Known defect | After finishing, `rexglue.exe` crashed while exiting (`0xC0000374`). The summary and stamp were already written, so the output is complete. Windows left one crash dump, which was deleted. `owner_codegen.py` now recognises and reports this case. It is a defect of the MinGW-built tool and still needs a root-cause fix |

The generated code has since been compiled and linked for ARM64 with no errors (`tools\build_title.py`; see the build log). The result has not been run.

Code generation turns the game's PowerPC executable into C++ source. It does not produce a playable app yet: compiling that source for the Thor and writing the Android game host are later steps.

## What you need

| Item | Where it goes | Notes |
|---|---|---|
| Your Gears of War 3 disc image, extracted | `D:\Projects\Emergence Native\game-inputs\gow3\disc\` | Must contain `default.xex` at the top level. About 8 GB extracted |
| Title Update 6 (version 0.0.6.11), extracted | `D:\Projects\Emergence Native\game-inputs\gow3\tu6-package\` | Must contain `default.xexp` |
| The bulk drive plugged in | D: | The script stops with a clear message if it is not |
| The host generator | `build\sdk-host\out\win-amd64\rexglue.exe` | Already built. Rebuild with step 1 below if `build\` was cleaned |

The manifest's addresses are valid **only** for the disc executable with TU6 applied. A different region, disc revision or update version will not match.

Your disc image is `<your disc image>` (you removed the separate "Recomp" copy on 2026-11-27). The agent has only ever listed its name; it has not opened it.

## Steps

The commands use full paths, so they work from any folder in PowerShell.

**1. (Only if `build\` was cleaned) rebuild the generator.** About 1.5 minutes.

```powershell
C:\dev\EmergenceNative\tools\py.cmd C:\dev\EmergenceNative\tools\build_sdk.py configure --target host
```
```powershell
C:\dev\EmergenceNative\tools\py.cmd C:\dev\EmergenceNative\tools\build_sdk.py build --target host
```

**2. Extract the disc image to the bulk drive.** `vfs dump` reads disc images (GDFX) and STFS/SVOD packages. It prints the container type, file count and total size first.

```powershell
C:\dev\EmergenceNative\build\sdk-host\out\win-amd64\rexglue.exe vfs dump "<your disc image>" "D:\Projects\Emergence Native\game-inputs\gow3\disc"
```

**3. Extract the Title Update 6 package** the same way. Replace the first path with your TU6 file (an STFS package from your console's storage).

```powershell
C:\dev\EmergenceNative\build\sdk-host\out\win-amd64\rexglue.exe vfs dump "<your disc folder>\TU_16L625B_000001C000000.00000000001GB" "D:\Projects\Emergence Native\game-inputs\gow3\tu6-package"
```

If the update extracts into a subfolder, move `default.xexp` so it sits directly in `tu6-package\`.

**4. Check that everything is in place.** This changes nothing.

```powershell
C:\dev\EmergenceNative\tools\py.cmd C:\dev\EmergenceNative\tools\owner_codegen.py --check
```

**5. Generate.**

```powershell
C:\dev\EmergenceNative\tools\py.cmd C:\dev\EmergenceNative\tools\owner_codegen.py --owner-authorized-private-codegen
```

The script copies `default.xex` and `default.xexp` from D: into `private\work\gow3-tu6\input\` (verifying SHA-256), fills in the manifest template, and runs `rexglue codegen`. The staging copy exists because the generator's runtime treats the game folder as its user folder; this way it can never write into your inputs on D:. The loader applies `default.xexp` automatically because it sits next to `default.xex`.

## Where things end up

```
C:\dev\EmergenceNative\private\work\gow3-tu6\
  input\               staging copy of default.xex and default.xexp
  gow3_manifest.toml   the filled-in manifest (the generator writes its SDK version into it)
  generated\           the generated C++ (gow3_*.cpp, headers, sources.cmake, codegen.stamp)
  codegen.log          full generator log
  inputs.txt           sizes and SHA-256 of the inputs, and the exact command
```

Nothing is written to D: by this step.

## Expected time and disk use

The extraction and generation rows are **measured** (2026-11-27); the compile row is still an estimate.

| Step | Time | Disk |
|---|---|---|
| Extract disc image | 4.6 minutes (USB hard drive to itself) | 7.93 GB on D: |
| Extract TU6 | under a second | 3 MB on D: |
| Code generation | 52 seconds | staging copy 24 MB, generated C++ 237 MB on C: |
| Compiling it for ARM64 (`build_title.py`, measured) | 3.5 minutes | 0.6 GB build tree on C: |

All of it fits well inside the 80 GB fast-root budget. `owner_codegen.py` checks the budget before and after.

## How to read the result

- Exit code 0 and a line such as `Codegen summary: N written, 0 unchanged, 0 deleted` means success.
- Search `codegen.log` for `Unresolved` and for validation errors. The manifest's hints came from a TU6 image; unresolved branches usually mean the inputs are a different version. Stop and report them instead of forcing the run.
- `--force` (pass it to `owner_codegen.py`) makes the generator write output despite validation errors. Use it only to inspect what failed.
- Running step 5 again without changing the inputs does nothing: the generator skips unchanged work.

What to send back: the summary line, the exit code and any `Unresolved` or error lines. **Do not send game files or generated code.**

## Removing the output

```powershell
C:\dev\EmergenceNative\tools\py.cmd C:\dev\EmergenceNative\tools\clean.py --generated
```

This deletes everything under `private\work\` (staging copy, manifest, generated C++, log). It can be regenerated from D: at any time. The compiled objects and `libgow3.so` live in `build\gow3-android\` and are removed by `clean.py --build`. It does not touch `game-inputs\` on D:, the signing key or anything in git. Add `--dry-run` to preview. To keep a snapshot first, zip `private\work\gow3-tu6\generated` into `D:\Projects\Emergence Native\archive\generated\`.

## What the manifest contains

`games/gow3/codegen/gow3_tu6_manifest.toml.in` is adapted from COGBox's `Gears3-Native/gow3_manifest_tu6.toml` (MIT, Copyright (c) 2026 Shagg, commit `43b3a4bb`; licence in `LICENSES/COGBox-MIT.txt`): 178 function hints and one switch table that COGBox found in the TU6 image. Differences for this project:

- **No template overrides.** COGBox's two templates implement a Windows-only memory layout for its own patched runtime; this project uses the pinned SDK's built-in templates (`games/gow3/codegen/templates/README.md`).
- **No hooks.** COGBox's 24 mid-function hooks call host functions that do not exist here. They are kept for reference in `gow3_tu6_hooks_reference.toml` and will be adopted individually with the Android title host.
- **`cr_as_local = true`** is kept from COGBox. If generated code misbehaves later, set it to `false` in the template and regenerate.
- COGBox wrote its manifest for SDK 0.10.0 plus its own patches; the pinned SDK is 0.11.0. The manifest keys used are all documented for 0.11.0, and the first run with it produced no unresolved branches.

## The generator

`rexglue.exe` is built from the same pinned SDK commit (`ebac1cf`) and patch series as the Android runtime, as a Windows x64 program. This PC has no Visual Studio, so it is built with llvm-mingw (patch 0008) instead of upstream's usual MSVC-ABI clang. `rexglue --version` (reports `0.11.0.0-dev.unknown`: the shallow clone has no release tags) and `rexglue list shim` run correctly. Code generation works with this build, apart from the crash on exit described at the top (after the output is complete).
