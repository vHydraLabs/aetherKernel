#!/usr/bin/env python3
"""aetherOS liquid glass, system-wide: the files of the Magisk module aetheros-liquidglass.

  build_module.py --framework-res APK --out DIR --key PK8 --cert PEM \
      --build-tools DIR --android-jar JAR

What a module can reach in every app without changing Android's code: the
framework's own drawables, which every app drawing Android's dialogs and menus
(Theme.DeviceDefault, Theme.Material: Settings, the system apps, many others)
uses. One overlay on framework-res (android), static, in /product/overlay:

- drawable/dialog_background_material (dialogs): the same inset and corner
  radius, the surface colour at 90 %, a light sheen at the top and a thin rim.
- drawable/popup_background_material (menus, spinners): 16 dp corners
  instead of 2, colorBackgroundFloating at 94 %, the same sheen and rim.

Apps with their own dialogs (AppCompat, Material Components, Compose) keep
theirs. Refraction of what is behind a window is not possible here: that
needs SurfaceFlinger, which only blurs (see docs/AETHEROS.md, Glass).
Both drawables are checked against what they were written for, so a new
LineageOS stops the build.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
PKG = "dev.aetheros.overlay.liquidglass"
APK = "AetherOSLiquidGlassOverlay.apk"

# What the framework's drawables are now (aapt2 xmltree, element and attribute lines).
EXPECT = {
    "res/drawable/dialog_background_material.xml": [
        "E: inset", "inset(0x010104b5)=16.000000dp", "E: shape", "shape(0x0101019a)=0",
        "E: corners", "radius(0x010101a8)=?0x01010571", "E: solid", "color(0x010101a5)=?0x01010031"],
    "res/drawable/popup_background_material.xml": [
        "E: shape", "shape(0x0101019a)=0", "E: corners", "radius(0x010101a8)=2.000000dp",
        "E: solid", "color(0x010101a5)=?0x0112002b"],
}

SHEEN = """        <item>
            <shape android:shape="rectangle">
                <corners android:radius="{r}" />
                <gradient android:angle="270" android:type="linear"
                    android:startColor="@color/aetheros_glass_sheen" android:centerColor="#00FFFFFF"
                    android:endColor="#00FFFFFF" android:centerY="0.35" />
            </shape>
        </item>
        <item>
            <shape android:shape="rectangle">
                <corners android:radius="{r}" />
                <stroke android:width="1dp" android:color="@color/aetheros_glass_rim" />
            </shape>
        </item>
"""


def layers(r, fill):
    return ("    <layer-list>\n"
            "        <item>\n"
            "            <shape android:shape=\"rectangle\">\n"
            f"                <corners android:radius=\"{r}\" />\n"
            f"                <solid android:color=\"{fill}\" />\n"
            "            </shape>\n"
            "        </item>\n" + SHEEN.format(r=r) + "    </layer-list>\n")


NS = 'xmlns:android="http://schemas.android.com/apk/res/android"'
FILES = {
    "drawable/dialog_background_material.xml":
        f'<?xml version="1.0" encoding="utf-8"?>\n<inset {NS} android:inset="16dp">\n'
        + layers("?android:attr/dialogCornerRadius", "@color/aetheros_glass_dialog") + "</inset>\n",
    "drawable/popup_background_material.xml":
        f'<?xml version="1.0" encoding="utf-8"?>\n<layer-list {NS}>\n'
        + layers("16dp", "@color/aetheros_glass_popup").split("\n", 1)[1].rsplit("    </layer-list>", 1)[0]
        + "</layer-list>\n",
    "color/aetheros_glass_dialog.xml":
        f'<?xml version="1.0" encoding="utf-8"?>\n<selector {NS}>\n'
        '    <item android:color="?android:attr/colorBackground" android:alpha="0.90" />\n</selector>\n',
    "color/aetheros_glass_popup.xml":
        f'<?xml version="1.0" encoding="utf-8"?>\n<selector {NS}>\n'
        '    <item android:color="?android:attr/colorBackgroundFloating" android:alpha="0.94" />\n</selector>\n',
    "values/aetheros_glass.xml":
        '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
        '    <color name="aetheros_glass_sheen">#80FFFFFF</color>\n'
        '    <color name="aetheros_glass_rim">#99FFFFFF</color>\n</resources>\n',
    "values-night/aetheros_glass.xml":
        '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
        '    <color name="aetheros_glass_sheen">#1AFFFFFF</color>\n'
        '    <color name="aetheros_glass_rim">#33FFFFFF</color>\n</resources>\n',
}

MANIFEST = f"""<?xml version="1.0" encoding="utf-8"?>
<manifest {NS}
    package="{PKG}" android:versionCode="1" android:versionName="1">
    <application android:hasCode="false" />
    <overlay android:targetPackage="android" android:isStatic="true" android:priority="30" />
