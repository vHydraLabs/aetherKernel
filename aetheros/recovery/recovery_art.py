#!/usr/bin/env python3
"""aetherOS art for LineageOS' recovery: python3 recovery_art.py <font.otf> <in res/images> <out dir>

Draws, in the size and PNG kind of the recovery's own files (so minui loads them
as before), white on black:
  logo_image.png         the "aether" wordmark in a pill, RECOVERY under it
  logo_image_switch.png  the same with the recovery (R, chosen) and fastboot (F) marks
  fastbootd.png          the same with FASTBOOTD
  loop00000..NNNNN.png   the busy animation: the aetherOS mark, an arc going round it
Only these files are replaced; the recovery's texts, fonts and menu are its own.
"""
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

MARK = [(54, 30), (74, 70), (66, 70), (54, 45), (42, 70), (34, 70)]   # gen_overlays.MARK
WHITE, SOFT = (255, 255, 255), (200, 200, 204)
SS = 3   # supersampling


def fitted_font(path, text, max_w, max_h):
    size = max_h
    while size > 8:
        f = ImageFont.truetype(path, size)
        l, t, r, b = f.getbbox(text)
        if r - l <= max_w and b - t <= max_h:
            return f
        size -= 1
    return ImageFont.truetype(path, 8)


def spaced(draw, cx, y, text, font, fill, spacing):
    widths = [font.getlength(ch) for ch in text]
    total = sum(widths) + spacing * (len(text) - 1)
    x = cx - total / 2
    for ch, w in zip(text, widths):
        draw.text((x, y), ch, font=font, fill=fill)
        x += w + spacing


def mark(draw, box, fill):
    xs, ys = [p[0] for p in MARK], [p[1] for p in MARK]
    s = min((box[2] - box[0]) / (max(xs) - min(xs)), (box[3] - box[1]) / (max(ys) - min(ys)))
    ox = box[0] + ((box[2] - box[0]) - (max(xs) - min(xs)) * s) / 2
    oy = box[1] + ((box[3] - box[1]) - (max(ys) - min(ys)) * s) / 2
    draw.polygon([(ox + (x - min(xs)) * s, oy + (y - min(ys)) * s) for x, y in MARK], fill=fill)


def logo(font_path, size, label, switch=False):
    w, h = size
    im = Image.new("RGB", (w * SS, h * SS), (0, 0, 0))
    d = ImageDraw.Draw(im)
    # Pill: 2/3 of the image high at most, like LineageOS' (a thin outline).
    px0, py0, px1, py1 = 0.02 * w, 0.15 * h, 0.98 * w, 0.62 * h
    d.rounded_rectangle([px0 * SS, py0 * SS, px1 * SS, py1 * SS], radius=(py1 - py0) / 2 * SS,
                        outline=WHITE, width=round(3 * SS))
    word = fitted_font(font_path, "aether", 0.34 * w * SS, 0.2 * h * SS)
    l, t, r, b = word.getbbox("aether")
    cy = (py0 + py1) / 2 * SS
    d.text((w / 2 * SS - (l + r) / 2, cy - (t + b) / 2), "aether", font=word, fill=WHITE)
    if switch:
        # R: recovery, chosen (filled diamond and a dot); F: fastboot (outlined triangle).
        rx, r0 = 0.145 * w * SS, 0.07 * h * SS
        d.polygon([(rx, cy - r0), (rx + r0, cy), (rx, cy + r0), (rx - r0, cy)], fill=WHITE)
        small = ImageFont.truetype(font_path, round(0.075 * h * SS))
        d.text((rx, cy), "R", font=small, fill=(0, 0, 0), anchor="mm")
        d.ellipse([rx - 5 * SS, cy + r0 + 10 * SS, rx + 5 * SS, cy + r0 + 20 * SS], fill=WHITE)
        fx, f0 = 0.855 * w * SS, 0.075 * h * SS
        d.polygon([(fx, cy - f0), (fx + f0 * 1.1, cy + f0 * 0.8), (fx - f0 * 1.1, cy + f0 * 0.8)],
                  outline=WHITE, width=round(3 * SS))
        d.text((fx, cy + f0 * 0.25), "F", font=small, fill=WHITE, anchor="mm")
    cap = ImageFont.truetype(font_path, round(0.065 * h * SS))
    spaced(d, w / 2 * SS, (py1 + 0.07 * h) * SS, label, cap, SOFT, 0.03 * w * SS)
    return im.resize((w, h), Image.LANCZOS)


def loop_frame(size, i, n):
    w, h = size
    im = Image.new("RGB", (w * SS, h * SS), (0, 0, 0))
    d = ImageDraw.Draw(im)
    c, r = w / 2 * SS, 0.3 * w * SS
    d.ellipse([c - r, c - r, c + r, c + r], outline=(48, 48, 52), width=round(4 * SS))
    start = 360 * i / n - 90
    # The arc, brighter at its head.
    for k in range(24):
        a0 = start + k * 4.5
        shade = round(70 + 185 * (k + 1) / 24)
        d.arc([c - r, c - r, c + r, c + r], a0, a0 + 5.5, fill=(shade, shade, shade), width=round(6 * SS))
    mark(d, (c - 0.14 * w * SS, c - 0.13 * w * SS, c + 0.14 * w * SS, c + 0.13 * w * SS), WHITE)
    glow = im.filter(ImageFilter.GaussianBlur(10 * SS))
    im = Image.blend(glow, im, 0.75)
    im = Image.composite(Image.new("RGB", im.size, (0, 0, 0)), im, Image.new("L", im.size, 0))
    return im.resize((w, h), Image.LANCZOS)


def save_like(im, ref_path, out_path):
    ref = Image.open(ref_path)
    if im.size != ref.size:
        raise SystemExit(f"{out_path}: {im.size} != {ref.size}")
    if ref.mode == "P":
        im = im.convert("P", palette=Image.ADAPTIVE, colors=256)
    elif ref.mode != "RGB":
        raise SystemExit(f"{ref_path}: unexpected PNG mode {ref.mode}")
    im.save(out_path, optimize=True)
    back = Image.open(out_path)
    if back.mode != ref.mode or back.size != ref.size:
        raise SystemExit(f"{out_path}: reads back as {back.mode} {back.size}")


def main(font_path, src, out):
    os.makedirs(out, exist_ok=True)
    made = []
    for name, label, switch in (("logo_image.png", "RECOVERY", False), ("logo_image_switch.png", "RECOVERY", True),
                                ("fastbootd.png", "FASTBOOTD", False)):
        ref = os.path.join(src, name)
        save_like(logo(font_path, Image.open(ref).size, label, switch), ref, os.path.join(out, name))
        made.append(name)
    loops = sorted(f for f in os.listdir(src) if f.startswith("loop") and f.endswith(".png"))
    if len(loops) < 10 or loops != [f"loop{i:05d}.png" for i in range(len(loops))]:
        raise SystemExit(f"unexpected loop frames: {loops[:3]}... ({len(loops)})")
    for i, name in enumerate(loops):
        ref = os.path.join(src, name)
        save_like(loop_frame(Image.open(ref).size, i, len(loops)), ref, os.path.join(out, name))
        made.append(name)
    print("\n".join(made))


if __name__ == "__main__":
    main(*sys.argv[1:4])
