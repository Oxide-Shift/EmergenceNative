"""Gears 2 frame-rate diagnosis on the Thor (2026-12-02): per variant, a new Casual campaign at a chapter, the
game's opening, then standing or playing for a while, recorded with watch.py, with the GPU clock, its thermal
cap and temperature sampled every 5 s. Before each variant the GPU cools below --cool C (max 6 min), so the
variants start alike.

  gow2_fps_thor.py [variant ...]      default: all variants below, in order

Variants: <name>: (chapter, engine-ini changes, extra launch settings, seconds of play after the opening)
- frames-*: --gpu.vulkan.hitch_log_ms=1, so every frame gets the engine's frame line (Gears 3's question:
  GPU-bound or command processing).
- sink-*: the Sinkhole plaza with one group of game graphics features off (cost of each; measuring only, a
  visible downgrade needs the owner).
Output: tmp/gow2_fps_<time>.txt (this log), watch CSVs in the captures folder, game logs stay on the device
(paths printed).
"""
import os, re, subprocess, sys, threading, time
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import env as project_env
R = Path(__file__).resolve().parents[2]
PY = sys.executable
PKG = "org.emergencenative.frontend"
F = f"/sdcard/Android/data/{PKG}/files/gow2"
K = "/sys/class/kgsl/kgsl-3d0"
FRAMES = "--gpu.vulkan.hitch_log_ms=1"
BLUR_GAME = " --en.env=EN_GOW2_MOTION_BLUR=game"
BLUR_LOG = " --en.env=EN_GOW2_MOTION_BLUR=log"
OCC_LOG = "--gpu.vulkan.hitch_log_ms=70"  # the SDK's OCCLUSION lines come with the hitch log
FIGHT = ["up+look_right:2000", "lt+rt:1500", "wait:1", "a+up:2000", "b", "wait:1", "lt:1200", "rt:1500",
         "up+look_left:2500", "x", "wait:1"]  # aim, fire, run, melee, blind fire, use: about 13.7 s
ROAM = ["up+look_right:2500", "up+look_left:2500", "up+look_right:4000", "down+look_left:2000"]  # about 12.6 s
# Gears 3's hoist options (2026-12-02): the guard-zone fix, or the interim (no hoisting in cutscenes).
HOIST_GUARD = "--gpu.vulkan.hoist_memory_uploads=true --gpu.vulkan.hoist_guard_kb=64"
HOIST_SHIP = HOIST_GUARD + " --gpu.vulkan.hoist_memory_uploads_in_cinematics=false"
HOIST_INTERIM = "--gpu.vulkan.hoist_memory_uploads=true --gpu.vulkan.hoist_memory_uploads_in_cinematics=false"
ALL_ON = ("--gpu.vulkan.pipeline_libraries=true --gpu.vulkan.pipeline_libraries_optimize=false "
          "--en.env=EN_GOW2_EARLY_SHADERS=1 --gpu.vulkan.async_wait_budget_us=4000 "
          "--gpu.vulkan.async_wait_load_frame_ms=3000 --gpu.vulkan.async_cinematic_wait_ms=2000")