</manifest>
"""


def run(*cmd):
    r = subprocess.run(cmd, capture_output=True, text=True)
    if r.returncode:
        sys.exit(f"liquidglass: {os.path.basename(cmd[0])} failed:\n{(r.stderr or r.stdout)[-1500:]}")
    return r.stdout


def check_framework(aapt2, fw):
    for path, want in EXPECT.items():
        got = [re.sub(r"\(Raw.*", "", ln).strip() for ln in
               run(aapt2, "dump", "xmltree", "--file", path, fw).splitlines()]
        got = [g.split(":", 1)[1].strip() if g.startswith("A: ") else g for g in got if g.startswith(("E: ", "A: "))]
        got = [g.split("/android:", 1)[-1] if "/android:" in g else g for g in got]
        got = [re.sub(r" \(line=\d+\)", "", g) for g in got]
        if got != want:
            sys.exit(f"liquidglass: framework-res {path} is not what this was written for:\n{got}")


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    for a in ("framework-res", "out", "key", "cert", "build-tools", "android-jar"):
        ap.add_argument("--" + a, required=True)
    o = ap.parse_args()
    aapt2 = os.path.join(o.build_tools, "aapt2")
    check_framework(aapt2, o.framework_res)
    if os.path.exists(o.out):
        shutil.rmtree(o.out)
    tmp = tempfile.mkdtemp(prefix="aetheros-glass-")
    try:
        for rel, text in FILES.items():
            p = os.path.join(tmp, "res", rel)
            os.makedirs(os.path.dirname(p), exist_ok=True)
            open(p, "w").write(text)
        open(os.path.join(tmp, "AndroidManifest.xml"), "w").write(MANIFEST)
        run(aapt2, "compile", "--dir", os.path.join(tmp, "res"), "-o", f"{tmp}/res.zip")
        run(aapt2, "link", "-o", f"{tmp}/unsigned.apk", "-I", o.android_jar,
            "--manifest", f"{tmp}/AndroidManifest.xml", "--min-sdk-version", "29",
            "--target-sdk-version", "37", "-0", "arsc", f"{tmp}/res.zip")
        out_dir = os.path.join(o.out, "system", "product", "overlay")
        os.makedirs(out_dir)
        run(os.path.join(o.build_tools, "zipalign"), "-f", "-p", "4", f"{tmp}/unsigned.apk", f"{tmp}/aligned.apk")
        apk = os.path.join(out_dir, APK)
        run(os.path.join(o.build_tools, "apksigner"), "sign", "--key", o.key, "--cert", o.cert,
            "--v4-signing-enabled", "false", "--out", apk, f"{tmp}/aligned.apk")
    finally:
        shutil.rmtree(tmp)
    # Read back: the overlay targets android and holds exactly these resources.
    m = run(aapt2, "dump", "xmltree", "--file", "AndroidManifest.xml", apk)
    for want in (f'package="{PKG}"', 'targetPackage(0x01010021)="android"', "isStatic(0x0101055a)=true"):
        if want not in m:
            sys.exit(f"liquidglass: {APK} manifest lacks {want}")
    res = set(re.findall(r"resource 0x[0-9a-f]+ (\S+)", run(aapt2, "dump", "resources", apk)))
    want = {"drawable/dialog_background_material", "drawable/popup_background_material",
            "color/aetheros_glass_dialog", "color/aetheros_glass_popup",
            "color/aetheros_glass_sheen", "color/aetheros_glass_rim"}
    if res != want:
        sys.exit(f"liquidglass: {APK} holds {sorted(res)}, expected {sorted(want)}")
    for s in ("post-fs-data.sh", "service.sh"):
        shutil.copyfile(os.path.join(HERE, "module", s), os.path.join(o.out, s))
    print(f"liquidglass: {apk}: dialogs and menus in glass")


if __name__ == "__main__":
    main()
