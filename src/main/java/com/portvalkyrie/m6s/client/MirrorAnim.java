package com.portvalkyrie.m6s.client;

import com.mojang.math.Axis;
import com.portvalkyrie.m6s.Anim;
import com.portvalkyrie.m6s.siege.BlackMirror;
import com.portvalkyrie.m6s.siege.BlackMirrorBlock;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Where Mira's Black Mirror is, and where its moving parts and the hands on it are, while it is carried, put into a wall
 * and its canister worked (2026-11-16; the parts 2026-11-17, "miracorr"). One mesh the whole way (client/MirrorMesh):
 * nothing scales it, stretches its frame or swaps it; its parts (the side wings, the handles, the lock lever and the
 * catch, the canister and its gauge's needle, the four pistons, the eight anchor pins: tools/make_mesh_assets.py splits them from
 * the rig's own bones) move about their own hinges or slide, and every one of them at zero is the finished mesh.
 * <p>
 * There is no original animation clip and no footage was measured. Every tick, distance, angle and order below is this
 * mod's design (a Minecraft value), laid over the server's 60 tick hold (BlackMirror.HOLD) and over the hits MEASURED in
 * the two layers of the selected set's Plant clip (siege/Cues.MIRROR_SET, begun at BlackMirror.CUE 5; onset and peak in
 * ticks from the hold's start: layer A 5.7/6.6, 26.0/26.9, 41.1/44.3, 57.3/59.1; layer B 5.9/6.1, 23.1/23.2, 35.3/35.4,
 * 63.8/64.0). Which hand presses which piston, how far a pin or a piston travels, the wings' 8 degrees, the lever's 35:
 * ours, not the original's.
 * <pre>
 * put into a wall, ticks of the 60 (k):
 *    0 .. 2    as carried: a hand on each handle; COCKED: the pins drawn back PIN_COCK (their heads flush with the contact
 *              plane), the pistons out PISTON_COCK, the wings folded back WING_FOLD, the lock lever and the catch open;
 *              the slabs are the source's opaque board (a working surface: it is no window yet, from either side)
 *    2 .. 5    up and over to the wall, square to it, STANDOFF off its face
 *    5 .. 7    pushed straight in; at 7 the frame's contact plane is on the wall (A's first hit 5.7 -> 6.6, B's 6.1)
 *    7 .. 10   both hands press the handles: the wings go flat on the wall (their pins with them)
 *   12 .. 22   the left hand stays on its handle (it holds the frame); the right comes off its handle to the top-right
 *              piston's cap, on it by 22 (B's tap 23.1)
 *   25.6..27   the right hand pushes: that piston goes in (A's hit 26.0 -> 26.9), the bottom-right one follows (to 27.4),
 *              the right half's three pins are driven home 26.0 .. 26.6
 *   28 .. 35.5 the right hand over to the top-left piston (B's tap 35.3)
 *   41 .. 44.3 it pushes again: top-left in by 43.5, bottom-left by 44.0, the five other pins driven 43.6 .. 44.3 (A's
 *              loudest hit, onset 41.1, peak 44.3)
 *   46 .. 54   the right hand back to its handle
 *   56.8..57.4 the left thumb shuts the lock lever, the right hand the catch (A's last hit, onset 57.3)
 *   60         the server: the wall is cut, the window's glass is in (NORMAL), the item is used: the ONE moment the
 *              board gives way to glass (the unit is drawn until the real block is there, then never both)
 *   +2 .. +7   the hands let go, out to the sides and back; then what is held comes up again (B's last hit, 63.8, and
 *              the clip's tail ring on over the placed mirror: done never cuts the sound)
 * let go before 60: everything runs back with k over RETURN ticks (the parts cock again) and nothing is left on the
 * wall; that attempt's sound alone stops (client/SoundCues.cancel).
 * </pre>
 * The canister ({@link #eject}): worked by hand (BlackMirror.EJECT_HOLD 20), the right hand is on the valve (the housing
 * at the canister's left end, MirrorGeom.VALVE: frame geometry, it has no bone of its own) by BlackMirror.EJECT_CONTACT
 * (6) and twists it a quarter turn, counter-clockwise as the installer sees it, over VALVE_0 .. VALVE_1 (8 .. 18): the
 * fingertips go round the valve's axis, and the gauge's needle on it (bone 2, the one part there that can turn) begins
 * to fall (NEEDLE_BY_HAND of its swing); let go early, both go back. When the pressure goes (EJECTING, from a hand or a
 * shot alike: no hand is drawn for a shot) the needle drops to empty over NEEDLE_SNAP ticks, the canister jolts, the four
 * pistons drive PISTON_DRIVE toward the far side and the glass is pushed out with them, until BlackMirror.POP when the
 * server throws it out (OPEN: the pistons stay driven, the needle at empty).
 */
final class MirrorAnim {
    /** carried, our own view: its middle this far in front of the eyes and below them (its top edge under the crosshair) */
    static final float FP_AHEAD = 0.75f, FP_DOWN = 0.56f;
    /** carried, as others see it: its middle this far in front of the feet and above the floor (standing, crouching) */
    static final float TP_AHEAD = 0.48f, TP_UP = 1.0f, TP_UP_LOW = 0.78f;
    /** taken out (the Equip clip): up from this far below over this many ticks */
    static final float DRAW = 6f, DRAW_FROM = 0.8f;
    static final float SET_GO = 2f, SET_NEAR = 5f, SET_ON = BlackMirror.CONTACT;
    /** off the wall's face before the push: more than the cocked pistons' tips stand proud of the frame */
    static final float STANDOFF = 0.22f;
    /** after the block is there: the hands stay this long, then leave over this long; the whole of it */
    static final float POST_HOLD = 2f, POST_RELEASE = 5f;
    static final int POST = 8;
    /** letting go: each hand this far out to its side and back toward the body */
    static final float RELEASE_SIDE = 0.18f, RELEASE_BACK = 0.14f;
    /** ticks a hold let go takes to run back */
    static final float RETURN = 5f;
    static final float GHOST_ALPHA = 0.35f;

    // ---------------------------------------------------------------- the parts (design values, blocks and degrees)

    /** cocked (before the put-in): pins drawn back (their heads, 0.208 proud, flush with the contact plane), pistons out, wings folded back, lever and catch open */
    static final float PIN_COCK = 0.20f, PISTON_COCK = 0.06f, WING_FOLD = 8f, LEVER_OPEN = 35f, CATCH_OPEN = 40f;
    /** the beats of the put-in (ticks of the 60), on the Plant clip's measured hits (the class comment) */
    static final float SEAT_0 = 7f, SEAT_1 = 10f;
    static final float R_OFF = 12f, R_AT_A = 22f, PRESS_A0 = 25.6f, PRESS_A1 = 27f, FOLLOW_A1 = 27.4f, PINS_A0 = 26f, PINS_A1 = 26.6f;
    static final float R_GO_B = 28f, R_AT_B = 35.5f, PRESS_B0 = 41f, PRESS_B1 = 43.5f, FOLLOW_B1 = 44f, PINS_B0 = 43.6f, PINS_B1 = 44.3f;
    static final float R_BACK_0 = 46f, R_BACK_1 = 54f, LOCK_0 = 56.8f, LOCK_1 = 57.4f;
    /** how high a hand comes off the frame going from one point to the next */
    static final float ARC = 0.08f;
    /** the four pistons' caps (the middle of each one's back end, measured from bone 1's vertices) */
    static final float CAP_X = 0.3405f, CAP_TOP = 0.3395f, CAP_BOTTOM = -0.3425f, CAP_Z = 0.19f;
    /** the canister: the hand's twist of the valve (ticks of EJECT_HOLD, degrees), its way back; the gauge needle's swing */
    static final float VALVE_0 = 8f, VALVE_1 = 18f, WRIST_TURN = 90f, VALVE_BACK = 4f, NEEDLE_DROP = 100f, NEEDLE_BY_HAND = 0.15f, NEEDLE_SNAP = 2f;
    static final float PISTON_DRIVE = 0.05f, PANE_PUSH = 0.03f, JOLT = 0.006f;
    /** the fingertips on the valve: this far round its axis, this far out of its face */
    static final float FINGER_R = 0.022f, FINGER_OUT = 0.03f;

    static {
        assert SET_NEAR == BlackMirror.CUE;
    }

    private MirrorAnim() {
    }

    /**
     * In the hands. Our own first-person view: fixed to the eyes and the look, low in the view, so the wall one aims at
     * stays in sight over its top edge. Everyone else's view: upright in front of the chest. Its back (+z of the mesh)
     * is to the carrier either way.
     */
    static ShieldAnim.Pose carry(ShieldAnim.Pose out, Vec3 eye, Vec3 feet, float yaw, float pitch, boolean own, boolean crouching, float drop) {
        if (own) {
            out.rot.set(Axis.YP.rotationDegrees(180 - yaw)).mul(Axis.XP.rotationDegrees(-pitch));
            Vector3f v = out.rot.transform(new Vector3f(0, -FP_DOWN - drop, -FP_AHEAD));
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

    /** in the wall: its origin on `center` (the mirror's centre on the wall's face on the installer's side, siege/MirrorGeom), its back along `back`: as MirrorRenderer draws it */
    static ShieldAnim.Pose wall(ShieldAnim.Pose out, Vec3 center, Direction back) {
        out.rot.set(Axis.YP.rotationDegrees(-back.toYRot()));
        return out.at(center);
    }

    /** the put-in at tick k: from `hands` to STANDOFF off the wall by SET_NEAR, then straight in; exactly `wall` from SET_ON on */
    static ShieldAnim.Pose set(ShieldAnim.Pose out, ShieldAnim.Pose hands, ShieldAnim.Pose wall, Direction back, float k) {
        float off = STANDOFF * (1 - Anim.easeInOut(Anim.phase(k, SET_NEAR, SET_ON)));
        float a = Anim.easeInOut(Anim.phase(k, SET_GO, SET_NEAR));
        out.x = Mth.lerp(a, hands.x, wall.x + back.getStepX() * off);
        out.y = Mth.lerp(a, hands.y, wall.y);
        out.z = Mth.lerp(a, hands.z, wall.z + back.getStepZ() * off);
        out.rot.set(hands.rot).slerp(wall.rot, a);
        return out;
    }

    /** 0..1: how far the hands have let go, `after` ticks after the mirror was put in */
    static float released(float after) {
        return Anim.easeInOut(Anim.phase(after, POST_HOLD, POST_HOLD + POST_RELEASE));
    }

    // ---------------------------------------------------------------- the put-in's parts and hands

    /** a press: 0 before a, 1 after b, eased in (the part gives under the hand, then stops hard) */
    private static float press(float k, float a, float b) {
        float u = Anim.phase(k, a, b);
        return u * u;
    }

    /** the rig at tick k of the put-in (0 .. HOLD; carried is 0: cocked), the board standing for the glass */
    static MirrorMesh.Rig install(MirrorMesh.Parts p, float k) {
        MirrorMesh.Rig r = new MirrorMesh.Rig(p);
        r.board = true;
        float seat = Anim.easeOut(Anim.phase(k, SEAT_0, SEAT_1));
        r.turn(p.wingL, WING_FOLD * (1 - seat));
        r.turn(p.wingR, -WING_FOLD * (1 - seat));
        // the pistons: tr under the hand at A, br after it; tl under the hand at B, bl after it
        float tr = press(k, PRESS_A0, PRESS_A1), br = press(k, PRESS_A0 + 0.6f, FOLLOW_A1);
        float tl = press(k, PRESS_B0, PRESS_B1), bl = press(k, PRESS_B0 + 0.5f, FOLLOW_B1);
        float[] in = {tl, tr, bl, br};
        for (int i = 0; i < 4; i++) {
            r.move(p.pistons[i], 0, 0, PISTON_COCK * (1 - in[i]));
        }
        // the pins (tl tc tr bl bc br, left wing, right wing): the right half at A, the rest at B
        float a = Anim.phase(k, PINS_A0, PINS_A1), b = Anim.phase(k, PINS_B0, PINS_B1);
        float[] pins = {b, b, a, b, b, a, b, a};
        for (int i = 0; i < 8; i++) {
            r.move(p.pins[i], 0, 0, PIN_COCK * (1 - pins[i]));
        }
        float lock = Anim.easeOut(Anim.phase(k, LOCK_0, LOCK_1));
        r.turn(p.lever, LEVER_OPEN * (1 - lock));
        r.turn(p.catchR, CATCH_OPEN * (1 - lock));
        return r;
    }

    /** the cap of piston i (0 tl, 1 tr, 2 bl, 3 br) where the rig has it (model space) */
    static Vector3f cap(MirrorMesh.Parts p, MirrorMesh.Rig r, int i) {
        Vector3f at = new Vector3f(i % 2 == 0 ? -CAP_X : CAP_X, i < 2 ? CAP_TOP : CAP_BOTTOM, CAP_Z);
        return MirrorMesh.posed(r, p.pistons[i], at);
    }

    /** a hand on its way from a to b at u (0..1), off the frame in the middle of the way */
    private static Vector3f between(Vector3f a, Vector3f b, float u) {
        float e = Anim.easeInOut(u);
        Vector3f v = new Vector3f(a).lerp(b, e);
        v.z += ARC * Mth.sin(e * Mth.PI);
        return v;
    }

    /** a small push of the hand into what it holds, about tick `at` (blocks along -z) */
    private static float push(float k, float at) {
        return 0.008f * Anim.kick(k, at - 1);
    }

    /**
     * Where each hand is on the mirror at tick k of the put-in (model space). The left hand holds its handle the whole
     * way; the right goes from its handle to the pistons and back (the class comment).
     */
    static Vector3f installHand(MirrorMesh.Parts p, MirrorMesh.Rig r, boolean right, float k) {
        Vector3f gl = MirrorMesh.posed(r, p.handleL, MirrorMesh.grip(false));
        Vector3f gr = MirrorMesh.posed(r, p.handleR, MirrorMesh.grip(true));
        if (!right) {
            gl.z -= push(k, SEAT_0) + push(k, LOCK_1);
            return gl;
        }
        Vector3f a = cap(p, r, 1), b = cap(p, r, 0);
        Vector3f v;
        if (k < R_OFF) {
            v = gr;
            v.z -= push(k, SEAT_0);
        } else if (k < R_AT_A) {
            v = between(gr, a, Anim.phase(k, R_OFF, R_AT_A));
        } else if (k < R_GO_B) {
            v = a;
        } else if (k < R_AT_B) {
            v = between(a, b, Anim.phase(k, R_GO_B, R_AT_B));
        } else if (k < R_BACK_0) {
            v = b;
        } else if (k < R_BACK_1) {
            v = between(b, gr, Anim.phase(k, R_BACK_0, R_BACK_1));
        } else {
            v = gr;
            v.z -= push(k, LOCK_1);
        }
        return v;
    }

    // ---------------------------------------------------------------- the canister

    /** 0..1 of the valve's twist by a hand `age` ticks into a canister hold (let go `stopped` ticks ago, or -1) */
    static float valveByHand(float age, float stopped, boolean done) {
        float on = Anim.easeInOut(Anim.phase(age, VALVE_0, VALVE_1));
        return stopped < 0 || done ? on : on * (1 - Anim.easeInOut(Anim.phase(stopped, 0, VALVE_BACK)));
    }

    /**
     * The rig of a mirror in its wall: glass `g`, the pressure gone `age` ticks ago (EJECTING; anything for the other
     * states), the valve turned `hand` (0..1) by someone's hand now. Null: nothing out of place (the finished mesh).
     */
    static MirrorMesh.Rig eject(MirrorMesh.Parts p, BlackMirrorBlock.Glass g, float age, float hand) {
        boolean going = g.ejecting(), gone = !g.present();
        if (!going && !gone && hand <= 0) {
            return null;
        }
        MirrorMesh.Rig r = new MirrorMesh.Rig(p);
        float empty = going ? Math.max(NEEDLE_BY_HAND * hand, Anim.easeOut(Anim.phase(age, 0, NEEDLE_SNAP))) : gone ? 1 : NEEDLE_BY_HAND * hand;
        r.turn(p.needle, NEEDLE_DROP * empty);
        if (going || gone) {
            float drive = gone ? 1 : press(age, 0.5f, BlackMirror.POP);
            for (int piston : p.pistons) {
                r.move(piston, 0, 0, -PISTON_DRIVE * drive);
            }
            if (going) {
                float j = age < 4 ? JOLT * Mth.sin(age * 2.6f) * (1 - age / 4) : 0;
                r.move(p.canister, 0, 0, j);
                r.paneShift = -PANE_PUSH * press(age, 1, BlackMirror.POP);
            }
        }
        return r;
    }

    /** where the hand working the valve has its fingertips (model space): over the valve's top, gone round its axis with the twist */
    static Vector3f valveHand(float turn01) {
        double a = Math.toRadians(90 + WRIST_TURN * turn01);
        Vec3 v = com.portvalkyrie.m6s.siege.MirrorGeom.VALVE;
        return new Vector3f((float) (v.x + FINGER_R * Math.cos(a)), (float) (v.y + FINGER_R * Math.sin(a)), (float) v.z + FINGER_OUT);
    }
}
