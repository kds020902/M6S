"""One-off: the rappel also hangs under eaves that stick out over the wall (no skin layer any more): held off the
wall itself, the head stops under the eaves, the rope tied at the eaves' edge."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"
p = J + "rappel/Rappel.java"
s = open(p, encoding="utf-8").read()
a = s.index("    /** standing on a roof or ledge looking out: the first column ahead")
b = s.index("    private static void attach(")
NEW = '''    /** the bottom of the overhang in cell p (an eave's slab, a beam) */
    private static double under(ServerLevel level, BlockPos p) {
        return p.getY() + level.getBlockState(p).getCollisionShape(level, p).min(Direction.Axis.Y);
    }

    /** standing on a roof or ledge looking out: the first column ahead (1-2 out) with a drop of 3+ under the feet */
    private static Start fromAbove(ServerPlayer p) {
        if (!p.onGround()) {
            return null;
        }
        ServerLevel level = p.serverLevel();
        Direction f = p.getDirection();
        BlockPos feet = p.blockPosition();
        for (int k = 1; k <= 2; k++) {
            BlockPos c = feet.relative(f, k);
            if (!free(level, c) || !free(level, c.above())) {
                return null;
            }
            int drop = 0;
            while (drop < 3 && free(level, c.below(drop + 1))) {
                drop++;
            }
            if (drop < 3) {
                if (drop > 1) {
                    return null;
                }
                continue;          // a lower lip (eaves, a ledge): the drop may be one further out
            }
            BlockPos e = c.relative(f.getOpposite());   // the edge
            int top = -1;
            for (int y = feet.getY() - 1; y >= feet.getY() - 3; y--) {
                if (!free(level, e.atY(y))) {
                    top = y + 1;
                    break;
                }
            }
            if (top < 0) {
                return null;
            }
            if (!free(level, e.atY(top - 2))) {        // the wall runs straight down from the edge
                return start(p, level, e, c, f, top, top - 1.5, 0, p.position());
            }
            BlockPos wall = e.relative(f.getOpposite());
            if (free(level, wall.atY(top - 2))) {
                return null;       // nothing to hang against
            }
            return start(p, level, wall, e, f, top, under(level, e.atY(top - 1)) - 1.82, 1, p.position());   // under the eaves
        }
        return null;
    }

    /**
     * Facing an outer wall: its column's first open top (solid, 3 free above) 2-12 over the feet. The rope goes up
     * the column outside the wall; eaves sticking out over it near the top are where it is tied (the head stops
     * under them), anything lower in the way (a balcony, an upper floor sticking out) means no rappel here.
     */
    private static Start fromBelow(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 eye = p.getEyePosition();
        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(3)), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, p));
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getDirection().getAxis().isHorizontal()) {
            return null;
        }
        Direction out = hit.getDirection();
        BlockPos w = hit.getBlockPos();
        BlockPos h = w.relative(out);
        int feet = p.blockPosition().getY();
        for (int y = Math.max(feet + 2, w.getY() + 1); y <= feet + REACH_UP; y++) {
            BlockPos at = w.atY(y);
            if (free(level, at.below()) || !free(level, at) || !free(level, at.above()) || !free(level, at.above(2))) {
                continue;
            }
            for (int yy = feet; yy <= y + 1; yy++) {
                BlockPos hy = h.atY(yy);
                if (free(level, hy)) {
                    continue;
                }
                if (yy >= y - 3 && yy >= feet + 2 && free(level, hy.above()) && free(level, hy.above(2))) {
                    return start(p, level, w, h, out, yy + 1, under(level, hy) - 1.82, 1, p.position());
                }
                return null;
            }
            return start(p, level, w, h, out, y, y - 1.5, 0, p.position());
        }
        return null;
    }

    /**
     * The hang in front of `wall` (its face `out`) in the column `hang`, the roof edge's surface at `top` (`lip` 1:
     * the edge is the eaves over the hanging column), the feet no higher than topFeet; starting from `from`. It
     * reaches sideways as far as the edge runs on and there is room to hang at the top.
     */
    private static Start start(ServerPlayer p, ServerLevel level, BlockPos wall, BlockPos hang, Direction out, int top, double topFeet,
                               int lip, Vec3 from) {
        Direction a = out.getClockWise();
        Direction.Axis ua = a.getAxis();
        BlockPos edge = lip == 0 ? wall : hang;
        int o = along(wall.relative(out), out.getAxis());
        double plane = out.getAxisDirection() == Direction.AxisDirection.POSITIVE ? o : o + 1;
        double line = plane + Hang.OFF * out.getAxisDirection().getStep();
        int u0 = along(edge, ua), lo = u0, hi = u0;
        for (int side : new int[]{1, -1}) {
            for (int i = 1; i <= SPAN; i++) {
                BlockPos ei = edge.relative(a, side * i);
                Vec3 at = new Vec3(0, topFeet, 0).with(out.getAxis(), line).with(ua, along(ei, ua) + 0.5);
                if (free(level, ei.atY(top - 1)) || !level.noCollision(p, p.getDimensions(p.getPose()).makeBoundingBox(at))) {
                    break;
                }
                lo = Math.min(lo, along(ei, ua));
                hi = Math.max(hi, along(ei, ua));
            }
        }
        Hang h = new Hang(out, plane, lo, hi, top, topFeet, lip, false);
        Vec3 at = h.clamp(from);
        if (!level.noCollision(p, p.getDimensions(p.getPose()).makeBoundingBox(at))) {
            return null;
        }
        return new Start(h, at);
    }

'''
s = s[:a] + NEW + s[b:]
for old, new in (('''        Vec3 anchor = anchor(h, at);''', '''        Vec3 anchor = h.anchor(at);'''),
                 ('''    /** where the rope is tied: on the edge straight above the player */
    public static Vec3 anchor(Hang h, Vec3 player) {
        return player.with(h.out().getAxis(), h.plane()).with(Direction.Axis.Y, h.edgeTop());
    }

''', '')):
    assert s.count(old) == 1, old[:60]
    s = s.replace(old, new)
open(p, "w", encoding="utf-8").write(s)

p = J + "client/RappelClient.java"
s = open(p, encoding="utf-8").read()
old = "Vec3 hook = Rappel.anchor(h, body).add(out.scale(0.08)).add(0, 0.04, 0);"
assert s.count(old) == 1
s = s.replace(old, "Vec3 hook = h.anchor(body).add(out.scale(0.08)).add(0, 0.04, 0);")
open(p, "w", encoding="utf-8").write(s)
print("overhang patched")
