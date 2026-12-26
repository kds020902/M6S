"""Footsteps, gear rustle and landings as mono ogg (a stereo ogg is not attenuated by distance) from Kenney's CC0 packs
"Impact Sounds" and "RPG Audio" (kenney.nl; fetched from the Godot ports github.com/Boyquotes/kenney-impact-sounds-for-godot
and .../kenney-rpg-audio-for-godot into ref/kenney_dl, their LICENSE files beside them), and their sounds.json entries.

  step/<surface>1..5   wood, stone (concrete), carpet, grass: Kenney's footsteps; metal and glass: a boot's thud (the
                       concrete step, lower) under a light plate / glass tick
  gear/gear1..8        cloth and belt rustles, quiet (worn kit moving with each step)
  land/land1..5        a body coming down (impact_soft_heavy)

Each: mixed to mono, cut to its sounding part, 30 ms fade out, peak set per kind.

Usage: make_step_sounds.py <ref/kenney_dl> <src/main/resources/assets/m6s>   (needs numpy and soundfile)
"""
import json
import os
import sys

import numpy as np
import soundfile as sf

GAITS = {"sprint": 20, "walk": 16, "crouch": 6}          # Footsteps.Gait's reach
SURFACES = ("wood", "metal", "carpet", "stone", "glass", "grass")
GEAR = ("cloth_1", "cloth_2", "cloth_3", "cloth_belt", "cloth_belt_2", "belt_handle_1", "belt_handle_2", "handle_small_leather")
EXTRA = {"gear_sprint": ("gear/gear", 8, 12), "gear_walk": ("gear/gear", 8, 8), "land": ("land/land", 5, 20)}


def mono(path):
    a, sr = sf.read(path)
    return (a.mean(axis=1) if a.ndim > 1 else a).astype(np.float64), sr


def trim(x, sr, tail_db=-48.0, fade=0.03):
    peak = np.abs(x).max()
    on = np.where(np.abs(x) > peak * 0.02)[0]
    x = x[max(0, on[0] - int(0.002 * sr)):]
    # the end: the last 10 ms window above tail_db under the peak
    win = int(0.01 * sr)
    n = len(x) // win
    rms = np.sqrt((x[:n * win].reshape(n, win) ** 2).mean(axis=1))
    loud = np.where(20 * np.log10(rms / peak + 1e-9) > tail_db)[0]
    end = min(len(x), (loud[-1] + 2) * win) if len(loud) else len(x)
    x = x[:max(end, int(0.06 * sr))].copy()
    k = min(len(x), int(fade * sr))
    x[-k:] *= np.linspace(1, 0, k)
    return x


def level(x, peak):
    return x * (peak / (np.abs(x).max() + 1e-9))


def lowpass(x, sr, hz):
    a = np.exp(-2 * np.pi * hz / sr)
    y = np.empty_like(x)
    acc = 0.0
    for i, v in enumerate(x):
        acc = (1 - a) * v + a * acc
        y[i] = acc
    return y


def mix(a, b):
    n = max(len(a), len(b))
    out = np.zeros(n)
    out[:len(a)] += a
    out[:len(b)] += b
    return out


def write(path, x, sr):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    sf.write(path, x.astype(np.float32), sr, format="OGG", subtype="VORBIS")


def main():
    src, assets = sys.argv[1:3]
    snd = os.path.join(assets, "sounds")
    imp = lambda name, i: mono(os.path.join(src, "impact", f"{name}_{i:03d}.ogg"))
    for i in range(5):
        thud, sr = imp("footstep_concrete", i)
        thud = level(lowpass(trim(thud, sr), sr, 900), 0.55)
        for surface, name in (("wood", "footstep_wood"), ("stone", "footstep_concrete"), ("carpet", "footstep_carpet"), ("grass", "footstep_grass")):
            x, sr = imp(name, i)
            write(os.path.join(snd, "step", f"{surface}{i + 1}.ogg"), level(trim(x, sr), 0.85), sr)
        for surface, name, top in (("metal", "impact_plate_light", 0.6), ("glass", "impact_glass_light", 0.45)):
            x, sr = imp(name, i)
            write(os.path.join(snd, "step", f"{surface}{i + 1}.ogg"), level(mix(thud, level(trim(x, sr, fade=0.06), top)), 0.85), sr)
        x, sr = imp("impact_soft_heavy", i)
        write(os.path.join(snd, "land", f"land{i + 1}.ogg"), level(trim(x, sr), 0.9), sr)
    for k, name in enumerate(GEAR, 1):
        x, sr = mono(os.path.join(src, "rpg", name + ".ogg"))
        write(os.path.join(snd, "gear", f"gear{k}.ogg"), level(trim(x, sr, tail_db=-40.0, fade=0.05), 0.5), sr)

    path = os.path.join(assets, "sounds.json")
    d = json.load(open(path, encoding="utf-8"))
    for s in SURFACES:
        for g, reach in GAITS.items():
            d[f"step_{s}_{g}"] = {"sounds": [{"name": f"m6s:step/{s}{i}", "attenuation_distance": reach} for i in range(1, 6)]}
    for name, (stem, n, reach) in EXTRA.items():
        d[name] = {"sounds": [{"name": f"m6s:{stem}{i}", "attenuation_distance": reach} for i in range(1, n + 1)]}
    json.dump(d, open(path, "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
    for sub in ("step", "gear", "land"):
        fs = sorted(os.listdir(os.path.join(snd, sub)))
        durs = [sf.info(os.path.join(snd, sub, f)) for f in fs]
        print(sub, len(fs), "files,", f"{min(i.duration for i in durs):.2f}-{max(i.duration for i in durs):.2f} s,",
              "channels", {i.channels for i in durs}, f"{sum(os.path.getsize(os.path.join(snd, sub, f)) for f in fs) // 1024} KB")


if __name__ == "__main__":
    main()
