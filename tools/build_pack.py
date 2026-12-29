"""Build the game packs the Emergence app downloads and runs (owner-run, private output).

In the finished product the player installs one app, Emergence. A game's code reaches it as
signed "packs" that the app downloads, checks and loads from its own storage. This turns the
Android build into those packs:

  runtime   the SDK's libraries, SDL and the C++ runtime a game was built against
  driver    the Turnip graphics driver and its loader
  game      the game's own library; names the exact runtime and driver it needs

  build_pack.py [--key private/keys/pack-dev-private.pem] [--url-base URL] [--notes TEXT] [--games gow3,gowj]

Run tools/build_gow3_apk.py --turnip first: the packs are made from the libraries inside
out/Gow3-bringup.apk, so a pack and the APK of the same build hold the same bytes. Output, under out/packs/:
  <kind>-<id>-<build>.zip   files at the archive root, pack.json first
  <kind>-<id>-<build>.zip.sig   SHA256withECDSA over the whole archive (tools/packsign)
  index.json, index.json.sig    what the app reads to learn what is current
  previous/                     the set that was there before this run (one set kept)

A pack's build number is the first 12 hex digits of the SHA-256 over its files' hashes, read as
a number is not ordered, so "build" is the UTC time of this run (YYYYMMDDHHMM) and the content
hash goes into "content": two runs over the same libraries give the same content hash and the
app need not fetch again.

Nothing here is published or committed: a game pack contains code compiled from the owner's
game. The development key is made on first use (private/keys/, never deleted by any tool); the
key for real releases is the owner's to create and keep, passed with --key.
"""
import argparse
import hashlib
import json
import re
import subprocess
import sys
import time
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
APK = R / "out/Gow3-bringup.apk"
OUT = R / "out/packs"
HOST_API = 1
RUNTIME = ["libc++_shared.so", "libSDL3.so", "librexbase.so", "librexppc.so", "librexkernel.so", "librexapp.so",
           "librexxam.so", "librexxbdm.so", "librexfilesystem.so", "librexhid.so", "librexapu.so", "librexui.so",
           "librexgpu.so", "librexgpu-xenos-vulkan.so", "librexui-sdl3.so", "librexapu-sdl3.so", "librexhid-sdl3.so"]
DRIVER = ["libvulkan_freedreno.so", "libadrenotools.so", "libhook_impl.so", "libgsl_alloc_hook.so",
          "libmain_hook.so", "libfile_redirect_hook.so"]
# What the host loads itself, dependencies first; the last one holds the entry function. The
# engine opens the remaining runtime libraries by name from the same folder.
LOAD = ["libc++_shared.so", "libSDL3.so", "librexbase.so", "librexppc.so", "librexkernel.so", "librexapp.so",
        "librexxam.so", "librexxbdm.so"]
