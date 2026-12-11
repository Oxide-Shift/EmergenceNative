"""Read-only look into a running recompiled UE3 game on this PC (Windows reference build): finds the engine's
name table (GNames) and object table (GObjObjects) in guest memory and lists objects, classes and properties by
name. Game-neutral (Judgment first; Gears 1-3 run the same engine family). Diagnosis only: nothing is written to
the game, and it only reads the process's memory (ReadProcessMemory).

  ue3_probe.py tables  --exe gowj [--refresh]     find GNames / GObjObjects and the UObject layout
  ue3_probe.py find    --exe gowj <text>          live objects whose name contains <text>, with full names
  ue3_probe.py props   --exe gowj <class name>    a class's fields and properties with offsets, superclasses too
  ue3_probe.py get     --exe gowj Class.Prop ...  an int property's value in every live instance of the class
  ue3_probe.py dump    --exe gowj <object> [n]    first n bytes of an object (name or 8-digit address)
  ue3_probe.py read    --exe gowj <addr> [n]      n bytes of guest memory at a guest address
  ue3_probe.py found   --exe gowj                 Judgment only: the COG tags in the profile's own record

What it learns, all from the game itself (the same steps as the game-side reader, games/common/ue3_reader.h):
  GNames       a block of pointers to name entries; entry 0 "None", entry 1 "ByteProperty"; the string's place
               in an entry (Judgment: +8).
  GObjObjects  a page-aligned block of object pointers whose objects hold their own slot number (Judgment:
               index +0x20, name +0x2c, outer +0x28, class +0x34). Freed slots keep stale pointers, so an
               object counts only while it holds its slot number.
  UStruct      children, UField.Next and SuperStruct (from Actor); UProperty.Offset from Core.Object's own
               properties ObjectInternalInteger and Outer (Judgment: +0x44, +0x3c, +0x40, +0x54).
Judgment's record, for comparison when porting: the found tags are the profile settings DiscoverFound1/2
(ids 61/62; OnlinePlayerStorage.ProfileSettings TArray at +0x48 of 24-byte entries {owner, id, type, value};
ProfileMappings at +0x54 names the ids); tag N is bit N % 32 of DiscoverFound1 when N < 32, else of
DiscoverFound2 (GearProfileSettings.HasDiscoverableBeenFound's script). The section being played is
GearGRI_SP.ChapterNum.

Guest memory: the SDK maps the 4 GB guest space at a base it logs ("Guest memory mapped at virtual base ...",
0x100000000 on this PC); --base overrides. All guest values are big-endian.
The tables found are cached in private/work/ue3-probe/<exe>.json and reused while object 1 still holds its
slot number at the cached place.
"""
import argparse
import ctypes
import ctypes.wintypes as wt
import json
import os
import re
import struct
import subprocess
import sys
from pathlib import Path

R = Path(__file__).resolve().parents[2]
CACHE = R / "private" / "work" / "ue3-probe"

k32 = ctypes.WinDLL("kernel32", use_last_error=True)
PROCESS_VM_READ, PROCESS_QUERY_INFORMATION = 0x10, 0x400
MEM_COMMIT = 0x1000
READABLE = {0x02, 0x04, 0x08, 0x20, 0x40, 0x80}


class MBI(ctypes.Structure):
    _fields_ = [("BaseAddress", ctypes.c_void_p), ("AllocationBase", ctypes.c_void_p), ("AllocationProtect", wt.DWORD),
                ("PartitionId", wt.WORD), ("RegionSize", ctypes.c_size_t), ("State", wt.DWORD), ("Protect", wt.DWORD),
                ("Type", wt.DWORD)]


k32.OpenProcess.restype = wt.HANDLE
k32.VirtualQueryEx.argtypes = [wt.HANDLE, ctypes.c_void_p, ctypes.POINTER(MBI), ctypes.c_size_t]
k32.ReadProcessMemory.argtypes = [wt.HANDLE, ctypes.c_void_p, ctypes.c_void_p, ctypes.c_size_t,
                                  ctypes.POINTER(ctypes.c_size_t)]


