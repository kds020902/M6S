"""Two small gadget sounds from the CC0 clips already in ref/ (nothing else is used, nothing is downloaded):
  drone_jump1..3   the drone's hop: a short swish pitched up (the body leaving the floor) over a light metal tick
                   (the wheels kicking off)   [ref/oga_swishes + ref/kenney_impact_heavy impact_metal_heavy]
  gadget_deny      a gadget refused: two short dull plate knocks, the second lower ("no")
                   [ref/kenney_impact_heavy impact_plate_heavy]
They replace vanilla's slime jump and the villager's "no". The jammer's hum / on / off stay on the beacon's sounds: an
electronic tone cannot be made out of impact and swish recordings (it needs a clip of the user's).
Mono ogg, cut to the sounding part, short fade out, as tools/make_sledge_sounds.py does.
Writes <assets>/sounds/gadget/ and the two events into sounds.json.

Usage: py -3.13 tools/make_gadget_sounds.py ref src/main/resources/assets/m6s   (needs numpy and soundfile)"""
import json
import os
import sys

import numpy as np
import soundfile as sf

SR = 44100


def load(path):
    a, sr = sf.read(path)
    a = (a.mean(axis=1) if a.ndim > 1 else a).astype(np.float64)
    if sr != SR:
        t = np.arange(int(len(a) * SR / sr)) * sr / SR
        a = np.interp(t, np.arange(len(a)), a)
    return a


def pitch(x, factor):
    """Play back faster (factor > 1 raises the pitch and shortens it) or slower."""
    t = np.arange(0, len(x) - 1, factor)
    return np.interp(t, np.arange(len(x)), x)


def onset(x):
    """from just before the first sounding sample"""
    on = np.where(np.abs(x) > (np.abs(x).max() + 1e-12) * 0.02)[0]
    return x[max(0, on[0] - int(0.002 * SR)):]


def cut(x, seconds, fade=0.02):
    """the first `seconds` of it, faded out over the last `fade`"""
    x = onset(x)[:int(seconds * SR)].copy()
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


def save(x, path, peak):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    x = x * (peak / (np.abs(x).max() + 1e-12))
    sf.write(path, x.astype(np.float32), SR, format="OGG", subtype="VORBIS")
    return round(len(x) / SR, 3)


def main():
    ref, assets = sys.argv[1], sys.argv[2]
    sw, kn = os.path.join(ref, "oga_swishes"), os.path.join(ref, "kenney_impact_heavy")
    out = os.path.join(assets, "sounds", "gadget")
    made = {}
    # the hop: three of the short swishes, each with a different metal tick under it
    for i, (swish, tick) in enumerate((("swish-11", 2), ("swish-2", 4), ("swish-12", 0)), 1):
        s = cut(pitch(load(os.path.join(sw, swish + ".wav")), 1.25), 0.12)
        t = cut(pitch(load(os.path.join(kn, f"impact_metal_heavy_00{tick}.ogg")), 2.2), 0.05, 0.03)
        made[f"jump{i}"] = save(mix((s, 1.0, 0.0), (t, 0.35, 0.0)), os.path.join(out, f"jump{i}.ogg"), 0.6)
    # the refusal: knock, lower knock
    plate = load(os.path.join(kn, "impact_plate_heavy_001.ogg"))
    a = cut(pitch(plate, 1.9), 0.07)
    b = cut(pitch(plate, 1.45), 0.10, 0.04)
    made["deny"] = save(mix((a, 1.0, 0.0), (b, 0.9, 0.12)), os.path.join(out, "deny.ogg"), 0.7)
    sj = os.path.join(assets, "sounds.json")
    d = json.load(open(sj, encoding="utf-8"))
    d["drone_jump"] = {"subtitle": "subtitles.m6s.drone_jump",
                       "sounds": [{"name": f"m6s:gadget/jump{i}", "attenuation_distance": 12} for i in (1, 2, 3)]}
    d["gadget_deny"] = {"subtitle": "subtitles.m6s.gadget_deny", "sounds": [{"name": "m6s:gadget/deny", "attenuation_distance": 8}]}
    json.dump(d, open(sj, "w", encoding="utf-8"), indent=2)
    print("wrote", made)


main()
