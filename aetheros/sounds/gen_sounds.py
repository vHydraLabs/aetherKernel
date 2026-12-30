#!/usr/bin/env python3
"""aetherOS default sounds, synthesised from scratch (numpy), written as Ogg Vorbis.

    python3 gen_sounds.py <out dir> [--wav]

  ringtones/Copacabana.ogg    ringtone: bossa nova groove, marimba melody over a
                              soft electric piano and a round bass (~20 s, loops)
  notifications/Arpoador.ogg  notification: three-note marimba and glass chime (~1.8 s)
  alarms/Amanhecer.ogg        alarm: arpeggios that grow from quiet to full (~22 s, loops)

No samples and no recordings: every sound is modelled on how the real
instrument vibrates, not on chip-tune square waves.
  - marimba: a struck tuned bar; partials at 1, 3.93 and 9.2 x the fundamental,
    higher ones dying faster, plus a short felt-mallet thump;
  - glass/bell: free-bar partials (1, 2.76, 5.40, 8.93) with long decays and a
    slow beat between two slightly detuned copies;
  - electric piano: two-operator FM, the classic tine-piano model, with a
    bright attack that mellows;
  - bass: a rounded plucked tone (fundamental plus two soft harmonics);
  - pad: detuned additive voices with slow attack (alarm only).
Everything goes through a stereo room reverb (convolution with decaying,
filtered noise, RT60 about 1.9 s), a 40 Hz high-pass and a peak limit of -1 dBFS.
Melodies and chords are original.

The .ogg files are committed (aetheros/sounds/media); this script rebuilds
them. Needs numpy and ffmpeg with libvorbis.
"""
import os
import subprocess
import sys
import tempfile
import wave

import numpy as np

SR = 48000
RNG = np.random.default_rng(27)


def hz(m):
    return 440.0 * 2 ** ((m - 69) / 12)


def t_axis(dur):
    return np.arange(int(dur * SR)) / SR


def adsr_exp(t, attack, tau, length, release):
    """Attack (raised cosine), exponential decay, release after `length`."""
    a = np.clip(t / attack, 0, 1)
    env = (0.5 - 0.5 * np.cos(np.pi * a)) * np.exp(-t / tau)
    rel = np.clip((t - length) / release, 0, 1)
    return env * (1 - rel) ** 2


def lowpass(x, fc, order=1):
    X = np.fft.rfft(x, n=len(x) * 2)
    f = np.fft.rfftfreq(len(x) * 2, 1 / SR)
    X /= (1 + 1j * f / fc) ** order
    return np.fft.irfft(X)[:len(x)]


def highpass(x, fc):
    X = np.fft.rfft(x, n=len(x) * 2)
    f = np.fft.rfftfreq(len(x) * 2, 1 / SR)
    X *= (1j * f / fc) / (1 + 1j * f / fc)
    return np.fft.irfft(X)[:len(x)]


# ---- instruments: each returns a mono array starting at the note's onset ----

def marimba(m, vel=1.0, length=None):
    f = hz(m)
    tau = float(np.clip(1.1 * (262 / f) ** 0.55, 0.18, 1.4))
    dur = tau * 5 + 0.05
    t = t_axis(dur)
    y = np.zeros_like(t)
    for ratio, amp, k in ((1.0, 1.0, 1.0), (3.93, 0.32 * vel, 4.5), (9.2, 0.08 * vel, 11.0)):
        if f * ratio < SR * 0.45:
            y += amp * np.sin(2 * np.pi * f * ratio * t + RNG.uniform(0, 6.28)) * np.exp(-t * k / tau)
    y *= 0.5 - 0.5 * np.cos(np.pi * np.clip(t / 0.0018, 0, 1))
    # felt mallet: a few ms of soft, low-passed noise
    n = int(0.012 * SR)
    thump = lowpass(RNG.standard_normal(n), 1800 + 1500 * vel, 2) * np.exp(-np.arange(n) / (0.003 * SR))
    y[:n] += 0.06 * vel * thump
    return vel * y


