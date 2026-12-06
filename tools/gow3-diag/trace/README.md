# Reading a frame trace (SDK patches 0042 and 0043)

Start the game with `EN_FRAME_TRACE_AT=<seconds>,<seconds>...` (seconds after the first swap; on
the Thor as `--en.env=EN_FRAME_TRACE_AT=...` in the test options). The log then holds, for one
frame at each time, a line per draw and per copy (`EN ft`), and for the occlusion queries their
boxes, results and what the by-object registry of patch 0036 did (`EN ftq`).

| Script | What it prints |
|---|---|
| `passes.py <log> <frame>` | the frame as passes: runs of draws with the same targets and depth state, and the copies between them |
| `join.py <log> <frame>` | per query: its box, the true result, the object it was credited to and what that object was answered before and after the frame; flags objects that are hidden but still answered visible |
| `tags.py <log>` | reads by caller, known or unknown, and how many objects were never answered |
| `depth.py <dump> <png>` | a dumped tiled 1280x720 float24 depth texture as a grey picture (`EN_FT_DUMP=<hex address>,<bytes>` with `--gpu.vulkan.readback_resolve=true`) |
| `raster.py`, `raster2.py <log> <frame> <dump>` | a software rasterization of each query box against that depth texture, next to the host's sample count (boxes with their own vertices, and batched centre/extent boxes) |

The trace slows nothing unless it is switched on; with it on, a Thor run still held 29.4 fps.
The addresses and sizes in `depth.py` and the rasterizers are those of Gears of War 3's scene
depth resolve; another title needs its own.