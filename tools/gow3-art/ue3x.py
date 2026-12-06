"""Reads Xbox 360 Unreal Engine 3 packages from the owner's own extracted game files (research tool, PC side).

    tools\\py.cmd tools\\gow3-art\\ue3x.py unpack <package.xxx> <out file>     decompress a fully compressed package
    tools\\py.cmd tools\\gow3-art\\ue3x.py names  <package.xxx> [pattern]      list name-table entries (after decompressing)

Original implementation of LZX decoding (the public format used by cabinet files and by the console's
XMemCompress) and of the package's block table. Output goes where you point it; keep it under private\\work.
Nothing this tool reads or writes belongs in the repository.
"""
import re
import struct
import sys

MIN_MATCH = 2
NUM_CHARS = 256
PRETREE_SYMS = 20
ALIGNED_SYMS = 8
SECONDARY = 249

EXTRA = []
j = 0
for i in range(0, 52, 2):
    EXTRA += [j, j]
    if i != 0 and j < 17:
        j += 1
BASE = []
j = 0
for i in range(51):
    BASE.append(j)
    j += 1 << EXTRA[i]


class Bits:
    """16-bit little-endian words, consumed most significant bit first."""

    def __init__(self, data):
        self.d = data
        self.p = 0
        self.buf = 0
        self.n = 0

    def ensure(self, k):
        while self.n < k:
            if self.p + 1 < len(self.d):
                w = self.d[self.p] | self.d[self.p + 1] << 8
            elif self.p < len(self.d):
                w = self.d[self.p]
            else:
                w = 0
            self.p += 2
            self.buf = (self.buf << 16) | w
            self.n += 16

    def peek(self, k):
        self.ensure(k)
        return (self.buf >> (self.n - k)) & ((1 << k) - 1)

    def drop(self, k):
        self.n -= k
        self.buf &= (1 << self.n) - 1

    def read(self, k):
        if k == 0:
            return 0
        v = self.peek(k)
        self.drop(k)
        return v

    def align16(self):
        self.drop(self.n & 15)


def build(lens):
    """Canonical Huffman table: symbol and length for every prefix of max length."""
    mx = max(lens) if lens else 0
    if mx == 0:
        return None, 0
    table = [0] * (1 << mx)
    code = 0
    for ln in range(1, mx + 1):
        for sym, l in enumerate(lens):
            if l == ln:
                lo = code << (mx - ln)
                span = 1 << (mx - ln)
                entry = sym << 5 | ln
                table[lo:lo + span] = [entry] * span
                code += 1
        code <<= 1
    return table, mx


def sym(bits, tree):
    table, mx = tree
    e = table[bits.peek(mx)]
    bits.drop(e & 31)
    return e >> 5


