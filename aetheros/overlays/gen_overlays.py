#!/usr/bin/env python3
"""Build the aetherOS runtime resource overlays (RROs) for a LineageOS build.

    python3 gen_overlays.py --apks <dir> --wallpaper <jpg> --out <dir> \
        --key <key.pk8> --cert <cert.x509.pem> --build-tools <dir> --android-jar <jar>

<dir> from --apks holds the target APKs taken from the ROM being rebranded
(platform-res.apk, LineageSetupWizard.apk, Updater.apk, LineageParts.apk).
Every string listed in SPEC is rewritten in every locale the target ships it
in, because a locale's own translation beats an overlay of the default value.
After linking, each overlay is dumped again and every value is compared with
what was meant: the build stops on any mismatch.

What is not rebranded on purpose: legal and privacy texts, statistics (they
are sent to LineageOS), Lineage Recovery, the Lineage SDK API level and
permission descriptions: they describe LineageOS components, which stay.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
import tempfile

NAME = "aetherOS"
VERSION = "27"
CODENAME = "Río de Janeiro"
REPO = "https://github.com/vHydraLabs/aetherKernel"
OTA_URL = ("https://raw.githubusercontent.com/vHydraLabs/aetherKernel/"
           "ccr-91b90d30-rh3imx/aetheros/ota/{device}.json")

# Shade panel alphas (LineageOS: fg 0.32, bg 0.32, scrim 0.4).
GLASS = {"fg": 0.2, "bg": 0.22, "scrim": 0.28}

# Transliterations of "LineageOS" some locales use instead of the Latin name.
TRANSLIT = ["لینیِج اواِس"]


def brand(v):
    """LineageOS -> aetherOS."""
    for t in ["LineageOS"] + TRANSLIT:
        if t in v:
            return v.replace(t, NAME)
    return None


def based(v):
    """LineageOS 24.0 -> aetherOS 27 · LineageOS 24.0 (list of builds in Updater)."""
    return v.replace("LineageOS", f"{NAME} {VERSION} · LineageOS") if "LineageOS" in v else None


def const(c):
    return lambda v: c


SPEC = {
    "platform": ("platform-res.apk", "lineageos.platform", {
        "lineage_version": brand,          # About phone: "aetherOS version"
        "lineage_updates": brand,          # Settings > System > "aetherOS updates"
        "lineageos_system_label": brand,
    }),
    "setupwizard": ("LineageSetupWizard.apk", "org.lineageos.setupwizard", {
        "os_name": const(NAME),            # "Welcome to aetherOS"
        "setup_services": brand,
    }),
    "updater": ("Updater.apk", "org.lineageos.updater", {
        "brand_name": brand,
        "header_build_version": const(f"{NAME} {VERSION} {CODENAME}"),
        "list_build_version": based,
        "list_build_version_date": based,
        "header_download_url": const("github.com/vHydraLabs/aetherKernel"),
        "menu_downloads_url": const(f"{REPO}/releases"),
        "menu_changelog_url": const(f"{REPO}/releases"),
        "report_issue_url": const(f"{REPO}/issues"),
        "updater_server_url": const(OTA_URL),
    }),
    "lineageparts": ("LineageParts.apk", "org.lineageos.lineageparts", {
        "lineageparts_title": brand,
    }),
}

PSEUDO = re.compile(r"(^|-)(en-rXA|ar-rXB|en-rXC)(-|$)")   # developer pseudo-locales


def run(*cmd, **kw):
    return subprocess.run(cmd, check=True, capture_output=True, text=True, **kw).stdout


def dump_strings(aapt2, apk):
    """{name: {config: value}} for plain (unstyled) strings."""
    out, cur = {}, None
    for line in run(aapt2, "dump", "resources", apk).splitlines():
        m = re.match(r"\s+resource 0x[0-9a-f]+ string/(\S+)$", line)
        if m:
            cur = out.setdefault(m.group(1), {})
            continue
        if re.match(r"\s+resource ", line):
            cur = None
            continue
        m = re.match(r'\s+\(([^)]*)\) "(.*)"$', line)
        if cur is not None and m:
            cur[m.group(1)] = m.group(2)
    return out


def escape(v):
    v = v.replace("\\", "\\\\").replace("'", "\\'").replace('"', '\\"').replace("\n", "\\n")
    if v[:1] in ("@", "?"):
        v = "\\" + v
    return v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")


def manifest(pkg, target, priority=10):
    return f"""<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="{pkg}" android:versionCode="{VERSION}" android:versionName="{VERSION}">
    <application android:hasCode="false" />
    <overlay android:targetPackage="{target}" android:isStatic="true" android:priority="{priority}" />
