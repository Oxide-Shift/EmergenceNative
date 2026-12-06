# Next steps: Gears 3 menu on the Thor

Updated 2026-11-27 after Step 2 and the first Thor runs. Effort ranges are **inferred** for an experienced engineer and are not calendar commitments. Gears 3 now boots to its title screen on the Thor. Nothing beyond that screen has been tested.

## State on 2026-11-29 (newest first; the sections below are older)

- **Performance on the Thor:** all 31 chapter openings run at 28.7 to 30.0 fps with 0 to 4 frames over 100 ms in 150 s (table in the build log, "Night of 2026-11-29"). Real occlusion queries are on (patches 0029 to 0032); memory export readback is off (0028).
- **Next for performance:** (1) later parts of chapters, which no run has visited: needs working cheat commands, a library of checkpoints, or the owner playing with the hitch log on; (2) the GPU-bound chapters 24, 29, 30, 10, 20; (3) first-time shader combinations, worst in chapter 16: ship a complete list; (4) a long session for heat; (5) the 1 s frame where a cutscene hands over to play.
- **Owner reports still open:** solid blue Longshot scope in Act III chapter 1 on the Thor; shadows in that chapter's opening cutscene.
- **One app:** packs, signing and the game-neutral host activity are built (`tools/build_pack.py`, `host/android`); the game runs inside the Emergence Native app from installed packs on the Thor at the same frame rate as the development app (build log, "Morning of 2026-11-29"). The install worker (`Gow3Install`, with the performance settings) is written and checked on the PC; next is its first run on the device from the launcher's install screen, then disc images as a source, and shipping the shader list with a pack. On the Thor the game data exists twice for now (development app and the app's `gow3` folder, 7.3 GB each). Nothing is uploaded anywhere without the owner's word.
- **Known defects:** an unreadable shader cache folder ends the engine at start-up (uncaught `filesystem_error`); the engine crashes when the surface is recreated during the start-up shader compile; the stock driver exits at start-up (Turnip is used).

## What the owner can do now

**Gears of War 3 boots to its title screen on the Thor** (2026-11-27). The app is installed as "Gears of War 3 (EN bring-up)" and can be started from the Thor's app list. Try pressing Start and say what happens: nothing past the title screen has been tested, so crashes, missing graphics or silence are all expected and useful to know about.

**Owner report, 2026-11-27:** pressing Start works. Controller input reaches the game and the first-run video settings screen renders correctly, text included.

**Fixed later on 2026-11-27: the campaign's 3D world now renders on the Thor** (stock driver, full screen). The black world came from a truncated checkpoint save on the Thor, not from the renderer; the reference build's red picture was a wrong SDK default (patch 0017); the black band on top was the app's window layout. See "The black 3D world on the Thor" in the build log. The Thor now has the checkpoint made by the Windows reference build (start of the campaign, the cutscene with Anya); the old 872-byte one is in `private/work/gow3-thor-save-backup/`. **What is open now is performance**, which has not been measured, and why the Thor wrote a truncated checkpoint. The paragraphs below this one describe the state before the fix and are kept for the record.

**Performance, measured 2026-11-27 evening: about 14-17 fps in the opening cutscene, and the GPU is the limit.** Two CPU spin loops were fixed (patch 0018 and `perf_hooks.cpp`): the process now uses 58% less CPU, which helps heat and battery, but the frame rate did not move. About 96 full-surface buffer conversions per frame cost roughly 25 ms of each frame, and the GPU is still saturated near 24 fps without them. Next candidates, in the order I would try them: (1) a repeatable benchmark spot in gameplay, (2) cut needless conversions in the SDK's render path, (3) the game's own shadow options from COGBox's hook list, (4) a Turnip build with system-memory rendering. Details in the build log, "Performance on the Thor".

**Earlier the same day (superseded): the campaign's 3D world renders black on the Thor, and performance is very poor.** Menus, HUD and the pause menu are fine, and the game itself runs (enemies kill the idle player). Fifteen renderer settings were tried without effect.

Cause, as far as it is known: the Thor's stock driver lacks fragment shader interlock, so the SDK must use its host-render-target (`fbo`) Vulkan path, and that path is wrong for Gears 3. On this PC the same engine build is correct with the interlock path and visibly wrong (red cast, noise) with `fbo`; on the Adreno `fbo` produces nothing at all. Details and screenshots are in the build log.

