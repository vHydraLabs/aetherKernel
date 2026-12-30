#!/usr/bin/env python3
"""aetherOS default wallpaper ("B, panoramic"): the whole photo across the middle
with a light blur, over the same photo stretched and heavily blurred, blended
with long feathered edges so no seam shows.

    python3 gen_wallpaper.py <photo.jpg> <out.jpg> [preview.png]
"""
import sys

from PIL import Image, ImageDraw, ImageEnhance, ImageFilter, ImageFont

W, H = 1080, 2400
CENTRE_Y = 0.42                     # band centre, as a fraction of the height


def main(src_path, out_path, preview=None):
    src = Image.open(src_path).convert("RGB")
    sw, sh = src.size
    # Background: the same photo stretched to the full height and blurred hard, so
    # above the band it continues the sky and below it the coast: no seam.
    bg = src.resize((W, H), Image.LANCZOS).filter(ImageFilter.GaussianBlur(70))
    bg = ImageEnhance.Brightness(bg).enhance(0.95)
    band = src.resize((W, int(sh * W / sw)), Image.LANCZOS).filter(ImageFilter.GaussianBlur(2.2))
    # Progressive blur: sharp in the middle of the band, then the band itself more
    # and more blurred towards its edges, then the background. Each step is a
    # smoothstep ramp over a third of the band, so nothing reads as a line.
    def ramp(frac):
        m = Image.new("L", band.size, 0)
        md = ImageDraw.Draw(m)
        fade = max(1, int(band.height * frac))
        for y in range(band.height):
            t = min(1.0, min(y, band.height - 1 - y) / fade)
            md.line([(0, y), (W, y)], int(255 * t * t * (3 - 2 * t)))
        return m
    soft = band.filter(ImageFilter.GaussianBlur(22))
    band = Image.composite(band, soft, ramp(0.40))   # sharp core, soft rim
    mask = ramp(0.30)                                 # soft rim fades into the background
    img = bg.copy()
    img.paste(band, (0, int(H * CENTRE_Y) - band.height // 2), mask)
    img.save(out_path, quality=93)
    if preview:
        p = img.resize((432, 960), Image.LANCZOS)
        d = ImageDraw.Draw(p)
        big = ImageFont.truetype("DejaVuSans.ttf", 86)
        sm = ImageFont.truetype("DejaVuSans.ttf", 22)
        d.text((216, 150), "12:45", font=big, fill="white", anchor="mm")
        d.text((216, 215), "martes, 30 de diciembre", font=sm, fill="white", anchor="mm")
        p.save(preview)


if __name__ == "__main__":
    main(*sys.argv[1:])
