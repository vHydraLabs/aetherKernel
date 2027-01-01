#!/usr/bin/env python3
"""iOS-like app open/close motion and 23 % bigger icons for the LineageOS launcher.

    python3 launcher_motion.py --launcher-apk <Launcher3QuickStep.apk> --out <dir> \
        --key <key.pk8> --cert <cert.x509.pem> --build-tools <dir> --android-jar <jar> \
        [--rom-overlays <dir>]

Builds two static RROs for com.android.launcher3 (LineageOS Launcher3QuickStep,
branch lineage-24.0), to be installed in /product/overlay:

AetherOSLauncherMotionOverlay.apk  (dev.aetheros.overlay.launchermotion)
    Only the parameters of the open/close transitions that the launcher reads
    from resources (everything else there is a Java constant and stays as is):
    - interpolator/emphasized_interpolator, interpolator/app_open_x: the curves
      of the 500 ms (hardcoded) icon -> window launch. Replaced by the curve of
      a critically damped spring (no overshoot, as Apple advises for a tap)
      sampled over those 500 ms.
    - dimen/swipe_up_rect_{x,y}_damping_ratio: damping of the springs that fly
      the window back into its icon (swipe home, home button, back to home).
      0.8 instead of 0.965/0.95: a short settle on the icon (at most ~5 dp),
      as Apple advises for motion that carries the momentum of a gesture.

AetherOSLauncherIconsOverlay.apk  (dev.aetheros.overlay.launchericons)
    xml/device_profiles: the launcher's own grid file with every icon size of
    the phone grids (home screen, dock, app drawer) multiplied by 1.232 (+12 %, then +10 %). All
    other attributes are copied unchanged from the given APK. The file refers
    to launcher resources (attributes, default layouts...): it is linked against
    a stub shared library named com.android.launcher3 that pins the launcher's
    resource IDs, so the overlay carries dynamic references (package 0x02 ->
    com.android.launcher3) that the runtime maps onto the launcher's real IDs.

Every resource overridden must exist in the given APK with the value this was
written for, or the build stops. Values are written in every configuration
the target (or a lower ROM overlay from --rom-overlays) defines them in; a ROM
overlay that outranks ours and defines the same resource stops the build.
After linking, both APKs are read back and compared with what was meant.

build(...) returns the motion overlay; build_icons(...) the icons overlay;
build_all(...) both.
"""
import argparse
import math
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile

TARGET = "com.android.launcher3"
MOTION_PKG = "dev.aetheros.overlay.launchermotion"
ICONS_PKG = "dev.aetheros.overlay.launchericons"
MOTION_APK = "AetherOSLauncherMotionOverlay.apk"
ICONS_APK = "AetherOSLauncherIconsOverlay.apk"
VERSION = "27"
PRIORITY = 10
PARTITION = "product"
PARTITIONS = ["system", "vendor", "odm", "oem", "product", "system_ext"]

# --- motion ------------------------------------------------------------------
# QuickstepTransitionManager.APP_LAUNCH_DURATION (hardcoded): the launch curves
# are sampled over this time.
LAUNCH_S = 0.5
# Spring "response" (period of the undamped spring, s) of the launch. 0.45 s
# sits between SwiftUI's default spring (response 0.5) and the snappier
# Material curve it replaces, and settles to 99.3 % inside the 500 ms.
OPEN_RESPONSE = 0.45
# Android moves the window's x a bit ahead of the rest (app_open_x reaches 50 %
# at 76 ms, emphasized_interpolator at 89 ms): keep that ratio (0.86).
OPEN_X_RESPONSE = round(OPEN_RESPONSE * 76.2 / 88.7, 2)
CLOSE_DAMPING = 0.8

