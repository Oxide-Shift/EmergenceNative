# Code generation: Gears of War: Judgment

**Status (2026-11-29): the disc and Title Update 4 are extracted and identified, and code generation was run once against TU4 (version 0.0.4.3) at the owner's request. It completed with nothing reported. The generated code compiles and links for ARM64 with no errors or warnings (`tools\gowj_build_title.py`, 231 s, `build\gowj-android\libgowj.so`, 73,076,288 bytes, build tree 0.61 GB). It has not been run anywhere.** Every run needs the owner's go-ahead. Nothing here uploads, publishes or commits anything; inputs and outputs are ignored by git. The Gears 3 equivalent is `docs/OWNER_CODEGEN.md`.

## What was identified

| Item | Result |
|---|---|
| Disc | Extracted from `<your disc image>` (GDFX, 8,738,846,720 bytes) with `rexglue vfs dump` in 266 s, exit code 0. The tool reported 2,372 nodes and 7,620,275,195 bytes; on disk there are **2,365 files, 7,620,166,651 bytes** (7.10 GiB). The difference in bytes is not explained yet (the node count includes folders) |
| Executable | `default.xex`, 22,855,680 bytes, SHA-256 `34fa449611bb44445b50dc43c67396d2f0f78658a2cda4af658d1753d9561eeb`, original name `GearGame-Xbox360-Shipping.pe` |
| Title ID | `4D530A26` |
| Version | `0.0.0.3`, base version `0.0.0.3`, media ID `3528321A`, disc 1 of 1 (read from the XEX header with `tools\gowj_xex_info.py`) |
| Title update | **Title Update 4**, supplied by the owner as a zip holding six packages, one per media ID. The one for this disc's media ID `3528321A` is `TU_16L62H6_000000C000000.0000000000103` (STFS, 3,264,512 bytes, SHA-256 `fa0191df091d48d296f101f5245a1d71e3bbcf5ce1738e129d736da055e305c2`). Extracted: 106 files, 2,893,290 bytes. `default.xexp` is 1,888,256 bytes, SHA-256 `706d7dad9cafa096c4062d55df0e8d8bac6f66f310694d917222c1a39862112b`. The rest are `TU__*` text and settings files in 19 languages |
| Version with the update | The loader reported `XEX patch applied successfully, base version 0.0.0.3, new version 0.0.4.3`, title ID `4D530A26`, media ID `3528321A`, filetime 2013-06-03 08:56:23 UTC. Whether the game needs the update to run is not known; TU4 was the owner's choice |
| Key art | `nxeart` at the top level, 1,294,336 bytes, SHA-256 `68af4230d0b6b4edcd23bdde7c3d68cd2162cc421ff4f7f486390a1c4888ee1b` |
| Layout | Top level: `default.xex`, `nxeart`, `AvatarAssetPack`, `AvatarAwards`, `GearGame\`, `$SystemUpdate\`. Game data: `GearGame\CookedXbox360\` (with `ESM\` and `FRA\` subfolders) and `GearGame\Movies\` |
| Start-up packages | `Startup.xxx`, `GearStart.xxx` (24,018,944 bytes), `GearStartTransition.xxx`, `GearStart_Skelmeshes.xxx`, `GearStart_LOC_INT.xxx`, and `Startup_LOC_<LANG>.xxx` per language |
| Languages | `Coalesced_<LANG>.bin` for CHN, CZE, DAN, DUT, ESM, FIN, FRA, HUN, INT, KOR, NOR, POL (12). This disc has no DEU, ITA, ESN, JPN, PTB or RUS files |
| Not determined yet | Achievement count, DLC, whether `GearStart.xxx` holds the same emblem and backdrop textures as Gears 3's |

## Where the inputs are

```
D:\Projects\Emergence Native\game-inputs\gowj\
  disc\          the extracted disc; default.xex at the top level
  tu-package\    Title Update 4, extracted; default.xexp at the top level
```

## Differences from Gears 3

- **No borrowed analysis.** Gears 3 started from a manifest with 178 function hints and a switch table. `games/gowj/codegen/gowj_manifest.toml.in` starts with none, so the first run is expected to report unresolved calls. Each one is resolved by adding the target address under `[entrypoint.functions]` and running again. Each further run needs the owner's go-ahead.
- **`cr_as_local = false`** until a scan shows Judgment's code does not read the condition register directly.
- **Title update is optional in the script.** `tools\gowj_codegen.py` generates from the disc executable alone unless `tu-package\default.xexp` exists. Adding an update later changes every address: hints, hooks and generated code all have to be redone.

## Steps

**1. Extract the disc image** (done 2026-11-29; repeat only if `game-inputs\gowj\disc` is lost).

```powershell
C:\dev\EmergenceNative\build\sdk-host\out\win-amd64\rexglue.exe vfs dump "<your disc image>" "D:\Projects\Emergence Native\game-inputs\gowj\disc"
```

**2. Identify the executable.** Reads only.

```powershell
C:\dev\EmergenceNative\tools\py.cmd C:\dev\EmergenceNative\tools\gowj_xex_info.py "D:\Projects\Emergence Native\game-inputs\gowj\disc\default.xex"
```

**3. Check that everything is in place.** This changes nothing.

```powershell
C:\dev\EmergenceNative\tools\py.cmd C:\dev\EmergenceNative\tools\gowj_codegen.py --check
```

**4. Generate** (owner's go-ahead required).

```powershell
C:\dev\EmergenceNative\tools\py.cmd C:\dev\EmergenceNative\tools\gowj_codegen.py --owner-authorized-private-codegen
```

## Where things end up

```
C:\dev\EmergenceNative\private\work\gowj\
  input\               staging copy of default.xex (and default.xexp if there is one)
  gowj_manifest.toml   the filled-in manifest
  generated\           the generated C++
  codegen.log          the generator log of the latest run
  inputs.txt           sizes and SHA-256 of the inputs, and the exact command
