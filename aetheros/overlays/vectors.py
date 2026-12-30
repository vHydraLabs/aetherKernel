#!/usr/bin/env python3
"""Text as vector outlines, for Android VectorDrawables and Lottie shapes.

The glyph outlines come from the font file itself (fontTools), so a wordmark
drawn here is the font's own shape, the same as the boot animation's text.
Coordinates are returned in a target box (viewport units, y down).
"""
from fontTools.pens.recordingPen import RecordingPen
from fontTools.ttLib import TTFont


class Text:
    """Outlines of `text` in `font`: contours of (point, in_ctrl, out_ctrl), font units, y up."""

    def __init__(self, font_path, text, tracking=0.0):
        font = TTFont(font_path)
        gs = font.getGlyphSet()
        cmap = font.getBestCmap()
        hmtx = font["hmtx"]
        self.upm = font["head"].unitsPerEm
        self.contours = []
        x = 0.0
        for ch in text:
            if ord(ch) not in cmap:
                raise SystemExit(f"{font_path} has no glyph for {ch!r}")
            name = cmap[ord(ch)]
            pen = RecordingPen()
            gs[name].draw(pen)
            self._add(pen.value, x)
            x += hmtx[name][0] + tracking * self.upm
        self.advance = x - tracking * self.upm
        xs = [p[0] for c in self.contours for p, _, _ in c]
        ys = [p[1] for c in self.contours for p, _, _ in c]
        self.bbox = (min(xs), min(ys), max(xs), max(ys))

    def _add(self, ops, dx):
        cur = None
        for op, args in ops:
            if op == "moveTo":
                (px, py), = args
                cur = [[(px + dx, py), None, None]]
            elif op == "lineTo":
                (px, py), = args
                cur.append([(px + dx, py), None, None])
            elif op == "curveTo":
                (c1, c2, p) = args
                cur[-1][2] = (c1[0] + dx, c1[1])
                cur.append([(p[0] + dx, p[1]), (c2[0] + dx, c2[1]), None])
            elif op == "qCurveTo":
                # TrueType quadratics (implied on-curve points between off-curve ones).
                pts = list(args)
                start = cur[-1][0]
                offs, end = pts[:-1], pts[-1]
                for k, q in enumerate(offs):
                    q = (q[0] + dx, q[1])
                    e = end if k == len(offs) - 1 else ((offs[k][0] + offs[k + 1][0]) / 2, (offs[k][1] + offs[k + 1][1]) / 2)
                    e = (e[0] + dx, e[1])
                    c1 = (start[0] + 2 / 3 * (q[0] - start[0]), start[1] + 2 / 3 * (q[1] - start[1]))
                    c2 = (e[0] + 2 / 3 * (q[0] - e[0]), e[1] + 2 / 3 * (q[1] - e[1]))
                    cur[-1][2] = c1
                    cur.append([e, c2, None])
                    start = e
            elif op in ("closePath", "endPath"):
                if len(cur) > 1 and _close(cur[0][0], cur[-1][0]):
                    last = cur.pop()
                    cur[0][1] = last[1]
                self.contours.append([tuple(v) for v in cur])
                cur = None
            else:
                raise SystemExit(f"unexpected pen operation {op}")

    def fit(self, box, align="center"):
        """Map to box=(x0, y0, x1, y1) in viewport units (y down), keeping proportions."""
        bx0, by0, bx1, by1 = self.bbox
        x0, y0, x1, y1 = box
        s = min((x1 - x0) / (bx1 - bx0), (y1 - y0) / (by1 - by0))
        w, h = (bx1 - bx0) * s, (by1 - by0) * s
        ox = x0 + ((x1 - x0) - w) / 2 if align == "center" else x0
        oy = y0 + ((y1 - y0) - h) / 2

        def t(p):
            return None if p is None else (ox + (p[0] - bx0) * s, oy + (by1 - p[1]) * s)

        return [[(t(p), t(i), t(o)) for p, i, o in c] for c in self.contours]


    def place(self, em, cx, baseline):
        """Font size em (viewport units), centred on cx, baseline at y=baseline (y down)."""
        s = em / self.upm
        ox = cx - (self.bbox[0] + self.bbox[2]) / 2 * s

        def t(p):
            return None if p is None else (ox + p[0] * s, baseline - p[1] * s)

        return [[(t(p), t(i), t(o)) for p, i, o in c] for c in self.contours]


def _close(a, b):
    return abs(a[0] - b[0]) < 1e-6 and abs(a[1] - b[1]) < 1e-6


def _f(v):
    s = f"{v:.2f}".rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def path_data(contours):
    """SVG / VectorDrawable pathData (absolute commands)."""
    out = []
    for c in contours:
        p0 = c[0][0]
        out.append(f"M{_f(p0[0])},{_f(p0[1])}")
        n = len(c)
        for k in range(1, n + 1):
            a, b = c[k - 1], c[k % n]
            if a[2] is None and b[1] is None:
                out.append(f"L{_f(b[0][0])},{_f(b[0][1])}")
            else:
                c1 = a[2] or a[0]
                c2 = b[1] or b[0]
                out.append(f"C{_f(c1[0])},{_f(c1[1])} {_f(c2[0])},{_f(c2[1])} {_f(b[0][0])},{_f(b[0][1])}")
        out.append("Z")
    return "".join(out)


def lottie_shapes(contours):
    """Lottie 'sh' items (closed paths; tangents relative to their vertex)."""
    shapes = []
    for k, c in enumerate(contours):
        v, i, o = [], [], []
        for p, ci, co in c:
            v.append([round(p[0], 2), round(p[1], 2)])
            i.append([round(ci[0] - p[0], 2), round(ci[1] - p[1], 2)] if ci else [0, 0])
            o.append([round(co[0] - p[0], 2), round(co[1] - p[1], 2)] if co else [0, 0])
        shapes.append({"ty": "sh", "nm": f"c{k}", "ks": {"a": 0, "k": {"i": i, "o": o, "v": v, "c": True}}})
    return shapes
