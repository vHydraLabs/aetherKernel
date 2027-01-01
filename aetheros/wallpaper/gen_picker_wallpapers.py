#!/usr/bin/env python3
"""aetherOS wallpapers for the lock screen picker (aetherSettings), drawn here:
no photo, no image from elsewhere. 1080x2400 JPEGs, plus the default wallpaper
(gen_wallpaper.py's output), copied as given.

    python3 gen_picker_wallpapers.py <default-wallpaper.jpg> <out-dir> [preview.jpg]

Palette: white, greys, Atlantic blues, sand. No purple.
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageFilter

W, H = 1080, 2400
yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
u, v = xx / W, yy / H                      # 0..1 across, 0..1 down


def img(a):
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGB")


def mix(c0, c1, t):
    t = np.clip(t, 0, 1)[..., None]
    return np.array(c0, np.float32) * (1 - t) + np.array(c1, np.float32) * t


def blob(cx, cy, rx, ry):
    return np.exp(-(((xx - cx) / rx) ** 2 + ((yy - cy) / ry) ** 2))


def grain(a, amount=3.0, seed=1):
    rng = np.random.default_rng(seed)
    return a + rng.normal(0, amount, (H, W, 1)).astype(np.float32)


def ondas():
    """Black and white waves, a nod to the seafront of Copacabana."""
    y = yy + 46 * np.sin(xx / W * 2 * math.pi * 1.5 + yy / 260) + 18 * np.sin(xx / 90 + yy / 500)
    band = (np.sin(y / 38) > 0).astype(np.float32)
    band = np.asarray(Image.fromarray((band * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(1.2)),
                      np.float32) / 255
    a = mix((28, 29, 31), (236, 236, 233), band)
    shade = 0.82 + 0.18 * (1 - v)[..., None]
    return img(grain(a * shade, 2.0))


def atlantico():
    """Deep Atlantic blue with soft light coming through the water."""
    a = mix((8, 28, 52), (20, 86, 128), 1 - v)
    a = a + np.array((60, 140, 170), np.float32) * blob(W * 0.25, H * 0.2, 520, 700)[..., None] * 0.55
    a = a + np.array((180, 220, 230), np.float32) * blob(W * 0.85, H * 0.62, 420, 520)[..., None] * 0.30
    a = a + np.array((30, 110, 140), np.float32) * blob(W * 0.4, H * 0.95, 700, 380)[..., None] * 0.5
    return img(grain(a, 2.5, 2))


def areia():
    """Warm sand, soft dunes in the late sun."""
    a = mix((244, 232, 210), (226, 204, 168), v)
    for amp, per, ph, y0, dark in ((70, 1.1, 0.3, 0.50, 30), (90, 0.8, 1.7, 0.64, 34),
                                   (80, 1.3, 2.6, 0.78, 38), (60, 1.7, 4.0, 0.90, 40)):
        edge = H * y0 + amp * np.sin(xx / W * 2 * math.pi * per + ph)
        t = 1 / (1 + np.exp(np.clip(-(yy - edge) / 14, -60, 60)))            # the dune's crest: a soft but clear edge
        lit = np.exp(-np.maximum(yy - edge, 0) / 140)       # light just below the crest
        a = a - dark * t[..., None] + 14 * (t * lit)[..., None]
    a = a + np.array((255, 244, 220), np.float32) * blob(W * 0.72, H * 0.16, 360, 360)[..., None] * 0.22
    return img(grain(a, 2.0, 3))


def grafito():
    """Graphite with four soft dots of light, as in the boot animation."""
    a = mix((30, 31, 34), (10, 10, 12), v)
    for cx, cy in ((-1, -1), (1, -1), (-1, 1), (1, 1)):
        b = blob(W / 2 + cx * 120, H * 0.58 + cy * 120, 95, 95)
        a = a + np.array((255, 255, 255), np.float32) * (b ** 1.5)[..., None] * 0.85
    halo = blob(W / 2, H * 0.58, 520, 520)
    a = a + np.array((120, 125, 135), np.float32) * halo[..., None] * 0.25
    return img(grain(a, 2.0, 4))


def nevoa():
    """Light mist: white and pale greys, almost no colour."""
    a = mix((250, 250, 251), (214, 218, 224), v * 0.9 + 0.1 * u)
    a = a - np.array((30, 26, 20), np.float32) * blob(W * 0.2, H * 0.75, 600, 500)[..., None] * 0.5
    a = a + np.array((255, 255, 255), np.float32) * blob(W * 0.8, H * 0.3, 500, 600)[..., None] * 0.2
    return img(grain(a, 1.6, 5))


def maracana():
    """Night over the bay: deep navy to black, the city's lights along the shore."""
    a = mix((14, 22, 40), (2, 3, 6), v)
    rng = np.random.default_rng(7)
    shore = H * 0.64 + 30 * np.sin(xx / W * 2 * math.pi * 0.7 + 0.8)
    lights = np.zeros((H, W), np.float32)
    for _ in range(420):
        x = rng.uniform(0, W)
        y = float(np.interp(x, np.arange(W), shore[0])) + rng.normal(0, 14)
        lights += rng.uniform(0.3, 1.0) * np.exp(-(((xx - x) / 2.4) ** 2 + ((yy - y) / 2.4) ** 2))
    glow = np.asarray(Image.fromarray((np.clip(lights, 0, 1) * 255).astype(np.uint8))
                      .filter(ImageFilter.GaussianBlur(18)), np.float32) / 255
    a = a + np.array((255, 214, 160), np.float32) * np.clip(lights, 0, 1)[..., None] * 0.9
    a = a + np.array((255, 190, 130), np.float32) * glow[..., None] * 1.4
    return img(grain(a, 2.2, 6))


WALLPAPERS = [
    ("copacabana", "Copacabana", None),
    ("atlantico", "Atlántico", atlantico),
    ("ondas", "Ondas", ondas),
    ("areia", "Areia", areia),
    ("grafito", "Grafito", grafito),
    ("nevoa", "Névoa", nevoa),
    ("noite", "Noite", maracana),
]


def main(default_jpg, out_dir, preview=None):
    os.makedirs(out_dir, exist_ok=True)
    shots = []
    with open(os.path.join(out_dir, "wallpapers.txt"), "w", encoding="utf-8") as f:
        f.write("# file name<TAB>label, in picker order (gen_picker_wallpapers.py)\n")
        for key, label, fn in WALLPAPERS:
            im = Image.open(default_jpg).convert("RGB") if fn is None else fn()
            if im.size != (W, H):
                sys.exit(f"{key}: {im.size}, expected {(W, H)}")
            im.save(os.path.join(out_dir, key + ".jpg"), quality=90, optimize=True, progressive=True)
            f.write(f"{key}.jpg\t{label}\n")
            shots.append(im.resize((216, 480), Image.LANCZOS))
    if preview:
        sheet = Image.new("RGB", (len(shots) * 226 + 10, 490), (236, 237, 240))
        for i, s in enumerate(shots):
            sheet.paste(s, (10 + i * 226, 5))
        sheet.save(preview, quality=88)


if __name__ == "__main__":
    main(*sys.argv[1:])
