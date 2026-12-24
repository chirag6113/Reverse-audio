"""Makes the buddies' sounds from scratch (no samples): one voice per creature plus a few shared effects.

<egg>_chirp, <egg>_giggle, <egg>_hatch  and  egg_tap, egg_crack, egg_burst, evolve, twinkle  -> res/raw/*.ogg
Run:  python sounds.py      (needs ffmpeg on the PATH)
"""
import subprocess
from pathlib import Path

import numpy as np

OUT = Path(__file__).parent.parent.parent / "app/src/main/res/raw"
SR = 44100
rng = np.random.default_rng(7)
# base pitch (Hz), how it slides, breathiness, wobble, brightness, and the scale its hatching tune uses
VOICES = {
    "love": (880, 0.35, 0.05, 7, 0.35, [0, 4, 7, 12, 16]),
    "dream": (620, -0.18, 0.16, 4, 0.15, [0, 2, 7, 9, 14]),
    "nature": (520, 0.22, 0.10, 11, 0.45, [0, 2, 4, 7, 9]),
    "mystic": (460, -0.30, 0.12, 5, 0.55, [0, 3, 7, 10, 15]),
    "sunshine": (760, 0.45, 0.04, 9, 0.60, [0, 4, 7, 11, 16]),
    "crystal": (1180, 0.12, 0.03, 6, 0.80, [0, 5, 7, 12, 19]),
}


def t(sec): return np.arange(int(SR * sec)) / SR
def env(n, attack=0.02, power=2.0):
    x = np.linspace(0, 1, n)
    return np.minimum(x / attack, 1) * (1 - x) ** power
def noise(n, low=0.0):
    w = rng.standard_normal(n)
    if low:  # simple one-pole low pass
        a, y, out = np.exp(-2 * np.pi * low / SR), 0.0, np.empty(n)
        for i, v in enumerate(w): y = (1 - a) * v + a * y; out[i] = y
        return out / (np.abs(out).max() + 1e-9)
    return w / 3
def voice(f0, sec, slide, breath, wobble, bright, power=1.6):
    x = t(sec); u = x / sec
    f = f0 * (1 + slide * np.sin(np.pi * u) * (1 - 0.3 * u)) * (1 + 0.012 * np.sin(2 * np.pi * wobble * x))
    ph = 2 * np.pi * np.cumsum(f) / SR
    s = np.sin(ph) + bright * 0.5 * np.sin(2 * ph) + bright * 0.22 * np.sin(3 * ph) + 0.10 * np.sin(4.02 * ph) * bright
    return (s + breath * noise(len(x), 5000) * 1.5) * env(len(x), 0.08, power)
def bell(f, sec, bright=0.4):
    x = t(sec)
    s = sum(a * np.sin(2 * np.pi * f * m * x) * np.exp(-x * d) for m, a, d in ((1, 1, 4), (2.76, bright, 7), (5.4, bright * 0.5, 11), (0.5, 0.2, 3)))
    return s * np.minimum(x / 0.004, 1)
def lay(parts, tail=0.25):
    n = max(int(at * SR) + len(s) for at, s, _ in parts) + int(tail * SR)
    out = np.zeros(n)
    for at, s, g in parts: i = int(at * SR); out[i:i + len(s)] += s * g
    return out
def room(s, wet=0.22):
    out = np.concatenate([s, np.zeros(int(0.35 * SR))])
    for d, g in ((0.031, 0.5), (0.047, 0.4), (0.083, 0.3), (0.131, 0.2), (0.197, 0.12)):
        k = int(d * SR); out[k:k + len(s)] += s * g * wet
    return out
def write(name, s, peak=0.7):
    s = room(np.asarray(s)); s = s / (np.abs(s).max() + 1e-9) * peak
    n = int(0.03 * SR); s[-n:] *= np.linspace(1, 0, n)
    OUT.mkdir(parents=True, exist_ok=True)
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(SR), "-ac", "1", "-i", "-", "-c:a", "libvorbis", "-q:a", "3", str(OUT / f"{name}.ogg")],
                   input=s.astype(np.float32).tobytes(), check=True)


def main():
    for egg, (f, slide, breath, wobble, bright, scale) in VOICES.items():
        write(f"{egg}_chirp", lay([(0, voice(f, .17, slide, breath, wobble, bright), 1), (.15, voice(f * 1.22, .22, slide * 1.3, breath, wobble, bright), .9)]), 0.55)
        write(f"{egg}_giggle", lay([(i * .105, voice(f * (1.05 + .07 * (i % 3)), .10, slide * .8, breath * 1.5, wobble, bright), 1 - i * .13) for i in range(5)]), 0.55)
        notes = [(.13 * i, bell(f * .5 * 2 ** (n / 12), 1.5, bright), .8) for i, n in enumerate(scale)]
        write(f"{egg}_hatch", lay(notes + [(.72, voice(f, .3, slide, breath, wobble, bright), .55), (.98, bell(f * 2 ** (scale[2] / 12), 1.6, bright), .5)], .5), 0.7)
    x = t(.12); write("egg_tap", np.sin(2 * np.pi * (210 * np.exp(-x * 9) + 120) * x) * env(len(x), .01, 3) + noise(len(x), 2500) * env(len(x), .005, 9) * .4, 0.6)
    ticks = [(rng.uniform(0, .20) ** 1.2, noise(int(SR * .018)) * env(int(SR * .018), .02, 5), rng.uniform(.4, 1)) for _ in range(16)]
    write("egg_crack", lay(ticks + [(0, noise(int(SR * .05), 3200) * env(int(SR * .05), .01, 4), 1.2)]), 0.65)
    n = int(SR * 1.1); swell = np.concatenate([np.linspace(0, 1, n // 2) ** 2, np.linspace(1, 0, n - n // 2) ** 1.5])
    write("egg_burst", lay([(0, noise(n, 1800) * swell, .8)] + [(.42 + i * .05, bell(660 * 2 ** (k / 12), 1.4, .5), .5) for i, k in enumerate((0, 4, 7, 12, 16, 19))] + ticks[:9]), 0.75)
    write("evolve", lay([(i * .16, bell(330 * 2 ** (k / 12), 2.2, .35), .7) for i, k in enumerate((0, 7, 12, 16, 19, 24))] + [(0, noise(int(SR * 1.8), 900) * np.sin(np.pi * np.linspace(0, 1, int(SR * 1.8))) ** 2, .5)], .6), 0.7)
    write("twinkle", lay([(i * .07, bell(1318 * 2 ** (k / 12), .8, .5), .7) for i, k in enumerate((0, 5, 9))]), 0.45)


if __name__ == "__main__":
    main()
