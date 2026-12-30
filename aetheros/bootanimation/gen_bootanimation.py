#!/usr/bin/env python3
"""aetherOS boot animation: the word "aether" with a highlight sweeping across it.

    python3 gen_bootanimation.py <font.otf> <out-dir> [--preview]

Writes <out-dir>/bootanimation.zip (Android format: stored zip, desc.txt +
part0/ frames) and, with --preview, <out-dir>/bootanimation-preview.gif.
Font: Inter Display Light (SIL Open Font License); only rendered glyphs end
up in the frames.

Timing: part0 is the sweep (SWEEP frames), then the animation holds the plain
word for HOLD frames (desc.txt pause) and loops until Android has booted.
"""
import math
import os
import sys
import zipfile

from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 1080, 360          # frame size; bootanimation centres it on the 1080x2400 screen
FPS = 30
SWEEP = 40                # frames of highlight travel (1.33 s)
HOLD = 26                 # frames with no highlight before the next sweep (0.87 s)
TEXT = "aether"
BASE = (150, 156, 166)    # soft grey-white, so the highlight reads
PEAK = (255, 255, 255)
BAND = 70                 # highlight half-width in px
SLANT = 0.35              # the band leans: x shifts with y


def text_mask(font_path):
    font = ImageFont.truetype(font_path, 150)
    m = Image.new("L", (W, H), 0)
    ImageDraw.Draw(m).text((W / 2, H / 2), TEXT, font=font, fill=255, anchor="mm")
    return m


def frame(mask, t):
    """t in [0, 1]: highlight centre goes from left of the word to right of it."""
    box = mask.getbbox()
    x0, x1 = box[0] - 2 * BAND, box[2] + 2 * BAND
    cx = x0 + (x1 - x0) * t
    light = Image.new("L", (W, H), 0)
    px = light.load()
    for y in range(box[1], box[3]):
        c = cx + (y - H / 2) * SLANT
        for x in range(max(0, int(c - 3 * BAND)), min(W, int(c + 3 * BAND))):
            px[x, y] = int(255 * math.exp(-((x - c) / BAND) ** 2))
    shine = Image.composite(light, Image.new("L", (W, H), 0), mask)
    out = Image.new("RGB", (W, H), (0, 0, 0))
    out.paste(Image.new("RGB", (W, H), BASE), (0, 0), mask)
    out.paste(Image.new("RGB", (W, H), PEAK), (0, 0), shine)
    # a faint glow that follows the highlight
    glow = shine.filter(ImageFilter.GaussianBlur(14)).point(lambda v: v * 0.35)
    out.paste(Image.new("RGB", (W, H), PEAK), (0, 0), glow)
    return out


def main():
    font_path, out_dir = sys.argv[1], sys.argv[2]
    os.makedirs(out_dir, exist_ok=True)
    mask = text_mask(font_path)
    frames = [frame(mask, i / (SWEEP - 1)) for i in range(SWEEP)]
    zpath = os.path.join(out_dir, "bootanimation.zip")
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_STORED) as z:   # Android requires a stored zip
        z.writestr("desc.txt", f"{W} {H} {FPS}\nc 0 {HOLD} part0\n")
        for i, f in enumerate(frames):
            path = os.path.join(out_dir, "frame.png")
            f.quantize(colors=256).save(path, optimize=True)
            z.write(path, f"part0/{i:05d}.png")
        os.remove(os.path.join(out_dir, "frame.png"))
    if "--preview" in sys.argv:
        hold = frame(mask, -1)           # highlight off-screen: the plain word
        seq = frames + [hold] * HOLD
        seq = [f.resize((W // 2, H // 2), Image.LANCZOS) for f in seq * 2]
        seq[0].save(os.path.join(out_dir, "bootanimation-preview.gif"), save_all=True,
                    append_images=seq[1:], duration=int(1000 / FPS), loop=0)
    print(zpath)


if __name__ == "__main__":
    main()
