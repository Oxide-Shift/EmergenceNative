"""Find the function in one game's generated code that matches a known function of another game.

  tools\\py.cmd tools\\match_functions.py <generated A> <sub_XXXXXXXX> <generated B> [--top N]
  tools\\py.cmd tools\\match_functions.py <generated A> <sub_XXXXXXXX> <generated B> --diff <sub_YYYYYYYY>

Reads the instruction comments ("// mnemonic operands") that the code generator writes into every
DEFINE_REX_FUNC body, takes the opcode sequence of the named function in tree A, and compares it
with every function in tree B of similar length (within 10%, at least 8 instructions), printing the
best ratios (difflib, 1.0 = the same opcode sequence). --diff lists the instructions that differ
between the reference and one candidate, offset by offset.

A ratio alone is not proof. Before using an address (in a hook or a manifest), check what the
function does in context: its callers, the registers its call sites set up, characteristic
instructions (db16cyc runs, constants). Game-neutral; reads only generated code under private/work.
Written by the Gears 2 session, 2026-11-29 (Gears 3 -> Gears 2: LoadMap 0.74, GPU wait set 0.85-0.96).
"""
import argparse
import difflib
import re
from pathlib import Path

DEF = re.compile(r'^DEFINE_REX_FUNC\((sub_[0-9A-F]{8})\)')
INS = re.compile(r'^\t// ([a-z][a-z0-9.+-]*)\b(.*)$')


def functions(gen):
    out = {}
    for f in Path(gen).glob('*.cpp'):
        cur = None
        for line in f.open(encoding='utf-8', errors='replace'):
            m = DEF.match(line)
            if m:
                cur = m.group(1)
                out[cur] = []
                continue
            if cur:
                m = INS.match(line)
                if m:
                    out[cur].append((m.group(1), m.group(2).strip()))
    return out


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument('gen_a')
    p.add_argument('function')
    p.add_argument('gen_b')
    p.add_argument('--top', type=int, default=5)
    p.add_argument('--diff', metavar='sub_YYYYYYYY')
    a = p.parse_args()
    A = functions(a.gen_a)
    B = functions(a.gen_b)
    if a.function not in A:
        raise SystemExit(f'{a.function} is not in {a.gen_a}')
    ref = A[a.function]
    ops = [o for o, _ in ref]
    print(f'{a.function}: {len(ref)} instructions')
    if a.diff:
        for i, ((o1, a1), (o2, a2)) in enumerate(zip(ref, B[a.diff])):
            if o1 != o2 or a1 != a2:
                print(f'  +{4 * i:#06x}  {o1} {a1:40} | {o2} {a2}')
        return
    slack = max(8, len(ref) // 10)
    cands = [(n, v) for n, v in B.items() if abs(len(v) - len(ref)) <= slack]
    scored = sorted(((difflib.SequenceMatcher(None, ops, [o for o, _ in v], autojunk=False).ratio(), n)
                     for n, v in cands), reverse=True)[:a.top]
    for r, n in scored:
        print(f'  {n}  {len(B[n])} instructions  ratio {r:.3f}')


if __name__ == '__main__':
    main()