def glass(m, vel=1.0, length=None):
    f = hz(m)
    dur = 3.2
    t = t_axis(dur)
    y = np.zeros_like(t)
    for ratio, amp, tau in ((1.0, 1.0, 1.6), (2.756, 0.42, 0.9), (5.404, 0.18, 0.45), (8.933, 0.07, 0.22)):
        if f * ratio < SR * 0.45:
            ph = RNG.uniform(0, 6.28)
            y += amp * np.exp(-t / tau) * (np.sin(2 * np.pi * f * ratio * t + ph)
                                          + 0.6 * np.sin(2 * np.pi * (f * ratio + 0.9) * t + ph))
    y *= 0.5 - 0.5 * np.cos(np.pi * np.clip(t / 0.002, 0, 1))
    return vel * y / 1.6


def epiano(m, vel=1.0, length=0.5):
    f = hz(m)
    dur = length + 0.4
    t = t_axis(dur)
    index = (1.6 * vel) * np.exp(-t / 0.25) + 0.25
    y = np.sin(2 * np.pi * f * t + index * np.sin(2 * np.pi * f * t))
    y += 0.12 * np.sin(2 * np.pi * 2 * f * t) * np.exp(-t / 0.4)
    env = adsr_exp(t, 0.004, 1.6 * (262 / f) ** 0.3, length, 0.3)
    return vel * y * env


def bass(m, vel=1.0, length=0.5):
    f = hz(m)
    dur = length + 0.2
    t = t_axis(dur)
    y = np.sin(2 * np.pi * f * t) + 0.28 * np.sin(4 * np.pi * f * t) * np.exp(-t / 0.25) \
        + 0.08 * np.sin(6 * np.pi * f * t) * np.exp(-t / 0.12)
    return vel * y * adsr_exp(t, 0.008, 0.9, length, 0.09)


def pad(m, vel=1.0, length=2.0):
    f = hz(m)
    dur = length + 1.2
    t = t_axis(dur)
    y = np.zeros_like(t)
    for det in (-0.12, 0.0, 0.11):
        fd = f * 2 ** (det / 12)
        for h in range(1, 5):
            y += np.sin(2 * np.pi * fd * h * t + RNG.uniform(0, 6.28)) / h ** 1.6
    a = np.clip(t / 0.9, 0, 1)
    env = (0.5 - 0.5 * np.cos(np.pi * a)) * (1 - np.clip((t - length) / 1.2, 0, 1)) ** 2
    return vel * y * env / 3


# ---- mixing ----

class Mix:
    def __init__(self, dur):
        self.buf = np.zeros((2, int(dur * SR)))

    def add(self, sound, start, pan=0.0, gain=1.0):
        i = int(round(start * SR))
        n = min(len(sound), self.buf.shape[1] - i)
        if n <= 0:
            return
        l, r = np.cos((pan + 1) * np.pi / 4), np.sin((pan + 1) * np.pi / 4)
        self.buf[0, i:i + n] += gain * l * sound[:n]
        self.buf[1, i:i + n] += gain * r * sound[:n]


def reverb(x, rt60=1.9, wet=0.22, predelay=0.018):
    n = int(rt60 * 1.3 * SR)
    t = np.arange(n) / SR
    out = np.empty_like(x)
    for c in range(2):
        ir = RNG.standard_normal(n) * np.exp(-6.91 * t / rt60)
        ir = lowpass(ir, 5200)
        ir = np.concatenate([np.zeros(int(predelay * SR)), ir])
        for d, g in ((0.011, 0.5), (0.017 + 0.004 * c, 0.35), (0.029, 0.25)):
            ir[int(d * SR)] += g
        ir /= np.sqrt(np.sum(ir ** 2))
        size = 1 << int(np.ceil(np.log2(len(x[c]) + len(ir))))
        y = np.fft.irfft(np.fft.rfft(x[c], size) * np.fft.rfft(ir, size), size)[:len(x[c])]
        out[c] = (1 - wet) * x[c] + wet * y * 0.7
    return out


