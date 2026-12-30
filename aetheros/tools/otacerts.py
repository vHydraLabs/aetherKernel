#!/usr/bin/env python3
"""python3 otacerts.py <lineage otacerts.zip> <aetheros releasekey.x509.pem> <out otacerts.zip>

LineageOS' certificates plus aetherOS' release certificate, as the zip of PEM
files RecoverySystem.verifyPackage() reads from /system/etc/security.
"""
import sys
import zipfile

src, cert, dst = sys.argv[1:]
when = (2009, 1, 1, 0, 0, 0)
with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, "w") as zout:
    for i in zin.infolist():
        zout.writestr(zipfile.ZipInfo(i.filename, date_time=when), zin.read(i))
    zout.writestr(zipfile.ZipInfo("aetheros/releasekey.x509.pem", date_time=when), open(cert, "rb").read())
print(dst, [i.filename for i in zipfile.ZipFile(dst).infolist()])
