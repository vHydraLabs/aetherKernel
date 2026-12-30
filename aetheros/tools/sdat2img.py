#!/usr/bin/env python3
"""Rebuild a raw partition image from a full block OTA (<part>.transfer.list + <part>.new.dat).

    python3 sdat2img.py system.transfer.list system.new.dat system.img

Full OTAs (what LineageOS ships) only use "erase", "zero" and "new"; anything
else means an incremental OTA, which this tool refuses. Blocks are 4096 bytes.
Data for "new" commands is read from new.dat in order.
"""
import sys

BLOCK = 4096


def ranges(spec):
    nums = [int(x) for x in spec.split(",")]
    if nums[0] != len(nums) - 1 or nums[0] % 2:
        raise ValueError(f"bad range {spec[:40]}")
    return list(zip(nums[1::2], nums[2::2]))


def main(transfer_list, new_dat, out_img):
    with open(transfer_list) as f:
        lines = [l.strip() for l in f if l.strip()]
    version, to_write = int(lines[0]), int(lines[1])   # line 2: blocks that carry data
    if version < 3:
        raise SystemExit(f"transfer list version {version} is not supported")
    cmds = lines[4:]                       # v3+: version, blocks written, stash entries, max stash
    # The image ends at the last block any command touches.
    size = max(b for c in cmds for _, b in ranges(c.split(" ", 1)[1]))
    with open(new_dat, "rb") as src, open(out_img, "wb") as out:
        out.truncate(size * BLOCK)
        written = 0
        for c in cmds:
            op, arg = c.split(" ", 1)
            if op in ("erase", "zero"):
                if op == "zero":           # counted as written; the image starts zero-filled
                    written += sum(b - a for a, b in ranges(arg))
                continue
            if op != "new":
                raise SystemExit(f"'{op}' found: incremental OTAs are not supported")
            for a, b in ranges(arg):
                n = (b - a) * BLOCK
                data = src.read(n)
                if len(data) != n:
                    raise SystemExit("new.dat ended early")
                out.seek(a * BLOCK)
                out.write(data)
                written += b - a
        if src.read(1):
            raise SystemExit("new.dat has data left over")
    if written != to_write:
        raise SystemExit(f"wrote {written} blocks, the list announces {to_write}")
    print(f"{out_img}: {size} blocks, {written} written")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        raise SystemExit(__doc__)
    main(*sys.argv[1:])