# The games a pack is made for, in the order of the index. The runtime and driver packs are
# shared: they come out of the Gears 3 bring-up APK, and every game pack names that exact
# runtime and driver. A game whose library is not in that APK is read from its own build tree
# ("file"); it must have been built from the same SDK sources (sdk/patches at the same series)
# with the same toolchain, or it will not load against the runtime pack. A game without a built
# library is left out.
# SDK 0050: the app draws its own unlock card over the game (owner, 2026-11-30), not the SDK's toast.
TOAST_OFF = "--en.env=EN_ACHIEVEMENT_TOAST=0"
# SDK 0061's wait budget is off until pipeline libraries are in (Thor, 2026-12-01, Gears 3 from an
# empty cache: 4 ms rescued 41 of 478 first-seen pipelines and cost 18 hitches over 100 ms against
# 10; a compile takes 10 to 80 ms there). To be re-measured together with the libraries.
BUDGET_OFF = "--gpu.vulkan.async_wait_budget_us=0"
# SDK 0065's save of the driver cache during play is off (owner, 2026-12-01: cutscenes on the Thor
# felt slower with set 1632; the save fetches and writes the whole cache, hundreds of MB for a
# whole game, and was only measured with a 16 MB one). The save before End session stays.
SAVE_OFF = "--gpu.vulkan.driver_cache_save_seconds=0"
# SDK 0073's console sample positions for guest 2x MSAA (the real fix for the Gears 1/2 black
# triangles) are on for Gears 1 and Gears 2, which have the fault and were checked on the Thor
# (2026-12-01). Gears 3 and Judgment have not been checked with them and keep them off.
SLOC_OFF = "--gpu.vulkan.xenos_2x_sample_locations=false"
# SDK 0079's cutscene guarantee (no draw left out while a title says a cinematic is playing) is off
# in the packs until it has been measured on the Thor: on today's shader path every wait is a full
# compile. Tests pass --gpu.vulkan.async_cinematic_wait_ms=2000.
CINE_OFF = "--gpu.vulkan.async_cinematic_wait_ms=0"
# SDK 0034's moving of shared memory uploads ahead of the submission is off in the packs: it caused
# one-frame black bands (stretched triangles) in Gears 3's Act III chapter 1 cutscene, present with it
# on and gone with it off on the Thor (2026-12-02), and SDK 0084 did not remove them. Off costs no
# measurable frame rate on the Thor there (29.5 against 29.6 fps, same GPU load). Cutscenes first.
HOIST_OFF = "--gpu.vulkan.hoist_memory_uploads=false"
# SDK 0100: the pages a draw needed lately and the title has written since are uploaded at the start
# of the frame, so they do not end a render pass in the middle of it (hoisting stays off). On for
# Gears 2 and Gears 1 on their Thor runs with set 202612040727 (2026-12-04, unrecorded):
# Gears 2 Desperation 326 -> 62 passes a frame, 28.0 -> 29.3 fps, frames over 50 ms 153 -> 27;
# hospital courtyard 196 -> 54, worst minute 24.7 -> 26.3 fps; Gears 1 ch54 593 -> 60 passes roaming,
# 24.7 -> 26.9 fps (20.2 -> 22.4 standing); recorded scans without bands. Not measured for Gears 3
# (its passes end for other reasons on the PC). Judgment too (Thor, unrecorded, Convoy plaza:
# 23.3 -> 25.6 fps median, passes 416 -> 111, submit 19-20 -> 15-16 ms).
PRELOAD = "--en.env=EN_PRELOAD_UPLOADS=1"
# The driver's direct rendering mode for every pass (Turnip: TU_DEBUG=sysmem). With PRELOAD a frame
# has few, large render passes; the driver then picks its tiled mode for them, and its binning pass
# loses geometry in a column of bins in some frames (Gears 2, Leviathan close-up: the "slab"; the
# bytes uploaded were proven right, SDK 0108/0115). Thor, set 202612050031, that cutscene, recorded:
# PRELOAD + sysmem clean at 29.7 fps (GPU 85%, 90 C); PRELOAD + tiled without binning (nobin) clean at
# 28.7; PRELOAD with the driver's choice about 28 with the slab; no PRELOAD 28.0-28.2; tiled forced on
# the small passes 20.1. PRELOAD goes into a pack line only together with this.
SYSMEM = "--en.env=TU_DEBUG=sysmem"
# Gears 3's stalk cure (owner, 2026-12-07: "I think it packs it and we will go public and then work on
# finding 2fps somewhere"): sysmem plus Turnip's flush of its caches around every draw. Thor, set 1731,
# stalk-sprout fight from Continue, 240 s recorded and frame-scanned: black zigzags/wedges and the
# bright stretched shards gone on 2 of 2 runs, 26.5 / 27.1 fps against 28.7 without. Not cured by
# nolrz, EN_SHMEM_BARRIER=1/2, or a pass break at the depth prepass VS (black only). Heavy scenes not
# measured. To be replaced by the exact missing flush once found.
SYSMEM_FLUSHALL = "--en.env=TU_DEBUG=sysmem,flushall"
# The narrower replacement (owner, 2026-12-07: "0x1, smoother"): sysmem plus EN_TU_FLUSH=0x1, the release
# Turnip's mask ORed in at every flush point (tools/build_turnip.py, works without TU_DEBUG flags).
# Thor, set 2057 and later, stalk fight, recorded and frame-scanned: black geometry gone at about no fps
# cost; the bright one-frame shards remain (at least 1 in 12 min; flushall showed 0 in 16.5 min).
SYSMEM_FLUSH1 = [SYSMEM, "--en.env=EN_TU_FLUSH=0x1"]
# SDK 0101 (from the Gears 2 session): a render pass's area is the union of its draws' scissors, so the
# tile-based GPU loads and stores only the bins a pass can touch. On for Gears 2 on its Thor run with
# set 202612041608 (2026-12-04, unrecorded, hitch log off): Sinkhole 27.0 -> 28.0 fps, worst minute
# 21.3 -> 23.5, 40-55% of passes narrowed; hospital checkpoint 30 fps both ways. Not measured for
# the other games.
AREA = "--gpu.vulkan.render_area_from_scissor=true"
# SDK 0103, Gears 3: preload plus hold (a vertex or index page valid when the frame opened is not
# uploaded again during it). The candidate fix for the one-frame stray triangles the owner sees on
# live stalks and in new areas. Thor, set 202612041608, "Abandon Ship" (2026-12-04): picture clean,
# 30 fps with and without, 50 to 60 page requests a frame kept on the frame's copy. Whether the
# triangles are gone is for the owner's play to say: no test scene of ours shows them.
PRELOAD_HOLD = "--en.env=EN_PRELOAD_UPLOADS=2"
# The new shader path, on in all four packs (owner, 2026-12-03: "yep turn it on and let me know"):
# pipeline libraries, each game's early-shader hooks, the one-time bake of its whole-game list
# (the <TITLE>.early.list of its --shaders seed, packed with the stored shaders), the per-frame
# wait budget, the load-frame wait and the cutscene guarantee. It replaces BUDGET_OFF and CINE_OFF.
# optimize stays false: =true ran the Thor out of memory. First start after an update bakes once
# (Thor: Gears 3 about 2 min in all, Judgment 1.5, Gears 1 1.7, Gears 2 about 3.6).
def new_path(early_env):
    return ["--gpu.vulkan.pipeline_libraries=true", "--gpu.vulkan.pipeline_libraries_optimize=false",
            f"--en.env={early_env}=1", "--gpu.vulkan.async_wait_budget_us=4000",
            "--gpu.vulkan.async_wait_load_frame_ms=3000", "--gpu.vulkan.async_cinematic_wait_ms=2000",
            "--gpu.vulkan.early_shaders_bake=true"]


# SDK 0271: the settings a Mali needs (ARM's own driver), on every line. Without it the engine refuses such
# a chip; on any other driver it sets nothing (docs/MALI_RELEASE.md).
ARM = "--en.env=EN_ARM=1"
# SDK 0309: settings for one game, taken over on ARM's own driver only (name:value pairs). Gears 2 there
# paces every GPU wait of the title and takes finer steps after a late frame (0302).
ARM_MORE_GOW2 = "--en.env=EN_ARM_MORE=EN_PACE_ALL_WAITS:1,EN_LATE_BLANKS:1"
# SDK 0305, 0307, 0308, Gears 3 on every device: the preload hold (PRELOAD_HOLD) keeps a page only once the
# title has finished writing it. Cures the one-frame garbage of a first visit: 0 odd frames in two Odin and
# three Thor runs, 66 on the Odin without it (2026-12-26).
HOLD_WHOLE = "--en.env=EN_HOLD_WHOLE=1"


# A game library that must be exactly this file: the build tree of that game holds another one. Gears 1's is
# the 0.7.3 library plus commit 2fabf5a (40 and 60 keep the console's timing; docs/GOW1_NOTES.md). A library
# given with --libs is taken as it is, and said so.
PINNED = {"gow1": "2596a18fe8748d9e72e2f8e9e243e3cca8e2ec12b6def47570bc89189c2794c3"}


# Each game's maturity, written into its pack as "stage" and shown by the launcher on the game's card:
# "experimental" (chip "Experimental build"), "preview" (chip "Preview") or "release" (no chip). Owner,
# 2026-12-06: the label changes game by game with a game update. Moving a game up is the owner's call; --stage
# overrides for one set. Part of the content hash, so a change reaches devices like any other pack change.
STAGES = {"gow1": "experimental", "gow2": "experimental", "gow3": "experimental", "gowj": "experimental"}

