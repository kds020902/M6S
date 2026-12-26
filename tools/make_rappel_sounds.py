"""Cut the rappel sounds as mono ogg from the user's reference clip, "R6 Siege Rappel glitch on Outback" (7.73 s,
YouTube 2EihhwsM4Kc), decoded to a 48 kHz mono wav. The user's marks: to 0:01 hooking on (from below, up), to 0:04
moving on the rope, 0:07 going in through a window.

  rappel_hook    src 0.50-1.40  the throw and the hook's bite (swell 0.65-1.05), the rope pulling tight after it
  rappel_step1-5 src 2.0-3.8    single hits of moving on the rope (boots on the wall, the gear's clink), one per
                                loud peak, 0.03 s before it to 0.32 s after; the client plays one per step or bounce
  rappel_move    src 1.95-3.85  the whole moving part as a seamless loop (its ends crossfaded over 0.25 s)
  rappel_entry   src 5.70-7.25  the swing out and back (5.75-6.1) and the crash in (6.50), at out 0.80 s

Each is high-passed at 70 Hz, its room hiss pushed down by a soft gate keyed on the clip's quiet start (0.10-0.45 s),
faded in 10 ms and out 80 ms, and peak-normalised to 0.85.

Usage: make_rappel_sounds.py <ref.wav> <out dir>   (needs numpy and soundfile, from the user site-packages)
"""
import os
import sys

import numpy as np
import soundfile as sf


def highpass(x, sr, fc=70.0):
    a = np.exp(-2 * np.pi * fc / sr)
    y = np.zeros_like(x)
    prev_x = prev_y = 0.0
    for i, v in enumerate(x):
        prev_y = a * (prev_y + v - prev_x)
        prev_x = v
        y[i] = prev_y
    return y


def gate(x, sr, floor_db, range_db=14.0):
    """Turn quiet stretches down by up to range_db: full level 10 dB over the hiss floor, smoothed over 15 ms."""
    w = max(1, int(sr * 0.01))
    env = np.sqrt(np.convolve(x ** 2, np.ones(w) / w, "same")) + 1e-9
    db = 20 * np.log10(env)
    t = np.clip((db - floor_db) / 10.0, 0.0, 1.0)
    g = 10 ** (-range_db * (1 - t) / 20)
    k = max(1, int(sr * 0.015))
    return x * np.convolve(g, np.ones(k) / k, "same")


def finish(x, sr):
    n_in, n_out = int(sr * 0.01), int(sr * 0.08)
    x = x.copy()
    x[:n_in] *= np.linspace(0, 1, n_in)
    x[-n_out:] *= np.linspace(1, 0, n_out)
    return x / (np.abs(x).max() + 1e-9) * 0.85


def cut(a, sr, t0, t1):
    return a[int(t0 * sr):int(t1 * sr)]


def loop(x, sr, fade=0.25):
    """A seamless loop: the last `fade` seconds crossfaded into the first."""
    n = int(sr * fade)
    head, body, tail = x[:n], x[n:-n], x[-n:]
    ramp = np.linspace(0, 1, n)
    return np.concatenate([body, tail * (1 - ramp) + head * ramp])


def main():
    src, out = sys.argv[1:3]
    os.makedirs(out, exist_ok=True)
    a, sr = sf.read(src)
    a = highpass(a, sr)
    floor = 20 * np.log10(np.sqrt((cut(a, sr, 0.10, 0.45) ** 2).mean()) + 1e-9)
    clean = gate(a, sr, floor)

    def save(name, x):
        sf.write(os.path.join(out, name + ".ogg"), x.astype(np.float32), sr, format="OGG", subtype="VORBIS")
        print(f"{name}: {len(x) / sr:.2f} s")

    save("rappel_hook", finish(cut(clean, sr, 0.50, 1.40), sr))
    # the moving part's hits: loud peaks of the 10 ms level, at least 0.15 s apart
    w = int(sr * 0.01)
    lvl = np.array([np.sqrt((a[i:i + w] ** 2).mean()) for i in range(0, len(a) - w, w)])
    db = 20 * np.log10(lvl + 1e-9)
    peaks = []
    for k in range(int(2.0 / 0.01), int(3.8 / 0.01)):
        if db[k] > -36 and db[k] == db[k - 5:k + 6].max() and (not peaks or k * 0.01 - peaks[-1] >= 0.15):
            peaks.append(k * 0.01)
    peaks = sorted(peaks, key=lambda t: -db[int(t / 0.01)])[:5]
    for n, t in enumerate(sorted(peaks), 1):
        save(f"rappel_step{n}", finish(cut(clean, sr, t - 0.03, t + 0.32), sr))
        print(f"  from {t:.2f} s")
    save("rappel_move", loop(cut(clean, sr, 1.95, 3.85), sr) / (np.abs(cut(clean, sr, 1.95, 3.85)).max() + 1e-9) * 0.85)
    save("rappel_entry", finish(cut(clean, sr, 5.70, 7.25), sr))


if __name__ == "__main__":
    main()
