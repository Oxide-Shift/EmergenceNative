"""Collect, merge and install recorded shader lists for Gears of War 2 (owner-run, private).

The Gears 3 tool (tools/gow3_shader_seed.py) with Gears 2's title ID and folders; the commands,
file layout and rules are the same:

  gow2_shader_seed.py pull <name> | take-pc <name> | info <name>... | merge <out> <name>... | push <name>

Recordings live under private/work/gow2-shaders/<name>/ (game shader code: never committed). The
PC recording comes from private/work/gow2-pc/cache (tools/gow2-diag/pc_maps.py fills it).
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import gow3_shader_seed as seed  # noqa: E402

seed.STORE = seed.R / "private/work/gow2-shaders"
seed.PC_CACHE = seed.R / "private/work/gow2-pc/cache/shaders/shareable"
seed.DEVICE_DIR = f"/sdcard/Android/data/{seed.PKG}/files/gow2/cache/shaders/shareable"
seed.XSH = "4D53082D.xsh"
seed.XPSO = "4D53082D.fbo.vk.xpso"
seed.__doc__ = __doc__

if __name__ == "__main__":
    seed.main()
