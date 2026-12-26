package com.portvalkyrie.m6s.match;

import com.portvalkyrie.m6s.rappel.Rappel;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;

/**
 * Siege's low crouch (2026-11-16): in the Siege mode (match/SiegeMode) the crouch is a deep squat, low enough that a
 * player squatting behind the deployable shield (1.25 blocks: siege/DeployShieldBlock.HEIGHT) is wholly behind it from
 * the front, eyes included. It is the player's real size, not only a picture: the hitbox (vanilla's one box, which
 * bullets are tested against), the eye height (the first-person camera, TACZ's muzzle: its bullet is born at the
 * shooter's eye, the interact and melee rays, match/Lean.eye) and the third-person pose (client/LowCrouchClient)
 * all follow from the same two numbers here.
 * <ul>
 *   <li>{@link #HEIGHT} 1.15 (vanilla's crouch 1.5, standing 1.8): 0.10 under the shield's top edge.</li>
 *   <li>{@link #EYE} 1.0 (vanilla's crouch 1.27): 0.25 under the top edge, so the eyes are behind the plates too (the
 *   glazed strips, 0.22 to 1.16 high, are at eye level).</li>
 *   <li>The width is vanilla's, 0.6 (the shield is 1.21 wide: 0.3 to spare each side when squatting behind its middle).</li>
 * </ul>
 * How: mixin/PlayerSizeMixin makes Player.getDimensions(CROUCHING) and its eye height these while {@link #applies}, on
 * both sides (the server's box is the one bullets meet; each client's the one it draws and predicts with). Vanilla's
 * own pose logic does the rest: the crouch is still Pose.CROUCHING (C, toggled by the Siege key profile); standing up
 * needs room for the standing box, and where there is none (under something 1.15 to 1.8 high) the player stays in the
 * low crouch instead of being pushed into a wall (canEnterPose(CROUCHING) asks this same smaller box). Nothing else
 * is sized: vanilla's crouch table is untouched for everyone outside the mode.
 * <p>
 * Who does not get it (the priority table, tools/shieldcrouch_tests.md): anyone outside the mode; on the rope
 * (rappel/Rappel: C is the flip there, its upside-down eye height is Rappel.onSize's, later in the same size event);
 * riding a seat (the vault, a window entry: they force the sneak off anyway); flying; a spectator. A deploy that holds
 * the sneak down (the shield's set-down, client/ShieldClient) crouches low like any other crouch in the mode. ParCool's
 * crawl is its own pose (not CROUCHING): untouched. Driving a drone or watching a camera leaves the body as it was.
 */
public final class LowCrouch {
    /** the low crouch's height and eye height (blocks) */
    public static final float HEIGHT = 1.15f, EYE = 1.0f, WIDTH = 0.6f;
    private static final EntityDimensions SIZE = EntityDimensions.scalable(WIDTH, HEIGHT);

    private LowCrouch() {
    }

    /** this player crouches low now, if they crouch at all (both sides) */
    public static boolean applies(Player p) {
        return SiegeMode.on(p) && !p.isSpectator() && !p.getAbilities().flying && !p.isPassenger() && Rappel.of(p) == null;
    }

    /** the size for `pose`, or null: vanilla's (PlayerSizeMixin) */
    public static EntityDimensions size(Player p, Pose pose) {
        return pose == Pose.CROUCHING && applies(p) ? SIZE : null;
    }

    /** the eye height for `pose`, or NaN: vanilla's (PlayerSizeMixin) */
    public static float eye(Player p, Pose pose) {
        return pose == Pose.CROUCHING && applies(p) ? EYE : Float.NaN;
    }

    /** squatting low right now (the pose is synced: every client knows it of everyone it sees) */
    public static boolean low(Player p) {
        return p.getPose() == Pose.CROUCHING && applies(p);
    }
}
