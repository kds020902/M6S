"""Make two sounds as mono ogg in assets/m6s/sounds.

reinforce_deploy is cut from the user's clip, "Reinforcement sound effect" (5.27 s, YouTube kHHxzfRZv1Y). It is
three pieces, crossfaded over 40 ms, so it fits the 2 s deploy and its marks land on the animation:
  src 0.80-1.42  slam of the folded unit on the floor (onset 1.00), at out 0.20 = tick 4
  src 1.60-2.20  the panel ratcheting up (the clip's 1.55-2.70 grind, shortened), at out 0.58-1.18
  src 4.24-5.10  lever click (4.30) and the anchors' lock with the main clank (4.61), so the clank is at
                 out 1.51 = tick 30, when the panel locks (DeployClient.LOCK)
Dropped: 0-0.80 room hiss, 1.42-1.60 gap, 2.20-4.24 rest of the grind and a second ratchet (3.05-3.60), and the
noise tail after 5.10.

drone_whirr is synthesised: a seamless 1 s loop of a soft 240 Hz motor tone (harmonics to ~2.4 kHz, low-passed),
a low wheel rumble and a faint mid hiss. The client sets its pitch and volume from the drone's speed.

Usage: make_sounds.py <clip.mp3>   (needs numpy and soundfile, from the user site-packages: run without -I)
"""
import os
import sys

import numpy as np
import soundfile as sf

OUT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "src", "main", "resources", "assets", "m6s", "sounds")
SR = 44100


def reinforce(clip):
    data, sr = sf.read(clip, always_2d=True)
    mono = data.mean(axis=1)
    fade = int(sr * 0.04)

    def piece(a, b):
        return mono[int(a * sr):int(b * sr)].copy()

    parts = [piece(0.80, 1.42), piece(1.60, 2.20), piece(4.24, 5.10)]
    out = parts[0]
    for p in parts[1:]:
        ramp = np.linspace(0, 1, fade)
        head = out[:-fade]
        cross = out[-fade:] * (1 - ramp) + p[:fade] * ramp
        out = np.concatenate([head, cross, p[fade:]])
    out[:int(sr * 0.15)] *= np.linspace(0, 1, int(sr * 0.15))   # the hiss before the slam fades in
    tail = int(sr * 0.2)
    out[-tail:] *= np.linspace(1, 0, tail)
    out *= 0.9 / np.max(np.abs(out))
    if sr != SR:
        raise SystemExit(f"clip is {sr} Hz, expected {SR}")
    sf.write(os.path.join(OUT, "reinforce_deploy.ogg"), out.astype(np.float32), sr, format="OGG", subtype="VORBIS")
    print("reinforce_deploy %.2f s" % (len(out) / sr))


def whirr():
    """Softer than the first version (the user found its highs harsh): a 240 Hz motor tone with gently falling
    harmonics that stop at ~2.4 kHz, a low rolling rumble from the wheels, and only a faint mid hiss."""
    n = SR      # 1 s: every component below runs a whole number of cycles in it, so the loop is seamless
    t = np.arange(n) / SR
    f0 = 240.0
    phase = 2 * np.pi * f0 * t + 0.6 * np.sin(2 * np.pi * 6 * t)     # 6 Hz wobble of the motor speed
    tone = np.zeros(n)
    for k in range(1, 13):           # harmonics up to ~2.9 kHz, falling off faster than a saw
        tone += np.sin(k * phase) / k ** 1.4
    flutter = 1 - 0.18 * (0.5 + 0.5 * np.sin(2 * np.pi * 30 * t))      # brush flutter
    rng = np.random.default_rng(7)
    f = np.fft.rfftfreq(n, 1 / SR)

    def band_noise(lo, hi, tilt):
        spec = np.zeros(n // 2 + 1, dtype=complex)
        m = (f > lo) & (f < hi)
        spec[m] = (rng.normal(size=m.sum()) + 1j * rng.normal(size=m.sum())) / (f[m] / lo) ** tilt
        x = np.fft.irfft(spec, n)    # periodic noise: the same at both ends of the loop
        return x / np.max(np.abs(x))

    rumble = band_noise(60, 500, 0.8)            # wheels on the floor
    hiss = band_noise(700, 1800, 1.0)            # a little motor air, no top end
    sig = 0.62 * tone / np.max(np.abs(tone)) * flutter + 0.30 * rumble + 0.05 * hiss
    # one more gentle low-pass over the whole loop (circular, so the loop stays seamless)
    spec = np.fft.rfft(sig)
    spec /= np.sqrt(1 + (f / 2200.0) ** 4)
    sig = np.fft.irfft(spec, n)
    sig *= 0.6 / np.max(np.abs(sig))
    sf.write(os.path.join(OUT, "drone_whirr.ogg"), sig.astype(np.float32), SR, format="OGG", subtype="VORBIS")
    print("drone_whirr %.2f s" % (n / SR))


if __name__ == "__main__":
    reinforce(sys.argv[1])
    whirr()
