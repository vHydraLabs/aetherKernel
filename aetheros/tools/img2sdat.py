#!/usr/bin/env python3
"""Turn a raw partition image into a full block OTA: <name>.transfer.list + <name>.new.dat.

    python3 img2sdat.py product.img out/ product

Transfer list version 4, as LineageOS' own full OTAs: all-zero blocks become
"zero" commands, every other block goes into new.dat through "new" commands
of at most 1024 blocks. Line 2 counts the blocks written, zeroes included
(the same count sdat2img.py checks on the way in).
"""
import os
import sys

BLOCK = 4096
CHUNK = 1024
ZERO = bytes(BLOCK)


def spec(rs):
    nums = [str(x) for r in rs for x in r]
    return f"{len(nums)}," + ",".join(nums)


def main(img, out_dir, name):
    size = os.path.getsize(img)
    if size % BLOCK:
        raise SystemExit(f"{img}: size is not a multiple of {BLOCK}")
    total = size // BLOCK
    zero_ranges, new_cmds = [], []
    run_start = run_zero = None

    def close(end):
        if run_start is None:
            return
        if run_zero:
            zero_ranges.append((run_start, end))
        else:
            for a in range(run_start, end, CHUNK):
                new_cmds.append((a, min(end, a + CHUNK)))

    with open(img, "rb") as f, open(os.path.join(out_dir, f"{name}.new.dat"), "wb") as out:
        for i in range(total):
            blk = f.read(BLOCK)
            z = blk == ZERO
            if run_start is None or z != run_zero:
                close(i)
                run_start, run_zero = i, z
            if not z:
                out.write(blk)
        close(total)

    lines = ["4", str(total), "0", "0"]
    for a, b in new_cmds:
        lines.append(f"new {spec([(a, b)])}")
    for k in range(0, len(zero_ranges), 1024):          # keep each command line short
        lines.append(f"zero {spec(zero_ranges[k:k + 1024])}")
    with open(os.path.join(out_dir, f"{name}.transfer.list"), "w") as t:
        t.write("\n".join(lines) + "\n")
    nz = sum(b - a for a, b in zero_ranges)
    print(f"{name}: {total} blocks, {total - nz} new, {nz} zero")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        raise SystemExit(__doc__)
    main(*sys.argv[1:])
