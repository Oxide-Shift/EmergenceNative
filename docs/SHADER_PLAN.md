# No pop-in in unseen rooms: the shader plan (started 2026-12-01)

Owner's goal: walking into a room nobody has played shows no pop-in, without anyone having to play through all four games to gather shaders. Lead: Gears 3 session (SDK holder). This file holds the plan, the measurements and the state of each milestone.

## Why pipeline libraries

A host pipeline is vertex shader variant × pixel shader variant × state. Today a pipeline is compiled as one unit, so a new combination of shaders the cache already knows costs a full compile (tens of ms on Turnip; the draw is left out meanwhile since SDK 0044, or waited for up to 4 ms since 0061). SDK 0046 showed the cost follows shaders, not pipelines (21% fewer pipelines, 4% faster cold start).

With VK_EXT_graphics_pipeline_library each shader variant is compiled once as a library and a pipeline is a link of four parts:

| Part | What it holds here | Key |
|---|---|---|
| Vertex input interface | topology and primitive restart only (the SDK fetches vertices in the shader) | 2 small fields; no shader code |
| Pre-rasterization | vertex shader (or tessellation/geometry stages), polygon mode, depth clamp, rasterizer discard, depth bias on/off | vertex shader + modification, those few bits |
| Fragment shader | pixel shader, sample shading | pixel shader + modification, sample shading and sample count |
| Fragment output | attachment formats, blend, sample count | render pass key and blend; no shader code |

What makes the split clean in this SDK (read from `pipeline_cache.cpp`, series 0001-0063):
- Dynamic rendering is on by default, so the two shader parts need no render pass.
- Since 0046 cull mode, front face, depth test/write/compare and stencil test/ops are dynamic; viewport, scissor, depth bias, blend constants and stencil masks were already.
- Descriptor sets are per stage (vertex textures and pixel textures in their own sets), so each shader part can be built against its own half of the layout (`VK_PIPELINE_LAYOUT_CREATE_INDEPENDENT_SETS_BIT_EXT`) and does not depend on the other shader's texture count.

A fast link has no cross-stage optimisation, so such a pipeline may run slower. The usual answer, which 0044's background creation already supports: draw with the fast link at once, build the optimised pipeline on the creation threads, swap when it is ready.

## Milestones

