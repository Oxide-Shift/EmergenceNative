# Code generation: Gears of War 2

**Status (2026-11-29): the disc (media ID `63AF211E`) and Title Update 6 are extracted and identified. Code generation against 0.0.0.5 + TU6 = 0.0.6.5 is clean as of run 4. The Windows reference build plays a new campaign to a checkpoint (`docs/GOW2_NOTES.md`). Nothing has run on Android.** Every run needs the owner's go-ahead. Nothing here uploads, publishes or commits anything; inputs and outputs are ignored by git. The Judgment equivalent is `docs/OWNER_CODEGEN_GOWJ.md`.

## What was identified

| Item | Result |
|---|---|
| Disc | Extracted from `<your disc image>` (GDFX, 7,835,492,352 bytes) with `rexglue vfs dump` in 393 s, exit code 0, at the owner's go-ahead. The tool reported 1,816 nodes and 6,717,774,759 bytes; on disk there are **1,811 files, 6,717,692,839 bytes** (6.26 GiB) |
| Executable | `default.xex`, 18,595,840 bytes, SHA-256 `e98c25b4b9d173ac7ff69c84e7f1b4240c6be77c5fd7f672041a95221f68247c`, original name `GearGame-XeReleaseLTCG.exe` |
| Title ID | `4D53082D` |
| Version | `0.0.0.5`, base version `0.0.0.5`, media ID **`63AF211E`**, **disc 1 of 1** (read from the XEX header with `tools\gowj_xex_info.py`) |
| Bonus disc | The executable declares disc 1 of 1, so the game needs only this disc; the launcher's Set up takes one folder. The bonus disc (videos) was not looked at |
| Layout | Top level: `default.xex`, `$SystemUpdate\`, `GearGame\` and nine `.pad` filler files. Game data: `GearGame\CookedXenon\` (not `CookedXbox360` as in Gears 3 and Judgment) and `GearGame\Movies\`, with `Xbox360TOC*.txt` tables of contents |
| Start-up packages | `GearStart.xxx` (16,056,320 bytes) among others; not yet checked for the emblem and backdrop textures |
| Key art | **No `nxeart` at the top level**, unlike Gears 3 and Judgment. Where the launcher gets Gears 2's key art is open |
| Languages | `Coalesced_<lang>.bin` for CHT, CZE, DEU, ESM, ESN, FRA, HUN, INT, ITA, KOR, POL, RUS (12; lower-case names on this disc) |
| Not determined yet | Achievement count, version with the update applied (expected 0.0.6.5; shows when the loader applies it) |
| Title update | **Title Update 6**, supplied by the owner as `GearsofWar24D53082D_TU6.zip` (8,540,908 bytes, SHA-256 `5580502fdef45247b95889946dc7df9d05250941a998c5dde74e70afb9a6749f`), holding three STFS packages, one per media ID (table below) |
| Version with the update | Not checked yet (expected 0.0.6.5; read from the loader once the disc is in place) |

### Title Update 6 packages

Each package is 2,846,720 bytes and extracts with `rexglue vfs dump` to 66 files (69 nodes, 2,610,399 bytes). `default.xexp` is 2,074,624 bytes in all three, with different contents.

| Media ID | Package | Package SHA-256 | `default.xexp` SHA-256 |
|---|---|---|---|
| `33FCE762` | `TU_16L621D_000000O000000.00000000001G6` | `f893633f3e1beb9dbdb16790da99ae31e487040998b3d3deb5c6f96d7d71fa1b` | `83061c54922df83cc95684a7bd6fcea3192fe75fde17a066c5419b76bb78654d` |
| `51D281BE` | `TU_16L621D_000000S000000.00000000001G7` | `6df5cf08af5620ab3cf3462f2e9c4ebbe74a78150cdfa3d8b6e9f7233b1e57c4` | `1bff3aa272dda26736dd05eda8fb8bff58fd211cbaa10e8369d91809dad2899f` |
| `63AF211E` | `TU_16L621D_000000K000000.00000000001G5` | `167895b1778b24a2d3824feb260e338492e1a6c366d4644d15c74d24b82efba0` | `f219c7dc96a4f06b4fcb75441fa554e177a95c05a3196042c03b9da01583337a` |

## Where the inputs are

```
D:\Projects\Emergence Native\game-inputs\gow2\
  tu-zip\          the owner's TU6 zip, copied unchanged
  tu-packages\     the three STFS packages from the zip
  tu-package\      the 63AF211E package (TU_16L621D_000000K000000.00000000001G5) extracted; default.xexp at the top level
  disc\            the extracted game disc; default.xex at the top level
