#!/usr/bin/env python3
"""aetherOS boot and shutdown animations: the word aetherOS, then white dots
of light on black.

    python3 gen_bootanimation.py <font.otf> <out-dir> [--preview]

Writes <out-dir>/bootanimation.zip and <out-dir>/shutdownanimation.zip
(Android format: stored zip, desc.txt + part folders of PNG frames) and, with
--preview, a GIF of each and a contact sheet of the boot animation. Everything
is drawn here (numpy + Pillow); font: Inter Display (SIL Open Font License),
only its rendered glyphs end up in the frames.

The dots are metaballs: where two come close they join like drops of liquid.

Boot (bootanimation.zip, read by Android's bootanimation from /product/media):
  part0  c 1 0  intro, played once: "aetherOS" fades in, then the letters melt
                and run together into the two dots of part1.
  part1  c 0 0  two dots circle each other, one in front of the other (the
                front one larger and brighter), and join as they cross; loops
                while Android boots. Type c: the running loop ends first.
  part2  c 1 0  outro, played once after boot has finished: the two dots run
                together into one, it opens into four that turn, and the four
                run together into a rounded square that glows and fades out.
Shutdown (shutdownanimation.zip, played by init when ro.init.shutdown_animation
is true; see system/core/init/reboot.cpp):
  part0  c 1 0  one dot appears, opens into two that turn half a circle, they
                join again and the dot shrinks away.
  part1  p 0 0  black, until the phone is off.
"""
import math
import os
import sys
import zipfile

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

SW, SH = 1080, 2400       # the animation: the whole S20 FE screen
W = H = 720               # drawing area of most frames, in the middle of the screen; each
                          # frame is stored cropped to what it shows (trim.txt), so the
                          # loop's frames, which bootanimation keeps as textures, stay small
FPS = 60
R = 34.0                  # dot radius, px
SPREAD = 2.3 * R          # half the distance between the two boot dots
WORD = "aetherOS"
LOOP = 84                 # frames of one boot loop (1.4 s): the dots swap places

def _grid(w, h):
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    return xx - w / 2, yy - h / 2


_GRIDS = {}


def smooth(t):
    t = min(1.0, max(0.0, t))
    return t * t * (3 - 2 * t)


def ease_out(t):
    t = min(1.0, max(0.0, t))
    return 1 - (1 - t) ** 3


def ease_in_out(t):
    t = min(1.0, max(0.0, t))
    return 4 * t ** 3 if t < 0.5 else 1 - (-2 * t + 2) ** 3 / 2


def frame(balls, glow=0.0, glow_px=40, fade=1.0, extra=None, mix=1.0, full=False):
    """balls: (x, y, radius, brightness) from the centre. glow: bloom strength
    (0..1) of blur radius glow_px; fade: overall level (0..1). extra: another
    field (the word), blended as (1 - mix) * extra + mix * balls. full: the
    whole screen, not the drawing area."""
    w, h = (SW, SH) if full else (W, H)
    if (w, h) not in _GRIDS:
        _GRIDS[(w, h)] = _grid(w, h)
    _xx, _yy = _GRIDS[(w, h)]
    field = np.zeros((h, w), np.float32)
    lit = np.zeros((h, w), np.float32)
    rs = []
    for x, y, r, b in ([] if mix <= 0 else balls):
        if r <= 0.05:
            continue
        c = (r * r) / ((_xx - x) ** 2 + (_yy - y) ** 2 + 1e-3)
        field += c
        lit += c * b
        rs.append(r)
    if not rs and extra is None:
        return Image.new("RGB", (w, h), (0, 0, 0))
    shade = lit / np.maximum(field, 1e-6) if rs else np.ones((h, w), np.float32)
    # Surface where the field is 1; about one pixel of soft edge (dF/dr = 2/r there).
    edge = 2.0 / (sum(rs) / len(rs)) if rs else 0.0
    if extra is not None:
        shade = mix * shade + (1 - mix)                  # the word is plain white
        field = mix * field + (1 - mix) * extra
        edge = mix * edge + (1 - mix) * 0.35             # the word's field: 0..2 over ~1.5 px
    alpha = np.clip((field - 1.0) / edge + 0.5, 0.0, 1.0)
    img = alpha * shade
    if glow > 0:
        g = Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8), "L")
        g = np.asarray(g.filter(ImageFilter.GaussianBlur(glow_px)), np.float32) / 255
        img = img + glow * 1.6 * g
    v = (np.clip(img * fade, 0.0, 1.0) * 255).astype(np.uint8)
    return Image.fromarray(v, "L").convert("RGB")


