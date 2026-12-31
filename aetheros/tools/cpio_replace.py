#!/usr/bin/env python3
"""python3 cpio_replace.py <in.cpio> <entry> <new file> <out.cpio>

Rewrites a "newc" cpio archive (an Android ramdisk) with the data of one
regular-file entry replaced; every other entry, and every header field of the
replaced one but its size, is kept byte for byte.
"""
import sys

MAGIC = b"070701"
FIELDS = 13          # c_ino .. c_check, 8 hex digits each


def pad4(n):
    return (4 - n % 4) % 4


def entries(buf):
    off = 0
    while True:
        if buf[off:off + 6] != MAGIC:
            raise SystemExit(f"not a newc cpio at {off}")
        f = [int(buf[off + 6 + 8 * i: off + 14 + 8 * i], 16) for i in range(FIELDS)]
        mode, filesize, namesize = f[1], f[6], f[11]
        name_off = off + 110
        name = buf[name_off:name_off + namesize - 1].decode()
        data_off = name_off + namesize + pad4(110 + namesize)
        end = data_off + filesize + pad4(filesize)
        yield off, name, mode, data_off, filesize, end
        if name == "TRAILER!!!":
            return
        off = end


def main(src, entry, new, dst):
    buf = open(src, "rb").read()
    data = open(new, "rb").read()
    out, found = bytearray(), 0
    for off, name, mode, data_off, size, end in entries(buf):
        if name != entry:
            out += buf[off:end]
            continue
        if mode & 0o170000 != 0o100000:
            raise SystemExit(f"{entry}: not a regular file (mode {mode:o})")
        found += 1
        hdr = bytearray(buf[off:data_off])
        hdr[6 + 8 * 6: 14 + 8 * 6] = b"%08X" % len(data)          # c_filesize
        out += hdr + data + b"\0" * pad4(len(data))
    if found != 1:
        raise SystemExit(f"{entry}: found {found} times in {src}")
    # Whatever followed the trailer (padding to a block) is kept too.
    *_, last_end = list(entries(buf))[-1]
    out += buf[last_end:]
    open(dst, "wb").write(out)
    # Check: same entries in the same order; only the one replaced differs.
    a = [(n, buf[d:d + s]) for _, n, _, d, s, _ in entries(buf)]
    b = [(n, out[d:d + s]) for _, n, _, d, s, _ in entries(bytes(out))]
    if [n for n, _ in a] != [n for n, _ in b]:
        raise SystemExit("entry list changed")
    diff = [n for (n, x), (_, y) in zip(a, b) if x != y]
    if diff != [entry] or b[[n for n, _ in b].index(entry)][1] != data:
        raise SystemExit(f"unexpected changes: {diff}")
    print(f"{dst}: {len(a)} entries, {entry} replaced ({len(data)} bytes)")


if __name__ == "__main__":
    if len(sys.argv) != 5:
        raise SystemExit(__doc__)
    main(*sys.argv[1:])
