#!/usr/bin/env python3
"""The setup wizard's welcome animation (raw/lottie_welcome.json), as Lottie JSON.

    python3 welcome_lottie.py <font.otf> <out.json>

LineageOS' welcome screen plays raw/lottie_welcome.json in a LottieAnimationView
(autoPlay, loop) of 512x260. This one says hello in a few languages, one word
after another (fade in with a soft settle, hold, fade out), then "aether" with a
light sweeping across it, as in the boot animation. Every shape is the font's
own outline (vectors.py); nothing is rasterised.
"""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from vectors import Text, lottie_shapes  # noqa: E402

W, H, FR = 512, 260, 60
EM = 116
BASELINE = 160
WORDS = ["hola", "hello", "olá", "bonjour", "ciao", "hallo", "hej"]
# Timing in frames (60 fps).
# Unhurried: each greeting stays about 2 s (the first version moved on every
# 1.25 s and felt rushed).
ENTER, HOLD, EXIT, STEP = 42, 84, 33, 135         # words overlap by 24 frames
FINAL_ENTER, SHINE, FINAL_HOLD = 48, 120, 120
# Dark theme (the setup wizard starts in it: LineageOS sets
# config_defaultNightMode=2): white words, "aether" in the boot animation's
# grey-white. Light theme: near-black words, dark grey "aether". A white light
# sweeps across "aether" in both.
COLORS = {True: ([1.0, 1.0, 1.0, 1.0], [150 / 255, 156 / 255, 166 / 255, 1.0]),
          False: ([28 / 255, 28 / 255, 30 / 255, 1.0], [72 / 255, 76 / 255, 84 / 255, 1.0])}

EASE_OUT = {"o": {"x": [0.16], "y": [1.0]}, "i": {"x": [0.3], "y": [1.0]}}   # settle
EASE_IN = {"o": {"x": [0.55], "y": [0.0]}, "i": {"x": [0.8], "y": [0.6]}}
LINEAR = {"o": {"x": [0.0], "y": [0.0]}, "i": {"x": [1.0], "y": [1.0]}}


def kf(frames):
    """[(t, value, easing-to-next)] -> animated Lottie property."""
    out = []
    for k, (t, v, ease) in enumerate(frames):
        e = {"t": t, "s": v if isinstance(v, list) else [v]}
        if k < len(frames) - 1:
            n = len(e["s"])
            e["o"] = {"x": ease["o"]["x"] * n, "y": ease["o"]["y"] * n}
            e["i"] = {"x": ease["i"]["x"] * n, "y": ease["i"]["y"] * n}
        out.append(e)
    return {"a": 1, "k": out}


def static(v):
    return {"a": 0, "k": v}


def fill(color):
    return {"ty": "fl", "nm": "fill", "o": static(100), "r": 1, "c": static(color)}


def text_group(word, font, color):
    t = Text(font, word)
    contours = t.place(EM, W / 2, BASELINE)
    xs = [p[0] for c in contours for p, _, _ in c]
    return {"ty": "gr", "nm": word, "it": lottie_shapes(contours) + [
        fill(color),
        {"ty": "tr", "p": static([0, 0]), "a": static([0, 0]), "s": static([100, 100]),
         "r": static(0), "o": static(100), "sk": static(0), "sa": static(0)}]}, (min(xs), max(xs))


def layer(ind, name, shapes, ip, op, opacity, scale, pos, extra=None):
    d = {"ddd": 0, "ind": ind, "ty": 4, "nm": name, "sr": 1, "ip": ip, "op": op, "st": 0, "bm": 0,
         "ks": {"o": opacity, "r": static(0), "p": pos, "a": static([W / 2, H / 2, 0]), "s": scale},
         "ao": 0, "shapes": shapes}
    d.update(extra or {})
    return d