GAMES = [
    # EN_GOW3_OCCLUSION_PRIMS=auto (2026-12-03): objects are not hidden by late occlusion answers
    # while the frame rate holds (the owner's pop-in). Thor, roaming, answers "hidden" for objects
    # really visible: chapter 20 5,354 -> 33 in 150 s at 29.9 fps, chapter 1 3,588 -> 224 at 29.5.
    {"id": "gow3", "library": "libgow3.so", "title_id": "4D5308AB", "file": None,
     # SYSMEM (Gears 3 session, Thor, sets 0054/0232, 2026-12-05; cutscene check done): Homecoming
     # walking and turning 28.8 -> 29.8 fps, 84% -> 96% of the time at 28+, GPU 89% -> 78%; recorded
     # with and without, frame scan clean in both. Cutscenes recorded with it (chapter 1 opening,
     # Act III chapter 1 convoy with Cole's line): 29.8 / 29.1 fps, full frame scan clean. Whether it
     # also cures the one-frame stalk triangles is not shown (they did not appear in either run).
     "arguments": [TOAST_OFF, SAVE_OFF, HOIST_OFF, SLOC_OFF, PRELOAD_HOLD, *SYSMEM_FLUSH1,
                   "--en.env=EN_GOW3_OCCLUSION_PRIMS=auto",
                   # Not here any more: EN_PASS_BREAK_AFTER_VONLY=1 (packed in sets 0350/0352 as the stalk-pod
                   # cure). The full frame scan of the 10-minute run showed ~6 one-frame stalk smears in 650 s
                   # with it (2 in 450 s without), so no cure; owner, 2026-12-06: "Yes, take it out".
                   *new_path("EN_GOW3_EARLY_SHADERS"), ARM, HOLD_WHOLE]},
    # PRELOAD + SYSMEM (Judgment session, Thor, set 202612050651, 2026-12-05): Convoy plaza standing,
    # GPU-bound, 23.5 -> 25.2 fps, passes 473 -> 104 and uploads 585 -> 17 a frame, 0 pages written
    # without notice; title cinematic to the plaza recorded with both, frame scan clean.
    # EN_DIRECT_RESOLVE + EN_DIRECT_RESOLVE_SEVERAL (SDK 0124-0131; Judgment session, Thor, set
    # 202612050846, 2026-12-05): plaza 25.0 -> 26.0 fps, textures loaded 10.8 -> 3.4 Mpx a frame, 91%
    # of resolved pixels direct; title cinematic recorded with both, frame scan matches the run without.
    {"id": "gowj", "library": "libgowj.so", "title_id": "4D530A26", "file": R / "build/gowj-android/libgowj.so",
     "arguments": [TOAST_OFF, SAVE_OFF, HOIST_OFF, SLOC_OFF, PRELOAD, SYSMEM, "--en.env=EN_DIRECT_RESOLVE=1",
                   "--en.env=EN_DIRECT_RESOLVE_SEVERAL=1", *new_path("EN_GOWJ_EARLY_SHADERS"), ARM]},
    {"id": "gow2", "library": "libgow2.so", "title_id": "4D53082D", "file": R / "build/gow2-android/libgow2.so",
     # The sample positions are on for Gears 2 (Thor, set 2125, 2026-12-01: Hospital and
     # Leviathan close-ups clean, 30 fps).
     # AREA: Gears 2's recorded cutscene scans with it on (Intervention, Assault, Tai, Leviathan, Thor,
     # 2026-12-04) show nothing it causes; the Leviathan slab is there with it off as well.
     # EN_GOW2_OCCLUSION_PRIMS=auto (Gears 2 session, Thor, set 202612041930, 2026-12-04, unrecorded): it
     # starts hiding and tries "hide nothing" only when the 30 fps cap has held for 2 s. Against the hold
     # rule: Sinkhole 26.9 fps (27.2) with 664 wrong "hidden" answers (946); hospital 29.6 (29.6) with
     # 152 (389); atrium balcony 28.1 (27.4) with 354 (840). It reduces the pop-in, it does not end it.
     # EN_TILE_MERGE=1 (SDK 0114; Gears 2 session, Thor, set 202612042140, 2026-12-04): the scene the
     # title draws once per screen tile is drawn once over all rows. Balcony (the owner's heaviest
     # spot), unrecorded, off -> on: 27.3 -> 29.1 fps, per minute 28.0/25.4/22.9 -> 29.2/27.9/29.7,
     # GPU busy 82% -> 76%; the occlusion auto never fell back to hiding (0 of 2,983 frames against
     # 2,058 of 2,514) and wrong "hidden" answers went 435 -> 2. Hospital opening cutscene recorded
     # with it on: 23 stills and the frame scan clean, 25.4/20.4 fps against 24.0/18.6 earlier.
     # PRELOAD + SYSMEM back on (Gears 2 session, Thor, set 202612050031, 2026-12-04, merge on, one run
     # each): hospital opening cutscene, unrecorded, its two minutes 25.8 / 20.6 -> 28.0 / 24.8 fps, passes
     # 925-992 -> 114-128 a frame, uploads 1,116-1,198 -> 40-45, median frame 49.6-50.0 -> 33.9-34.6 ms;
     # balcony 29.2 -> 29.5 fps (sysmem alone 29.2), nothing slower. Recorded with both: Leviathan (the
     # slab shot), hospital opening and Tai, stills and frame scans clean. Sinkhole not run in this mode.
     # EN_DIRECT_RESOLVE + EN_SKIP_NULL_DRAWS (SDK 0124/0125/0128; Gears 2 session, Thor, set
     # 202612050551, 2026-12-05): hospital opening cutscene minutes 28.1 / 24.6 -> 28.9 / 26.1 fps,
     # textures loaded 17.6 -> 7.4 Mpx a frame; recorded with both on: hospital opening (23 stills)
     # and Tai (12 stills, 30.0 fps), frame scans flag nothing new.
     # EN_GOW2_OCCLUSION_MAX_AGE_MS=150 (same slot, unrecorded, one run each): with hiding forced on
     # at the balcony, wrong "hidden" answers 716 -> 184 in a 90 s roam at 29.8 -> 29.7 fps; as packed
     # (auto) 27 -> 2 at 29.6 fps. Not yet run in a heavy firefight.
     # Direct resolve and the null-draw skip were held back (2026-12-05) after the owner's black bar
     # from Marcus to the screen edge at Landown; back on: Gears 2's recorded Thor runs (set 1134) show
     # the bar with both off as well (and with pipeline libraries off, preload off, the vertex-fetch
     # pad), at about the same rate, so neither causes it.
     # EN_SKIP_DEPTH_ONLY_OVER=10000 (SDK 0149; Gears 2 session, Thor, sets 2041/2049, 2026-12-05): the
     # owner's black bar from Marcus to the screen edge comes from the depth-only prepass; leaving out
     # its big depth-only draws (over 10,000 indices, 5-15 a frame, scene depth only) gives 0 bar frames
     # in three Landown runs (packed 44-81 in every run that day), 29.5 fps, GPU 75% against 72%;
     # Sinkhole walk 28.4 fps (packed 28.6); hospital opening recorded, full-rate frame scan clean.
     # The colour pass draws those meshes again with its own depth test. Cause still open.
     "arguments": [TOAST_OFF, SAVE_OFF, HOIST_OFF, PRELOAD, SYSMEM, AREA, "--en.env=EN_GOW2_OCCLUSION_PRIMS=auto",
                   "--en.env=EN_TILE_MERGE=1", "--en.env=EN_DIRECT_RESOLVE=1", "--en.env=EN_SKIP_NULL_DRAWS=1",
                   # EN_SKIP_DEPTH_ONLY_OVER=-1 + EN_PASS_BREAK_AFTER_VONLY=1 (SDK 0164; Gears 2 session,
                   # Thor, set 1940, 2026-12-06; owner: "Yes, pack it"): the bar is Turnip state left in
                   # the render pass after a vertex-only skinned depth draw with dynamic constants; ending
                   # the pass after such draws cures it with the full prepass back. Landown 0 of 2,732 bar
                   # frames at 29.5 fps (no cure: 74 of 2,735); Sinkhole walk 27.2 fps, heavy minutes
                   # 25.0 / 24.5 / 25.5; hospital opening and map 7 recorded: no bar, no black shapes.
                   "--en.env=EN_GOW2_OCCLUSION_MAX_AGE_MS=150", "--en.env=EN_SKIP_DEPTH_ONLY_OVER=-1",
                   "--en.env=EN_PASS_BREAK_AFTER_VONLY=1",
                   # EN_GOW2_OCCLUSION_AGE_ALWAYS=1 (Gears 2 session, Thor, set 0054, 2026-12-05; owner:
                   # "Pack it"): the 150 ms age limit applies always, not only with frame-time headroom.
                   # Sinkhole walk: wrong "hidden" 324 -> 22, fps 28.4 -> 26.9, heavy minutes 27.2-28.0 ->
                   # 24.6-24.8 (GPU-bound, 90-99%); elsewhere 29.3-29.8 either way.
                   "--en.env=EN_GOW2_OCCLUSION_AGE_ALWAYS=1",
                   *new_path("EN_GOW2_EARLY_SHADERS"), ARM, ARM_MORE_GOW2]},
    # Gears 3's library holds motion blur off everywhere by default, cutscenes included (owner,
    # 2026-12-04); EN_GOW3_MOTION_BLUR=cutscenes gives the cutscenes their blur back (the
    # launcher's optional "Cinematic motion blur"). Not on this line: the default is in the library.
    # The sample positions are on for Gears 1 too (Thor, 2026-12-01: Dom's back and the faces
    # clean, frame times as before), and with them its two stopgaps are gone: depth_2x_centre
    # (SDK 0041) and depth_test_only_slope_percent=50 (SDK 0056).
    # EN_GOW1_OCCLUSION=object (owner approved 2026-12-02, "Yes, turn it on"): per-object
    # occlusion, answering "visible" during cinematics. Thor on set 202612022354: ch54 58 -> 40 ms,
    # Kim's dark frames (ch39) gone, ch45/ch66/prologue cuts clean, Dom drawn at the door.
    {"id": "gow1", "library": "libgow1.so", "title_id": "4D5307D5", "file": R / "build/gow1-android/libgow1.so",
     # No apu.gain any more: SDK 0089 raised the stereo fold for every game (scale 0.9, LFE in),
     # which is about what Gears 1's gain 1.6 gave (0.586 x 1.6 = 0.94), plus the low end.
     # EN_GOW1_OCCLUSION_PRIMS=hold (owner, 2026-12-03, "sounds like yes?"): a late answer does not
     # hide an object seen in the last 3 s. Thor, set 202612040225, chapter 54: 19.8 fps standing
     # and 24.3 roaming (20.4 and 24.9 by object alone), answers "hidden" for visible objects
     # 919 -> 711, no artefacts in the frame scan.
     # PRIMS=careful (Gears 1 session, Thor, set 1940, 2026-12-06; owner: "Yes, pack it"): the owner's Act 1
     # pop-in after the prison was objects coming into view answered hidden from 1-2-frame-late results.
     # From his checkpoint: wrong hidden 259-736 -> 101 a minute at 30.0 fps; ch54 30.4 / 30.5 fps,
     # 198 -> 67; ch69 29.6 / 30.1, 980 -> 697; ch39 cutscenes unchanged.
     "arguments": ["--en.env=EN_GOW1_OCCLUSION=object", "--en.env=EN_GOW1_OCCLUSION_PRIMS=careful", TOAST_OFF,
                   # SDK 0058: Gears 1 ignores the system UI notification but pauses on a lost
                   # controller (PC, 2026-12-01: its own pause menu, the pad back cleanly).
                   # PRELOAD + SYSMEM (Gears 1 session, Thor, set 202612050031, 2026-12-04, merge on):
                   # chapter 54, unrecorded, standing / roaming, as packed -> with both: 25.3 / 28.5 ->
                   # 29.9 / 30.2 fps, p95 51 / 46 -> 39 / 36 ms, frames over 50 ms 57 / 37 -> 3 / 5, submit
                   # 21.1 / 11.7 -> 4.4 / 3.1 ms, passes 803 / 628 -> 51 / 54, uploads 750-807 -> 22-25 a
                   # frame. Chapter 39 recorded with both (opening cutscene, walk, resonator cutscene):
                   # 30.3 / 29.2 fps, frame scan without slab, band or missing piece.
                   "--en.env=EN_PADS_OFF_WHEN_HIDDEN=1", SAVE_OFF, HOIST_OFF, PRELOAD, SYSMEM,
                   # EN_TILE_MERGE=1 (SDK 0114; Gears 1 session, Thor, set 202612042337, 2026-12-04):
                   # Gears 1 draws its scene once per screen tile like Gears 2. Chapter 54, unrecorded,
                   # standing / roaming, off -> on: 21.5 / 26.5 -> 25.5 / 30.2 fps, p95 64 / 56 -> 52 / 36 ms,
                   # frames over 50 ms 274 / 147 -> 74 / 5, submit 25.1 / 18.8 -> 21.0 / 7.5 ms, GPU busy
                   # 99% -> 85-87% roaming. Chapter 39 recorded with it on (both cutscenes): frame scan
                   # as without it, faces and armour fine, no seam. EN_REPLAY_THREAD=1 on top gave
                   # nothing there (25.3 / 29.0 fps) and stays off.
                   "--en.env=EN_TILE_MERGE=1",
                   # EN_PASS_BREAK_AFTER_VONLY=1 (SDK 0164; Gears 1 session, Thor, set 0951, 2026-12-10):
                   # the owner's black wedge from Marcus's back (Gears 2's Lancer bar, same cause). Trial by
                   # Fire sandbags, 3 min recorded each: 12 wedge frames -> 0, 30.1 -> 30.0 fps, no frame over
                   # 100 ms once loaded (834-1,046 draws a 5 s window end their pass).
                   "--en.env=EN_PASS_BREAK_AFTER_VONLY=1",
                   # EN_GOW1_OCCLUSION_TAG=key (Gears 1 session, 2026-12-05): the keyed readers tag an
                   # object by its key alone, not key + pooled table entry (the game moves 90% of
                   # objects between entries, so they got another object's or an old answer; the
                   # owner's "black triangles" were this pop-in). Thor, chapter 54, set 0341: 30.4 /
                   # 30.5 fps (30.2 / 30.1), 1,351 draws a frame (3,550), wrong "hidden" 562 -> 198 a
                   # minute; Prison (ch37) recorded, set 0742: wrong "hidden" 549 -> 240 a minute,
                   # blinks 2-91 -> 0-5 per 5 s, the door sign no longer vanishes. No key shared by
                   # two objects in a frame (0 every window).
                   "--en.env=EN_GOW1_OCCLUSION_TAG=key",
                   # EN_ZPD_UNMARKED_ENDS=1 (SDK 0154, 2026-12-05): Gears 1 leaves the "finished"
                   # marker out of its end records (it times results by fences), so about every
                   # other frame its end events were taken for begins and ~40% of its query uses got
                   # no result. PC ch54: lost uses 6,000-9,000 per 5 s -> 0. Thor, set 2323: Prison
                   # wrong "hidden" 239 -> 142 a minute, judged results 9-15k -> 48k per 5 s, fps
                   # 30.5 / 30.1 unchanged, GPU busy 62-75%, Dom's one-frame vanish not seen (one
                   # run); ch54 30.5 / 30.5 fps, 0 frames over 50 ms. Gears 2, 3 and Judgment have
                   # no begins over an open query (PC counts), so it would be a no-op there.
                   "--en.env=EN_ZPD_UNMARKED_ENDS=1",
                   # EN_GOW1_OCCLUSION_MAX_AGE_MS=500 (Gears 1 session, Thor, set 0232, 2026-12-05;
                   # director approved): a "hidden" older than 500 ms answers visible. ch60 wrong
                   # "hidden" 1,984 -> 1,310 a minute, none from results over 300 ms, fps 30.0 / 29.6 ->
                   # 29.9 / 30.0, p95 35 ms; ch69 980 against 1,630, 30.1 / 29.2 fps. PC ch60: 1000 ms
                   # halves it, 300 ms cuts 90% but draws up to 10x more.
                   "--en.env=EN_GOW1_OCCLUSION_MAX_AGE_MS=500",
                   # EN_GOW1_OCCLUSION_HOLD_MS=10000 + RETURN_MS=100 (Gears 1 session, Thor, set 0057,
                   # 2026-12-06; owner: "Yes, pack it"): with careful, a seen object stays drawn 10 s and
                   # one back in view is drawn after a 100 ms gap. Wrong "hidden" a minute: Prison 102 -> 49,
                   # ch54 67 -> 30 at 30 fps; ch69 697 -> 534 at about 29 fps.
                   "--en.env=EN_GOW1_OCCLUSION_HOLD_MS=10000", "--en.env=EN_GOW1_OCCLUSION_RETURN_MS=100",
                   # EN_GOW1_OCCLUSION_PAIR_VISIBLE=1 (Gears 1 session, Thor, set 0352, 2026-12-06; owner: "yes
                   # try it"): the second occlusion reader (0x824A879C) never hides. Wrong "hidden" a minute:
                   # ch69 534 -> 299, Prison 49 -> 45, same fps.
                   "--en.env=EN_GOW1_OCCLUSION_PAIR_VISIBLE=1",
                   # EN_GOW1_OCCLUSION_CAREFUL_AGE_MS=40 (Gears 1 session, 2026-12-07; owner: "Sure, pack it
                   # and test it and let me know"): wrong "hidden" a minute Prison 45 -> 21, ch69 312 -> 237,
                   # about 0.6 fps.
                   "--en.env=EN_GOW1_OCCLUSION_CAREFUL_AGE_MS=40",
                   # EN_DEPTH_AFTER_SHADED_BREAK=1 (SDK 0180; Gears 1 session, Thor, 2026-12-07; owner,
                   # watching ch39: "yep looks considerably better!! pack it"): a depth-only draw after a
                   # shaded one in an open pass starts a new pass. Kim's dark frames 6-11 -> 0 over 3
                   # runs, about 93 passes a frame against 85, ch54/ch69 unchanged.
                   "--en.env=EN_DEPTH_AFTER_SHADED_BREAK=1",
                   *new_path("EN_GOW1_EARLY_SHADERS"), ARM]},
]