```

Nothing is written to D: by code generation. To remove the output, delete `private\work\gowj`. (`clean.py --generated` deletes all of `private\work\`, including the Gears 3 folders; do not use it for Judgment alone.)

## Results of runs

Each run is recorded here with its summary line, exit code, and the count of unresolved, warning and error lines.

### Run 1, 2026-11-29, disc 0.0.0.3 with TU4 (0.0.4.3), manifest with no hints

| Item | Result |
|---|---|
| Summary | `Codegen summary: 488 written, 0 unchanged, 0 deleted, 0 module(s) up to date`, 58.6 s |
| Unresolved, warning, error lines in the log | **None.** The log has 11 lines, all at information level |
| Output | 242 `.cpp`, 243 `.h`, `sources.cmake`, stamps and two `.json` records: 491 files, 264,005,211 bytes (252 MB) in `private\work\gowj\generated\` |
| Exit code | `0xC0000374` after the summary and stamp were written: the known crash-on-exit of the MinGW-built generator (see `docs/OWNER_CODEGEN.md`). The output is complete. Windows left one crash dump, which was deleted |

**First run of this output (PC, Windows reference build, 2026-11-29): crashed 2.4 s after start.** `ILLEGAL_INSTRUCTION` on guest thread `BinkAsy2` in `sub_830B2628`: a jump table the generator detected only 4 of 11 cases for, the same video-decoder table Gears 3's manifest declares. A `[[entrypoint.switch_tables]]` entry for it (bctr at `0x830B2718`) has been added to the manifest template; it takes effect at the next run, which has not been made. Before the crash the runtime wrote the achievement catalogue: 60 achievements. The log also has 101 failed look-ups of `UPDATE:\TU__<name>_us`; not yet known whether that matters.

### Run 2, 2026-11-29, same inputs, manifest with the video-decoder jump table

| Item | Result |
|---|---|
| Summary | `Codegen summary: 1 written, 487 unchanged, 0 deleted, 0 module(s) up to date`, 58.3 s |
| Unresolved, warning, error lines in the log | None |
| Check | `sub_830B2628` now has 11 switch cases (4 before) |
| Build | Both targets rebuilt with no errors or warnings: `gowj.exe` 56 s, `libgowj.so` 208 s |

**Run of this output on the PC (Windows reference build, RTX 4070 Ti SUPER, 2026-11-29):** the intro plays through to the title screen, Press Start works, the main menu, Campaign, Judgment, New and the difficulty screen all draw correctly and take input, and the loading screen appears. The game then stopped with `Call to invalid or unregistered function at guest address 0x828A0808`: a function reached only through a pointer table. No frame rates were measured. Nothing has been run on Android.

**Pointer-table scan.** `tools\scan_pointer_tables.py` (new, game-neutral) reads a dump of the loaded image (the title host writes one when `EN_GOWJ_DUMP_IMAGE` names a file; it is game code and stays in `private\work\gowj\image.bin`) and the generated function list. On the TU4 image it finds exactly one such target, `0x828A0808`, the one the game stopped on. It leaves out 118 references that are exception scope records and 359 lone values that only look like code addresses. The entry has been added to the manifest template and takes effect at the next run, which has not been made.

### Run 3, 2026-11-29, same inputs, manifest with the pointer-table function 0x828A0808

| Item | Result |
|---|---|
| Summary | `Codegen summary: 7 written, 481 unchanged, 0 deleted, 0 module(s) up to date`, 58.8 s |
| Unresolved, warning, error lines in the log | None |
| Check | `0x828A0808` is in the function table; `scan_pointer_tables.py` now reports 0 targets |
| Build | Both targets rebuilt with no errors or warnings: `gowj.exe` 58 s, `libgowj.so` 214 s |

**Run of this output on the PC (2026-11-29, about four minutes, no crash, no error lines):** menus, New campaign on Normal, the loading screen, the opening cutscene of "The Museum of Military Glory: Old Town", then gameplay: the level is drawn, the player character walks forward on scripted input, subtitles show, and a checkpoint was written (`GearsCheckpoint0.sav`, 178,002 bytes, with its header) under `user\B13EBABEBABEBABE\4D530A26\`. The shader files `4D530A26.xsh` and `4D530A26.fbo.vk.xpso` were created. Not tested: combat, sound (the rig runs muted), any later chapter, Aftermath, Survival, Versus, saving and continuing, frame rate. Nothing has been run on Android.

From this run on, the owner has given a standing go-ahead (2026-11-29) for further regenerations that fix faults of this kind; each run is still recorded here.

What this does **not** show: a clean log means the generator found a target for every direct call. It says nothing about functions reached only through pointer tables at addresses inside other functions. Most of the 178 hints in Gears 3's manifest are of that kind, found by a separate table scan, and Judgment is the same engine generation, so the same gap is likely here and would show up as a fault when the game runs, not at generation or compile time. No such scan has been done for Judgment.
