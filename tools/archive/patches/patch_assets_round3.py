"""One-off: texts for the rappel's sprint and corners, barricades that give way, and narrow walls."""
p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()


def rep(old, new):
    global s
    assert s.count(old) == 1, old[:90]
    s = s.replace(old, new)


i = s.index('    "message.m6s.rappel.hint": (')
j = s.index("\n", s.index("),", i)) + 1
s = s[:i] + '''    "message.m6s.rappel.hint": ("Rappel: forward/back up and down · strafe along the wall, round corners · sprint goes faster · sneak flips you · sprint at a window crashes in · jump lets go",
                                "레펠: 앞/뒤 오르내리기 · 좌우 벽 따라 이동(모서리도 돌아감) · 달리기로 빠르게 · 웅크리기 거꾸로 · 창문 보고 달리기로 돌입 · 점프로 놓기"),
    "message.m6s.rappel.barricaded": ("The barricade holds · hit it twice to weaken it, then crash in",
                                      "바리케이드가 막고 있어요 · 두 번 때려 약하게 만든 뒤 돌입하세요"),
''' + s[j:]
rep('''    "message.m6s.reinforce.done": ("Wall reinforced", "보강 완료"),''',
    '''    "message.m6s.reinforce.done": ("Wall reinforced", "보강 완료"),
    "message.m6s.reinforce.narrow": ("This wall can't be reinforced (too narrow)", "강화할 수 없는 벽이에요 (폭이 너무 좁아요)"),''')
rep('''    "message.m6s.barricade.done": ("Barricade up", "바리케이드 설치 완료"),''',
    '''    "message.m6s.barricade.done": ("Barricade up", "바리케이드 설치 완료"),
    "message.m6s.barricade.weak": ("Weakened barricade · sprint or jump into it to break through", "약해진 바리케이드 · 달리거나 점프해서 부수고 들어가세요"),
    "message.m6s.barricade.weak_rappel": ("Weakened barricade · sprint at it to crash in", "약해진 바리케이드 · 달리기로 돌입할 수 있어요"),''')
open(p, "w", encoding="utf-8").write(s)
print("texts patched")