def sha256(path):
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def library(apk, name):
    try:
        return apk.read("lib/arm64-v8a/" + name)
    except KeyError:
        raise SystemExit(f"{name} is not in {APK.name}; run tools/build_gow3_apk.py --turnip first")


def open_set(folder):
    """The packs of an earlier set by (kind, id), each file checked against its own pack.json."""
    packs = {}
    for path in sorted(Path(folder).glob("*.zip")):
        z = zipfile.ZipFile(path)
        m = json.loads(z.read("pack.json"))
        for f in m["files"]:
            if hashlib.sha256(z.read(f["path"])).hexdigest() != f["sha256"]:
                raise SystemExit(f"{path.name}: {f['path']} is not the file its pack.json names")
        if (m["kind"], m["id"]) in packs:
            raise SystemExit(f"{folder} holds two packs for {m['kind']} {m['id']}")
        packs[(m["kind"], m["id"])] = {f["path"]: zipfile.Path(z, f["path"]) for f in m["files"]}
    return packs


def java(*args):
    jdk = env.load()["jdk"] / "bin/java.exe"
    done = subprocess.run([str(jdk), env.java_tmp_flag(), str(R / "tools/packsign/PackSign.java"), *map(str, args)],
                          capture_output=True, text=True, cwd=R, creationflags=subprocess.CREATE_NO_WINDOW)
    if done.returncode:
        raise SystemExit(f"PackSign {args[0]} failed: {done.stdout}{done.stderr}")
    return done.stdout.strip()