def pair(theta, spread, r=R):
    """Two dots on a tilted circle seen from the side: the front one larger and brighter."""
    out = []
    for k in (0, 1):
        a = theta + k * math.pi
        depth = math.sin(a)                              # +1 in front, -1 behind
        out.append((spread * math.cos(a), 0.18 * spread * depth,
                    r * (1 + 0.16 * depth), 0.82 + 0.18 * depth))
    return out


def boot_loop():
    frames = []
    for i in range(LOOP):
        t = i / LOOP
        # Half a turn per loop (the two dots look alike, so it joins up), with a
        # little hold where they are far apart; the spread breathes with it.
        theta = math.pi * t - 0.10 * math.sin(2 * math.pi * t)
        spread = SPREAD * (1 + 0.06 * math.cos(2 * math.pi * t))
        frames.append(frame(pair(theta, spread)))
    return frames


def word_mask(font_path):
    font = ImageFont.truetype(font_path, 118)
    m = Image.new("L", (W, H), 0)
    ImageDraw.Draw(m).text((W / 2, H / 2), WORD, font=font, fill=255, anchor="mm")
    return m


def word_field(mask, t=0.0, settle=1.0):
    """The word as a field (1 on its outline). t in [0, 1]: each half of the word
    gathers into one of the two dots of the loop and melts (blurs) on the way."""
    if t <= 0:
        m = mask
        if settle != 1.0:                                # a little larger, about the centre
            m = m.transform((W, H), Image.AFFINE, (1 / settle, 0, W / 2 * (1 - 1 / settle),
                                                   0, 1 / settle, H / 2 * (1 - 1 / settle)),
                            resample=Image.BILINEAR)
        return 2 * np.asarray(m, np.float32) / 255
    x0, _, x1, _ = mask.getbbox()
    ink = np.asarray(mask).max(axis=0)
    gaps = [x for x in range(x0, x1) if ink[x] == 0]    # columns between letters
    cut = min(gaps, key=lambda x: abs(x - W / 2)) if gaps else W / 2
    sq = 1 - 0.8 * t                                     # each half shrinks to a fifth of its width
    out = np.zeros((H, W), np.float32)
    for lo, hi, side in ((x0, cut, -1), (cut, x1, 1)):
        half = Image.new("L", (W, H), 0)
        half.paste(mask.crop((int(lo), 0, int(hi), H)), (int(lo), 0))
        c_src = (lo + hi) / 2
        c_dst = c_src + (W / 2 + side * SPREAD * 1.06 - c_src) * t
        sy = 1 - 0.35 * t
        half = half.transform((W, H), Image.AFFINE, (1 / sq, 0, c_src - c_dst / sq,
                                                     0, 1 / sy, H / 2 * (1 - 1 / sy)),
                              resample=Image.BILINEAR)
        out = np.maximum(out, np.asarray(half, np.float32) / 255)
    blur = 12 * t
    if blur > 0.3:
        f = np.asarray(Image.fromarray((out * 255).astype(np.uint8), "L")
                       .filter(ImageFilter.GaussianBlur(blur)), np.float32) / 255
        # Blurring thins the strokes out: bring the peak back up as they gather.
        out = f / max(float(f.max()), 0.35)
    return 2 * out


def boot_intro(font_path):
    mask = word_mask(font_path)
    frames = []
    for i in range(36):                                  # the word fades in, settling (0.6 s)
        t = ease_out(i / 35)
        frames.append(frame([], extra=word_field(mask, settle=1.0 + 0.04 * (1 - t)), mix=0, fade=t))
    frames += [frame([], extra=word_field(mask), mix=0)] * 42      # it holds (0.7 s)
    target = pair(0.0, SPREAD * 1.06)                    # the first frame of the loop
    n = 60
    for i in range(n):                                   # it gathers and melts into the two dots (1 s)
        u = i / (n - 1)
        t = ease_in_out(u)
        frames.append(frame(target, extra=word_field(mask, min(1.0, t * 1.1)),
                            mix=smooth((u - 0.45) / 0.55)))
    return frames


