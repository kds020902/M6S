"""One-off: wall reinforcement by R6 panels (3s then 2s, never 1, from the run's west/north end)."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/siege/Deploys.java"
s = open(J, encoding="utf-8").read()


def rep(a, b):
    global s
    assert s.count(a) == 1, (s.count(a), a[:80])
    s = s.replace(a, b)


rep("""        Direction along = face.getClockWise();
        double frac = face.getAxis() == Direction.Axis.Z ? at.x - pos.getX() : at.z - pos.getZ();
        int side = (frac < 0.5) == (along.getAxisDirection() == Direction.AxisDirection.POSITIVE) ? -1 : 1;
        for (BlockPos col : new BlockPos[]{pos, pos.relative(along, side)}) {
            for (int dy = -3; dy <= 3; dy++) {
                BlockPos p = col.above(dy);
                if (isWallWood(level.getBlockState(p)) && connected(level, pos, p)) {
                    cells.add(p);
                }
            }
        }
        return cells.isEmpty() ? null : new Plan(Kind.WALL, cells, face);
    }""", """        // the aimed column's wood, floor to ceiling; the straight run of columns along the face with the same span
        // (wood, or steel already up on this face); the panel of it the aimed column is in
        List<Integer> span = new ArrayList<>();
        for (int dy = -3; dy <= 3; dy++) {
            if (isWallWood(level.getBlockState(pos.above(dy))) && connected(level, pos, pos.above(dy))) {
                span.add(pos.getY() + dy);
            }
        }
        Direction plus = Direction.fromAxisAndDirection(face.getClockWise().getAxis(), Direction.AxisDirection.POSITIVE);
        int lo = 0, hi = 0;
        while (lo < 32 && inRun(level, pos.relative(plus, -(lo + 1)), span, face)) {
            lo++;
        }
        while (hi < 32 && inRun(level, pos.relative(plus, hi + 1), span, face)) {
            hi++;
        }
        if (lo + hi + 1 < 2) {
            lastFail = "message.m6s.reinforce.narrow";
            return null;
        }
        int[] panel = ReinforcedWallBlock.panelOf(lo + hi + 1, lo);
        for (int i = panel[0]; i <= panel[1]; i++) {
            BlockPos col = pos.relative(plus, i - lo);
            for (int y : span) {
                if (!isWallWood(level.getBlockState(col.atY(y)))) {
                    return null;                // part of it is steel already
                }
                cells.add(col.atY(y));
            }
        }
        return new Plan(Kind.WALL, cells, face);
    }

    /** a column of the same wall run: wood (or this face's steel) over the whole span */
    private static boolean inRun(ServerLevel level, BlockPos col, List<Integer> span, Direction face) {
        for (int y : span) {
            BlockState s = level.getBlockState(col.atY(y));
            boolean steel = s.getBlock() instanceof ReinforcedWallBlock && s.getValue(ReinforcedWallBlock.FACING) == face;
            if (!isWallWood(s) && !steel) {
                return false;
            }
        }
        return !span.isEmpty();
    }""")
rep("""        Plan plan = kit ? findBarricade(level, player) : findReinforcement(level, player);""",
    """        lastFail = null;
        Plan plan = kit ? findBarricade(level, player) : findReinforcement(level, player);""")
rep("""                String key = kit ? "message.m6s.barricade.no_opening" : "message.m6s.reinforce.no_wood";""",
    """                String key = kit ? "message.m6s.barricade.no_opening" : lastFail != null ? lastFail : "message.m6s.reinforce.no_wood";""")
rep("""    private static final double REACH = 3.5;""", """    private static final double REACH = 3.5;
    /** why the last search found nothing, when it is not the usual message */
    private static String lastFail;""")
# after the steel goes up, each cell takes its place in the panel from the steel round it
rep("""                        .setValue(ReinforcedWallBlock.SIDE, ReinforcedWallBlock.sideFor(plan.dir, plan.cells.contains(c.relative(left)),
                                plan.cells.contains(c.relative(left.getOpposite())))), 3);
            }""", """                        .setValue(ReinforcedWallBlock.SIDE, ReinforcedWallBlock.sideFor(plan.dir, plan.cells.contains(c.relative(left)),
                                plan.cells.contains(c.relative(left.getOpposite())))), 3);
            }
            for (BlockPos c : plan.cells) {
                BlockState st = level.getBlockState(c);
                if (st.getBlock() instanceof ReinforcedWallBlock rw) {
                    BlockState fixed = rw.shaped(st, level, c);
                    if (fixed != st) {
                        level.setBlock(c, fixed, 3);
                    }
                }
            }""")
open(J, "w", encoding="utf-8").write(s)
print("panels patched")
