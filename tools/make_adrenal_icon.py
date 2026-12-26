"""The inventory icon of m6s:adrenal_surge (Finka's Adrenal Surge), 16 x 16, drawn here pixel by pixel.

The supplied Finka data (Claude_신규4종_방패_ASH기존런처_수정본) has her hands, upper and lower body only and no
separate device, so there is nothing of hers to take an icon from: this is a plain stand-in (a dark wrist band with a
glowing green dose window and an orange trigger), only for the hotbar; nothing in the world is drawn from it.

Usage: py -3.13 tools/make_adrenal_icon.py
"""
import os

from PIL import Image

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "assets", "m6s", "textures", "item",
                   "adrenal_surge.png")

ART = [
    "................",
    "................",
    "....kkkkkkkk....",
    "...kddddddddk...",
    "..kddggggggddk..",
    "..kdgGGGGGGgdk..",
    "..kdgGGWGGGgdk..",
    "..kdgGGGGGGgdk..",
    "..kddggggggddk..",
    "..kddddooddddk..",
    "..kdddoOOodddk..",
    "...kdddooddk....",
    "....kbbbbbbk....",
    "....kbbbbbbk....",
    ".....kkkkkk.....",
    "................",
]
COL = {"k": (24, 26, 30, 255), "d": (58, 64, 72, 255), "b": (40, 44, 52, 255), "g": (40, 120, 60, 255),
       "G": (80, 210, 110, 255), "W": (210, 255, 220, 255), "o": (190, 100, 30, 255), "O": (245, 160, 60, 255)}


def main():
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(ART):
        for x, c in enumerate(row):
            if c in COL:
                im.putpixel((x, y), COL[c])
    im.save(OUT)
    print(OUT)


if __name__ == "__main__":
    main()
