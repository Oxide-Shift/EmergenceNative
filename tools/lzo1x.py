"""LZO1X decompression (game-neutral helper, PC side research tools).

Older Xbox 360 Unreal Engine 3 packages (Gears of War, package version 374, licensee 0) store their chunks with LZO1X
(package compression flag 2) instead of the console's LZX. Original implementation of the public LZO1X
stream format; it only decompresses.

    import lzo1x; data = lzo1x.decompress(block, expected_size)
"""


def decompress(src, out_len):
    out = bytearray()
    ip = 0

    def copy_match(m_pos, n):
        if m_pos < 0:
            raise ValueError("LZO1X: match before the start of the output")
        for k in range(n):
            out.append(out[m_pos + k])

    def literals(n):
        nonlocal ip
        out.extend(src[ip:ip + n])
        ip += n

    def run_length(t, base):
        nonlocal ip
        while src[ip] == 0:
            t += 255
            ip += 1
        t += base + src[ip]
        ip += 1
        return t

    t = src[0]
    state = "literal"
    if t > 17:
        ip = 1
        t -= 17
        if t < 4:
            state = "next"
        else:
            literals(t)
            state = "first"

    while True:
        if state == "literal":
            t = src[ip]
            ip += 1
            if t >= 16:
                state = "match"
                continue
            if t == 0:
                t = run_length(0, 15)
            literals(t + 3)
            state = "first"
            continue
        if state == "first":
            t = src[ip]
            ip += 1
            if t < 16:
                m_pos = len(out) - (1 + 0x0800) - (t >> 2) - (src[ip] << 2)
                ip += 1
                copy_match(m_pos, 3)
                state = "done"
                continue
            state = "match"
            continue
        if state == "next":
            literals(t)
            t = src[ip]
            ip += 1
            state = "match"
            continue
        if state == "match":
            if t >= 64:
                m_pos = len(out) - 1 - ((t >> 2) & 7) - (src[ip] << 3)
                ip += 1
                copy_match(m_pos, (t >> 5) + 1)
            elif t >= 32:
                t &= 31
                if t == 0:
                    t = run_length(0, 31)
                m_pos = len(out) - 1 - ((src[ip] | (src[ip + 1] << 8)) >> 2)
                ip += 2
                copy_match(m_pos, t + 2)
            elif t >= 16:
                m_pos = len(out) - ((t & 8) << 11)
                t &= 7
                if t == 0:
                    t = run_length(0, 7)
                m_pos -= (src[ip] | (src[ip + 1] << 8)) >> 2
                ip += 2
                if m_pos == len(out):
                    break   # end of stream
                copy_match(m_pos - 0x4000, t + 2)
            else:
                m_pos = len(out) - 1 - (t >> 2) - (src[ip] << 2)
                ip += 1
                copy_match(m_pos, 2)
            state = "done"
            continue
        if state == "done":
            t = src[ip - 2] & 3
            state = "literal" if t == 0 else "next"
            continue

    if len(out) != out_len:
        raise ValueError("LZO1X: stream gave %d bytes, wanted %d" % (len(out), out_len))
    return bytes(out)