def build(font, dark=True):
    words_color, base = COLORS[dark]
    layers, ind = [], 1
    t0 = 0
    word_layers = []
    for word in WORDS:
        g, _ = text_group(word, font, words_color)
        a, b, c, d = t0, t0 + ENTER, t0 + ENTER + HOLD, t0 + ENTER + HOLD + EXIT
        word_layers.append(layer(
            0, word, [g], a, d + 1,
            kf([(a, 0, EASE_OUT), (b, 100, LINEAR), (c, 100, EASE_IN), (d, 0, LINEAR)]),
            kf([(a, [94, 94, 100], EASE_OUT), (b, [100, 100, 100], LINEAR), (c, [100, 100, 100], EASE_IN),
                (d, [103, 103, 100], LINEAR)]),
            kf([(a, [W / 2, H / 2 + 10, 0], EASE_OUT), (b, [W / 2, H / 2, 0], LINEAR), (c, [W / 2, H / 2, 0], EASE_IN),
                (d, [W / 2, H / 2 - 6, 0], LINEAR)])))
        t0 += STEP
    # "aether": enters, a light sweeps across it, holds; then the loop starts again.
    a = t0
    b = a + FINAL_ENTER
    s0, s1 = b - 6, b - 6 + SHINE
    end = s1 + FINAL_HOLD
    g, (x0, x1) = text_group("aether", font, base)
    fade = kf([(a, 0, EASE_OUT), (b, 100, LINEAR), (end - 18, 100, EASE_IN), (end, 0, LINEAR)])
    scale = kf([(a, [94, 94, 100], EASE_OUT), (b, [100, 100, 100], LINEAR)])
    pos = kf([(a, [W / 2, H / 2 + 10, 0], EASE_OUT), (b, [W / 2, H / 2, 0], LINEAR)])
    # Matte (the text) directly above the shine that uses it (alpha matte).
    matte = layer(0, "aether matte", [json.loads(json.dumps(g))], a, end + 1, fade, scale, pos, {"td": 1})
    band = 120
    shine_shape = {"ty": "gr", "nm": "shine", "it": [
        {"ty": "rc", "nm": "band", "d": 1, "s": static([band, H * 2]), "p": static([0, 0]), "r": static(0)},
        {"ty": "gf", "nm": "glow", "o": static(100), "r": 1, "t": 1,
         "s": static([-band / 2, 0]), "e": static([band / 2, 0]),
         # 3 white colour stops, then (position, opacity) pairs: clear, 85 %, clear.
         "g": {"p": 3, "k": static([0, 1, 1, 1, 0.5, 1, 1, 1, 1, 1, 1, 1, 0, 0, 0.5, 0.85, 1, 0])}},
        {"ty": "tr", "p": static([0, 0]), "a": static([0, 0]), "s": static([100, 100]),
         "r": static(18), "o": static(100), "sk": static(0), "sa": static(0)}]}
    shine = layer(0, "aether shine", [shine_shape], a, end + 1, static(100), static([100, 100, 100]),
                  kf([(s0, [x0 - band, H / 2, 0], {"o": {"x": [0.45], "y": [0]}, "i": {"x": [0.55], "y": [1]}}),
                      (s1, [x1 + band, H / 2, 0], LINEAR)]),
                  {"tt": 1})
    shine["ks"]["a"] = static([0, 0, 0])
    text = layer(0, "aether", [g], a, end + 1, fade, scale, pos)
    layers = [matte, shine, text] + list(reversed(word_layers))
    for k, l in enumerate(layers, 1):
        l["ind"] = k
    return {"v": "5.7.0", "fr": FR, "ip": 0, "op": end + 1, "w": W, "h": H, "nm": "aetherOS welcome",
            "ddd": 0, "assets": [], "layers": layers}


if __name__ == "__main__":
    font, out = sys.argv[1:3]
    with open(out, "w") as f:
        json.dump(build(font, dark="--light" not in sys.argv), f, separators=(",", ":"))
    d = json.load(open(out))
    print(f"{out}: {d['op'] / FR:.1f} s, {len(d['layers'])} layers, {os.path.getsize(out)} bytes")
