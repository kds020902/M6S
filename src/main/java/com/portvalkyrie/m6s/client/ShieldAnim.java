package com.portvalkyrie.m6s.client;

import com.mojang.math.Axis;
import com.portvalkyrie.m6s.Anim;
import com.portvalkyrie.m6s.siege.GadgetItem;
import com.portvalkyrie.m6s.siege.ShieldGeom;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Where the deployable shield is while it is carried, set down and taken up, and how its plates stand (2026-11-16,
 * the set-down's order corrected 2026-11-17: 방패_설치순서_정정_20261117.md). The mesh (client/ShieldMesh) is the user's
 * approved finished shield, never scaled or swapped; its triangles are split into the plates the original rig has
 * (tools/make_mesh_assets.py "split"): the top plate with the two grips, the upper middle plate, the lower middle plate,
 * the base with its floor rails. Carried, the three lower plates are stowed up against the front of the top plate,
 * their bottoms flush with its bottom (the folded unit is the top plate's height, 0.56).
 * <p>
 * The set-down, in this order: the folded unit is carried by its two grips; still folded it is lowered until its foot
 * (the base's, with the other two plates' bottoms flush with it) is on the floor at the shield's spot; from that
 * moment the base's contact with the floor and the turn are fixed ({@link #planted}: every frame
 * origin = contact - R x (foot + the base's shift), its forward shift included), and the grips and the top plate are
 * pulled up out of it: the upper middle plate comes along once it is out of the top plate, the lower middle once it is
 * out of the upper ({@link #pulled}); the base never leaves the floor and the whole shield is never lifted. Fully out
 * every shift is zero and the origin is the block's: exactly the finished shield, where the block then draws it.
 * The hands are on the grips' world points throughout (SetClient.contact): they go down with the unit and come up
 * with the top plate.
 * <p>
 * What is taken from the material: the 2019 V2 footage (as described in the correction; it was not watched here)
 * shows the unit set down low and then its top grips and plate rising; the rig's plate regions are
 * 방패_본별정점_재검증.json. No animation clip exists, so no original key, distance or timing is copied: how far each
 * plate travels is the rig's own geometry, the order is the correction's, every tick below and the small forward
 * offsets the stowed plates get (so they do not show through the top plate) are this mod's design. The server's hold
 * stays 18 ticks (GadgetItem.SHIELD_HOLD); nothing is squeezed: the plates travel 7 ticks (they had 6).
 * <pre>
 * set-down, ticks of the hold:
 *    0 .. 3    up closer in the hands, folded (first person: the grips and the hands come into view)
 *    2 .. 8    carried forward over the spot and turned to the shield's turn, still folded
 *    3 .. 9    lowered: its foot on the floor at 9, at the shield's spot: DeployableShield_Plant (Cues.SHIELD)
 *    9 ..      the foot and the turn locked (nothing slides or lifts from here)
 *   10 .. 17   pulled up: the top plate and the grips rise 0.69, the upper middle plate along from 12.8, the lower from
 *              14.8 (eased: where the top plate has risen 0.243 and 0.526): DeployableShield_Expand from 10
 *   18         the server puts the block there (the same mesh, the same place: drawn by the block from then on)
 *   +3 .. +7   the hands let go, out to the sides and back
 * pick-up, ticks of the server's 20 (a proposal, the set-down's plain reverse: no pick-up footage exists):
 *    0 .. 2    what is held goes down out of view
 *    2 .. 8    the hands out to the two grips (the shield as it stands)
 *    8 .. 15   the top plate pushed down over the others, the base on the floor all the time (the block still there)
 *   20         the server takes it (the PickUp clip): from here the unit below, on the taker's clients
 *    0 .. 6    the folded unit off the floor into the hands (the carry pose)
 *    6 .. 11   down out of view, unless the kit came into the empty main hand: then it simply stays carried
 * </pre>
 */
final class ShieldAnim {
    /** the mesh's height and how far its top edge's middle is in front of its origin (blocks; tools/make_mesh_assets.py) */
    static final float HEIGHT = 1.25f, TOP_Z = -0.0707f;
    /** the base's foot: the point of the mesh (blocks, model space) that stands on the floor, the middle under its origin */
    static final float FOOT_X = 0f, FOOT_Y = 0f, FOOT_Z = 0f;
    /** carried, our own view: the top edge's middle this far in front of the eyes and below them; raised by this for the set-down */
    static final float FP_AHEAD = 0.55f, FP_DROP = 0.20f, FP_RAISE = 0.16f;
    /** carried, as others see it: its foot this far in front of the feet and above the floor (standing, crouching) */
    static final float TP_AHEAD = 0.50f, TP_UP = 0.28f, TP_UP_LOW = 0.08f;
    /** taken out (the Equip clip): up from this far below over this many ticks */
    static final float DRAW = 6f, DRAW_FROM = 0.9f;
    /**
     * the set-down: raised in the hands by SET_RAISED; carried from SET_GO, over the spot and turned by SET_OVER; lowered
     * from SET_GO + 1, its folded foot on the floor at SET_DOWN (the Plant clip), locked there from then on
     */
    static final float SET_RAISED = 3f, SET_GO = 2f, SET_OVER = 8f, SET_DOWN = GadgetItem.SHIELD_PLANT;
    /** the pull: the top plate and the grips up from EXPAND (the Expand clip) to PULL_END, the base staying on the floor */
    static final float EXPAND = GadgetItem.SHIELD_EXPAND, PULL_END = 17f;
    /** after the block is there: the hands stay this long, then leave over this long; the whole of it */
    static final float POST_HOLD = 3f, POST_RELEASE = 4f;
    static final int POST = 8;
    /** letting go: each hand this far out to its side and back toward the body */
    static final float RELEASE_SIDE = 0.22f, RELEASE_BACK = 0.12f;
    static final float PICK_REACH0 = 2f, PICK_REACH1 = 8f, PICK_STOW0 = 8f, PICK_STOW1 = 15f;
    static final float FOLD_LIFT = 6f, FOLD_STOW0 = 6f, FOLD_STOW1 = 11f;
    static final int FOLD = 12;
    /** a ghost of it where it would go, for the one carrying it */
    static final float GHOST_ALPHA = 0.35f;

    /**
     * The plates stowed (blocks, model space): how far up each one goes (its bottom to the top plate's bottom, 0.6895:
     * the rig's regions, 방패_본별정점_재검증.json), and how far in front (-z) so the stack does not show through the top plate.
     */
    static final float HI_UP = 0.6895f - 0.4465f, LO_UP = 0.6895f - 0.1640f, BASE_UP = 0.6895f;
    static final float HI_FRONT = -0.012f, LO_FRONT = -0.024f, BASE_FRONT = -0.036f;
    /**
     * The drag: a plate's top never above the bottom of the one over it by less than this overlap (the plates' own
     * overlaps when out: lower middle over base 0.156, upper over lower middle 0.038; kept 0.02 / 0.01 of them).
     */
    static final float LO_HOLD = 0.3205f - 0.1640f - 0.02f, HI_HOLD = 0.4845f - 0.4465f - 0.01f;
    /**
     * The nesting: a plate's bottom never below the bottom of the one under it (the base's foot is the lowest point
     * all the way): the lower middle plate's bottom is 0.164 over the base's when out, the upper's 0.2825 over the lower's.
     */
    static final float LO_NEST = 0.1640f, HI_NEST = 0.4465f - 0.1640f;

    /** a place and a turn: the mesh's origin in the world */
    static final class Pose {
        double x, y, z;
        final Quaternionf rot = new Quaternionf();

        Pose at(Vec3 p) {
            x = p.x;
            y = p.y;
            z = p.z;
            return this;
        }
    }

    /** how the three lower plates stand: their shift up and forward (blocks, model space); all zero: fully out */
    static final class Plates {
        float hiY, hiZ, loY, loZ, baseY, baseZ;

        boolean out() {
            return hiY == 0 && loY == 0 && baseY == 0 && hiZ == 0 && loZ == 0 && baseZ == 0;
        }

        /** the base's foot this far above where it stands out (what the hands carry under the top plate) */
        float footUp() {
            return baseY;
        }
    }

    private ShieldAnim() {
    }

    /**
     * The plates with each 0..1 out (1: where the finished mesh has it). The base leads: a plate that would leave a gap
     * under the one above it drags that one down with it (LO_HOLD, HI_HOLD), and none goes below the one under it
     * (LO_NEST, HI_NEST), so any schedule is a closed telescope whose foot is the base's.
     */
    static Plates plates(Plates out, float hi, float lo, float base) {
        float b = BASE_UP * (1 - base), l = LO_UP * (1 - lo), h = HI_UP * (1 - hi);
        l = Math.min(Math.max(l, b - LO_NEST), b + LO_HOLD);
        h = Math.min(Math.max(h, l - HI_NEST), l + HI_HOLD);
        out.baseY = b;
        out.loY = l;
        out.hiY = h;
        out.baseZ = BASE_FRONT * b / BASE_UP;
        out.loZ = LO_FRONT * l / LO_UP;
        out.hiZ = HI_FRONT * h / HI_UP;
        return out;
    }

    static Plates stowed() {
        return plates(new Plates(), 0, 0, 0);
    }

    /**
     * The plates with the top plate pulled `p` blocks up out of the folded unit (0: folded, BASE_UP: fully out), the
     * base held: each lower plate stays where it is on the floor until it is out of the plate above it, then that
     * plate carries it, so in the top plate's frame each one's shift is max(0, its stowed shift - p). The upper middle
     * plate comes along at p = HI_UP, the lower middle at LO_UP, and at BASE_UP every shift is zero.
     */
    static Plates pulled(Plates out, float p) {
        return plates(out, Math.min(1, p / HI_UP), Math.min(1, p / LO_UP), Math.min(1, p / BASE_UP));
    }

    /** the set-down's plates at tick k of the hold: folded until EXPAND, pulled out by PULL_END */
    static Plates deploying(float k) {
        return pulled(new Plates(), BASE_UP * Anim.easeInOut(Anim.phase(k, EXPAND, PULL_END)));
    }

    /** the pick-up's plates at tick k: the top plate pushed back down over them over PICK_STOW0..PICK_STOW1 (the pull run back) */
    static Plates stowing(float k) {
        return pulled(new Plates(), BASE_UP * (1 - Anim.easeInOut(Anim.phase(k, PICK_STOW0, PICK_STOW1))));
    }

    /**
     * The shield in the hands. Our own first-person view: fixed to the eyes and the look (so it stays at the bottom of
     * the view wherever one looks, and the floor one aims at stays in sight). Everyone else's view of it: upright in
     * front of the body. drop: lowered out of the hands by this (blocks); raise: 0..1 of the set-down's lift.
     */
    static Pose carry(Pose out, Vec3 eye, Vec3 feet, float yaw, float pitch, boolean own, boolean crouching, float drop, float raise) {
        if (own) {
            out.rot.set(Axis.YP.rotationDegrees(180 - yaw)).mul(Axis.XP.rotationDegrees(-pitch));
            Vector3f v = out.rot.transform(new Vector3f(0, -(HEIGHT + FP_DROP) + FP_RAISE * raise - drop, -FP_AHEAD - TOP_Z));
            out.x = eye.x + v.x;
            out.y = eye.y + v.y;
            out.z = eye.z + v.z;
        } else {
            float r = yaw * Mth.DEG_TO_RAD;
            out.rot.set(Axis.YP.rotationDegrees(180 - yaw));
            out.x = feet.x - Mth.sin(r) * TP_AHEAD;
            out.y = feet.y + (crouching ? TP_UP_LOW : TP_UP) - drop;
            out.z = feet.z + Mth.cos(r) * TP_AHEAD;
        }
        return out;
    }

    /** the standing shield: at its free place (siege/ShieldGeom.Pose), turned as its block's shape is */
    static Pose standing(Pose out, ShieldGeom.Pose p) {
        out.rot.set(Axis.YP.rotationDegrees(p.turn()));
        out.x = p.x();
        out.y = p.y();
        out.z = p.z();
        return out;
    }

    /** an old shield (cell centre, eight ways) */
    static Pose standing(Pose out, Vec3 spot, float turnDegrees) {
        out.rot.set(Axis.YP.rotationDegrees(turnDegrees));
        return out.at(spot);
    }

    /** 0..1 of the set-down's lift in the hands at tick k */
    static float raise(float k) {
        return Anim.easeInOut(Anim.phase(k, 0, SET_RAISED));
    }

    /** where the base's foot stands on the floor for the shield standing at `stand` (its fixed contact once it is down) */
    static Vec3 contact(Pose stand) {
        Vector3f f = stand.rot.transform(new Vector3f(FOOT_X, FOOT_Y, FOOT_Z));
        return new Vec3(stand.x + f.x, stand.y + f.y, stand.z + f.z);
    }

    /**
     * The shield on the floor with its plates `plates` (null: fully out): the base's foot held on {@link #contact} and the
     * turn held at `stand`'s, whatever the plates do: origin = contact - R x (foot + the base's shift), y and z (forward)
     * both. Fully out this is `stand` itself. What the set-down is from SET_DOWN on, the pick-up all through.
     */
    static Pose planted(Pose out, Pose stand, Plates plates) {
        Vec3 c = contact(stand);
        out.rot.set(stand.rot);
        Vector3f b = out.rot.transform(new Vector3f(FOOT_X, FOOT_Y + (plates == null ? 0 : plates.baseY), FOOT_Z + (plates == null ? 0 : plates.baseZ)));
        out.x = c.x - b.x;
        out.y = c.y - b.y;
        out.z = c.z - b.z;
        return out;
    }

    /**
     * The set-down at tick k of the hold: the folded unit from `hands` (the carry pose, already raised) onto the floor,
     * moved by its foot: carried over the spot and turned by SET_OVER, lowered until the foot is on {@link #contact} at
     * SET_DOWN. From SET_DOWN on it is {@link #planted}: the same pose at SET_DOWN, so nothing jumps.
     */
    static Pose set(Pose out, Pose hands, Pose stand, float k) {
        if (k >= SET_DOWN) {
            return planted(out, stand, deploying(k));
        }
        float over = Anim.easeInOut(Anim.phase(k, SET_GO, SET_OVER)), down = Anim.easeInOut(Anim.phase(k, SET_GO + 1, SET_DOWN));
        Vector3f foot = new Vector3f(FOOT_X, FOOT_Y + BASE_UP, FOOT_Z + BASE_FRONT);   // the folded unit's foot (the base stowed)
        Vector3f held = hands.rot.transform(new Vector3f(foot));
        Vec3 to = contact(stand);
        // (looking down, our own carried shield can hang below the floor line: its foot comes up level with the floor first)
        double fromY = Mth.lerp(Anim.easeInOut(Anim.phase(k, 0, SET_GO)), hands.y + held.y, Math.max(hands.y + held.y, to.y + 0.05));
        double fx = Mth.lerp(over, hands.x + held.x, to.x), fy = Mth.lerp(down, fromY, to.y), fz = Mth.lerp(over, hands.z + held.z, to.z);
        out.rot.set(hands.rot).slerp(stand.rot, over);
        Vector3f b = out.rot.transform(foot);
        out.x = fx - b.x;
        out.y = fy - b.y;
        out.z = fz - b.z;
        return out;
    }

    /** 0..1: how far the hands have let go, `after` ticks after the block was put there */
    static float released(float after) {
        return Anim.easeInOut(Anim.phase(after, POST_HOLD, POST_HOLD + POST_RELEASE));
    }

    /**
     * A shield just taken up, k ticks after the server took it: from `stand` (the folded unit on the floor: {@link #planted}
     * with the plates stowed) up into `hands` (the taker's carry pose, worked out with {@link #stow} as its drop).
     */
    static Pose fold(Pose out, Pose stand, Pose hands, float k) {
        float a = Anim.easeInOut(Anim.phase(k, 0, FOLD_LIFT));
        out.x = Mth.lerp(a, stand.x, hands.x);
        out.y = Mth.lerp(a, stand.y, hands.y);
        out.z = Mth.lerp(a, stand.z, hands.z);
        out.rot.set(stand.rot).slerp(hands.rot, a);
        return out;
    }

    /** how far (blocks) the taken shield has gone down out of the hands at tick k; stays: the kit is in the hand, it is carried on */
    static float stow(float k, boolean stays) {
        return stays ? 0 : 1.1f * Anim.easeInOut(Anim.phase(k, FOLD_STOW0, FOLD_STOW1));
    }
}
