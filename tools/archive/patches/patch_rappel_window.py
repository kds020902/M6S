"""One-off: hook on from inside at an open window, or from a ledge under the eaves, without aiming at the roof edge:
the rope goes up to the roof edge over that wall and the rappeller leans out over the sill or the rim (RappelSeat
LEAN_OUT) onto the wall outside."""
ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "rappel/Rappel.java", [
    ("""        attach(p, s.hang, s.at, s.fromRoof);
        return true;
    }""", """        attach(p, s.hang, s.at, s.fromRoof, s.over);
        return true;
    }"""),
    ("""    /**
     * Where a player could hook on right now (either side: the client asks it for the prompt): standing at an edge
     * looking out, that edge (whatever the crosshair finds further off); else the edge aimed at (from above only the
     * one at the feet); else the top of the wall faced.
     */
    public static Start find(Player p) {
        Start s = fromAbove(p);
        if (s == null) {""", """    /**
     * Where a player could hook on right now (either side: the client asks it for the prompt): inside at an open
     * window or out on a ledge under the eaves, looking out, the roof over that wall (leaning out); standing at an edge
     * looking out, that edge (whatever the crosshair finds further off); else the edge aimed at (from above only the
     * one at the feet); else the top of the wall faced.
     */
    public static Start find(Player p) {
        Start s = fromWindow(p);
        if (s == null) {
            s = fromAbove(p);
        }
        if (s == null) {"""),
    ("""    public record Start(Hang hang, RappelGeo.Held at, boolean fromRoof) {
    }""", """    /** a hook-on: the rope, where the rappeller hangs, and how they get there (over: leaning out over this sill or rim) */
    public record Start(Hang hang, RappelGeo.Held at, boolean fromRoof, Vec3 over) {
        Start(Hang hang, RappelGeo.Held at, boolean fromRoof) {
            this(hang, at, fromRoof, null);
        }
    }

    /** an edge's hang and the column outside it the rappeller starts over */
    private record Edge(Hang hang, Vec3 col) {
    }"""),
    ("""    private static Start onEdge(Player p, net.minecraft.world.level.Level level, BlockPos b, Direction out, boolean fromRoof) {
        if (free(level, b) || !free(level, b.above()) || !free(level, b.above(2)) || !free(level, b.above(3))) {
            return null;
        }""", """    private static Start onEdge(Player p, net.minecraft.world.level.Level level, BlockPos b, Direction out, boolean fromRoof) {
        Edge e = edgeAt(level, b, out);
        if (e == null) {
            return null;
        }
        Hang h = e.hang;
        // from the roof: over the edge, at the top; from below: pulled 1.5 off the ground, no higher than the top
        Vec3 from = fromRoof ? e.col.with(Direction.Axis.Y, h.topFeet()) : p.position().with(Direction.Axis.Y, Math.min(p.getY() + 1.5, h.topFeet()));
        RappelGeo.Held held = RappelGeo.hold(level, h, from, out.getStepX(), out.getStepZ());
        if (held == null || !RappelGeo.anchorable(level, h, held)) {
            return null;
        }
        if (!fromRoof && held.pos().subtract(p.position()).horizontalDistance() > 3.5) {
            return null;
        }
        if (!level.noCollision(p, p.getDimensions(p.getPose()).makeBoundingBox(held.pos()))) {
            return null;
        }
        return new Start(h, held, fromRoof);
    }

    /** The hang on edge block b, its outside toward `out` (see onEdge), or null. */
    private static Edge edgeAt(net.minecraft.world.level.Level level, BlockPos b, Direction out) {
        if (free(level, b) || !free(level, b.above()) || !free(level, b.above(2)) || !free(level, b.above(3))) {
            return null;
        }"""),
    ("""        } else {
            return null;
        }
        // from the roof: over the edge, at the top; from below: pulled 1.5 off the ground, no higher than the top
        Vec3 from = fromRoof ? col.with(Direction.Axis.Y, h.topFeet()) : p.position().with(Direction.Axis.Y, Math.min(p.getY() + 1.5, h.topFeet()));
        RappelGeo.Held held = RappelGeo.hold(level, h, from, out.getStepX(), out.getStepZ());
        if (held == null || !RappelGeo.anchorable(level, h, held)) {
            return null;
        }
        if (!fromRoof && held.pos().subtract(p.position()).horizontalDistance() > 3.5) {
            return null;
        }
        if (!level.noCollision(p, p.getDimensions(p.getPose()).makeBoundingBox(held.pos()))) {
            return null;
        }
        return new Start(h, held, fromRoof);
    }""", """        } else {
            return null;
        }
        return new Edge(h, col);
    }

    /** the height of the body in cell p over its floor (0 if none): a carpet is low, a sill is not */
    private static double height(net.minecraft.world.level.BlockGetter level, BlockPos p) {
        var s = level.getBlockState(p).getCollisionShape(level, p);
        return s.isEmpty() ? 0 : s.max(Direction.Axis.Y);
    }

    /**
     * Inside at an open window (on the floor before it, its inner face within 1.5, or standing in it on its sill), or
     * out on a ledge under the eaves at its rim, looking out (within 70 degrees of straight out; up or down doesn't
     * matter): the rope goes up to the roof edge over that wall, never the sill or the rim, and the rappeller leans out
     * over the sill or the rim onto the wall outside, off its outermost face, about at the opening's height.
     */
    private static Start fromWindow(Player p) {
        if (!p.onGround()) {
            return null;
        }
        net.minecraft.world.level.Level level = p.level();
        Vec3 look = Vec3.directionFromRotation(0, p.getYRot());
        BlockPos feet = p.blockPosition();
        List<Direction> ways = new ArrayList<>();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (d.getStepX() * look.x + d.getStepZ() * look.z >= 0.342) {     // cos 70
                ways.add(d);
            }
        }
        ways.sort(java.util.Comparator.comparingDouble(d -> -(d.getStepX() * look.x + d.getStepZ() * look.z)));
        for (Direction d : ways) {
            Start s = throughWindow(p, level, feet, d);
            if (s == null) {
                s = overLedge(p, level, feet, d);
            }
            if (s != null) {
                return s;
            }
        }
        return null;
    }

    /**
     * A window ahead toward d: its opening 2 open cells over a sill that stands above the floor inside (a doorway has
     * none), a lintel over it, the open air beyond (glass or a barricade in it shuts it); the player on the floor before
     * it or in it on the sill.
     */
    private static Start throughWindow(Player p, net.minecraft.world.level.Level level, BlockPos feet, Direction d) {
        for (int k = 0; k <= 2; k++) {
            BlockPos o = feet.relative(d, k);
            if (k > 0) {
                double face = d.getAxis() == Direction.Axis.X ? (d.getStepX() > 0 ? o.getX() : o.getX() + 1)
                        : (d.getStepZ() > 0 ? o.getZ() : o.getZ() + 1);
                double at = d.getAxis() == Direction.Axis.X ? p.getX() : p.getZ();
                if (Math.abs(face - at) > 1.5) {
                    return null;
                }
                if (k == 2 && (!free(level, feet.relative(d)) || !free(level, feet.relative(d).above()))) {
                    return null;
                }
            }
            int yo = k == 0 ? feet.getY() : feet.getY() + 1;
            BlockPos in = o.relative(d.getOpposite()), out = o.relative(d);
            if (!free(level, o.atY(yo)) || !free(level, o.atY(yo + 1)) || !spans(level, o.atY(yo - 1))
                    || free(level, o.atY(yo + 2)) && free(level, o.atY(yo + 3))
                    || height(level, in.atY(yo - 1)) > 0.2
                    || !free(level, out.atY(yo)) || !free(level, out.atY(yo + 1))) {
                continue;
            }
            BlockPos edge = roofOver(level, o, d, yo);
            Edge e = edge == null ? null : edgeAt(level, edge, d);
            if (e == null) {
                return null;
            }
            Hang h = e.hang;
            Vec3 near = Vec3.atBottomCenterOf(o.relative(d, 2)).with(Direction.Axis.Y, Math.min(yo - 0.3, h.topFeet()));
            RappelGeo.Held held = RappelGeo.hold(level, h, near, d.getStepX(), d.getStepZ());
            if (held == null || !RappelGeo.anchorable(level, h, held) || held.pos().distanceTo(Vec3.atCenterOf(o)) > 3
                    || !level.noCollision(p, p.getDimensions(p.getPose()).makeBoundingBox(held.pos()))) {
                return null;
            }
            return new Start(h, held, false, Vec3.atBottomCenterOf(o.atY(yo)).add(0, 0.05, 0));
        }
        return null;
    }

    /**
     * The roof edge over wall column o (outside toward d), from an opening at yo: the column's real top (4 free above)
     * within REACH_UP, or eaves sticking out over it near that top; null if anything outside juts out lower (a balcony,
     * a canopy) or there is no top.
     */
    private static BlockPos roofOver(net.minecraft.world.level.Level level, BlockPos o, Direction d, int yo) {
        BlockPos h = o.relative(d);
        for (int y = yo + 2; y <= yo + REACH_UP; y++) {
            BlockPos at = o.atY(y);
            if (free(level, at.below()) || !free(level, at) || !free(level, at.above()) || !free(level, at.above(2)) || !free(level, at.above(3))) {
                continue;
            }
            for (int yy = yo; yy <= y + 1; yy++) {
                BlockPos hy = h.atY(yy);
                if (!free(level, hy)) {
                    return yy >= y - 3 ? hy : null;
                }
            }
            return at.below();
        }
        return null;
    }

    /**
     * Out on a ledge with the eaves straight over it (a stepped wall), at its rim looking out: over the rim onto the
     * ledge's wall below it, the rope from the eaves (never the rim). Shutters or a rail at the rim don't stop it.
     */
    private static Start overLedge(Player p, net.minecraft.world.level.Level level, BlockPos feet, Direction d) {
        for (int k = 1; k <= 2; k++) {
            BlockPos c = feet.relative(d, k);
            if (spans(level, c) || spans(level, c.above())) {
                return null;
            }
            int drop = 0;
            while (drop < 3 && !spans(level, c.below(drop + 1))) {
                drop++;
            }
            if (drop < 3) {
                if (drop > 1) {
                    return null;
                }
                continue;
            }
            BlockPos col = c.relative(d.getOpposite());
            BlockPos rim = spans(level, col.atY(feet.getY())) ? col.atY(feet.getY()) : col.atY(feet.getY() - 1);
            if (!spans(level, rim)) {
                return null;
            }
            for (int y = rim.getY() + 3; y <= rim.getY() + 8; y++) {
                BlockPos eave = col.atY(y);
                if (free(level, eave)) {
                    continue;
                }
                Edge e = edgeAt(level, eave, d);
                if (e == null || !e.hang.ledge() || e.hang.refY() != rim.getY() - 1) {
                    return null;
                }
                Hang h = e.hang;
                double rimTop = rim.getY() + height(level, rim);
                Vec3 near = Vec3.atBottomCenterOf(col.relative(d, 2)).with(Direction.Axis.Y, Math.min(rimTop - 1.6, h.topFeet()));
                RappelGeo.Held held = RappelGeo.hold(level, h, near, d.getStepX(), d.getStepZ());
                if (held == null || !RappelGeo.anchorable(level, h, held)
                        || !level.noCollision(p, p.getDimensions(p.getPose()).makeBoundingBox(held.pos()))) {
                    return null;
                }
                Vec3 over = Vec3.atBottomCenterOf(col).add(Vec3.atLowerCornerOf(d.getNormal()).scale(0.45)).with(Direction.Axis.Y, rimTop + 0.1);
                return new Start(h, held, false, over);
            }
            return null;
        }
        return null;
    }"""),
    ("""    private static void attach(ServerPlayer p, Hang h, RappelGeo.Held at, boolean fromRoof) {""",
     """    private static void attach(ServerPlayer p, Hang h, RappelGeo.Held at, boolean fromRoof, Vec3 over) {"""),
    ("""        RappelSeat seat = RappelSeat.of(Siege.RAPPEL_SEAT.get(), level, fromRoof ? RappelSeat.START_ABOVE : RappelSeat.START_BELOW,
                at.out(), p.position(), pos, fromRoof ? edge : anchor);""",
     """        // leaning out of a window or over a ledge's rim: from where they stand, over the sill or rim, onto the wall
        RappelSeat seat = over != null ? RappelSeat.of(Siege.RAPPEL_SEAT.get(), level, RappelSeat.LEAN_OUT, at.out(), p.position(), over, pos)
                : RappelSeat.of(Siege.RAPPEL_SEAT.get(), level, fromRoof ? RappelSeat.START_ABOVE : RappelSeat.START_BELOW,
                at.out(), p.position(), pos, fromRoof ? edge : anchor);"""),
    ("""        if (fromRoof) {
            seat.onBreak = null;
            p.connection.teleport(p.getX(), p.getY(), p.getZ(), yaw, 20);
        } else {""", """        if (over != null) {
            level.playSound(null, over.x, over.y, over.z, SoundEvents.WOOL_STEP, SoundSource.PLAYERS, 1f, 0.9f);   // over the sill
        } else if (fromRoof) {
            seat.onBreak = null;
            p.connection.teleport(p.getX(), p.getY(), p.getZ(), yaw, 20);
        } else {"""),
])

