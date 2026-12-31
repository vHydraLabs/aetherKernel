#!/usr/bin/env python3
"""aetherOS fingerprint icon styles: four switchable SystemUI overlays.

    python3 gen_udfps.py --systemui-apk SystemUI.apk --out DIR --key K.pk8 --cert K.x509.pem \
        --build-tools BT --android-jar android.jar [--preview preview.png]

The lock screen shows SystemUI's drawable/ic_fingerprint over the under-display
sensor (DeviceEntryIconView, lineage-24.0). It is a still image, tinted by
SystemUI; so are these styles: one frame each, drawn here in white (the tint
gives the final colour). The light shown while the finger is on the sensor is
not touched: the optical sensor needs it.

  Remolino   rings with streaks and particles spiralling out
  Burbuja    a sphere of dots, brighter at its rim
  Polvo      rings of short radial dashes
  Halo       a thin glowing ring

Each style is a non-static overlay of com.android.systemui in the category
dev.aetheros.overlay.category.udfps, off by default (LineageOS' icon shows).
Aether Kernel Manager turns one on (cmd overlay enable-exclusive --category).
The icon keeps the size of LineageOS' (46 x 65 dp), the image centred in it.
"""
import argparse
import os
import shutil
import subprocess
import sys
import tempfile

import numpy as np
from PIL import Image

CATEGORY = "dev.aetheros.overlay.category.udfps"
STYLES = [  # (package suffix, label, renderer name)
    ("swirl", "Remolino", "swirl"),
    ("bubble", "Burbuja", "bubble"),
    ("stardust", "Polvo de estrellas", "stardust"),
    ("halo", "Halo", "halo"),
]
S = 512                      # square render, px
K = S / 360                  # the designs were drawn on a 360 px square
W_DP, H_DP = 46, 65          # LineageOS' ic_fingerprint
TAU = 2 * np.pi


class Canvas:
    def __init__(self):
        fy, fx = np.meshgrid(np.fft.fftfreq(S), np.fft.rfftfreq(S), indexing="ij")
        self.f2 = fx ** 2 + fy ** 2

    def blur(self, a, s):
        s *= K
        return np.fft.irfft2(np.fft.rfft2(a) * np.exp(-2 * (np.pi * s) ** 2 * self.f2), s=a.shape)

    @staticmethod
    def splat(x, y, a):
        img = np.zeros((S, S))
        xi, yi = np.floor(x).astype(int), np.floor(y).astype(int)
        dx, dy = x - xi, y - yi
        for ox, oy, w in ((0, 0, (1 - dx) * (1 - dy)), (1, 0, dx * (1 - dy)), (0, 1, (1 - dx) * dy), (1, 1, dx * dy)):
            X, Y = xi + ox, yi + oy
            m = (X >= 0) & (X < S) & (Y >= 0) & (Y < S)
            np.add.at(img, (Y[m], X[m]), (a * w)[m])
        return img


