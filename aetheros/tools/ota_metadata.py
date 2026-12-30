#!/usr/bin/env python3
"""Read or change the post-build timestamp of a block OTA's metadata.

    python3 ota_metadata.py show <metadata.pb>
    python3 ota_metadata.py set-timestamp <metadata> <metadata.pb> <unix-seconds>

metadata is "key=value" text (post-timestamp=...). metadata.pb is OtaMetadata
(build/make/tools/releasetools/ota_metadata.proto): field 6 postcondition is a
DeviceState whose field 4 is the timestamp (int64). The protobuf is edited
field by field, so every other byte stays as it was.
"""
import sys


def varint(b, i):
    v = s = 0
    while True:
        c = b[i]; i += 1
        v |= (c & 0x7f) << s; s += 7
        if c < 0x80:
            return v, i


def enc_varint(v):
    out = bytearray()
    while True:
        c = v & 0x7f; v >>= 7
        out.append(c | (0x80 if v else 0))
        if not v:
            return bytes(out)


def fields(b):
    """[(field, wiretype, raw_key, value)] where value is int (varint) or bytes."""
    i, out = 0, []
    while i < len(b):
        start = i
        key, i = varint(b, i)
        f, wt = key >> 3, key & 7
        if wt == 0:
            v, i = varint(b, i)
        elif wt == 2:
            n, i = varint(b, i)
            v = b[i:i + n]; i += n
        elif wt == 1:
            v = b[i:i + 8]; i += 8
        elif wt == 5:
            v = b[i:i + 4]; i += 4
        else:
            raise ValueError(f"wire type {wt}")
        out.append((f, wt, b[start:start + len(enc_varint(key))], v))
    return out


def encode(fs):
    out = bytearray()
    for f, wt, key, v in fs:
        out += key
        if wt == 0:
            out += enc_varint(v)
        elif wt == 2:
            out += enc_varint(len(v)) + v
        else:
            out += v
    return bytes(out)


def post(b):
    ps = [v for f, wt, _, v in fields(b) if f == 6 and wt == 2]
    if len(ps) != 1:
        raise SystemExit("no postcondition in metadata.pb")
    ts = [v for f, wt, _, v in fields(ps[0]) if f == 4 and wt == 0]
    return ts[0] if ts else None


def set_ts(b, ts):
    out = []
    for f, wt, key, v in fields(b):
        if f == 6 and wt == 2:
            inner = [(g, w, k, ts if (g == 4 and w == 0) else x) for g, w, k, x in fields(v)]
            v = encode(inner)
        out.append((f, wt, key, v))
    return encode(out)


def main():
    if sys.argv[1] == "show":
        print(post(open(sys.argv[2], "rb").read()))
    elif sys.argv[1] == "set-timestamp":
        text, pb, ts = sys.argv[2], sys.argv[3], int(sys.argv[4])
        lines = open(text).read().split("\n")
        n = sum(l.startswith("post-timestamp=") for l in lines)
        if n != 1:
            raise SystemExit("no post-timestamp in metadata")
        open(text, "w").write("\n".join(f"post-timestamp={ts}" if l.startswith("post-timestamp=") else l for l in lines))
        b = open(pb, "rb").read()
        new = set_ts(b, ts)
        if post(new) != ts:
            raise SystemExit("metadata.pb: timestamp not set")
        open(pb, "wb").write(new)
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main()
