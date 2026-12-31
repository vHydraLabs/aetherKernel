"""Cut aetherOS' app icons out of the three icon sheets (sheets/sheetN.webp).

The sheets were made by the project owner with an image generator, to a written
brief (frosted acrylic glyphs on gradient squircles, one top light). Each icon is
cut out, its background extended past its own rounded corners (so any launcher
mask shows no sheet background), and saved as the full background layer of an
adaptive icon: 432 x 432 px (108 dp at xxxhdpi), the icon itself in the middle
288 px (the 72 dp a launcher shows), the 72 px around it its edge colours,
repeated (the parallax margin).

    python3 cut_sheets.py sheets/ .
"""
import sys
import numpy as np
from PIL import Image
from scipy import ndimage as nd
src, out = sys.argv[1], sys.argv[2]
names = {1: ["phone","messages","contacts","camera","gallery","music"],
         2: ["files","clock","calendar","calculator","browser","recorder"],
         3: ["settings","aethersettings","kernelmanager"]}
for k, ns in names.items():
    im = np.asarray(Image.open(f"{src}/sheet{k}.webp").convert("RGB")).astype(int)
    h, w, _ = im.shape
    # background: median of the border
    border = np.concatenate([im[:8].reshape(-1,3), im[-8:].reshape(-1,3), im[:, :8].reshape(-1,3), im[:, -8:].reshape(-1,3)])
    bg = np.median(border, axis=0)
    diff = np.abs(im - bg).max(axis=2)
    m = diff > 6
    m = nd.binary_closing(m, iterations=4)
    m = nd.binary_fill_holes(m)
    m = nd.binary_opening(m, iterations=3)
    lab, n = nd.label(m)
    objs = nd.find_objects(lab)
    comps = [(sl, (lab[sl] == i + 1).sum()) for i, sl in enumerate(objs)]
    comps = [c for c in comps if c[1] > 60000]
    comps.sort(key=lambda c: (round(c[0][0].start / 200), c[0][1].start))
    print(k, bg, [(c[0][1].start, c[0][0].start, c[0][1].stop - c[0][1].start, c[0][0].stop - c[0][0].start) for c in comps])
    assert len(comps) == len(ns), (k, len(comps))
    # a light icon can lose an edge against the light sheet: take the size and the
    # row centre from the icons of the same row
    rows = {}
    for sl, _ in comps:
        rows.setdefault(round(sl[0].start / 200), []).append(sl)
    for (sl, _), name in zip(comps, ns):
        y0, y1, x0, x1 = sl[0].start, sl[0].stop, sl[1].start, sl[1].stop
        row = rows[round(y0 / 200)]
        s = int(np.median([max(r[0].stop - r[0].start, r[1].stop - r[1].start) for r in row]))
        cx = (x0 + x1) // 2
        cy = int(np.median([(r[0].start + r[0].stop) // 2 for r in row if (r[0].stop - r[0].start) > 0.95 * (r[1].stop - r[1].start)]))
        y0, x0 = cy - s // 2, cx - s // 2
        crop = im[y0:y0 + s, x0:x0 + s].astype(np.uint8)
        mask = m[y0:y0 + s, x0:x0 + s]
        # shrink the mask 3 px: the antialiased edge blends with the sheet's background
        inner = nd.binary_erosion(mask, iterations=12)
        if name in ('calendar', 'aethersettings'):   # light icons on the light sheet: the ideal rounded square
            yy, xx = np.mgrid[0:s, 0:s]
            r = 0.27 * s
            dx = np.maximum(np.abs(xx - s / 2) - (s / 2 - r), 0)
            dy = np.maximum(np.abs(yy - s / 2) - (s / 2 - r), 0)
            inner = (dx * dx + dy * dy) <= r ** 2
            inner = nd.binary_erosion(inner, iterations=12)
            mask = inner
        # full bleed: every pixel outside the icon takes the colour of the nearest pixel inside
        _, (iy, ix) = nd.distance_transform_edt(~inner, return_indices=True)
        full = crop[iy, ix]
        icon = np.asarray(Image.fromarray(full).resize((288, 288), Image.LANCZOS))
        layer = np.pad(icon, ((72, 72), (72, 72), (0, 0)), mode="edge")
        Image.fromarray(layer).save(f"{out}/{name}.webp", lossless=False, quality=94, method=6)
