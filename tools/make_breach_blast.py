"""Make breach_blast.ogg, the breach charge's explosion, from the hard breach's own sound (the user: the breach charge
goes off with the same bang as the hard breach). hard_breach.ogg (4.08 s) sizzles up to its burst at 2.91 s; this
keeps 2.88 s to the end (the bang and its rumble, 1.19 s), faded in over 10 ms and out over its last 0.30 s, as
the file ends abruptly at 4.04 s. The bang is at out 0.03 s, so the client hears it as the charge goes.

Usage: make_breach_blast.py <hard_breach.ogg> <out.ogg>   (needs numpy and soundfile, from the user site-packages)
"""
import sys

import numpy as np
import soundfile as sf


def main():
    src, out = sys.argv[1:3]
    a, sr = sf.read(src)
    if a.ndim > 1:
        a = a.mean(axis=1)
    x = a[int(2.88 * sr):].copy()
    n_in, n_out = int(sr * 0.01), int(sr * 0.30)
    x[:n_in] *= np.linspace(0, 1, n_in)
    x[-n_out:] *= np.linspace(1, 0, n_out) ** 1.5
    sf.write(out, x.astype(np.float32), sr, format="OGG", subtype="VORBIS")
    print(f"{out}: {len(x) / sr:.2f} s, peak {np.abs(x).max():.2f}")


if __name__ == "__main__":
    main()
