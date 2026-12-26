"""One-off: the rappel rope's icon, name and messages."""
p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()


def rep(old, new):
    global s
    assert s.count(old) == 1, old[:90]
    s = s.replace(old, new)


rep('''icon("drone", draw_drone)''', '''icon("drone", draw_drone)


def draw_rappel(d, im):
    """A coil of rope with its grapple hook."""
    for r, c in ((6, (150, 122, 80)), (4, (120, 94, 60)), (2, (150, 122, 80))):
        d.ellipse([7 - r, 9 - r, 7 + r, 9 + r], outline=c + (255,))
    d.point((7, 9), fill=(96, 74, 46, 255))
    d.line([(12, 6), (12, 1)], fill=(150, 152, 158, 255))
    d.line([(12, 1), (14, 3)], fill=(150, 152, 158, 255))
    d.line([(12, 1), (10, 3)], fill=(150, 152, 158, 255))
    d.line([(12, 6), (11, 8)], fill=(150, 122, 80, 255))


icon("rappel", draw_rappel)''')
rep('''    "drone": ("Drone", "드론"),''', '''    "drone": ("Drone", "드론"),
    "rappel": ("Rappel rope", "레펠 로프"),''')
rep('''    "message.m6s.drone.max": ("You already have two drones out", "드론은 2대까지 배치할 수 있어요"),''',
    '''    "message.m6s.drone.max": ("You already have two drones out", "드론은 2대까지 배치할 수 있어요"),
    "message.m6s.rappel.no_edge": ("Nowhere to rappel · stand at a roof edge looking out, or face an outer wall with a roof above",
                                   "레펠할 곳이 없어요 · 지붕 끝에서 바깥을 보거나, 위에 지붕이 있는 외벽을 바라보세요"),
    "message.m6s.rappel.busy": ("You can't rappel right now", "지금은 레펠할 수 없어요"),
    "message.m6s.rappel.hint": ("Rappel: forward/back up and down · strafe along the wall · sneak flips you · sprint at a window crashes in · jump lets go",
                                "레펠: 앞/뒤 오르내리기 · 좌우 벽 따라 이동 · 웅크리기 거꾸로 · 창문 앞 달리기로 돌입 · 점프로 놓기"),''')
open(p, "w", encoding="utf-8").write(s)
print("rappel assets patched")
