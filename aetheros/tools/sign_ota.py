#!/usr/bin/env python3
"""Whole-file signature of an OTA zip, in the format of AOSP's signapk -w.

    python3 sign_ota.py <unsigned.zip> <key.pk8> <cert.x509.pem> <signed.zip>

The zip must have an empty archive comment. The signature is a CMS SignedData
(SHA-256 with RSA, no signed attributes, signer certificate included, content
detached) over the whole file except the 2-byte comment length. It goes in the
archive comment, followed by the 6-byte footer that recovery and
RecoverySystem.verifyPackage() read: signature start (from the end of the
comment), 0xff 0xff, comment size, all little endian.
"""
import os
import struct
import subprocess
import sys
import tempfile

EOCD_MAGIC = b"PK\x05\x06"


def main(src, key, cert, dst):
    data = open(src, "rb").read()
    if data[-22:-18] != EOCD_MAGIC or data[-2:] != b"\0\0":
        raise SystemExit(f"{src}: needs an empty archive comment")
    signed = data[:-2]
    with tempfile.TemporaryDirectory() as t:
        open(f"{t}/data", "wb").write(signed)
        subprocess.run(["openssl", "pkey", "-inform", "DER", "-in", key, "-out", f"{t}/key.pem"], check=True)
        subprocess.run(["openssl", "cms", "-sign", "-binary", "-noattr", "-md", "sha256", "-outform", "DER",
                        "-signer", cert, "-inkey", f"{t}/key.pem", "-in", f"{t}/data", "-out", f"{t}/sig"],
                       check=True)
        sig = open(f"{t}/sig", "rb").read()
        os.remove(f"{t}/key.pem")
    message = b"signed by aetherOS\0"
    comment_len = len(message) + len(sig) + 6
    footer = struct.pack("<HBBH", len(sig) + 6, 0xff, 0xff, comment_len)
    comment = message + sig + footer
    if comment_len > 0xffff:
        raise SystemExit("signature too long")
    eocd = data[-22:-2] + struct.pack("<H", comment_len) + comment
    if EOCD_MAGIC in eocd[4:]:
        raise SystemExit("the signature contains the EOCD magic; sign again")
    with open(dst, "wb") as out:
        out.write(signed + struct.pack("<H", comment_len) + comment)
    # Check with openssl: the signature covers exactly the signed part.
    with tempfile.TemporaryDirectory() as t:
        open(f"{t}/sig", "wb").write(sig)
        open(f"{t}/data", "wb").write(signed)
        r = subprocess.run(["openssl", "cms", "-verify", "-binary", "-inform", "DER", "-in", f"{t}/sig",
                            "-content", f"{t}/data", "-CAfile", cert, "-purpose", "any", "-out", "/dev/null"],
                           capture_output=True, text=True)
        if r.returncode:
            raise SystemExit(f"openssl does not verify the signature: {r.stderr}")
    print(f"{dst}: signed ({len(sig)}-byte signature)")


if __name__ == "__main__":
    if len(sys.argv) != 5:
        raise SystemExit(__doc__)
    main(*sys.argv[1:])
