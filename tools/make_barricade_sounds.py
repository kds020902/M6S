"""Cut the barricade deploy sounds as mono ogg from the user's reference clip, "Prep Barricades (almost) Silently!!!"
(5.74 s, YouTube mD-iNQBnHCE), decoded to a 48 kHz mono wav. The user's marks: to 0:01 the barricade coming down,
to 0:02 the nail gun, to 0:03 the check. Measured, the clip has:
  0.20-0.45  the rolled boards brought up to the top of the opening (rustle)
  0.655      the roll slapped against the frame, then 1.03-1.65 the boards rattling as they unroll down
  1.850      nail gun, first shot          2.330  nail gun, second shot
  2.755      the fist on the boards (a second knock at 2.800)
  after 3.15 other things (a click, rustling, and from 4.47 a loud broadband stretch), not used

  barricade_deploy   src 0.15-3.15, the whole sequence, 3.00 s = 60 ticks: slap at 0.505 s (tick 10), shots at
                     1.700 s (tick 34) and 2.180 s (tick 44), the fist at 2.605 s (tick 52)
  barricade_unroll   src 0.15-1.75     barricade_nail1 src 1.82-2.28     barricade_nail2 src 2.30-2.72
  barricade_check    src 2.72-3.15

Processed as in make_rappel_sounds (70 Hz high-pass, soft gate keyed on the quiet stretch 0.45-0.62 s, 10 ms fade in,
80 ms fade out, peak 0.85).

Usage: make_barricade_sounds.py <ref.wav> <out dir>   (needs numpy and soundfile, from the user site-packages)
"""
import os
import sys

import numpy as np
import soundfile as sf

from make_rappel_sounds import cut, finish, gate, highpass


def main():
    src, out = sys.argv[1:3]
    os.makedirs(out, exist_ok=True)
    a, sr = sf.read(src)
    a = highpass(a, sr)
    floor = 20 * np.log10(np.sqrt((cut(a, sr, 0.45, 0.62) ** 2).mean()) + 1e-9)
    clean = gate(a, sr, floor)
    for name, t0, t1 in (("barricade_deploy", 0.15, 3.15), ("barricade_unroll", 0.15, 1.75), ("barricade_nail1", 1.82, 2.28),
                         ("barricade_nail2", 2.30, 2.72), ("barricade_check", 2.72, 3.15)):
        x = finish(cut(clean, sr, t0, t1), sr)
        sf.write(os.path.join(out, name + ".ogg"), x.astype(np.float32), sr, format="OGG", subtype="VORBIS")
        print(f"{name}: {len(x) / sr:.2f} s")


if __name__ == "__main__":
    main()