# Manifest fields left out of "own": bookkeeping that changes with every run, the files (hashed one by one
# instead), and "requires", so a game whose own files and settings are unchanged keeps its "own" when only
# the runtime or driver it names is new. The launcher computes the same value from an installed pack.json
# (Packs.own in frontend/) and then fetches only the new runtime. Keep the two recipes identical.
OWN_SKIP = {"format", "version", "build", "content", "own", "notes", "requires", "files"}


def _canon(v):
    if v is None:
        return "null"
    if isinstance(v, bool):
        return "true" if v else "false"
    if isinstance(v, (int, float)):
        return str(v)
    if isinstance(v, str):
        return f"s{len(v)}:{v}"
    if isinstance(v, list):
        return "[" + ",".join(_canon(x) for x in v) + "]"
    if isinstance(v, dict):
        return "{" + ",".join(f"{k}:{_canon(v[k])}" for k in sorted(v)) + "}"
    raise SystemExit(f"pack.json value of unexpected type: {type(v).__name__}")


def own_hash(manifest):
    text = "".join(f"{f['path']}\n{f['sha256']}\n" for f in manifest["files"])
    text += "".join(f"{k}={_canon(manifest[k])}\n" for k in sorted(manifest) if k not in OWN_SKIP)
    return hashlib.sha256(text.encode("utf-8")).hexdigest()[:16]


