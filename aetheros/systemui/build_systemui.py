#!/usr/bin/env python3
"""Build aetherOS' SystemUI: LineageOS' SystemUI.apk with the code changes of
patches.py, signed with aetherOS' platform key. With --dir, the same for another
app: that directory's patches.py, java/, smali/ and stubs/ (Java classes the
new code compiles against, never packaged: the app has the real ones), e.g.
aetheros/updater for the Updater.

Only classes*.dex change: every other entry of the APK (resources, manifest,
native libraries) is copied byte for byte, so the overlays apply as before.

usage: build_systemui.py [--dir DIR] --apk SystemUI.apk --smali-tools DIR --key platform.pk8
                         --cert platform.x509.pem --build-tools DIR --android-jar JAR --out OUT.apk
"""
import argparse
import importlib.util
import glob
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))


def code_lines(text):
    """Instruction lines, without comments and blank lines."""
    return [ln.split("#")[0].strip() for ln in text.splitlines() if ln.split("#")[0].strip()]


def run(*cmd):
    r = subprocess.run(cmd, capture_output=True, text=True)
    if r.returncode:
        sys.exit(f"build_systemui: {os.path.basename(cmd[0])} {' '.join(cmd[1:4])} failed:\n"
                 f"{(r.stderr or r.stdout)[-1500:]}")
    return r.stdout