</manifest>
"""


def link(bt, jar, key, cert, src, out_apk):
    aapt2 = os.path.join(bt, "aapt2")
    tmp = out_apk + ".d"
    os.makedirs(tmp, exist_ok=True)
    run(aapt2, "compile", "--dir", os.path.join(src, "res"), "-o", f"{tmp}/res.zip")
    run(aapt2, "link", "-o", f"{tmp}/unsigned.apk", "-I", jar,
        "--manifest", os.path.join(src, "AndroidManifest.xml"),
        "--min-sdk-version", "29", "--target-sdk-version", "37", "-0", "arsc",
        f"{tmp}/res.zip")
    run(os.path.join(bt, "zipalign"), "-f", "-p", "4", f"{tmp}/unsigned.apk", f"{tmp}/aligned.apk")
    run(os.path.join(bt, "apksigner"), "sign", "--key", key, "--cert", cert, "--v4-signing-enabled", "false",
        "--out", out_apk, f"{tmp}/aligned.apk")
    shutil.rmtree(tmp)


def main():
    ap = argparse.ArgumentParser()
    for a in ("apks", "wallpaper", "out", "key", "cert", "build-tools", "android-jar"):
        ap.add_argument("--" + a, required=True)
    o = ap.parse_args()
    aapt2 = os.path.join(o.build_tools, "aapt2")
    os.makedirs(o.out, exist_ok=True)
    work = tempfile.mkdtemp(prefix="aetheros-rro-")
    report = []

    for short, (apk, target, rules) in SPEC.items():
        strings = dump_strings(aapt2, os.path.join(o.apks, apk))
        want = {}                                    # config -> {name: value}
        for name, rule in rules.items():
            if name not in strings:
                sys.exit(f"{target}: string/{name} not found: is this the right build?")
            done = skipped = 0
            for cfg, val in strings[name].items():
                if PSEUDO.search(cfg):
                    continue
                new = rule(val)
                if new is None:
                    skipped += 1
                    report.append(f"  kept {target} {name} ({cfg}): {val!r}")
                    continue
                want.setdefault(cfg, {})[name] = new
                done += 1
            report.append(f"{target:28s} {name:26s} {done:3d} locales" + (f", {skipped} kept" if skipped else ""))
        src = os.path.join(work, short)
        for cfg, vals in want.items():
            d = os.path.join(src, "res", "values" + (f"-{cfg}" if cfg else ""))
            os.makedirs(d, exist_ok=True)
            with open(os.path.join(d, "strings.xml"), "w", encoding="utf-8") as f:
                f.write('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n')
                for n, v in sorted(vals.items()):
                    f.write(f'    <string name="{n}">{escape(v)}</string>\n')
                f.write("</resources>\n")
        with open(os.path.join(src, "AndroidManifest.xml"), "w") as f:
            f.write(manifest(f"dev.aetheros.overlay.{short}", target))
        out_apk = os.path.join(o.out, f"AetherOS{short.capitalize()}Overlay.apk")
        link(o.build_tools, o.android_jar, o.key, o.cert, src, out_apk)
        # Read the overlay back: every value must be exactly what was meant.
        got = dump_strings(aapt2, out_apk)
        for cfg, vals in want.items():
            for n, v in vals.items():
                if got.get(n, {}).get(cfg) != v:
                    sys.exit(f"{out_apk}: {n} ({cfg}) is {got.get(n, {}).get(cfg)!r}, expected {v!r}")

    # Default wallpaper: framework drawable/default_wallpaper (LineageOS sets its own
    # with a priority-1 overlay; this one has priority 10).
    src = os.path.join(work, "wallpaper")
    os.makedirs(os.path.join(src, "res", "drawable-nodpi"))
    shutil.copy(o.wallpaper, os.path.join(src, "res", "drawable-nodpi", "default_wallpaper.jpg"))
    with open(os.path.join(src, "AndroidManifest.xml"), "w") as f:
        f.write(manifest("dev.aetheros.overlay.wallpaper", "android"))
    link(o.build_tools, o.android_jar, o.key, o.cert, src, os.path.join(o.out, "AetherOSWallpaperOverlay.apk"))
    report.append("android                      default_wallpaper            nodpi")

    # Glass shade. SystemUI paints the notification shade / Quick Settings panel with
    # ShadeColors.shadePanel(): shade_panel_fg over shade_panel_bg, over
    # shade_panel_scrim, on top of SurfaceFlinger's real background blur (already on
    # in this build: ro.surface_flinger.supports_background_blur=1,
    # config_enableBlurExpansion=true). Lower alphas let more of the blurred content
    # through: total panel opacity goes from about 72 % to about 55 %. Colours and
    # lStar stay LineageOS' own; the blur radius is unchanged (no extra GPU cost).
    src = os.path.join(work, "glass")
    files = {}
    for night, (fg, bg_lstar) in {"": ("system_accent1_100", 98), "-night": ("system_accent1_800", 4)}.items():
        files[f"color{night}/shade_panel_fg_color.xml"] = (fg, GLASS["fg"], None)
        files[f"color{night}/shade_panel_bg_color.xml"] = ("system_neutral1_500", GLASS["bg"], bg_lstar)
    files["color/shade_panel_scrim_color.xml"] = ("#ff404040", GLASS["scrim"], None)
    for rel, (color, alpha, lstar) in files.items():
        os.makedirs(os.path.join(src, "res", os.path.dirname(rel)), exist_ok=True)
        ref = color if color.startswith("#") else f"@android:color/{color}"
        extra = f'\n          android:lStar="{lstar}"' if lstar is not None else ""
        with open(os.path.join(src, "res", rel), "w") as f:
            f.write('<?xml version="1.0" encoding="utf-8"?>\n'
                    '<selector xmlns:android="http://schemas.android.com/apk/res/android">\n'
                    f'    <item android:color="{ref}"{extra}\n          android:alpha="{alpha}" />\n'
                    '</selector>\n')
    with open(os.path.join(src, "AndroidManifest.xml"), "w") as f:
        f.write(manifest("dev.aetheros.overlay.glass", "android"))
    out_apk = os.path.join(o.out, "AetherOSGlassOverlay.apk")
    link(o.build_tools, o.android_jar, o.key, o.cert, src, out_apk)
    for rel, (color, alpha, lstar) in files.items():
        tree = run(aapt2, "dump", "xmltree", "--file", "res/" + rel.replace("-night/", "-night-v8/"), out_apk)
        if f"alpha(0x0101031f)={alpha}" not in tree or (lstar is not None and f"lStar(0x01010647)={lstar}" not in tree):
            sys.exit(f"{out_apk}: res/{rel} does not read back as written:\n{tree}")
    report.append(f"android                      shade_panel_*                alpha fg {GLASS['fg']}, bg {GLASS['bg']}, scrim {GLASS['scrim']}")

    shutil.rmtree(work)
    print("\n".join(report))


if __name__ == "__main__":
    main()