VARIANTS = {
    "frames-sinkhole": (28, [], FRAMES, 60),
    "frames-hospital": (1, [], FRAMES, 60),
    "sink-base": (28, [], "", 75),
    "sink-allon": (28, [], ALL_ON, 75),
    "sink-noao": (28, ["AmbientOcclusion=False"], "", 75),
    "sink-nodof-mb": (28, ["DepthOfField=False", "MotionBlur=False"], "", 75),
    "sink-bloom-lq-noflare": (28, ["UseHighQualityBloom=False", "LensFlares=False"], "", 75),
    "sink-nofog-nodist": (28, ["FogVolumes=False", "Distortion=False"], "", 75),
    "sink-shadow512": (28, ["MaxShadowResolution=512"], "", 75),
    "sink-nodynshadow": (28, ["DynamicShadows=False"], "", 75),
    "sink-foliage50": (28, ["FoliageDrawRadiusMultiplier=0.5", "SpeedTreeFronds=False"], "", 75),
    "sink-sp85": (28, ["ScreenPercentage=85.000000"], "", 75),
    # Moving play (owner, 2026-12-02: "if the character moves, there's pop in, blur, bad fps"): the same
    # walk/turn/aim/roadie-run cycle as gow2_night_thor.py for the whole play time.
    "move-sinkhole": (28, [], "", 150),
    "move-hospital": (1, [], "", 150),
    "move-sinkhole-allon": (28, [], ALL_ON, 150),
    "move-hospital-allon": (1, [], ALL_ON, 150),
    # Upload hoisting (Gears 3, 2026-12-02): packs pass hoist_memory_uploads=false since set 0918; with it off
    # every memory upload ends the open render pass (388-503 passes a frame here).
    # From set 202612022023 the game library holds motion blur off in play and on in cutscenes
    # (perf_hooks.cpp BlurTick); BLUR_GAME keeps the game's own blur, as in run A, for like-for-like A/Bs.
    "hoist-sinkhole": (28, [], "--gpu.vulkan.hoist_memory_uploads=true " + FRAMES + BLUR_GAME, 60),
    "hoist-hospital": (1, [], "--gpu.vulkan.hoist_memory_uploads=true " + FRAMES + BLUR_GAME, 60),
    "sink-base-redo": (28, [], FRAMES + BLUR_GAME, 75),
    # Motion blur off in play (owner, 2026-12-02; cutscenes keep it). Standing (Sinkhole), and moving with a
    # recording from the start (Intervention: chapter-start cutscene, then play; Nexus: the turns), and the
    # Leviathan opening cutscene (start, middle and end of a cutscene with the switch in log mode).
    "mb-sinkhole-off": (28, [], FRAMES + BLUR_LOG, 75),
    "move-rec-interv-mbon": (7, [], BLUR_GAME.strip(), 150),
    "move-rec-interv-mboff": (7, [], BLUR_LOG.strip(), 150),
    "move-rec-nexus-mbon": (22, [], BLUR_GAME.strip(), 150),
    "move-rec-nexus-mboff": (22, [], BLUR_LOG.strip(), 150),
    "cut-rec-leviathan": (17, [], BLUR_LOG.strip() + " --en.env=EN_GOW2_CINEMATIC=log", 60),
    # Hoisting on in moving play, recorded for the band check (director, 2026-12-02: bands come from
    # dynamic vertex buffers rewritten mid-frame, also in play).
    "move-rec-sinkhole-hoist": (28, [], "--gpu.vulkan.hoist_memory_uploads=true", 150),
    "move-rec-hospital-hoist": (1, [], "--gpu.vulkan.hoist_memory_uploads=true", 150),
    "move-rec-sinkhole-hoistguard": (28, [], HOIST_GUARD + " " + FRAMES, 150),
    "move-rec-hospital-hoistguard": (1, [], HOIST_GUARD + " " + FRAMES, 150),
    "move-rec-sinkhole-hoistint": (28, [], HOIST_INTERIM, 150),
    "move-rec-hospital-hoistint": (1, [], HOIST_INTERIM, 150),
    # Cutscene occlusion fix (set 202612022348): real results while a cutscene plays; "-obj" keeps the
    # per-object answers for the fps comparison and to see the cut glitches return.
    "cut-rec-interv": (7, [], BLUR_LOG.strip() + " --en.env=EN_GOW2_CINEMATIC=log", 30),
    # Cutscenes without the occlusion wait (2026-12-04: waiting froze five frames for 350-400 ms each in the
    # Leviathan opening on the Thor, all inside submissions): a late answer never hides instead.
    "cut-rec-leviathan-vis": (17, [], "--en.env=EN_GOW2_OCCLUSION_CUTSCENES=visible --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-interv-vis": (7, [], "--en.env=EN_GOW2_OCCLUSION_CUTSCENES=visible --en.env=EN_GOW2_CINEMATIC=log", 30),
    # The same cutscene with no recorder (2026-12-04: are the 350-400 ms frames the recording's?).
    "cut-norec-interv": (7, [], "--en.env=EN_GOW2_CINEMATIC=log", 30),
    # SDK 0100 (set 202612040727): written pages uploaded when the frame opens. Unrecorded ("walk-"), so
    # the hitch counts are the game's own (a recording stalls the game when the PC is busy, 2026-12-04).
    "walk-desp-off": (2, [], FRAMES, 110),
    "walk-desp-pre": (2, [], FRAMES + " --en.env=EN_PRELOAD_UPLOADS=1", 110),
    "walk-yard-off": ("save:20261204-004730", [], FRAMES, 100),
    "walk-yard-pre": ("save:20261204-004730", [], FRAMES + " --en.env=EN_PRELOAD_UPLOADS=1", 100),
    "cut-rec-tai": ("save:20261204-004520", [], FRAMES + BLUR_LOG + " --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-tai-noblur": ("save:20261204-004520", [], FRAMES + " --en.env=EN_GOW2_MOTION_BLUR=off --en.env=EN_GOW2_CINEMATIC=log", 60),
    # SDK 0102 (set 202612041549): scope timers read the clock only while the hitch log is on. Log off (=0)
    # against =50; preload is in the pack. Roaming, unrecorded.
    "walk-mid-log0": ("save:20261204-004520", [], "--gpu.vulkan.hitch_log_ms=0", 100),
    "walk-mid-log50": ("save:20261204-004520", [], "--gpu.vulkan.hitch_log_ms=50", 100),
    "walk-sink-log0": (28, [], "--gpu.vulkan.hitch_log_ms=0", 90),
    "walk-sink-log50": (28, [], "--gpu.vulkan.hitch_log_ms=50", 90),
    # SDK 0101 (set 202612041557): render area = union of the draws' scissors. Hitch log off, against the same.
    "walk-mid-area": ("save:20261204-004520", [], "--gpu.vulkan.hitch_log_ms=0 --gpu.vulkan.render_area_from_scissor=true", 100),
    "walk-sink-area": (28, [], "--gpu.vulkan.hitch_log_ms=0 --gpu.vulkan.render_area_from_scissor=true", 90),
    # Cutscene rule for SDK 0101 (render area from scissors on): recorded, frame by frame.
    "cut-rec-interv-area": (7, [], "--gpu.vulkan.render_area_from_scissor=true --en.env=EN_GOW2_CINEMATIC=log", 30),
    "cut-rec-leviathan-area": (17, [], "--gpu.vulkan.render_area_from_scissor=true --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-assault-area": (4, [], "--gpu.vulkan.render_area_from_scissor=true --en.env=EN_GOW2_CINEMATIC=log", 30),
    "cut-rec-tai-area": ("save:20261204-004520", [], "--gpu.vulkan.render_area_from_scissor=true --en.env=EN_GOW2_CINEMATIC=log", 60),
    # SDK 0104 (set 202612041704): depth/stencil not stored when nothing wrote them; 0105 logs why passes stay whole.
    "walk-sink-area2": (28, [], "--gpu.vulkan.hitch_log_ms=0 --gpu.vulkan.render_area_from_scissor=true", 90),
    "walk-sink-both": (28, [], "--gpu.vulkan.hitch_log_ms=0 --gpu.vulkan.render_area_from_scissor=true --gpu.vulkan.store_unwritten_depth_none=true", 90),
    # Leviathan photo-shot slab (Thor only, seen with preload=1 in the pack): preload overridden per launch.
    "cut-rec-leviathan-pre0": (17, [], "--en.env=EN_PRELOAD_UPLOADS=0 --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-leviathan-pre2": (17, [], "--en.env=EN_PRELOAD_UPLOADS=2 --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-tai-pre0": ("save:20261204-004520", [], "--en.env=EN_PRELOAD_UPLOADS=0 --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-tai-pre2": ("save:20261204-004520", [], "--en.env=EN_PRELOAD_UPLOADS=2 --en.env=EN_GOW2_CINEMATIC=log", 60),
    # Door and slow-turn pop-in (owner, 2026-12-04): never hide while the frame time holds ("auto"), against the hold rule.
    "walk-mid-hold": ("save:20261204-004520", [], OCC_LOG, 100),
    "walk-mid-auto": ("save:20261204-004520", [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=auto", 100),
    "walk-sink-hold": (28, [], OCC_LOG, 90),
    "walk-sink-auto": (28, [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=auto", 90),
    # SDK 0108 (set 202612041822): preloaded pages checked at their first draw; "EN preload check 5 s" in the log.
    "cut-rec-leviathan-pre1": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=EN_GOW2_CINEMATIC=log", 60),
    "walk-mid-auto345": ("save:20261204-004520", [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=auto --en.env=EN_GOW2_OCCLUSION_AUTO_SLOW_US=34500", 100),
    "walk-sink-auto345": (28, [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=auto --en.env=EN_GOW2_OCCLUSION_AUTO_SLOW_US=34500", 90),
    # SDK 0109 (set 202612041908): EN_VFETCH_PAD lengthens every vertex range a draw requests (over-read theory).
    "cut-rec-leviathan-pad64": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=EN_VFETCH_PAD=64 --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-leviathan-pad4096": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=EN_VFETCH_PAD=4096 --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-leviathan-pad65536": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=EN_VFETCH_PAD=65536 --en.env=EN_GOW2_CINEMATIC=log", 60),
    # Slab: is it the low-resolution depth test (LRZ) after passes merged? Turnip debug switches, preload on.
    "cut-rec-leviathan-nolrz": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=TU_DEBUG=nolrz --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-leviathan-sysmem": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=TU_DEBUG=sysmem --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-leviathan-qbreak": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=EN_QUERY_PASS_BREAK=1 --en.env=EN_GOW2_CINEMATIC=log", 60),
    # The atrium balcony (owner's 11:52:23 checkpoint, third slot): his heaviest stretch, about 4,300 draws a frame.
    "walk-atrium-hold": ("save:20261204-115223@3", [], OCC_LOG, 90),
    "walk-atrium-auto": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=auto", 90),
    # SDK 0112 (set 202612042004): EN_PRELOAD_KIND 1 = vertex pages only, 2 = index pages only.
    "cut-rec-leviathan-kind1": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=EN_PRELOAD_KIND=1 --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-leviathan-kind2": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=EN_PRELOAD_KIND=2 --en.env=EN_GOW2_CINEMATIC=log", 60),
    # The game's own render scale (owner 2026-12-04: "Yes, as an option"): at 71% and below the base pass is one tile (72% is two; PC, 2026-12-04).
    "walk-atrium-sp71": ("save:20261204-115223@3", ["ScreenPercentage=71.000000"], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=auto", 90),
    "walk-sink-sp71": (28, ["ScreenPercentage=71.000000"], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=auto", 90),
    "walk-atrium-sp85": ("save:20261204-115223@3", ["ScreenPercentage=85.000000"], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=auto", 90),
    "walk-sink-sp85": (28, ["ScreenPercentage=85.000000"], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=auto", 90),
    "cut-rec-tai-sp71": ("save:20261204-004520", ["ScreenPercentage=71.000000"], "--en.env=EN_GOW2_CINEMATIC=log", 60),
    # The host's own render scale (launcher, 2026-12-04): --en.render_scale=N rewrites the bundles at start.
    "walk-atrium-host71": ("save:20261204-115223@3", [], OCC_LOG + " --en.render_scale=71", 60),
    "walk-atrium-host100": ("save:20261204-115223@3", [], OCC_LOG + " --en.render_scale=100", 30),
    # Controls for the split on set 2015 (occlusion auto is in the pack line there): both kinds, auto against by-object.
    "cut-rec-leviathan-pre1obj": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=EN_GOW2_OCCLUSION_PRIMS=object --en.env=EN_GOW2_CINEMATIC=log", 60),
    # Motion blur off everywhere (owner, 2026-12-04): the hospital opening cutscene, recorded.
    "cut-rec-hosp-bluroff": (1, [], "--en.env=EN_GOW2_MOTION_BLUR=off --en.env=EN_GOW2_CINEMATIC=log", 20),
    "cut-rec-hosp-bluron": (1, [], "--en.env=EN_GOW2_MOTION_BLUR=play-off --en.env=EN_GOW2_CINEMATIC=log", 20),
    # SDK 0115: every draw request compares a preloaded page with guest memory ("all"), or also re-uploads it ("fix").
    "cut-rec-leviathan-verall": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=EN_PRELOAD_VERIFY=all --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-leviathan-verfix": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=EN_PRELOAD_VERIFY=fix --en.env=EN_GOW2_CINEMATIC=log", 60),
    # SDK 0114, the tile merge: the atrium balcony and the hospital opening cutscene (recorded for the cutscene rule).
    "walk-atrium-merge": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_TILE_MERGE=1", 90),
    "walk-atrium-nomerge": ("save:20261204-115223@3", [], OCC_LOG, 90),
    "cut-rec-hosp-merge": (1, [], "--en.env=EN_TILE_MERGE=1 --en.env=EN_GOW2_CINEMATIC=log", 20),
    # SDK 0116 (set 202612042239): barriers around shared-memory writes; 1 = access mask fixed, 2 = plus full barriers.
    "cut-rec-leviathan-bar2": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=EN_SHMEM_BARRIER=2 --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-leviathan-bar1": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=EN_SHMEM_BARRIER=1 --en.env=EN_GOW2_CINEMATIC=log", 60),
    # Turnip binning streams overflowing in very large passes (Gears 3, 2026-12-04): gmem_warmup starts them bigger.
    "cut-rec-leviathan-warmup": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=TU_DEBUG=gmem_warmup,startup --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-leviathan-tuperf": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=TU_DEBUG=perf,startup --en.env=EN_GOW2_CINEMATIC=log", 60),
    # SDK 0118 (set 202612042315): EN_GPU_PROFILE=1 gives GPU time by kind of pass ("EN gpu 5 s"); read shares, not fps.
    "prof-hosp": (1, [], "--en.env=EN_GPU_PROFILE=1 --en.env=EN_GOW2_CINEMATIC=log", 20),
    "walk-atrium-prof": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_GPU_PROFILE=1", 90),
    "prof-hosp-tuperf": (1, [], "--en.env=TU_DEBUG=perf,startup --en.env=EN_GOW2_CINEMATIC=log", 20),
    # Localising the slab with driver switches only (Gears 3): no tiling, no binning, perf log with preload on.
    "cut-rec-leviathan-tusysmempre": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=TU_DEBUG=sysmem,startup --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-leviathan-tunobinpre": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=TU_DEBUG=nobin,startup --en.env=EN_GOW2_CINEMATIC=log", 60),
    "cut-rec-leviathan-tuperfpre": (17, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=TU_DEBUG=perf,startup --en.env=EN_GOW2_CINEMATIC=log", 60),
    # Tiled (GMEM) against direct (sysmem) rendering in the driver (Gears 3): slab localisation and speed.
    "cut-rec-leviathan-gmem": (17, [], "--en.env=TU_DEBUG=gmem,startup --en.env=EN_GOW2_CINEMATIC=log", 60),
    "prof-hosp-sysmem": (1, [], "--en.env=TU_DEBUG=sysmem,startup --en.env=EN_GOW2_CINEMATIC=log", 20),
    "prof-hosp-gmem": (1, [], "--en.env=TU_DEBUG=gmem,startup --en.env=EN_GOW2_CINEMATIC=log", 20),
    "prof-hosp-plain": (1, [], "--en.env=EN_GOW2_CINEMATIC=log", 20),
    # Preload back on with the driver's direct mode (the slab is in its tiled path; Thor, 2026-12-04): pack-line candidates.
    "prof-hosp-presys": (1, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=TU_DEBUG=sysmem,startup --en.env=EN_GOW2_CINEMATIC=log", 20),
    "walk-atrium-plain": ("save:20261204-115223@3", [], OCC_LOG, 90),
    "walk-atrium-presys": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_PRELOAD_UPLOADS=1 --en.env=TU_DEBUG=sysmem,startup", 90),
    "walk-atrium-sys": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=TU_DEBUG=sysmem,startup", 90),
    "cut-rec-hosp-presys": (1, [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=TU_DEBUG=sysmem,startup --en.env=EN_GOW2_CINEMATIC=log", 20),
    "cut-rec-tai-presys": ("save:20261204-004520", [], "--en.env=EN_PRELOAD_UPLOADS=1 --en.env=TU_DEBUG=sysmem,startup --en.env=EN_GOW2_CINEMATIC=log", 60),
    # Set 202612050153 (preload + sysmem in the pack line; runtime through SDK 0120).
    "prof-hosp-texloads": (1, [], "--en.env=EN_LOG_TEXLOADS=1 --en.env=EN_GOW2_CINEMATIC=log", 20),
    "prof-hosp-gpu": (1, [], "--en.env=EN_GPU_PROFILE=1 --en.env=EN_GOW2_CINEMATIC=log", 20),
    "walk-sink-packed": (28, [], OCC_LOG, 90),
    # 2026-12-05, the owner: dips above 25 fps are fine, pop-in is not. Sinkhole three ways: as packed, age limit always, never hide.
    "walk-sink-vis": (28, [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=visible", 90),
    "roam-sink-rec-vis": (28, [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=visible", 90),
    # The table reader's hold (library of 2026-12-05 18:53 on): shadow-volume count per frame with and without, at Landown.
    "roam-land-fight-thold": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_TABLE_HOLD=1 --en.env=EN_FRAME_SIGNATURE=1"
                              " --en.env=EN_FRAME_SIGNATURE_SHADERS=6C5E1DC495A6B168,0E44DE1308067C2D", 75),
    # Set 0232 packs AGE_ALWAYS=1. A longer hold instead of the age limit: objects seen in the last 10 s are not hidden by a
    # late answer, objects hidden all along keep "hidden" (the 288-index query class AGE_ALWAYS turns into draws).
    # Overnight cutscene pass: each of the 18 maps from its start (its opening cutscene), recorded, as packed.
    **{f"cut-rec-map{n:02d}": (n, [], "--en.env=EN_GOW2_CINEMATIC=log", 30)
       for n in (1, 2, 3, 4, 5, 7, 10, 12, 13, 16, 17, 19, 22, 24, 26, 27, 28, 30)},
    "walk-sink-hold10": (28, [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_AGE_ALWAYS=0 --en.env=EN_GOW2_OCCLUSION_HOLD_MS=10000", 90),
    "walk-sink-hold30": (28, [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_AGE_ALWAYS=0 --en.env=EN_GOW2_OCCLUSION_HOLD_MS=30000", 90),
    "walk-sink-zover": (28, [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=10000", 90),
    # SDK 0123 (set 202612050235): EN_FRAMES_IN_FLIGHT, how far the command thread may run ahead of the GPU (default 3).
    "walk-atrium-fif2": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_FRAMES_IN_FLIGHT=2", 90),
    "prof-hosp-fif2": (1, [], OCC_LOG + " --en.env=EN_FRAMES_IN_FLIGHT=2 --en.env=EN_GOW2_CINEMATIC=log", 20),
    "walk-atrium-fif1": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_FRAMES_IN_FLIGHT=1", 90),
    "prof-hosp-fif1": (1, [], OCC_LOG + " --en.env=EN_FRAMES_IN_FLIGHT=1 --en.env=EN_GOW2_CINEMATIC=log", 20),
    "prof-hosp-occ": (1, [], OCC_LOG + " --en.env=EN_GOW2_CINEMATIC=log", 20),
    # SDK 0124 (set 202612050306): EN_DIRECT_RESOLVE=1, resolves feed their texture without a reload from guest memory.
    "prof-hosp-dr": (1, [], "--en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_GOW2_CINEMATIC=log", 20),
    "prof-hosp-dr-gpu": (1, [], "--en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_GPU_PROFILE=1 --en.env=EN_GOW2_CINEMATIC=log", 20),
    "cut-rec-hosp-dr": (1, [], "--en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_GOW2_CINEMATIC=log", 20),
    # Stale answers (owner's play on set 0212: 59% of the balcony's wrong-hidden answers came from results over 300 ms old).
    "walk-atrium-age150": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_MAX_AGE_MS=150", 90),
    "walk-atrium-age300": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_MAX_AGE_MS=300", 90),
    # SDK 0126 (set 202612050341): larger occlusion test boxes, so an object turns visible a little before it appears.
    "walk-atrium-box110": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_OCCLUSION_BOX_SCALE=110", 90),
    "walk-atrium-box120": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_OCCLUSION_BOX_SCALE=120", 90),
    "walk-atrium-box130": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_OCCLUSION_BOX_SCALE=130", 90),
    "walk-atrium-margin48": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_OCCLUSION_BOX_MARGIN=48", 90),
    "walk-mid-box120": ("save:20261204-004520", [], OCC_LOG + " --en.env=EN_OCCLUSION_BOX_SCALE=120", 100),
    "walk-mid-plain": ("save:20261204-004520", [], OCC_LOG, 100),
    # Hiding forced on (by-object answers with the hold rule), so the age limit and the box scale have something to remove.
    "walk-atrium-obj": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=object", 90),
    "walk-atrium-obj-age150": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=object --en.env=EN_GOW2_OCCLUSION_MAX_AGE_MS=150", 90),
    "walk-atrium-obj-age300": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=object --en.env=EN_GOW2_OCCLUSION_MAX_AGE_MS=300", 90),
    "walk-atrium-obj-box120": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=object --en.env=EN_OCCLUSION_BOX_SCALE=120", 90),
    "walk-atrium-obj-age150box120": ("save:20261204-115223@3", [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=object --en.env=EN_GOW2_OCCLUSION_MAX_AGE_MS=150 --en.env=EN_OCCLUSION_BOX_SCALE=120", 90),
    # SDK 0128 (set 202612050551): EN_SKIP_NULL_DRAWS=1 leaves out draws that can change nothing.
    "prof-hosp-null": (1, [], "--en.env=EN_SKIP_NULL_DRAWS=1 --en.env=EN_GOW2_CINEMATIC=log", 20),
    "prof-hosp-dr-null": (1, [], "--en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_SKIP_NULL_DRAWS=1 --en.env=EN_GOW2_CINEMATIC=log", 20),
    "cut-rec-hosp-dr-null": (1, [], "--en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_SKIP_NULL_DRAWS=1 --en.env=EN_GOW2_CINEMATIC=log", 20),
    "cut-rec-tai-dr-null": ("save:20261204-004520", [], "--en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_SKIP_NULL_DRAWS=1 --en.env=EN_GOW2_CINEMATIC=log", 60),
    # Set 202612050651 (direct resolve, null-draw skip and MAX_AGE_MS=150 in the pack line): the limit's cost where hiding is on.
    "walk-sink-noage": (28, [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_MAX_AGE_MS=0", 90),
    # Long black triangle outdoors on set 202612050651 (owner, Landown and Intervention): which of the new switches.
    # Explicit on both sides, so they mean the same on a set with or without the two switches in the pack line.
    "roam-land-clean": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=0 --en.env=EN_SKIP_NULL_DRAWS=0", 60),
    "roam-land-dr": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_SKIP_NULL_DRAWS=0", 60),
    "roam-land-null": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=0 --en.env=EN_SKIP_NULL_DRAWS=1", 60),
    "roam-land-dr-k8": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_DIRECT_RESOLVE_KINDS=8 --en.env=EN_SKIP_NULL_DRAWS=0", 60),
    "roam-land-dr-k6": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_DIRECT_RESOLVE_KINDS=6 --en.env=EN_SKIP_NULL_DRAWS=0", 60),
    "roam-land-dr-k16": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_DIRECT_RESOLVE_KINDS=16 --en.env=EN_SKIP_NULL_DRAWS=0", 60),
    "walk-land-age": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=0 --en.env=EN_SKIP_NULL_DRAWS=0", 90),
    "walk-land-noage": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=0 --en.env=EN_SKIP_NULL_DRAWS=0 --en.env=EN_GOW2_OCCLUSION_MAX_AGE_MS=0", 90),
    "walk-land-age300": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=0 --en.env=EN_SKIP_NULL_DRAWS=0 --en.env=EN_GOW2_OCCLUSION_MAX_AGE_MS=300", 90),
    "walk-land-prof": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_GPU_PROFILE=1", 60),
    # SDK 0022 setting, off since it was written: skip an ownership transfer when a rectangle overwrites the whole range.
    "walk-land-prof-skipxfer": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_GPU_PROFILE=1 --gpu.xenos.overwriting_rectangle_skips_transfer=true", 60),
    "roam-land-skipxfer": ("save:20261205-010218@1", [], OCC_LOG + " --gpu.xenos.overwriting_rectangle_skips_transfer=true", 60),
    # Set 202612051036 (library 04:31: age limit only while auto is not hiding). Control: the old behaviour.
    "walk-sink-agealways": (28, [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_AGE_ALWAYS=1", 90),
    # SDK 0141: the game's clear rectangles as real clears.
    "walk-land-prof-clearquad": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_GPU_PROFILE=1 --en.env=EN_CLEAR_QUAD_AS_CLEAR=1 --en.env=EN_LOG_MSAA_CLEAR_QUADS=1", 60),
    "roam-land-clearquad": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_CLEAR_QUAD_AS_CLEAR=1", 60),
    # Black triangle from Marcus's head (owner, 2026-12-05 play on set 0651): combat moves instead of the plain roam.
    "roam-land-fight-0651": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_SKIP_NULL_DRAWS=1", 75),
    "roam-land-fight-nolib": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_SKIP_NULL_DRAWS=1 --gpu.vulkan.pipeline_libraries=false", 75),
    "roam-land-fight-nopre": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_SKIP_NULL_DRAWS=1 --en.env=EN_PRELOAD_UPLOADS=0", 75),
    "roam-land-fight-null": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=0 --en.env=EN_SKIP_NULL_DRAWS=1", 75),
    "roam-land-fight-pad": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_SKIP_NULL_DRAWS=1 --en.env=EN_VFETCH_PAD=4096", 75),
    # Standing still (the triangle flicks with the idle breathing): recorded, no keys after the load.
    "idle-rec-land-0651": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_SKIP_NULL_DRAWS=1", 45),
    "idle-rec-land-nomerge": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_SKIP_NULL_DRAWS=1 --en.env=EN_TILE_MERGE=0", 45),
    "idle-rec-land-nohide": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=1 --en.env=EN_SKIP_NULL_DRAWS=1 --en.env=EN_GOW2_OCCLUSION_PRIMS=visible", 45),
    # The bar is there with all five of the above (and with both switches off): the four suspects left, one at a time.
    "roam-land-fight-noclamp": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_NO_DEPTH_CLAMP=1", 75),  # SDK 0144, set 1642 on
    "roam-land-fight-nomerge": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_TILE_MERGE=0", 75),
    "roam-land-fight-noarea": ("save:20261205-010218@1", [], OCC_LOG + " --gpu.vulkan.render_area_from_scissor=false", 75),
    "roam-land-fight-gmem": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=TU_DEBUG=startup", 75),
    "roam-interv-fight-noclamp": (7, [], OCC_LOG + " --en.env=EN_NO_DEPTH_CLAMP=1", 60),
    "cut-rec-hosp-noclamp": (1, [], "--en.env=EN_NO_DEPTH_CLAMP=1 --en.env=EN_GOW2_CINEMATIC=log", 20),
    "roam-land-fight-blurgame": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_GOW2_MOTION_BLUR=game", 75),
    "roam-land-fight-occvis": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=visible", 75),
    # Stale constants read late by the command thread (Gears 3, SDK 0096/0097): the cure, twice, then the counts.
    "roam-land-fight-snap": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_CONSTANT_SNAPSHOT=1", 75),
    "roam-land-fight-snap2": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_CONSTANT_SNAPSHOT=1", 75),
    "roam-land-fight-count": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_CONSTANT_SNAPSHOT=count --en.env=EN_MEMORY_RACE=count", 75),
    "roam-land-fight-wclip": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DEPTH_CLAMP_W_CLIP=1", 75),  # SDK 0145, set 1752 on
    # Killed vertices as a clip distance, not NaN in w (SDK 0146, set 1855 on): twice before calling it.
    "roam-land-fight-kvclip": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_KILL_VERTEX_CLIP=1", 75),
    "roam-land-fight-kvclip2": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_KILL_VERTEX_CLIP=1", 75),
    # Capture, not A/B: the bar comes about 5-7 s and 13-15 s into the roaming (95 s +-3 after the first swap), so
    # one traced frame every 0.4 s from 96 to 114 s. The log is large; pull it in the slot.
    "roam-land-fight-trace": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_FRAME_TRACE_AT=" + ",".join(f"{96 + 0.4 * i:.1f}" for i in range(46)), 40),
    # Frame signature with constants on the stencil shadow box and its shade draw (Gears 1's method, SDK 0140/0142).
    "roam-land-fight-sig": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_FRAME_SIGNATURE=1 --en.env=EN_FRAME_SIGNATURE_SHADERS=6C5E1DC495A6B168,0E44DE1308067C2D"
                            " --en.env=EN_FRAME_SIGNATURE_CONSTANTS=1 --en.env=EN_FRAME_SIGNATURE_DUMP_OVER=100", 75),
    # The table reader (0x827314E4, shadows) forced visible: do the shadow volumes stop coming and going per frame?
    "roam-land-fight-tablevis": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_TABLE=visible --en.env=EN_FRAME_SIGNATURE=1"
                                 " --en.env=EN_FRAME_SIGNATURE_SHADERS=6C5E1DC495A6B168,0E44DE1308067C2D", 75),
    "roam-land-fight-tablevis2": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_TABLE=visible", 75),
    "roam-land-fight-noquery": ("save:20261205-010218@1", [], "--gpu.vulkan.hitch_log_ms=70 --gpu.xenos.occlusion_query_enable=false --en.env=EN_FRAME_SIGNATURE=1"
                                " --en.env=EN_FRAME_SIGNATURE_SHADERS=6C5E1DC495A6B168,0E44DE1308067C2D", 75),
    # SDK 0148 (set 1930 on): the shadow-volume pair left out; the command thread slowed 3 ms a frame.
    "roam-land-fight-skipvs": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_VS=6C5E1DC495A6B168,B5A1208D037C2F4F", 75),
    "roam-land-fight-delay3": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_RENDER_DELAY_US=3000", 75),
    # A bar that is black, sharp and hidden only by what is nearer (Marcus) fits a stray triangle in the depth-only
    # prepass: later colour draws fail the depth test there and the cleared target shows. The prepass vertex shaders
    # on the scene target, from the trace: 16C1AFE1... is the big-mesh one (about 9 draws a frame, 15,000 indices each).
    "roam-land-fight-skipz1": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_VS=16C1AFE183BD5C52", 75),
    "roam-land-fight-skipz2": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_VS=3DABEAE3153908FC,8DA43A9A9C4EF90A,86ABD60F0CC9E29B", 75),
    "roam-land-fight-skipz3": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_VS=BF8AD3FD7A465985", 75),
    # 14:04 slot: skipz1 and skipz3 both 0 bar frames, skipz2 65. Repeats, both prepass groups out, and the driver's low-res depth off.
    "roam-land-fight-skipz1b": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_VS=16C1AFE183BD5C52", 75),
    "roam-land-fight-skipz3b": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_VS=BF8AD3FD7A465985", 75),
    "roam-land-fight-nolrz": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=TU_DEBUG=sysmem,nolrz", 75),
    # SDK 0149 (set 2041 on): depth-only draws left out by index count on the scene depth. 16C1 is 15,000 a draw, BF8A 2,000.
    "roam-land-fight-zover": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=10000", 75),
    "roam-land-fight-zunder": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_UNDER=10000", 75),
    "cut-rec-hosp-zover": (1, [], "--en.env=EN_SKIP_DEPTH_ONLY_OVER=10000 --en.env=EN_GOW2_CINEMATIC=log", 20),
    # SDK 0150 (set 2049 on): depth-only draws pushed back by N depth units, nothing left out.
    "roam-land-fight-push2": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_PREPASS_DEPTH_PUSH=2", 75),
    "roam-land-fight-push2b": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_PREPASS_DEPTH_PUSH=2", 75),
    "roam-land-fight-push1": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_PREPASS_DEPTH_PUSH=1", 75),
    "cut-rec-hosp-push2": (1, [], "--en.env=EN_PREPASS_DEPTH_PUSH=2 --en.env=EN_GOW2_CINEMATIC=log", 20),
    # Cause hunt, lower priority: a push far beyond a rounding step, and only part of the static-world prepass out.
    "roam-land-fight-push64": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_PREPASS_DEPTH_PUSH=64 --en.env=EN_LOG_DEPTH_BIAS=1", 75),
    "roam-land-fight-zunder3k": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_UNDER=3000", 75),
    # 2026-12-06, the line has OVER=10000 since set 2116; these put it back off (-1) or narrow it. The traced
    # prepass ends with BF8A x6 (max 12,255), 16C1 x4 (4,272 / 56,490 / 19,098 / 5,244), BF8A x1 (10,242):
    # OVER=10000 leaves out exactly that tail. 15000 leaves out two 16C1 draws, 40000 only the 56,490 one.
    "roam-land-fight-zoff": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=-1", 75),
    "roam-land-fight-z15k": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=15000", 75),
    "roam-land-fight-z40k": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=40000", 75),
    # SDK 0157 (Gears 3): "EN tdraw" lines for every draw with 56,490 indices and the draw after it; remedy off so
    # the bar shows; 30,000 lines cover the whole fight (about 8 lines a frame over all passes)
    "roam-land-fight-tdraw": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=-1"
                              " --en.env=EN_TRACE_DRAW_IDX=56490,30000", 75),
    # SDK 0159 (Gears 3): the same, plus per draw the float-constant hash as uploaded vs in the registers, c255.x
    # (the bone stride) both ways, and the largest bone-index byte (offset 20 of each vertex): stale write or overrun
    "roam-land-fight-tdraw2": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=-1"
                               " --en.env=EN_TRACE_DRAW_IDX=56490,30000 --en.env=EN_TRACE_DRAW_BYTE=20", 75),
    # SDK 0161 (set 1825): render-pass restarts, remedy off. fullbar: a restart at every draw (test only, costly);
    # passbreak: a restart only before draws of the bar's depth-only vertex shader
    "roam-land-fight-fullbar": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=-1"
                                " --en.env=EN_FULL_BARRIERS=2", 75),
    "roam-land-fight-passbreak": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=-1"
                                  " --en.env=EN_PASS_BREAK_SHADER=16C1AFE183BD5C52", 75),
    # restart before the static-world depth draws (one follows the bar's draw) / before the bar mesh's colour draw
    "roam-land-fight-pbBF8A": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=-1"
                               " --en.env=EN_PASS_BREAK_SHADER=BF8AD3FD7A465985", 75),
    "roam-land-fight-pb7099": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=-1"
                               " --en.env=EN_PASS_BREAK_SHADER=709923D07FA2DDD8", 75),
    "roam-land-fight-pbboth": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=-1"
                               " --en.env=EN_PASS_BREAK_SHADER=BF8AD3FD7A465985,709923D07FA2DDD8", 75),
    # SDK 0163 (set 1924): end the render pass right after each draw of the bar's depth-only vertex shader
    "roam-land-fight-pbafter": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=-1"
                                " --en.env=EN_PASS_BREAK_AFTER=16C1AFE183BD5C52", 75),
    # Check of the "after" remedy in place of OVER=10000 (full prepass back): Sinkhole walk, hospital opening (map 1,
    # recorded for the pop scan) and a second cutscene
    # (-pba: keyed to the bar's shader; -vo1: SDK 0164 generic rule, after every pixel-shader-less draw whose vertex
    # shader indexes its float constants dynamically)
    **{name + suffix: (chap, [], extra + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=-1 " + switch, cool)
       for name, chap, extra, cool in (("walk-sink", 28, OCC_LOG, 90),
                                       ("cut-rec-map01", 1, "--en.env=EN_GOW2_CINEMATIC=log", 30),
                                       ("cut-rec-map07", 7, "--en.env=EN_GOW2_CINEMATIC=log", 30),
                                       ("roam-land-fight", "save:20261205-010218@1", OCC_LOG, 75))
       for suffix, switch in (("-pba", "--en.env=EN_PASS_BREAK_AFTER=16C1AFE183BD5C52"),
                              ("-vo1", "--en.env=EN_PASS_BREAK_AFTER_VONLY=1"))},
    # Same, five minutes: a new set starts with an empty driver cache and ~4 min of shader preparing (17:00 window)
    "roam-land-fight-vo1L": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=-1"
                             " --en.env=EN_PASS_BREAK_AFTER_VONLY=1", 300),
    # The owner's 0509 play (2026-12-07): his Hospital_04 checkpoint, to see whether the area's pipeline parts now come
    # from the driver cache (log "EN pipeline libraries": ms per new pixel-shader part, ~28 ms when compiled), and
    # Intervention, where he reported the bar on 12-05 and it was never recorded (recorded roam, vo1 on top)
    "roam-hosp4-cache": ("save:20261206-235957@1", [], OCC_LOG, 75),
    "roam-int5-vo1": ("save:20261205-013119@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=-1"
                      " --en.env=EN_PASS_BREAK_AFTER_VONLY=1", 120),
    # Sinkhole's heavy minutes (24.5-25.5, GPU-bound) are the price of AGE_ALWAYS=1 at 150 ms: stale "hidden"
    # answers turned "visible" add ~460 draws a frame. A longer limit, still always on, for the tenths back
    # while keeping the pop-in fix (baseline: walk-sink-vo1 18:01, 27.2 fps, 25.0/24.5/25.5, wrong-hidden 23)
    **{f"walk-sink-age{ms}": (28, [], OCC_LOG + f" --en.env=EN_GOW2_OCCLUSION_MAX_AGE_MS={ms}", 90)
       for ms in (250, 400)},
    # Warm-up only (no measuring): sits through the ~3.5 min preparing screen of a set whose driver cache is empty
    "warm": ("save:20261205-010218@1", [], "--en.env=EN_SKIP_DEPTH_ONLY_OVER=-1 --en.env=EN_PASS_BREAK_AFTER_VONLY=1", 200),
    # SDK 0160: hash of the bone palette alone (prepass c9.., colour c12.., 225 registers) per matching draw
    "roam-land-fight-tdraw3": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=-1"
                               " --en.env=EN_TRACE_DRAW_IDX=56490,30000"
                               " --en.env=EN_TRACE_DRAW_PAL=16C1AFE183BD5C52:9,709923D07FA2DDD8:12", 75),
    "roam-land-fight-push64b": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_DEPTH_ONLY_OVER=-1"
                                " --en.env=EN_PREPASS_DEPTH_PUSH=64 --en.env=EN_LOG_DEPTH_BIAS=1", 75),
    # Texture pool 140 (as shipped) against 180 and the faster mip fade-in, recorded: judge by time to sharp, not by counts.
    "roam-land-tex180": ("save:20261205-010218@1", ["--engine", "[TextureStreaming]PoolSize=180"], OCC_LOG, 75),
    "roam-land-texfade": ("save:20261205-010218@1", ["--engine", "[Engine.Engine]MipLevelFadingInRate=3.0"], OCC_LOG, 75),
    "roam-land-fight-packed2": ("save:20261205-010218@1", [], OCC_LOG, 75),
    "roam-land-fight-packed": ("save:20261205-010218@1", [], OCC_LOG, 75),
    "roam-land-packed": ("save:20261205-010218@1", [], OCC_LOG, 60),
    "roam-land-nodr": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_DIRECT_RESOLVE=0", 60),
    "roam-land-nonull": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_SKIP_NULL_DRAWS=0", 60),
    "roam-land-nomerge": ("save:20261205-010218@1", [], OCC_LOG + " --en.env=EN_TILE_MERGE=0", 60),
    "walk-mid-off": ("save:20261204-004520", [], FRAMES, 100),
    "walk-mid-pre": ("save:20261204-004520", [], FRAMES + " --en.env=EN_PRELOAD_UPLOADS=1", 100),
    "walk-sink-off": (28, [], FRAMES, 90),
    "walk-sink-pre": (28, [], FRAMES + " --en.env=EN_PRELOAD_UPLOADS=1", 90),
    "cut-rec-interv-pre": (7, [], "--en.env=EN_PRELOAD_UPLOADS=1" + BLUR_LOG + " --en.env=EN_GOW2_CINEMATIC=log", 30),
    "cut-rec-leviathan-obj": (17, [], "--en.env=EN_GOW2_OCCLUSION_CUTSCENES=object --en.env=EN_GOW2_CINEMATIC=log", 60),
    # Occlusion pop-in fix (2026-12-03, ported from Gears 3): roaming (walk while turning), before against
    # after. The log's "OCCLUSION answers judged" lines are summed below.
    "roam-nexus-object": (22, [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=object", 90),
    "roam-nexus-auto": (22, [], OCC_LOG, 90),
    "roam-sinkhole-object": (28, [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=object", 90),
    "roam-sinkhole-auto": (28, [], OCC_LOG, 90),
    # The owner's session of 2026-12-04 (hospital, 15-21 fps at 00:43-00:44, 740-1,000 render passes a frame):
    # his save copy from the start of that stretch, as shipped and with upload hoisting plus the guard zone.
    "roam-rec-tai-shipped": ("save:20261204-004315", [], FRAMES, 100),
    "roam-rec-tai-hoist": ("save:20261204-004315", [], FRAMES + " " + HOIST_GUARD, 100),
    "roam-rec-yard-shipped": ("save:20261204-004730", [], FRAMES, 100),
    "roam-rec-yard-hoist": ("save:20261204-004730", [], FRAMES + " " + HOIST_GUARD, 100),
    # The pack candidate (director, 2026-12-04): hoisting with the guard, in play only (never in cutscenes).
    # The same stretch reached as a new campaign at map 2 (sp_hospital_p, "Desperation", where Tai joins): the
    # 00:43:15 save copy opens Select Act when launched (a chapter-boundary save), so it cannot be scripted.
    "roam-rec-desp-shipped": (2, [], FRAMES, 110),
    "roam-rec-desp-hoistship": (2, [], FRAMES + " " + HOIST_SHIP, 110),
    "roam-rec-tai-hoistship": ("save:20261204-004315", [], FRAMES + " " + HOIST_SHIP, 100),
    "roam-rec-yard-hoistship": ("save:20261204-004730", [], FRAMES + " " + HOIST_SHIP, 100),
    "cut-rec-interv-hoistship": (7, [], HOIST_SHIP + BLUR_LOG + " --en.env=EN_GOW2_CINEMATIC=log", 30),
    "cut-rec-leviathan-hoistship": (17, [], HOIST_SHIP + BLUR_LOG + " --en.env=EN_GOW2_CINEMATIC=log", 60),
    "roam-assault-auto": (4, [], OCC_LOG + " --en.env=EN_GOW2_CINEMATIC=log", 90),
    "roam-hospital-object": (1, [], OCC_LOG + " --en.env=EN_GOW2_OCCLUSION_PRIMS=object", 90),
    "roam-hospital-auto": (1, [], OCC_LOG, 90),
    "move-sinkhole-allon-opt": (28, [], ALL_ON.replace("optimize=false", "optimize=true"), 150),
    # #16 (Gears 3, 2026-12-02): Android sustained performance mode (launcher switch --en.sustained=1, never
    # passed to the game); the win, if any, is the floor after minutes. Run by name, not in the default list.
    "interv-sus0": (7, [], "", 600),
    "interv-sus1": (7, [], "--en.sustained=1", 600),
}
DEFAULT = [n for n in VARIANTS if n.startswith(("frames-", "sink-"))]
OUT = R / "scratch" / time.strftime("gow2-fps-%Y%m%d-%H%M")  # recordings (thor_record.ps1 wants a path without spaces)
FINAL = (project_env.load()["bulk_root"] / "captures") / OUT.name
CYCLE = ["up:2500", "look_right:900", "wait:6", "lt+rt:1500", "wait:1", "lt+rt:1500", "x", "wait:2", "b",
         "wait:1", "a+up:1500", "left:700", "right:700", "look_up:400", "look_down:400", "wait:2"]  # about 21 s
MENU = ["wait:10", "start", "wait:6", "a", "wait:5", "a"]
OPENING = {28: 165, 1: 150, 7: 180, 22: 180, 17: 120, 4: 175, 2: 45}  # s after Casual until playable (hospital: then LT skips training)
COOL = 50
for i, x in enumerate(sys.argv):
    if x == "--cool":
        COOL = int(sys.argv[i + 1])
        del sys.argv[i:i + 2]
        break


def tool(*a):
    r = subprocess.run([PY, *map(str, a)], cwd=R, capture_output=True, text=True, encoding="utf-8", errors="replace")
    return (r.stdout or "") + (r.stderr or "")


def sh(cmd):
    return tool(R / "tools/gow2_thor.py", "sh", cmd)


ADB = Path(os.environ.get("LOCALAPPDATA", "")) / "Android/Sdk/platform-tools/adb.exe"  # the SDK's adb only
TMP_CKPT = "/data/local/tmp/en_ckpt"


def checkpoint_dir(stamp):
    """The device's own checkpoint copy if it has one; else (a fresh install) the PC library's copy pushed to
    files/gow2/en_ckpt, which the run removes at the end. The owner's checkpoint library is never written."""
    if "yes" in sh(f"[ -d {F}/checkpoints/{stamp} ] && echo yes"):
        return f"{F}/checkpoints/{stamp}"
    src = R / "private/work/gow2-checkpoints" / f"gow2-{stamp}"
    if not src.is_dir():
        raise SystemExit(f"checkpoint {stamp} is neither on the device nor in {src}")
    # adb push cannot write into Android/data (scoped storage); /data/local/tmp it can, and the shell copies from there
    sh(f"rm -rf {TMP_CKPT}; mkdir -p {TMP_CKPT}")
    subprocess.run([str(ADB), "-s", os.environ["EN_ADB_SERIAL"], "push", str(src), f"{TMP_CKPT}/{stamp}"],
                   capture_output=True)
    if "yes" not in sh(f"[ -d {TMP_CKPT}/{stamp}/Headers ] && echo yes"):
        raise SystemExit(f"checkpoint {stamp}: push to {TMP_CKPT} failed")
    return f"{TMP_CKPT}/{stamp}"


def level():
    m = re.search(r"level: (\d+)", sh("dumpsys battery"))
    return int(m.group(1)) if m else -1


def gpu():
    v = sh(f"cat {K}/gpuclk {K}/devfreq/max_freq {K}/temp {K}/gpu_busy_percentage").split()
    try:
        return int(v[0]) // 1000000, int(v[1]) // 1000000, int(v[2]) // 1000, v[3]
    except (IndexError, ValueError):
        return None


FF = R / "toolchain/ffmpeg/ffmpeg-9.1-essentials_build/bin/ffmpeg.exe"


def title_check():
    """A picture after the opening keys: the title screen is strongly red (mean V 146-149 in recordings),
    play is not (about 124). Guards against keys that never reached the game (2026-12-02: a whole block sat on the title)."""
    m = re.search(r"^shot (.+?) \d+ bytes", tool(R / "tools/gow2_thor.py", "shot"), re.M)  # path has a space
    if not m:
        return "title check: no picture"
    out = subprocess.run([str(FF), "-hide_banner", "-i", m.group(1), "-vf", "signalstats,metadata=print", "-f",
                          "null", "-"], capture_output=True, text=True).stderr
    v = re.search(r"VAVG=([\d.]+)", out)
    Path(m.group(1)).unlink(missing_ok=True)
    if not v:
        return "title check: no reading"
    vavg = float(v.group(1))
    return f"title check: V {vavg:.0f}" + ("  STILL AT THE TITLE? this variant is not valid" if vavg > 138 else " (in game)")


def newest_log():
    return sh(f"ls -t {F}/logs/gow2_*.log | head -1").strip()


def end_game():
    sh(f"pidof {PKG}:game && am start -n {PKG}/.MainActivity --es end 1")
    for _ in range(15):
        time.sleep(1)
        if not sh(f"pidof {PKG}:game").strip():
            return


names = sys.argv[1:] or DEFAULT
if sh(f"pidof {PKG}:game").strip():
    raise SystemExit("a game is running; not starting")
print("battery", level(), "| variants", " ".join(names), "| cool below", COOL, "C", flush=True)
print(sh(f"if [ -d {F}/user.en-owner ]; then echo BACKUP-EXISTS; else mv {F}/user {F}/user.en-owner && echo saves-moved-aside; fi").strip(), flush=True)
# A fresh install has no save, achievement or checkpoint folder yet: whichever of these the runs create is removed
# at the end, so no test save, achievement or checkpoint is left as the owner's.
FRESH = [d for d in ("user", "achievements", "checkpoints") if "yes" not in sh(f"[ -e {F}/{d} ] && echo yes")]
FRESH = [d for d in FRESH if d != "user" or "user.en-owner" not in sh(f"ls {F}")]
print("not on the device before the runs (removed at the end):", " ".join(FRESH) or "-", flush=True)
try:
    for name in names:
        chapter, ini, extra, play = VARIANTS[name]
        b = level()
        if b <= 25:
            print("battery at or below 25%: stopping", flush=True)
            break
        t0 = time.time()
        while time.time() - t0 < 360 and (gpu() or (0, 0, 0))[2] >= COOL:
            time.sleep(15)
        print(f"== {name} (chapter {chapter}, ini {ini or '-'}, extra {extra or '-'}) battery {b}, gpu {gpu()} "
              f"after {time.time() - t0:.0f} s cooling | fan_mode "
              f"{sh('settings get system fan_mode').strip()}", flush=True)
        save = str(chapter).startswith("save:")  # one of the launcher's save copies of the owner's session
        if save:
            # The owner's own saves (profile and all), with the two save folders replaced by that copy;
            # the game's own config. The owner's folder itself stays aside, untouched.
            stamp, _, slot = str(chapter)[5:].partition("@")  # "save:<stamp>@3": the third save slot (Right twice)
            slot = int(slot or 2)
            if ini:  # a save with a changed game setting (e.g. ScreenPercentage): the map stays the save's own
                tool(R / "tools/gow2_config.py", "build", f"fps-{name}", *ini)
                tool(R / "tools/gow2_config.py", "apply-thor", f"fps-{name}")
            elif "-host" not in name:  # "-host" variants leave the bundles to the game host (--en.render_scale)
                tool(R / "tools/gow2_config.py", "restore-thor")
            B = f"{F}/user/B13EBABEBABEBABE/4D53082D"
            C = checkpoint_dir(stamp)
            print("  ", sh(f"rm -rf {F}/user; mkdir -p {B} && "  # the saves alone, no profile: with the profile A opened Select Act
                           f"cp -r {C}/00000001 {C}/Headers {B}/ && "
                           f"chmod -R g+rwX {F}/user && echo checkpoint-{stamp}-in-place").strip()[-80:], flush=True)
            opening = 35  # the load from the save slot
        else:
            tool(R / "tools/gow2_config.py", "build", f"fps-{name}", "--start-map", str(chapter), *ini)
            tool(R / "tools/gow2_config.py", "apply-thor", f"fps-{name}")
            sh(f"rm -rf {F}/user")
            opening = OPENING.get(chapter, 200)  # unmeasured chapters: long enough for an opening cutscene
        total = 45 + 21 + opening + play + 10
        recorder = None
        if "-rec-" in name or name.startswith("roam-"):  # "walk-" roams without a recording
            OUT.mkdir(parents=True, exist_ok=True)
            recorder = subprocess.Popen(["powershell", "-NoProfile", "-File", str(R / "tools/thor_record.ps1"), "-Out",
                                         str(OUT / f"{name}.mkv"), "-Seconds", str(total + 15)], cwd=R,
                                        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            time.sleep(4)
        before = newest_log()
        out = {}
        args = [R / "tools/gow2-diag/watch.py", "record", f"fps-{name}", "--launch", "--seconds", str(total)]
        if extra:
            args.insert(4, f"--x={extra}")
        w = threading.Thread(target=lambda: out.setdefault("w", tool(*args)))
        w.start()
        time.sleep(45)
        log = newest_log()
        if log == before:
            end_game()
            w.join()
            print("   no new gow2 log: the launch did not start Gears 2; stopped", flush=True)
            break
        if save:  # Solo Campaign, then the save slot list: the owner's slot is the second (right), A launches it
            keys = ["wait:10", "start", "wait:6", "a", "wait:5", *(["right", "wait:1"] * (slot - 1)), "a", f"wait:{opening}"]
        else:
            keys = MENU + [f"wait:{opening}"] + (["lt:400"] if chapter == 1 else [])
        ko = tool(R / "tools/gow2_thor.py", "keys", *keys)
        if "keys stopped" in ko:
            print("   KEYS STOPPED, this variant is not valid:", ko.strip()[-160:], flush=True)
        print("  ", title_check(), flush=True)
        samples = []
        if name.startswith("move-"):  # keys in a thread so the samples keep coming while moving
            threading.Thread(target=tool, args=(R / "tools/gow2_thor.py", "keys", "wait:3",
                                                *CYCLE * max(1, (play - 10) // 21)), daemon=True).start()
        if name.startswith("cut-rec-tai"):  # from the 00:45:20 lobby save: wait out the radio talk, turn to the exit door, walk into the Tai cutscene (PC route, 2026-12-04)
            threading.Thread(target=tool, args=(R / "tools/gow2_thor.py", "keys", "wait:22", "look_right:350", "up:5000"), daemon=True).start()
        if name.startswith(("roam-", "walk-")):
            roam_from = sh("date +%H:%M:%S").strip()
            threading.Thread(target=tool, args=(R / "tools/gow2_thor.py", "keys", "wait:3",
                                                *(FIGHT if "-fight" in name else ROAM) * max(1, (play - 10) // 13)), daemon=True).start()
        while w.is_alive():
            g = gpu()
            if g:
                samples.append(g)
            time.sleep(5)
        w.join()
        end_game()
        if recorder:
            try:
                recorder.wait(timeout=90)
            except subprocess.TimeoutExpired:
                recorder.kill()
            subprocess.run(["powershell", "-NoProfile", "-File", str(R / "tools/thor_record.ps1"), "-Out", str(OUT / f"{name}.mkv"), "-Stop"], cwd=R, capture_output=True)  # ends only this recording (its pid file); none may outlive the launch
        late = samples[-max(1, play // 5):]
        if late:
            print(f"   gpu during play: clock {min(s[0] for s in late)}-{max(s[0] for s in late)} MHz, "
                  f"cap {min(s[1] for s in late)}-{max(s[1] for s in late)} MHz, temp {min(s[2] for s in late)}-"
                  f"{max(s[2] for s in late)} C", flush=True)
            print("   samples (clock/cap/temp):", " ".join(f"{s[0]}/{s[1]}/{s[2]}" for s in samples), flush=True)
        for line in out.get("w", "").splitlines():
            if "average" in line or "hitches over" in line or "per 1 min" in line or re.match(r"^\s+\d+\s+[\d.]+\s", line):
                print("  ", line.strip(), flush=True)
        print("   game log on the device:", log, "|",
              sh(f"grep -h -m1 'Sustained performance' {F}/logs/stdio.txt {log} 2>/dev/null").strip()
              or "no sustained-mode line", flush=True)
        if name.startswith(("roam-", "walk-")):
            judged = hidden = visible = on = frames = 0
            for line in sh(f"grep -E 'OCCLUSION (answers judged|hiding)' {log}").splitlines():
                if line[11:19] < roam_from:
                    continue
                m = re.search(r"judged 5 s: (\d+) \| hidden but really visible.*?: ([\d ]+) \| visible but really "
                              r"hidden: ([\d ]+)", line)
                if m:
                    judged += int(m.group(1))
                    hidden += sum(map(int, m.group(2).split()))
                    visible += sum(map(int, m.group(3).split()))
                m = re.search(r"hiding 5 s: on in (\d+) of (\d+) frames", line)
                if m:
                    on += int(m.group(1)); frames += int(m.group(2))
            fr = []
            for line in sh(f"grep 'HITCH ' {log}").splitlines():
                m = re.search(r"HITCH (\d+) ms:.*draws (\d+) \(.*submissions \d+ \((\d+) ms\).*render passes (\d+)", line)
                if m and line[11:19] >= roam_from:
                    fr.append(tuple(map(int, m.groups())))
            if len(fr) > 200:  # every frame was logged (hitch_log_ms=1)
                med = lambda i: sorted(f[i] for f in fr)[len(fr) // 2]
                print(f"   roaming frames {len(fr)}: median frame {med(0)} ms, draws {med(1)}, in submissions {med(2)} ms, "
                      f"render passes {med(3)} | frames over 50 ms {sum(f[0] > 50 for f in fr)}", flush=True)
            print(f"   roaming from {roam_from}: answers judged {judged}, hidden but really visible {hidden}, visible "
                  f"but really hidden {visible}, careful hiding on in {on} of {frames} frames", flush=True)
        if "_BLUR=log" in extra or "CINEMATIC=log" in extra:
            for line in sh(f"grep -h -E 'gow2 motion blur|gow2 cinematic' {F}/logs/stdio.txt {log} | head -30").splitlines():
                print("   ", line.strip()[:160], flush=True)
finally:
    end_game()
    print(tool(R / "tools/gow2_config.py", "restore-thor")[-60:].strip(), flush=True)
    sh(f"rm -f {F}/en_args.txt; rm -rf {TMP_CKPT}")
    if "user.en-owner" in sh(f"ls {F}"):
        sh(f"rm -rf {F}/user")
        print(sh(f"mv {F}/user.en-owner {F}/user && echo saves-restored").strip(), flush=True)
    for d in FRESH:
        print(sh(f"rm -rf {F}/{d} && echo removed-new-{d}").strip(), flush=True)
    if OUT.exists() and any(OUT.iterdir()):
        import shutil
        shutil.move(str(OUT), str(FINAL))
        print("recordings in", FINAL, flush=True)
    elif OUT.exists():
        OUT.rmdir()
    print("== done, battery", level(), "| game running:", sh(f"pidof {PKG}:game").strip() or "none", flush=True)