def main():
    ap = argparse.ArgumentParser()
    for a in ("apk", "smali-tools", "key", "cert", "build-tools", "android-jar", "out"):
        ap.add_argument("--" + a, required=True)
    ap.add_argument("--dir", default=HERE)
    o = ap.parse_args()
    here = os.path.abspath(o.dir)
    spec = importlib.util.spec_from_file_location("patches", os.path.join(here, "patches.py"))
    patches = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(patches)
    ADD, JAVA, PATCHES = patches.ADD, patches.JAVA, patches.PATCHES
    cp = os.path.join(o.smali_tools, "*")
    java = ["java", "-Xmx6g", "-cp", cp]
    work = tempfile.mkdtemp(prefix="systemui-")

    with zipfile.ZipFile(o.apk) as z:
        dexes = sorted((n for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n)),
                       key=lambda n: int(re.sub(r"\D", "", n) or 1))
        if not dexes:
            sys.exit("build_systemui: no classes.dex in the APK")
        for d in dexes:
            z.extract(d, work)

    # Disassemble, patch, reassemble.
    src = {}
    for d in dexes:
        out = os.path.join(work, "smali", d[:-4])
        run(*java, "com.android.tools.smali.baksmali.Main", "d", "-o", out, os.path.join(work, d))
        src[d] = out
    done = {}
    for rel, old, new, why in PATCHES:
        hits = [d for d in dexes if os.path.exists(os.path.join(src[d], rel))]
        if len(hits) != 1:
            sys.exit(f"build_systemui: {rel} found in {len(hits)} dex files")
        path = os.path.join(src[hits[0]], rel)
        text = open(path).read()
        if text.count(old) != 1:
            sys.exit(f"build_systemui: {rel}: the text to change ({why}) occurs {text.count(old)} times, "
                     "expected once: is this the SystemUI the patches were written for?")
        open(path, "w").write(text.replace(old, new))
        done.setdefault(hits[0], []).append(why)
        print(f"build_systemui: {rel}: {why}")
    for rel, d in ADD:
        if d not in src:
            sys.exit(f"build_systemui: {d} not in the APK, for {rel}")
        if any(os.path.exists(os.path.join(src[x], rel)) for x in dexes):
            sys.exit(f"build_systemui: {rel} already exists in SystemUI")
        os.makedirs(os.path.dirname(os.path.join(src[d], rel)), exist_ok=True)
        shutil.copyfile(os.path.join(here, "smali", rel), os.path.join(src[d], rel))
        done.setdefault(d, []).append("new class " + rel)
        print(f"build_systemui: {rel}: added to {d}")
    # Java classes: javac against the SDK, d8, baksmali; every class they make
    # (inner and anonymous ones too) is added to the dex file given.
    new_classes = [(rel, d) for rel, d in ADD]
    if JAVA:
        jsrc = [os.path.join(here, "java", rel) for rel, _ in JAVA]
        cls = os.path.join(work, "java-classes")
        jdex = os.path.join(work, "java-dex")
        os.makedirs(cls)
        os.makedirs(jdex)
        stubs = os.path.join(here, "stubs")
        run("javac", "-source", "8", "-target", "8", "-Xlint:-options", "-encoding", "UTF-8",
            "-bootclasspath", o.android_jar, "-implicit:none", "-sourcepath", stubs, "-d", cls, *jsrc)
        classes = glob.glob(os.path.join(cls, "**", "*.class"), recursive=True)
        run(os.path.join(o.build_tools, "d8"), "--release", "--min-api", "34", "--lib", o.android_jar,
            "--output", jdex, *classes)
        jsmali = os.path.join(work, "java-smali")
        run(*java, "com.android.tools.smali.baksmali.Main", "d", "-o", jsmali, os.path.join(jdex, "classes.dex"))
        made = sorted(os.path.relpath(p, jsmali) for p in
                      glob.glob(os.path.join(jsmali, "**", "*.smali"), recursive=True))
        if len(made) != len(classes):
            sys.exit(f"build_systemui: javac made {len(classes)} classes, d8 {len(made)}")
        for rel, d in JAVA:
            top = rel[:-len(".java")]
            mine = [m for m in made if m == top + ".smali" or m.startswith(top + "$")]
            if not mine:
                sys.exit(f"build_systemui: {rel} made no classes")
            for m in mine:
                if any(os.path.exists(os.path.join(src[x], m)) for x in dexes):
                    sys.exit(f"build_systemui: {m} already exists in SystemUI")
                os.makedirs(os.path.dirname(os.path.join(src[d], m)), exist_ok=True)
                shutil.copyfile(os.path.join(jsmali, m), os.path.join(src[d], m))
                new_classes.append((m, d))
            done.setdefault(d, []).append("new classes from " + rel)
            print(f"build_systemui: {rel}: {len(mine)} classes added to {d}")
    new_dex = {}
    for d in dexes:
        if d not in done:
            continue
        out = os.path.join(work, "new-" + d)
        # API 34: the dex format version LineageOS' SystemUI loads with (dex 039/040);
        # smali 3.0.10 knows no API 37 dex version.
        run(*java, "com.android.tools.smali.smali.Main", "a", "--api", "34", "-o", out, src[d])
        new_dex[d] = out
        # Read back: the patched file, disassembled again, holds every change.
        back = os.path.join(work, "back-" + d[:-4])
        run(*java, "com.android.tools.smali.baksmali.Main", "d", "-o", back, out)
        for rel, old, new, why in PATCHES:
            p = os.path.join(back, rel)
            if os.path.exists(p):
                have = set(code_lines(open(p).read()))
                added = [ln for ln in code_lines(new) if ln not in code_lines(old)]
                if not added or any(ln not in have for ln in added):
                    sys.exit(f"build_systemui: {rel} does not read back with its change ({why})")
        for rel, dd in new_classes:
            if dd == d and not os.path.exists(os.path.join(back, rel)):
                sys.exit(f"build_systemui: {rel} missing from the new {d}")
        n_orig = len(glob.glob(os.path.join(src[d], "**", "*.smali"), recursive=True))
        n_back = len(glob.glob(os.path.join(back, "**", "*.smali"), recursive=True))
        if n_orig != n_back:
            sys.exit(f"build_systemui: {d}: {n_orig} classes before, {n_back} after")

    # New APK: the same entries in the same order and with the same compression,
    # only the patched dex files replaced; then aligned and signed.
    unsigned = os.path.join(work, "unsigned.apk")
    with zipfile.ZipFile(o.apk) as zi, zipfile.ZipFile(unsigned, "w") as zo:
        for info in zi.infolist():
            if info.filename.startswith("META-INF/") and re.search(r"\.(SF|RSA|DSA|EC|MF)$", info.filename):
                continue
            data = open(new_dex[info.filename], "rb").read() if info.filename in new_dex else zi.read(info)
            ni = zipfile.ZipInfo(info.filename, date_time=info.date_time)
            ni.compress_type = info.compress_type
            ni.external_attr = info.external_attr
            ni.create_system = info.create_system
            zo.writestr(ni, data)
    aligned = os.path.join(work, "aligned.apk")
    run(os.path.join(o.build_tools, "zipalign"), "-f", "-P", "16", "4", unsigned, aligned)
    run(os.path.join(o.build_tools, "apksigner"), "sign", "--key", o.key, "--cert", o.cert,
        "--v1-signing-enabled", "false", "--v2-signing-enabled", "false",
        "--v3-signing-enabled", "true", "--v4-signing-enabled", "false", "--out", o.out, aligned)
    run(os.path.join(o.build_tools, "zipalign"), "-c", "-P", "16", "4", o.out)
    certs = run(os.path.join(o.build_tools, "apksigner"), "verify", "--print-certs", o.out)
    want = run("openssl", "x509", "-in", o.cert, "-noout", "-fingerprint", "-sha256").split("=")[1].strip()
    if want.replace(":", "").lower() not in certs.replace(":", "").lower():
        sys.exit("build_systemui: the new APK is not signed with the platform key")
    with zipfile.ZipFile(o.apk) as zi, zipfile.ZipFile(o.out) as zo:
        a = {i.filename: (i.CRC, i.compress_type) for i in zi.infolist() if not i.filename.startswith("META-INF/")}
        b = {i.filename: (i.CRC, i.compress_type) for i in zo.infolist() if not i.filename.startswith("META-INF/")}
        if set(a) != set(b) or any(a[n] != b[n] for n in a if n not in new_dex):
            sys.exit("build_systemui: entries other than the patched dex files changed")
    shutil.rmtree(work)
    print(f"build_systemui: {o.out}: {sum(len(v) for v in done.values())} changes in "
          f"{', '.join(sorted(done))}")


if __name__ == "__main__":
    main()