def master(buf, fade_out=0.0):
    y = reverb(buf)
    y = np.stack([highpass(c, 40) for c in y])
    y = np.tanh(1.2 * y / np.max(np.abs(y))) / np.tanh(1.2)        # soft peak control
    if fade_out:
        n = int(fade_out * SR)
        y[:, -n:] *= np.linspace(1, 0, n) ** 2
    y[:, :64] *= np.linspace(0, 1, 64)
    return 0.89 * y / np.max(np.abs(y))                              # -1 dBFS


# ---- the pieces ----

def chord(*notes):
    return notes


def copacabana():
    bpm = 100
    b = 60 / bpm
    bars = 8
    mix = Mix(bars * 4 * b + 2.4)
    # Cmaj9 | Am9 | Dm9 | G13 | Cmaj9 | Em7 | Fmaj9 | G6sus  (voicings without root)
    chords = [chord(64, 67, 71, 74), chord(60, 64, 67, 71), chord(65, 69, 72, 76), chord(65, 69, 71, 76),
              chord(64, 67, 71, 74), chord(62, 67, 71, 74), chord(64, 67, 69, 72), chord(62, 64, 67, 72)]
    roots = [36, 45, 38, 43, 36, 40, 41, 43]
    comp = [0, 1.5, 3.0, 5.0, 6.5]          # bossa nova comping, 2-bar pattern, in beats
    for bar in range(bars):
        t0 = bar * 4 * b
        for k, beat in enumerate(comp):
            if (bar % 2 == 0 and beat >= 4) or (bar % 2 == 1 and beat < 4):
                continue
            beat_in_bar = beat % 4
            for j, n in enumerate(chords[bar]):
                mix.add(epiano(n, 0.55 + 0.1 * (k % 2), 0.6 * b), t0 + beat_in_bar * b + 0.006 * j,
                        pan=-0.25 + 0.17 * j, gain=0.16)
        r = roots[bar]
        for beat, note, ln in ((0, r, 1.4), (1.5, r + 7, 0.45), (2.0, r + 7, 1.8)):
            mix.add(bass(note, 0.9, ln * b), t0 + beat * b, pan=0.0, gain=0.55)
        # brushed shaker on the off-beats: soft high-passed noise grains
        for e in range(8):
            g = 0.010 if e % 2 else 0.006
            n = int(0.05 * SR)
            grain = highpass(RNG.standard_normal(n), 6000) * np.exp(-np.arange(n) / (0.012 * SR))
            mix.add(grain, t0 + e * 0.5 * b + 0.01, pan=0.35, gain=g)
    melody = [
        (0.0, 76, .5), (0.5, 79, .5), (1.0, 83, 1), (2.5, 81, .5), (3.0, 79, 1),
        (4.5, 76, .5), (5.0, 79, .5), (5.5, 76, .5), (6.0, 72, 1.5),
        (8.0, 74, .5), (8.5, 77, .5), (9.0, 81, 1), (10.5, 79, .5), (11.0, 77, 1),
        (12.5, 74, .5), (13.0, 77, .5), (13.5, 76, .5), (14.0, 71, 1.5),
        (16.0, 76, .5), (16.5, 79, .5), (17.0, 84, 1), (18.5, 83, .5), (19.0, 79, 1),
        (20.5, 76, .5), (21.0, 79, .5), (21.5, 83, .5), (22.0, 81, 1.5),
        (24.0, 77, .5), (24.5, 81, .5), (25.0, 84, 1), (26.5, 81, .5), (27.0, 79, 1),
        (28.5, 77, .5), (29.0, 76, .5), (29.5, 74, .5), (30.0, 79, 2),
    ]
    for beat, n, ln in melody:
        accent = 1.0 if beat % 1 == 0 else 0.82
        mix.add(marimba(n, accent), beat * b, pan=0.12, gain=0.42)
        if beat >= 16:                                   # second half: a glass octave above, quietly
            mix.add(glass(n + 12, 0.8), beat * b + 0.004, pan=-0.3, gain=0.07)
    return master(mix.buf, fade_out=1.6)


