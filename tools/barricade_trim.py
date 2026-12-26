"""바리케이드 양면 띠와 금속 고리."""
import math
import random
from PIL import Image, ImageDraw

def tex_strap(seed):
    rng = random.Random(seed)
    im = Image.new("RGBA", (64, 64))
    # 가장자리 눌림과 낡은 황토색 띠
    shade = [-48, 18, 8, 3, 0, -4, -12, -55]
    for y in range(64):
        for x in range(64):
            v = shade[x % 8] + rng.randint(-9, 9) + round(8 * math.sin(y * .36))
            im.putpixel((x, y), (193 + v, 135 + v, max(4, 42 + v // 2), 255))
    draw = ImageDraw.Draw(im)
    for y in range(8, 64, 16):
        draw.ellipse((1, y-2, 6, y+3), fill="#59391a")
        draw.ellipse((1, y-3, 6, y+2), fill="#4b4841")
        draw.ellipse((2, y-2, 5, y+1), fill="#959993")
        draw.line((2, y-1, 3, y-2), fill="#f9f5da")
        draw.line((4, y+1, 5, y), fill="#626565")
    return im

def tex_metal(seed):
    im = Image.new("RGBA", (16, 16))
    draw = ImageDraw.Draw(im)
    for i, c in enumerate(("#696962","#f1ecd7","#aaa99e","#474740")):
        draw.rectangle((0, i*4, 15, i*4+3), fill=c)
    return im

def strap_els(w, h, iy, window, right):
    lo = -8 if window and iy == 0 else 0
    width = {1:1.5, 2:1.85, 3:2, 4:2.1}[w]
    center = {1:1.25, 2:2, 3:2.2, 4:2.4}[w]
    if right:
        center = 16 - center
    els = []
    def add(x0, x1, y0, y1, z0, z1, tex, uv):
        faces = {}
        for f in ("north","south","east","west","up","down"):
            rect = uv if f in ("north","south") else ([4,0,5,16] if tex == "#s" else [0,8,8,12])
            faces[f] = {"texture":tex, "uv":rect}
        els.append({"from":[round(center+x0,4),y0,z0],"to":[round(center+x1,4),y1,z1],"faces":faces})
    for z0,z1 in ((.05,.49),(2.01,2.45)):
        add(-width/2,width/2,0,16,z0,z1,"#s",[0,0,2,16])
        if lo < 0:
            add(-width/2,width/2,lo,0,z0,z1,"#s",[0,0,2,8])
    # 고리를 리벳 사이에 놓고 셀 경계에서는 윗칸만 생성
    for frac in (.3,.7):
        yc = 4 * round(((16*h + 8)*frac-8 if window else 16*h*frac)/4) - iy*16
        if not lo <= yc < 16:
            continue
        yc = max(yc, lo + .75)
        a = round(width/2+.46,4)
        for z0,z1 in ((-.24,.04),(2.46,2.74)):
            for dy in (-.72,.38):
                add(-a,a,round(yc+dy,3),round(yc+dy+.34,3),z0,z1,"#m",[0,0,16,16])
            for x in (-a,a-.3):
                add(x,x+.3,yc-.38,yc+.38,z0,z1,"#m",[0,4,4,16])
    return els
