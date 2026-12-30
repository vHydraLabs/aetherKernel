#!/usr/bin/env python3
"""aetherOS boot and shutdown animations: the word "aether" in light.

    python3 gen_bootanimation.py <font.otf> <out-dir> [--preview]

Writes <out-dir>/bootanimation.zip and <out-dir>/shutdownanimation.zip
(Android format: stored zip, desc.txt + part folders of PNG frames) and, with
--preview, a GIF of each. Font: Inter Display Light (SIL Open Font License);
only rendered glyphs end up in the frames.

Boot (bootanimation.zip, read by Android's bootanimation from /product/media):
  part0  c 0 HOLD  a highlight sweeps across the word, then it holds; loops while
                   Android boots. Type c: the running loop finishes when boot ends.
  part1  c 1 0     outro, played once after boot has finished: the word brightens
                   to white, grows a little and fades into black.
Shutdown (shutdownanimation.zip, played by init when ro.init.shutdown_animation
is true; see system/core/init/reboot.cpp):
  part0  c 1 0     the word fades in, a highlight sweeps back from right to left,
                   then it dims to black.
  part1  p 0 0     black, until the phone is off.
"""
import math
import os
import sys
import zipfile

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

W, H = 1080, 360          # frame size; bootanimation centres it on the 1080x2400 screen
FPS = 30
SWEEP = 40                # frames of highlight travel (1.33 s)
HOLD = 26                 # frames with no highlight before the next sweep (0.87 s)
OUTRO = 24                # boot outro (0.8 s)
TEXT = "aether"
BASE = (150, 156, 166)    # soft grey-white, so the highlight reads
PEAK = (255, 255, 255)
BAND = 70                 # highlight half-width in px
SLANT = 0.35              # the band leans: x shifts with y


def text_mask(font_path, scale=1.0):
    font = ImageFont.truetype(font_path, round(150 * scale))
    m = Image.new("L", (W, H), 0)
    ImageDraw.Draw(m).text((W / 2, H / 2), TEXT, font=font, fill=255, anchor="mm")
    return m


def smooth(t):
    t = min(1.0, max(0.0, t))
    return t * t * (3 - 2 * t)


def ease_out(t):
    t = min(1.0, max(0.0, t))
    return 1 - (1 - t) ** 3


def shine_frame(mask, t, base=BASE, reverse=False):
    """t in [0, 1]: highlight centre crosses the word (right to left if reverse)."""
    box = mask.getbbox()
    x0, x1 = box[0] - 2 * BAND, box[2] + 2 * BAND
    cx = x0 + (x1 - x0) * (1 - t if reverse else t)
    light = Image.new("L", (W, H), 0)
    px = light.load()
    for y in range(box[1], box[3]):
        c = cx + (y - H / 2) * SLANT
        for x in range(max(0, int(c - 3 * BAND)), min(W, int(c + 3 * BAND))):
            px[x, y] = int(255 * math.exp(-((x - c) / BAND) ** 2))
    shine = ImageChops.multiply(light, mask)
    out = Image.new("RGB", (W, H), (0, 0, 0))
    out.paste(Image.new("RGB", (W, H), base), (0, 0), mask)
    out.paste(Image.new("RGB", (W, H), PEAK), (0, 0), shine)
    glow = shine.filter(ImageFilter.GaussianBlur(14)).point(lambda v: v * 0.35)
    out.paste(Image.new("RGB", (W, H), PEAK), (0, 0), glow)
    return out


def lit_frame(font_path, white, scale, opacity, bloom):
    """The plain word: white in [0, 1] from BASE to white, a bloom around it, opacity in [0, 1]."""
    mask = text_mask(font_path, scale)
    col = tuple(round(b + (p - b) * white) for b, p in zip(BASE, PEAK))
    out = Image.new("RGB", (W, H), (0, 0, 0))
    if bloom > 0:
        g = mask.filter(ImageFilter.GaussianBlur(22)).point(lambda v: v * bloom)
        out.paste(Image.new("RGB", (W, H), PEAK), (0, 0), g)
    out.paste(Image.new("RGB", (W, H), col), (0, 0), mask)
    return Image.blend(Image.new("RGB", (W, H), (0, 0, 0)), out, opacity)


def boot_parts(font_path):
    mask = text_mask(font_path)
    loop = [shine_frame(mask, i / (SWEEP - 1)) for i in range(SWEEP)]
    outro = []
    for i in range(OUTRO):
        t = i / (OUTRO - 1)
        white = smooth(t / 0.55)                         # brighten first
        fade = 1 - smooth((t - 0.45) / 0.55)             # then fade into black
        outro.append(lit_frame(font_path, white, 1 + 0.06 * ease_out(t), fade, 0.55 * white * fade))
    return [("c", 0, HOLD, "part0", loop), ("c", 1, 0, "part1", outro)]


def shutdown_parts(font_path):
    mask = text_mask(font_path)
    frames = []
    for i in range(12):                                  # fade in, settling from slightly larger
        t = ease_out(i / 11)
        frames.append(lit_frame(font_path, 0, 1.04 - 0.04 * t, t, 0))
    frames += [shine_frame(mask, i / 29, reverse=True) for i in range(30)]
    for i in range(24):                                  # dim to black
        t = smooth(i / 23)
        frames.append(lit_frame(font_path, 0, 1 - 0.02 * t, 1 - t, 0))
    black = [Image.new("RGB", (W, H), (0, 0, 0))]
    return [("c", 1, 0, "part0", frames), ("p", 0, 0, "part1", black)]


def write_zip(out_dir, name, parts):
    zpath = os.path.join(out_dir, name)
    tmp = os.path.join(out_dir, "frame.png")
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_STORED) as z:   # Android requires a stored zip
        desc = f"{W} {H} {FPS}\n" + "".join(f"{t} {c} {p} {d}\n" for t, c, p, d, _ in parts)
        z.writestr("desc.txt", desc)
        for _, _, _, d, frames in parts:
            for i, f in enumerate(frames):
                f.quantize(colors=256).save(tmp, optimize=True)
                z.write(tmp, f"{d}/{i:05d}.png")
    os.remove(tmp)
    return zpath


def preview(out_dir, name, seq):
    seq = [f.resize((W // 2, H // 2), Image.LANCZOS) for f in seq]
    seq[0].save(os.path.join(out_dir, name), save_all=True, append_images=seq[1:],
                duration=int(1000 / FPS), loop=0)


def main():
    font_path, out_dir = sys.argv[1], sys.argv[2]
    os.makedirs(out_dir, exist_ok=True)
    boot, shut = boot_parts(font_path), shutdown_parts(font_path)
    print(write_zip(out_dir, "bootanimation.zip", boot))
    print(write_zip(out_dir, "shutdownanimation.zip", shut))
    if "--preview" in sys.argv:
        hold = shine_frame(text_mask(font_path), -1)
        loop = boot[0][4] + [hold] * HOLD
        preview(out_dir, "bootanimation-preview.gif", loop * 2 + boot[1][4] + [boot[1][4][-1]] * 15)
        preview(out_dir, "shutdownanimation-preview.gif", shut[0][4] + shut[1][4] * 15)


if __name__ == "__main__":
    main()
