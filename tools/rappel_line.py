"""레펠 줄의 사선 직조와 식별용 실. 오른쪽은 금속 부품용 흰색."""
from pathlib import Path
from PIL import Image
from random import Random

rng = Random(110)
atlas = Image.new("RGB", (64,128), "white")
for y in range(128):
    for x in range(32):
        a, b = (x+y)//4, (x-y)//4
        over = (a+b)%2 == 0
        strand, ridge = (a,(x+y)%4) if over else (b,(x-y)%4)
        base = (204,148,57) if strand%8 == 0 else (83,91,87) if over else (65,73,72)
        light = (-19,6,12,-4)[ridge]+rng.randrange(-5,6)
        atlas.putpixel((x,y),tuple(v+light for v in base))
atlas.save(Path(__file__).resolve().parents[1]/"src/main/resources/assets/m6s/textures/entity/rappel_line.png")