# name: (value in the APK this was written for, new value)
FLOAT_DIMENS = {
    "swipe_up_rect_x_damping_ratio": (0.965, CLOSE_DAMPING),
    "swipe_up_rect_y_damping_ratio": (0.95, CLOSE_DAMPING),
}
INTERPOLATORS = {
    "emphasized_interpolator": ("M 0,0 C 0.05, 0, 0.133333, 0.06, 0.166666, 0.4 "
                                "C 0.208333, 0.82, 0.25, 1, 1, 1", OPEN_RESPONSE),
    "app_open_x": ("M 0, 0 C 0.1217, 0.0462, 0.15, 0.4686, 0.1667, 0.66 "
                   "C 0.1834, 0.8878, 0.1667, 1, 1, 1", OPEN_X_RESPONSE),
}
# integer resources: name: (value in the APK, new value). None for this launcher:
# its home-screen blur behind an opening app is dimen/max_depth_blur_radius_enhanced
# (30 dp, BaseDepthControllerImpl and QuickstepTransitionManager), kept.
INTEGERS = {}
SAMPLES = 48            # polyline points; max error vs the spring < 0.0006

# --- icons -------------------------------------------------------------------
ICON_SCALE = 1.232   # +12 %, then +10 % at the user's request: 1.12 * 1.10
ICON_ATTRS = ["iconImageSize", "iconSizeLandscape", "iconSizeTwoPanelPortrait",
              "iconSizeTwoPanelLandscape", "allAppsIconSize", "allAppsIconSizeLandscape",
              "allAppsIconSizeTwoPanelPortrait", "allAppsIconSizeTwoPanelLandscape"]
DEVICE_PHONE = 0x1      # attr/deviceCategory flag "phone"
STUB_LIB_ID = 0x02      # build-time package id aapt2 gives the stub library
NS_LAUNCHER = "http://schemas.android.com/apk/res/" + TARGET


def run(*cmd):
    return subprocess.run(cmd, check=True, capture_output=True, text=True).stdout


def f32(v):
    return struct.unpack("<f", struct.pack("<f", v))[0]


# --- aapt2 dump resources ----------------------------------------------------

def dump_resources(aapt2, apk):
    """{"type/name": {"config": "value line"}} and {res_id: "type/name"}."""
    res, ids, cur = {}, {}, None
    for line in run(aapt2, "dump", "resources", apk).splitlines():
        m = re.match(r"    resource 0x([0-9a-f]{8}) (\S+)$", line)
        if m:
            cur = res.setdefault(m.group(2), {})
            ids[int(m.group(1), 16)] = m.group(2)
            continue
        m = re.match(r"      \(([^)]*)\) (.*)$", line)
        if cur is not None and m:
            cur[m.group(1)] = m.group(2)
        elif not line.startswith("      "):
            cur = None
    return res, ids


def attr_formats(aapt2, apk):
    """{"attr/name": "float"|"integer|flags"|...} from aapt2 dump resources."""
    out, cur = {}, None
    for line in run(aapt2, "dump", "resources", apk).splitlines():
        m = re.match(r"    resource 0x[0-9a-f]{8} (attr/\S+)$", line)
        if m:
            cur = m.group(1)
            continue
        m = re.match(r"      \(\) \(attr\) type=(\S+)", line)
        if cur and m:
            out[cur] = m.group(1)
        if line.startswith("    resource"):
            cur = None
    return out


def manifest_info(aapt2, apk):
    man = run(aapt2, "dump", "xmltree", "--file", "AndroidManifest.xml", apk)
    t = re.search(r'targetPackage\(0x[0-9a-f]+\)="([^"]+)"', man)
    p = re.search(r"priority\(0x[0-9a-f]+\)=(-?\d+)", man)
    return (t.group(1) if t else None), (int(p.group(1)) if p else 0)


def rom_layers(aapt2, rom_overlays):
    """[(rank, path, resources)] of the ROM overlays that target the launcher."""
    out = []
    if not rom_overlays:
        return out
    for part in sorted(os.listdir(rom_overlays)):
        if part not in PARTITIONS:
            sys.exit(f"{rom_overlays}/{part}: not a partition name")
        for dp, _, fn in os.walk(os.path.join(rom_overlays, part)):
            for f in sorted(fn):
                if not f.endswith(".apk"):
                    continue
                path = os.path.join(dp, f)
                target, prio = manifest_info(aapt2, path)
                if target == TARGET:
                    out.append(((PARTITIONS.index(part), prio), path, dump_resources(aapt2, path)[0]))
    return sorted(out, key=lambda x: x[0])