class Guest:
    def __init__(self, pid, base):
        self.h = k32.OpenProcess(PROCESS_VM_READ | PROCESS_QUERY_INFORMATION, False, pid)
        if not self.h:
            raise SystemExit(f"cannot open process {pid} (error {ctypes.get_last_error()})")
        self.base = base
        self._cache = {}

    def read(self, ga, n):
        buf = ctypes.create_string_buffer(n)
        got = ctypes.c_size_t()
        if not k32.ReadProcessMemory(self.h, ctypes.c_void_p(self.base + ga), buf, n, ctypes.byref(got)):
            return None
        return buf.raw[:got.value]

    def u32(self, ga):
        page = ga & ~0xFFF
        b = self._cache.get(page)
        if b is None:
            b = self.read(page, 0x1000) or b""
            if len(self._cache) > 4096:
                self._cache.clear()
            self._cache[page] = b
        o = ga - page
        return struct.unpack(">I", b[o:o + 4])[0] if o + 4 <= len(b) else None

    def regions(self, lo=0, hi=0x100000000):
        """Committed readable guest ranges (guest addresses) within [lo, hi)."""
        a = self.base + lo
        end = self.base + hi
        mbi = MBI()
        while a < end:
            if not k32.VirtualQueryEx(self.h, ctypes.c_void_p(a), ctypes.byref(mbi), ctypes.sizeof(mbi)):
                break
            rb, rs = mbi.BaseAddress or 0, mbi.RegionSize
            if mbi.State == MEM_COMMIT and (mbi.Protect & 0xFF) in READABLE:
                s, e = max(rb, a), min(rb + rs, end)
                yield s - self.base, e - s
            a = rb + rs

    def cstr(self, ga, n=96):
        b = self.read(ga, n) or b""
        return b.split(b"\0", 1)[0].decode("latin-1")


def find_pid(exe):
    out = subprocess.run(["tasklist", "/FI", f"IMAGENAME eq {exe}.exe", "/FO", "CSV", "/NH"], capture_output=True,
                         text=True).stdout
    pids = [int(l.split('","')[1]) for l in out.splitlines() if l.startswith('"')]
    if len(pids) != 1:
        raise SystemExit(f"{exe}.exe: {len(pids)} processes running, need exactly one")
    return pids[0]


def chunks(g, lo, hi, size=1 << 22):
    for start, length in g.regions(lo, hi):
        o = 0
        while o < length:
            n = min(size, length - o)
            data = g.read(start + o, n + 64)  # small overlap for matches across the edge
            if data:
                yield start + o, data
            o += n


def find_names(g):
    """GNames: a pointer array whose entries point to FNameEntry records; entry 0 is "None" and entry 1
    "ByteProperty" (the engine's hard-coded names). Returns (array data address, string offset in an entry)."""
    hits = []
    for at, data in chunks(g, 0, 0x100000000):
        for m in re.finditer(rb"\0ByteProperty\0", data):
            hits.append(at + m.start() + 1)
    print(f"  'ByteProperty' strings: {len(hits)}", flush=True)
    want = {}
    for h in hits:
        for k in range(4, 33, 4):
            want[struct.pack(">I", h - k)] = (h, k)
    found = []
    for at, data in chunks(g, 0, 0x100000000):
        for key, (h, k) in want.items():
            i = data.find(key)
            while i >= 0:
                if i % 4 == 0 and i >= 4:
                    p0 = struct.unpack(">I", data[i - 4:i])[0]
                    if g.cstr(p0 + k, 8) == "None":
                        found.append((at + i - 4, k))
                i = data.find(key, i + 1)
    return found


