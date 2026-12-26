package com.portvalkyrie.m6s.client;

import com.mojang.math.Axis;
import com.portvalkyrie.m6s.Anim;
import com.portvalkyrie.m6s.siege.ArmorPlates;
import com.portvalkyrie.m6s.siege.GadgetItem;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Where Rook's armour pack, one of its plates and the Kona station are while they are carried, set down, taken from
 * and taken up (2026-11-16). Each is its original mesh, rigid, never scaled and never swapped for another model; the
 * only part that moves on its own is the pack's cover, about the rig's own pivot at its back edge (the angle is this
 * mod's). There is no original animation clip and no footage was measured: every tick, distance and angle here is this
 * mod's design, laid over holds whose lengths the server has (GadgetItem.PACK_HOLD / KONA_HOLD, ArmorPlates.TAKE,
 * Kona.PICK) and over where the selected set's clips have their hits (siege/Cues).
 * <pre>
 * armour pack set down, ticks of the 30:
 *    0 .. 2    held as carried (both hands on its two ends)
 *    2 .. 11   carried forward and down to its spot; flat on the floor at 11 (Plant began at 6: its first hit)
 *   13 .. 19   the right hand from its end over to the cover's free edge; the left stays on its end
 *   21 .. 27   the cover opens 110 degrees about its back edge, the hand on its edge (Plant's second hit at 24)
 *   27 .. 30   both hands leave
 *   30         the server puts the pack there, open, 5 plates, and the placer's own plate is theirs (4 left)
 * a plate taken, ticks of the 60:
 *    2 .. 12   the right hand down into the bag onto the top plate (Entry from 0)
 *   22         gripped (Interact)
 *   24 .. 34   that one plate straight up out of the bag, 0.32 (clear of its walls)
 *   28 .. 36   the left hand from the bag's end onto the plate's other edge
 *   34 .. 48   the plate to the chest, turned so its broad face covers it (Exit from 44)
 *   50 .. 58   pressed in against the chest (our own view: down out of sight)
 *   54 .. 60   the hands leave
 *   60         the server gives the plate: one fewer in the pack, +30 maximum and current health, once
 * Kona station set down, ticks of the 24 (Deploy from 0):
 *    2 .. 15   carried forward and down; its three feet on the floor at 15 (Deploy's hit at 0.75 s)
 *   19 .. 24   the hands let go, out to the sides
 *   24         the server puts the station there; it is armed 20 ticks later (Deploy's last hit, 2.2 s)
 * Kona station taken up, ticks of the 20 (PickUp from 0):
 *    2 .. 8    the hands out to its two sides; it does not move
 *   20         the server takes it: from here, on the clients, 0 .. 6 up into the hands, 6 .. 11 down out of view
 *              (or carried on, if the item came into the empty hand)
 * </pre>
 */
final class KitAnim {
    /** carried, our own view: this far in front of the eyes and below them; as others see it: in front of the feet and above the floor */
    static final float PACK_FP_AHEAD = 0.70f, PACK_FP_DOWN = 0.50f, PACK_TP_AHEAD = 0.42f, PACK_TP_UP = 0.72f, PACK_TP_UP_LOW = 0.50f;
    static final float KONA_FP_AHEAD = 0.60f, KONA_FP_DOWN = 0.42f, KONA_TP_AHEAD = 0.40f, KONA_TP_UP = 0.80f, KONA_TP_UP_LOW = 0.58f;
    /** taken out (the Equip clip): up from this far below over this many ticks */
    static final float DRAW = 6f, DRAW_FROM = 0.7f;
    /** a set-down leaves the hands at this tick */
    static final float SET_GO = 2f;
    /** the pack's cover, open (degrees about its hinge) */
    static final float LID_OPEN = 110f;
    static final float PACK_REACH0 = 13f, PACK_REACH1 = 19f, PACK_OFF0 = 27f, PACK_OFF1 = 30f;
    static final float KONA_OFF0 = 19f, KONA_OFF1 = 24f;
    /** letting go of the station: each hand this far out to its side */
    static final float RELEASE_SIDE = 0.14f;
    /** ticks a hold let go takes to run back */
    static final float RETURN = 5f;
    static final float TAKE_IN0 = 2f, TAKE_IN1 = 12f, TAKE_LIFT0 = 24f, TAKE_LIFT1 = 34f, TAKE_LEFT0 = 28f, TAKE_LEFT1 = 36f;
    static final float TAKE_CHEST0 = 34f, TAKE_CHEST1 = 48f, TAKE_PRESS0 = 50f, TAKE_PRESS1 = 58f, TAKE_OFF0 = 54f, TAKE_OFF1 = 60f;
    /** how far the plate comes straight up out of the bag, and half the distance between the two hands on it */
    static final float TAKE_LIFT = 0.32f, PLATE_HANDS = 0.13f;
    /** the chest, as others see it: in front of the feet, above the floor (standing, crouching); pressed in to this far in front */
    static final float CHEST_TP_AHEAD = 0.24f, CHEST_TP_UP = 1.15f, CHEST_TP_UP_LOW = 0.95f, CHEST_TP_IN = 0.02f;
    /** the chest in our own view: in front of the eyes and below them; pressed in: this much further down, out of sight */
    static final float CHEST_FP_AHEAD = 0.32f, CHEST_FP_DOWN = 0.42f, CHEST_FP_OUT = 0.85f;
    static final float PICK_REACH0 = 2f, PICK_REACH1 = 8f;
    /** a station just taken up: into the hands by LIFT, down out of view from STOW0 to STOW1, gone at LIFT_TICKS */
    static final float LIFT = 6f, STOW0 = 6f, STOW1 = 11f, STOW_DROP = 0.9f;
    static final int LIFT_TICKS = 12;
    static final float GHOST_ALPHA = 0.35f;

    static {
        assert TAKE_OFF1 == ArmorPlates.TAKE && PACK_OFF1 == GadgetItem.PACK_HOLD && KONA_OFF1 == GadgetItem.KONA_HOLD;
    }

    private KitAnim() {
    }

    /**
     * In the hands. Our own first-person view: fixed to the eyes and the look, low in the view. Everyone else's view:
     * level in front of the body. Its back (+z of the mesh) is to the carrier either way. drop: lowered by this (blocks).
     */
    static ShieldAnim.Pose carry(ShieldAnim.Pose out, boolean kona, Vec3 eye, Vec3 feet, float yaw, float pitch, boolean own, boolean crouching, float drop) {
        if (own) {
            out.rot.set(Axis.YP.rotationDegrees(180 - yaw)).mul(Axis.XP.rotationDegrees(-pitch));
            Vector3f v = out.rot.transform(new Vector3f(0, -(kona ? KONA_FP_DOWN : PACK_FP_DOWN) - drop, -(kona ? KONA_FP_AHEAD : PACK_FP_AHEAD)));
            out.x = eye.x + v.x;
            out.y = eye.y + v.y;
            out.z = eye.z + v.z;
        } else {
            float r = yaw * Mth.DEG_TO_RAD, ahead = kona ? KONA_TP_AHEAD : PACK_TP_AHEAD;
            out.rot.set(Axis.YP.rotationDegrees(180 - yaw));
            out.x = feet.x - Mth.sin(r) * ahead;
            out.y = feet.y + (kona ? crouching ? KONA_TP_UP_LOW : KONA_TP_UP : crouching ? PACK_TP_UP_LOW : PACK_TP_UP) - drop;
            out.z = feet.z + Mth.cos(r) * ahead;
        }
        return out;
    }

    /** on the floor at `spot`, its back to where `yaw` (its placer's) came from: as client/KitRenderer draws the entity */
    static ShieldAnim.Pose stand(ShieldAnim.Pose out, Vec3 spot, float yaw) {
        out.rot.set(Axis.YP.rotationDegrees(180 - yaw));
        return out.at(spot);
    }

    /** from `a` to `b`, `t` of the way (place and turn) */
    static ShieldAnim.Pose mix(ShieldAnim.Pose out, ShieldAnim.Pose a, ShieldAnim.Pose b, float t) {
        out.x = Mth.lerp(t, a.x, b.x);
        out.y = Mth.lerp(t, a.y, b.y);
        out.z = Mth.lerp(t, a.z, b.z);
        out.rot.set(a.rot).slerp(b.rot, t);
        return out;
    }

    /** the set-down at tick k: from `hands` to `stand`, there (exactly) from `down` on */
    static ShieldAnim.Pose set(ShieldAnim.Pose out, ShieldAnim.Pose hands, ShieldAnim.Pose stand, float k, float down) {
        return mix(out, hands, stand, Anim.easeInOut(Anim.phase(k, SET_GO, down)));
    }

    /** the pack's cover at tick k of its set-down (degrees) */
    static float lid(float k) {
        return LID_OPEN * Anim.easeInOut(Anim.phase(k, GadgetItem.PACK_LID0, GadgetItem.PACK_LID1));
    }

    /** the chest of the one taking a plate, at tick k: where the plate's middle goes and how it is turned (its broad face forward) */
    static ShieldAnim.Pose chest(ShieldAnim.Pose out, Vec3 eye, Vec3 feet, float yaw, boolean own, boolean crouching, float k) {
        float press = Anim.easeInOut(Anim.phase(k, TAKE_PRESS0, TAKE_PRESS1));
        Quaternionf body = Axis.YP.rotationDegrees(180 - yaw);
        out.rot.set(body).mul(Axis.XP.rotationDegrees(-90));
        if (own) {
            Vector3f v = body.transform(new Vector3f(0, -CHEST_FP_DOWN - CHEST_FP_OUT * press, -CHEST_FP_AHEAD * (1 - press)));   // in under the chin, out of sight
            out.x = eye.x + v.x;
            out.y = eye.y + v.y;
            out.z = eye.z + v.z;
        } else {
            float r = yaw * Mth.DEG_TO_RAD, ahead = Mth.lerp(press, CHEST_TP_AHEAD, CHEST_TP_IN);
            out.x = feet.x - Mth.sin(r) * ahead;
            out.y = feet.y + (crouching ? CHEST_TP_UP_LOW : CHEST_TP_UP);
            out.z = feet.z + Mth.cos(r) * ahead;
        }
        return out;
    }

    /**
     * The plate being taken at tick k: the place of its own middle and its turn. In the pack until TAKE_LIFT0 (`pack`
     * is the pack's pose, `centre` the plate's middle in the pack's space), straight up out of it, then over to `chest`.
     */
    static ShieldAnim.Pose plate(ShieldAnim.Pose out, ShieldAnim.Pose pack, Vector3f centre, ShieldAnim.Pose chest, float k) {
        float lift = TAKE_LIFT * Anim.easeInOut(Anim.phase(k, TAKE_LIFT0, TAKE_LIFT1));
        Vector3f v = pack.rot.transform(new Vector3f(centre.x, centre.y + lift, centre.z));
        ShieldAnim.Pose from = new ShieldAnim.Pose();
        from.x = pack.x + v.x;
        from.y = pack.y + v.y;
        from.z = pack.z + v.z;
        from.rot.set(pack.rot);
        return mix(out, from, chest, Anim.easeInOut(Anim.phase(k, TAKE_CHEST0, TAKE_CHEST1)));
    }

    /** how far (blocks) a station just taken up has gone down out of the hands at tick k; stays: its item is in the hand, it is carried on */
    static float stow(float k, boolean stays) {
        return stays ? 0 : STOW_DROP * Anim.easeInOut(Anim.phase(k, STOW0, STOW1));
    }
}