class Lzx:
    def __init__(self, window_bits=17):
        self.wsize = 1 << window_bits
        slots = 50 if window_bits == 21 else 42 if window_bits == 20 else window_bits << 1
        self.main_syms = NUM_CHARS + slots * 8
        self.win = bytearray(self.wsize)
        self.pos = 0
        self.r = [1, 1, 1]
        self.main_len = [0] * self.main_syms
        self.len_len = [0] * SECONDARY
        self.block_left = 0
        self.block_type = 0
        self.header = False
        self.over = 0  # bytes a match wrote past the end of the previous frame
        self.main = self.length = self.aligned = None

    def read_lens(self, bits, lens, first, last):
        pre = build([bits.read(4) for _ in range(PRETREE_SYMS)])
        x = first
        while x < last:
            z = sym(bits, pre)
            if z == 17:
                n = min(bits.read(4) + 4, last - x)
                lens[x:x + n] = [0] * n
                x += n
            elif z == 18:
                n = min(bits.read(5) + 20, last - x)
                lens[x:x + n] = [0] * n
                x += n
            elif z == 19:
                n = min(bits.read(1) + 4, last - x)
                z = (lens[x] - sym(bits, pre)) % 17
                lens[x:x + n] = [z] * n
                x += n
            else:
                lens[x] = (lens[x] - z) % 17
                x += 1

    def frame(self, data, out_size):
        bits = Bits(data)
        if not self.header:
            if bits.read(1):
                bits.read(16)
                bits.read(16)
            self.header = True
        win, wmask = self.win, self.wsize - 1
        start = self.pos
        left = out_size - self.over
        self.over = 0
        while left > 0:
            if self.block_left == 0:
                self.block_type = bits.read(3)
                self.block_left = bits.read(16) << 8 | bits.read(8)
                if self.block_left == 0 or bits.p > len(bits.d) + 64:
                    raise ValueError('empty block or ran off the input')
                if self.block_type == 2:
                    self.aligned = build([bits.read(3) for _ in range(ALIGNED_SYMS)])
                if self.block_type in (1, 2):
                    self.read_lens(bits, self.main_len, 0, NUM_CHARS)
                    self.read_lens(bits, self.main_len, NUM_CHARS, self.main_syms)
                    self.main = build(self.main_len)
                    self.read_lens(bits, self.len_len, 0, SECONDARY)
                    self.length = build(self.len_len)
                elif self.block_type == 3:
                    if bits.n == 0:
                        bits.ensure(16)
                    bits.n = 0
                    bits.buf = 0
                    self.r = list(struct.unpack_from("<III", bits.d, bits.p))
                    bits.p += 12
                else:
                    raise ValueError("bad block type %d" % self.block_type)
            run = min(self.block_left, left)
            self.block_left -= run
            left -= run
            if self.block_type == 3:
                for _ in range(run):
                    win[self.pos] = bits.d[bits.p]
                    bits.p += 1
                    self.pos = (self.pos + 1) & wmask
                # No padding byte after an odd-length stored block here (seen in GearGame.xxx, block 334).
                continue
            r0, r1, r2 = self.r
            pos = self.pos
            aligned = self.block_type == 2
            main, length = self.main, self.length
            mtable, mmx = main
            while run > 0:
                bits.ensure(mmx)
                e = mtable[(bits.buf >> (bits.n - mmx)) & ((1 << mmx) - 1)]
                bits.drop(e & 31)
                m = e >> 5
                if m < NUM_CHARS:
                    win[pos] = m
                    pos = (pos + 1) & wmask
                    run -= 1
                    continue
                m -= NUM_CHARS
                mlen = m & 7
                if mlen == 7:
                    mlen += sym(bits, length)
                mlen += MIN_MATCH
                slot = m >> 3
                if slot > 2:
                    if not aligned:
                        off = BASE[slot] - 2 + bits.read(EXTRA[slot]) if slot != 3 else 1
                    else:
                        ex = EXTRA[slot]
                        off = BASE[slot] - 2
                        if ex > 3:
                            off += bits.read(ex - 3) << 3
                            off += sym(bits, self.aligned)
                        elif ex == 3:
                            off += sym(bits, self.aligned)
                        elif ex > 0:
                            off += bits.read(ex)
                        else:
                            off = 1
                    r2, r1, r0 = r1, r0, off
                elif slot == 0:
                    off = r0
                elif slot == 1:
                    off = r1
                    r1, r0 = r0, off
                else:
                    off = r2
                    r2, r0 = r0, off
                run -= mlen
                src = (pos - off) & wmask
                for _ in range(mlen):
                    win[pos] = win[src]
                    pos = (pos + 1) & wmask
                    src = (src + 1) & wmask
            if run < 0:  # a match ran past the frame; it belongs to the next one
                self.block_left += run
                left += run
            self.pos = pos
            self.r = [r0, r1, r2]
        self.over = -left
        end = self.pos
        if end > start:
            return bytes(win[start:end])
        return bytes(win[start:]) + bytes(win[:end])


def xmem(chunk, out_size, window_bits=17):
    """One XMemCompress stream: frames of up to 32 KB, each with a small size prefix."""
    lz = Lzx(window_bits)
    out = bytearray()
    p = 0
    while len(out) < out_size and p < len(chunk):
        if chunk[p] == 0xFF:
            usize, csize = struct.unpack_from(">HH", chunk, p + 1)
            p += 5
        else:
            csize = struct.unpack_from(">H", chunk, p)[0]
            usize = 0x8000
            p += 2
        if csize == 0:
            break
        out += lz.frame(chunk[p:p + csize], usize)
        p += csize
    if len(out) != out_size:
        raise ValueError("stream gave %d bytes, wanted %d" % (len(out), out_size))
    return bytes(out)


def unpack(path, limit=None):
    """Fully compressed package: tag, block size, sizes, a table of blocks, then the blocks."""
    with open(path, "rb") as f:
        d = f.read()
    tag, bsize, csize, usize = struct.unpack_from(">IIII", d, 0)
    if tag != 0x9E2A83C1:
        raise ValueError("not a compressed big-endian package")
    count = (usize + bsize - 1) // bsize
    table = [struct.unpack_from(">II", d, 16 + 8 * i) for i in range(count)]
    p = 16 + 8 * count
    out = bytearray()
    for c, u in table:
        out += xmem(d[p:p + c], u)
        p += c
        if limit and len(out) >= limit:
            break
    return bytes(out)


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    if sys.argv[1] == "unpack":
        data = unpack(sys.argv[2])
        open(sys.argv[3], "wb").write(data)
        print(len(data), "bytes")
    elif sys.argv[1] == "names":
        data = unpack(sys.argv[2])
        pat = re.compile(sys.argv[3].encode(), re.I) if len(sys.argv) > 3 else None
        for m in re.finditer(rb"[A-Za-z_][A-Za-z0-9_]{3,63}\x00", data[:8 << 20]):
            s = m.group(0)[:-1]
            if pat is None or pat.search(s):
                print(s.decode())
    return 0


if __name__ == "__main__":
    sys.exit(main())