patch(J + "rappel/RappelSeat.java", [
    (""" * and the pull up off the ground (18); the climb at the top, pulled up to the edge and over onto the roof (14).""",
     """ * and the pull up off the ground (18); the climb at the top, pulled up to the edge and over onto the roof (14);
 * leaning out of a window or over a ledge's rim, up onto the sill, out over it and down onto the wall (14)."""),
    ("""    public static final int CRASH = 0, BOUNCE = 1, START_ABOVE = 2, START_BELOW = 3, CLIMB = 4;
    public static final int CRASH_TICKS = 18, BOUNCE_TICKS = 21, ABOVE_TICKS = 16, BELOW_TICKS = 18, CLIMB_TICKS = 14;""",
     """    public static final int CRASH = 0, BOUNCE = 1, START_ABOVE = 2, START_BELOW = 3, CLIMB = 4, LEAN_OUT = 5;
    public static final int CRASH_TICKS = 18, BOUNCE_TICKS = 21, ABOVE_TICKS = 16, BELOW_TICKS = 18, CLIMB_TICKS = 14, LEAN_TICKS = 14;
    /** leaning out: on the sill (or the rim) by this tick, then out over it and down onto the wall, turning to face it */
    public static final int OVER = 5;"""),
    ("""            case START_BELOW -> BELOW_TICKS;
            default -> CLIMB_TICKS;
        };
    }""", """            case START_BELOW -> BELOW_TICKS;
            case LEAN_OUT -> LEAN_TICKS;
            default -> CLIMB_TICKS;
        };
    }

    /** the wall's outward normal */
    public Vec3 outNormal() {
        return Vec3.atLowerCornerOf(Direction.from3DDataValue(entityData.get(OUT)).getNormal());
    }"""),
    ("""            case START_BELOW -> {        // FROM on the ground, ENTRY the hanging spot 1.5 up (LAND is the grapple's tie)
                if (k < CAUGHT) {
                    return from;
                }
                return from.lerp(entry, easeInOut((k - CAUGHT) / (BELOW_TICKS - CAUGHT)));
            }""", """            case START_BELOW -> {        // FROM on the ground, ENTRY the hanging spot 1.5 up (LAND is the grapple's tie)
                if (k < CAUGHT) {
                    return from;
                }
                return from.lerp(entry, easeInOut((k - CAUGHT) / (BELOW_TICKS - CAUGHT)));
            }
            case LEAN_OUT -> {           // FROM where they stand, ENTRY on the sill or the rim, LAND the hanging spot
                if (k < OVER) {
                    Vec3 up = from.lerp(entry, easeInOut(k / OVER));
                    return up.add(0, 0.15 * Math.sin(Math.PI * k / OVER), 0);
                }
                float u = (k - OVER) / (LEAN_TICKS - OVER);
                return bezier(entry, entry.add(n.scale(0.9)).add(0, 0.15, 0), land, easeOut(u));
            }"""),
    ("""            case CLIMB -> {             // over the edge chest first, a leg swung up
                return k < PULLED ? 5 * k / PULLED : -40 * (float) Math.sin(Math.PI * (k - PULLED) / (CLIMB_TICKS - PULLED));
            }
            default -> {
            }
        }
        if (k < PUSHED) {
            return 25 * k / PUSHED;
        }""", """            case CLIMB -> {             // over the edge chest first, a leg swung up
                return k < PULLED ? 5 * k / PULLED : -40 * (float) Math.sin(Math.PI * (k - PULLED) / (CLIMB_TICKS - PULLED));
            }
            case LEAN_OUT -> {          // stooping onto the sill, pitching out head first, then upright on the rope
                return k < OVER ? -12 * k / OVER : -12 - 28 * (float) Math.sin(Math.PI * Math.min(1, (k - OVER) / (LEAN_TICKS - OVER) * 1.4f))
                        * (1 - (k - OVER) / (LEAN_TICKS - OVER)) + 12 * (k - OVER) / (LEAN_TICKS - OVER);
            }
            default -> {
            }
        }
        if (k < PUSHED) {
            return 25 * k / PUSHED;
        }"""),
    ("""            case CLIMB -> {             // up at the edge, then forward over it
                return k < PULLED ? -15 * k / PULLED : -15 + 40 * (float) Math.sin(Math.PI * 0.5 * (k - PULLED) / (CLIMB_TICKS - PULLED))
                        * (1 - 0.6f * (k - PULLED) / (CLIMB_TICKS - PULLED));
            }""", """            case CLIMB -> {             // up at the edge, then forward over it
                return k < PULLED ? -15 * k / PULLED : -15 + 40 * (float) Math.sin(Math.PI * 0.5 * (k - PULLED) / (CLIMB_TICKS - PULLED))
                        * (1 - 0.6f * (k - PULLED) / (CLIMB_TICKS - PULLED));
            }
            case LEAN_OUT -> {          // looking down over the sill as you go out, then level on the rope
                return k < OVER ? 14 * easeOut(k / OVER) : 14 + 10 * (float) Math.sin(Math.PI * (k - OVER) / (LEAN_TICKS - OVER))
                        - 6 * (k - OVER) / (LEAN_TICKS - OVER);
            }"""),
])