What this means: **the game is not playable on the Thor until the SDK's `fbo` path is fixed for this title** (or the Thor gets a driver with fragment shader interlock, which is not expected). That is real renderer work of unknown size. It can be developed on the PC first, using the Windows reference build (`build_title.py --target host`, `tools/gow3-diag/pc.py`), where the fault shows within a minute.

**Owner idea, 2026-11-27: ship with the best available GPU driver (for example Turnip) instead of relying on the stock one.** Checked the same day against Mesa's own source (release 26.3.1, `docs/features.txt` and `src/freedreno/vulkan/tu_device.cc`):

- **Turnip does not implement `VK_EXT_fragment_shader_interlock`.** Mesa lists it for anv, lvp, radv and vn only. So no Turnip build can enable the SDK's accurate render path on the Thor. No driver was built or installed to learn this.
- Turnip does provide `VK_EXT_non_seamless_cube_map` and `VK_EXT_memory_budget`, both absent from the stock driver, and it is a different implementation, so it may still behave better than the stock driver on the `fbo` path. That is only worth testing after `fbo` is correct on a desktop GPU, because `fbo` is wrong for this game even on NVIDIA.

The idea therefore stays on the list as a possible later improvement, not as the fix for the black world. If it is tried: the owner chose building from source over community binaries. The `libadrenotools` loader source (BSD-2-Clause, commit `8fae8ce`) is already in `toolchain/deps/libadrenotools`; Mesa's source (522 MB) was fetched to read and then removed, and would be cloned again from `gitlab.freedesktop.org/mesa/mesa` at a release tag. Cross-building Mesa from Windows also needs meson, mako and flex/bison, none of which are set up. Patch 0003 has the loader hook; the app would need a fallback to the stock driver.
Separate performance defects already seen on the Thor, to fix once the picture is right: the app's UI loop (`SDLThread`) spins at 100% of a core, and the game's render thread sits at 100% (COGBox needed two hooks for the title's GPU wait loops). No frame rate has been measured, so the 30 FPS goal is untested.

**Save drives: fixed (patch 0015) and confirmed by the owner on 2026-11-27: a campaign checkpoint survives quitting the app and using Continue.** So the campaign starts, gameplay reaches at least one checkpoint, and saving and loading work. Earlier detail: The game's save packages were being mounted under a garbage name, so it could not open its own save drive. Now `savedrive0:` (player storage) and `SG1_0:` (checkpoints) mount, open and close cleanly, and the package folders appear under the app's `user` folder. What only you can check: start a campaign, pass a checkpoint, quit, start the app again and use Continue. One message remains in the log, `no mount covers 'SG0_0:\PlayerStorage.dat'`: the game probes a second drive name it never created; it looks like a fallback that is meant to fail, but it has not been confirmed harmless.

After a crash or anything odd, with the Thor connected:

```powershell
C:\dev\EmergenceNative\tools\py.cmd C:\dev\EmergenceNative\tools\owner_gow3.py logs
```

That saves the app's log, the crash trace and device state under `D:\Projects\Emergence Native\captures\`. Other actions: `run` (restart and capture), `stop`, `install`, `push-data`, `remove-data` (frees the 7.4 GB of game files on the Thor).

## Done

| Was item | Outcome |
|---|---|
| 1. Finish the Android base adapter | **Done.** Explicit init interface, Bionic unwinder backtrace, honest parameter handling, plus the follow-on errors. The ARM64 runtime and all selected providers link with no diagnostics. |
| 2. Game-free runtime tests | **Done: all 6 groups pass on the Thor.** The first run found two real defects (unwinding off the end of a fiber stack; `new`/`delete` crossing between two allocators), fixed in patches 0009-0011. The Thor uses 4 KiB pages, so guest page protection is exact. |
| 3. Matched host generator, manifest and templates | **Done and exercised.** `rexglue.exe` builds from the same pin and patch series; the COGBox-derived TU6 manifest produced a clean run on the owner's files. |
| Capability probe | **Done.** Adreno 740, Vulkan 1.3.128, BC/ASTC/ETC2 all supported. `VK_EXT_fragment_shader_interlock` is absent, so the renderer must use its render-target EDRAM path. |

## Ordered engineering work

4. **Code generation for Gears 3 TU6: done.** TU6 applied (0.0.6.11), 458 files, 237 MB of C++, no unresolved branches. Open point: `rexglue.exe` (MinGW build) crashes while exiting after a complete run; find the cause (likely teardown order of the DLLs and the allocator) or build the tool with the MSVC-ABI toolchain (0.5-2 days).
5. **Remaining runtime semantics (1-3 days, when the title host exists).** `Thread::Redirect` / `SuspendIf` need recompiled-code filters and are untested. Android has no robust mutexes, so a thread that dies holding a wait-object mutex is not recovered from; decide whether that needs handling once real guest threads run.
6. **Gears 3 Android host: first version done, boots to the title screen.** Still to do in the host: surface loss on pause/resume, orderly shutdown and back-button handling, input mapping check, audio check, a proper import flow in place of copying files with adb, the status provider for the frontend.
7. **Compile the generated code for ARM64 and link it with the runtime: done.** 0 compiler errors, 0 linker errors, `libgow3.so` 62 MB, all symbols resolved ([BUILD_LOG_ANDROID.md](BUILD_LOG_ANDROID.md)). It also loads on the Thor (`dlopen` in 46 ms, all symbols resolved, static initializers ran); no code in it has run.
8. **Validate built-in Vulkan on the Thor with synthetic draw/resolve/texture cases (2–5 days).** Use the probe report to choose formats and the EDRAM mode. Stock driver first; optional AdrenoTools later, with a recovery path.
9. **Integrate the minimal Gears 3 TU6 hooks and kernel behaviours (5–15 days, low confidence).** Start from `games/gow3/codegen/gow3_tu6_hooks_reference.toml`: adopt only what startup needs, re-check each site against the owner's image, write the host function, keep the citation.
10. **Reach the menu with correct shaders, text, audio and controller input (3–10 days after title startup works).** Menu frame rate is not gameplay performance.
11. **From menu to a repeatable chapter combat/checkpoint slice (1–3 further weeks, provisional).** Record CPU and GPU frame times, memory, rendering defects and save/reload correctness. This is the evidence needed before estimating sustained 30 FPS work.

The ranges overlap and exclude unknown title-specific blockers; they must not be added up into a menu date. Gears 3 comes first, then Judgment, Gears 2 and Gears 1 as separately installed apps.

## The three go/no-go gates

**A — reproducible base and runtime correctness. Passed for boot.** Pinned SDK, reproducible patch series, runtime tests pass on the Thor, and the real title renders its first screen through Vulkan on the stock driver. Synthetic renderer tests (item 8) are still worth doing when rendering defects appear. If the base cannot be made coherent, reconsider the SDK choice using the concrete failures.

**B — first playable Gears 3 slice.** The menu is an intermediate milestone. Go when a repeatable TU6 combat segment renders correctly, saves and reloads, and has useful CPU/GPU/memory traces. If CPU-critical work stays above 33.33 ms even at low diagnostic resolution, identify a credible fix before promising 30 FPS.

**C — sustained 30 FPS profile.** Go only after representative warmed stress routes and longer thermal sessions meet the declared cadence and correctness target on the 12 GB Thor, followed by campaign qualification. Report cold-cache stutter separately. Do not silently replace stable 30 with an average or frame generation.

## Decisions still pending

- Whether to keep building the host generator with llvm-mingw or install Visual Studio Build Tools for upstream's MSVC-ABI build. The MinGW build generates correct-looking output but crashes on exit. Installing Build Tools would put several GB outside the two storage roots, so it needs the owner's decision.
- A readiness provider per game and the signing/update policy before a real engine is delivered.

No game content or generated output is needed from the owner in chat. No public release or upload is authorized by this bring-up.

## After the evening of 2026-11-27

1. **Turnip**: needs the owner's OK to download Khronos's `glslangValidator` (build-time tool). Then `tools/build_turnip.py`, libadrenotools, APK packaging, a driver switch in `GameActivity`. See BUILD_LOG_ANDROID.md, "Turnip from source: first step".
2. **Clear-quad shortcut** (`sdk/patches/experimental/msaa-clear-quad-wip.diff`): cuts transfers 154 -> 43 per frame but changes lighting and can lose the device on the stock driver. Needs a reference picture of the doorway from the PC's `fsi` path (owner away from the PC), and a run on Turnip.
3. **Stencil-bit transfer fallback is broken** (cause of the PC `fbo` speckle; reproducible on the Thor by ignoring `VK_EXT_shader_stencil_export`). Worth fixing in the SDK for hosts without the extension.
4. **Heat**: the Thor reached 88 to 95 C in long test sessions and frame rate drops about 15% when hot. Benchmark comparisons must be back to back; a fan or a pause between runs helps.
5. Use `tools/gow3-diag/bench.py <label> [--x=<settings>] --total 200 --lo 150 --hi 205` for the benchmark spot.

## After the night of 2026-11-27

Turnip is built from source and runs Gears 3 at 21.4 to 21.8 fps against 13.2 fps on the stock driver (item 1 of the list above is done).

1. Owner decision: make Turnip the default driver (with the stock driver as fallback) so it is used when the game is started from the Thor's app list.
2. Try the parked clear-quad shortcut on Turnip: if the lighting stays right there, the difference seen earlier is the stock driver's.
3. Turnip options worth one benchmark each: `TU_DEBUG=sysmem` and `gmem` (needs the activity to set the variable), dynamic rendering on and off.
4. Longer play on Turnip: new campaign, first fight, pause and resume.

Update: item 1 above is done. Turnip is the default driver in APKs packaged with `--turnip`; `--en.driver=stock` gives the stock driver.

## After the night of 2026-11-27/28: performance focus

Benchmark: `tools\py.cmd tools\gow3-diag\bench.py <label> [--x=<settings>] --total 62 --lo 20 --hi 60 --shot 55 --small` with the owner's deck checkpoint on the device (copy in `private/work/gow3-thor-save-user-20261127`). Baseline on Turnip: 23 fps, GPU-bound.

1. Patch 0019 (`--gpu.xenos.msaa_clear_quad_direct=true`): find out why runs split into 26 fps and 20 to 23 fps (re-add the transfer counter), then decide on the default.
2. The remaining 40-odd transfers per frame and the 4x MSAA colour clears; the depth-and-stencil clear rectangles (wrong lighting when handled directly) need their own analysis.
3. Hitches while moving (0.5 to 1.2 s stalls): shader/pipeline creation or streaming; profile with simpleperf on Turnip.
4. The game's 30 fps cap and the COGBox shadow options (`Gow3ShadowCap`, `Gow3NoDynamicShadows`) as optional performance settings.
5. Audio ("flushed and washed") and the dream sequence's texture/stencil problems: not looked at yet.
6. Later, not now (owner's wishes): Home button opens an Emergence Native overlay with options including "end session"; use the lower screen on dual-screen devices.

## After the PC session of 2026-11-27 (near midnight)

1. Owner: listen to the eight files in `captures/audio-compare-20261127` and say which, if any, sounds right.
2. Thor (charged): shortcut on with `TU_DEBUG=sysmem`, several runs, to test the Turnip mode theory; then make the shortcut the default.
3. Extend patch 0019 to the colour buffer version of the 4x clear rectangle (24 colour to colour transfers per frame remain), now checkable on the PC.
4. Use scripted input (`EN_GOW3_KEYS`) in `bench.py` instead of `adb input`.

## After the night of 2026-11-27/28 (second half)

State: the Thor has the Turnip build with the transfer shortcut on by default and the `perf2` engine preset (half resolution shadows, no depth of field): 30 fps locked on the deck. `tools\py.cmd tools\gow3_config.py restore-thor` puts the original settings back.

1. Owner: play it. Is `perf2` acceptable to look at (shadows, cutscenes without depth of field)? Does it still hitch, and where? Standing and walking on the deck show no frame over 58 ms, so real hitches would be new shaders being compiled the first time something is seen, or loading.
2. Owner: listen to `captures/audio-compare-20261127` (audio is untouched so far).
3. Heavier scenes: a combat benchmark is needed; the deck is light.
4. Lower render resolution and the per-object shadow cap need mid-function hooks, which means running code generation again (owner's go-ahead).
5. Green dotted helicopter texture on the PC build; dream sequence texture and stencil problems (not looked at).
6. The hash table update and the config tool are Gears 3 TU6 only; the other three games would need their own bundle paths.

## After the morning of 2026-11-28

1. DONE 2026-11-28 midday (games/gow3/engine/src/game_fixes.cpp; the cause was the refused listen socket, see the build log). Was: **Find why the Thor loads no level when a campaign is started from the menu** (new campaign and Select Chapter; see the build log). This blocks the owner from starting the game on the Thor at all and blocks every automatic sweep. Next step: find the guest code that asks for the chapter's map (the PC trace gives the moment: between `GearGame_P` and `SP_Nightmare_P`) and compare its inputs on both builds.
2. **Whole-game sweep.** Select Chapter now works on the Thor, so each unlocked chapter can be started and recorded with `watch.py` directly. Later chapters need unlocks in `PlayerStorage.dat`; either the owner supplies a save he trusts, or the unlock data is worked out.
3. **Owner play session with the recorder running** (`watch.py record play`), to put numbers on the hitching he feels.
4. **Seed the Thor's stored pipeline list from PC play**, if the Thor accepts PC records.
5. Audio: the owner prefers sample A (the current mix) in both scenes, not with certainty. No change made; "washed" remains unexplained and may be something other than the channel mix.
## After midday 2026-11-28

- **Owner: listen to the opening scene on the Thor again** (patch 0023, the dialogue channel is now played). If the balance is still off, say what is too loud or too quiet; the fold weights can then be made adjustable.
- **Adam Fenix doubled / silhouetted in the dream sequence (Thor):** needs a screenshot at that moment or a checkpoint inside the dream.
- **Dream sequence performance:** 25 to 27 fps and clusters of 108 ms hitches that are not shader compiles; find out what they are (level streaming is the guess).
- The campaign menu runs the GPU at 93%; cheap to look at, and it matters for battery and heat.- **Sweep on the Thor (ready to run):** `gow3_config.py apply-thor perf2-unlock`, `saves.py pull sweep-base` (with slot 1 in use), then `sweep.py 1 3 5 8 11 14 17 20 23 26 29`. About 5 minutes and roughly 2% battery per chapter. First use needs watching: the script has never run.
## After the evening of 2026-11-28

1. **Make the start-up compile a one-time cost.** Try `MESA_SHADER_CACHE_DIR` in the app's cache folder first (no code), then a saved `VkPipelineCache` in the SDK. Measure the second start.
2. Font and look of the progress bar: the owner wants the game's own typeface. The game ships its fonts as textures inside its packages, not as a font file; decide between reading them from the owner's game files and a licensed look-alike.
3. Chapter 5 (MVP) is GPU-bound at 27 fps; chapters 20 and 29 hold 30 with the GPU above 90%.
4. Package the merged shader list with the app (now installed by hand with `gow3_shader_seed.py push`).
## When the Thor is back (prepared 2026-11-28, late)

1. `owner_gow3.py install` (the APK in `out/` has patches 0024 and 0025 and the restyled bar; not yet on the device).
2. `gow3_shader_seed.py push seed-20261128b` (already merged: 8,396 combinations).
3. `gow3-diag/startup_time.py --runs 2 --shot`: the first start compiles everything (minutes) and writes the driver cache; the second should be much shorter. If it is not, Turnip's `VkPipelineCache` does not keep what is needed and `MESA_SHADER_CACHE_DIR` is the next thing to try.
4. Look for the lighting-through-walls fault during an elevator ride (owner; chapter not known, chapter 29's opening is one candidate).
5. Sweep the chapters not yet measured on the Thor: `sweep.py 2 4 6 7 9 10 12 13 15 16 18 19 21 22 24 25 27 28 30`.
6. **Hitching (owner's priority):** play or sweep with `--gpu.vulkan.hitch_log_ms=70` and run `hitches.py --thor`. On the PC the long frames were memory export readback (blocking GPU waits inside draws), off by default since patch 0028; the earlier "game pauses while streaming" reading was an instrumentation mistake. See the build log for the Thor numbers with 0028 and what is left. Open after 2026-11-28: (a) the 1 s frame where a cutscene hands over to play (game loading: 26 MiB read, 639 textures created at once); (b) real occlusion queries (patch 0029, off by default) halve the draws but drop Act III chapter 1 from 29.2 to 25.6 fps because the game waits for each frame's results: find where it waits (`sub_82B0DEA8` is its query poll) and whether results can be handed over a frame late or the submission split after the query batch; (c) headlights through the vehicle and odd shadows in the Act III chapter 1 opening cutscene, not caused by the fake queries; (d) sweep the other chapters with the hitch log; (e) after any SDK change build Android with `--targets all`. **Update 2026-11-29:** the headlight cause is found and fixed in patch 0030 (shader-written float24 depth), visible only with real occlusion queries; next on the Thor: install the APK in `out/`, sweep chapters 5 and 14 with `--x=--gpu.xenos.occlusion_query_enable=true --x=--gpu.vulkan.hitch_log_ms=70` against the default, look at the cutscene and the Longshot scope (left staircase wall after the Act III chapter 1 cutscene), and if frame rate holds make real queries the default. Then the launcher items of patch 0031 (name, session panel, achievement share) need their first device run, and the launcher session wants the Thor's Home/Back key codes and the launcher's CPU and memory during play. Coverage of whole chapters: cheats are refused so far (build log), checkpoint library and the owner's play with the hitch log remain.
