# Code generation: Gears of War (2006)

**Status (2026-11-29): the disc and Title Update 5 are extracted and identified. Code generation has run three times (owner's go-ahead, then his standing go-ahead for fix reruns); run 3 is clean: 452 files, no unresolved, warning or error lines. Not compiled or run yet.** Every run needs the owner's go-ahead. Nothing here uploads, publishes or commits anything; inputs and outputs are ignored by git. This follows the Judgment record, `docs/OWNER_CODEGEN_GOWJ.md`.

## What was identified

| Item | Result |
|---|---|
| Disc | Extracted from `<your disc image>` (GDFX, 7,834,892,288 bytes) with `rexglue vfs dump`, at the owner's go-ahead (2026-11-29). 394 s, exit code 0. The tool reported 1,822 nodes and 6,694,443,324 bytes; on disk there are **1,810 files in 12 folders, 6,694,349,116 bytes** (6.23 GiB). 94,208 bytes fewer than reported, the same kind of small gap Judgment's extraction had; not explained |
| Layout | Top level: `default.xex`, `WarGame\`, `$SystemUpdate\` (one system update file). **No `nxeart`** at the top level, unlike Gears 3 and Judgment. Game data: `WarGame\CookedXenon\` (1,745 `.xxx` packages, flat), `WarGame\Movies\` (19), `WarGame\Checkpoints\` (33), `WarGame\Localization\`, `WarGame\Config\Xenon\Cooked\Coalesced.ini` (474,110 bytes), `WarGame\Xbox360TOC.txt`. Note the folder is `CookedXenon`, not `CookedXbox360` as in the later games |
| Start-up packages | `Entry.xxx`, `WarStart.xxx` (15,106,048 bytes), front end in `GOWMenus_FrontEnd.xxx` (6,782,976 bytes) |
| Languages | `WarGame\Localization\Coalesced.<lang>` for CHI, DEU, ESM, ESN, FRA, INT, ITA, KOR (8). The update adds JPN text files; no Japanese `Coalesced` on the disc |
| Not determined yet | Achievement count, where the key art and emblem come from (no `nxeart`), whether the game needs the update to run |
| Executable | `default.xex`, 4,767,744 bytes, SHA-256 `df1041da72d2b947e3bb2f701a19fde9e84488dc848fea2decd6d43434efe2d1`, original name `default.pe` |
| Title ID | `4D5307D5` |
| Version | `0.0.0.1`, base version `0.0.0.1`, **media ID `76E9DF5B`**, disc 1 of 1, savegame ID `00000000` (read from the XEX header with `tools\gow1_xex_info.py`) |
| Title update | **Title Update 5**, supplied by the owner as a zip (3,413,238 bytes, SHA-256 `0230cf85914e5332ed9039638bc5c4302a6208cce4ce55b56b5956d6706ee7fd`) holding **one** package: `TU_16L61UL_0000004000000.0000000000181` (STFS `LIVE`, content type `000B0000` title update, 3,723,264 bytes, SHA-256 `f1ab23ec7044607fcbdad95ff75bd9cd610a55b1865e68e638390cd2d18c57fe`). Its header names title `4D5307D5` and media ID `76E9DF5B`, the same as this disc |
| Update contents | 36 files, 3,548,442 bytes, flat (no subfolders). `default.xexp` is 2,295,808 bytes, SHA-256 `61ae4a1a9d81cce0a2a41589a5fc540a85e9bf6ef7b72542988923c1bd123490`. Also `DLC_Annex.xxx`, `DLC_AnnexAudio.xxx`, `WarAnnexMenus.xxx`, `WarfareGameAnnex.xxx` (the Annex versus mode the update added), `Subtitles.<lang>` and `WarfareGame.<lang>` for CHI, DEU, ESM, ESN, FRA, INT, ITA, JPN, KOR, and `.ini` settings files |
| Version with the update | **0.0.5.1**, confirmed by the loader at run 1 (below). The package's own header carries version 1 / base 1 |

## Where the inputs are

```
D:\Projects\Emergence Native\game-inputs\gow1\
  disc\          the extracted disc; default.xex at the top level
  tu-zip\        the TU5 package as it came out of the owner's zip
  tu-package\    Title Update 5, extracted; default.xexp at the top level
```

## Differences from Judgment

- **Older engine.** Gears of War is an earlier Unreal Engine 3 build than Gears 3 and Judgment, and its executable is a fifth of the size (4.8 MB against 22.9 MB for Judgment, before decompression). Function addresses and opcode matches from the other two games are leads only.
- **Manifest starts empty.** `games/gow1/codegen/gow1_manifest.toml.in` has no hints, switch tables or hooks. Unresolved calls, short jump tables (the Bink video decoder was one in both other games) and functions reached only through pointer tables (`tools\scan_pointer_tables.py`) are expected to show up at generation or the first runs. Gears 2's first run (TU6, 2026-11-29) failed validation with no output because of 2 tail branches (`b`) to targets inside no function; each was fixed with a `0x... = {}` entry under `[entrypoint.functions]`. Expect the same kind of failure here.
- **Title update required.** Unlike `gowj_codegen.py`, `tools\gow1_codegen.py` refuses to run without `tu-package\default.xexp`, and checks both inputs against the SHA-256 recorded above, because every manifest address is valid only for this disc with TU5.
- **One update package.** Gears 3 and Judgment updates came as one package per pressing; this one has a single package, for media ID `76E9DF5B`. Other pressings of Gears of War, if any exist, are not covered.

## Steps

**1. Identify the executable.** Reads only.

```powershell
C:\dev\EmergenceNative\tools\py.cmd C:\dev\EmergenceNative\tools\gow1_xex_info.py "D:\Projects\Emergence Native\game-inputs\gow1\disc\default.xex"
```

**2. Check that everything is in place.** This changes nothing.

```powershell
C:\dev\EmergenceNative\tools\py.cmd C:\dev\EmergenceNative\tools\gow1_codegen.py --check
```

**3. Generate** (owner's go-ahead required).

```powershell
C:\dev\EmergenceNative\tools\py.cmd C:\dev\EmergenceNative\tools\gow1_codegen.py --owner-authorized-private-codegen
```

## Where things end up

```
C:\dev\EmergenceNative\private\work\gow1\
  input\               staging copy of default.xex and default.xexp
  gow1_manifest.toml   the filled-in manifest
  generated\           the generated C++
  codegen.log          the generator log of the latest run
  inputs.txt           sizes and SHA-256 of the inputs, and the exact command
```

Nothing is written to D: by code generation. To remove the output, delete `private\work\gow1` (not `clean.py --generated`, which deletes every game's work folder).

## Results of runs

Each run is recorded here with its summary line, exit code, and the count of unresolved, warning and error lines.

### Run 1, 2026-11-29, disc 0.0.0.1 with TU5, manifest with no hints

Run at the owner's go-ahead. The Gears 3 session confirmed that it conflicts with nothing of theirs (only the host generator, read-only).

| Item | Result |
|---|---|
| Version with the update | **Confirmed: `XEX patch applied successfully, base version 0.0.0.1, new version 0.0.5.1`**, title ID `4D5307D5`, media ID `76E9DF5B`, filetime 2007-05-25 01:25:45 UTC |
| Result | `Validation failed: 3 unresolved calls, 0 millicode errors (after 12.9s)`. **No output written** |
| Unresolved | Three plain branches to targets in no function: `0x829D83B0` from `0x829D9504`, `0x829D83C0` from `0x829D951C`, `0x829D83B8` from `0x829D9554`. No warning lines |
| Exit code | `0xC0000374` (the generator's known crash on exit, here after a failed validation) |
| Fix | The three targets added under `[entrypoint.functions]` in the manifest template |

From here on the owner has given a standing go-ahead (2026-11-29) for regenerations that fix faults of this kind; each run is still recorded here.

### Run 2, 2026-11-29, same inputs, manifest with the three tail-branch targets

| Item | Result |
|---|---|
| Summary | `Codegen summary: 452 written, 0 unchanged, 0 deleted, 0 module(s) up to date`, 30.2 s |
| Unresolved | Three conditional branches inside `sub_823B54B0` (`0x823B5544 -> 0x823B5554`, `0x823B5564 -> 0x823B5578`, `0x823B5570 -> 0x823B555C`), generated as `REXCPU_FATAL` stubs. No warning or error lines |
| Size note | `Function 0x825EDB10 is 5502461 bytes, exceeds max_file_size_bytes (1048576)`: that is the generated C++, not machine code. `sub_825EDB10` is one very large function (about 176,000 lines of output, a 50 KB stack frame; it looks like a big table initialiser). The generator writes it alone into `gow1_recomp.30.cpp` (5.8 MB). Not a fault; it may make that file slow to compile |
| Exit code | `0xC0000374` after the summary and stamp (the known crash on exit); output complete |
| Fix | `sub_823B54B0` is four instructions ending in `b 0x823B5528`; `sub_823B54C0` sits between, and `0x823B5528..0x823B5588` is the first function's tail. Declared `0x823B5528 = { parent = 0x823B54B0, end = 0x823B5588 }`, the form Gears 2 used for its tails |

### Run 3, 2026-11-29, same inputs, manifest with the tail of sub_823B54B0

| Item | Result |
|---|---|
| Summary | `Codegen summary: 7 written, 445 unchanged, 0 deleted, 0 module(s) up to date`, 27 s |
| Unresolved, warning, error lines in the log | **None** (the size note for `sub_825EDB10` remains) |
| Check | No `Unresolved branch` stubs in the generated code; 34,445 functions in the function table |
| Output | 224 `.cpp`, 225 `.h`, plus `sources.cmake`, stamps and records: 455 files, 229 MB in `private\work\gow1\generated\` |
| Exit code | `0xC0000374` after the summary and stamp; output complete. The one dump this run left was deleted (only dumps that appeared during the run are touched) |

**Windows reference build of this output (2026-11-29):** `tools\gow1_build_title.py configure/build --target host` on the shared SDK tree (35 patches, prepared and restored by this session, slot from the Gears 3 session): 64 s, 0 compiler and 0 linker errors, `gow1.exe` 53,258,752 bytes. **First PC boot:** the title starts, the loader applies TU5, the game's start-up code runs and opens its files, then it stops 1.5 s in with `Call to invalid or unregistered function at guest address 0x829D83C8` on guest thread `XThreadA29C`. Nothing drawn yet.

**Pointer-table scan.** `tools\scan_pointer_tables.py` on the loaded TU5 image (dumped with `EN_GOW1_DUMP_IMAGE`, kept at `private\work\gow1\image.bin`) found 13 targets. Six start with code and sit in the vtable area at `0x8213D8xx..0x8213DDxx`: three adjustor thunks (`addi r3,r3,-N`) and three accessors, one of them the crash address. The other seven point at a `bl` or `bctrl` inside a function (exception state-map entries, the shape the Gears 2 session found) and are left out; they are listed in the manifest template.

### Run 4, 2026-11-29, same inputs, manifest with the six vtable-only functions

| Item | Result |
|---|---|
| Summary | `Codegen summary: 23 written, 429 unchanged, 0 deleted, 0 module(s) up to date`, 27 s |
| Unresolved, warning, error lines in the log | None |
| Check | The rescan reports only the seven left-out state-map entries |
| Exit code | `0xC0000374` after the summary and stamp; output complete; this run's dump deleted |

Not rebuilt or rerun yet: the rebuild waits for the shared SDK tree. A clean log says nothing about functions reached only through pointer tables or jump tables the generator cuts short (the Bink video decoder table in Gears 3 and Judgment); those show up when the game runs. Next: copy `tools\gowj_build_title.py` as `tools\gow1_build_title.py` and a title host under `games\gow1\`, then ask the Gears 3 session for the shared SDK and the PC rig.