def make_pack(apk, kind, pack_id, names, build, extra, key, from_files=None):
    files = []
    data = {name: (from_files[name].read_bytes() if from_files and name in from_files else library(apk, name))
            for name in names}
    for name in names:
        files.append({"path": name, "size": len(data[name]), "sha256": hashlib.sha256(data[name]).hexdigest()})
    # "content" covers everything that changes what the pack does: its files and the manifest
    # fields the host acts on (start options, entry, load order, driver, what it requires by
    # content). Not the build number, the version date or the notes, which change with every run.
    behaviour = {k: v for k, v in extra.items() if k not in ("notes", "requires")}
    behaviour["requires"] = [{k: r[k] for k in ("kind", "id", "content")} for r in extra.get("requires", [])]
    content = hashlib.sha256(("".join(f["path"] + f["sha256"] for f in files)
                              + json.dumps(behaviour, sort_keys=True)).encode()).hexdigest()[:16]
    manifest = {"format": 1, "kind": kind, "id": pack_id, "version": time.strftime("%Y.%m.%d", time.gmtime()),
                "build": build, "content": content, "host_api": HOST_API, "abi": "arm64-v8a", "files": files}
    manifest.update(extra)
    manifest["own"] = own_hash(json.loads(json.dumps(manifest)))   # hashed as the launcher reads it back
    archive = OUT / f"{kind}-{pack_id}-{build}.zip"
    with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        z.writestr("pack.json", json.dumps(manifest, indent=1))
        for name in names:
            z.writestr(name, data[name])
    java("sign", key, archive)
    return manifest, archive


NOTICE_HOSTS = ("www.youtube.com", "youtube.com", "youtu.be", "oxideshift.com", "www.oxideshift.com", "github.com")
NOTICE_LANGS = ("en", "es", "pt", "fr", "pl", "ru", "ko", "zh")


NEWS_MOST = 320


def launcher_news(text):
    """The words of the "update is out" box, as fields of the index's launcher entry (owner, 2026-12-28: one template,
    never changed, nothing may run off a one-screen device).

    "news" is for launchers from code 44 on, whose box scrolls (NewsPanel.java). "notes" is what older ones read:
    their box is fixed and an Odin 3 (480 dp high) has no room in it for any words, so it stays empty for good.
    """
    text = " ".join(text.split())
    if len(text) > NEWS_MOST:
        raise SystemExit(f"--launcher-notes: {len(text)} characters, the update box takes {NEWS_MOST}. Two or three short sentences.")
    return {"notes": "", "news": text}


def check_notice(n):
    """A notice for the index, or SystemExit saying what the launcher would refuse (the same rules as Notice.from)."""
    def bad(why):
        raise SystemExit(f"tools/release/notice.json: {why}")
    if not re.fullmatch(r"[a-z0-9][a-z0-9._-]{0,40}", str(n.get("id", ""))):
        bad("id must be lower-case letters, digits, dots, dashes (41 at most)")
    m = re.fullmatch(r"https://([^/?#:]+)(/.*)?", str(n.get("url", "")))
    if not m or m.group(1) not in NOTICE_HOSTS:
        bad(f"url must be https on one of {', '.join(NOTICE_HOSTS)}")
    if n.get("until") and not re.fullmatch(r"\d{4}-\d{2}-\d{2}", n["until"]):
        bad("until must be a date, YYYY-MM-DD")
    for key, most, needed in (("eyebrow", 48, False), ("title", 64, True), ("text", 260, False), ("button", 32, True)):
        v = n.get(key, "")
        texts = v if isinstance(v, dict) else {"en": v}
        if needed and not str(texts.get("en", "")).strip():
            bad(f"{key} needs English text")
        for lang, s in texts.items():
            if lang not in NOTICE_LANGS:
                bad(f"{key}: {lang} is not a language the launcher has")
            if not isinstance(s, str) or len(s.strip()) > most:
                bad(f"{key} ({lang}) is longer than {most} characters")
    extra = set(n) - {"id", "url", "until", "eyebrow", "title", "text", "button"}
    if extra:
        bad(f"unknown field {sorted(extra)[0]}")
    return n


