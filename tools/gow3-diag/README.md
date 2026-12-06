# Gears 3 on-device diagnosis helpers

Owner-authorized bring-up tools. They use the existing ADB server only (never start, stop or retry it) and need the bring-up app installed with game data in place (`tools/owner_gow3.py`).

The game can be driven without touching the Thor: launching with `--hid.mnk_mode=true` makes the SDK treat keyboard keys as controller 1, and `adb shell input keycombination` sends held key presses (Enter = Start, Space = A, Backspace = B, W/A/S/D = left stick).

| Script | What it does |
|---|---|
| `remote.py <steps>` | Send buttons and take screenshots: `start a b up down left right wait:<s> shot gpu log:<n>` |
| `experiment.py <label> "<extra SDK settings>" [--shot]` | Relaunch with the settings, press Start, Campaign, Standard, Continue, wait for the level, then print mean colour, contrast and GPU load of the picture |
| `series.py [n]` | Sample the picture every few seconds and save the most detailed frame |

| `pc.py prepare / launch / do / run / stop` | The same on this PC with the Windows reference build. It takes over the screen and keyboard, so `run` refuses to start unless the PC has had no keyboard or mouse input for 90 s, and it stops instead of typing or capturing when the game window is not in front |

Screenshots contain game imagery and are saved under `captures/` on the bulk drive (private).
| `watch.py record <label> [--launch]` / `report <csv>` | Record a whole play session (frame times, GPU, temperature, newly compiled shader combinations) and report frame rate over time and hitches |
| `saves.py list / pull <name> / push <name>` | Keep named copies of the Thor's save folder under `private/work/gow3-saves/` and switch between them |
| `sweep.py <chapters>` | Start campaign chapters one after another through Select Chapter, record each with `watch.py`, keep a screenshot and a summary table |
| `pc_sweep.py <chapters>` | Visit chapters on the PC build in the background so their shader combinations are recorded for the shipped list |
| `contact.py <folder>` | One contact sheet of all screenshots in a folder (for checking a sweep at a glance) |
| `hitches.py <log>` / `--thor` | Sort the long frames of a session by cause, from the engine's hitch log (start with `--gpu.vulkan.hitch_log_ms=70`) |
| `startup_time.py` | Time the start-up shader compile on the Thor over one or more launches |