def configs_for(res_name, target_res, layers):
    """Configs that must be written for res_name; stops on a ROM overlay above ours."""
    if res_name not in target_res:
        sys.exit(f"{TARGET}: {res_name} not found: is this the right launcher build?")
    cfgs = set(target_res[res_name])
    ours = (PARTITIONS.index(PARTITION), PRIORITY)
    for rank, path, res in layers:
        if res_name in res:
            if rank >= ours:
                sys.exit(f"{os.path.basename(path)} (rank {rank}) outranks ours {ours} "
                         f"and defines {TARGET}:{res_name}")
            cfgs |= set(res[res_name])
    return cfgs


def manifest(pkg):
    return f"""<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="{pkg}" android:versionCode="{VERSION}" android:versionName="{VERSION}">
    <application android:hasCode="false" />
    <overlay android:targetPackage="{TARGET}" android:isStatic="true" android:priority="{PRIORITY}" />
</manifest>
"""


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)


def res_dir(kind, cfg):
    return kind + (f"-{cfg}" if cfg else "")


def link(bt, jar, key, cert, src, out_apk, includes=()):
    aapt2 = os.path.join(bt, "aapt2")
    tmp = tempfile.mkdtemp(prefix="aetheros-launcher-link-")
    try:
        run(aapt2, "compile", "--dir", os.path.join(src, "res"), "-o", f"{tmp}/res.zip")
        inc = [x for i in includes for x in ("-I", i)]
        run(aapt2, "link", "-o", f"{tmp}/unsigned.apk", "-I", jar, *inc,
            "--manifest", os.path.join(src, "AndroidManifest.xml"),
            "--min-sdk-version", "29", "--target-sdk-version", "37", "-0", "arsc",
            # Keep a value written for a config even when it equals the default one:
            # it must still beat a lower layer's value for that config.
            "--no-resource-deduping", f"{tmp}/res.zip")
        run(os.path.join(bt, "zipalign"), "-f", "-p", "4", f"{tmp}/unsigned.apk", f"{tmp}/aligned.apk")
        run(os.path.join(bt, "apksigner"), "sign", "--key", key, "--cert", cert,
            "--v4-signing-enabled", "false", "--out", out_apk, f"{tmp}/aligned.apk")
    finally:
        shutil.rmtree(tmp)


# --- spring curves ------------------------------------------------------------

def spring_path(response):
    """pathData of a critically damped spring (period `response` s) over LAUNCH_S.

    x(t) = 1 - (1 + w t) e^(-w t), w = 2 pi / response, normalised so that the
    curve ends exactly at (1, 1) at the end of the launch. Sampled densely near
    the start, where it bends most.
    """
    w = 2 * math.pi / response
    end = 1 - (1 + w * LAUNCH_S) * math.exp(-w * LAUNCH_S)
    pts = []
    for i in range(SAMPLES + 1):
        u = (i / SAMPLES) ** 1.5
        y = (1 - (1 + w * u * LAUNCH_S) * math.exp(-w * u * LAUNCH_S)) / end
        pts.append((round(u, 4), round(y, 4)))
    pts[0], pts[-1] = (0.0, 0.0), (1.0, 1.0)
    fmt = lambda v: f"{v:.4f}".rstrip("0").rstrip(".") if v not in (0.0, 1.0) else str(int(v))
    return "M 0,0 L " + " ".join(f"{fmt(x)},{fmt(y)}" for x, y in pts[1:])


def check_path_interpolator(d):
    """The rules android.view.animation.PathInterpolator enforces, for a polyline."""
    nums = [float(v) for v in re.findall(r"-?\d+(?:\.\d+)?", d)]
    pts = list(zip(nums[0::2], nums[1::2]))
    if pts[0] != (0, 0) or pts[-1] != (1, 1):
        return "must start at (0,0) and end at (1,1)"
    if any(b[0] <= a[0] for a, b in zip(pts, pts[1:])):
        return "x must increase"
    if any(b[1] < a[1] for a, b in zip(pts, pts[1:])):
        return "y must not go back (no overshoot wanted)"
    return None


def interpolator_xml(d):
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- aetherOS: critically damped spring, see launcher_motion.py -->\n'
            '<pathInterpolator xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:pathData="{d}" />\n')


