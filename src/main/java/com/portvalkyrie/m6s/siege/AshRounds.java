package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.match.Rounds;
import com.portvalkyrie.m6s.net.AbilityMessages;
import com.portvalkyrie.m6s.net.CueMessage;
import com.portvalkyrie.m6s.net.M6SNet;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.event.common.GunFinishReloadEvent;
import com.tacz.guns.api.event.common.GunReloadEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import com.tacz.guns.api.event.server.AmmoHitBlockEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.entity.EntityKineticBullet;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ash's breaching rounds (R6, attackers; 2026-11-16) on the launcher that is already in the game: the Ash launcher of
 * {@link BlackMirror#LAUNCHERS} (the one place it is named), its own model, animations and sounds. Nothing of the gun
 * is new: the datapack hands that gun to the attacker who chose the ability with {@link #NBT} on the stack, one round
 * in it and two in reserve as the gun's own dummy ammunition (DummyAmmo: TACZ then reloads from that alone, never from
 * the inventory). Only a stack so marked ({@link #marked}) is Ash's; the same gun unmarked, and every other gun, keep
 * their own behaviour.
 * <p>
 * <b>Shots</b> (the server's count, by player and round, {@link #SHOTS}): TACZ asks GunShootEvent before it takes the
 * round out of an open-bolt gun, so a refused shot ({@link #onShoot}) costs nothing and fires nothing. In a match (the
 * hostage mode running, the shooter tagged hs_in, not creative) only an attacker (hs_att) may fire it, at most
 * {@link #SHOTS} times a round, whatever stack, death, reconnect or role change; the shooting range, creative, and
 * no match: no count. The client is told (AbilityMessages.Status) and refuses as well, so no shot is played that the
 * server will not fire.
 * <p>
 * <b>The round</b>: TACZ's flight, unchanged. Its bullet is tagged {@link #TAG} when it is made from a marked stack
 * (BulletPierceMixin). Such a round stops on the first block it meets, our wood and barricades too (BlockRayTraceMixin,
 * TaczTweaksInteractionMixin; barriers still let it by), and TACZ's block hit ({@link #onHitBlock}) is taken over:
 * no TACZ explosion, no TACZ hit effect, the bullet gone. Then, once:
 * <ul>
 *   <li>on a Black Mirror's window: BlackMirror.directHit (the pane cracks if it is whole) and nothing more;</li>
 *   <li>on any other block: it sticks there (block, face, point); {@link #FUSE} ticks later it breaches once
 *   (ChargeEntity.ashBreach: the breach charge's own opening, furniture, smoke, sound and blast) and is gone. The
 *   opening only on a block a breach charge may be put on (a breakable wall, floor, hatch, a barricade's board):
 *   never steel, an unbreakable wall, or a mirror's own frame, where only the blast happens. If the block it is on
 *   goes first, or the round ends, it is gone without a blast.</li>
 * </ul>
 * A round that hits a body is TACZ's as always (its explosion and everything that comes with it).
 * <p>
 * <b>Sounds</b> (2026-11-25; the clips the other tool extracted, the roles the user's decisions of that day; M6S.S17_ASH_*
 * has the table). All of it for a marked launcher only, and each once:
 * <ul>
 *   <li>the shot, when the server lets it through ({@link #onShoot}: never for a refused one): the positional shot at
 *   the shooter for everyone else; the shooter's own clip is played by their client where the gun pack's shot would have
 *   been (mixin/AshGunSoundMixin: the client refuses what the server refuses, see above), so it is on the frame they
 *   fire and never doubled by the other;</li>
 *   <li>the reload, when the server lets it begin ({@link #onReload}): one clip on the player (Cues.ASH_RELOAD), stopped
 *   if the reload is broken off ({@link #reloadTick}), left to ring if it runs out;</li>
 *   <li>the contact, as the round meets its block ({@link #impact}): one of twelve, {@link #OUT} off the struck face;</li>
 *   <li>the blast, at the breach (ChargeEntity.ashBreach): three layers together, in place of the breach charge's.
 *   A mirror's pane that only cracks: the contact and the mirror's own Break, no blast. A round gone without a breach
 *   (its surface went, the round ended): nothing more.</li>
 * </ul>
 * The gun pack's own shot and reload sounds are kept off for the marked launcher alone (mixin/AshGunSoundMixin on the
 * holder's client, mixin/AshGunSoundSendMixin for what TACZ sends everyone else). Volumes are the clips' own: a volume
 * above 1 here is reach only (Minecraft never plays louder than the file).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AshRounds {
    /** 애쉬 유탄 라운드당 발사 상한 (1장전 + 2예비, +1 상향 반영) */
    public static final int SHOTS = 4, FUSE = 30;
    /** the breach: how deep it opens (the breach charge's 2), and its blast (the breach charge's own numbers) */
    public static final int DEPTH = 2;
    public static final double LETHAL = 1.5, REACH = 4.5;
    public static final float NEAR = 0.5f;
    /** the stack's mark and the bullet's tag */
    public static final String NBT = "M6sAsh", TAG = "m6s_ash";
    /**
     * How far the sounds reach (the clip's attenuation_distance in sounds.json times this; above 1 it is reach, not
     * gain): the shot 32 x 2 = 64 blocks (TACZ's DefaultGunFireSoundDistance, as far as every other gun is heard), the
     * blast 24 x 2 = 48 (the breach charge's own blast); the contact 16 and the reload 12 at 1.
     */
    public static final float FIRE_REACH = 2f, BLAST_REACH = 2f;
    /**
     * how far off the struck face (blocks), on the shooter's side, the contact and the blast sound: more than the 1/8
     * block a sound packet rounds a position to, so never in the wall's plane (BlackMirror.BREAK_OUT's reason)
     */
    public static final double OUT = 0.2;

    /** a round stuck on a block, waiting */
    private static final class Stuck {
        final ResourceKey<Level> dim;
        final BlockPos pos;
        final Direction face;
        final Vec3 hit;
        @Nullable
        final UUID owner;
        int age;

        Stuck(ResourceKey<Level> dim, BlockPos pos, Direction face, Vec3 hit, @Nullable UUID owner) {
            this.dim = dim;
            this.pos = pos;
            this.face = face;
            this.hit = hit;
            this.owner = owner;
        }
    }

    private static final List<Stuck> STUCK = new ArrayList<>();
    /** shots fired this round, by shooter (cleared with the round) */
    private static final Map<UUID, Integer> FIRED = new HashMap<>();
    /** the marked launcher's reloads under way, by player: the reload's sound bundle (CueMessage) and the tick it began */
    private static final Map<UUID, int[]> RELOADS = new HashMap<>();

    /** the client's own state, as the server last said: may fire a marked launcher; shots left (-1 not counted) */
    public static volatile boolean clientAllowed = true;
    public static volatile int clientLeft = -1;

    private AshRounds() {
    }

    /** this stack is Ash's: the Ash launcher, marked */
    public static boolean marked(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasTag() || !stack.getTag().getBoolean(NBT)) {
            return false;
        }
        IGun gun = IGun.getIGunOrNull(stack);
        return gun != null && BlackMirror.cracksGlass(gun.getGunId(stack));
    }

    public static boolean isAsh(@Nullable Entity bullet) {
        return bullet != null && bullet.getTags().contains(TAG);
    }

    static boolean inMatch(ServerPlayer p) {
        return Rounds.live() && p.getTags().contains("hs_in") && !p.getAbilities().instabuild
                && !p.getTags().contains(SiegeEvents.RANGE_TAG);
    }

    /** may fire a marked launcher at all now */
    public static boolean allowed(ServerPlayer p) {
        return !inMatch(p) || p.getTags().contains("hs_att");
    }

    /** shots left this round (-1: not counted) */
    public static int left(ServerPlayer p) {
        return inMatch(p) ? Math.max(0, SHOTS - FIRED.getOrDefault(p.getUUID(), 0)) : -1;
    }

    // ---------------------------------------------------------------- shots

    /** last, so that a shot someone else refuses is not counted */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onShoot(GunShootEvent event) {
        if (!marked(event.getGunItemStack()) || !(event.getShooter() instanceof Player shooter)) {
            return;
        }
        if (!event.getLogicalSide().isServer()) {
            if (!clientAllowed || clientLeft == 0) {
                event.setCanceled(true);
            }
            return;
        }
        if (!(shooter instanceof ServerPlayer p)) {
            return;
        }
        if (!allowed(p)) {
            event.setCanceled(true);
            p.displayClientMessage(Component.translatable("message.m6s.ash.attackers_only").withStyle(ChatFormatting.RED), true);
            return;
        }
        if (inMatch(p)) {
            int fired = FIRED.getOrDefault(p.getUUID(), 0);
            if (fired >= SHOTS) {
                event.setCanceled(true);
                p.displayClientMessage(Component.translatable("message.m6s.ash.no_shots").withStyle(ChatFormatting.RED), true);
                AbilityMessages.Status.send(p, -1);
                return;
            }
            FIRED.put(p.getUUID(), fired + 1);
            AbilityMessages.Status.send(p, -1);
        }
        // let through: the positional shot, at the shooter, to everyone but the shooter (theirs is their client's, at once)
        p.serverLevel().playSound(p, p.getX(), p.getEyeY(), p.getZ(), M6S.S17_ASH_FIRE.get(), SoundSource.PLAYERS, FIRE_REACH, 1f);
    }

    // ---------------------------------------------------------------- the reload's sound

    /**
     * TACZ's server lets a marked launcher's reload begin (its GunReloadEvent: after its own tests, before the state is
     * set; last, so one that someone else refuses is silent): the reload clip, once, as a bundle on the player.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onReload(GunReloadEvent event) {
        if (!event.getLogicalSide().isServer() || !(event.getEntity() instanceof ServerPlayer p) || !marked(event.getGunItemStack())) {
            return;
        }
        reloadOver(p, true);        // one still open (it cannot be: TACZ refuses a reload during a reload): never two
        int attempt = Cues.nextAttempt();
        RELOADS.put(p.getUUID(), new int[]{attempt, p.tickCount});
        M6SNet.sendAround(p, CueMessage.start(p.getId(), attempt, Cues.ASH_RELOAD, p.getX(), p.getEyeY(), p.getZ()));
    }

    /** TACZ's server: the reload ran out (never posted for one broken off): the bundle closes, nothing is cut */
    @SubscribeEvent
    public static void onReloaded(GunFinishReloadEvent event) {
        if (event.getLogicalSide().isServer() && event.getEntity() instanceof ServerPlayer p) {
            reloadOver(p, false);
        }
    }

    private static void reloadOver(ServerPlayer p, boolean cancelled) {
        int[] r = RELOADS.remove(p.getUUID());
        if (r != null) {
            M6SNet.sendAround(p, CueMessage.stop(p.getId(), r[0], cancelled));
        }
    }

    /**
     * A reload whose sound is playing and that is no longer one (TACZ's own state: the launcher put away, its cancel,
     * a start its script refused; or the player dead): broken off, the clip stops. From the tick after it began: the
     * event comes before TACZ sets the state.
     */
    private static void reloadTick(ServerPlayer p) {
        int[] r = RELOADS.get(p.getUUID());
        if (r == null || p.tickCount == r[1]) {
            return;
        }
        if (!p.isAlive() || !marked(p.getMainHandItem()) || !IGunOperator.fromLivingEntity(p).getDataHolder().reloadStateType.isReloading()) {
            reloadOver(p, true);
        }
    }

    // ---------------------------------------------------------------- the round

    /**
     * TACZ's block hit of an Ash round: taken over here (no TACZ explosion, no hit effect), the bullet gone. First, so
     * that TACZ's own listeners (its glass breaking, DestroyGlassBlock) see it cancelled and leave the block for the round.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHitBlock(AmmoHitBlockEvent event) {
        EntityKineticBullet bullet = event.getAmmo();
        if (!isAsh(bullet) || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        event.setCanceled(true);
        bullet.discard();
        Entity owner = bullet.getOwner();
        impact(level, event.getHitResult(), owner == null ? null : owner.getUUID());
    }

    /**
     * where an Ash round struck: its contact sounds; a mirror's window cracks (its own Break, and that is all: no blast),
     * anything else has the round stuck on it
     */
    static void impact(ServerLevel level, BlockHitResult hit, @Nullable UUID owner) {
        BlockPos pos = hit.getBlockPos();
        BlockState s = level.getBlockState(pos);
        Vec3 at = hit.getLocation();
        // the contact: one of the twelve (the packet's seed picks: the same on every client), once, just off the struck face
        Direction f = hit.getDirection();
        level.playSound(null, at.x + f.getStepX() * OUT, at.y + f.getStepY() * OUT, at.z + f.getStepZ() * OUT, M6S.S17_ASH_CONTACT.get(),
                SoundSource.PLAYERS, 1f, 1f);
        if (s.getBlock() instanceof BlackMirrorBlock && BlackMirror.onGlass(level, pos, at)) {
            BlackMirror.directHit(level, pos, at);       // once: a cracked pane does nothing more (BlackMirror.shatter)
            return;
        }
        STUCK.add(new Stuck(level.dimension(), pos.immutable(), hit.getDirection(), at, owner));
        level.sendParticles(ParticleTypes.SMOKE, at.x, at.y, at.z, 6, 0.05, 0.05, 0.05, 0.01);
        level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 4, 0.05, 0.05, 0.05, 0.1);
    }

    /** the block a stuck round is on is still there to hold it (a barricade: the board under it) */
    private static boolean holds(ServerLevel level, Stuck r) {
        BlockState s = level.getBlockState(r.pos);
        if (s.isAir() || s.getCollisionShape(level, r.pos).isEmpty()) {
            return false;
        }
        return !(s.getBlock() instanceof BarricadeBlock)
                || ChargeEntity.boardBehind(level, r.face, ChargeEntity.Kind.BREACH, ChargeEntity.attachmentPoint(level, r.pos, r.face, ChargeEntity.Kind.BREACH, r.hit));
    }

    /** a breach charge may be put on this block: then the round opens it (else only its blast) */
    private static boolean opens(ServerLevel level, Stuck r) {
        BlockState s = level.getBlockState(r.pos);
        if (s.getBlock() instanceof BlackMirrorBlock) {          // what is left of a soft wall round a Black Mirror opens as that wall
            return BlackMirror.softWall(level, r.pos, r.face, r.hit);
        }
        if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(s)) {   // the pilot soft wall opens as a breach charge's box opens it (not through steel)
            return !com.portvalkyrie.m6s.siege.softwall.SoftWall.reinforced(level, r.pos);
        }
        if (com.portvalkyrie.m6s.siege.softwall.SoftFloor.partial(level, r.pos)) {      // 일부만 뜯긴 마루
            return true;
        }
        if (!(s.getBlock() instanceof BreakableBlock)) {
            return false;
        }
        return !(s.getBlock() instanceof BarricadeBlock)
                || ChargeEntity.boardBehind(level, r.face, ChargeEntity.Kind.BREACH, ChargeEntity.attachmentPoint(level, r.pos, r.face, ChargeEntity.Kind.BREACH, r.hit));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || STUCK.isEmpty()) {
            return;
        }
        MinecraftServer server = event.getServer();
        for (Iterator<Stuck> it = STUCK.iterator(); it.hasNext(); ) {
            Stuck r = it.next();
            ServerLevel level = server.getLevel(r.dim);
            if (level == null || !level.isLoaded(r.pos) || !holds(level, r)) {
                it.remove();                              // its surface went first: gone, no blast
                continue;
            }
            r.age++;
            if (r.age % 6 == 0) {
                level.sendParticles(ParticleTypes.SMOKE, r.hit.x, r.hit.y, r.hit.z, 1, 0.02, 0.02, 0.02, 0.005);
            }
            if (r.age >= FUSE) {
                it.remove();                              // first: whatever the breach does, it is this round's only one
                Vec3 at = ChargeEntity.attachmentPoint(level, r.pos, r.face, ChargeEntity.Kind.BREACH, r.hit);
                ChargeEntity.ashBreach(level, r.pos, r.face, at, r.owner, opens(level, r) ? DEPTH : 0, LETHAL, REACH, NEAR);
            }
        }
    }

    // ---------------------------------------------------------------- rounds

    /** a round begins or ends: the rounds still stuck are gone without a blast, everyone's shots start again */
    public static void roundReset(MinecraftServer server) {
        STUCK.clear();
        FIRED.clear();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            reloadOver(p, true);
            AbilityMessages.Status.send(p, -1);
        }
        RELOADS.clear();
    }

    /** a player's client is told when what it may do with the launcher changes (their tags, a round) */
    private static final Map<UUID, Long> SENT = new HashMap<>();

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) {
            return;
        }
        reloadTick(p);
        if (p.tickCount % 10 != 0) {
            return;
        }
        long key = ((long) (allowed(p) ? 1 : 0) << 40) | ((long) (left(p) + 1) << 20) | (AdrenalSurge.usesLeft(p) + 1);
        Long was = SENT.get(p.getUUID());
        if (was == null || was != key) {
            AbilityMessages.Status.send(p, -1);
        }
    }

    /** (AbilityMessages.Status.send) what this player's client was last told */
    public static void sent(ServerPlayer p) {
        SENT.put(p.getUUID(), ((long) (allowed(p) ? 1 : 0) << 40) | ((long) (left(p) + 1) << 20) | (AdrenalSurge.usesLeft(p) + 1));
    }

    @SubscribeEvent
    public static void onLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        SENT.remove(event.getEntity().getUUID());
        RELOADS.remove(event.getEntity().getUUID());      // their clients drop the bundle with the player (client/SoundCues)
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        STUCK.clear();
        FIRED.clear();
        SENT.clear();
        RELOADS.clear();
    }
}
