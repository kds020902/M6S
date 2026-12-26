"""One-off: smaller anchor heads; the lever rests tipped 22.5 degrees down past the ram (the rod shows above it)."""
p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()


def rep(old, new, n=1):
    global s
    assert s.count(old) == n, (s.count(old), old[:90])
    s = s.replace(old, new)


rep('''        u, v = int(round(32 - 2 * x)), int(round(32 - 2 * y))
        d.rectangle([u - 4, v - 4, u + 3, v + 3], fill=HINGE + (255,), outline=(90, 26, 22, 255))
    return im''', '''        u, v = int(round(32 - 2 * x)), int(round(32 - 2 * y))
        d.rectangle([u - 3, v - 3, u + 2, v + 2], fill=HINGE + (255,), outline=(90, 26, 22, 255))
    return im''')
rep('''    return [ebox([x - 1.25, y - 1.25, -0.7], [x + 1.25, y + 1.25, 0], "#r", FRONT, full=("north",)) for x, y in ANCHORS[part]]''',
    '''    return [ebox([x - 1.1, y - 1.1, -0.7], [x + 1.1, y + 1.1, 0], "#r", FRONT, full=("north",)) for x, y in ANCHORS[part]]''')
rep('''def lever(side):
    """The red lever, at rest along the ram (pulled down from straight up, which is how DeployClient starts it)."""
    px = LEVER_PIVOT[side]
    return [ebox([px - 0.6, 11.9, -4.9], [px + 9.5, 13.1, -3.7], "#f"), ebox([px + 7.5, 11.6, -5.2], [px + 10, 13.4, -3.7], "#g"),
            ebox([px - 0.9, 11.6, -4.6], [px + 0.9, 13.4, -3.4], "#c")]''',
    '''LEVER_REST = -22.5   # degrees about z at the pivot: the lever ends tipped down past the ram


def lever(side, angle=LEVER_REST):
    """The red lever along the ram, turned `angle` about its pivot (DeployClient pulls it from +90, straight up,
    down to LEVER_REST; its ghost is drawn unturned)."""
    px = LEVER_PIVOT[side]
    els = [ebox([px - 0.6, 11.9, -4.9], [px + 9.5, 13.1, -3.7], "#f"), ebox([px + 7.5, 11.6, -5.2], [px + 10, 13.4, -3.7], "#g")]
    if angle:
        for e in els:
            e["rotation"] = {"origin": [px, 12.5, -4.3], "axis": "z", "angle": angle}
    return els + [ebox([px - 0.9, 11.6, -4.6], [px + 0.9, 13.4, -3.4], "#c")]''')
rep('''                                                                   "elements": lever(side)})''',
    '''                                                                   "elements": lever(side, 0)})''')
open(p, "w", encoding="utf-8").write(s)
print("ok")
