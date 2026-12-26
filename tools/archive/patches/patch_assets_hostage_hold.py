"""One-off: the hostage carry/revive hold texts."""
import os

p = os.path.join(os.path.dirname(os.path.abspath(__file__)), "make_siege_assets.py")
s = open(p, encoding="utf-8").read()
old = '''    "message.m6s.hostage.pistol_only":'''
assert s.count(old) == 1
s = s.replace(old, '''    "message.m6s.hostage.carry_hint": ("Hold Shift + right click for 1.5 s to carry the hostage", "Shift+우클릭을 1.5초 누르고 있으면 업어요"),
    "message.m6s.hostage.carrying": ("Picking up the hostage", "인질 업는 중"),
    "message.m6s.hostage.reviving": ("Reviving the hostage", "인질 치료 중"),
    "message.m6s.hostage.revived": ("Hostage back on its feet", "인질을 살렸어요"),
    "message.m6s.hostage.busy": ("Someone else is already on it", "다른 사람이 인질을 돌보고 있어요"),
    "message.m6s.hostage.carry_cancelled": ("Stopped picking up the hostage", "인질 업기 취소"),
    "message.m6s.hostage.revive_cancelled": ("Stopped reviving the hostage", "인질 치료 취소"),
    "message.m6s.hostage.pistol_only":''')
open(p, "w", encoding="utf-8").write(s)
print("ok")