def main():
    global OUT
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--key", default=str(R / "private/keys/pack-dev-private.pem"))
    ap.add_argument("--url-base", default="", help="address the archives will be fetched from (ends with /)")
    ap.add_argument("--notes", default="")
    ap.add_argument("--preload", default="", help="game=0|1|2 pairs, comma separated: set EN_PRELOAD_UPLOADS for that game's "
                    "pack in this set (0 = leave it out) whatever its line says; for packing a variant to test")
    ap.add_argument("--libs", default="", help="game=<library file> pairs, comma separated: pack that file instead of the build output")
    ap.add_argument("--games", default="", help="game ids to make packs for, comma separated (default: every built game)")
    ap.add_argument("--shaders", default="",
                    help="shader lists to put in game packs, id=recording comma separated (recordings under "
                         "private/work/<id>-shaders/; the host adds what the device lacks before the game starts)")
    ap.add_argument("--from-set", default="", help="folder of an earlier set: take the runtime, the driver, the game libraries "
                    "and the shader files from its packs, byte for byte; only the lines, stages and notes are today's")
    ap.add_argument("--out", default="", help="folder under out/ for this set, which must not exist yet (default: out/packs)")
    ap.add_argument("--launcher-apk", default="", help="the release launcher APK; the index then names it, and older launchers "
                    "offer it (version from frontend/AndroidManifest.xml)")
    ap.add_argument("--launcher-url", default="", help="where players download that APK (the GitHub release asset address)")
    ap.add_argument("--launcher-notes", default="", help="one or two short sentences on what is new, shown in the update prompt")
    ap.add_argument("--stage", default="", help="game=experimental|preview|release pairs, comma separated: the maturity "
                    "label for that game's pack in this set, whatever STAGES says")
    args = ap.parse_args()
    for game_id, stage in (x.split("=", 1) for x in args.stage.split(",") if x):
        if stage not in ("experimental", "preview", "release") or game_id not in STAGES:
            raise SystemExit(f"--stage {game_id}={stage}: unknown game or stage")
        STAGES[game_id] = stage
        print(f"{game_id}: stage {stage}")
    if bool(args.launcher_apk) != bool(args.launcher_url):
        raise SystemExit("--launcher-apk and --launcher-url go together")
    if args.launcher_url and not args.launcher_url.startswith("https://"):
        raise SystemExit("--launcher-url must be an https address")
    if args.out:
        OUT = R / "out" / args.out
        if OUT.parent != R / "out" or OUT.exists():
            raise SystemExit(f"--out {args.out}: give a new folder name; {OUT} must not exist")
    if args.from_set and (args.shaders or args.libs):
        raise SystemExit("--from-set already names every file; leave --shaders and --libs out")
    earlier = open_set(args.from_set) if args.from_set else {}
    if earlier and (sorted(earlier.get(("runtime", "rexglue"), ())) != sorted(RUNTIME)
                    or sorted(earlier.get(("driver", "turnip"), ())) != sorted(DRIVER)):
        raise SystemExit(f"{args.from_set}: its runtime or driver pack does not hold the files this tool packs")
    shader_lists = dict(x.split("=", 1) for x in args.shaders.split(",") if x)
    # --libs gow2=<file>: pack this library instead of the game's build output, for when a session's
    # newest build is not ready to ship (2026-12-04: Gears 2 had an uncommitted change built).
    for game_id, mode in (x.split("=", 1) for x in args.preload.split(",") if x):
        for g in GAMES:
            if g["id"] == game_id:
                g["arguments"] = [a for a in g["arguments"] if "EN_PRELOAD_UPLOADS" not in a]
                if mode != "0":
                    g["arguments"].insert(0, f"--en.env=EN_PRELOAD_UPLOADS={mode}")
                print(f"{game_id}: EN_PRELOAD_UPLOADS " + ("left out" if mode == "0" else "= " + mode))
    for game_id, path in (x.split("=", 1) for x in args.libs.split(",") if x):
        for g in GAMES:
            if g["id"] == game_id:
                g["file"] = Path(path)
                g["given"] = True
                print(f"{game_id}: library taken from {path}")
    # Before anything is written: a pinned game with another library stops the run.
    wanted = [x for x in args.games.split(",") if x]
    for g in GAMES:
        pin = PINNED.get(g["id"])
        if not pin or (wanted and g["id"] not in wanted):
            continue
        f = earlier.get(("game", g["id"]), {}).get(g["library"]) if earlier else g["file"]
        if f is None or not f.is_file():
            continue
        have = hashlib.sha256(f.read_bytes()).hexdigest()
        if have != pin and g.get("given"):
            print(f"{g['id']}: NOTE: the given library {have[:8]} is not the pinned one ({pin[:8]})")
        elif have != pin:
            raise SystemExit(f"{g['id']}: {f} is {have[:8]}, not the library to ship ({pin[:8]}). "
                             f"Give the right file with --libs {g['id']}=<file>, or a set that has it with --from-set.")
    key = Path(args.key)
    only = [x for x in args.games.split(",") if x]
    public = key.with_name(key.name.replace("private", "public"))
    if not key.is_file():
        if key != R / "private/keys/pack-dev-private.pem":
            raise SystemExit(f"{key} does not exist")
        key.parent.mkdir(parents=True, exist_ok=True)
        print(java("keygen", key, public), "(development key, private/keys/)")
    if key == R / "private/keys/pack-dev-private.pem":
        # The name the launcher's debug build copies its key from.
        (key.parent / "packs-dev.pub.pem").write_bytes(public.read_bytes())
    OUT.mkdir(parents=True, exist_ok=True)
    # The current set moves to out/packs/previous/ (replacing the one there), so a set that is
    # queued for the device does not vanish when a new one is built. Two sets at most: they are
    # large and private.
    previous = OUT / "previous"
    current = [old for old in OUT.glob("*") if old.is_file()]
    if current:
        if previous.is_dir():
            for old in previous.glob("*"):
                if old.is_file():
                    old.unlink()
        previous.mkdir(exist_ok=True)
        for old in current:
            old.replace(previous / old.name)
        print(f"previous set kept in {previous}")
    if not earlier and not APK.is_file():
        raise SystemExit(f"{APK} is missing; run tools/build_gow3_apk.py --turnip first")
    apk = None if earlier else zipfile.ZipFile(APK)
    build = int(time.strftime("%Y%m%d%H%M", time.gmtime()))
    runtime, runtime_zip = make_pack(apk, "runtime", "rexglue", RUNTIME, build, {}, key,
                                     from_files=earlier.get(("runtime", "rexglue")))
    driver, driver_zip = make_pack(apk, "driver", "turnip", DRIVER, build,
                                   {"driver": {"dir": ".", "hook_dir": ".", "library": "libvulkan_freedreno.so"}}, key,
                                   from_files=earlier.get(("driver", "turnip")))
    made = [(runtime, runtime_zip), (driver, driver_zip)]
    for g in GAMES:
        if only and g["id"] not in only:
            continue
        if earlier and ("game", g["id"]) not in earlier:
            print(f"{g['id']}: not in {args.from_set}, no pack")
            continue
        if not earlier and g["file"] is not None and not g["file"].is_file():
            print(f"{g['id']}: {g['file']} is not built, no pack")
            continue
        names = [g["library"]]
        sources = {} if g["file"] is None else {g["library"]: g["file"]}
        if earlier:
            sources = earlier[("game", g["id"])]
            names = list(sources)
            if names[0] != g["library"]:
                raise SystemExit(f"{args.from_set}: {g['id']}'s first file is {names[0]}, not {g['library']}")
        if g["id"] in shader_lists:
            folder = R / f"private/work/{g['id']}-shaders" / shader_lists[g["id"]]
            for name in (f"{g['title_id']}.xsh", f"{g['title_id']}.fbo.vk.xpso"):
                if not (folder / name).is_file():
                    raise SystemExit(f"{folder / name} is missing")
                names.append(f"shaders/{name}")
                sources[f"shaders/{name}"] = folder / name
            # The whole-game shader list for the one-time bake (SDK 0081), when the seed folder has one. The host
            # copies it into shareable/ (ShaderSeed.copyEarlyList); the engine only reads it once the bake is on.
            early = f"{g['title_id']}.early.list"
            if (folder / early).is_file():
                names.append(f"shaders/{early}")
                sources[f"shaders/{early}"] = folder / early
            else:
                print(f"{g['id']}: no {early} in {folder.name}; this pack carries no whole-game list")
        made.append(make_pack(
            apk, "game", g["id"], names, build,
            {"title_id": g["title_id"], "entry": "en_title_main", "load": LOAD + [g["library"]],
             "requires": [{"kind": "runtime", "id": "rexglue", "build": runtime["build"], "content": runtime["content"]},
                          {"kind": "driver", "id": "turnip", "build": driver["build"], "content": driver["content"]}],
             "arguments": ["--app.root=${files}", "--title.game_root=${game_root}/game",
                           "--title.update_root=${game_root}/update", "--app.cache_root=${cache}"]
                          + g.get("arguments", []),
             "stage": STAGES.get(g["id"], "experimental"),
             "notes": args.notes}, key, from_files=sources or None))
    index = {"format": 1, "generated": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), "packs": []}
    if args.launcher_apk:
        # The launcher entry: older launchers compare versionCode with their own and offer this APK (SelfUpdate checks
        # the SHA-256 and that it is signed with the same key before Android sees it).
        launcher = Path(args.launcher_apk)
        m = re.search(r'android:versionCode="(\d+)"\s+android:versionName="([^"]+)"',
                      (R / "frontend/AndroidManifest.xml").read_text(encoding="utf-8"))
        if not m:
            raise SystemExit("frontend/AndroidManifest.xml has no versionCode/versionName")
        index["launcher"] = {"version": m.group(2), "versionCode": int(m.group(1)), "size": launcher.stat().st_size,
                             "sha256": sha256(launcher), "url": args.launcher_url, **launcher_news(args.launcher_notes)}
        print(f"launcher {m.group(2)} (code {m.group(1)}): {launcher.stat().st_size:,} bytes -> {args.launcher_url}")
    # Other people's drivers and our Hollow, offered in the launcher's driver list: the catalog goes into the
    # signed index whole, every field of every entry (recommended, ours, experimental among them), so what the
    # launcher offers is what was reviewed in tools/release/driver-catalog.json and nothing is added by hand.
    catalog = R / "tools/release/driver-catalog.json"
    if catalog.is_file():
        index["drivers"] = json.loads(catalog.read_text(encoding="utf-8"))["drivers"]
        print(f"drivers: {len(index['drivers'])} offered, from {catalog.name}")
    # News from the project, shown once in the launcher (Notice.java): tools/release/notice.json goes into the signed
    # index whole. No file, no notice. Checked here by the launcher's own rules, so a notice it would drop without a
    # word stops the build instead.
    notice = R / "tools/release/notice.json"
    if notice.is_file():
        index["notice"] = check_notice(json.loads(notice.read_text(encoding="utf-8")))
        print(f"notice: {index['notice']['id']} -> {index['notice']['url']}")
    for manifest, archive in made:
        entry = {k: manifest[k] for k in ("kind", "id", "version", "build", "content", "own", "host_api")}
        entry.update(size=archive.stat().st_size, sha256=sha256(archive), url=args.url_base + archive.name,
                     unpacked=sum(f["size"] for f in manifest["files"]), requires=manifest.get("requires", []),
                     notes=manifest.get("notes", ""))
        # Room for the download, the unpacked files and the previous version kept for rollback.
        entry["min_free_bytes"] = entry["size"] + 2 * entry["unpacked"]
        index["packs"].append(entry)
        print(f"{archive.name}: {archive.stat().st_size:,} bytes ({entry['unpacked']:,} unpacked), content {manifest['content']}")
    (OUT / "index.json").write_text(json.dumps(index, indent=1), encoding="utf-8")
    java("sign", key, OUT / "index.json")
    for f in sorted(OUT.glob("*")):
        if f.is_file() and not f.name.endswith(".sig"):
            print(" ", java("verify", public, f), f.name)
    print("PRIVATE output: the game pack contains code compiled from the owner's game. Not published.")
    print("public key for the app:", public)


if __name__ == "__main__":
    main()
