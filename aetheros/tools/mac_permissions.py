#!/usr/bin/env python3
"""Add aetherOS' platform certificate to an SELinux mac_permissions.xml.

mac_permissions.xml gives apps their seinfo by signing certificate (SELinuxMMAC).
LineageOS' platform certificate maps to seinfo "platform". The same entry is added
for aetherOS' platform certificate, and LineageOS' stays: the few platform-signed
apps that cannot be re-signed (inside APEXes, and Qualcomm's on vendor, whose own
vendor_mac_permissions.xml names LineageOS' certificate too) keep their domain.

usage: mac_permissions.py <in.xml> <lineage-platform.pem> <aetheros-platform.pem> <out.xml>
"""
import subprocess
import sys
import xml.etree.ElementTree as ET


def hexcert(pem):
    return subprocess.run(["openssl", "x509", "-in", pem, "-outform", "DER"],
                          capture_output=True, check=True).stdout.hex()


src, old_pem, new_pem, dst = sys.argv[1:5]
text = open(src, encoding="iso-8859-1").read()
old, new = hexcert(old_pem), hexcert(new_pem)
if new in text.lower():
    sys.exit("mac_permissions: the aetherOS certificate is already there")
root = ET.fromstring(text)
found = [s for s in root.findall("signer") if s.get("signature", "").lower() == old]
if len(found) != 1:
    sys.exit(f"mac_permissions: {len(found)} signer entries with LineageOS' platform certificate, expected 1")
seinfo = [e.get("value") for e in found[0].findall("seinfo")]
if seinfo != ["platform"] or len(found[0]) != 1:
    sys.exit(f"mac_permissions: LineageOS' platform entry is not a plain seinfo=platform one: {seinfo}")
entry = f'<signer signature="{new}"><seinfo value="platform"/></signer>'
i = text.index("</policy>")
out = text[:i] + entry + text[i:]
check = ET.fromstring(out)
got = {s.get("signature").lower(): [e.get("value") for e in s.findall("seinfo")] for s in check.findall("signer")}
if got.get(new) != ["platform"] or got.get(old) != ["platform"] or len(check) != len(root) + 1:
    sys.exit("mac_permissions: the result does not read back")
open(dst, "w", encoding="iso-8859-1").write(out)
print(f"mac_permissions: {len(check)} signer entries, aetherOS platform certificate added")
