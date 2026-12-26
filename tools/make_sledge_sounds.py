"""The breaching hammer's sounds from CC0 clips (the user, 2026-11-12: "CC0 소리 찾아줘" / "둘 다 받아서 넣어"):
  sledge_swing1..3   a heavy swish, pitched down a little for the hammer's weight  (artisticdude's "Swishes Sound Pack",
                     OpenGameArt, CC0: ref/oga_swishes)
  sledge_hit1..3     a wall, floor, hatch, barricade or shield breaking: a heavy wood thump + a plank crack + a mining
                     debris tail  (Kenney "Impact Sounds", CC0: ref/kenney_impact_heavy)
  sledge_body1..3    the hammer on a body: a heavy punch with a soft thud under it
  sledge_clang1..3   steel, concrete, brick: a heavy metal hit + a heavy plate ring
Mono ogg (a stereo ogg is not attenuated by distance), cut to its sounding part, short fade out, peak set per kind.
Writes the files into <assets>/sounds/sledge/ and the four events into sounds.json (replacing the vanilla placeholders).

Usage: make_sledge_sounds.py <ref dir> <src/main/resources/assets/m6s> [--unzip]   (needs numpy and soundfile)
--unzip first unpacks ref/oga_swishes/swishes.zip (only .wav files, flat, no paths kept)."""
import json
import os
import sys
import zipfile

import numpy as np
import soundfile as sf

SR = 44100


def unzip(folder):
    z = zipfile.ZipFile(os.path.join(folder, "swishes.zip"))
    for info in z.infolist():
        name = info.filename.replace("\\", "/").split("/")[-1]
        if name.lower().endswith(".wav") and name and not name.startswith("."):
            with open(os.path.join(folder, name), "wb") as f:
                f.write(z.read(info))
    return sorted(n for n in os.listdir(folder) if n.lower().endswith(".wav"))


def load(path):
    a, sr = sf.read(path)
    a = (a.mean(axis=1) if a.ndim > 1 else a).astype(np.float64)
    if sr != SR:                                   # plain linear resample to one rate
        t = np.arange(int(len(a) * SR / sr)) * sr / SR
        a = np.interp(t, np.arange(len(a)), a)
    return a


def pitch(x, factor):
    """Play back slower (factor < 1 lowers the pitch and lengthens it)."""
    t = np.arange(0, len(x) - 1, factor)
    return np.interp(t, np.arange(len(x)), x)


def trim(x, tail_db=-46.0, fade=0.04):
    peak = np.abs(x).max() + 1e-12
    on = np.where(np.abs(x) > peak * 0.02)[0]
    x = x[max(0, on[0] - int(0.002 * SR)):]
    win = int(0.01 * SR)
    n = len(x) // win
    rms = np.sqrt((x[:n * win].reshape(n, win) ** 2).mean(axis=1))
    loud = np.where(20 * np.log10(rms / peak + 1e-9) > tail_db)[0]
    end = min(len(x), (loud[-1] + 1) * win if len(loud) else len(x))
    x = x[:end].copy()
    f = min(int(fade * SR), len(x))
    x[-f:] *= np.linspace(1, 0, f)
    return x


def mix(*layers):
    """layers: (signal, gain, delay seconds)"""
    n = max(int(d * SR) + len(s) for s, g, d in layers)
    out = np.zeros(n)
    for s, g, d in layers:
        i = int(d * SR)
        out[i:i + len(s)] += s * g
    return out


def norm(x, peak):
    return x * (peak / (np.abs(x).max() + 1e-12))


def save(x, path, peak):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    sf.write(path, norm(trim(x), peak).astype(np.float32), SR, format="OGG", subtype="VORBIS")


def main():
    ref, assets = sys.argv[1], sys.argv[2]
    sw, kn = os.path.join(ref, "oga_swishes"), os.path.join(ref, "kenney_impact_heavy")
    wavs = unzip(sw) if "--unzip" in sys.argv else sorted(n for n in os.listdir(sw) if n.lower().endswith(".wav"))
    # the heavier swishes are the longer ones: take the three longest
    swishes = sorted(wavs, key=lambda n: -sf.info(os.path.join(sw, n)).frames)[:3]
    k = lambda kind, i: load(os.path.join(kn, f"impact_{kind}_00{i}.ogg"))
    out = os.path.join(assets, "sounds", "sledge")
    made = {}
    for i, name in enumerate(swishes, 1):
        save(pitch(load(os.path.join(sw, name)), 0.85), os.path.join(out, f"swing{i}.ogg"), 0.7)
    for i in range(3):
        save(mix((k("wood_heavy", i), 1.0, 0), (k("plank_medium", i + 1), 0.8, 0.012), (k("mining", i + 2), 0.45, 0.05)),
             os.path.join(out, f"hit{i + 1}.ogg"), 0.95)
        save(mix((k("punch_heavy", i), 1.0, 0), (k("wood_medium", i), 0.25, 0.0)), os.path.join(out, f"body{i + 1}.ogg"), 0.9)
        save(mix((k("metal_heavy", i), 1.0, 0), (k("plate_heavy", i + 1), 0.7, 0.006)), os.path.join(out, f"clang{i + 1}.ogg"), 0.9)
    made = {"sledge_swing": "swing", "sledge_hit": "hit", "sledge_body": "body", "sledge_clang": "clang"}
    sj = os.path.join(assets, "sounds.json")
    d = json.load(open(sj, encoding="utf-8"))
    subs = {"sledge_swing": "subtitles.m6s.sledge_swing", "sledge_hit": "subtitles.m6s.sledge_hit",
            "sledge_body": "subtitles.m6s.sledge_body", "sledge_clang": "subtitles.m6s.sledge_clang"}
    for ev, stem in made.items():
        d[ev] = {"subtitle": subs[ev], "sounds": [{"name": f"m6s:sledge/{stem}{i}", "attenuation_distance": 24} for i in (1, 2, 3)]}
    json.dump(d, open(sj, "w", encoding="utf-8"), indent=2)
    print("swishes used:", swishes)
    print("wrote", sorted(os.listdir(out)))


main()