| M | What | Done when | State |
|---|---|---|---|
| M1 | Numbers from the Thor: SDK 0045's bench (`EN_GPL_BENCH`): full compile, the four parts, fast link, optimised link | Fast link time and the cost of the shader parts on Turnip are known; go/no-go | script ready (`tmp/gow3_budget_thor.py`), waiting for the Thor |
| M2 | Runtime library path behind `gpu.vulkan.pipeline_libraries`: shader parts cached per shader variant, fast link at the draw (inside 0061's budget), optimised pipeline in the background | PC and Thor: a new combination of known shaders is drawn in its first frame; frame rate with fast-linked pipelines measured | to do |
| M3 | PREPARING builds the shader parts for every shader in the masters (shader_harvest lists) instead of only the full pipelines seen | Cold start time and storage measured for all four games; any combination of harvested shaders links fast | to do |
| M4 | Shaders nobody has seen: the title's own shader creation at level load feeds the translator (hook CreateVertexShader/CreatePixelShader per game), so parts are compiled during loading | An unseen room with unseen materials shows no pop-in on the Thor | to verify first: do the games create shaders at load or lazily; can a vertex shader at creation be matched to its bound form |
| M5 | Every shader from the discs at PREPARING (owner approved): read the cooked packages' shader caches offline per game | The masters hold every shader on the disc | after M4's findings; needs the vertex shader binding per vertex declaration redone offline |

Sweeps and checkpoints continue as the supplement (new host variants of known shaders still compile on first sight).

### Cache saved during play (SDK 0065), Thor, set 202612011632, same chapter, libraries on, no optimized link, saving every 20 s

| Run | Start-up | Parts | Made / left out / linked at the draw | fps | Hitches |
|---|---|---|---|---|---|
| Empty cache | - | 390 vertex in 24.7 s, 565 pixel in 30.9 s (about 60 ms each) | 25 / 342 / 46 | 28.8 | 9 |
| Second start on that cache | 856 stored pipelines in 2.1 s | 429 vertex in 3.6 s, 620 pixel in 3.3 s (5 to 8 ms each) | 0 / 1 / 2 | 29.6 | 2 |

Twelve saves in the first run; the file grew to 16.3 MB (18.3 MB after the second start). So Turnip serves library parts from its cache file, at about a tenth of the cold cost.

The same day the owner reported slower cutscenes on the Thor with set 1632 (save every 60 s). Not measured: how long a save takes with a whole game's cache (hundreds of MB) and whether Turnip blocks pipeline creation meanwhile. Set 202612011648 turns the save during play off (pack argument); the save before End session stays. Before it returns: log each save's duration, measure at full size, save only in quiet moments, write the file off the creation threads.

### M3 and M4 on the Thor, 2026-12-01 midday: set 202612011731 (SDK 0001-0067), Gears 3 Act III chapter 1

M3, the full stored list (8,671 pipelines) on a copy of the game's cache folder, libraries on, no optimized link:

| | PREPARING | Parts | Driver cache file | Memory while playing (PSS) | Play |
|---|---|---|---|---|---|
| First start | 9.3 s translating + 93.4 s creating | 2,098 vertex (126 s of thread time), 6,841 pixel (378 s) | 290 MB -> 434 MB | 3.46 GB (native heap 2.0, graphics 0.9) | 29.7 fps, 0 hitches, 0 left out |
| Second start | 9.5 s + 9.7 s | from the cache (0.3 s of thread time) | 434 MB | 3.75 GB (native heap 2.0, graphics 1.15) | 29.6 fps, 0 hitches, 0 left out |

Held: 1,913 vertex and 6,605 pixel shader libraries. No memory baseline without libraries was taken in this run. Five error lines per log, not yet read (the PC shows two known "pixel shader not found" lines for the same list).

M4, empty cache, libraries on, Gears 3 hooks on (`EN_GOW3_EARLY_SHADERS=1`; their first run), one background library thread (0067):

| | Made | Left out | Linked at the draw | To the threads | fps | Hitches | Shader-compile long frames |
|---|---|---|---|---|---|---|---|
| Hooks off (morning, three runs) | 25 to 34 | 340 to 357 | 43 to 46 | about 670 | 28.7 to 28.8 | 8 to 13 | 8.5 s |
| Hooks on | 18 | 282 | 232 | 484 | 28.9 | 7 | 7.7 s |

2,372 vertex and 3,202 pixel shaders handed over, none unusable, no errors.

Judgment on the PC (Act III section 3, empty store, 5 min, 0067): linked at the draw 27 -> 179, to the threads 452 -> 317, no errors; warm second start 4 / 5. The library thread was saturated at start-up (1,377 pixel shaders handed over; 4.4 to 5.0 s of compiling per 5 s); of the pixel shaders created at boot 25% are drawn in the section, at its load 76%, while walking 99%. Hence 0068 (half of the creation threads, newest first).

### M4 through the afternoon of 2026-12-01: SDK 0068 to 0072

What limited the early path, in the order it was found (each from the log's own counts):
1. One background library thread (0067): saturated at start-up. 0068: half of the creation threads, newest first.
2. Translation on the command processor's thread, throttled to about one shader a frame, oldest first (Judgment: handed-over count rose by 27 a second while a section hands over 470 pixel shaders and draws them 2 to 10 s later). 0069/0070: newest first, bigger budgets under a backlog; still late at the bursts, because that thread is busy loading.
3. 0071: a thread of its own translates handed-over shaders the moment they arrive; libraries are kept by microcode hash and form.
4. Early libraries in another form than the draw asks for: the mask cut by the paired vertex shader (0070, 26 -> 6 on Judgment), the generated parameter (0072: the title passes its register; Judgment found it in the UE3 blob's program-info block, 410 of 410).

Judgment on the PC (Act III section 3, empty store, 5 min): linked at the draw / sent to the creation threads: 27 / 452 without early shaders; 179 / 317 (0067); 199 / 306 (0068); 185 / 214 (0069); 240 / 256 (0070).

Gears 3 on the PC (Act III chapter 1, empty cache, 2 min, 0071): hooks off 54 linked, 755 sent, 314 draws left out, 44 hitch lines; hooks on 636 linked, 135 sent, 5 left out, 6 hitch lines.

Gears 3 on the Thor, same chapter, empty cache, 150 s:

| | Left out | Linked at the draw | To the threads | Hitches >100 ms |
|---|---|---|---|---|
| No hooks | 340 to 357 | 43 to 46 | about 670 | 8 to 13 |
| Hooks, 0067 | 282 | 232 | 484 | 7 |
| Hooks, 0068 | 274 | 236 | 480 | 7 |
| Hooks, 0071 | 223 | 313 | 407 | 6 |

Later the same afternoon:
- Judgment on the PC with 0071 / 0072: linked 358 / sent 143, then 375 / 123; "another form" 14 -> 3 with the generated parameter passed; nothing over 50 ms while walking; the remaining misses are draws inside the loading frame itself.
- Gears 2's hooks (PC, hospital, empty cache): left out 89 -> 0, linked at the draw 6 -> 300, sent 327 -> 33; all 7,355 pixel shader blobs follow the same program-info rule.
- Gears 3 on the Thor, empty cache, 0072: left out 209 (444 without libraries in the same session), linked 317; misses: 263 not compiled in time, 72 in another form, 16 not translated yet.
- 0074 (a draw takes over the early thread's translation): the level's first frame on the PC, Gears 3, 366 ms -> 216 ms (281 shaders in 284 ms -> 137 ms); 905 translations taken over; with it the same run linked 651 to 692 pipelines at the draw and left out 2 to 3 draws, "another form" 1 to 2.
- The first Gears 3 gate run on the Thor was invalid: snapshot files pushed with adb into the app's folder could not be opened for writing, so the passes ran from an empty cache. Files for the game are now staged under /data/local/tmp, copied with cp and made group-writable, and the script checks that the snapshot was loaded (Judgment's gate confirmed that route works).

With 0071 the 359 pipelines not linked at their draw were, by pixel shader: 226 handed over in the right form but not compiled in time, 99 in another form (before 0072), 32 not translated yet, 2 never handed over. On the Thor the compile threads are the limit from an empty cache (about 77 s of library compiling in the 150 s, competing with the level's own pipelines); the PC compiles a library in a few ms. An empty cache is the worst case and not the owner's; the gate's "left out" runs are the measure from here.

## Shader variants: what stands between "known shaders" and "always a link" (2026-12-01)

Read from the translator and the draw path:

- A translation of a shader is keyed by its microcode and a "modification". Both modifications carry `interpolator_mask`, which today is (interpolators the vertex shader writes) AND (registers the pixel shader may read), and the SPIR-V translator numbers the locations by position in that mask. So a vertex shader is translated again for every pixel shader with another input count, and the other way round: the two parts of a pair are not independent, and a new pairing of known shaders can still need two compiles.
- Fix (next patch): with libraries on and a plain vertex shader (no tessellation, no geometry shader stage), locations are the interpolator's own index, the vertex shader always outputs everything it writes (its variant no longer depends on the pixel shader), and the pixel shader keeps reading zero for what the vertex shader does not write. A modification bit at the end of each struct marks such translations, so stored lists stay valid; stored descriptions are converted when loaded.
- The fragment part's key also held the sample count although it only matters with sample shading; to be dropped (one pixel shader part for 1x and 2x passes).
- Remaining pixel shader variants: param-gen position, early-Z hint (depends on alpha test/alpha to coverage state), float24 depth mode, centroid mask (MSAA state). Judgment's counts (PC store of a logging run, Act III s3, 410 pipelines with a known pixel shader): one translation per pixel shader hash for 324 of 325; generated parameter in 16 of 410 pipelines (all predicted by the blob's program-info block); depth_stencil_mode 1 in 238 and 0 in 89 of 327 pixel modifications; the one hash with three translations differed only in depth_stencil_mode (and once in centroid).

## M4 findings so far (Judgment, PC, Act III section 3)

- The game creates its shaders at load: about 420 right after boot, about 600 within 2 to 5 s of a section starting, then trickles of 2 to 175 while walking (streaming). Lead from creation to first pipeline: median 21 s, up to 126 s.
- Pixel shaders: the D3D setup never changes the copy; the GPU loads a tail of the blob (after the literal constants, at +64/+128/+192/+0). 303 of 320 drawn pixel shaders are found byte for byte as such a tail; the rest are system/movie shaders.
- Vertex shaders: same layout, but the fetch words are rewritten per vertex declaration when bound (one created shader, up to 5 drawn variants). The bind function is being located.
- Functions (Judgment / Gears 3 TU6): CreateVertexShader `sub_82BE3158` / `82B060B0`, CreatePixelShader `sub_82BE2F60` / `82B05DC8`; UE3 constructors `sub_82995B10` / `82974FD8` (vertex), `sub_82995CF8` / `829751C0` (pixel); bulk caller `sub_82410400` (Judgment).

## The gate: acceptance test before it is switched on for the owner (owner's request, 2026-12-01)

The A/B runs on one scene (Gears 3 Act III chapter 1) prove the mechanism. They do not show it works in general. Libraries, early shaders and the wait budget stay off in the packs until this passes.

**The case to reproduce** is the owner's: having played for a while (the cache knows what was seen), he walks into an area nobody has played. From an empty cache everything is new, which exaggerates; with the full harvested list nothing is new, which hides the problem. So each test area is run "left out": the stored list holds everything harvested except that area.
- The recordings under private/work/<game>-shaders are not per chapter: each is a snapshot of everything known at its date (checked 2026-12-01: Gears 3 has 24 from 11-28 to 11-30, Judgment 14). So "left out" means an earlier snapshot plus an area that was first harvested after it. Gears 3 examples: `seed-20261128b` (before the Horde/Beast, RAAM's Shadow and the owner's Act III sessions were added) with a RAAM's Shadow chapter or the owner's Act III route; Judgment: `seed-20261130` (PC sweep only) with the sections the owner played on the Thor later that day. Each game's session picks the snapshot and names the areas that are new against it; where no such pair exists, record the test area last and use the snapshot from before it.
- Start from that list on a copy of the cache folder, let PREPARING finish, load a checkpoint just before the area (the owner's checkpoint library, private/work/*-checkpoints) or use the sweep tools, and walk in.

**Areas**, at least four per game, chosen with each game's session: one outdoor, one indoor, one cutscene, one heavy fight; for Judgment additionally "one room over" within a section after several minutes of play (the owner's own words).

**Runs per area**, same route and length: (a) today's behaviour (libraries off, budget off); (b) libraries + early shaders + budget.

**Measures**, from the log and the sweep line:
- draws left out (pipelines not ready at their first draw), and for how many frames;
- pipelines linked at the draw against sent to the creation threads, and why not linked (vertex library, pixel library, both);
- hitches over 100 ms and the frame rate; shader-compile long frames;
- PREPARING time and memory with the full list (once per game), cache file size;
- the picture: screenshots of (a) and (b) at the same points, compared by eye for missing or wrong objects.

**Pass**, to be agreed with the owner once the first numbers exist; proposed: in every area (b) leaves out at most a fifth of what (a) leaves out, no area is worse than (a) in hitches or frame rate by more than the run-to-run spread, PREPARING is not more than a quarter longer, no picture differences, no errors in the log. Anything that fails is listed with the area, not averaged away.

**Order**: Gears 3 and Judgment first (their hooks exist), then Gears 1 and Gears 2 once their hooks are ported and their sessions confirm the layout offsets with a log run. All Thor time is booked through the director; the PC runs come first where the PC shows the same behaviour.

### First valid gate run: Judgment on the Thor, set 202612011928 (SDK 0001-0072)

Snapshot `pc-20261129`, five areas unseen against it, each run from a copy of the same primed folder. Judgment's session holds the full table and the logs (gowj_101 to gowj_115).

| Area | Draws left out, today's path with the 4 ms budget (a4) | With libraries + hooks + budget | Share | Worst hitch, today | With |
|---|---|---|---|---|---|
| Outdoor | 96 | 45 | 47% | 2.0 s | 1.1 s |
| Indoor | 111 | 35 | 32% | 2.5 s | 1.4 s |
| Cutscene | 137 | 44 | 32% | 3.0 s | 1.0 s |
| Heavy fight | 183 | 108 | 59% | 3.9 s | 1.8 s |
| One room over | 105 | 36 | 34% | 1.6 s | 0.9 s |

- One room over, per minute: today 1, 26, 56, 6, 8, 7, 1; with the new path 6, 26, 2, 2. The tail is nearly gone, the burst in the second minute is halved.
- Frame rate unchanged at 30, no errors, no shader missed by the hooks. Hitches over 100 ms (today / with): outdoor 6 / 6, indoor 5 / 6, cutscene 10 / 5, fight 10 / 16 (its worst halved), one room over 7 / 7; all the worst ones are at the load. PREPARING with the snapshot: 24.4 s for the first prime (today's path) and 16.4 s for the second (libraries), but the second ran with the driver's own cache already warm from the first, so that pair is not a like-for-like comparison. From the primed folder: 2.8 s (with) against 3.7 s (today).
- **It does not pass the proposed mark** (a fifth). The largest bucket of what is left is "handed over in the form asked for, not made in time": compile throughput on the Thor is the limit. "Another form" is 12 to 26 per area.
- Pictures not compared yet; the owner saw the sky and pillars go wrong in the outdoor run in today's mode. Judgment reruns it with a shot every 3 s in all three modes, on set 2125 (0074).
- Follow-up, SDK 0075: a part being compiled is not compiled again by a second thread (it waits), and all creation threads but one take early library work when no draw is waiting. PC, Gears 3: unchanged (2 left out, 11 waits). Thor effect to be measured in the next gate runs.
- Judgment's logs afterwards (sets 1928 and 2125): "libraries still to make" is 0 when a section loads, with spikes only on the burst itself (outdoor 59, one room over 113). So there is no backlog from the start-up; the draws left out belong to the section's own burst, handed over as its first frame is drawn. All logged "another form" lines are lone hand-overs whose paired form was not built in time. 0074 cut the shader time of that frame by a third (337 to 211 ms); the frame's length did not change because pipeline creation dominates it. Pictures: the owner's outdoor view was identical in all three modes on every 3 s shot; a screen recording follows.
- First Thor numbers for 0075 (Judgment, set 202612012158, outdoor only): 23 draws left out in b, against 42 on set 2125 and 45 on set 1928; 176 waits for a part another thread was compiling in that run and 498 in the libraries prime, so duplicate compiling was real on the device. Section-start frame 951 ms in b (pipelines 117, 3469 ms of thread time against 4912 and 5045 ms before) against 2105 ms in a. No errors.
- Answer to that, SDK 0076 (`gpu.vulkan.async_wait_load_frame_ms`, off by default): a frame that has translated 8 or more new shaders waits for pipelines still being created instead of leaving their draws out. PC, Gears 3, empty cache, 3000 ms: today's path 314 to 26 left out (1021 ms waited, longest frame 850 ms); with early shaders 2 to 1 (116 ms waited, longest frame 234 against 216 ms). Gate mode c = b plus this option; Thor numbers pending.
- The pass mark is the owner's to set; the figures were put to him through the director.

### Gears 3 on the Thor, set 202612012251 (SDK 0001-0076)

Snapshot `pc-20261128` (1,281 stored pipelines, loaded and checked), Act III chapter 1, 150 s a mode, all from copies of the same primed folder. Logs gow3_133 to gow3_138.

| Mode | Left out after waiting | Longest frame (the chapter's first) | fps | Hitches over 100 ms | Shader-compile long frames |
|---|---|---|---|---|---|
| a: today | not counted | 3583 ms (148 pipelines, 20.4 s of thread time) | 29.7 | 5 | 2 (0.6 s) |
| a4: today + 4 ms budget | 377 | 4450 ms | 29.1 | 3 | 16 (9.3 s) |
| b: libraries + hooks + budget | 127 (34%) | 1227 ms (212 pipelines, 5.2 s) | 29.3 | 2 | 15 (3.8 s) |
| c: b + load-frame wait 3 s | 101 (27%) | 1199 ms (139 pipelines, 0.9 s) | 29.2 | 5 | 15 (3.7 s) |

- Start-up with the stored list: 25.2 s today's path, 18.0 s with libraries (first time; 552 + 955 parts, 375 waits for a part another thread was compiling), 1.7 s for both afterwards. Primed folder 40 MB against 27 MB.
- The load-frame wait used 2.2 s in all and changed little here: what is left is spread over ordinary frames while walking ("in the form asked for, not made in time" 92, "another form" 29, "not translated yet" 11), not in the first frame. No shader was missed by the hooks; no errors.
- **What "left out" counts.** The figure comes from the wait budget's line, and the 4 ms budget is spent on the first miss of a frame, so it is close to the number of frames in which something was missing, not the number of objects: 101 is about 3.4 s of the 150 s, against 12.5 s on today's path. It says nothing on how long one object stays missing. SDK 0077 logs that (draws left out, frames shown with a draw missing or held back, and per late pipeline how long its draws were missing); the pass mark should be set on those figures.

### Judgment on the Thor with the load-frame wait, set 202612012251 (SDK 0001-0076)

Modes b and c in every area, a for outdoor and fight; moving, 90 s (one room over 240 s). The "today" column is a4 from the earlier sets 1928/2125, not rerun on this set. Left out is the old measure (about one miss a frame).

| Area | Today (a4, earlier sets) | b | c (b + load-frame wait 3 s) | c against today | Waited in load frames (c) | Longest frame a / b / c |
|---|---|---|---|---|---|---|
| Outdoor | 96 to 111 | 33 | 17 | 15 to 18% | 1281 ms | 1966 / 1059 / 1251 ms |
| Indoor | 111 | 42 | 22 | 20% | 1391 ms | (2450 on 1928) / 1320 / 616 ms |
| Cutscene | 137 | 32 | 22 | 16% | 981 ms | - / 855 / 1064 ms |
| Heavy fight | 183 | 138 | 64 | 35% | 2030 ms | 3721 / 1799 / 1882 ms |
| One room over | 105 | 42 | 25 | 24% | 901 ms | - / 900 / 982 ms |

- The wait moved pipeline work out of the first frame rather than lengthening it (outdoor: 992 ms of pipeline thread time in c's longest frame against 4173 ms in b's). 150 to 370 waits for a part another thread was compiling per run (0075). No errors.
- One room over, frames with new shaders: about a third have 8 or more, the rest 1 to 7 (counts of 1, 2 to 3 and 4 to 7 roughly equal; only frames over 34 ms are logged). The count of 8 misses most walking frames, so it became a setting (SDK 0080, `gpu.vulkan.async_wait_load_frame_shaders`); a rerun of one room over and the fight with 2 or 3 follows.
- The outdoor area on 0075 alone (set 2158, during the recording run) had 23 left out in b; on this set 33. Run-to-run spread of b is therefore around ten draws, which the pass mark has to allow for.

### The measure that counts: how long a draw stays missing (SDK 0077/0078), Thor, 2026-12-01 evening

Per run: draws left out / frames shown with a draw missing / frames held back | late pipelines by how long their draws were missing (up to 50, 100, 250, 500 ms, longer) | longest.

| Run | Left out / shown / held | Late pipelines by time missing | Longest missing | Longest frame |
|---|---|---|---|---|
| Gears 3 ch14, b (set 0124) | 1037 / 39 / 88 | 81 / 32 / 45 / 26 / 0 | 423 ms | 1230 ms |
| Gears 3 ch14, c (load-frame wait) | 277 / 37 / 54 | 80 / 27 / 5 / 0 / 0 | 125 ms | 1098 ms |
| Judgment cutscene area, b (set 2052, two runs) | 658 and 818 / 9 and 15 / 21 and 20 | 36/13/11/13/2 and 39/14/15/12/1 | 530 ms | - |
| Judgment cutscene area, c, count 2 | 23 / 7 / 8 | 11 / 2 / 0 / 0 / 0 | 76 ms | 1050 ms |
| Judgment one room over, c, count 8 / 4 / 2 | 89 / 14 / 12, 48 / 14 / 15, 21 / 7 / 10 | 30/10/0/0/0, 21/7/0/0/0, 7/4/0/0/0 | 92, 98, 97 ms | about 1000 ms |
| Judgment fight, c, count 8 / 2 | 57 / 11 / 20, 34 / 12 / 17 | 24/10/0/0/0, 15/5/1/0/0 | 78, 102 ms | about 1800 ms |

- With the load-frame wait nothing stays missing beyond about 100 to 130 ms (three or four frames); without it some objects are missing for a quarter to half a second. That, not the count, is the difference between "pop-in" and "not seen".
- Counting every frame with 2 or more new shaders as a load frame helps while walking (one room over: 89 to 21 left out, frames over 50 / 100 ms unchanged at about 21 / 9) and costs in the fight (frames over 100 ms 10 to 17, over 50 ms 23 to 34; waited 1868 to 3043 ms). SDK 0082 therefore gives small bursts (2 to 7 new shaders) a budget of their own, 30 ms a frame; frames with 8 or more keep the 3 s. Thor rerun pending (set 202612020226).
- The bake on the Thor, first try (Gears 3, set 0124): 394 libraries in 2.9 s, about 135 a second. Its effect is not measured yet: the list was recorded for 45 s, when the chapter was still loading on the device, and held a quarter of the chapter's shaders (184 vertex, 220 pixel against 455 and 829 on the PC), so the baked run equalled c. Rerun with a 150 s list pending.
- The cutscene guarantee on the Thor is not measured yet either: Judgment's test cinematic (the title screen) was fully in the snapshot, so nothing waited. Rerun from an empty cache pending.
### The bake on the Thor: Gears 3, set 202612020226, Act III chapter 1, 150 s (logs gow3_147 to gow3_150)

From the same primed snapshot (`pc-20261128`); the list is the chapter's own, recorded on the device for 150 s (440 vertex, 634 pixel shaders, 852 pairs, 851 KB).

| | c: libraries + hooks + waits | d: c + bake |
|---|---|---|
| Bake at start-up | - | 1,190 libraries in 7.8 s |
| Draws left out / frames shown with one missing / held back | 194 / 24 / 43 | 39 / 6 / 2 |
| Late pipelines (up to 50 / 100 / 250 ms) | 80 / 8 / 2 | 4 / 3 / 0 |
| Longest missing | 129 ms | 86 ms |
| Longest frame | 1133 ms | 316 ms |
| Shader-compile long frames | 14 (3.4 s) | 2 (0.4 s) |
| Library compiles in the run (thread time) | 719 + 1451 parts, 42.0 s | 735 + 1413 parts, 1.6 s |
| Linked at the draw / sent to the threads | 281 / 132 | 404 / 63 |
| Waited in load frames | 2828 ms | 312 ms |
| fps, hitches over 100 ms | 29.1, 5 | 29.6, 1 |
| Cache folder after the run | 28 MB | 41 MB |

- The chapter's first frame, 3.6 s on today's path and 1.1 s in c, is gone in d: the longest frame of the run is 0.3 s. No errors.
- Whole game, from Judgment's load sweep (47 of 48 sections): 3,753 distinct pixel and 543 vertex shaders created at section loads, 3.36 MB of microcode; 89% of those pixel shaders are already in the harvested master, which in turn knows about 1,180 that only stream in during play. At 150 libraries a second a whole game's bake is about a minute; cache growth on the order of 100 to 200 MB. Both to be confirmed with a full list.
- Gears 1's gate (set 0124, snapshot of menus and prologue only): draws left out a/a4 against c: outdoor 5,541 to 1, indoor 33,819 to 11, cutscene 43,019 to 29, fight about 80,000 to 14, one room over 11,583 to 3; first frames 2.3 to 4.0 s against 0.4 to 1.8 s. Cutscene guarantee in chapter 39's opening: 0 left out and 0 frames shown with one missing while on, 367 ms waited.
- Judgment, title screen from an empty cache (set 0226): guarantee off 682 left out, 4 frames shown with one missing; on 0 and 0, for one hold of 2.2 s. Small-burst wait (0082): one room over 33 left out, 6 frames over 100 ms (count 8: 89 and 8; count 2: 21 and 9); the fight 98 left out against 57 with count 8, read as the fight's spread, a matched pair to follow.
- To switch on: whole-game lists (one load-every-level PC sweep per game with `early_shaders_record`), the list shipped with the packs like the shader seeds, one confirmation run per game with everything on including memory, Gears 2's gate.
### Night of 2026-12-02: whole-game lists, the bake with everything on, the cutscene bands

Whole-game lists (one load-every-level PC sweep per game, `early_shaders_record`, one cache folder each; copied as `<title>.early.list` into each game's seed folder):

| Game | Pixel shaders | Vertex shaders | List | Sweep |
|---|---|---|---|---|
| Gears 3 | 5,081 | 1,766 (6,440 pairs) | 5.7 MB | 31 chapters, about 110 min |
| Judgment | 4,266 | 1,230 (5,226 pairs) | 4.4 MB | 41 sections; 7 more to add (270 shaders seen in pass 1 only) |
| Gears 1 | (13,514 in its bake line) | 149 | 7.7 MB | 33 chapters, 88 min |
| Gears 2 | not yet counted | | 13.9 MB | 18 maps, 105 min |

Everything on, from the shipped seed plus the whole-game list, on the Thor:
- Gears 3 (set 0740): first start: stored pipelines through libraries 96 s, then the bake, 7,869 libraries in 28 s; about 2 min 15 s in all against 3 min for today's path's first start with the same seed. Cache folder 184 MB. Later starts 10 s (the seed's 8,679 shaders are translated on every start, on both paths). Chapters 14, 0, 7, 21, 26: 29.0 to 29.6 fps, no "EN pipeline wait" line in any run (nothing waited, nothing left out), library compiles in a whole run 0.1 to 7 s against 490 s at the first start, no errors. Frame scans: menus, camera cuts, gunfire and tracers only, apart from the bands below.
- Gears 1 (set 0740): bake 13,668 libraries in 81 s after 21 s of stored pipelines; 193 MB; later starts about 3 s; five chapters at most 1 to 3 frames over 100 ms, no errors. One candidate in the chapter 45 opening cutscene: a black patch on the first frame after a camera cut, being checked.

The black bands at Cole's line (Gears 3, Act III chapter 1 cutscene):
- One-frame thick black sloped bands and thin lines across the picture, from the foreground arm, in every take with `gpu.vulkan.hoist_memory_uploads` on (today's path and everything on), none in 48 frames with it off. The cause is SDK 0034's moving of uploads ahead of the submission.
- SDK 0084 closed one gap in how 0034 decides what may move (vertex buffers already requested in the frame were not marked in later submissions); the bands remained, so there is at least one more (most likely reads beyond the size a fetch constant declares). Not chased before release.
- The packs switch hoisting off in all four games since set 202612020918. On the Thor it costs nothing measurable in that chapter (29.5 against 29.6 fps, same GPU load); Gears 2's heaviest scenes to be checked.
- The darker single frames at "Hold your fire!" are in every take, hoisting on or off: the scene's firelight, left as it is.
### 2026-12-02 afternoon: upload hoisting, motion blur, Gears 2 frame rate

- Upload hoisting off costs Gears 2 about 2 fps on the Thor (GPU-bound at 680 MHz, no throttling): Sinkhole 388 render passes a frame and 25.4 fps with it off, 50 and 27.6 fps with it on; Hospital 503 against 76, 25.7-27.1 against 28.4-28.7 fps.
- SDK 0087 adds `gpu.vulkan.hoist_guard_kb` (each requested range counts as used past its end too) and `gpu.vulkan.hoist_memory_uploads_in_cinematics`. Gears 3, Act III chapter 1, Cole's line, hoisting on plus a 64 KB guard: clean in two takes (every frame of the line stepped through in one), where hoisting alone banded in every take; the PC never shows the bands. Next: Gears 2 cutscenes and moving play with the guard, and its frame-rate gain with it.
- `gpu.vulkan.pipeline_libraries_optimize=true` crashes Gears 2 on the Thor within half a minute (out of memory); it stays off. Everything on without it is about 1 fps slower than today's path in GPU-bound Sinkhole.
- Motion blur (owner): off in play, on in cutscenes. Gears 2 and Gears 3 flip UE3's FSystemSettings MotionBlur field live from the cutscene signal (Gears 2 object + 44, Gears 3 object + 52; Gears 3 finds the object through sub_82424988). Gears 2 on the Thor: Sinkhole +1.0 fps, Intervention +0.6 to +1.4, clean switch-overs at every cutscene edge; it also removed the Nexus "flash" (the blur smearing a real round opening). Gears 1 has no camera blur. Judgment's config switch (off everywhere since 11-30) becomes the same runtime switch after the Gears 2 work.
- Gears 2 cutscene faults left (release-blocking, both clean on 360 footage): two frames of dark soldier silhouettes at Intervention's pod cut, and one wider-camera frame at Leviathan's cut; Gears 2 is testing its occlusion modes on the first.
### Cutscene guarantee (owner, 2026-12-01: "ensure it never happens in cutscenes")

- SDK 0079: `rex::perf::SetCinematic(bool)`; while a title says a cinematic is playing, a draw waits for its pipeline (up to `gpu.vulkan.async_cinematic_wait_ms`, 2000, per draw) and is not left out. PC, Gears 3, empty cache, the whole run counted as a cinematic: 0 draws left out, 0 frames shown with one missing; 137 ms waited in all with early shaders, 1.8 s without.
- The signal, found by the Judgment session: the Matinee director track instance (UInterpTrackInstDirector) taking and returning a player's camera: InitTrackInst and TermTrackInst, plus the instance's destructor, because a map change unloads a playing cinematic without Term. Doors and lifts have no director track. Judgment: `sub_82579AB8` / `sub_82579B70` / destructor `sub_8256A418`. Gears 3: `sub_82568310` / `sub_825683C8` / `sub_825590F8` (vtable 82151018, read from a running game). Gears 1's older engine has no Init override: on at the director track's first update that holds a camera (`sub_8241EB20`), off at Term (`sub_8241EE08`) or after 1 s without an update. Gears 2: to match.
- PC checks: Judgment's title-screen Matinee went on and off exactly at the map load, 0 draws left out during it; Gears 1's chapter 39 opening stayed on until control returned, none left out while on, the first left-out draws right after. Section openers in Judgment are pre-rendered movies and need nothing.
- Off in the packs (`async_cinematic_wait_ms=0`) until measured on the Thor: on today's shader path every wait is a full compile.

### Whole game without playing (owner, 2026-12-01)

- Not libraries in memory for every shader (tens of thousands), but a one-time bake into the driver cache on disk; a level's hand-overs then rebuild from the cache at about a tenth of a fresh compile on Turnip.
- The list: an offline reader of the cooked packages was tried by Judgment and dropped (packages decompress with the SDK's lzxd, the global cache's 406 blobs are plain, but the map packages' SeekFreeShaderCache packs its code in a second, unknown layer). Instead a PC sweep that loads every section and records every shader created at load (the games create a section's shaders at its load, not at first draw). Judgment's first sweep: 48 sections, about 1 h 45.
- Built, SDK 0081: `gpu.vulkan.early_shaders_record` writes every handed-over shader once to `<title>.early.list` beside the stored shaders (microcode, the pixel shader's param-gen register, pairs; appended across runs); `gpu.vulkan.early_shaders_bake` compiles every listed shader's libraries at start-up, once per list, in the forms the hooks ask for, in portions of 256, and lets them go; the driver cache is saved after it.
- PC, Gears 3, the list of Act III chapter 1 (455 vertex, 829 pixel shaders, 915 pairs, 1 MB): 1,418 libraries baked in 1.6 s. The chapter then builds its libraries in 105 + 190 ms (477 vertex, 946 pixel) against 1,310 + 2,223 ms without the bake, about a twelfth. No errors.
- Still to measure, on the Thor: the bake's time for one chapter and for a whole game, the driver cache's size after it, memory, and what is left of the left-out draws (Gears 3 gate mode d = c plus the bake). All four games carry the cutscene hook since set 202612020124 (Gears 2: constructor / Term `sub_824B8770` / destructor `sub_824AD728`; its older engine has no Init override either).

## Who does what (owner's standing order, 2026-12-01)

Once the Gears 1 and Gears 2 shadow fix is confirmed on the Thor, all four game sessions work on shaders for their own game: pop-in, jitter and stutter are the last real hurdle. Everything reports into this file.

**Engine side (Gears 3 session, leads):** pipeline libraries, early shaders, compile throughput on the Thor, the gate's method and tooling, the SDK patches and pack sets; later the EDRAM-tile double submission (the base pass is drawn once per screen tile; assessment pending).

**Each game session, for its own game:**

| Work | What done looks like |
|---|---|
| Early-shader hooks | The UE3 pixel shader constructor and D3D's bind of a vertex shader copy call `rex::perf::EarlyPixelShaderPush` / `EarlyShaderPairWithParamGen` (SDK 0072), switched by an environment option of the game, off by default. Addresses by matching Judgment's functions (`sub_82995CF8`, `sub_82BE2880`; Gears 3: `sub_829751C0`, `sub_82B0CE28`); the layout offsets and the blob's program-info rule confirmed by one log run (the game's `=log` mode against the hashes the SDK logs at draws). Model: `games/gow3/engine/src/perf_hooks.cpp`. |
| Gate areas | A snapshot that predates the areas (an early recording, e.g. the first PC session), four areas (outdoor, indoor, cutscene, heavy fight) plus one "one room over after playing a while", a gate script on the model of `tmp/gow3_gate_thor.py` / `tools/gowj-diag/gowj_gate_thor.py` (staged snapshot, cp, `chmod -R g+rwX`, check that the snapshot loaded, runs a / a4 / b from a primed copy). Reported per area: new pipelines against the snapshot, draws left out (a4 against b), linked at the draw and sent to the threads, hitches and frame rate (a against b), the longest frames. |
| Coverage | Harvest after every play session (`tools/shader_harvest.py`), sweeps of chapters not yet in the master, checkpoints kept for the areas the owner reports. |
| Frames over 50 ms | From the hitch log (`--gpu.vulkan.hitch_log_ms=50`): each long frame during play named by cause (pipelines, shaders translated, textures, file reads, game waits) and place; the ones that are not shader work go to that game's notes and, if they are in the SDK, here. |

| Game | Hooks | Gate | State |
|---|---|---|---|
| Gears 3 | done (`EN_GOW3_EARLY_SHADERS`) | script ready (modes a, a4, b, c); first run invalid (snapshot not loaded), rerun queued on set 202612012240 | engine lead |
| Judgment | done (`EN_GOWJ_EARLY_SHADERS`) | first valid run done on set 202612011928 (table above); b and c over five areas queued on set 202612012240 | |
| Gears 1 | done (`EN_GOW1_EARLY_SHADERS`; pixel constructor `sub_825BA8C8`, bind `sub_82247390`); PC, prologue, empty cache: left out 157 -> 6, linked at the draw 6 -> 246, to the threads 266 -> 26; the info rule holds for its older D3D (3,340 constructor calls, none rejected, param gen in 12) | run on the Thor 2026-12-01, set 202612020124, snapshot of menus + prologue only (a worst case): draws left out, today (a or a4) -> b -> c: outdoor ch45 5,541 -> 62 -> 1; indoor ch54 33,819 -> 349 -> 11; cutscene ch39 43,019 -> 154 -> 29 (with the cutscene guarantee 25, 0 while the cutscene is on, 367 ms waited); fight ch60 82,457 -> 1,231 -> 14; room over ch46 (240 s) 11,583 -> 223 -> 3 (c with load frames from 2 shaders: 2). Frames shown with a draw missing in c: 0-4 per area. Longest frame in c 0.4-1.8 s (the load-frame wait at area entry) against 3.1-4.0 s today. Cutscene hooks `sub_8241EB20` / `sub_8241EE08` | shadow fix on in its pack since set 202612012240; ch54 runs at a median 56 ms in every mode (not shaders) |
| Gears 2 | done (`EN_GOW2_EARLY_SHADERS`; pixel constructor `sub_82819608`, bind `sub_829A9E30`); PC, hospital, empty cache: left out 89 -> 0, linked at the draw 6 -> 300, to the threads 327 -> 33 | script ready (modes a, b, c over 5 areas, about 95 min), queued on set 202612012240 | shadow fix on in its pack since set 202612012158 |

## State on 2026-12-01, midday

| M | State |
|---|---|
| M1 | Done: go (numbers below). |
| M2 | Done as SDK 0064 + 0066 (off by default). Works on NVIDIA and Turnip without errors; from an empty cache it gains a fifth, because new rooms bring new pixel shaders rather than new pairings. |
| M3 | Needs no code of its own: with libraries on, the start-up load of the stored list makes a library for every harvested shader (Gears 3 on the PC: 1,859 vertex and 6,394 pixel libraries from 8,395 pipelines). To measure on the Thor with a full list: PREPARING time, memory, cache file size. |
| M4 | SDK side done as 0067 (`rex::perf::EarlyShaderPush` / `EarlyShaderPair`, `gpu.vulkan.early_shaders`). Judgment has the title hooks (pixel shader constructor; `sub_82BE2880` for bound vertex shaders and pairs; `EN_GOWJ_EARLY_SHADERS=1`). First PC test with pushes: Judgment, pending. Then the same hooks for Gears 3 (sites known), Gears 1 and Gears 2. |
| M5 | Not started; decide after M4's numbers. |
| Cache | 0065: saved before End session (on); saved during play (off in the packs until measured with a whole game's cache). |

Vertex side (Judgment): UE3 makes a new bound copy of the vertex shader per (declaration, strides, VS, PS) in `sub_829963E8` / `sub_82995F60`, bound by D3D `sub_82BE2880`; the block after that call is the microcode the GPU later loads (212 of 214 drawn vertex shaders). Bound states are made lazily: median 0.08 s before the first draw (p90 20 s).

## Open questions

- Fast-linked pipeline speed on Adreno/Turnip (M1/M2).
- Memory and first-start time with several thousand shader parts on the Thor (M3).
- Host variants per shader (pixel: depth/stencil mode, param-gen, register count; vertex: clip planes, point parameters): which occur per game, from the harvest lists (M3).
- Driver differences in the library path: PC (NVIDIA) first, then Turnip.

## Measurements

### M1, 2026-12-01: Turnip (Thor, set 202612011427), Gears 3 Act III chapter 1, empty cache

SDK 0045's bench over the first 40 pipelines (`captures\gow3-sweep-20261201-092316`; log lines "GPL bench"):

| What | Time |
|---|---|
| Fast link from four existing parts | 2 to 12 us (one at 73 us) |
| Whole pipeline, no cache | typically 10 to 80 ms (worst 79 ms) |
| Pre-rasterization part (vertex shader) | 5 to 34 ms (one at 74 ms) |
| Fragment part (pixel shader) | 1 to 55 ms |
| Vertex input and output parts | under 0.1 ms |
| Optimized link | about three quarters of the whole compile (e.g. 13.5 ms against 30.6 ms) |

Reading: the two shader parts together cost what the whole pipeline costs, a link is free inside a frame, and the optimized link is real background work. Go.

SDK 0061's wait budget on the same chapter and cache state: 4 ms budget, 41 pipelines made their first frame and 437 were left out (28.7 fps, 18 hitches over 100 ms); budget 0, 28.7 fps and 10 hitches. On the Thor a compile takes 10 to 80 ms, so the budget alone rescues under a tenth; it pays off with libraries, where a known-shader pipeline needs microseconds.

### M2 on the PC (NVIDIA), same chapter, empty cache, 2 minutes

| Run | Made the 4 ms budget | Left out | Hitch lines |
|---|---|---|---|
| Libraries off | 161 | 155 | 18 |
| Libraries on, parts first, optimize jobs on all threads (first version) | 27 | 329 | 46 |
| Libraries on, whole first, part jobs on all threads | 70 | 285 | 32 |

About 800 pipelines, 414 vertex and 630 pixel shader parts; about 50 pipelines linked inside the draw at 16 to 19 us each; no failures. On NVIDIA a part compiled after the whole pipeline costs about 2 ms (the driver reuses its work), a part compiled first costs 40 to 70 ms. Background library work now runs on creation thread 0 only. With that, four runs in a row (off / whole first / parts first / parts first without the optimized link) gave 235/41, 217/42, 240/32 and 236/36 made/left out with 9 or 10 hitch lines each and no errors: equal within the PC's noise (the same "off" run gave 161/155 an hour earlier with other sessions on the PC, and NVIDIA keeps its own shader cache between "empty cache" runs). The PC shows the path is correct and harmless, not what it gains.

### M2 on the Thor, 2026-12-01: SDK 0064, set 202612011549, same chapter, 150 s, budget 4 ms in all runs

| Run | Made | Left out | Linked at the draw | fps | Hitches >100 ms | Shader-compile long frames |
|---|---|---|---|---|---|---|
| Libraries off, empty cache | 46 | 448 | - | 28.5 | 11 | 17 (11.4 s) |
| Libraries on, empty cache | 29 | 357 | 43 (0.14 ms each) | 28.7 | 13 | 16 (8.6 s) |
| Libraries on, no optimized link, empty cache | 34 | 340 | 46 (0.06 ms each) | 28.8 | 8 | 19 (8.5 s) |
| Libraries on, second run on the first run's cache | 2 | 24 | 0 | 29.6 | 2 | 4 (1.8 s) |

No failed links, no errors. About 370 vertex and 554 pixel shader parts held; a part costs about 60 ms on average (25 s for 391 vertex parts, 33 s for 571 pixel parts, spread over the creation threads).

Reading:
- From an empty cache the gain is modest (a fifth fewer draws left out): there nearly every pipeline brings a shader not compiled yet. The gain needs the parts made before the draw: M3 and M4.
- Fast-linked pipelines cost no measurable frame rate on the Thor, so the optimized link is not needed there.
- The second run compiled its parts again at start (437 + 621 parts, 68 s of thread time). Not a library matter: the driver's pipeline cache file is written only after the start-up load and at a clean shutdown, and the test ends runs by stopping the game. Fixed by saving the cache during play (next patch); whether Turnip then serves parts from the file at full speed is to be measured.

## The owner's pop-in on the new path, 2 December (night): it is not shaders

The owner played Gears 3 for 17 minutes with everything on (libraries, early shaders, bake, budget 4000 us,
load frame 3000 ms, cinematic wait 2000 ms) and said: "everything I look at has a split second of pop
in", "even cutscenes... very fast pop in, not stuttering", "FEELS really good, just doesn't look good".

What his log says (scratch\gow3-owner-logs-20261202\gow3_171.log, 22:08 to 22:26):

| Counter over the whole session | Value |
|---|---|
| Shaders handed over early | 12,944 vertex, 14,249 pixel; 0 not usable; nothing left waiting |
| Pipelines linked at the draw from ready libraries | 43 (2.8 ms in all) |
| Pipelines sent to the creation threads (the only way a draw can be left out) | 57 |
| Draws left out | 252 |
| Frames shown with a draw missing / held back | 23 / 17 |
| Longest anything stayed missing | 123 ms |
| Pixel shader not handed over at all | 0 (in another form 19, not made in time 33) |

So the bake and the early libraries are reused at the draw as designed: 23 frames with something
missing in 17 minutes cannot be "everything I look at". The pop-in he sees has another cause.

### Likeliest cause: occlusion answers that are a frame or two late (not yet confirmed)

Gears 3 runs in "by object" occlusion mode (games/gow3 perf_hooks.cpp, sub_82972948; SDK 0036): the
game never waits for a query, and a result that is not there yet is answered with the same object's
last real result. An object that was hidden and comes into view (the camera turns, or cuts) is
therefore still answered "hidden" until the query of the frame it became visible in has come back
from the GPU. The 360 waits and is one frame late; we are two or more (results arrive "most of a
frame after the game asks", measured 29 November). That is a split second of a missing object on
whatever the camera turns to, with no stutter, in play and after every cutscene cut. It is the same
fault Gears 2 had at cutscene cuts (fixed there by waiting during cinematics) and Gears 1 (answers
"visible" during cinematics). It also explains why the pop-in survived on both shader paths.

The other candidate is UE3 texture streaming (surfaces blurry, then sharp). The test below tells the
two apart.

### Test (no build needed, the owner's eyes or a recording)

Add to files/gow3/en_args.txt: `--en.env=EN_GOW3_OCCLUSION=wait`. The game then waits for every real
result (the 360's behaviour; it cost about 3.5 fps on 28 November, before results were collected
during the frame, so the cost now is unknown). Pop-in gone in play and in cutscenes = occlusion
lateness is the cause. Pop-in unchanged = texture streaming or LOD; then look at the streaming pool.

### Fix plan if confirmed (measure after the reset, short Thor runs)

1. Cutscenes: wait for real results while a cinematic plays. Already in the library of set
   202612030446 as `EN_GOW3_OCCLUSION_CUTSCENES=wait` (off by default, not measured). Check two
   cutscenes by recording (cuts frame by frame) and the frame rate; then on by default.
2. Play: first measure, with `hitch_log_ms`, how many reads are answered from an older result
   (the "own / earlier / unknown" counters) and what `=wait` costs now. Then, in this order:
   a. deliver sooner: a short bounded wait (1 to 3 ms a frame) at the first read whose own result is
      not in yet and whose old answer is "hidden"; results come back in batches, so one wait serves
      the frame;
   b. if results are still late: an old "hidden" is answered "visible" for that frame (draws an
      object that may be covered, never drops one), only while the frame's own results are missing;
   c. `=wait` everywhere if its cost is now small.
3. Not done: whether Gears 3's cinematic signal fired in his session (his log has no line for it;
   `EN_GOW3_CINEMATIC_LOG` shows it). The 458 MB cache folder and the preparing percentage that went
   backwards are separate items for after the reset.
### Update, 2 December late: confirmed occlusion; what the fix has to beat

The owner with `EN_GOW3_OCCLUSION=wait` on the new path: "I didn't see a single instance of pop in thus
far, but I do feel -slightly- less fps". So the cause is confirmed; shaders and texture streaming
are out. Reference scene from the owner for lights showing briefly: the last Act 1 checkpoint, Prescott
arriving at the boat.

What was measured on the PC (Act III ch1, new log lines of SDK 0091):

- Gears 3 reads its occlusion queries in the frame it issues them, a few milliseconds after their
  end; it is not last frame's result it wants. In by-object mode practically no read (0 to 1 in
  7,000 per 5 s) has its own result; every answer is the object's result from the frame before.
- The host's result comes 2 to 16 ms after the query's end on the PC, because the GPU is still
  drawing the frame before. Waiting for it is what `=wait` costs.
- Tried and dropped: waiting on the GPU's fence when the command processor runs dry (results came
  later, not sooner). A capped wait of 6 ms brought their own result to few reads on the PC.
- About 200 reads per 5 s were answered from a result more than 100 ms old (an object that was not
  queried for a while): these are the long-stale "hidden" answers behind the blinking.

Switches in set 202612030550, all off by default, none measured on the Thor:

| Switch | What it does | Expectation |
|---|---|---|
| `EN_GOW3_OCCLUSION=wait` | waits for every result (the owner's test) | no pop-in, slightly lower fps |
| `EN_GOW3_OCCLUSION_CUTSCENES=wait` | waits only during cinematics | cutscenes exact, play unchanged |
| `EN_GOW3_OCCLUSION_MAX_AGE_MS=100` | by object, but a result older than this does not hide | full fps, no blinking of returning objects; one frame of lateness stays |
| `EN_GOW3_OCCLUSION_WAIT_US=3000` | by object, plus at most this much waiting per 25 ms | closer to `=wait` at a capped cost |
| `--gpu.vulkan.submit_split_ms=4` | hands the frame to the GPU in parts | may make `=wait` cheaper on the Thor (the GPU finishes the frame sooner); untestable on the PC |

Next (short Thor runs, after the reset): one run in by-object mode with `hitch_log_ms=70` for the
"OCCLUSION result after the read" counts on the Thor (they size the capped wait); fps of `=wait`
with and without `submit_split_ms`; then recordings of a turn, a cutscene cut and Prescott's boat
scene in the chosen mode against `=wait`. Until one of these keeps the frame rate, `=wait` is the
mode that looks right.
### Update, 2 December, 23:30: `=wait` is out; the fix stays inside the by-object hook

The owner on `=wait`, a little later: lights "through walls and through bodies again" (Act I Anchored,
the opening on the ship: corona dots of lights behind Marcus and a soldier drawn on top of them;
frames in scratch\ui-preview\owner-lights-a.png and -b.png) and "at the checkpoint right after this
it is DRAGGING badly". The token is removed from his en_args.txt.

- Lights: `=wait` switches off the by-object hook (SDK 0036), which is what fixed lights through
  bodies. The game's own code has three callers of the read; the corona one evidently does not
  wait, and with results 2 to 16 ms late it never has one (inferred from the symptom, not traced).
- Dragging: the game waits for the GPU to finish the whole frame before.

So the fix must hold three things: no pop-in, full frame rate, lights hidden correctly. That means
by-object answers (all three callers), fresher. On the PC the combination works as a mechanism:
with the age limit, a wait cap of 16 ms and `submit_split_ms=1`, every first read of a frame got
its own result (2,640 to 4,198 per 5 s, one read waits and the rest are there), 150 submissions per
5 s were split without errors. The PC's own numbers for how long the wait is are not usable: its
"1 ms" idle tick is up to 15 ms on Windows.

First Thor test after the reset (set 202612030550 or later), on the Anchored opening and the heavy
checkpoint after it, 10 minutes:
`--en.env=EN_GOW3_OCCLUSION_MAX_AGE_MS=100 --en.env=EN_GOW3_OCCLUSION_WAIT_US=4000 --gpu.vulkan.submit_split_ms=4 --gpu.vulkan.hitch_log_ms=70`
Read from the log: "OCCLUSION result after the read" (is the result there within the cap?), "OCCLUSION
timely" (how many reads the wait served), "EN submit split", and the frame rate against the same
run without the three options. If results are still later than the cap on the Thor, the remaining
route is doing the occlusion test on the CPU from a read-back of the game's small occlusion depth
buffer (the software rasterizer of 0043's check agrees with the GPU), which is a larger piece of work.
### 3 December: the occlusion pop-in, measured on the Thor and fixed (set 202612031815)

Everything here is from the Thor, Gears 3 on the new shader path with the owner's own options, the test
pressing LB and roaming (walking while turning) as the owner asked.

**What the numbers said**

| Question | Answer |
|---|---|
| How late is the GPU's occlusion result after the game's read? | 16 to 33 ms for most, a whole frame. A wait of 4 ms served 1,293 of 385,000 reads. |
| Does handing the frame to the GPU in parts bring it sooner? | No (`submit_split_ms=4` and 8: unchanged). |
| How often is a by-object answer "hidden" for an object that is really visible? | Standing in the opening: 135 in 173,000 answers. Roaming: 4,771 in 218,849 (24 a second), two thirds of them from results older than 80 ms. This is the "pop in like wildfire". |
| What do the three readers of the result do with it? | The two primitive readers store samples x (1 / pixels of the view) in the primitive's history, which flares and coronas take their brightness from. The third only asks "hidden or not" for about 790 entries of a table of its own (shadows, by the look of it). |

**The fix: `EN_GOW3_OCCLUSION_PRIMS=auto`, on in Gears 3's pack**

- A primitive is not hidden by an occlusion answer while the frame rate holds. It keeps its own
  by-object sample count; only a count of zero becomes one sample, so the object is drawn and a flare
  behind a wall stays as good as dark (the rule of SDK 0033). Checked by eye in one place: a wall
  lamp that ends up behind Marcus's head is not drawn through him.
- Only when the mean frame time stays above 37 ms (27 fps) for 1.5 s are objects hidden again, and
  then carefully (a result older than 120 ms, or an object visible within the last second, does not
  hide); always-visible is tried again after 6 s, doubling up to 48 s when it does not hold. Never
  during a cinematic.
- `=wait` is out for good: it brought lights through bodies back (it bypasses the by-object hook) and
  dragged in heavy areas.

| Thor, roaming, 150 s | Answers "hidden" for visible objects | Frame rate |
|---|---|---|
| Chapter 20, by object (before) | 5,354 | 29.9 |
| Chapter 20, auto | 33 (hiding never came on) | 29.9 |
| Chapter 1, by object (before) | 3,588 | 29.9 |
| Chapter 1, auto | 224 | 29.5 |
| Cost of never hiding at all, five chapters | chapters 2 and 26: none; 5: 0.5 fps; 14: 0.3; 20: 1.6 in one run, none in another |

What is left: the third reader (shadows) still answers by object, so a shadow can appear a frame or
two late; pop-in while auto has fallen back to hiding in a heavy scene; and whatever UE3's own
texture streaming does, which this does not touch. The owner's eyes decide whether any of it is visible.

**Also fixed today**

- SDK 0092: the preparing percentage no longer goes backwards. The stored-pipeline phase reported
  against 17,350 steps while the phases before and after it used 32,973 (99.8% then 60.5% in the
  file on the Thor); all three now use one total (checked: 32,973 throughout).
- The 458 MB cache is one file, the driver's own cache (448.5 MB).
### Reference for the other games (kept current; 3 December evening)

**Porting the occlusion fix** (Gears 2 and Judgment have done it; Gears 1 answers "visible" in its own way):
- Find the title's readers of the occlusion result. A reader that stores samples x (1 / view pixels)
  in the primitive's history (+16 in Gears 2 and 3) gets "never hide": its own by-object result, zero
  made one. A reader that only tests zero-or-not of a table of its own stays by object.
- Auto: never hide while `rex::perf::FrameTimeUs()` stays under 37,000 for 1.5 s of checks; then
  careful hiding (`OcclusionQueryLookupTimely` with an age limit of 120 ms and
  `OcclusionHoldVisible`); try never-hide again after 6 s, doubling to 48 s. Never during
  `rex::perf::Cinematic()`. Report with `OcclusionNoteHiding` and `OcclusionNoteAnswer` so the log
  (`hitch_log_ms` on) shows "OCCLUSION hiding" and "answers judged" lines.
- Hold time in the careful state: 3 s (Gears 2, PC, Nexus: 153 wrong "hidden" answers against 956
  at 1 s, for a quarter of never-hide's extra work). Gears 3's default from the next set.
- A rule that says "do not hide" must answer one sample when the earlier result was zero, never a
  made-up large count: flares and coronas take their brightness from the count.
- Test by roaming (walk while turning; in Gears 3 `EN_SWEEP_TURN=1`). Standing still shows nothing.

**SDK 0093, `gpu.vulkan.early_shaders_pair_forms` (default on):** with early shaders and a
`<TITLE>.early.list` beside the stored shaders, a pixel shader handed over early is also built in
the forms its listed vertex shaders give it. Needs nothing from a title beyond the list (which
records pairs through `EarlyShaderPair`). Log: "EN early shaders: N listed pairs give ..." once, and
"paired forms asked for" in the "so far" line.

**From the owner's 16 minutes on set 1815 (new path + occlusion fix):** 156 frames over 50 ms; 115 of
them draw processing, 23 a stalled submission, 15 pipelines built on the spot; 103 late pipelines
(90 for want of the pixel library), 29 frames shown with a draw missing. 0093 and the merged
Gears 3 list (seed-20261203-fight) are aimed at the last two. Open: "stretching" he saw (needs his
spot or clip; `EN_GOW3_OCCLUSION_PRIMS=object` tells whether the occlusion fix is involved).
**Correction to the porting notes, 3 December 20:20 (from Gears 2 and Gears 1 on the Thor):**
- The careful state is the HOLD ALONE (3 s). No age rule and no return-gap rule: the game asks
  rarely about a primitive it believes visible, so those rules answer "visible" from then on and
  the object stays drawn for seconds. Gears 2, Sinkhole start, draws a frame: by object 2,796, hold
  only 2,800, with the age rule 5,987, with the return rule 5,887, never hiding 6,762. Gears 1,
  chapter 54: by object 20.3 fps standing / 25.1 roaming; hold + return + age 17.3 / 18.6, the same
  as never hiding.
- The rules are for the primitive readers only. A reader of a table of its own (shadows) keeps the
  plain by-object lookup: under the rules Gears 2's shadow table cost 6 to 8 fps.
- Never hiding makes UE3 stop grouping its queries (the 8-box, 288-index class disappears) because
  nothing is believed occluded, so everything hidden is drawn. It suits a game with frame-rate
  headroom (Gears 3: 0 to 0.5 fps in four chapters, 1.6 in one) and not one that sits below the
  27 fps switch (Gears 1's heavy rooms, Gears 2's Sinkhole), where auto would only toggle. There the
  default is by object + hold 3 s.
- Gears 3 from set 202612040222: auto (never hide while the frame rate holds), fallback = hold only.
- Recording rule: `tools\thor_record.ps1 -Wait` (or `-Stop`) before "Thor free"; the script returns
  after 3 s while scrcpy records to its time limit.
### 3 December, 21:25: the new shader path is on in all four packs (set 202612040323)

The owner: "yep turn it on and let me know". `tools/build_pack.py` now gives every game `new_path(...)`:
`pipeline_libraries=true`, `pipeline_libraries_optimize=false`, `EN_<GAME>_EARLY_SHADERS=1`,
`async_wait_budget_us=4000`, `async_wait_load_frame_ms=3000`, `async_cinematic_wait_ms=2000`,
`early_shaders_bake=true`; `BUDGET_OFF` and `CINE_OFF` are no longer passed. Each pack ships its
whole-game list. Pack command now:
`tools\py.cmd tools\build_pack.py --shaders gow1=seed-20261130-2327,gow2=seed-20261202-2035,gow3=seed-20261203-fight,gowj=seed-20261130-2353`
Confirmed by their sessions: Gears 2, Gears 1. Judgment: by its source, session reply pending.
First start after the update bakes once (Thor: Gears 3 ~2 min, Judgment ~1.5, Gears 1 ~1.7,
Gears 2 ~3.6); not yet checked on this set (the director does the first-start checks).
### 3 December, 22:25: first-start times (the owner: "It's a sign of a good port when it boots quickly")

Where a first start after an update goes on the Thor (set 0323; seconds for translating stored
shaders / creating stored pipelines / baking the list):

| Game | Total | Stored shaders | Stored pipelines | Bake |
|---|---|---|---|---|
| Judgment | 89 | 7 | 63 (6,473) | 20 (6,437 libraries) |
| Gears 1 | 115 | 3 | 23 (3,370) | 87 (13,668) |
| Gears 2 | 225 | 3.5 | 28 (3,520) | 190 (21,514) |
| Gears 3 (2 Dec, clean) | 127 | 9.5 | 90 (8,675) | 27 (7,869) |

All of it is compiling into the driver's cache, on 7 of 8 cores already. Later starts are 3 to 10 s.
An update re-bakes only when a game's list changes size; today three games baked because the bake
had never been on in their packs.

- **SDK 0094.** `gpu.vulkan.early_shaders_bake_background`: the bake runs behind the title instead
  of before the first frame (its jobs last, none in cinematics, one thread when frames run long).
  PC: first frame possible after 14 s, bake done 16 s later. **Off in the packs** by the owner's choice
  (second-hand via Gears 2: "I'd rather hold them like 2 mins on first load and have the gameplay
  feel GREAT"), passed as `=false` from set 202612040423. `gpu.vulkan.prepare_and_exit=true`: a
  first start's compiling, then `shaders/prepared.txt` ("ok <stored> <bake>") and the process ends,
  for the launcher to prepare a game at update time. Not yet run on Android. On the Windows
  reference build the process hangs in its own exit after writing the file (leftover gow3.exe
  processes keep the build's files locked until a reboot; rename the locked file to rebuild).
- **Prebuilt driver cache per GPU** (first start = later start on that GPU and driver): feasible,
  130 to 330 MB per game before compression; size to be measured on the device, then the owner decides.
- From Gears 2, for later: one ~200 ms frame at the title's first 3D frame and at a level's first
  frame, no pipeline made in it (561 draws in 185 ms): first-use cost in the draw path.