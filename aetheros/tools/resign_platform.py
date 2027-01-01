#!/usr/bin/env python3
"""Re-sign every APK of an ext4 partition image that carries LineageOS' platform
certificate with aetherOS' platform key.

Android grants the platform's signature permissions only to apps signed with the
same certificate as the framework (framework-res.apk). With the whole platform set
re-signed, aetherOS can ship its own builds of platform apps (SystemUI, Settings).

The image is only read. Each re-signed APK is written under --out, and one line per
APK, "<path in image>\\t<local file>", is printed for build.sh to write back.

Checks, each fatal:
  * the APK keeps the same signature schemes it had (LineageOS: v3 only) and its
    ZIP entries stay byte for byte where they were (apksigner --alignment-preserved);
  * the new APK verifies, with the new certificate only;
  * no APK with the old certificate is left inside an APEX of this image with a
    sharedUserId: such a package would share a UID with re-signed ones, and Android
    stops at boot on a shared user whose members' signatures differ
    (ReconcilePackageUtils). Those APEX APKs (PermissionController and a few other
    Mainline apps, which Google signs with its own keys on its devices) keep
    LineageOS' certificate; they are listed on stderr.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile


def run(*cmd, check=True):
    r = subprocess.run(cmd, capture_output=True, text=True)
    if check and r.returncode:
        sys.exit(f"resign_platform: {' '.join(cmd[:3])} failed: {r.stderr.strip()[:400]}")
    return r.stdout


def walk(image):
    """Regular files of an ext4 image, by debugfs."""
    out, stack = [], ["/"]
    while stack:
        d = stack.pop()
        for line in run("debugfs", "-R", f'ls -p "{d}"', image).splitlines():
            f = line.strip("/").split("/")
            if len(f) < 5 or f[4] in (".", "..", "lost+found"):
                continue
            path = d.rstrip("/") + "/" + f[4]
            if f[1].startswith("04"):
                stack.append(path)
            elif f[1].startswith("10"):
                out.append(path)
    return sorted(out)


def der(pem_text):
    m = re.findall(r"-----BEGIN CERTIFICATE-----.*?-----END CERTIFICATE-----", pem_text, re.S)
    return [subprocess.run(["openssl", "x509", "-outform", "DER"], input=c.encode(),
                           capture_output=True, check=True).stdout for c in m]


def certs(bt, apk):
    r = subprocess.run([os.path.join(bt, "apksigner"), "verify", "--print-certs-pem", apk],
                       capture_output=True, text=True)
    return der(r.stdout) if r.returncode == 0 else None


def schemes(bt, apk):
    out = run(os.path.join(bt, "apksigner"), "verify", "-v", apk)
    return {m.group(1): m.group(2) == "true"
            for m in re.finditer(r"^Verified using (v[\d.]+) scheme .*?: (true|false)$", out, re.M)}


def entries(apk):
    with zipfile.ZipFile(apk) as z:
        return [(i.filename, i.header_offset, i.CRC, i.compress_type, i.compress_size, i.file_size)
                for i in z.infolist() if not i.filename.startswith("META-INF/")]


def shared_user(bt, apk):
    out = run(os.path.join(bt, "aapt2"), "dump", "xmltree", "--file", "AndroidManifest.xml", apk, check=False)
    m = re.search(r'sharedUserId\(0x[0-9a-f]+\)="([^"]+)"', out)
    return m.group(1) if m else None


def apex_apks(path, work):
    """APKs inside an .apex or .capex file, extracted under work."""
    src = path
    if path.endswith(".capex"):
        src = os.path.join(work, "original.apex")
        with zipfile.ZipFile(path) as z, open(src, "wb") as o:
            o.write(z.read("original_apex"))
    payload = os.path.join(work, "payload.img")
    with zipfile.ZipFile(src) as z, open(payload, "wb") as o:
        o.write(z.read("apex_payload.img"))
    root = os.path.join(work, "root")
    os.makedirs(root)
    if "ext" in run("file", "-b", payload):
        for f in walk(payload):
            if f.endswith(".apk"):
                dst = os.path.join(root, f.strip("/").replace("/", "_"))
                run("debugfs", "-R", f'dump "{f}" {dst}', payload)
    else:
        run("fsck.erofs", f"--extract={root}", payload)
    os.remove(payload)
    return [os.path.join(dp, f) for dp, _, fs in os.walk(root) for f in fs if f.endswith(".apk")]


def main():
    ap = argparse.ArgumentParser()
    for a in ("image", "part", "old-cert", "key", "cert", "build-tools", "out"):
        ap.add_argument("--" + a, required=True)
    o = ap.parse_args()
    bt = o.build_tools
    old = der(open(o.old_cert).read())
    new = der(open(o.cert).read())
    if len(old) != 1 or len(new) != 1 or old == new:
        sys.exit("resign_platform: need one old and one different new certificate")
    os.makedirs(o.out, exist_ok=True)
    tmp = tempfile.mkdtemp(prefix="resign-")
    lines, kept = [], []
    for f in walk(o.image):
        if f.endswith((".apex", ".capex")):
            work = tempfile.mkdtemp(dir=tmp)
            local = os.path.join(work, os.path.basename(f))
            run("debugfs", "-R", f'dump "{f}" {local}', o.image)
            for a in apex_apks(local, work):
                if certs(bt, a) == old:
                    su = shared_user(bt, a)
                    if su:
                        sys.exit(f"resign_platform: {f}: {os.path.basename(a)} has LineageOS' platform "
                                 f"certificate and sharedUserId {su}; it cannot be re-signed in its APEX")
                    kept.append(f"{f}: {os.path.basename(a)}")
            shutil.rmtree(work)
            continue
        if not f.endswith(".apk"):
            continue
        orig = os.path.join(tmp, "orig.apk")
        run("debugfs", "-R", f'dump "{f}" {orig}', o.image)
        c = certs(bt, orig)
        if c is None:
            sys.exit(f"resign_platform: {f} does not verify")
        if c != old:
            continue
        sch = schemes(bt, orig)
        if any(sch.get(k) for k in ("v3.1", "v3.2", "v4")) or not any(sch.get(k) for k in ("v1", "v2", "v3")):
            sys.exit(f"resign_platform: {f}: unexpected signature schemes {sch}")
        dst = os.path.join(o.out, o.part + f.replace("/", "_"))
        run(os.path.join(bt, "apksigner"), "sign", "--key", o.key, "--cert", o.cert,
            "--v1-signing-enabled", str(sch.get("v1", False)).lower(),
            "--v2-signing-enabled", str(sch.get("v2", False)).lower(),
            "--v3-signing-enabled", str(sch.get("v3", False)).lower(),
            "--v4-signing-enabled", "false", "--alignment-preserved", "true",
            "--out", dst, orig)
        if certs(bt, dst) != new:
            sys.exit(f"resign_platform: {dst} does not verify with the new certificate alone")
        if {k: v for k, v in schemes(bt, dst).items() if v} != {k: v for k, v in sch.items() if v}:
            sys.exit(f"resign_platform: {dst}: signature schemes changed")
        if entries(orig) != entries(dst):
            sys.exit(f"resign_platform: {dst}: ZIP entries moved or changed")
        lines.append(f"{f}\t{dst}")
        os.remove(orig)
    shutil.rmtree(tmp)
    if not lines:
        sys.exit(f"resign_platform: no APK with LineageOS' platform certificate in {o.part}")
    for k in kept:
        print(f"resign_platform: kept LineageOS' certificate (inside an APEX, no shared UID): {k}",
              file=sys.stderr)
    print(f"resign_platform: {o.part}: {len(lines)} APKs re-signed", file=sys.stderr)
    print("\n".join(lines))


if __name__ == "__main__":
    main()