```

The other two pressings' packages stay in `tu-packages\` for testing the install worker's `tu_other_pressing` refusal; their extracts were removed.

## Title update choice

The owner chose **Title Update 6** on 2026-11-29, knowing that the Gears 2 PC port's addresses (base disc, no update) then do not carry over. `tools\gow2_codegen.py` therefore **requires** `tu-package\default.xexp` (Judgment's script treats it as optional).

## Tools

Copies of Judgment's, not edits: `tools\gow2_codegen.py`, `tools\gow2_build_title.py`, `tools\gow2_xex_info.py`. Manifest template: `games/gow2/codegen/gow2_manifest.toml.in`, with no hints yet. `gow2_build_title.py` expects a `games/gow2/engine` tree that does not exist yet; it will be copied from Judgment's after the first run.

`gow2_codegen.py --check` (2026-11-29): both inputs found, generator present, ready.

## Steps

**Check** (changes nothing):

```powershell
C:\dev\EmergenceNative\tools\py.cmd C:\dev\EmergenceNative\tools\gow2_codegen.py --check
```

**Generate** (owner's go-ahead required):

```powershell
C:\dev\EmergenceNative\tools\py.cmd C:\dev\EmergenceNative\tools\gow2_codegen.py --owner-authorized-private-codegen
```

Output goes to `private\work\gow2\` (input staging copy, filled manifest, `generated\`, `codegen.log`, `inputs.txt`). Nothing is written to D:.

## Results of runs

### Run 1, 2026-11-29, disc 0.0.0.5 with TU6, manifest with no hints

| Item | Result |
|---|---|
| Version with the update | The loader reported `XEX patch applied successfully, base version 0.0.0.5, new version 0.0.6.5`, title ID `4D53082D`, media ID `63AF211E`, filetime 2010-04-30 00:01:19 UTC. **TU6 = 0.0.6.5 confirmed** |
| Result | **Analysis failed, nothing generated** (44.8 s): `Validation failed: 2 unresolved calls`. Two tail branches (`b`) target addresses the generator placed in no function: `0x82979658` (from `0x829765AC`) and `0x829796B8` (from `0x8297C854`) |
| Exit code | `0xC0000374` (the known crash on exit); one crash dump, deleted |
| Fix | Both targets added under `[entrypoint.functions]` in the template; takes effect at run 2, which has not been made |

From here on the owner has given a standing go-ahead (2026-11-29) for regenerations that fix faults of this kind, as for Judgment; each run is still recorded here.

### Run 2, 2026-11-29, manifest with the two run-1 targets

| Item | Result |
|---|---|
| Summary | `Codegen summary: 450 written, 0 unchanged, 0 deleted`, 43.4 s; 453 files, 231 MB in `private\work\gow2\generated\` |
| Unresolved | Three `Unresolved b target` lines, each emitted as a `REXCPU_FATAL` in the code: `0x82B7CCB4` from `0x82B7CBEC`, `0x82B9AC20` from `0x82B9AB58`, `0x82BA6B4C` from `0x82BA6A84` |
| Cause | All three have the shape the Gears 2 PC port describes for the base disc. A function's tail sits after its two catch funclets, and the second funclet ends in a rethrow, so analysis runs that funclet on over the tail. Parents `sub_82B7C858`, `sub_82B9A7C0`, `sub_82BA66F0`; second funclets `0x82B7CC54`, `0x82B9ABC0`, `0x82BA6AEC`, each 0x60 bytes once ended at the tail |
| Fix | Each funclet gets `end = <tail>`, each tail `parent = <function>, end = <next function>` |
| Exit code | `0xC0000374` crash on exit; dump deleted |

### Run 3, 2026-11-29, manifest with the funclet ends and tail chunks

| Item | Result |
|---|---|
| Summary | `Codegen summary: 12 written, 438 unchanged, 0 deleted`, 47 s |
| Unresolved, warning, error lines | **None** |
| Exit code | `0xC0000374` crash on exit; only this run's dump deleted |

**Bink jump table: not found in the generated code.** Gears 3's decoder function (`sub_82FF0828`, 1,099 instructions) has no counterpart in Gears 2 by opcode sequence: best ratio 0.11. Gears 2 has only three switches on r7 (5, 14 and 4 cases), and none has the decoder's signature: an index computed as `addi r7,r7,7` with no bounds check before the table load. A scan of every switch against the bound its own code checks (`cmplwi`) finds no switch cut short, in Gears 2 or in Gears 3. Gears 2 probably carries an older Bink build. Whether the intro videos play is to be seen on the first PC start. If it stops on `BinkAsy*` with "Switch case out of range", the fault names the function.

### Run 4, 2026-11-29, manifest with five vtable functions

`tools\scan_pointer_tables.py` on the image the first PC start dumped (`private\work\gow2\image.bin`, 47,710,208 bytes, 0x82000000..0x832C0000, 49,466 generated functions) listed 35 targets. Only 5 are functions: entries in virtual tables at 0x821D1C..0x821D21 that begin like adjustor thunks (`addi r3,r3,-N`, `lwz r11,12(r3)`). The other 30 have their single reference in tables of (address, state) pairs at 0x8203xxxx (states -1, 0, 1, 3, the exception-handling state maps) and point at a `bl` or `bctrl` in the middle of a function; adding them would split real functions. The scanner's scope-record filter does not catch this layout.

| Item | Result |
|---|---|
| Summary | `Codegen summary: 29 written, 421 unchanged, 0 deleted`, 41 s |
| Unresolved, warning, error lines | None |
| Build | `gow2.exe` rebuilt with no errors |

`gow2_codegen.py` now also checks both inputs' SHA-256 against the values above before running (the Gears 1 session does the same), so the manifest's addresses cannot be applied to another executable.

## Plan for the first runs

1. Run 1 with the empty manifest. Read the loader's `XEX patch applied` line for the version (expected 0.0.6.5).
2. In the generated code, find the Bink function matching Gears 3's `sub_82FF0828` and add its 11-case jump table. Run 2.
3. Copy Judgment's engine tree as `games/gow2/engine`, with the image dump, and build the Windows reference exe (PC rig slot from the Gears 3 session). Start once, run `tools\scan_pointer_tables.py`, add the targets, regenerate.
4. Then port `perf_hooks.cpp` and `game_fixes.cpp` by opcode match.

## Reference: the Gears 2 PC port

`santiquiroz/gears-of-war-2-pc-port` (BSD 3-Clause; read for approach only, nothing copied). It is built with ReXGlue 0.10, against the same disc (media ID `63AF211E`, version 0.0.0.5) **with no title update**; its build notes say title-update builds have different addresses and are not supported. Its manifest holds a handful of function-boundary hints (catch funclets that end in a rethrow, parent chunks placed after their funclets, one vtable adjustor thunk found at runtime) plus hints harvested from a Ghidra export. Its register-as-local options are all on. What it reports as still broken: only Act 1 played through, a GPU timeout once in chapter 23, Android not finished. Its addresses are only usable if we also build on the base disc.

## Artwork sources

- No `nxeart` anywhere on the disc.
- `GearGame\CookedXenon\GearStart.xxx` is a compressed UE3 package, version `0x23F`. Its textures are in the shared `Textures.tfc` (1,014,070,272 bytes) next to it. `tools\gow3-art\textures.py` does not read its header; an adapted copy is needed.

## Lessons from Judgment to apply (from the Gears J session, 2026-11-29)

- **Pick the title update before the first run.** Every hint, hook and fix address is only valid for one patched image. The plan is TU6 for whichever pressing the disc turns out to be.
- **Bink jump table up front.** The generator finds 4 of the video decoder's 11 cases, and the game stops about 2 s after start (`ILLEGAL_INSTRUCTION` on thread `BinkAsy2`). Judgment: `sub_830B2628`, bctr at `0x830B2718`. Gears 3 TU6: `sub_82FF0828`, bctr at `0x82FF0918`. Register r7, bctr 0xF0 into the function, table right after it. Find Gears 2's by matching the opcode sequence and add it to the first manifest.
- **Pointer-table scan before real play.** Add the image dump to the title host (Judgment's `EN_GOWJ_DUMP_IMAGE`), start once on the PC, run `tools\scan_pointer_tables.py`. Gears 2 is an older engine build, so expect more than one target.
- **`cr_as_local = false`** to start.
- **Engine fixes to port by opcode match:** `games\gowj\engine\src\perf_hooks.cpp` (the GPU wait loops: 61, 54 with 8 `db16cyc`, 216 and 36 instructions) and `game_fixes.cpp` (the listen-socket LoadMap fix; without it a new campaign on Android is a black world). If the older D3D library doesn't match, look for the `db16cyc` run.
- **Install worker:** copy `GowjInstall`/`GowjInstallCore`; change the constants, the `TU_OTHER` table (two other pressings here), the `isUpdateName` prefix (`TU_16L621D`), and the message texts. All three Gears 2 packages are the same size (2,846,720 bytes), so SHA-256 tells them apart.
