"""One-off: the rappel's start (over the roof edge / the grapple thrown up and the pull up) and end (the climb over)
as seat motions, server side; any hurt cuts a motion short to its end."""
p = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/rappel/Rappel.java"
s = open(p, encoding="utf-8").read()


def rep(a, b):
    global s
    assert s.count(a) == 1, (s.count(a), a[:80])
    s = s.replace(a, b)


rep("""        attach(p, s.hang, s.at);""", """        attach(p, s.hang, s.at, s.fromRoof);""")
rep("""    public record Start(Hang hang, RappelGeo.Held at) {""", """    public record Start(Hang hang, RappelGeo.Held at, boolean fromRoof) {""")
rep("""        Vec3 from = fromRoof ? col.with(Direction.Axis.Y, h.topFeet()) : p.position().with(Direction.Axis.Y, Math.min(p.getY() + 0.6, h.topFeet()));""",
    """        // from the roof: over the edge, at the top; from below: pulled 1.5 off the ground, no higher than the top
        Vec3 from = fromRoof ? col.with(Direction.Axis.Y, h.topFeet()) : p.position().with(Direction.Axis.Y, Math.min(p.getY() + 1.5, h.topFeet()));""")
rep("""        return new Start(h, held);""", """        return new Start(h, held, fromRoof);""")
rep("""    private static void attach(ServerPlayer p, Hang h, RappelGeo.Held at) {""", """    private static void attach(ServerPlayer p, Hang h, RappelGeo.Held at, boolean fromRoof) {""")
rep("""        Vec3 pos = at.pos();
        p.connection.teleport(pos.x, pos.y, pos.z, p.getYRot(), p.getXRot());
        ServerLevel level = p.serverLevel();
        Vec3 anchor = at.anchor(h);""", """        Vec3 pos = at.pos();
        ServerLevel level = p.serverLevel();
        Vec3 anchor = at.anchor(h);
        // the start: from the roof, back to the drop and over the edge onto the wall; from below, the grapple goes up
        // to the edge and the rope pulls the player off the ground
        Vec3 n = at.normal();
        Vec3 edge = anchor.subtract(n.scale(0.35 + h.lip())).with(Direction.Axis.Y, p.getY());
        float yaw = (float) Math.toDegrees(Math.atan2(n.x, -n.z));   // facing the wall
        RappelSeat seat = RappelSeat.of(Siege.RAPPEL_SEAT.get(), level, fromRoof ? RappelSeat.START_ABOVE : RappelSeat.START_BELOW,
                at.out(), p.position(), pos, fromRoof ? edge : anchor);
        seat.onDone = () -> {
            p.stopRiding();
            seat.discard();
            if (SERVER.containsKey(p.getUUID())) {
                p.connection.teleport(pos.x, pos.y, pos.z, p.getYRot(), p.getXRot());
            }
        };
        if (fromRoof) {
            seat.onBreak = null;
            p.connection.teleport(p.getX(), p.getY(), p.getZ(), yaw, 20);
        } else {
            level.playSound(null, p.getX(), p.getY() + 1.5, p.getZ(), SoundEvents.FISHING_BOBBER_THROW, SoundSource.PLAYERS, 1f, 0.7f);
            seat.onCaught = () -> level.playSound(null, anchor.x, anchor.y, anchor.z, SoundEvents.CHAIN_HIT, SoundSource.PLAYERS, 1f, 1.3f);
        }
        level.addFreshEntity(seat);
        p.startRiding(seat, true);""")
rep("""        detach(p, Vec3.ZERO, false);
        p.connection.teleport(best.x, best.y, best.z, p.getYRot(), p.getXRot());
        level.playSound(null, best.x, best.y, best.z, SoundEvents.ARMOR_EQUIP_GENERIC, SoundSource.PLAYERS, 1f, 1f);
        return true;
    }""", """        // the climb over: pulled up to the edge, a leg over, standing on the roof
        Vec3 land = best;
        Vec3 over = new Vec3((p.getX() + land.x) / 2, h.edgeTop(), (p.getZ() + land.z) / 2);
        RappelSeat seat = RappelSeat.of(Siege.RAPPEL_SEAT.get(), level, RappelSeat.CLIMB, held.out(), p.position(), over, land);
        seat.onDone = () -> {
            p.stopRiding();
            seat.discard();
            detach(p, Vec3.ZERO, false);
            p.connection.teleport(land.x, land.y, land.z, p.getYRot(), p.getXRot());
            level.playSound(null, land.x, land.y, land.z, SoundEvents.ARMOR_EQUIP_GENERIC, SoundSource.PLAYERS, 1f, 1f);
        };
        level.addFreshEntity(seat);
        p.startRiding(seat, true);
        level.playSound(null, p.getX(), p.getY() + 1.5, p.getZ(), SoundEvents.LADDER_STEP, SoundSource.PLAYERS, 1f, 0.8f);
        return true;
    }

    /** a hit cuts any rope motion short to its end (the window breaks if it was going to, the start or climb completes) */
    @SubscribeEvent
    public static void onHurt(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && p.getVehicle() instanceof RappelSeat seat) {
            seat.finish();
        }
    }""")
open(p, "w", encoding="utf-8").write(s)

p = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/rappel/RappelSeat.java"
s = open(p, encoding="utf-8").read()
rep("""    Runnable onBreak;
    Runnable onDone;
    boolean broke;""", """    Runnable onBreak;
    Runnable onDone;
    Runnable onCaught;
    boolean broke;""")
rep("""            if (!broke && onBreak != null && tickCount >= CONTACT) {
                broke = true;
                onBreak.run();
            }""", """            if (!broke && onBreak != null && tickCount >= CONTACT) {
                broke = true;
                onBreak.run();
            }
            if (onCaught != null && tickCount >= CAUGHT) {
                Runnable c = onCaught;
                onCaught = null;
                c.run();
            }""")
rep("""    /** the client works the path out itself; the server's moves are not waited for */""", """    /** straight to the end (a hit): what the move does at its contact and at its end, now */
    void finish() {
        if (!broke && onBreak != null) {
            broke = true;
            onBreak.run();
        }
        if (onDone != null) {
            Runnable done = onDone;
            onDone = null;
            done.run();
        }
    }

    /** the client works the path out itself; the server's moves are not waited for */""")
s = s.replace(" + 0 * k;", ";")
open(p, "w", encoding="utf-8").write(s)
print("motions patched")
