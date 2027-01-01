#!/usr/bin/env python3
"""aetherOS Lawnchair motion: the files of the Magisk module aetheros-lawnchair.

  build_module.py --lawnchair-apk APK --framework-res APK --out DIR \
      --key PK8 --cert PEM --build-tools DIR --android-jar JAR

Lawnchair (the default home app) already has the launch animation of Android's
own launcher: the app grows out of its icon while the home screen blurs and
zooms back. Android refuses it to an ordinary app, so Lawnchair falls back to a
plain clip reveal. The module gives Lawnchair, and only Lawnchair, what that
animation needs, and nothing else:

- system/product/priv-app/Lawnchair/Lawnchair.apk: the same APK, as a
  privileged app (system/product/app/Lawnchair is hidden with .replace).
- system/product/etc/permissions/privapp-permissions-aetheros-lawnchair.xml:
  CONTROL_REMOTE_APP_TRANSITION_ANIMATIONS granted; every other privileged
  permission Lawnchair asks for denied, so it gets no more than today.
  (ro.control_privapp_permissions=enforce: a privileged permission with no
  entry stops the boot, so the list is computed from the APK and the ROM's
  framework, and checked.)
- system/product/etc/sysconfig/aetheros-lawnchair.xml: hidden-api-whitelisted-app
  for app.lawnchair (Android's per-app exemption for system apps; Lawnchair's
  launch code calls framework methods that are not in the public SDK).
- system/product/overlay/AetherOSLawnchairMotionOverlay.apk: the launch curve as
  a critically damped spring, the closing springs a little softer, and the
  home screen's blur behind an opening app 23 -> 48 px (glass).

Recents and gestures stay with LineageOS' launcher: Lawnchair 15 speaks
Android 15's launcher interface (IOverviewProxy), Android 17's SystemUI another
(ILauncherProxy), so Lawnchair as the recents provider would break gestures.

The module's scripts (aetheros/lawnchair/module) turn it off on a crash loop
or a failed boot. build.sh writes module.prop and zips the folder.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "overlays"))
import launcher_motion as lm  # noqa: E402

PKG = "app.lawnchair"
GRANT = ["android.permission.CONTROL_REMOTE_APP_TRANSITION_ANIMATIONS"]
PRIVILEGED = 0x10           # PermissionInfo.PROTECTION_FLAG_PRIVILEGED
BLUR = (23, 48)             # integer/max_depth_blur_radius, px: Lawnchair's value, ours


def run(*cmd):
    return subprocess.run(cmd, check=True, capture_output=True, text=True).stdout


def framework_levels(aapt2, framework_res):
    """{permission: protectionLevel} from framework-res.apk's manifest."""
    out, name, in_perm = {}, None, False
    for line in run(aapt2, "dump", "xmltree", "--file", "AndroidManifest.xml", framework_res).splitlines():
        if re.match(r"\s*E: ", line):
            in_perm = bool(re.match(r"\s*E: permission ", line))
            name = None
            continue
        if not in_perm:
            continue
        m = re.search(r':name\(0x01010003\)="([^"]+)"', line)
        if m:
            name = m.group(1)
        m = re.search(r"protectionLevel\(0x01010009\)=0x([0-9a-f]+)", line)
        if m and name:
            out[name] = int(m.group(1), 16)
    if len(out) < 500:
        sys.exit(f"{framework_res}: only {len(out)} permissions read")
    return out


def requested(aapt2, apk):
    pkg = re.search(r"package: (\S+)", run(aapt2, "dump", "permissions", apk))
    if not pkg or pkg.group(1) != PKG:
        sys.exit(f"{apk} is not {PKG}")
    return sorted(set(re.findall(r"uses-permission: name='([^']+)'", run(aapt2, "dump", "permissions", apk))))


def privapp_xml(perms, levels):
    priv = [p for p in perms if levels.get(p, 0) & PRIVILEGED]
    for g in GRANT:
        if g not in priv:
            sys.exit(f"{PKG} does not ask for {g}, or it is not privileged here")
    lines = ['<?xml version="1.0" encoding="utf-8"?>',
             "<!-- aetherOS (aetheros/lawnchair/build_module.py): Lawnchair's icon launch",
             "     animation. One privileged permission granted; every other privileged",
             "     permission it asks for denied, as before it was privileged. -->",
             "<permissions>", f'    <privapp-permissions package="{PKG}">']
    lines += [f'        <permission name="{p}" />' for p in GRANT]
    lines += [f'        <deny-permission name="{p}" />' for p in priv if p not in GRANT]
    lines += ["    </privapp-permissions>", "</permissions>", ""]
    return "\n".join(lines), priv


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    for a in ("lawnchair-apk", "framework-res", "out", "key", "cert", "build-tools", "android-jar"):
        ap.add_argument("--" + a, required=True)
    o = ap.parse_args()
    aapt2 = os.path.join(o.build_tools, "aapt2")
    levels = framework_levels(aapt2, o.framework_res)
    perms = requested(aapt2, o.lawnchair_apk)
    xml, priv = privapp_xml(perms, levels)

    out = o.out
    if os.path.exists(out):
        shutil.rmtree(out)
    d = lambda *p: os.path.join(out, "system", "product", *p)
    os.makedirs(d("priv-app", "Lawnchair"))
    shutil.copyfile(o.lawnchair_apk, d("priv-app", "Lawnchair", "Lawnchair.apk"))
    os.makedirs(d("app", "Lawnchair"))
    open(d("app", "Lawnchair", ".replace"), "w").close()
    os.makedirs(d("etc", "permissions"))
    with open(d("etc", "permissions", "privapp-permissions-aetheros-lawnchair.xml"), "w") as f:
        f.write(xml)
    os.makedirs(d("etc", "sysconfig"))
    with open(d("etc", "sysconfig", "aetheros-lawnchair.xml"), "w") as f:
        f.write('<?xml version="1.0" encoding="utf-8"?>\n'
                "<!-- aetherOS: Lawnchair's launch animation calls framework methods outside the\n"
                "     public SDK; Android lets a system app listed here use them. -->\n"
                f'<config>\n    <hidden-api-whitelisted-app package="{PKG}" />\n</config>\n')

    # The motion overlay: launcher_motion.py's springs, for Lawnchair, plus the blur.
    lm.TARGET = PKG
    lm.MOTION_PKG = "dev.aetheros.overlay.lawnchairmotion"
    lm.MOTION_APK = "AetherOSLawnchairMotionOverlay.apk"
    lm.INTEGERS = {"max_depth_blur_radius": BLUR}
    apk = lm.build(o.lawnchair_apk, d("overlay"), o.key, o.cert, o.build_tools, o.android_jar)

    for s in ("post-fs-data.sh", "service.sh"):
        shutil.copyfile(os.path.join(HERE, "module", s), os.path.join(out, s))
    # Read back: every privileged permission Lawnchair asks for has exactly one entry.
    got = open(d("etc", "permissions", "privapp-permissions-aetheros-lawnchair.xml")).read()
    for p in priv:
        if len(re.findall(rf'name="{re.escape(p)}"', got)) != 1:
            sys.exit(f"{p}: not exactly one entry in the privapp list")
    print(f"{PKG}: {len(perms)} permissions asked, {len(priv)} privileged: granted {GRANT}, "
          f"denied {len(priv) - len(GRANT)}")
    print(apk)


if __name__ == "__main__":
    main()
