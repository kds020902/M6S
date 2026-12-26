"""One-off (user, R6 rule): plain floorboards can't be reinforced any more, only hatches (single, 2 x 2 or 3 x 3,
whole, never with floorboards round them). Refused on the server, so no deploy and no ghost starts on boards."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"
T = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "siege/Deploys.java", [
    ("""     * join a wall); or the wooden floor/hatch looked down at: a 2 x 2 patch of floorboards and hatches only, a big
     * hatch (2 x 2 or 3 x 3) whole.
     */""", """     * join a wall); or the hatch looked down at (R6: hatches only, never plain floorboards): a big hatch (2 x 2 or
     * 3 x 3) whole, a single one on its own.
     */"""),
    ("""            if (!isFloorWood(aimed)) {
                return null;
            }
            List<BlockPos> hatch = Breakables.hatchUnit(level, pos);
            if (hatch.size() >= 4) {   // a big hatch is reinforced whole
                return new Plan(Kind.FLOOR, hatch, Direction.UP);
            }
            int dx = at.x - pos.getX() < 0.5 ? -1 : 1;
            int dz = at.z - pos.getZ() < 0.5 ? -1 : 1;
            for (BlockPos p : new BlockPos[]{pos, pos.offset(dx, 0, 0), pos.offset(0, 0, dz), pos.offset(dx, 0, dz)}) {
                if (isFloorWood(level.getBlockState(p))) {
                    cells.add(p);
                }
            }
            return new Plan(Kind.FLOOR, cells, Direction.UP);""", """            if (!isFloorWood(aimed)) {
                return null;
            }
            if (!(aimed.getBlock() instanceof HatchBlock)) {   // R6: floorboards can't be, only hatches
                lastFail = "message.m6s.reinforce.hatch_only";
                return null;
            }
            List<BlockPos> hatch = Breakables.hatchUnit(level, pos);
            if (hatch.size() >= 4) {   // a big hatch is reinforced whole
                return new Plan(Kind.FLOOR, hatch, Direction.UP);
            }
            cells.add(pos);            // a single hatch on its own, never the boards round it
            return new Plan(Kind.FLOOR, cells, Direction.UP);"""),
])

patch(T, [
    ("""    "message.m6s.reinforce.no_wood": ("Reinforcement: look at a wooden wall or floor and crouch", "보강판: 나무 벽이나 바닥을 보고 웅크리세요"),""",
     """    "message.m6s.reinforce.no_wood": ("Reinforcement: look at a wooden wall or a hatch and crouch", "보강판: 나무 벽이나 해치를 보고 웅크리세요"),
    "message.m6s.reinforce.hatch_only": ("Only hatches can be reinforced", "일반 바닥은 강화할 수 없어요 · 해치만 돼요"),"""),
])
print("hatch-only reinforcement patched")
