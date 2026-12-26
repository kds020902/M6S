package com.portvalkyrie.m6s.rappel;

import com.portvalkyrie.m6s.Anim;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * R6's rappel window entry, as an invisible seat the rappeller rides (so the legs go forward, feet first) along a
 * fixed path both sides work out from the same points: push off the wall, swing back in feet first through the
 * window (the glass bursts just before the feet get there, at CONTACT) and land inside in a crouch, 18 ticks (0.9 s);
 * or, at a barricade that still holds, the same push off and swing in, then at CONTACT a rebound off it like off a
 * slime block, out and springing back onto the rope, 21 ticks. The rope's start and end ride it too: from the roof,
 * back to the drop, over the edge and down onto the wall (16 ticks); from below, the grapple thrown up to the edge
 * and the pull up off the ground (18); the climb at the top, pulled up to the edge and over onto the roof (14);
 * leaning out of a window or over a ledge's rim, up onto the sill, out over it and down onto the wall (14).
 * R6's rappel breach: a bounce whose barricade is blown before the contact (a breach charge on it, set off from the
 * rope) turns into BREACH_IN, the same swing up to the contact and then on in through the opening and down inside.
 * Off the rope too: R6's vault through a window or a broken-through barricade (siege/Vault), VAULT, 12 ticks: the
 * hands on the frame by VAULT_HANDS (what is left of the barricade breaks), the legs over it by VAULT_OVER, down on
 * the far side.
 * The server's seat is the truth: it breaks the window and lets the player off (onBreak / onDone).
 */
public class RappelSeat extends Entity {
    public static final int CRASH = 0, BOUNCE = 1, START_ABOVE = 2, START_BELOW = 3, CLIMB = 4, LEAN_OUT = 5, BREACH_IN = 6, VAULT = 7;
    public static final int VAULT_TICKS = 12, VAULT_HANDS = 3, VAULT_OVER = 7;
    public static final int CRASH_TICKS = 21, BOUNCE_TICKS = 21, ABOVE_TICKS = 16, BELOW_TICKS = 18, CLIMB_TICKS = 14, LEAN_TICKS = 14;
    /** leaning out: on the sill (or the rim) by this tick, then out over it and down onto the wall, turning to face it */
    public static final int OVER = 5;
    /** from the roof: at the edge (back to the drop) by this tick, then over and down onto the wall */
    public static final int AT_EDGE = 5;
    /** from below: the grapple is in the air until this tick, then it catches and the rope pulls the player up */
    public static final int CAUGHT = 6;
    /** the climb: hands on the edge and pulled up by this tick, then a leg over and onto the roof */
    public static final int PULLED = 6;
    /** the shared motion, in ticks: push off until PUSHED, swing in until CONTACT (the glass bursts, or the barricade is hit) */
    public static final int PUSHED = 6, CONTACT = 12;
    /**
     * a crash runs a little longer, to m6s:rappel_entry (its swing out 0.05-0.4 s, its crash in at 0.80 s): pushed off
     * by CRASH_PUSHED, the glass bursts at CRASH_CONTACT, the feet in the opening at THROUGH (0.80 s), landed at CRASH_TICKS
     */
    private static final int CRASH_PUSHED = 8, CRASH_CONTACT = 15, THROUGH = 16;

    private int pushed() {
        return kind() == CRASH ? CRASH_PUSHED : PUSHED;
    }

    private int contact() {
        return kind() == CRASH ? CRASH_CONTACT : kind() == VAULT ? VAULT_HANDS : CONTACT;
    }

    /** a swing at a window (in through it, off its barricade, or in after blowing it), not a start or end of the rope */
    public boolean swing() {
        int k = kind();
        return k == CRASH || k == BOUNCE || k == BREACH_IN;
    }

    /** going in through the window: a crash, or a bounce whose barricade was blown in time */
    public boolean entering() {
        return kind() == CRASH || kind() == BREACH_IN;
    }