def render(name, t=0.9):
    """One frame of a style, as a 0..1 intensity map."""
    rng = np.random.default_rng(7)
    c = Canvas()
    C, R = S / 2, 96 * K
    xs, ys, am = [], [], []
    if name == "swirl":
        th = np.linspace(0, TAU, 6000, endpoint=False)
        for i in range(10):
            r, k, p, b = (R - 14 * K + 3 * K * i, int(rng.integers(1, 3)) * (1 if i % 2 else -1),
                          rng.uniform(0, TAU), rng.uniform(.4, 1))
            br = b * np.clip(np.cos(th - k * t - p), 0, 1) ** 6 + 0.04
            rr = r + 1.2 * K * np.sin(2 * th + k * t)
            xs.append(C + rr * np.cos(th)); ys.append(C + rr * np.sin(th)); am.append(br * 0.11 / K)
        a0, r0, sp = rng.uniform(0, TAU, 220), rng.uniform(0, 1, 220), rng.uniform(.6, 1.4, 220)
        life = (r0 + t / TAU) % 1
        rr = R + 10 * K + 55 * K * life
        ang = a0 + sp * life * 2.2
        xs.append(C + rr * np.cos(ang)); ys.append(C + rr * np.sin(ang))
        am.append(1.1 * np.sin(np.pi * life) ** 2 * (1 - life))
        img = c.splat(np.concatenate(xs), np.concatenate(ys), np.concatenate(am))
        out, gain = c.blur(img, 0.8) + 1.3 * c.blur(img, 9), 2.4
    elif name == "bubble":
        n = 1400
        i = np.arange(n) + .5
        ph, th = np.arccos(1 - 2 * i / n), np.pi * (1 + 5 ** .5) * i
        P = np.stack([np.cos(th) * np.sin(ph), np.sin(th) * np.sin(ph), np.cos(ph)], 1)
        ca, sa = np.cos(t), np.sin(t)
        x = P[:, 0] * ca + P[:, 2] * sa
        z = -P[:, 0] * sa + P[:, 2] * ca
        y = P[:, 1]
        tl = 0.35
        y2, z2 = y * np.cos(tl) - z * np.sin(tl), y * np.sin(tl) + z * np.cos(tl)
        wob = 1 + 0.03 * np.sin(3 * np.arctan2(y2, x) + 2 * t)
        a = (0.12 + 1.1 * (1 - np.abs(z2)) ** 2.2) * (0.55 + 0.45 * (z2 > 0))
        img = c.splat(C + R * wob * x, C + R * wob * y2, a * 0.75)
        out, gain = c.blur(img, 0.7) + 0.8 * c.blur(img, 6), 2.6
    elif name == "stardust":
        for j, r in enumerate(range(34, 96 + 16, 10)):
            r *= K
            m = int(2 * np.pi * r / (9 * K))
            a0 = np.arange(m) * TAU / m
            d, ph0, f = (1 if j % 2 else -1), rng.uniform(0, TAU, m), rng.integers(1, 4, m)
            a = a0 + d * t / m * 2
            tw = 0.25 + 0.75 * (0.5 + 0.5 * np.sin(f * t + ph0)) ** 3
            for s in np.linspace(-2.5, 2.5, 6):
                xs.append(C + (r + s * K) * np.cos(a)); ys.append(C + (r + s * K) * np.sin(a))
                am.append(tw * 0.35 * (1 - abs(s) / 4))
        m = 180
        a = np.arange(m) * TAU / m + t / 3
        xs.append(C + (R + 22 * K) * np.cos(a)); ys.append(C + (R + 22 * K) * np.sin(a)); am.append(np.full(m, 0.25))
        img = c.splat(np.concatenate(xs), np.concatenate(ys), np.concatenate(am))
        out, gain = c.blur(img, 0.6) + 0.7 * c.blur(img, 5), 3.0
    elif name == "halo":
        th = np.linspace(0, TAU, 4000, endpoint=False)
        br = 0.35 + 0.65 * (0.5 + 0.5 * np.cos(th - t)) ** 3
        img = c.splat(C + R * np.cos(th), C + R * np.sin(th), br * 0.16 / K)
        out, gain = c.blur(img, 1.2) + 1.6 * c.blur(img, 6) + 0.8 * c.blur(img, 16), 2.2
    else:
        raise ValueError(name)
    return 1 - np.exp(-1.6 * np.clip(gain * out, 0, None))


def icon_png(name, path):
    """White image, intensity as alpha, centred on a 46:65 canvas."""
    v = render(name)
    h = round(S * H_DP / W_DP)
    rgba = np.zeros((h, S, 4), np.uint8)
    rgba[..., :3] = 255
    top = (h - S) // 2
    rgba[top:top + S, :, 3] = np.round(255 * v).astype(np.uint8)
    Image.fromarray(rgba, "RGBA").save(path, optimize=True)
    return v


def run(*cmd):
    r = subprocess.run(cmd, capture_output=True, text=True)
    if r.returncode:
        sys.exit(f"{' '.join(cmd[:2])} failed:\n{r.stdout}{r.stderr}")
    return r.stdout


def check_target(o):
    """The overlay must cover every configuration of the target's resource."""
    out = run(os.path.join(o.build_tools, "aapt2"), "dump", "resources", o.systemui_apk)
    lines = out.splitlines()
    for i, line in enumerate(lines):
        if line.strip().endswith(" drawable/ic_fingerprint"):
            cfgs = []
            for nxt in lines[i + 1:]:
                if nxt.strip().startswith("resource "):
                    break
                cfgs.append(nxt.strip().split(" ")[0])
            if cfgs != ["()"]:
                sys.exit(f"SystemUI drawable/ic_fingerprint has configs {cfgs}: the overlay needs a look")
            return
    sys.exit("SystemUI has no drawable/ic_fingerprint")


