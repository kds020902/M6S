package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import net.minecraft.sounds.SoundEvent;

import java.util.function.Supplier;

/**
 * What a deploy or an install sounds like as it goes: pieces cut from the user's siege clips (tools/make_siege_sounds.py),
 * each at the tick of the action it belongs to. The ticks are the action's own (DeployClient's and GadgetItem's
 * constants): nothing here changes how long anything takes.
 * <p>
 * The server only says which set began, for whom and which attempt (DeployMessage, CueMessage); every client plays the
 * pieces itself, as one bundle per player and attempt (client/SoundCues), so a cancel stops that bundle and no other.
 */
public enum Cues {
    /**
     * the 40 tick reinforcement, wall and hatch (DeployClient's shares): the folded unit down on the floor at PLACED
     * (6), unfolding from GRIP to TOP (9 to 24: the 0.84 s rise piece ends at 25.8), the lever's clank on LOCK (30)
     */
    REINFORCE(new Cue(6, M6S.REINFORCE_CONTACT, 1f), new Cue(9, M6S.REINFORCE_RISE, 1f),
            // the piece opens 0.18 s before its hardest hit: begun at 26, that hit is on 30
            new Cue(26, M6S.REINFORCE_LOCK, 1f)),
    /** the 60 tick barricade: SLAP 10, the boards down by DOWN 30, the nails at SHOT1 34 and SHOT2 44, the fist at KNOCK 52 */
    BARRICADE(new Cue(10, M6S.BARRICADE_SLAP, 1f), new Cue(20, M6S.BARRICADE_UNFOLD, 1f), new Cue(34, M6S.BARRICADE_SHOT1, 1f),
            new Cue(44, M6S.BARRICADE_SHOT2, 1f), new Cue(52, M6S.BARRICADE_KNOCK, 1f)),
    /**
     * The 20 tick breach charge. 2026-11-16, the user's selected set: its SheetCharge_Deployed_V2 (one of the four
     * variations of the default surface), whole, from the moment it is on the wall (BREACH_CONTACT 6). It replaces
     * the two cuts made from the older mixed clip (m6s:breach_install at 6, m6s:breach_press at 18).
     */
    BREACH(new Cue(GadgetItem.BREACH_CONTACT, M6S.S17_BREACH_DEPLOYED, 1f)),
    /**
     * The 40 tick hard breach, from the user's own two clips: stuck on the wall at HARD_CONTACT 8 (0.35 s, over by 15),
     * then the install as one piece from the first corner's tick (15): 1.01 s, its two presses peaking at ticks 16.6
     * and 25.4 (corners 1 and 3), quiet again by 35 (HARD_DONE 34). One after the other, never both at once; the four
     * corner clicks cut from the older clip are gone from here.
     */
    // 2026-11-15: back to the 2026-11-14 set (contact + four corner clicks cut from thermite_install.ogg), the user's choice
    HARD(new Cue(GadgetItem.HARD_CONTACT, M6S.HARD_INSTALL_CONTACT, 1f), new Cue(GadgetItem.HARD_CORNERS[0], M6S.HARD_INSTALL_CORNER1, 1f),
            new Cue(GadgetItem.HARD_CORNERS[1], M6S.HARD_INSTALL_CORNER2, 1f), new Cue(GadgetItem.HARD_CORNERS[2], M6S.HARD_INSTALL_CORNER3, 1f),
            new Cue(GadgetItem.HARD_CORNERS[3], M6S.HARD_INSTALL_CORNER4, 1f)),
    /**
     * The 20 tick cluster charge. 2026-11-16, the selected set's ClusterCharge_Plant, whole and once (2.1 s: a click,
     * two heavy presses 0.43 and 0.88 s in, a rattle and beeps from 1.6 s). Begun at tick 2 its first press is on
     * the wall contact (tick 10, where m6s:cluster_stick, a cut of this same recording, was) and the second as it is
     * armed; the end rings out over the placed charge (m6s:cluster_arm is no longer played there).
     */
    CLUSTER(new Cue(2, M6S.S17_CLUSTER_SET, 1f)),
    /**
     * The 18 tick deployable shield (the selected set; client/ShieldAnim's motion, the 2026-11-17 order): first
     * DeployableShield_Plant as the folded unit's foot meets the floor (GadgetItem.SHIELD_PLANT, 9), then
     * DeployableShield_Expand (one of its five) as the grips and the top plate are pulled up out of it, the base staying
     * on the floor (GadgetItem.SHIELD_EXPAND, 10: the clips are 0.9 to 1.2 s, the pull 7 ticks to 17, the rest rings out
     * over the standing shield). Not the old 8 / 14 (Expand before Plant: the plates dropped to the floor). Plant is a
     * switch by surface in the original: SHIELD_WOOD on a wooden floor, SHIELD (the default surface's group) on any other.
     * PickUp is the server's, when it is taken (ShieldPickup.take); Equip and Unequip when the kit comes into and leaves
     * the hand (GadgetDraw); Destruction when it is knocked down (Breakables.destroyShield). One table: these ticks are
     * ShieldAnim's, not copied from any older script.
     */
    // (in tick order: client/SoundCues plays a set's cues front to back)
    SHIELD(new Cue(GadgetItem.SHIELD_PLANT, M6S.S17_SHIELD_SET, 1f), new Cue(GadgetItem.SHIELD_EXPAND, M6S.S17_SHIELD_EXPAND, 1f)),
    SHIELD_WOOD(new Cue(GadgetItem.SHIELD_PLANT, M6S.S17_SHIELD_SET_WOOD, 1f), new Cue(GadgetItem.SHIELD_EXPAND, M6S.S17_SHIELD_EXPAND, 1f)),
    /**
     * Rook's armour pack set down (30 ticks, 2026-11-16): ArmorCrate_Plant, whole and once. The clip's first heavy hit is
     * 0.2-0.35 s in and its next 0.9 s in: begun at PACK_CUE (6) the first is on the bag meeting the floor (PACK_DOWN
     * 11) and the second in the middle of the cover opening (PACK_LID0 21 .. PACK_LID1 27). Measured, not listened to.
     */
    PACK_SET(new Cue(GadgetItem.PACK_CUE, M6S.S17_PACK_SET, 1f)),
    /**
     * A plate taken from the pack (ArmorPlates.TAKE 60 ticks): ArmorCrate_Entry as the hand goes in, _Interact as the
     * plate is gripped and lifted out, _Exit as it goes onto the chest. One after the other, each once; which stage
     * each belongs to is read from the names (the bank has them as three separate events with nothing between them).
     */
    PACK_TAKE(new Cue(ArmorPlates.ENTRY, M6S.S17_PACK_ENTRY, 1f), new Cue(ArmorPlates.INTERACT, M6S.S17_PACK_INTERACT, 1f),
            new Cue(ArmorPlates.EXIT, M6S.S17_PACK_EXIT, 1f)),
    /**
     * The Kona station set down (24 ticks): KonaStation_Deploy, whole and once from tick 0. Its hits: 0.75 s (the legs
     * on the floor, KONA_DOWN 15) and, the loudest, 2.2 s: 44 ticks in, which is when the station set down at 24 is
     * armed (KonaEntity.ARM 20 ticks after it stands).
     */
    KONA_SET(new Cue(0, M6S.S17_KONA_DEPLOY, 1f)),
    /** The Kona station taken up (Kona.PICK 20 ticks): KonaStation_PickUp from tick 0; its hit, 0.93 s in, is the lift. */
    KONA_PICK(new Cue(0, M6S.S17_KONA_PICKUP, 1f)),
    /**
     * Mira's Black Mirror put into a wall (BlackMirror.HOLD 60 ticks): OneWayMirror_Plant, whole and once, both of its
     * layers together (the event plays two sounds: A the hits, B a quiet mechanical bed). Measured 2026-11-17 (not
     * listened to; onset / peak, ticks of the hold with the clip begun at BlackMirror.CUE 5): A 5.7/6.6, 26.0/26.9,
     * 41.1/44.3, 57.3/59.1; B 5.9/6.1, 23.1/23.2, 35.3/35.4, 63.8/64.0. The frame meets the wall at CONTACT 7, the right
     * hand presses at PRESS_A 26 and PRESS_B 43 (pistons in, pins driven), the lock shuts at LOCK 58 (client/MirrorAnim),
     * and the wall opens at 60; B's last hit and the tail ring on over the placed mirror (done never cuts).
     * 2026-11-26, the user's decision (the install must not just click and be done): the mirror's ejection sound once as
     * it finishes. Deployed_Piston is a cue of this hold at BlackMirror.DEPLOYED 54 (so a cancelled install stops it and
     * nothing more plays; measured: its loud part is ticks 54.2 to 56.2, before A's lock hit rises at 57.3), and
     * Deployed_Explosion's four layers are the server's at the tick the wall is cut (BlackMirror.place, from the same
     * point). The canister going off and the glass thrown out (BlackMirror.requestEject / popDue) play the same events
     * as before. Until this date neither Deployed event was part of the putting in.
     * Checked again 2026-11-17 (check 10, out/check10_20261117/mirror_set_timeline.png, still not listened to): A's 4th
     * hit rises at 57.5 and peaks at 59.1, ringing past 60 to ~70; B's last at 63.8; done (CueMessage DONE ->
     * SoundCues.done) only closes the bundle, nothing stops it; it sounds from BlackMirror.cuePoint, 33/128 of a block out
     * of the wall's cell on the installer's side (in the room, not in the wall; 2026-12-23: 35 to 39/128 for a thin soft
     * wall, whose seat the odd number names). Nothing found to fix in the code; no clip added.
     */
    MIRROR_SET(new Cue(BlackMirror.CUE, M6S.S17_MIRROR_SET_A, 1f), new Cue(BlackMirror.CUE, M6S.S17_MIRROR_SET_B, 1f),
            new Cue(BlackMirror.DEPLOYED, M6S.S17_MIRROR_EJECT_PISTON, 1f)),
    /**
     * A Black Mirror's canister worked by hand (BlackMirror.EJECT_HOLD, 20 ticks): no clip. The set has nothing for
     * the hand on the valve; its two Deployed events are what the canister does once it goes off, played by the server
     * at that moment (Piston) and at the glass's pop (Explosion's four layers). The start message is here for where
     * the hands go (client/MirrorClient: its point is the valve), and its stop for when they come off.
     */
    MIRROR_EJECT(),
    /**
     * A MARKED Ash launcher being reloaded (2026-11-25, siege/AshRounds.onReload): the weapon bank's reload clip (cache
     * 3010007093, the user's decision), whole and once from the tick the server lets the reload begin. Its bundle is the
     * reload: a reload broken off (the launcher put away, TACZ's cancel, death, the round's end) is this bundle's cancel,
     * which stops the clip; one that runs out closes it and cuts nothing. The one set that moves with its player
     * ({@link #follows}). Last in the list, so no older set's number (CueMessage) changed.
     */
    ASH_RELOAD(new Cue(0, M6S.S17_ASH_RELOAD, 1f));

    public record Cue(int tick, Supplier<SoundEvent> sound, float volume) {
    }

    /** this set's pieces sound from the player as they move (client/SoundCues), not from the point its start names */
    public boolean follows() {
        return this == ASH_RELOAD;
    }

    public final Cue[] cues;

    Cues(Cue... cues) {
        this.cues = cues;
    }

    private static int attempts;

    /**
     * The server's number for one deploy or install, sent in its start and its stop. One count for all of them: a
     * player's barricade and their next charge can never share a number, so no client can take one for the other.
     */
    public static int nextAttempt() {
        return ++attempts;
    }

    public static Cues of(Deploys.Kind kind) {
        return kind == Deploys.Kind.BARRICADE ? BARRICADE : REINFORCE;
    }
}