    /** 0..1 of the move when the feet go through the opening (the rope is let go) */
    public float through() {
        return kind() == CRASH ? 0.72f : (CONTACT + 1) / (float) BOUNCE_TICKS;
    }
    private static final EntityDataAccessor<Integer> KIND = SynchedEntityData.defineId(RappelSeat.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> OUT = SynchedEntityData.defineId(RappelSeat.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Vector3f> FROM = SynchedEntityData.defineId(RappelSeat.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Vector3f> ENTRY = SynchedEntityData.defineId(RappelSeat.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Vector3f> LAND = SynchedEntityData.defineId(RappelSeat.class, EntityDataSerializers.VECTOR3);
    /** START_ABOVE: the rappeller goes over the edge head first and ends upside down (R6, from a roof) */
    private static final EntityDataAccessor<Boolean> FLIP = SynchedEntityData.defineId(RappelSeat.class, EntityDataSerializers.BOOLEAN);
    /** server: what to break, and who rides */
    Runnable onBreak;
    Runnable onDone;
    Runnable onCaught;
    boolean broke;
    /** server, a bounce: whether its barricade still holds; when it stops before the contact, these take over */
    java.util.function.BooleanSupplier barred;
    Runnable inBreak;
    Runnable inDone;

    /** server: what the move does at its contact (VAULT: the hands on the frame) and at its end */
    public void onBreak(Runnable r) {
        onBreak = r;
    }

    public void onDone(Runnable r) {
        onDone = r;
    }

    public RappelSeat(EntityType<?> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
        setInvisible(true);
    }

    /** a seat taking a rider from `from` (feet, on the rope) to `entry` (feet, in the window opening) and on to `land` */
    public static RappelSeat of(EntityType<?> type, Level level, int kind, Direction out, Vec3 from, Vec3 entry, Vec3 land) {
        RappelSeat s = new RappelSeat(type, level);
        s.entityData.set(KIND, kind);
        s.entityData.set(OUT, out.get3DDataValue());
        s.entityData.set(FROM, from.toVector3f());
        s.entityData.set(ENTRY, entry.toVector3f());
        s.entityData.set(LAND, land.toVector3f());
        Vec3 p = s.feet(0);
        s.setPos(p.x, p.y + 0.35, p.z);
        return s;
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(KIND, CRASH);
        entityData.define(OUT, Direction.NORTH.get3DDataValue());
        entityData.define(FROM, new Vector3f());
        entityData.define(ENTRY, new Vector3f());
        entityData.define(LAND, new Vector3f());
        entityData.define(FLIP, false);
    }

    /** going over the edge to hang upside down (set before it is added) */
    public void setFlip(boolean flip) {
        entityData.set(FLIP, flip);
    }

    public boolean flipping() {
        return entityData.get(FLIP) && kind() == START_ABOVE;
    }

    /** turned over this far by now (degrees about the way it faces): 0 on the roof, 180 upside down on the rope */
    public float flipRoll(float partial) {
        if (!flipping()) {
            return 0;
        }
        float k = Mth.clamp(tickCount + partial, 0, ABOVE_TICKS);
        return 180 * Anim.easeInOut(Mth.clamp((k - AT_EDGE) / (ABOVE_TICKS - AT_EDGE), 0, 1));
    }

    public int kind() {
        return entityData.get(KIND);
    }

    public int duration() {
        return switch (kind()) {
            case CRASH -> CRASH_TICKS;
            case BOUNCE, BREACH_IN -> BOUNCE_TICKS;
            case START_ABOVE -> ABOVE_TICKS;
            case START_BELOW -> BELOW_TICKS;
            case LEAN_OUT -> LEAN_TICKS;
            case VAULT -> VAULT_TICKS;
            default -> CLIMB_TICKS;
        };
    }

    /** the wall's outward normal */
    public Vec3 outNormal() {
        return Vec3.atLowerCornerOf(Direction.from3DDataValue(entityData.get(OUT)).getNormal());
    }

    /** the rope's tie on the edge (START_BELOW: where the thrown grapple flies to) */
    public Vec3 target() {
        return new Vec3(entityData.get(LAND));
    }

    /** the start and end motions: FROM where they stand, ENTRY the next point, LAND the end (see each kind) */
    // 처마 밖으로 나간 뒤 높이를 바꾸고 벽이나 지붕으로 이동
    private static Vec3 rim(Vec3 roof, Vec3 outside, Vec3 hang, float tick, float end) {
        Vec3 high = outside.with(Direction.Axis.Y, Math.max(roof.y, outside.y));
        Vec3 low = outside.with(Direction.Axis.Y, hang.y);
        Vec3 lift = roof.with(Direction.Axis.Y, high.y);
        if (tick < 2) return roof.lerp(lift, Anim.easeInOut(tick / 2));
        if (tick < 5) return lift.lerp(high, Anim.easeInOut((tick - 2) / 3));
        if (tick < 10) return high.lerp(low, Anim.easeInOut((tick - 5) / 5));
        return low.lerp(hang, Anim.easeInOut((tick - 10) / (end - 10)));
    }

    static Vec3 move(int kind, float k, Vec3 from, Vec3 entry, Vec3 land, Vec3 n) {
        switch (kind) {
            case START_ABOVE -> {
                return rim(from, land, entry, k, ABOVE_TICKS);
            }
            case CLIMB -> {
                return rim(land, entry, from, CLIMB_TICKS - k, CLIMB_TICKS);
            }
            case START_BELOW -> {        // FROM on the ground, ENTRY the hanging spot 1.5 up (LAND is the grapple's tie)
                if (k < CAUGHT) {
                    return from;
                }
                return from.lerp(entry, Anim.easeInOut((k - CAUGHT) / (BELOW_TICKS - CAUGHT)));
            }
            case LEAN_OUT -> {
                // 창턱 위로 먼저 올라가고 벽 바깥에서 내려감
                Vec3 lift = from.with(Direction.Axis.Y, entry.y);
                Vec3 beyond = land.with(Direction.Axis.Y, entry.y);
                if (k < 3) return from.lerp(lift, Anim.easeInOut(k / 3));
                if (k < OVER) return lift.lerp(entry, Anim.easeInOut((k - 3) / (OVER - 3)));
                if (k < 10) return entry.lerp(beyond, Anim.easeInOut((k - OVER) / (10 - OVER)));
                return beyond.lerp(land, Anim.easeInOut((k - 10) / (LEAN_TICKS - 10)));
            }
            case VAULT -> {              // FROM where they stand, ENTRY the feet with the hips just over the frame, LAND beyond
                if (k < VAULT_OVER) {
                    float u = k / VAULT_OVER;
                    Vec3 h = from.lerp(entry, Anim.easeInOut(u));
                    return h.with(Direction.Axis.Y, Mth.lerp(Anim.easeOut(u), from.y, entry.y) + 0.12 * Math.sin(Math.PI * u));
                }
                float u = (k - VAULT_OVER) / (VAULT_TICKS - VAULT_OVER);
                Vec3 h = entry.lerp(land, Anim.easeOut(u));
                return h.with(Direction.Axis.Y, Mth.lerp(u * u, entry.y, land.y));
            }
            default -> throw new IllegalArgumentException("seat kind " + kind);
        }
    }

    /** 0..1 through the move */
    public float progress(float partial) {
        return Mth.clamp((tickCount + partial) / duration(), 0, 1);
    }

    private static Vec3 bezier(Vec3 a, Vec3 c, Vec3 b, double t) {
        double u = 1 - t;
        return a.scale(u * u).add(c.scale(2 * u * t)).add(b.scale(t * t));
    }

    /**
     * Where the rider's feet are at `ticks` into the move. Both kinds share the push off (to 1.4 out, a little up) and
     * the swing back in feet first; a crash goes on through the window opening and drops to the landing, a bounce
     * meets the barricade at CONTACT and springs back off it onto the rope.
     */
    public Vec3 feet(float ticks) {
        Vec3 from = new Vec3(entityData.get(FROM)), entry = new Vec3(entityData.get(ENTRY)), land = new Vec3(entityData.get(LAND));
        Vec3 n = Vec3.atLowerCornerOf(Direction.from3DDataValue(entityData.get(OUT)).getNormal());
        if (!swing()) {
            return move(kind(), Mth.clamp(ticks, 0, duration()), from, entry, land, n);
        }
        Vec3 out = from.add(n.scale(1.4)).add(0, 0.35, 0);
        boolean crash = kind() == CRASH;
        Vec3 hit = crash ? entry : entry.add(n.scale(0.35));       // the barricade's face, just outside the window
        float k0 = Mth.clamp(ticks, 0, duration());
        int pushed = pushed();
        if (k0 < pushed) {
            return from.lerp(out, Anim.easeOut(k0 / pushed));
        }
        int swingEnd = crash ? THROUGH : CONTACT;
        if (k0 < swingEnd) {
            float k = (k0 - pushed) / (swingEnd - pushed);
            Vec3 low = out.add(hit).scale(0.5).add(0, -0.55, 0);
            return bezier(out, low, hit, k * k);
        }
        if (crash) {
            float k = (k0 - THROUGH) / (CRASH_TICKS - THROUGH);
            Vec3 h = entry.lerp(land, Anim.easeOut(k));
            return new Vec3(h.x, Mth.lerp(k * k, entry.y, land.y), h.z);
        }
        if (kind() == BREACH_IN) {   // the boards blew mid-swing: on in through the opening and down inside
            float k = (k0 - CONTACT) / (BOUNCE_TICKS - CONTACT);
            Vec3 h = hit.lerp(land, Anim.easeOut(k));
            return new Vec3(h.x, Mth.lerp(k * k, hit.y, land.y), h.z);
        }
        // the rebound: fast out to 0.7 past the rope's line, then a damped spring back onto it (a small overshoot)
        float tau = (k0 - CONTACT) / (BOUNCE_TICKS - CONTACT);
        double d0 = hit.subtract(from).dot(n);
        double d;
        if (tau < 0.3f) {
            d = Mth.lerp(Anim.easeOut(tau / 0.3f), d0, 0.7);
        } else {
            double u = (tau - 0.3) / 0.7;
            d = 0.7 * (1 - u) * (1 - u) * Math.cos(2.2 * Math.PI * u);
        }
        Vec3 side = hit.subtract(n.scale(hit.subtract(from).dot(n))).lerp(from, Anim.easeOut(Math.min(1, tau * 1.6f)));
        double y = Mth.lerp(Anim.easeOut(Math.min(1, tau * 1.4f)), hit.y, from.y) + 0.12 * Math.sin(Math.PI * Math.min(1, tau * 1.6));
        return side.add(n.scale(d)).with(Direction.Axis.Y, y);
    }

    /** the rider's lean back in degrees (feet first at the window), 0 upright */
    public float lean(float partial) {
        float k = Mth.clamp(tickCount + partial, 0, duration());
        switch (kind()) {
            case START_ABOVE -> {       // back to the drop, leaning out over it onto the rope (turning over instead: flipRoll)
                if (flipping()) {
                    return 0;
                }
                return k < AT_EDGE ? 10 * k / AT_EDGE : 10 + 25 * (float) Math.sin(Math.PI * (k - AT_EDGE) / (ABOVE_TICKS - AT_EDGE));
            }
            case START_BELOW -> {
                return k < CAUGHT ? 0 : 20 * (float) Math.sin(Math.PI * 0.5 * (k - CAUGHT) / (BELOW_TICKS - CAUGHT));
            }
            case CLIMB -> {             // over the edge chest first, a leg swung up
                return k < PULLED ? 5 * k / PULLED : -40 * (float) Math.sin(Math.PI * (k - PULLED) / (CLIMB_TICKS - PULLED));
            }
            case VAULT -> {             // back on the hands as the legs swing over, upright on the far side
                return 28 * (float) Math.sin(Math.PI * Math.min(1, k / (VAULT_TICKS - 2)));
            }
            case LEAN_OUT -> {          // stooping onto the sill, pitching out head first, then upright on the rope
                return k < OVER ? -12 * k / OVER : -12 - 28 * (float) Math.sin(Math.PI * Math.min(1, (k - OVER) / (LEAN_TICKS - OVER) * 1.4f))
                        * (1 - (k - OVER) / (LEAN_TICKS - OVER)) + 12 * (k - OVER) / (LEAN_TICKS - OVER);
            }
            default -> {
            }
        }
        int pushed = pushed();
        if (k < pushed) {
            return 25 * k / pushed;
        }
        boolean crash = kind() == CRASH;
        int swingEnd = crash ? THROUGH : CONTACT;
        if (k < swingEnd) {
            return 25 + 45 * (k - pushed) / (swingEnd - pushed);
        }
        int end = crash ? CRASH_TICKS : BOUNCE_TICKS;
        return 70 * (1 - (k - swingEnd) / (end - swingEnd));
    }

    /** first person: the view lifts as you push off, drops toward the window as you swing in, dips on landing (jolts on a bounce) */
    public float camPitch(float partial) {
        float k = Mth.clamp(tickCount + partial, 0, duration());
        switch (kind()) {
            case START_ABOVE -> {       // looking down the wall as you go over, then level on the rope
                return k < AT_EDGE ? 18 * k / AT_EDGE : 18 * (1 - (k - AT_EDGE) / (ABOVE_TICKS - AT_EDGE)) + 8;
            }
            case START_BELOW -> {       // up after the grapple, then down as the rope takes you
                return k < CAUGHT ? -28 * Anim.easeOut(k / CAUGHT) : -28 * (1 - Anim.easeInOut((k - CAUGHT) / (BELOW_TICKS - CAUGHT)));
            }
            case CLIMB -> {             // up at the edge, then forward over it
                return k < PULLED ? -15 * k / PULLED : -15 + 40 * (float) Math.sin(Math.PI * 0.5 * (k - PULLED) / (CLIMB_TICKS - PULLED))
                        * (1 - 0.6f * (k - PULLED) / (CLIMB_TICKS - PULLED));
            }
            case LEAN_OUT -> {          // looking down over the sill as you go out, then level on the rope
                return k < OVER ? 14 * Anim.easeOut(k / OVER) : 14 + 10 * (float) Math.sin(Math.PI * (k - OVER) / (LEAN_TICKS - OVER))
                        - 6 * (k - OVER) / (LEAN_TICKS - OVER);
            }
            case VAULT -> {             // down at the hands on the frame, level going over, a dip as the feet land
                return k < VAULT_HANDS ? 16 * Anim.easeOut(k / VAULT_HANDS)
                        : 16 * (1 - Anim.easeInOut((k - VAULT_HANDS) / (VAULT_TICKS - VAULT_HANDS)))
                        + 7 * (float) Math.sin(Math.PI * Mth.clamp((k - VAULT_OVER) / (VAULT_TICKS - VAULT_OVER), 0, 1));
            }
            default -> {
            }
        }
        int pushed = pushed();
        if (k < pushed) {
            return -14 * Anim.easeOut(k / pushed);
        }
        boolean crash = kind() == CRASH;
        int swingEnd = crash ? THROUGH : CONTACT;
        if (k < swingEnd) {
            return -14 + 34 * (k - pushed) / (swingEnd - pushed);
        }
        int end = crash ? CRASH_TICKS : BOUNCE_TICKS;
        float u = (k - swingEnd) / (end - swingEnd);
        return kind() != BOUNCE ? 20 * (1 - u) + 10 * (float) Math.sin(u * Math.PI) : 20 * (1 - u) - 12 * (float) Math.sin(u * Math.PI) * (1 - u);
    }

    public float camRoll(float partial) {
        return (swing() ? 6 : 3) * (float) Math.sin(progress(partial) * Math.PI * 2);
    }

    @Override
    public void tick() {
        super.tick();
        Vec3 p = feet(tickCount);
        setPos(p.x, p.y + 0.35, p.z);
        if (level() instanceof ServerLevel) {
            if (getPassengers().isEmpty() && tickCount > 2) {
                discard();
                return;
            }
            if (kind() == BOUNCE && barred != null && tickCount < CONTACT && !barred.getAsBoolean()) {   // blown in time: in we go
                entityData.set(KIND, BREACH_IN);
                onBreak = inBreak;
                onDone = inDone;
            }
            if (!broke && onBreak != null && tickCount >= contact()) {
                broke = true;
                onBreak.run();
            }
            if (onCaught != null && tickCount >= CAUGHT) {
                Runnable c = onCaught;
                onCaught = null;
                c.run();
            }
            if (tickCount >= duration() && onDone != null) {
                Runnable done = onDone;
                onDone = null;
                done.run();
            }
        }
    }

    /** straight to the end (a hit): what the move does at its contact and at its end, now */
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

    /** the client works the path out itself; the server's moves are not waited for */
    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps, boolean teleport) {
    }

    @Override
    public double getPassengersRidingOffset() {
        return 0;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }
}