def four(d, angle, r, b=1.0):
    return [(d * math.cos(angle + k * math.pi / 2), d * math.sin(angle + k * math.pi / 2), r, b)
            for k in range(4)]


def boot_outro():
    frames = []
    merged = 1.18 * R                                    # radius of the one dot
    # 1. the two dots run together (0.4 s)
    n = 24
    for i in range(n):
        t = ease_in_out(i / (n - 1))
        r = R + (merged / math.sqrt(2) - R) * t          # two coincident balls of r: radius r*sqrt(2)
        frames.append(frame([(SPREAD * (1 - t) * s, 0, r, 1.0) for s in (1, -1)]))
    # 2. the one dot breathes in (0.2 s)
    n = 12
    for i in range(n):
        t = math.sin(math.pi * i / (n - 1))
        r = merged * (1 + 0.12 * t) / math.sqrt(2)
        frames.append(frame([(0, 0, r, 1.0), (0, 0, r, 1.0)]))
    # 3. it opens into four that turn (0.75 s)
    n = 45
    r4 = 0.82 * R
    for i in range(n):
        t = ease_out(i / (n - 1))
        r = merged / 2 + (r4 - merged / 2) * t           # four coincident balls of r: radius 2r
        frames.append(frame(four(2.9 * R * t, math.radians(-30 + 150 * t), r)))
    # 4. the four run together into a rounded square, growing (0.6 s)
    n = 36
    for i in range(n):
        t = ease_in_out(i / (n - 1))
        grow = 1 + 0.75 * t
        r = r4 * grow
        d = (2.9 * R) * (1 - t) + (1.05 * r4 * math.sqrt(2)) * grow * t
        frames.append(frame(four(d, math.radians(120 + 105 * t), r), glow=0.35 * t))
    # 5. it glows brighter (0.25 s)
    n = 15
    r = r4 * 1.75
    d = 1.05 * r4 * math.sqrt(2) * 1.75
    for i in range(n):
        t = smooth(i / (n - 1))
        k = 1 + 0.08 * t
        frames.append(frame(four(d * k, math.radians(225), r * k), glow=0.35 + 0.35 * t))
    # 6. it grows, faster and faster, until its white covers the whole screen (0.5 s)
    n = 30
    k_end = 16.0                                         # the square's half size then: ~1600 px
    for i in range(1, n + 1):
        t = i / n
        k = 1.08 * (k_end / 1.08) ** (t * t)
        frames.append(frame(four(d * k, math.radians(225), r * k), glow=0.7 + 0.3 * t,
                            glow_px=min(40 * k, 160), full=True))
    return frames


WHITE = [Image.new("RGB", (2, 2), (255, 255, 255))] * 9  # 0.15 s of white, then the lock screen


def shutdown():
    frames = []
    merged = 1.18 * R
    half = merged / math.sqrt(2)
    for i in range(15):                                  # a dot appears (0.25 s)
        t = ease_out(i / 14)
        frames.append(frame([(0, 0, half * (0.6 + 0.4 * t), 1.0)] * 2, fade=t))
    for i in range(40):                                  # opens into two that turn (0.67 s)
        t = ease_in_out(i / 39)
        spread = SPREAD * math.sin(math.pi * t) * 0.9
        r = half + (R - half) * math.sin(math.pi * t)
        frames.append(frame(pair(math.pi * t, spread, r)))
    for i in range(27):                                  # shrinks away (0.45 s)
        t = ease_in_out(i / 26)
        frames.append(frame([(0, 0, half * (1 - t), 1.0)] * 2, fade=1 - smooth((t - 0.5) / 0.5)))
    black = [Image.new("RGB", (W, H), (0, 0, 0))]
    return [("c", 1, 0, "part0", frames, ""), ("p", 0, 0, "part1", black, "")]