def build(launcher_apk, out_dir, key, cert, build_tools, android_jar, rom_overlays=None, log=print):
    """Build AetherOSLauncherMotionOverlay.apk; return its path."""
    aapt2 = os.path.join(build_tools, "aapt2")
    target_res, _ = dump_resources(aapt2, launcher_apk)
    layers = rom_layers(aapt2, rom_overlays)
    work = tempfile.mkdtemp(prefix="aetheros-launchermotion-")
    try:
        src = os.path.join(work, "src")
        want_dimens = {}            # cfg -> {name: value}
        for name, (old, new) in FLOAT_DIMENS.items():
            res = "dimen/" + name
            cfgs = configs_for(res, target_res, layers)
            for cfg in sorted(cfgs):
                cur = target_res[res].get(cfg)
                if cur is not None and f32(float(cur)) != f32(old):
                    sys.exit(f"{TARGET}: {res} ({cfg}) is {cur}, this was written for {old}")
                want_dimens.setdefault(cfg, {})[name] = new
            log(f"{TARGET:22s} {res:40s} {old} -> {new}  configs {sorted(cfgs)}")
        want_ints = {}              # cfg -> {name: value}
        for name, (old, new) in INTEGERS.items():
            res = "integer/" + name
            cfgs = configs_for(res, target_res, layers)
            for cfg in sorted(cfgs):
                cur = target_res[res].get(cfg)
                if cur is not None and int(cur) != old:
                    sys.exit(f"{TARGET}: {res} ({cfg}) is {cur}, this was written for {old}")
                want_ints.setdefault(cfg, {})[name] = new
            log(f"{TARGET:22s} {res:40s} {old} -> {new}  configs {sorted(cfgs)}")
        for cfg, vals in want_ints.items():
            body = "".join(f'    <integer name="{n}">{v}</integer>\n' for n, v in sorted(vals.items()))
            write(os.path.join(src, "res", res_dir("values", cfg), "aetheros_motion_int.xml"),
                  f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{body}</resources>\n')
        for cfg, vals in want_dimens.items():
            body = "".join(f'    <item name="{n}" type="dimen" format="float">{v}</item>\n'
                           for n, v in sorted(vals.items()))
            write(os.path.join(src, "res", res_dir("values", cfg), "aetheros_motion.xml"),
                  f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{body}</resources>\n')

        want_paths = {}             # (name, cfg) -> pathData
        for name, (old_path, response) in INTERPOLATORS.items():
            res = "interpolator/" + name
            cfgs = configs_for(res, target_res, layers)
            for cfg in sorted(cfgs):
                if cfg in target_res[res]:
                    f = re.match(r"\(file\) (\S+) type=XML", target_res[res][cfg])
                    if not f:
                        sys.exit(f"{TARGET}: {res} ({cfg}) is not an XML file: {target_res[res][cfg]}")
                    tree = run(aapt2, "dump", "xmltree", "--file", f.group(1), launcher_apk)
                    m = re.search(r'pathData\(0x01010405\)="([^"]*)"', tree)
                    if not m or m.group(1).replace(" ", "") != old_path.replace(" ", ""):
                        sys.exit(f"{TARGET}: {res} ({cfg}) is not the curve this was written for:\n{tree}")
                d = spring_path(response)
                err = check_path_interpolator(d)
                if err:
                    sys.exit(f"{res}: generated path is invalid ({err}): {d}")
                want_paths[(name, cfg)] = d
                write(os.path.join(src, "res", res_dir("interpolator", cfg), name + ".xml"),
                      interpolator_xml(d))
            log(f"{TARGET:22s} {res:40s} -> critically damped spring, response {response} s, "
                f"over {int(LAUNCH_S * 1000)} ms  configs {sorted(cfgs)}")

        write(os.path.join(src, "AndroidManifest.xml"), manifest(MOTION_PKG))
        os.makedirs(out_dir, exist_ok=True)
        out_apk = os.path.join(out_dir, MOTION_APK)
        link(build_tools, android_jar, key, cert, src, out_apk)

        # Read back.
        got, _ = dump_resources(aapt2, out_apk)
        for cfg, vals in want_dimens.items():
            for n, v in vals.items():
                g = got.get("dimen/" + n, {}).get(cfg)
                if g is None or f32(float(g)) != f32(v):
                    sys.exit(f"{out_apk}: dimen/{n} ({cfg}) is {g}, expected {v}")
        for cfg, vals in want_ints.items():
            for n, v in vals.items():
                g = got.get("integer/" + n, {}).get(cfg)
                if g is None or int(g) != v:
                    sys.exit(f"{out_apk}: integer/{n} ({cfg}) is {g}, expected {v}")
        for (n, cfg), d in want_paths.items():
            g = got.get("interpolator/" + n, {}).get(cfg, "")
            f = re.match(r"\(file\) (\S+) type=XML", g)
            if not f:
                sys.exit(f"{out_apk}: interpolator/{n} ({cfg}) missing: {g!r}")
            tree = run(aapt2, "dump", "xmltree", "--file", f.group(1), out_apk)
            m = re.search(r'E: pathInterpolator.*\n\s+A: http://schemas.android.com/apk/res/android:'
                          r'pathData\(0x01010405\)="([^"]*)"', tree)
            if not m or m.group(1) != d or tree.count("A: ") != 1:
                sys.exit(f"{out_apk}: interpolator/{n} ({cfg}) does not read back as written:\n{tree}")
        extra = (set(got) - {"dimen/" + n for n in FLOAT_DIMENS} - {"interpolator/" + n for n in INTERPOLATORS}
                 - {"integer/" + n for n in INTEGERS})
        if extra:
            sys.exit(f"{out_apk}: unexpected resources {sorted(extra)}")
        check_manifest(aapt2, out_apk, MOTION_PKG)
        return out_apk
    finally:
        shutil.rmtree(work)


def check_manifest(aapt2, apk, pkg):
    man = run(aapt2, "dump", "xmltree", "--file", "AndroidManifest.xml", apk)
    for want in (f'package="{pkg}"', f'targetPackage(0x01010021)="{TARGET}"',
                 f"priority(0x0101001c)={PRIORITY}", "isStatic(0x0101055a)=true",
                 "hasCode(0x0101000c)=false"):
        if want not in man:
            sys.exit(f"{apk}: manifest lacks {want}:\n{man}")


# --- binary XML (ResXMLTree) --------------------------------------------------

T_REF, T_ATTR, T_STRING, T_FLOAT = 0x01, 0x02, 0x03, 0x04
T_DYN_REF, T_DYN_ATTR = 0x07, 0x08
T_INT_DEC, T_INT_HEX, T_BOOL = 0x10, 0x11, 0x12


def _pool(data, off):
    count, _styles, flags, start, _ = struct.unpack_from("<IIIII", data, off + 8)
    utf8 = bool(flags & 0x100)
    offs = struct.unpack_from(f"<{count}I", data, off + 28)
    out = []
    for o in offs:
        p = off + start + o
        if utf8:
            n = data[p]; p += 1
            if n & 0x80:
                p += 1
            n = data[p]; p += 1
            if n & 0x80:
                n = ((n & 0x7f) << 8) | data[p]; p += 1
            out.append(data[p:p + n].decode("utf-8"))
        else:
            n = struct.unpack_from("<H", data, p)[0]; p += 2
            if n & 0x8000:
                n = ((n & 0x7fff) << 16) | struct.unpack_from("<H", data, p)[0]; p += 2
            out.append(data[p:p + 2 * n].decode("utf-16-le"))
    return out


def parse_axml(data):
    """[(depth, tag, [(ns, name, res_id, raw, type, data)])] of a compiled XML file."""
    if struct.unpack_from("<HHI", data, 0)[0] != 0x0003:
        raise ValueError("not a binary XML file")
    pos, end = struct.unpack_from("<H", data, 2)[0], len(data)
    strings, resmap, out, depth = [], [], [], 0
    s = lambda i: None if i == 0xFFFFFFFF else strings[i]
    while pos < end:
        typ, hsize, size = struct.unpack_from("<HHI", data, pos)
        if typ == 0x0001:
            strings = _pool(data, pos)
        elif typ == 0x0180:
            resmap = list(struct.unpack_from(f"<{(size - hsize) // 4}I", data, pos + hsize))
        elif typ == 0x0102:
            ext = pos + hsize
            ns, name, astart, asize, acount = struct.unpack_from("<IIHHH", data, ext)
            attrs = []
            for i in range(acount):
                a = ext + astart + i * asize
                ans, aname, raw, _vs, _r, vtype, vdata = struct.unpack_from("<IIIHBBI", data, a)
                rid = resmap[aname] if aname < len(resmap) else 0
                attrs.append((s(ans), s(aname), rid, s(raw), vtype, vdata))
            out.append((depth, s(name), attrs))
            depth += 1
        elif typ == 0x0103:
            depth -= 1
        pos += size
    return out


def fmt_float(v):
    for p in range(0, 9):
        t = f"{v:.{p}f}"
        if f32(float(t)) == f32(v):
            return t
    return repr(v)


def xml_escape(v):
    v = v.replace("\\", "\\\\").replace("'", "\\'").replace('"', '\\"').replace("\n", "\\n")
    if v[:1] in ("@", "?"):
        v = "\\" + v
    return v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")


def build_icons(launcher_apk, out_dir, key, cert, build_tools, android_jar, rom_overlays=None, log=print):
    """Build AetherOSLauncherIconsOverlay.apk; return its path."""
    aapt2 = os.path.join(build_tools, "aapt2")
    target_res, ids = dump_resources(aapt2, launcher_apk)
    formats = attr_formats(aapt2, launcher_apk)
    layers = rom_layers(aapt2, rom_overlays)
    res = "xml/device_profiles"
    cfgs = configs_for(res, target_res, layers)
    work = tempfile.mkdtemp(prefix="aetheros-launchericons-")
    try:
        with zipfile.ZipFile(launcher_apk) as z:
            trees = {}
            for cfg in cfgs:
                if cfg not in target_res[res]:
                    sys.exit(f"{res} ({cfg}) comes from a ROM overlay only: not handled")
                f = re.match(r"\(file\) (\S+) type=XML", target_res[res][cfg])
                trees[cfg] = parse_axml(z.read(f.group(1)))
        for a in ICON_ATTRS:
            if "attr/" + a not in formats:
                sys.exit(f"{TARGET}: attr/{a} not found: is this the right launcher build?")
            if formats["attr/" + a] != "float":
                sys.exit(f"{TARGET}: attr/{a} is {formats['attr/' + a]}, expected float")

        # Every launcher resource the file refers to (attribute names and values).
        used = {}
        for tree in trees.values():
            for _, _, attrs in tree:
                for ns, name, rid, raw, vtype, vdata in attrs:
                    if rid >> 24 == 0x7f:
                        used[rid] = ids.get(rid)
                    elif rid and rid >> 24 != 0x01:
                        sys.exit(f"{res}: attribute {name} has unexpected id 0x{rid:08x}")
                    if vtype in (T_REF, T_ATTR) and vdata >> 24 == 0x7f:
                        used[vdata] = ids.get(vdata)
                    elif vtype in (T_REF, T_ATTR, T_DYN_REF, T_DYN_ATTR) and vdata >> 24 != 0x01:
                        sys.exit(f"{res}: {name} has unexpected reference 0x{vdata:08x}")
        missing = [f"0x{i:08x}" for i, n in used.items() if n is None]
        if missing:
            sys.exit(f"{TARGET}: {res} refers to unnamed resources {missing}")

        # Stub shared library "com.android.launcher3" with the launcher's IDs.
        stub = os.path.join(work, "stub")
        pub, defs = [], []
        for rid, rname in sorted(used.items()):
            typ, name = rname.split("/", 1)
            pub.append(f'    <public type="{typ}" name="{name}" id="0x{rid & 0xFFFFFF:08x}" />\n')
            if typ == "attr":
                fmt = formats.get(rname)
                if not fmt:
                    sys.exit(f"{TARGET}: no format for {rname}")
                # flags/enums are written as numbers below, so "integer" is enough.
                fmt = "|".join(sorted({"integer" if f in ("flags", "enum") else f for f in fmt.split("|")}))
                defs.append(f'    <attr name="{name}" format="{fmt}" />\n')
            elif typ == "dimen":
                defs.append(f'    <dimen name="{name}">0dp</dimen>\n')
            elif typ == "style":
                defs.append(f'    <style name="{name}" />\n')
            elif typ == "xml":
                write(os.path.join(stub, "res", "xml", name + ".xml"), "<stub />\n")
            else:
                sys.exit(f"{res}: reference to {rname}: type {typ} not handled")
        write(os.path.join(stub, "res", "values", "public.xml"),
              '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n' + "".join(pub) + "</resources>\n")
        write(os.path.join(stub, "res", "values", "defs.xml"),
              '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n' + "".join(defs) + "</resources>\n")
        write(os.path.join(stub, "AndroidManifest.xml"),
              f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" '
              f'package="{TARGET}"><application /></manifest>\n')
        stub_apk = os.path.join(work, "stub.apk")
        run(aapt2, "compile", "--dir", os.path.join(stub, "res"), "-o", os.path.join(work, "stub.zip"))
        run(aapt2, "link", "--shared-lib", "-I", android_jar, "--manifest",
            os.path.join(stub, "AndroidManifest.xml"), "-o", stub_apk, os.path.join(work, "stub.zip"))

        # The overlay's device_profiles.xml: the launcher's, icon sizes x ICON_SCALE.
        src = os.path.join(work, "src")
        want, changes = {}, []
        for cfg, tree in trees.items():
            lines, stack, want_tree, grid = ['<?xml version="1.0" encoding="utf-8"?>\n'], [], [], None
            for depth, tag, attrs in tree:
                while len(stack) > depth:
                    lines.append("  " * (len(stack) - 1) + f"</{stack.pop()}>\n")
                vals = {name: (vtype, vdata, raw) for ns, name, rid, raw, vtype, vdata in attrs}
                label = vals.get("name", (0, 0, "?"))[2]
                if tag == "grid-option":
                    cat = vals.get("deviceCategory", (0, 0, None))[1]
                    fixed = vals.get("isFixedLandscape", (0, 0, None))[1] != 0
                    grid = (label, bool(cat & DEVICE_PHONE) and not fixed)
                scale = tag == "display-option" and grid is not None and grid[1]
                parts, want_attrs = [], []
                if depth == 0:
                    parts.append(f'xmlns:launcher="{NS_LAUNCHER}"')
                for ns, name, rid, raw, vtype, vdata in attrs:
                    if rid >> 24 != 0x7f:
                        sys.exit(f"{res}: {tag}@{name}: not a launcher attribute")
                    q = f"launcher:{name}"
                    if vtype == T_STRING:
                        text = xml_escape(raw)
                    elif vtype == T_FLOAT:
                        v = struct.unpack("<f", struct.pack("<I", vdata))[0]
                        if scale and name in ICON_ATTRS:
                            nv = round(v * ICON_SCALE, 4)
                            changes.append((cfg, grid[0], label, name, v, nv))
                            v = nv
                            vdata = struct.unpack("<I", struct.pack("<f", v))[0]
                        text = fmt_float(v)
                    elif vtype == T_INT_DEC:
                        text = str(struct.unpack("<i", struct.pack("<I", vdata))[0])
                    elif vtype == T_INT_HEX:
                        text = f"0x{vdata:08x}"
                    elif vtype == T_BOOL:
                        text = "true" if vdata else "false"
                    elif vtype == T_REF:
                        typ, rn = ids[vdata].split("/", 1)
                        text = f"@{TARGET}:{typ}/{rn}"
                    else:
                        sys.exit(f"{res}: {tag}@{name}: value type 0x{vtype:02x} not handled")
                    parts.append(f'{q}="{text}"')
                    want_attrs.append((name, rid & 0xFFFFFF, vtype, vdata))
                want_tree.append((depth, tag, want_attrs))
                ind = "  " * depth
                lines.append(ind + f"<{tag}" + "".join(f"\n{ind}    {p}" for p in parts) + ">\n")
                stack.append(tag)
            while stack:
                lines.append("  " * (len(stack) - 1) + f"</{stack.pop()}>\n")
            write(os.path.join(src, "res", res_dir("xml", cfg), "device_profiles.xml"), "".join(lines))
            want[cfg] = want_tree
        if not changes:
            sys.exit(f"{res}: no phone icon size found")
        write(os.path.join(src, "AndroidManifest.xml"), manifest(ICONS_PKG))
        os.makedirs(out_dir, exist_ok=True)
        out_apk = os.path.join(out_dir, ICONS_APK)
        link(build_tools, android_jar, key, cert, src, out_apk, includes=[stub_apk])

        # Read back: same tree as the launcher's, launcher references now dynamic
        # (package STUB_LIB_ID), icon sizes as meant.
        dump = run(aapt2, "dump", "resources", out_apk)
        if not re.search(rf"0x{STUB_LIB_ID:02x} -> {re.escape(TARGET)}\b", dump):
            sys.exit(f"{out_apk}: no dynamic reference table entry 0x{STUB_LIB_ID:02x} -> {TARGET}:\n{dump}")
        got, _ = dump_resources(aapt2, out_apk)
        if set(got) != {res}:
            sys.exit(f"{out_apk}: unexpected resources {sorted(got)}")
        with zipfile.ZipFile(out_apk) as z:
            for cfg, want_tree in want.items():
                f = re.match(r"\(file\) (\S+) type=XML", got[res].get(cfg, ""))
                if not f:
                    sys.exit(f"{out_apk}: {res} ({cfg}) missing")
                tree = parse_axml(z.read(f.group(1)))
                norm = []
                for depth, tag, attrs in tree:
                    na = []
                    for ns, name, rid, raw, vtype, vdata in attrs:
                        if ns != NS_LAUNCHER or rid >> 24 != STUB_LIB_ID:
                            sys.exit(f"{out_apk}: {tag}@{name} id 0x{rid:08x} ns {ns}: not dynamic")
                        if vtype == T_DYN_REF:
                            if vdata >> 24 != STUB_LIB_ID:
                                sys.exit(f"{out_apk}: {tag}@{name} -> 0x{vdata:08x}: not dynamic")
                            vtype, vdata = T_REF, (0x7f << 24) | (vdata & 0xFFFFFF)
                        na.append((name, rid & 0xFFFFFF, vtype, vdata))
                    norm.append((depth, tag, na))
                if norm != want_tree:
                    for a, b in zip(norm, want_tree):
                        if a != b:
                            sys.exit(f"{out_apk}: {res} ({cfg}) differs:\n got  {a}\n want {b}")
                    sys.exit(f"{out_apk}: {res} ({cfg}) differs in length")
        check_manifest(aapt2, out_apk, ICONS_PKG)
        for cfg, grid, opt, name, v, nv in changes:
            log(f"{TARGET:22s} {res} ({cfg or 'default'}) {grid:12s} {opt:26s} {name:18s} "
                f"{fmt_float(v):>6s} -> {fmt_float(nv)}")
        return out_apk
    finally:
        shutil.rmtree(work)


def build_all(launcher_apk, out_dir, key, cert, build_tools, android_jar, rom_overlays=None, log=print):
    return [build(launcher_apk, out_dir, key, cert, build_tools, android_jar, rom_overlays, log),
            build_icons(launcher_apk, out_dir, key, cert, build_tools, android_jar, rom_overlays, log)]


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    for a in ("launcher-apk", "out", "key", "cert", "build-tools", "android-jar"):
        ap.add_argument("--" + a, required=True)
    ap.add_argument("--rom-overlays", help="ROM overlays in partition sub-folders (vendor/, product/...)")
    ap.add_argument("--only", choices=("motion", "icons"))
    o = ap.parse_args()
    if not o.rom_overlays:
        print("warning: no --rom-overlays: ROM overlays of the launcher were not checked", file=sys.stderr)
    args = (o.launcher_apk, o.out, o.key, o.cert, o.build_tools, o.android_jar, o.rom_overlays)
    if o.only != "icons":
        print(build(*args))
    if o.only != "motion":
        print(build_icons(*args))


if __name__ == "__main__":
    main()