class UE3:
    def __init__(self, g, t):
        self.g, self.t = g, t
        self.names_data, self.name_off = t["names_data"], t["name_off"]

    def name(self, idx, number=0):
        p = self.g.u32(self.names_data + 4 * idx) if 0 <= idx < self.t["names_num"] else None
        s = self.g.cstr(p + self.name_off) if p else f"<name {idx}>"
        return s if not number else f"{s}_{number - 1}"

    def objects(self):
        d, n = self.t["objects_data"], self.t["objects_num"]
        raw = self.g.read(d, 4 * n) or b""
        return [struct.unpack(">I", raw[4 * i:4 * i + 4])[0] for i in range(len(raw) // 4)]

    def obj_name(self, o):
        return self.name(self.g.u32(o + self.t["off_name"]) or 0, self.g.u32(o + self.t["off_name"] + 4) or 0)

    def full_name(self, o):
        parts = []
        cur, guard = o, 0
        while cur and guard < 16:
            parts.append(self.obj_name(cur))
            cur = self.g.u32(cur + self.t["off_outer"])
            guard += 1
        cls = self.g.u32(o + self.t["off_class"])
        return f"{self.obj_name(cls) if cls else '?'} {'.'.join(reversed(parts))}"


def used_slots(g, data, limit=0x100000):
    """Pointer slots in use in a fixed-size table (Judgment keeps GNames and GObjObjects in fixed blocks, with
    empty slots in between): one past the last non-zero slot, read in pieces."""
    last, step = -1, 0x10000
    for s in range(0, limit, step):
        raw = g.read(data + 4 * s, 4 * step) or b""
        for i in range(len(raw) // 4 - 1, -1, -1):
            if raw[4 * i:4 * i + 4] != b"\0\0\0\0":
                last = s + i
                break
    return last + 1


def find_objects_block(g, names_data, name_off):
    """GObjObjects as a pointer block: slot i points to an object that holds i at a fixed offset, and the
    object's FName (a little further on) names a real entry; object 1 is the "Object" class."""
    def name(i):
        p = g.u32(names_data + 4 * i) if 0 <= i < 0x200000 else None
        return g.cstr(p + name_off, 48) if p else None
    isptr = lambda p: p and 0x30000000 <= p < 0xA0000000
    for at, length in g.regions(0, 0x82000000):
        for page in range(at, at + length, 0x1000):
            b = g.read(page, 64)
            if not b:
                continue
            w = struct.unpack(">16I", b)
            if not all(isptr(x) for x in w[1:6]):
                continue
            for oi in range(4, 0x40, 4):
                if all(g.u32(w[i] + oi) == i for i in (1, 2, 3, 4, 5)):
                    for on in range(oi + 4, 0x60, 4):
                        if name(g.u32(w[1] + on) or 0) == "Object":
                            return page, oi, on
    return None


def tables(g, exe, refresh=False):
    CACHE.mkdir(parents=True, exist_ok=True)
    cf = CACHE / f"{exe}.json"
    if cf.exists() and not refresh:
        t = json.loads(cf.read_text())
        p1 = g.u32(t["objects_data"] + 4)
        if p1 and g.u32(p1 + t["off_index"]) == 1:
            return t
    print("searching guest memory for the name table...", flush=True)
    cands = find_names(g)
    print("  name table candidates:", [(hex(a), k) for a, k in cands], flush=True)
    if not cands:
        raise SystemExit("name table not found")
    names_data, k = cands[0]
    t = {"names_data": names_data, "name_off": k, "names_num": used_slots(g, names_data, 0x200000)}
    print(f"  GNames block {names_data:#x}: {t['names_num']} slots, string at +{k}", flush=True)
    ob = find_objects_block(g, names_data, k)
    if not ob:
        raise SystemExit("object table not found")
    t["objects_data"], t["off_index"], t["off_name"] = ob
    t["objects_num"] = used_slots(g, t["objects_data"])
    if t["names_data"] > t["objects_data"]:  # the blocks sit back to back: the object block ends where names start
        t["objects_num"] = min(t["objects_num"], (t["names_data"] - t["objects_data"]) // 4)
    print(f"  GObjObjects block {t['objects_data']:#x}: {t['objects_num']} slots; Index +{t['off_index']:#x}, "
          f"Name +{t['off_name']:#x}", flush=True)
    # Class and Outer: UE3 keeps Outer just before Name and Class just after it (Name is 8 bytes); checked here:
    # the class of object 1 ("Object", a class) must be named "Class", and its outer "Core".
    u = UE3(g, {**t, "off_class": t["off_name"] + 8, "off_outer": t["off_name"] - 4})
    o1 = u.objects()[1]
    cls, outer = g.u32(o1 + t["off_name"] + 8), g.u32(o1 + t["off_name"] - 4)
    print(f"  object 1: class {u.obj_name(cls) if cls else None}, outer {u.obj_name(outer) if outer else None}")
    t["off_class"], t["off_outer"] = t["off_name"] + 8, t["off_name"] - 4
    cf.write_text(json.dumps(t, indent=1))
    return t


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("cmd", choices=["tables", "find", "props", "dump", "read", "get", "found"])
    ap.add_argument("args", nargs="*")
    ap.add_argument("--exe", default="gowj")
    ap.add_argument("--base", type=lambda s: int(s, 0), default=0x100000000)
    ap.add_argument("--refresh", action="store_true")
    a = ap.parse_args()
    g = Guest(find_pid(a.exe), a.base)
    if a.cmd == "read":
        ga, n = int(a.args[0], 16), int(a.args[1]) if len(a.args) > 1 else 64
        b = g.read(ga, n) or b""
        for i in range(0, len(b), 16):
            print(f"{ga + i:08x}  " + " ".join(b[i + j:i + j + 4].hex() for j in range(0, 16, 4)))
        return
    t = tables(g, a.exe, a.refresh)
    if a.cmd == "tables":
        print(json.dumps(t, indent=1))
        return
    u = UE3(g, t)
    if a.cmd == "find":
        text = a.args[0].lower()
        for i, o in enumerate(u.objects()):
            if o and text in u.obj_name(o).lower() and g.u32(o + t["off_index"]) == i:
                print(f"{o:08x}  #{i:<7} {u.full_name(o)}")
    elif a.cmd == "dump":
        target = a.args[0]
        n = int(a.args[1]) if len(a.args) > 1 else 256
        o = int(target, 16) if re.fullmatch(r"[0-9a-fA-F]{8}", target) else next(
            (x for x in u.objects() if x and u.obj_name(x) == target), None)
        if not o:
            raise SystemExit("no such object")
        print(u.full_name(o))
        b = g.read(o, n) or b""
        for i in range(0, len(b), 16):
            print(f"+{i:03x}  " + " ".join(b[i + j:i + j + 4].hex() for j in range(0, 16, 4)))
    elif a.cmd == "get":
        # get <Class.Property> ...: the int value in every live (non-default) object of that class or a subclass
        objs = u.objects()
        for spec in a.args:
            cname, pname = spec.split(".")
            cls = find_class(g, u, objs, cname)
            lay = struct_layout(g, u, cls)
            prop = next((p for p in children(g, u, cls, lay) if u.obj_name(p) == pname), None)
            if not prop:
                print(spec, "no such property")
                continue
            off = g.u32(prop + lay["prop_offset"])
            for o in live_instances(g, u, objs, cls, lay):
                print(f"{spec} @+{off:#x}  {u.full_name(o)}: {g.u32(o + off)}")
    elif a.cmd == "found":
        # Judgment's own record: profile settings DiscoverFound1/2 (ids 61/62); tag N is bit N%32 of Found1 if
        # N < 32, else of Found2 (GearProfileSettings.HasDiscoverableBeenFound)
        objs = u.objects()
        prof = next(o for o in objs if o and u.obj_name(o).startswith("GearProfileSettings_"))
        vals = profile_ints(g, prof)
        f1, f2 = vals.get(61, 0), vals.get(62, 0)
        found = [n for n in range(1, 49) if ((f1 if n < 32 else f2) >> (n % 32)) & 1]
        print(f"{u.full_name(prof)}: DiscoverFound1 {f1:#010x} DiscoverFound2 {f2:#010x} -> found {found}")
    elif a.cmd == "props":
        cname = a.args[0]
        cls = next((o for i, o in enumerate(u.objects()) if o and u.obj_name(o) == cname
                    and u.obj_name(g.u32(o + t["off_class"]) or 0) == "Class"), None)
        if not cls:
            raise SystemExit("no such class")
        lay = struct_layout(g, u, cls)
        print(f"{u.full_name(cls)}  layout {lay}")
        chain = cls
        while chain:
            for p in children(g, u, chain, lay):
                pc = u.obj_name(g.u32(p + t["off_class"]) or 0)
                off = g.u32(p + lay["prop_offset"]) if lay.get("prop_offset") else None
                print(f"  +{off if off is not None else -1:#06x}  {pc:<16} {u.obj_name(p)}   ({p:08x})")
            chain = g.u32(chain + lay["super"]) if lay.get("super") else 0
            if chain:
                print(f" -- super {u.full_name(chain)}")


_LAYOUT = {}


def struct_layout(g, u, cls):
    """Learnt once, from Engine.Actor (present in every UE3 game, with many properties), then reused."""
    if not _LAYOUT:
        _LAYOUT.update(learn_struct_layout(g, u, find_class(g, u, u.objects(), "Actor")))
    return _LAYOUT


def learn_struct_layout(g, u, cls):
    """UStruct offsets learnt from a class: Children (first field, whose Outer is the class), UField.Next (the
    field after it, same Outer), SuperStruct (a class object), UProperty.Offset (a small int that grows along
    the chain)."""
    t = u.t
    lay = {}
    for oc in range(0x3c, 0x100, 4):
        c = g.u32(cls + oc)
        if c and 0x30000000 <= c < 0xA0000000 and g.u32(c + t["off_outer"]) == cls and g.u32(c + t["off_index"]):
            lay["children"] = oc
            break
    first = g.u32(cls + lay["children"])
    for on in range(0x3c, 0x60, 4):
        n = g.u32(first + on)
        if n and 0x30000000 <= n < 0xA0000000 and g.u32(n + t["off_outer"]) == cls:
            lay["next"] = on
            break
    for os_ in range(0x3c, lay["children"], 4):
        s = g.u32(cls + os_)
        if s and 0x30000000 <= s < 0xA0000000 and u.obj_name(g.u32(s + t["off_class"]) or 0) == "Class":
            lay["super"] = os_
            break
    # UProperty.Offset: Core.Object's own properties ObjectInternalInteger and Outer must hold the offsets
    # already found for those fields.
    obj = find_class(g, u, u.objects(), "Object")
    known = {"ObjectInternalInteger": t["off_index"], "Outer": t["off_outer"]}
    props = {u.obj_name(p): p for p in children(g, u, obj, lay) if u.obj_name(p) in known}
    for oo in range(0x40, 0x90, 4):
        if len(props) == 2 and all(g.u32(props[k] + oo) == v for k, v in known.items()):
            lay["prop_offset"] = oo
            break
    return lay


def find_class(g, u, objs, cname):
    cls = next((o for o in objs if o and u.obj_name(o) == cname
                and u.obj_name(g.u32(o + u.t["off_class"]) or 0) == "Class"), None)
    if not cls:
        raise SystemExit(f"no class {cname}")
    return cls


def is_a(g, u, cls, target, lay):
    n = 0
    while cls and n < 64:
        if cls == target:
            return True
        cls, n = g.u32(cls + lay["super"]), n + 1
    return False


def live_instances(g, u, objs, cls, lay):
    for i, o in enumerate(objs):
        if not o or g.u32(o + u.t["off_index"]) != i:
            continue
        c = g.u32(o + u.t["off_class"])
        if c and is_a(g, u, c, cls, lay) and not u.obj_name(o).startswith("Default__"):
            yield o


def profile_ints(g, prof):
    """OnlinePlayerStorage.ProfileSettings (TArray at +0x48 in Judgment): 24-byte entries
    {Owner, PropertyId, Type, Value...}; returns id -> 32-bit value."""
    d, n = struct.unpack(">II", g.read(prof + 0x48, 8))
    raw = g.read(d, 24 * n) or b""
    return {struct.unpack(">I", raw[i + 4:i + 8])[0]: struct.unpack(">I", raw[i + 12:i + 16])[0]
            for i in range(0, len(raw), 24)}


def children(g, u, s, lay):
    p, n = g.u32(s + lay["children"]), 0
    while p and n < 2000:
        yield p
        p, n = g.u32(p + lay["next"]), n + 1


if __name__ == "__main__":
    main()