def place(f):
    """A frame's crop (what is not black) and where it goes on the screen."""
    ox, oy = ((SW - W) // 2, (SH - H) // 2) if f.size == (W, H) else ((SW - f.width) // 2, (SH - f.height) // 2)
    box = f.getbbox()
    if box is None:                                      # all black: a 2x2 black frame
        return Image.new("RGB", (2, 2), (0, 0, 0)), SW // 2, SH // 2
    return f.crop(box), ox + box[0], oy + box[1]


def write_zip(out_dir, name, parts):
    """parts: (type, count, pause, folder, frames, options) with options the rest of
    desc.txt's line (for type c: "#rrggbb", the background) or ""."""
    zpath = os.path.join(out_dir, name)
    tmp = os.path.join(out_dir, "frame.png")
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_STORED) as z:   # Android requires a stored zip
        desc = f"{SW} {SH} {FPS}\n" + "".join(f"{t} {c} {p} {d}{' ' + o if o else ''}\n"
                                              for t, c, p, d, _, o in parts)
        z.writestr("desc.txt", desc)
        for _, _, _, d, frames, _ in parts:
            trim = []
            for i, f in enumerate(frames):
                crop, x, y = place(f)
                crop.quantize(colors=256).save(tmp, optimize=True)
                z.write(tmp, f"{d}/{i:05d}.png")
                trim.append(f"{crop.width}x{crop.height}+{x}+{y}\n")
            z.writestr(f"{d}/trim.txt", "".join(trim))
    os.remove(tmp)
    return zpath


def screen(f, bg=(0, 0, 0), scale=4):
    """The frame as it shows on the screen, scaled down."""
    crop, x, y = place(f)
    out = Image.new("RGB", (SW, SH), bg)
    out.paste(crop, (x, y))
    return out.resize((SW // scale, SH // scale), Image.LANCZOS)


def preview(out_dir, name, seq):
    seq = [screen(f, bg) for f, bg in seq[::2]]
    seq[0].save(os.path.join(out_dir, name), save_all=True, append_images=seq[1:],
                duration=int(2000 / FPS), loop=0)


def video(out_dir, name, seq):
    d = os.path.join(out_dir, "video-frames")
    os.makedirs(d, exist_ok=True)
    for i, (f, bg) in enumerate(seq):
        screen(f, bg, 2).save(os.path.join(d, f"{i:05d}.png"))
    import subprocess
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-framerate", str(FPS), "-i", os.path.join(d, "%05d.png"),
                    "-c:v", "libx264", "-pix_fmt", "yuv420p", "-crf", "18", os.path.join(out_dir, name)],
                   check=True)
    for f in os.listdir(d):
        os.remove(os.path.join(d, f))
    os.rmdir(d)


def sheet(out_dir, name, seq, every=4, cols=16):
    pick = seq[::every]
    tw, th = SW // 8, SH // 8
    rows = (len(pick) + cols - 1) // cols
    out = Image.new("RGB", (cols * (tw + 4), rows * (th + 18)), (60, 60, 60))
    from PIL import ImageDraw as D
    dr = D.Draw(out)
    for i, (f, bg) in enumerate(pick):
        x, y = (i % cols) * (tw + 4) + 2, (i // cols) * (th + 18) + 2
        out.paste(screen(f, bg, 8), (x, y))
        dr.text((x + 2, y + th + 2), str(i * every), fill=(220, 220, 220))
    out.save(os.path.join(out_dir, name))


def main():
    font_path, out_dir = sys.argv[1], sys.argv[2]
    os.makedirs(out_dir, exist_ok=True)
    intro, loop, outro = boot_intro(font_path), boot_loop(), boot_outro()
    boot = [("c", 1, 0, "part0", intro, ""), ("c", 0, 0, "part1", loop, ""),
            ("c", 1, 0, "part2", outro, ""), ("c", 1, 0, "part3", WHITE, "#ffffff")]
    shut = shutdown()
    print(write_zip(out_dir, "bootanimation.zip", boot))
    print(write_zip(out_dir, "shutdownanimation.zip", shut))
    if "--preview" in sys.argv:
        black, white = (0, 0, 0), (255, 255, 255)
        seq = [(f, black) for f in intro + loop * 2 + outro] + [(f, white) for f in WHITE * 3]
        preview(out_dir, "bootanimation-preview.gif", seq)
        video(out_dir, "bootanimation-preview.mp4", seq)
        sheet(out_dir, "bootanimation-sheet.png",
              [(f, black) for f in intro + loop + outro] + [(f, white) for f in WHITE])
        preview(out_dir, "shutdownanimation-preview.gif", [(f, black) for f in shut[0][4] + shut[1][4] * 20])


if __name__ == "__main__":
    main()