def build(o, suffix, label, name, tmp):
    pkg = f"dev.aetheros.overlay.udfps.{suffix}"
    src = os.path.join(tmp, suffix)
    os.makedirs(f"{src}/res/drawable-nodpi")
    os.makedirs(f"{src}/res/drawable")
    os.makedirs(f"{src}/res/values")
    icon_png(name, f"{src}/res/drawable-nodpi/aetheros_fp_{suffix}.png")
    with open(f"{src}/res/drawable/ic_fingerprint.xml", "w") as f:
        f.write('<?xml version="1.0" encoding="utf-8"?>\n'
                '<layer-list xmlns:android="http://schemas.android.com/apk/res/android">\n'
                f'    <item android:width="{W_DP}dp" android:height="{H_DP}dp"\n'
                f'        android:drawable="@drawable/aetheros_fp_{suffix}" />\n'
                '</layer-list>\n')
    with open(f"{src}/res/values/strings.xml", "w") as f:
        f.write(f'<resources><string name="aetheros_udfps_label">{label}</string></resources>\n')
    with open(f"{src}/AndroidManifest.xml", "w") as f:
        f.write('<?xml version="1.0" encoding="utf-8"?>\n'
                f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{pkg}">\n'
                '    <overlay android:targetPackage="com.android.systemui"\n'
                f'        android:category="{CATEGORY}" />\n'
                '    <application android:hasCode="false" android:label="@string/aetheros_udfps_label" />\n'
                '</manifest>\n')
    aapt2 = os.path.join(o.build_tools, "aapt2")
    run(aapt2, "compile", "--dir", f"{src}/res", "-o", f"{src}/res.zip")
    run(aapt2, "link", "-o", f"{src}/unsigned.apk", "-I", o.android_jar,
        "--manifest", f"{src}/AndroidManifest.xml", "--min-sdk-version", "29",
        "--target-sdk-version", "37", "-0", "arsc", "--no-resource-deduping", f"{src}/res.zip")
    run(os.path.join(o.build_tools, "zipalign"), "-f", "-p", "4", f"{src}/unsigned.apk", f"{src}/aligned.apk")
    out = os.path.join(o.out, f"AetherOSUdfps{suffix.capitalize()}Overlay.apk")
    run(os.path.join(o.build_tools, "apksigner"), "sign", "--key", o.key, "--cert", o.cert,
        "--v4-signing-enabled", "false", "--out", out, f"{src}/aligned.apk")
    # read back: the target, the category, the drawable
    xml = run(aapt2, "dump", "xmltree", "--file", "AndroidManifest.xml", out)
    res = run(aapt2, "dump", "resources", out)
    if ('"com.android.systemui"' not in xml or CATEGORY not in xml or "isStatic" in xml
            or "drawable/ic_fingerprint" not in res):
        sys.exit(f"{out} does not read back as built")
    print(f"{out}: {pkg} ({label})")


def preview(path):
    tiles = []
    for _, label, name in STYLES:
        v = render(name)
        tiles.append(Image.fromarray(np.round(255 * v).astype(np.uint8)))
    sheet = Image.new("L", (S * len(tiles), S))
    for i, t in enumerate(tiles):
        sheet.paste(t, (i * S, 0))
    sheet.save(path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--systemui-apk")
    ap.add_argument("--out")
    ap.add_argument("--key")
    ap.add_argument("--cert")
    ap.add_argument("--build-tools")
    ap.add_argument("--android-jar")
    ap.add_argument("--preview")
    o = ap.parse_args()
    if o.preview:
        preview(o.preview)
    if not o.out:
        return
    check_target(o)
    os.makedirs(o.out, exist_ok=True)
    tmp = tempfile.mkdtemp()
    try:
        for suffix, label, name in STYLES:
            build(o, suffix, label, name, tmp)
    finally:
        shutil.rmtree(tmp)


if __name__ == "__main__":
    main()