patch(J + "client/RappelClient.java", [
    ("""    private static boolean onSeat;
    private static int seatKind;""", """    private static boolean onSeat;
    private static int seatKind;
    /** leaning out of a window: the way the player faced as it began (they turn from it to face the wall) */
    private static float leanYaw;"""),
    ("""        if (p.getVehicle() instanceof RappelSeat seat) {
            if (!onSeat) {
                mc.gui.setOverlayMessage(Component.empty(), false);   // not "press shift to dismount"
            }
            onSeat = true;
            seatKind = seat.kind();
            return;
        }""", """        if (p.getVehicle() instanceof RappelSeat seat) {
            if (!onSeat) {
                mc.gui.setOverlayMessage(Component.empty(), false);   // not "press shift to dismount"
                leanYaw = p.getYRot();
            }
            onSeat = true;
            seatKind = seat.kind();
            if (seatKind == RappelSeat.LEAN_OUT) {      // out over the sill, turning round to face the wall
                float u = Mth.clamp((seat.tickCount - RappelSeat.OVER) / (float) (RappelSeat.LEAN_TICKS - RappelSeat.OVER), 0, 1);
                Vec3 n = seat.outNormal();
                float wall = (float) Math.toDegrees(Math.atan2(n.x, -n.z));
                float yaw = Mth.rotLerp(u * u * (3 - 2 * u), leanYaw, wall);
                p.yRotO = p.getYRot();
                p.setYRot(yaw);
                p.setYHeadRot(yaw);
            }
            return;
        }"""),
])
print("window hook patched")