def arpoador():
    mix = Mix(1.9)
    for i, (n, v) in enumerate(((81, 0.85), (85, 0.9), (88, 1.0))):     # A5 C#6 E6
        mix.add(marimba(n, v), 0.075 * i, pan=-0.2 + 0.2 * i, gain=0.5)
    mix.add(glass(93, 0.9), 0.15, pan=0.15, gain=0.16)                    # A6 shimmer
    return master(mix.buf, fade_out=0.5)


def amanhecer():
    bpm = 88
    b = 60 / bpm
    bars = 8
    mix = Mix(bars * 4 * b + 2.6)
    # Dmaj9 | Bm11 | Gmaj9 | A6sus, twice, growing louder
    arps = [(62, 66, 69, 73, 76, 73, 69, 66), (59, 62, 66, 69, 76, 69, 66, 62),
            (55, 59, 62, 66, 69, 66, 62, 59), (57, 62, 64, 66, 71, 66, 64, 62)]
    pads = [(50, 57, 66), (47, 54, 62), (43, 50, 59), (45, 52, 62)]
    for bar in range(bars):
        t0 = bar * 4 * b
        grow = 0.35 + 0.65 * (bar / (bars - 1)) ** 1.3
        for k, n in enumerate(arps[bar % 4]):
            mix.add(marimba(n + 12, 0.8 + 0.2 * (k == 0)), t0 + k * 0.5 * b, pan=-0.3 + 0.08 * k,
                    gain=0.36 * grow)
            if bar >= 4 and k % 2 == 0:
                mix.add(glass(n + 24, 0.7), t0 + k * 0.5 * b + 0.003, pan=0.3, gain=0.05 * grow)
        for n in pads[bar % 4]:
            mix.add(pad(n, 1.0, 4 * b), t0, gain=0.10 * grow)
        mix.add(bass(pads[bar % 4][0] - 12, 0.8, 3.5 * b), t0, gain=0.4 * grow)
    return master(mix.buf, fade_out=1.8)


PIECES = {
    "ringtones/Copacabana": (copacabana, "Copacabana", True),
    "notifications/Arpoador": (arpoador, "Arpoador", False),
    "alarms/Amanhecer": (amanhecer, "Amanhecer", True),
}


def write_wav(path, y):
    pcm = (np.clip(y.T, -1, 1) * 32767).round().astype("<i2")
    with wave.open(path, "wb") as w:
        w.setnchannels(2)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())


def main():
    out = sys.argv[1]
    keep_wav = "--wav" in sys.argv[2:]
    for rel, (fn, title, loop) in PIECES.items():
        y = fn()
        assert np.all(np.isfinite(y)) and np.max(np.abs(y)) <= 0.9
        dst = os.path.join(out, rel + ".ogg")
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        with tempfile.TemporaryDirectory() as tmp:
            wav = os.path.join(tmp, "x.wav")
            write_wav(wav, y)
            if keep_wav:
                write_wav(os.path.join(out, rel + ".wav"), y)
            meta = ["-metadata", f"title={title}", "-metadata", "artist=aetherOS"]
            if loop:
                meta += ["-metadata", "ANDROID_LOOP=true"]
            subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-y", "-i", wav,
                            "-c:a", "libvorbis", "-q:a", "6", "-map_metadata", "-1",
                            "-fflags", "+bitexact", "-flags:a", "+bitexact", *meta, dst], check=True)
        print(f"{dst}: {y.shape[1] / SR:.1f} s, {os.path.getsize(dst)} bytes")


if __name__ == "__main__":
    main()
