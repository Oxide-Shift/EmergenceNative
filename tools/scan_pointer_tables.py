"""Find code addresses that are reached only through pointer tables.

The code generator finds functions by following calls. A function whose address only appears
in a data table (a virtual table, a callback list) and which starts inside what the generator
took for another function is never registered, and the first indirect call to it stops the game
with "Call to invalid or unregistered function at guest address ...". A clean generation log
says nothing about these. This scan lists them so they can be added to the manifest under
[entrypoint.functions] in one go.

  tools\\py.cmd tools\\scan_pointer_tables.py <image.bin> <generated folder> [--toml] [--all]

<image.bin> is the loaded executable image as the title host writes it (for Judgment:
environment variable EN_GOWJ_DUMP_IMAGE, see games/gowj/engine/src/title_main.cpp). It is game
code: keep it in private/work. <generated folder> is the code generator's output; the function
starts are read from the address table in its <name>_init.cpp, and the image and code ranges
from the REX_* defines in its <name>_pch.h.

What it does: walks every 4-byte aligned big-endian word of the image outside the code range
and keeps values that point into the code range, are 4-byte aligned and are not the start of a
generated function.

Left out unless --all is given:
  - references that look like exception scope records: a neighbouring word (within 12 bytes)
    points into the same generated function. Those are resume points and handlers, which are
    jumped to and are not functions;
  - references with no pointer to a generated function within two words of them: a real table
    holds other function pointers, a lone value is nearly always a number that looks like one;
  - targets whose first word is zero (padding, not code).

Output per target: number of table references, the first one, the generated function it lies
in with the offset, and the first instruction word. --toml prints manifest lines instead.
The result is a list of candidates, not proof: a data word can look like a code address.
"""
import argparse
import bisect
import re
import struct
import sys
from collections import defaultdict
from pathlib import Path


def bounds(generated):
    """Image and code ranges from the REX_* defines the generator writes into <name>_pch.h.
    (The loaded image keeps no PE header: its first page is zero.)"""
    found = {}
    for header in Path(generated).glob("*_pch.h"):
        for m in re.finditer(r"#define REX_(IMAGE|CODE)_(BASE|SIZE) (0x[0-9A-Fa-f]+)",
                             header.read_text(encoding="utf-8", errors="replace")):
            found[m.group(1) + m.group(2)] = int(m.group(3), 16)
    if len(found) != 4:
        raise SystemExit(f"REX_IMAGE_BASE/SIZE and REX_CODE_BASE/SIZE not found in {generated}\\*_pch.h")
    return found


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("image")
    p.add_argument("generated")
    p.add_argument("--toml", action="store_true", help="print manifest lines")
    p.add_argument("--all", action="store_true", help="keep scope-record look-alikes and zero-word targets")
    a = p.parse_args()
    b = bounds(a.generated)
    base = b["IMAGEBASE"]
    image = Path(a.image).read_bytes()[:b["IMAGESIZE"]]  # a dump may run on past the image

    # Function starts: the address table in <name>_init.cpp, "{ 0x822A0000, sub_822A0000 },".
    starts = set()
    for source in Path(a.generated).glob("*_init.cpp"):
        for m in re.finditer(r"\{ 0x([0-9A-Fa-f]{8}), \w+ \}", source.read_text(encoding="utf-8", errors="replace")):
            starts.add(int(m.group(1), 16))
    if not starts:
        raise SystemExit(f"No function address table found in {a.generated}\\*_init.cpp")
    ordered = sorted(starts)

    code = [(b["CODEBASE"], b["CODEBASE"] + b["CODESIZE"])]
    print(f"# image {base:08X}..{base + len(image):08X}, code {code[0][0]:08X}..{code[0][1]:08X}, "
          f"{len(starts):,} generated functions", file=sys.stderr)

    def in_code(v):
        return any(lo <= v < hi for lo, hi in code)

    def owner(v):
        i = bisect.bisect_right(ordered, v) - 1
        return ordered[i] if i >= 0 else None

    words = struct.unpack(f">{len(image) // 4}I", image[:len(image) // 4 * 4])
    lo_all, hi_all = min(lo for lo, _ in code), max(hi for _, hi in code)
    refs = defaultdict(list)
    skipped_scope = skipped_alone = 0
    for i, v in enumerate(words):
        if not (lo_all <= v < hi_all) or v & 3 or v in starts or not in_code(v):
            continue
        at = base + i * 4
        if in_code(at):
            continue
        if not a.all:
            mine = owner(v)
            near = [words[j] for j in range(max(0, i - 3), min(len(words), i + 4)) if j != i]
            if any(lo_all <= n < hi_all and owner(n) == mine and n not in starts for n in near):
                skipped_scope += 1
                continue
            # A real table holds other function pointers too. Without one within two words the
            # value is almost always a number that happens to look like a code address (on
            # Judgment's image: cipher tables, floats, and 229 words in the writable data).
            if not any(words[j] in starts for j in range(max(0, i - 2), min(len(words), i + 3)) if j != i):
                skipped_alone += 1
                continue
        refs[v].append(at)

    shown = 0
    for target in sorted(refs):
        first = words[(target - base) // 4] if target - base < len(image) else 0
        if first == 0 and not a.all:
            continue
        inside = owner(target)
        where = f"inside sub_{inside:08X} (+0x{target - inside:X})" if inside else "before the first function"
        note = f"{len(refs[target])} table ref(s), first at 0x{refs[target][0]:08X}; {where}; first word {first:08X}"
        print(f"0x{target:08X} = {{}}   # {note}" if a.toml else f"{target:08X}  {note}")
        shown += 1
    print(f"# {shown} target(s); left out: {skipped_scope} reference(s) as scope-record look-alikes, "
          f"{skipped_alone} with no function pointer beside them (--all shows them)", file=sys.stderr)


if __name__ == "__main__":
    main()
