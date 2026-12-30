#!/usr/bin/env python3
"""Write an OTA zip from LineageOS' zip with some entries replaced.

    python3 assemble_zip.py <lineage.zip> <dir with replacements> <out.zip> <entry>...

Each <entry> is read from <dir>/<entry>. Entries keep LineageOS' order and
storage (stored or deflated); the archive comment is left empty for
sign_ota.py. The "ota-property-files" value in META-INF/com/android/metadata
and metadata.pb (offset:size of both metadata entries) is recomputed for the
new zip, padded to the same length as before, and checked after writing.
"""
import os
import re
import sys
import zipfile

META = "META-INF/com/android/metadata"
META_PB = "META-INF/com/android/metadata.pb"


def main(src, rdir, out, names):
    zin = zipfile.ZipFile(src)
    infos = zin.infolist()
    if [i.filename for i in infos[:2]] != [META, META_PB]:
        raise SystemExit("expected the metadata entries first")
    data = {n: open(os.path.join(rdir, n), "rb").read() for n in names}
    for n in names:
        if n not in zin.namelist():
            raise SystemExit(f"{n} is not in {src}")
    meta = data.get(META) or zin.read(META)
    pb = data.get(META_PB) or zin.read(META_PB)
    old = re.search(rb"ota-property-files=([^\n]*)", meta).group(1)
    if old not in pb:
        raise SystemExit("metadata.pb does not carry the same ota-property-files")
    # Local header: 30 bytes + name, no extra field (as zipfile writes them).
    m_off = 30 + len(META)
    pb_off = m_off + len(meta) + 30 + len(META_PB)
    new = f"metadata:{m_off}:{len(meta)},metadata.pb:{pb_off}:{len(pb)}".encode()
    if len(new) > len(old):
        raise SystemExit("ota-property-files grew")
    new = new.ljust(len(old))
    meta, pb = meta.replace(old, new), pb.replace(old, new)

    with zipfile.ZipFile(out, "w", allowZip64=True) as zout:
        for i in infos:
            n = i.filename
            body = meta if n == META else pb if n == META_PB else data[n] if n in data else None
            zi = zipfile.ZipInfo(n, date_time=i.date_time)
            zi.compress_type = i.compress_type
            zi.external_attr = i.external_attr
            zi.create_system = i.create_system
            if body is None:
                with zin.open(i) as f, zout.open(zi, "w", force_zip64=i.file_size > 0x7fffffff) as g:
                    while chunk := f.read(1 << 20):
                        g.write(chunk)
            else:
                zout.writestr(zi, body)
    # Check: the offsets point at the metadata entries' data.
    raw = open(out, "rb")
    for name, off, size in ((META, m_off, len(meta)), (META_PB, pb_off, len(pb))):
        raw.seek(off)
        if raw.read(size) != (meta if name == META else pb):
            raise SystemExit(f"{name} is not at {off} in {out}")
    print(f"{out}: {len(infos)} entries, {len(names)} replaced")


if __name__ == "__main__":
    if len(sys.argv) < 5:
        raise SystemExit(__doc__)
    main(sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4:])
