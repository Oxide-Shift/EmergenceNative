"""Collect, merge and install recorded shader lists for Gears of War (owner-run, private; a copy of tools/gow1_shader_seed.py).

The engine stores what it has compiled in two files under <cache>/shaders/shareable/:
  4D5307D5.xsh           the game's shader code as the game supplied it
  4D5307D5.fbo.vk.xpso   one record per shader combination ("pipeline") that was needed
and compiles everything in them at the next start, before the game runs. A device that has a
complete list does not have to compile during play. This tool builds such a list from several
recordings (the Thor after a sweep, the PC build after a play session) and puts it on the Thor.

  gow1_shader_seed.py pull <name>          copy the Thor's current files to <name>
  gow1_shader_seed.py take-pc <name>       copy the PC build's files to <name>
  gow1_shader_seed.py info <name>...       number of shaders and combinations
  gow1_shader_seed.py merge <out> <name>... union of several recordings
  gow1_shader_seed.py push <name>          stop the game and install <name> on the Thor
                                           (the Thor's current files are pulled first)

Recordings live under private/work/gow1-shaders/<name>/ (they contain game shader code and are
never committed). EN_ADB_SERIAL selects the device; only the existing ADB server is used.

File layout (rexglue SDK, vulkan/pipeline_cache.cpp):
  .xsh   8 bytes header, then per shader: u64 hash, u32 (low 31 bits = length in 32-bit words,
         top bit = pixel shader), the words. Shaders are identified by the hash.
  .xpso  12 bytes header, then fixed-size records (hash + description). Records are compared
         byte for byte. Files with different headers come from different engine versions or
         render paths and are not mixed.
"""
import shutil
import struct
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
STORE = R / "private/work/gow1-shaders"
PC_CACHE = R / "private/work/gow1-pc/cache/shaders/shareable"
# The game runs inside the Emergence Native app (process <app>:game); its data is in the app's
# gow1 folder, which the shell user can read and write.
PKG = "org.emergencenative.frontend"
DEVICE_DIR = f"/sdcard/Android/data/{PKG}/files/gow1/cache/shaders/shareable"
STOP = f"pidof {PKG}:game && am start -n {PKG}/.MainActivity --es end 1 && sleep 3"
XSH = "4D5307D5.xsh"
XPSO = "4D5307D5.fbo.vk.xpso"
XPSO_HEADER = 12
XPSO_RECORD = 68  # sizeof(PipelineStoredDescription) for pipeline description version 0x20260228
AS_APP = "sh -c"


def read_shaders(path):
    data = path.read_bytes()
    header, pos, out = data[:8], 8, {}
    while pos + 12 <= len(data):
        digest, word = struct.unpack_from("<QI", data, pos)
        size = 12 + (word & 0x7FFFFFFF) * 4
        if pos + size > len(data):
            break  # a record cut off by a kill; the engine drops it too
        out.setdefault(digest, data[pos:pos + size])
        pos += size
    return header, out


def read_pipelines(path):
    data = path.read_bytes()
    body = data[XPSO_HEADER:]
    if len(body) % XPSO_RECORD:
        body = body[:len(body) - len(body) % XPSO_RECORD]
    records = [body[i:i + XPSO_RECORD] for i in range(0, len(body), XPSO_RECORD)]
    return data[:XPSO_HEADER], list(dict.fromkeys(records))


def folder(name):
    path = STORE / name
    if not (path / XSH).is_file() or not (path / XPSO).is_file():
        raise SystemExit(f"no recording called {name}")
    return path


def info(names):
    for name in names:
        path = folder(name)
        _, shaders = read_shaders(path / XSH)
        _, pipelines = read_pipelines(path / XPSO)
        print(f"{name}: {len(shaders)} shaders, {len(pipelines)} combinations")


def merge(out_name, names):
    shader_header = pipeline_header = None
    shaders, pipelines = {}, {}
    for name in names:
        path = folder(name)
        h1, s = read_shaders(path / XSH)
        h2, p = read_pipelines(path / XPSO)
        if shader_header is None:
            shader_header, pipeline_header = h1, h2
        elif (h1, h2) != (shader_header, pipeline_header):
            raise SystemExit(f"{name} was written by a different engine version or render path; not mixed")
        before = len(pipelines)
        for digest, record in s.items():
            shaders.setdefault(digest, record)
        for record in p:
            pipelines.setdefault(record, None)
        print(f"{name}: {len(s)} shaders, {len(p)} combinations, {len(pipelines) - before} new")
    # Drop combinations whose vertex or pixel shader is in none of the recordings. The engine's
    # store can hold such records (its write thread can append a combination before the shader it
    # uses, so a kill or a device loss in between leaves the record alone); a device loading one
    # only logs "pixel_shader_not_found", but it should not ship. Vertex shader hash at byte 8,
    # pixel shader hash at byte 24 (0 = none), checked against seed-20261219-players.
    dead = [r for r in pipelines
            if struct.unpack_from("<Q", r, 8)[0] not in shaders
            or (struct.unpack_from("<Q", r, 24)[0] and struct.unpack_from("<Q", r, 24)[0] not in shaders)]
    for record in dead:
        del pipelines[record]
        print(f"  dropped: vs={struct.unpack_from('<Q', record, 8)[0]:016X} "
              f"ps={struct.unpack_from('<Q', record, 24)[0]:016X} (shader not recorded)")
    out = STORE / out_name
    out.mkdir(parents=True, exist_ok=True)
    (out / XSH).write_bytes(shader_header + b"".join(shaders.values()))
    (out / XPSO).write_bytes(pipeline_header + b"".join(pipelines))
    print(f"{out_name}: {len(shaders)} shaders, {len(pipelines)} combinations")


def pull(name):
    import adb_client as a
    serial = a.pick_device()
    out = STORE / name
    out.mkdir(parents=True, exist_ok=True)
    for file in (XSH, XPSO):
        data = a.stream(serial, f"exec:{AS_APP} 'cat {DEVICE_DIR}/{file}'", timeout=300)
        (out / file).write_bytes(data)
    info([name])


def push(name):
    import adb_client as a
    serial = a.pick_device()
    source = folder(name)
    a.stream(serial, f"shell:{STOP}")
    pull("before-push-" + time.strftime("%Y%m%d-%H%M%S"))
    for file in (XSH, XPSO):
        a.exec_in(serial, f"{AS_APP} 'mkdir -p {DEVICE_DIR} && cat > {DEVICE_DIR}/{file}'", source / file)
        size = a.stream(serial, f"shell:{AS_APP} 'stat -c %s {DEVICE_DIR}/{file}'").decode().strip()
        if size != str((source / file).stat().st_size):
            raise SystemExit(f"{file}: device has {size} bytes, expected {(source / file).stat().st_size}")
    print("Thor now has shader list", name)


def main():
    a = sys.argv[1:]
    if len(a) >= 2 and a[0] == "pull":
        pull(a[1])
    elif len(a) >= 2 and a[0] == "take-pc":
        out = STORE / a[1]
        out.mkdir(parents=True, exist_ok=True)
        for file in (XSH, XPSO):
            shutil.copy2(PC_CACHE / file, out / file)
        info([a[1]])
    elif len(a) >= 2 and a[0] == "info":
        info(a[1:])
    elif len(a) >= 3 and a[0] == "merge":
        merge(a[1], a[2:])
    elif len(a) >= 2 and a[0] == "push":
        push(a[1])
    else:
        print(__doc__)


if __name__ == "__main__":
    main()
