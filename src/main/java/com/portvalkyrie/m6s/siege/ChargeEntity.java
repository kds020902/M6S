package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * A charge stuck on a wall or floor face.
 * BREACH (R6's soft breach): waits on the wall for its detonator, then blows a 3x3 hole in wood, concrete or a
 * barricade (not steel).
 * HARD (hard breacher): waits for its detonator too; on the press the thermite burns through as it always did (the
 * selected set's Activation from the press for {@link #HARD_FUSE} ticks, then its Explo; 2026-11-16), then the same hole through anything, steel included.
 * CLUSTER (remote charge, R6's Fuze): waits for its detonator like the others; on the press it punches a one-block
 * hole and launches {@link #GRENADES} grenades ({@link ClusterGrenadeEntity}) from the wall's far face, one every
 * {@link #GRENADE_GAP} ticks, fanned from the placer's left to right (straight through a floor, a little spread).
 * It goes on steel too: there it drills {@link #DRILL} ticks first ({@link #DRILLING}, a tip out of the far face:
 * {@link ClusterDrillEntity}) and the steel stays whole, the grenades leaving from its far face.
 * The waiting ones go off one per press of their placer's detonator (the charge item in hand, {@link #detonateNext}),
 * oldest first. Until then they stay, unless the round changes, the wall under them goes, or (the soft breach and
 * the cluster, as in R6) a defender shoots or hits one: then it is gone without going off. The cluster can be
 * broken while it drills or fires as well: the grenades not yet out are lost, but one broken while drilling still
 * gets one grenade through.
 */
public class ChargeEntity extends Entity {
    public enum Kind { BREACH, HARD, CLUSTER }

    /** counting down on its own fuse (none does now; a cluster saved by an older version) */
    public static final int COUNTING = 0;
    /** on the wall, waiting for its placer's detonator */
    public static final int WAITING = 1;
    /** set off: {@link #TRIGGER} ticks to the bang (the hard breach {@link #HARD_FUSE}) */
    public static final int SET_OFF = 2;
    /** the detonator's press to the bang (R6: the click, about 0.3 s, the boom) */
    public static final int TRIGGER = 6;
    /** the hard breach burns 2.95 s from the press (the set's Activation holds its level for 3.0 s); then the wall goes */
    public static final int HARD_FUSE = 59;
    /** the cluster on steel, drilling through: {@link #DRILL} ticks to its first grenade */
    public static final int DRILLING = 3;
    /** the cluster launching its grenades */
    public static final int FIRING = 4;
    public static final int DRILL = 60;
    /**
     * The cluster on Mira's Black Mirror itself (its glass or frame: Siege's Y6S3 note lets Fuze go on it and says it
     * takes longer to get through): drilled like steel, for this long (a Minecraft number: no source gives one). The
     * grenades leave from its far face (BlackMirror.fuzeDrill). 2026-11-17 (check 10, Ubisoft's Y8S3 Designer's Notes:
     * the bulletproof glass breaks when the drill succeeds, not when the charge goes on): when the drill gets through, the
     * mirror's pane cracks, once (BlackMirror.fuzeThrough); a cluster broken or taken off before that cracks nothing.
     */
    public static final int DRILL_MIRROR = 80;
    /** the cluster's grenades, the ticks between two, and from the hole to the first */
    public static final int GRENADES = 5, GRENADE_GAP = 10, FIRST_GRENADE = 2;
    /** 벽 집속탄 부채꼴 확산(간격 +1.5블록 상향: FAN 60->92, LAUNCH_SPEED 0.36->0.45) */
    public static final double FAN = 92, DIP = 8, LAUNCH_SPEED = 0.45;
    /** 바닥·천장 집속탄 확산(간격 +1.5블록 상향: FLOOR_SPEED 0.30->0.38, FLOOR_SPREAD 0.25->0.55) */
    public static final double FLOOR_SPEED = 0.38, FLOOR_SPREAD = 0.55;
    /** the cluster as it sits on the face: half its width and height, and how far it stands out (its hit box) */
    public static final double CLUSTER_HALF = 0.26, CLUSTER_OUT = 0.25;

    private static final EntityDataAccessor<Integer> KIND = SynchedEntityData.defineId(ChargeEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Direction> FACE = SynchedEntityData.defineId(ChargeEntity.class, EntityDataSerializers.DIRECTION);
    /** who put it on (clients count each player's waiting charges for the detonator in their hand) */
    private static final EntityDataAccessor<Optional<UUID>> OWNER = SynchedEntityData.defineId(ChargeEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Integer> STATE = SynchedEntityData.defineId(ChargeEntity.class, EntityDataSerializers.INT);
    /** waiting in an enemy jammer's field right now (siege/Jammer; worked out every tick, never saved): no press reaches it */
    private static final EntityDataAccessor<Boolean> JAMMED = SynchedEntityData.defineId(ChargeEntity.class, EntityDataSerializers.BOOLEAN);

    /** placed first, set off first */
    public static final Comparator<ChargeEntity> ORDER = Comparator.<ChargeEntity>comparingLong(c -> c.placed).thenComparingInt(Entity::getId);

    private BlockPos anchor = BlockPos.ZERO;
    private int fuse = 40;
    /** the cluster's grenades still to go, and the wall's thickness they leave behind (blocks, taken when it fires) */
    private int shots;
    /** the cluster's drill, ticks in all (DRILL on steel, DRILL_MIRROR on a Black Mirror) */
    private int drillTotal = DRILL;
    private int depth = 1;
    /** with depth: how far inside its cell's face the charge sat (inset(); a barricade's panel) */
    private double inset;
    /** game time it went on (the order the detonator sets them off in) */
    private long placed;
    /** the hostage mode's round it went on in (-1 outside the mode): a new round takes it away */
    private int round = -1;
    /** the placer's team when it went on: its own side can't shoot it off */
    private String team = "";
    /** tickCount when it was set off (both sides: the hard breach's cut glows through by it) */
    private int setOffTick;
    /** a hard breach is going off right now (server thread): every other sound is dropped (GadgetEvents.onSound) */
    private static boolean quiet;

    public static boolean quiet() {
        return quiet;
    }

    public ChargeEntity(EntityType<? extends ChargeEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    /** a breach or hard breach charge on the wall: 1 block across, 1.5 up the wall (half sizes) */
    public static final double HALF_W = 0.5;
    public static final double HALF_H = 0.75;

    public static ChargeEntity place(ServerLevel level, BlockPos anchor, Direction face, Kind kind, Player owner, Vec3 aim) {
        ChargeEntity e = new ChargeEntity(Siege.CHARGE.get(), level);
        e.anchor = anchor.immutable();
        e.entityData.set(KIND, kind.ordinal());
        e.entityData.set(FACE, face);
        e.entityData.set(OWNER, Optional.of(owner.getUUID()));
        e.entityData.set(STATE, WAITING);
        e.fuse = TRIGGER;
        e.placed = level.getGameTime();
        e.round = round(level);
        net.minecraft.world.scores.Team t = owner.getTeam();
        e.team = t == null ? "" : t.getName();
        Vec3 c = attachmentPoint(level, anchor, face, kind, aim);
        e.setPos(c.x, c.y, c.z);
        level.addFreshEntity(e);
        // the cluster: its install clip (the selected set's Plant, Cues.CLUSTER) is still sounding and ends in its own
        // rattle and beeps; m6s:cluster_arm (a cut of the older mixed clip) is no longer played over it
        if (kind != Kind.CLUSTER) {
            if (kind == Kind.HARD) {  // the breach charge's press on (Cues.BREACH, tick 18) is still sounding: no second thud
                level.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.CHAIN_PLACE, SoundSource.PLAYERS, 1f, 0.8f);   // placeholder
            }
            // armed: a short beep (placeholder)
            level.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.8f, 1.9f);
        }
        return e;
    }

    public Kind kind() {
        return Kind.values()[Math.max(0, Math.min(2, entityData.get(KIND)))];
    }

    public Direction face() {
        return entityData.get(FACE);
    }

    public int state() {
        return entityData.get(STATE);
    }

    @Nullable
    public UUID owner() {
        return entityData.get(OWNER).orElse(null);
    }

    /** a waiting charge of `kind` that `who` put on */
    public boolean waitsFor(UUID who, Kind k) {
        return !isRemoved() && state() == WAITING && kind() == k && who.equals(owner());
    }

    public ItemStack displayItem() {
        return new ItemStack(item(kind()));
    }

    public static net.minecraft.world.item.Item item(Kind kind) {
        return switch (kind) {
            case BREACH -> Siege.BREACH_CHARGE.get();
            case HARD -> Siege.HARD_BREACH.get();
            case CLUSTER -> Siege.CLUSTER_CHARGE.get();
        };
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(KIND, 0);
        entityData.define(FACE, Direction.NORTH);
        entityData.define(OWNER, Optional.empty());
        entityData.define(STATE, COUNTING);
        entityData.define(JAMMED, false);
    }

    /** it waits in an enemy jammer's field: its detonator cannot set it off (both sides; its lamp flickers) */
    public boolean jammed() {
        return entityData.get(JAMMED);
    }

    /**
     * A waiting charge and the jammers, every tick (Jammer.blocks: the one test): the flag for the clients, and a red
     * flicker on it while it is in a field. Nothing is kept: out of the field, or the jammer gone, it is clear at once.
     */
    private void jamTick(ServerLevel level) {
        UUID who = owner();
        boolean jam = Jammer.blocks(this, who == null ? null : level.getPlayerByUUID(who));
        if (jam != jammed()) {
            entityData.set(JAMMED, jam);
        }
        if (jam && tickCount % 10 == 0) {
            level.sendParticles(net.minecraft.core.particles.DustParticleOptions.REDSTONE, getX(), getY(), getZ(), 2, 0.08, 0.08, 0.08, 0);
        }
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (key.equals(FACE) || key.equals(KIND)) {
            setBoundingBox(makeBoundingBox());
        } else if (key.equals(STATE) && state() == SET_OFF) {
            setOffTick = tickCount;
        }
    }

    // ---------------------------------------------------------------- the detonator (R6)

    /** the waiting charges of `kind` that `owner` put on, oldest first */
    public static List<ChargeEntity> waiting(ServerLevel level, UUID owner, Kind kind) {
        List<ChargeEntity> out = new ArrayList<>(level.getEntities(Siege.CHARGE.get(), c -> c.waitsFor(owner, kind)));
        out.sort(ORDER);
        return out;
    }

    /**
     * A press of the detonator (the charge item in the main hand): the player's oldest waiting charge of that kind
     * is set off. The item stack counts the charges on walls too, so one is used up now.
     */
    public static boolean detonateNext(ServerPlayer p, Kind kind) {
        ItemStack held = p.getMainHandItem();
        if (!(p.level() instanceof ServerLevel level) || !(held.getItem() instanceof GadgetItem g)
                || !g.detonated() || g.chargeKind() != kind || p.isSpectator() || !p.isAlive() || com.portvalkyrie.m6s.rappel.Rappel.isBleeding(p)) {
            return false;
        }
        List<ChargeEntity> mine = waiting(level, p.getUUID(), kind);
        if (mine.isEmpty()) {
            return false;
        }
        // R6: a charge in an enemy jammer's field gets no signal (Jammer.blocks, the one test): the oldest that does
        // goes; none does: refused (the red line, the refusal's knock), nothing used up, every charge stays on its wall
        ChargeEntity next = mine.stream().filter(c -> !Jammer.blocks(c, p)).findFirst().orElse(null);
        if (next == null) {
            GadgetItem.tell(level, p, "message.m6s.gadget.jammed", true);
            return false;
        }
        next.setOff(level);
        // the detonator's click. The breach and the cluster: the 0.30 s cut of the user's breach clip, as before (the
        // selected set's Trigger clips click 0.4 to 0.5 s in, after the 6 tick bang). The hard breach had none: the
        // set's ThermiteCharge_Trigger, over the first of its 59 ticks of burning.
        level.playSound(null, p.getX(), p.getEyeY(), p.getZ(), (kind == Kind.HARD ? M6S.S17_HARD_TRIGGER : M6S.BREACH_TRIGGER).get(),
                SoundSource.PLAYERS, 0.8f, 1f);
        if (!p.getAbilities().instabuild) {
            held.shrink(1);
        }
        return true;
    }

    /**
     * The press reached it: the soft breach's bang in TRIGGER ticks (the detonator's click is all that sounds
     * meanwhile, trigger()); the hard breach burns HARD_FUSE ticks to the user's thermite, its burst the bang
     * (nothing stops it now). The cluster: the same TRIGGER ticks to its hole and first grenade; on steel it drills
     * DRILL ticks instead, its tip out of the far face from now.
     */
    private void setOff(ServerLevel level) {
        entityData.set(JAMMED, false);     // set off: a jammer stops the press, never a burn, a drill or a fuse under way
        // steel drills; so does Mira's Black Mirror itself (and the steel left round one), the same surface the hold was checked on
        int drill = kind() != Kind.CLUSTER ? 0 : level.getBlockState(anchor).is(Siege.REINFORCED.get())
                || com.portvalkyrie.m6s.siege.softwall.SoftWall.reinforced(level, anchor) ? DRILL   // (the pilot soft wall's steel too)
                : BlackMirror.fuzeDrill(level, anchor, face(), position(), Math.max(0, -inset()));
        if (drill > 0) {
            entityData.set(STATE, DRILLING);
            fuse = drill;
            drillTotal = drill;
            setOffTick = tickCount;
            ClusterDrillEntity.spawn(level, this);
            level.playSound(null, getX(), getY(), getZ(), M6S.S17_CLUSTER_ACTIVATION.get(), SoundSource.PLAYERS, 1.5f, 1f);   // it starts to work
            return;
        }
        entityData.set(STATE, SET_OFF);
        fuse = kind() == Kind.HARD ? HARD_FUSE : TRIGGER;
        setOffTick = tickCount;
        // the hard breach burning: the selected set's Activation, played by each client on this charge from the state
        // change and stopped when the charge goes (client/Set17Sounds), as the original stops it at its Explo
    }

    /** R6: a defender can shoot or hit a soft breach charge or a cluster charge off the wall; the hard breach can't be */
    @Override
    public boolean isPickable() {
        return (kind() == Kind.BREACH || kind() == Kind.CLUSTER) && !isRemoved();
    }

    /** a shot or hit takes it off right now: the soft breach while it waits, the cluster until its last grenade is out */
    public boolean breakable() {
        return !isRemoved() && (kind() == Kind.BREACH && state() == WAITING || kind() == Kind.CLUSTER);
    }

    @Override
    public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) {
        // 하드 브리처는 방탄(breakable=false), 브리칭·클러스터 차지는 총알·적 타격에 파괴됨
        if (level() instanceof ServerLevel level && breakable()
                && (source.is(net.minecraft.tags.DamageTypeTags.IS_PROJECTILE)
                || source.getDirectEntity() instanceof net.minecraft.world.entity.projectile.Projectile
                || source.isCreativePlayer() || enemy(source.getEntity()))) {
            destroyed(level);
            return true;
        }
        return false;
    }

    /** the placer's team's name when it went on ("" for none): whose gadget it is, for the pings (match/Gadgets) */
    public String team() {
        return team;
    }

    /** 설치 당시 팀이 아닌 사람 (AI 수비는 팀 없음). 설치자도 다른 팀으로 옮겼으면 적 */
    public boolean enemy(@Nullable Entity by) {
        return by != null && Placed.enemy(by, owner(), team);
    }

    /**
     * Shot or hit off the wall: gone without going off. A cluster broken while it drills has one grenade through
     * already (R6's guaranteed puck): the middle one of its fan leaves the far face now.
     */
    public void destroyed(ServerLevel level) {
        if (isRemoved()) {
            return;
        }
        if (kind() == Kind.CLUSTER && state() == DRILLING) {
            depth = wallDepth();
            inset = inset();
            launch(level, GRENADES / 2);
        }
        level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, displayItem()), getX(), getY(), getZ(),
                12, 0.25, 0.35, 0.25, 0.05);
        level.sendParticles(ParticleTypes.SMOKE, getX(), getY(), getZ(), 8, 0.2, 0.3, 0.2, 0.01);
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 1f, 1.1f);
        lost(level, true);
    }

    /**
     * Off the wall without going off: its placer has one fewer (the item stack counts the placed ones; one already
     * set off was used up at the press).
     */
    private void lost(ServerLevel level, boolean tell) {
        UUID who = owner();
        Player p = who == null ? null : level.getPlayerByUUID(who);
        if (p != null) {
            if (state() == WAITING && !p.getAbilities().instabuild) {
                take(p, item(kind()));
            }
            if (tell) {
                GadgetItem.tell(level, p, "message.m6s.gadget." + (kind() == Kind.CLUSTER ? "cluster_destroyed" : "charge_destroyed"), false);
            }
        }
        discard();
    }

    /** one of `item` out of the player's inventory, the main hand first */
    private static void take(Player p, net.minecraft.world.item.Item item) {
        if (p.getMainHandItem().is(item)) {
            p.getMainHandItem().shrink(1);
            return;
        }
        net.minecraft.world.entity.player.Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(item)) {
                inv.getItem(i).shrink(1);
                return;
            }
        }
    }

    /** the hostage mode's round counter (the datapack's #hs_round), -1 outside it */
    private static int round(ServerLevel level) {
        net.minecraft.world.scores.Scoreboard sb = level.getScoreboard();
        net.minecraft.world.scores.Objective o = sb.getObjective("cod_var");
        return o != null && sb.hasPlayerScore("#hs_round", o) ? sb.getOrCreatePlayerScore("#hs_round", o).getScore() : -1;
    }

    /**
     * The pad as it lies on the face (1 x 1.5, a hand thick), so bullets and hits find it where it is drawn; the
     * cluster its box (about half a block square, a quarter out).
     */
    @Override
    protected net.minecraft.world.phys.AABB makeBoundingBox() {
        if (entityData == null) {
            return super.makeBoundingBox();
        }
        boolean cluster = kind() == Kind.CLUSTER;
        double hw = cluster ? CLUSTER_HALF : HALF_W, hh = cluster ? CLUSTER_HALF : HALF_H;
        Direction f = face();
        Vec3[] ax = planeAxes(f);
        Vec3 n = new Vec3(f.getStepX(), f.getStepY(), f.getStepZ());
        Vec3 p = position();
        Vec3 a = p.add(ax[0].scale(hw)).add(ax[1].scale(hh)).subtract(n.scale(0.03));
        Vec3 b = p.subtract(ax[0].scale(hw)).subtract(ax[1].scale(hh)).add(n.scale(cluster ? CLUSTER_OUT : 0.09));
        return new net.minecraft.world.phys.AABB(a, b);
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) {
            return;
        }
        if (state() == FIRING) {       // the cluster's grenades, one every GRENADE_GAP (its own cell is a hole by now)
            if (--fuse <= 0) {
                launch(level, GRENADES - shots);
                fuse = GRENADE_GAP;
                if (--shots <= 0) {
                    discard();
                }
            }
            return;
        }
        if (level.getBlockState(anchor).isAir() || com.portvalkyrie.m6s.siege.softwall.SoftWall.vacant(level, anchor) || lostBarricadeSupport(level)       // the wall (or the board) it was on is gone,
                || BlackMirror.unsupported(level, anchor, face(), position())         // or the mirror's glass it was on was thrown out,
                || lostSoftSupport(level)) {                                          // or the pilot soft wall under it shot away
            if (state() == WAITING) {
                lost(level, true);
            } else {
                discard();
            }
            return;
        }
        if (state() == WAITING) {
            jamTick(level);
            if (tickCount % 20 == 0 && round != round(level)) {   // a new round: the house is rebuilt without it
                discard();
            }
            return;
        }
        fuse--;
        if (state() == DRILLING) {
            drilling(level);
            if (fuse <= 0) {           // through: the steel stays, the grenades leave from its far face
                // on a Black Mirror's glass or frame: the drill's success cracks its pane (once; never on a cancel or a break)
                UUID who = owner();
                BlackMirror.fuzeThrough(level, anchor, face(), position(), Math.max(0, -inset()), who == null ? null : level.getPlayerByUUID(who));
                fire(0);
            }
            return;
        }
        if (state() == SET_OFF) {
            if (kind() == Kind.HARD) {   // the thermite burning through
                level.sendParticles(ParticleTypes.LAVA, getX(), getY(), getZ(), 2, 0.15, 0.15, 0.15, 0.0);
                level.sendParticles(ParticleTypes.FLAME, getX(), getY(), getZ(), 4, 0.2, 0.3, 0.2, 0.01);
                farSide(level);
            }
        } else if (fuse % 10 == 0) {   // an old cluster's own fuse: its red blink
            level.sendParticles(net.minecraft.core.particles.DustParticleOptions.REDSTONE, getX(), getY() + 0.1, getZ(), 2, 0.02, 0.02, 0.02, 0);
        }
        if (fuse <= 0) {
            detonate(level);
        }
    }

    /** The wall plane's (u, v) axes for a charge on `face`: v runs up the wall (north on floors and ceilings). */
    private static Direction[] uv(Direction face) {
        return switch (face.getAxis()) {
            case X -> new Direction[]{Direction.SOUTH, Direction.UP};
            case Z -> new Direction[]{Direction.EAST, Direction.UP};
            case Y -> new Direction[]{Direction.EAST, Direction.SOUTH};
        };
    }

    private static double along(Vec3 p, Direction d) {
        return p.x * d.getStepX() + p.y * d.getStepY() + p.z * d.getStepZ();
    }

    /**
     * The aim point on the face, moved just enough that the 1 x 1.5 charge stays on the wall: where an edge would hang
     * over a cell with no wall behind it, the charge slides back in. World reads only (the client's hold ghost too).
     */
    public static Vec3 clamp(net.minecraft.world.level.BlockGetter level, BlockPos anchor, Direction face, Vec3 aim) {
        Direction[] ax = uv(face);
        Vec3 c = aim;
        double[] half = {HALF_W, HALF_H};
        for (int k = 0; k < 2; k++) {
            Direction d = ax[k], other = ax[1 - k];
            double at = along(c, d);
            for (int side : new int[]{-1, 1}) {
                double edge = at + side * (half[k] - 1e-3);
                BlockPos cell = cellAt(anchor, d, (int) Math.floor(edge));
                if (level.getBlockState(cell).isAir() || com.portvalkyrie.m6s.siege.softwall.SoftWall.vacant(level, cell)) {   // no wall there (an emptied pilot cell neither): pull the edge back to the last cell boundary
                    double bound = side < 0 ? Math.floor(edge) + 1 : Math.floor(edge);
                    at = bound - side * half[k];
                    continue;
                }
                // a Black Mirror whose glass is out: no wall in its open window, so the edge is pulled back to the window's
                // edge (inside the cell, not to its boundary: the rest of the cell is wall)
                net.minecraft.world.phys.AABB hole = BlackMirror.holeIn(level, cell);
                if (hole != null) {
                    double lo = hole.min(d.getAxis()) * d.getAxisDirection().getStep(), hi = hole.max(d.getAxis()) * d.getAxisDirection().getStep();
                    double olo = hole.min(other.getAxis()) * other.getAxisDirection().getStep(), ohi = hole.max(other.getAxis()) * other.getAxisDirection().getStep();
                    double o = along(c, other);
                    if (edge > Math.min(lo, hi) && edge < Math.max(lo, hi) && o >= Math.min(olo, ohi) && o <= Math.max(olo, ohi)) {
                        at = (side < 0 ? Math.max(lo, hi) : Math.min(lo, hi)) - side * half[k];
                    }
                }
            }
            c = c.add(d.getStepX() * (at - along(c, d)), d.getStepY() * (at - along(c, d)), d.getStepZ() * (at - along(c, d)));
        }
        return c;
    }

    /**
     * Where a charge of `kind` aimed at `aim` on `face` of `anchor` sits (the entity's position, 0.03 off the surface;
     * GadgetRenderer takes it back off): one answer for the hold's ghost (ChargeClient), the occupied check
     * (GadgetItem) and the placed entity, so nothing jumps when the hold completes. A breach or hard breach charge
     * where aimed (clamp); the cluster on the middle of the cell's face. On a barricade, on the thin panel's real
     * surface on whichever side it is put, not on the cell's face. By a Black Mirror (BlackMirror.surface, the same
     * answer the checks had): the cluster where aimed (a mirror's cell has the window in it: its middle may be glass or
     * wall), and over the frame or the pane on the mirror's back, on the pane's face (MirrorGeom.NEAR_SURFACE out of the
     * wall), not in the wall behind them.
     */
    public static Vec3 attachmentPoint(net.minecraft.world.level.BlockGetter level, BlockPos anchor,
                                       Direction face, Kind kind, Vec3 aim) {
        BlockState state = level.getBlockState(anchor);
        boolean panel = state.getBlock() instanceof BarricadeBlock;
        boolean flat = panel && face.getAxis() == state.getValue(BarricadeBlock.FACING).getAxis();   // on the panel's front or back
        boolean soft = com.portvalkyrie.m6s.siege.softwall.SoftWall.side(state, face) >= 0;    // a face of the pilot soft wall: on its outer face (SoftWall.seat), where aimed
        BlackMirror.Surface mirror = panel || soft ? null : BlackMirror.surface(level, anchor, face, BlackMirror.onFace(anchor, face, aim));
        Vec3 c = kind != Kind.CLUSTER ? clamp(level, anchor, face, aim)
                : panel && !flat || mirror != null || soft ? BlackMirror.onFace(level, anchor, face, aim)   // on a board's edge, or by a mirror: where it was hit (a mirror's cell: on the wall's own face)
                : Vec3.atCenterOf(anchor).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        if (soft) {
            c = com.portvalkyrie.m6s.siege.softwall.SoftWall.seat(level, anchor, face, c);
        }
        if (mirror != null) {
            double out = BlackMirror.standoff(level, anchor, face, c);
            c = c.add(face.getStepX() * out, face.getStepY() * out, face.getStepZ() * out);
        }
        if (flat) {
            net.minecraft.world.phys.shapes.VoxelShape shape = state.getCollisionShape(level, anchor);
            if (!shape.isEmpty()) {
                Direction.Axis axis = face.getAxis();
                double surface = anchor.get(axis) + (face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? shape.max(axis) : shape.min(axis));
                c = c.with(axis, surface);
            }
        }
        return c.add(face.getStepX() * 0.03, face.getStepY() * 0.03, face.getStepZ() * 0.03);
    }

    /**
     * A charge at `at` (attachmentPoint) on `face` has a barricade's board behind it: the board at its centre, for the
     * cluster one of the two its box lies on. Straps with no board there hold nothing up.
     */
    public static boolean boardBehind(net.minecraft.world.level.BlockGetter level, Direction face, Kind kind, Vec3 at) {
        Vec3 in = at.subtract(face.getStepX() * 0.04, face.getStepY() * 0.04, face.getStepZ() * 0.04);   // just inside the surface
        BlockPos cell = BlockPos.containing(in);
        BlockState state = level.getBlockState(cell);
        if (!(state.getBlock() instanceof BarricadeBlock)) {
            return false;
        }
        if (kind == Kind.CLUSTER && face.getAxis() != Direction.Axis.Y) {
            return BarricadeBlock.boardAt(state, cell, in.y - CLUSTER_HALF / 2) >= 0 || BarricadeBlock.boardAt(state, cell, in.y + CLUSTER_HALF / 2) >= 0;
        }
        return BarricadeBlock.boardAt(state, cell, in.y) >= 0;
    }

    /** on a barricade, and the board it was on is gone (shot or hit out, the whole of it torn down): nothing holds it */
    private boolean lostBarricadeSupport(ServerLevel level) {
        return level.getBlockState(anchor).getBlock() instanceof BarricadeBlock && !boardBehind(level, face(), kind(), position());
    }

    /** 마루의 그 자리에 폭약을 받칠 판이 남아 있음 (필요한 비율에 share를 곱해 봄) */
    static boolean floorHolds(Level level, BlockPos pos, Direction face, Kind kind, Vec3 at, double share) {
        boolean cluster = kind == Kind.CLUSTER;
        return com.portvalkyrie.m6s.siege.softwall.SoftFloor.support(level, pos, face, at, cluster ? CLUSTER_HALF : HALF_W)
                >= share * (cluster ? com.portvalkyrie.m6s.siege.softwall.SoftWall.MIN_CLUSTER : com.portvalkyrie.m6s.siege.softwall.SoftWall.MIN_PAD);
    }

    /** the pilot soft walls' change stamp this charge last checked its support at */
    private long softStamp = Long.MIN_VALUE;

    /**
     * On a pilot soft wall (siege/softwall), and too little of its footprint is held any more: checked again only when some
     * pilot wall changed (SoftWall.stamp), and with room to spare (HOLD of what it needed to go on), so a shot or two under
     * it does not take it off but a hole where it sits does.
     */
    private boolean lostSoftSupport(ServerLevel level) {
        if (level.getBlockState(anchor).getBlock() instanceof FloorJoistsBlock) {      // 뜯긴 마루: 붙은 자리의 판이 많이 없어지면 떨어짐
            if (face().getAxis() != Direction.Axis.Y) {      // 옆면에 붙은 뒤 마루가 뜯김: 판이 남은 동안은 붙어 있음
                return !com.portvalkyrie.m6s.siege.softwall.SoftFloor.partial(level, anchor);
            }
            return !floorHolds(level, anchor, face(), kind(), position(), com.portvalkyrie.m6s.siege.softwall.SoftWall.HOLD);
        }
        if (!com.portvalkyrie.m6s.siege.softwall.SoftWall.is(level.getBlockState(anchor))) {
            return false;
        }
        long st = com.portvalkyrie.m6s.siege.softwall.SoftWall.stamp();
        if (st == softStamp) {
            return false;
        }
        softStamp = st;
        boolean cluster = kind() == Kind.CLUSTER;
        double need = (cluster ? com.portvalkyrie.m6s.siege.softwall.SoftWall.MIN_CLUSTER : com.portvalkyrie.m6s.siege.softwall.SoftWall.MIN_PAD) * com.portvalkyrie.m6s.siege.softwall.SoftWall.HOLD;
        return com.portvalkyrie.m6s.siege.softwall.SoftWall.support(level, anchor, face(), position(), cluster ? CLUSTER_HALF : HALF_W, cluster ? CLUSTER_HALF : HALF_H) < need;
    }

    /**
     * How far inside its cell's face the surface the charge is on lies: a barricade's panel, up to 14 px on its room
     * side; 0 on anything else. What is "through the wall" is measured from the cell's face, as before the charge sat
     * on the panel itself. Either side's world.
     */
    private double inset() {
        Direction f = face();
        Vec3 in = position().subtract(f.getStepX() * 0.04, f.getStepY() * 0.04, f.getStepZ() * 0.04);
        BlockPos cell = BlockPos.containing(in);
        // (얇은 벽에 달린 거울 칸은 시범 벽처럼: 벽 면이 칸 안쪽에 있으므로 아래에서 실제로 들어간 깊이를 잼)
        if (!(level().getBlockState(cell).getBlock() instanceof BarricadeBlock) && !com.portvalkyrie.m6s.siege.softwall.SoftWall.is(level().getBlockState(cell))
                && com.portvalkyrie.m6s.siege.softwall.SoftWall.housed(level(), cell) == null) {
            // on a Black Mirror's frame or pane on its back the charge stands NEAR_SURFACE out of the cell's face: less than
            // nothing in. The wall cell is found from where it sits (a client has no anchor): 0.65 back from it is inside
            // the cell whether it sits 0.03 or 0.12 out of the face.
            BlockPos wall = BlockPos.containing(position().subtract(f.getStepX() * 0.65, f.getStepY() * 0.65, f.getStepZ() * 0.65));
            return -BlackMirror.standoff(level(), wall, f, position());
        }
        int at = cell.get(f.getAxis());
        double edge = f.getAxisDirection() == Direction.AxisDirection.POSITIVE ? at + 1 : -at;   // the cell's face, along f
        return Math.max(0, Math.min(1, edge - (along(position(), f) - 0.03)));
    }

    /** the anchor with its coordinate along axis direction d set to `coord` */
    private static BlockPos cellAt(BlockPos anchor, Direction d, int coord) {
        return switch (d.getAxis()) {
            case X -> new BlockPos(coord, anchor.getY(), anchor.getZ());
            case Y -> new BlockPos(anchor.getX(), coord, anchor.getZ());
            case Z -> new BlockPos(anchor.getX(), anchor.getY(), coord);
        };
    }

    /** the wall cell right behind the charge's centre (the aim point) */
    private static BlockPos centreCell(Vec3 centre, Direction face) {
        return BlockPos.containing(centre.subtract(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5));
    }

    /**
     * The box: 3 wide x 3 high around the cell under the centre, `depth` cells into the wall away from the player,
     * starting at the layer the charge is on (the anchor's, so a thin barricade panel counts as its own cell).
     */
    private List<BlockPos> holeCells(int depth) {
        Direction face = face();
        Direction[] ax = uv(face);
        BlockPos under = centreCell(position(), face);
        BlockPos c = cellAt(cellAt(anchor, ax[0], under.get(ax[0].getAxis())), ax[1], under.get(ax[1].getAxis()));
        List<BlockPos> cells = new ArrayList<>();
        for (int d = 0; d < depth; d++) {
            for (int a = -1; a <= 1; a++) {
                for (int b = -1; b <= 1; b++) {
                    cells.add(c.relative(face.getOpposite(), d).relative(ax[0], a).relative(ax[1], b));
                }
            }
        }
        return cells;
    }

    /** the hard breach's frame as placed (its border, half across and half up the face): the far-side burn's outline */
    public static final double FRAME_U = 0.475, FRAME_V = 0.725;

    /**
     * How many blocks thick the wall is behind the charge's centre: its own cell and the full M6S blocks behind it, at
     * most the hole's 3 (either side's world: the client draws by it).
     */
    public int wallDepth() {
        Direction face = face();
        double in = inset();   // on a barricade's room side the centre's cell is the panel's own, not the one half a block behind
        BlockPos c = centreCell(position().add(face.getStepX() * in, face.getStepY() * in, face.getStepZ() * in), face);
        int d = 1;
        while (d < 3) {
            BlockPos p = c.relative(face.getOpposite(), d);
            BlockState s = level().getBlockState(p);
            net.minecraft.resources.ResourceLocation id = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(s.getBlock());
            if (id == null || !M6S.MODID.equals(id.getNamespace()) || !s.isCollisionShapeFullBlock(level(), p)) {
                break;
            }
            d++;
        }
        return d;
    }

    /** the charge's frame centre straight through the wall, on its far face */
    public Vec3 farFrame() {
        Direction f = face();
        double soft = softThrough();
        return position().subtract(new Vec3(f.getStepX(), f.getStepY(), f.getStepZ()).scale(0.03 + (soft >= 0 ? soft : wallDepth() - inset())));
    }

    /**
     * On a pilot soft wall (siege/softwall): from the face it sits on to the wall's far face, its real layers (steel
     * included: SoftWall.through), the one figure for the far-side glow, the drill's tip and the cluster's exit; the same
     * on a Black Mirror's cell set into such a wall (BlackMirror.thinThrough); -1 on anything else (the cells, as
     * before). The wall is found from where it sits (a client has no anchor).
     */
    public double softThrough() {
        Direction f = face();
        BlockPos cell = BlockPos.containing(position().subtract(f.getStepX() * 0.04, f.getStepY() * 0.04, f.getStepZ() * 0.04));
        if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(level().getBlockState(cell))) {
            return com.portvalkyrie.m6s.siege.softwall.SoftWall.through(level(), cell);
        }
        // 얇은 벽에 달린 거울 칸: 붙은 자리에서 그 벽의 반대쪽 면까지 (그런 칸이 아니면 -1)
        return BlackMirror.thinThrough(level(), cell, f, position().subtract(f.getStepX() * 0.03, f.getStepY() * 0.03, f.getStepZ() * 0.03));
    }

    /** 0..1 of the hard breach's burn once set off (the client draws the far-side cut line by it) */
    public float burn(float partialTick) {
        return state() != SET_OFF ? 0 : Math.max(0, Math.min(1f, (tickCount - setOffTick + partialTick) / HARD_FUSE));
    }

    /**
     * Thermite seen from the defenders' side: sparks, lava drips and smoke spitting out of the far face along the
     * cut line that is burning through (the glowing line itself is drawn by GadgetRenderer).
     */
    private void farSide(ServerLevel level) {
        if (tickCount % 2 != 0) {
            return;
        }
        Direction face = face();
        Vec3 far = farFrame().subtract(face.getStepX() * 0.06, face.getStepY() * 0.06, face.getStepZ() * 0.06);
        Vec3[] uv = planeAxes(face);
        double[] r = {0, 0, FRAME_U, FRAME_V};
        float b = burn(0);
        for (int i = 0; i < 2; i++) {
            Vec3 p = far.add(cutPoint(uv, r, random.nextFloat() * b));
            level.sendParticles(ParticleTypes.LAVA, p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0);
            level.sendParticles(ParticleTypes.SMALL_FLAME, p.x, p.y, p.z, 2, 0.03, 0.03, 0.03, 0.01);
            level.sendParticles(ParticleTypes.SMOKE, p.x, p.y, p.z, 1, 0.05, 0.05, 0.05, 0.01);
        }
        if (tickCount % 6 == 0) {
            Vec3 p = far.add(cutPoint(uv, r, random.nextFloat() * b));
            level.sendParticles(ParticleTypes.FALLING_LAVA, p.x, p.y, p.z, 2, 0.05, 0.0, 0.05, 0);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, p.x, p.y, p.z, 1, 0.1, 0.1, 0.1, 0.005);
        }
    }

    /** The two axes of the wall plane a charge on `face` lies in. */
    public static Vec3[] planeAxes(Direction face) {
        Direction[] d = uv(face);
        return new Vec3[]{new Vec3(d[0].getStepX(), d[0].getStepY(), d[0].getStepZ()), new Vec3(d[1].getStepX(), d[1].getStepY(), d[1].getStepZ())};
    }

    /**
     * A point on the hard breach's cut: the outline of its frame, burning outwards from the middle of each side;
     * t 0..1 runs along it. rect = {u, v, half u, half v}; the point is relative to the far frame's centre.
     */
    public static Vec3 cutPoint(Vec3[] uv, double[] rect, float t) {
        int side = Math.min(3, (int) (t * 4));
        double f = (t * 4 - side) * (Math.floorMod((int) (t * 97), 2) == 0 ? 1 : -1);
        double hu = rect[2], hv = rect[3];
        return switch (side) {
            case 0 -> uv[0].scale(f * hu).add(uv[1].scale(hv));
            case 1 -> uv[0].scale(hu).add(uv[1].scale(f * hv));
            case 2 -> uv[0].scale(f * hu).add(uv[1].scale(-hv));
            default -> uv[0].scale(-hu).add(uv[1].scale(f * hv));
        };
    }

    /** big enough that the far-side glow is drawn whenever the wall is in view */
    @Override
    public net.minecraft.world.phys.AABB getBoundingBoxForCulling() {
        return super.getBoundingBoxForCulling().inflate(kind() == Kind.HARD ? 3.5 : 1.2);   // up to 3 blocks of wall
    }

    public BlockPos anchor() {
        return anchor;
    }

    /**
     * 브리칭 개구부 열기: 소프트 벽·소프트 바닥은 블록 단위가 아닌 설치/착탄 중심 기준 시즈식 8x8 개구부로 열고,
     * 애쉬 파쇄탄도 접착 폭약과 동일한 크기(벽 breachCharge, 바닥 반경 1.2)로 뚫음.
     * 바리케이드·해치·구형 나무 블록은 기존 방식 유지.
     */
    private void openHole(ServerLevel level, boolean steel, int depth) {
        boolean onWall = face().getAxis() != Direction.Axis.Y;
        java.util.Set<Long> wallRuns = new java.util.HashSet<>();
        java.util.Set<Integer> floorYs = new java.util.HashSet<>();
        // 바닥 브리칭 범위 1.3배 적용 (접착폭약·애쉬 1.2 -> 1.56, 하드 브리칭 1.25 -> 1.625)
        double floorRadius = steel ? 1.625 : 1.56;
        for (BlockPos p : holeCells(depth)) {
            BlockState s = level.getBlockState(p);
            if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(s)) {
                int axis = com.portvalkyrie.m6s.siege.softwall.PilotDrywallBlock.axis(s);
                int nb = axis == 0 ? p.getZ() : p.getX();
                long runKey = ((long) axis << 32) | (nb & 0xffffffffL);
                if (wallRuns.add(runKey)) {
                    com.portvalkyrie.m6s.siege.softwall.SoftWall.breachCharge(level, p, position(), face(), steel, quiet);
                }
                continue;
            }
            if (com.portvalkyrie.m6s.siege.softwall.SoftFloor.is(s)) {
                if (!(onWall && floor(s)) && floorYs.add(p.getY())) {
                    com.portvalkyrie.m6s.siege.softwall.SoftFloor.breach(level, p, position(), floorRadius);
                }
                continue;
            }
            if (Breakables.canBreak(s, steel) && !(onWall && floor(s))) {
                Breakables.destroy(level, p, quiet);
            }
        }
    }

    /**
     * The furniture in the blast's way goes too (user): the hole's 3 x 3 from two cells out in front of the face to
     * one cell past the hole's depth behind it (on a floor: above it and below), no drops; the hard breach silent.
     * Paintings and item frames on it with it.
     */
    private void clearFurniture(ServerLevel level, int depth) {
        Direction face = face();
        Direction[] ax = uv(face);
        BlockPos under = centreCell(position(), face);
        BlockPos c = cellAt(cellAt(anchor, ax[0], under.get(ax[0].getAxis())), ax[1], under.get(ax[1].getAxis()));
        BlockPos lo = null, hi = null;
        for (int d = -(depth + 1); d <= 2; d++) {
            for (int a = -1; a <= 1; a++) {
                for (int b = -1; b <= 1; b++) {
                    BlockPos p = c.relative(face, d).relative(ax[0], a).relative(ax[1], b);
                    lo = lo == null ? p : new BlockPos(Math.min(lo.getX(), p.getX()), Math.min(lo.getY(), p.getY()), Math.min(lo.getZ(), p.getZ()));
                    hi = hi == null ? p : new BlockPos(Math.max(hi.getX(), p.getX()), Math.max(hi.getY(), p.getY()), Math.max(hi.getZ(), p.getZ()));
                    if (Breakables.furniture(level.getBlockState(p))) {
                        Breakables.removeFurniture(level, p, quiet);
                    }
                }
            }
        }
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(lo).minmax(new net.minecraft.world.phys.AABB(hi));
        for (net.minecraft.world.entity.decoration.HangingEntity h : level.getEntitiesOfClass(net.minecraft.world.entity.decoration.HangingEntity.class, box)) {
            level.sendParticles(ParticleTypes.POOF, h.getX(), h.getY(), h.getZ(), 6, 0.2, 0.2, 0.2, 0.02);
            h.discard();
        }
    }

    /**
     * Ash's breaching round going off (siege/AshRounds), once: what the breach charge's detonate does, from a charge
     * that is never put in the world (nobody sees, hits or sets off a pad): a breach charge's box opened `depth` cells
     * deep (0: none) and its furniture, its smoke ({@link #effects}, without the breach charge's two sounds), the round's
     * own three-layer blast sound ({@link #ashBlastSound}), and its blast with these numbers, credited to `owner`. `at` is where a breach charge aimed
     * there would sit (attachmentPoint), `anchor` and `face` the block and face it is on.
     */
    public static void ashBreach(ServerLevel level, BlockPos anchor, Direction face, Vec3 at, @Nullable UUID owner, int depth,
                                 double lethal, double reach, float near) {
        ChargeEntity e = new ChargeEntity(Siege.CHARGE.get(), level);
        e.anchor = anchor.immutable();
        e.entityData.set(KIND, Kind.BREACH.ordinal());
        e.entityData.set(FACE, face);
        e.entityData.set(OWNER, Optional.ofNullable(owner));
        e.entityData.set(STATE, SET_OFF);
        e.round = round(level);
        e.setPos(at.x, at.y, at.z);
        if (depth > 0) {
            e.openHole(level, false, depth);
            e.clearFurniture(level, depth);
        }
        effects(level, e.position(), true, false);      // the smoke; not the breach charge's blast and tail: the round has its own
        ashBlastSound(level, at, face);
        e.blast(level, lethal, reach, near);
        e.discard();
    }

    /**
     * What Ash's round sounds like as it breaches (2026-11-25): Play_S_G_BonfireLauncher_Explo as the bank has it, three
     * layers played together, each its own event with its own variations: one of L1's three, one of L2's three, one of
     * the shared tail's four (each packet's seed picks: the same three on every client). Never one of the ten. From the
     * breach point, AshRounds.OUT off the wall on the round's side. Only here: the breach charge keeps its own two
     * ({@link #effects}), and a round that does not breach never comes here.
     */
    private static void ashBlastSound(ServerLevel level, Vec3 at, Direction face) {
        double x = at.x + face.getStepX() * AshRounds.OUT, y = at.y + face.getStepY() * AshRounds.OUT, z = at.z + face.getStepZ() * AshRounds.OUT;
        level.playSound(null, x, y, z, M6S.S17_ASH_EXPLO_L1.get(), SoundSource.PLAYERS, AshRounds.BLAST_REACH, 1f);
        level.playSound(null, x, y, z, M6S.S17_ASH_EXPLO_L2.get(), SoundSource.PLAYERS, AshRounds.BLAST_REACH, 1f);
        level.playSound(null, x, y, z, M6S.S17_ASH_EXPLO_TAIL.get(), SoundSource.PLAYERS, AshRounds.BLAST_REACH, 1f);
    }

    /** a floor or hatch cell, wooden or reinforced */
    private static boolean floor(BlockState s) {
        return Siege.isFloor(s) || s.getBlock() instanceof FloorJoistsBlock || s.getBlock() instanceof ReinforcedWallBlock && s.getValue(ReinforcedWallBlock.FACING) == Direction.UP;
    }

    private void detonate(ServerLevel level) {
        Direction face = face();
        Vec3 c = Vec3.atCenterOf(anchor);
        switch (kind()) {
            case BREACH -> {
                openHole(level, false, 2);
                clearFurniture(level, 2);
                effects(level, position(), true, true);
                blast(level, 1.5, 4.5, 0.5f);
                discard();
            }
            case HARD -> {               // the selected set's Explo (its burn stops with the charge); nothing else sounds
                level.playSound(null, getX(), getY(), getZ(), M6S.S17_HARD_EXPLO.get(), SoundSource.PLAYERS, 1.6f, 1f);
                quiet = true;
                try {
                    openHole(level, true, 3);
                    clearFurniture(level, 3);
                    effects(level, position(), true, false);
                    blast(level, 1.5, 5.0, 0.5f);
                } finally {
                    quiet = false;
                }
                discard();
            }
            case CLUSTER -> {
                depth = wallDepth();   // before the hole: the wall as the grenades have to get through it
                inset = inset();
                // the wall stays (the user, 2026-11-16): the grenades come out of a small hole, marked when the last one is out
                level.playSound(null, getX(), getY(), getZ(), M6S.S17_CLUSTER_ACTIVATION.get(), SoundSource.PLAYERS, 1.5f, 1f);   // through the wall
                if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(level.getBlockState(anchor)) && !com.portvalkyrie.m6s.siege.softwall.SoftWall.reinforced(level, anchor)) {
                    com.portvalkyrie.m6s.siege.softwall.SoftWall.fuzeExit(level, anchor, position(), face);   // the pilot soft wall: that small hole is real (both surfaces)
                }
                if (face.getAxis() == Direction.Axis.Y && com.portvalkyrie.m6s.siege.softwall.SoftFloor.is(level.getBlockState(anchor))) {
                    com.portvalkyrie.m6s.siege.softwall.SoftFloor.fuzeExit(level, anchor, position());      // 마루도 붙은 자리에 작은 구멍이 남
                }
                fire(FIRST_GRENADE);
            }
        }
    }

    /** the cluster starts launching: its first grenade in `wait` ticks, then one every GRENADE_GAP */
    private void fire(int wait) {
        if (state() == DRILLING) {
            depth = wallDepth();
            inset = inset();
        }
        entityData.set(STATE, FIRING);
        shots = GRENADES;
        fuse = wait;
    }

    /**
     * The direction grenade i of the fan leaves in (unit): on a wall from the placer's left (0) to right
     * (GRENADES - 1) across FAN degrees, DIP degrees down; through a floor or ceiling straight on, each leaning out
     * FLOOR_SPREAD to its own side.
     */
    public static Vec3 fan(Direction face, int i) {
        Vec3 into = new Vec3(-face.getStepX(), -face.getStepY(), -face.getStepZ());
        if (face.getAxis() == Direction.Axis.Y) {
            double a = Math.toRadians(360.0 / GRENADES * i + 18);
            return into.add(Math.cos(a) * FLOOR_SPREAD, 0, Math.sin(a) * FLOOR_SPREAD).normalize();
        }
        Vec3 right = into.cross(new Vec3(0, 1, 0));   // the right hand of someone facing the wall
        double a = Math.toRadians(-FAN / 2 + FAN / (GRENADES - 1) * i), dip = Math.toRadians(DIP);
        Vec3 flat = into.scale(Math.cos(a)).add(right.scale(Math.sin(a)));
        return flat.scale(Math.cos(dip)).add(0, -Math.sin(dip), 0);
    }

    /** grenade i of the fan out of the wall's far face (the selected set's Detonation, one of its variations, once a grenade) */
    private void launch(ServerLevel level, int i) {
        Direction f = face();
        Vec3 n = new Vec3(f.getStepX(), f.getStepY(), f.getStepZ());
        double soft = softThrough();
        Vec3 from = position().subtract(n.scale(0.03 + (soft >= 0 ? soft : depth - inset) + 0.2));
        Vec3 v = fan(f, Math.max(0, Math.min(GRENADES - 1, i))).scale(f.getAxis() == Direction.Axis.Y ? FLOOR_SPEED : LAUNCH_SPEED);
        ClusterGrenadeEntity.launch(level, from, v, owner());
        level.playSound(null, from.x, from.y, from.z, M6S.S17_CLUSTER_LAUNCH.get(), SoundSource.PLAYERS, 1.5f, 1f);
        level.sendParticles(ParticleTypes.SMOKE, from.x, from.y, from.z, 4, 0.05, 0.05, 0.05, 0.02);
    }

    /**
     * The drill through steel, each tick: sparks and smoke at the charge and where its tip comes out of the far
     * face, and for both sides its sound from the middle of the wall: the drone's motor (m6s:drone_whirr) pitched up
     * every 12 ticks, a ratchet tick (m6s:hard_install_corner1) every 6. A known stand-in: the selected set (2026-11-16)
     * has no drill event for the cluster charge, so this is left exactly as it was until there is a proper clip.
     */
    private void drilling(ServerLevel level) {
        Direction f = face();
        Vec3 n = new Vec3(f.getStepX(), f.getStepY(), f.getStepZ());
        int d = wallDepth(), t = drillTotal - fuse - 1;
        double soft = softThrough();
        Vec3 far = position().subtract(n.scale(0.03 + (soft >= 0 ? soft : d) + ClusterDrillEntity.OUT));
        Vec3 mid = position().subtract(n.scale(0.03 + (soft >= 0 ? soft : d) / 2.0));
        if (t % 2 == 0) {
            level.sendParticles(ParticleTypes.CRIT, getX(), getY(), getZ(), 2, 0.08, 0.08, 0.08, 0.15);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, far.x, far.y, far.z, 3, 0.04, 0.04, 0.04, 0.4);
            level.sendParticles(ParticleTypes.SMOKE, far.x, far.y, far.z, 1, 0.05, 0.05, 0.05, 0.01);
        }
        if (t % 10 == 0) {
            level.sendParticles(net.minecraft.core.particles.DustParticleOptions.REDSTONE, far.x, far.y, far.z, 2, 0.03, 0.03, 0.03, 0);
        }
        // its sound is the thermite's burn, on the charge for as long as it drills (client/Set17Sounds; the user, 2026-11-16)
    }

    /**
     * One of the cluster's grenades going off at p: what one bomblet always did (the blast below, and wood within
     * reach of it), credited to the charge's placer.
     */
    static void bomblet(ServerLevel level, Entity grenade, @Nullable UUID who, Vec3 p) {
        // 자탄 폭발·벽 파괴 반경 추가 15% 증가 (3.12 -> 3.59, 2.04 -> 2.35)
        boom(level, grenade, who, p, 3.59, 10f);
        Breakables.blast(level, p, 2.35f);
    }

    /**
     * smoke and (loud) the user's breach blast with the selected set's SheetCharge_Explo over it (the one layer of
     * that event the set has: its tail); the hard breach has its own
     */
    private static void effects(ServerLevel level, Vec3 c, boolean big, boolean loud) {
        level.sendParticles(big ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.EXPLOSION, c.x, c.y, c.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, c.x, c.y, c.z, big ? 30 : 10, 0.6, 0.6, 0.6, 0.02);
        if (loud) {
            level.playSound(null, c.x, c.y, c.z, M6S.BREACH_BLAST.get(), SoundSource.PLAYERS, 2f, 1f);
            level.playSound(null, c.x, c.y, c.z, M6S.S17_BREACH_EXPLO_TAIL.get(), SoundSource.PLAYERS, 2f, 1f);
        }
    }

    /**
     * The breach charges go off as explosives (after their cut is open, so the blast goes through the hole and both
     * sides get it), as R6's: on the far side of the wall everything living within `lethal` dies, and the damage
     * falls off to nothing at `reach`; on the placing side it is at most `near` of a full health bar (R6's 50 of 100)
     * point blank, falling off the same way. Armour is allowed for, so that is what the target loses. Three rays (to
     * feet, middle and eyes) each carry a third; a wall that is still standing stops them. Explosion damage credited
     * to the placer, so kills count and team rules apply, and a small push away. A drone dies of any of it, the
     * hostage is hurt as by any explosion. In reach and in sight: barricades break whole, glass shatters, deployable
     * shields and proximity mines are destroyed. No other block is touched. Players near it feel the shake.
     */
    private void blast(ServerLevel level, double lethal, double reach, float near) {
        Vec3 c = position();
        com.portvalkyrie.m6s.cctv.Cctv.blast(level, c, reach);
        Direction f = face();
        Vec3 n = new Vec3(f.getStepX(), f.getStepY(), f.getStepZ());
        Vec3 wall = c.subtract(n.scale(0.03));   // the near face of the wall
        UUID who = owner();
        Entity source = who == null ? null : level.getEntity(who);
        net.minecraft.world.damagesource.DamageSource ds = level.damageSources().explosion(this, source);
        for (Entity e : level.getEntities(this, new net.minecraft.world.phys.AABB(c, c).inflate(reach))) {
            Vec3 mid = e.position().add(0, e.getBbHeight() / 2, 0);
            double d = mid.distanceTo(c);
            if (d >= reach) {
                continue;
            }
            if (e instanceof ProximityMineEntity mine) {
                if (seen(level, c, mid)) {
                    mine.destroyByBlast(quiet);
                }
                continue;
            }
            if (Trap.is(e)) {
                if (seen(level, c, mid)) {
                    Trap.disarm(e);
                }
                continue;
            }
            if (e instanceof ArcPack battery) {
                if (seen(level, c, mid)) battery.discard();
                continue;
            }
            if (e instanceof JammerEntity jammer) {
                if (seen(level, c, mid)) {
                    jammer.destroyed(quiet);
                }
                continue;
            }
            if (e instanceof GasCanisterEntity can) {         // a waiting gas canister: broken, no cloud
                if (seen(level, c, mid)) {
                    can.destroyed();
                }
                continue;
            }
            if (e instanceof ArmorPackEntity pack) {          // as the jammer: a blast that reaches it takes it
                if (seen(level, c, mid)) {
                    pack.destroyed();
                }
                continue;
            }
            if (e instanceof BarbedWireEntity wire) {
                if (seen(level, c, mid)) {
                    wire.shatter(level);
                }
                continue;
            }
            if (e instanceof KonaEntity kona) {
                if (seen(level, c, mid)) {
                    kona.destroyed(quiet);
                }
                continue;
            }
            if (!(e instanceof LivingEntity le) || !le.isAlive()) {
                continue;
            }
            if (le.getUUID().equals(who) && le.getVehicle() instanceof com.portvalkyrie.m6s.rappel.RappelSeat seat && seat.swing()) {
                continue;   // R6's rappel breach: the placer swinging at the window is clear of their own charge
            }
            int clear = 0;
            for (Vec3 to : new Vec3[]{e.position().add(0, 0.2, 0), mid, e.getEyePosition()}) {
                clear += seen(level, c, to) ? 1 : 0;
            }
            if (clear == 0) {
                continue;
            }
            float max = le.getMaxHealth();
            boolean far = mid.subtract(wall).dot(n) < 0;
            float lose = far ? (d <= lethal ? max * 4 : max * 0.6f * (float) ((reach - d) / (reach - lethal)))
                    : max * near * (float) Math.min(1, (reach - d) / (reach - 1.0));
            lose *= clear / 3f;
            if (lose < 0.5f) {
                continue;
            }
            le.hurt(ds, throughArmour(le, lose));
            Vec3 push = new Vec3(mid.x - c.x, 0, mid.z - c.z).normalize().scale(0.4 * (1 - d / reach));
            le.push(push.x, 0.15 * (1 - d / reach), push.z);
            le.hurtMarked = true;
        }
        BlockPos at = BlockPos.containing(c);
        int r = (int) Math.ceil(reach);
        List<BlockPos> hit = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-r, -r, -r), at.offset(r, r, r))) {
            BlockState s = level.getBlockState(p);
            if (Vec3.atCenterOf(p).distanceTo(c) <= reach && (BarricadeBlock.standing(s) || s.getBlock() instanceof DeployShieldBlock
                    || com.portvalkyrie.m6s.rappel.RappelGeo.glass(s))) {
                hit.add(p.immutable());
            }
        }
        // nearest first: a window's glass goes before the barricade behind it is looked for
        hit.sort(java.util.Comparator.comparingDouble(p -> Vec3.atCenterOf(p).distanceToSqr(c)));
        for (BlockPos p : hit) {
            BlockState s = level.getBlockState(p);
            boolean boards = BarricadeBlock.standing(s), shield = s.getBlock() instanceof DeployShieldBlock;
            boolean glass = !boards && !shield && com.portvalkyrie.m6s.rappel.RappelGeo.glass(s);
            if ((boards || shield || glass) && seenBlock(level, c, p)) {
                if (boards) {
                    Breakables.destroy(level, p, quiet);     // every board of it, with its break sound (the straps stay)
                } else if (shield) {
                    Breakables.destroyShield(level, p, quiet);   // the selected set's Destruction (none when quiet)
                } else if (quiet) {
                    Breakables.breakEffect(level, p, s, true);
                    level.removeBlock(p, false);
                } else {
                    level.destroyBlock(p, false);
                }
            }
        }
        for (net.minecraft.server.level.ServerPlayer pl : level.players()) {
            double d = pl.position().distanceTo(c);
            if (d < reach * 3) {
                com.portvalkyrie.m6s.net.M6SNet.sendTo(pl, new com.portvalkyrie.m6s.net.ShakeMessage((float) (1 - d / (reach * 3))));
            }
        }
    }

    /**
     * What to deal so that `want` is what the target loses after its armour (vanilla's armour formula; R6 has the
     * charge's damage the same whatever the armour).
     */
    static float throughArmour(LivingEntity le, float want) {
        float armour = le.getArmorValue();
        float tough = (float) le.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS);
        if (armour <= 0) {
            return want;
        }
        float d = want;
        for (int i = 0; i < 6; i++) {
            d *= want / Math.max(0.01f, net.minecraft.world.damagesource.CombatRules.getDamageAfterAbsorb(d, armour, tough));
        }
        return Math.min(d, want * 6);
    }

    /** nothing solid between the charge and `to` */
    private boolean seen(ServerLevel level, Vec3 from, Vec3 to) {
        net.minecraft.world.phys.BlockHitResult hit = level.clip(new net.minecraft.world.level.ClipContext(from, to,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, this));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS || hit.getLocation().distanceTo(to) < 0.1;
    }

    /** the blast reaches block p: the first thing in the way is p itself */
    private boolean seenBlock(ServerLevel level, Vec3 from, BlockPos p) {
        net.minecraft.world.phys.BlockHitResult hit = level.clip(new net.minecraft.world.level.ClipContext(from, Vec3.atCenterOf(p),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, this));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS || hit.getBlockPos().equals(p);
    }

    /** Smoke, sound, and falling-off damage to everything living within r (the owner's charge, so the owner gets the kill). */
    private static void boom(ServerLevel level, Entity direct, @Nullable UUID who, Vec3 c, double r, float dmg) {
        com.portvalkyrie.m6s.cctv.Cctv.blast(level, c, r);
        level.sendParticles(ParticleTypes.EXPLOSION, c.x, c.y, c.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, c.x, c.y, c.z, 10, 0.6, 0.6, 0.6, 0.02);
        // the cluster's bomblets: the set's Explo is a layer of two random groups
        level.playSound(null, c.x, c.y, c.z, M6S.S17_CLUSTER_EXPLO.get(), SoundSource.PLAYERS, 1.8f, 1f);
        level.playSound(null, c.x, c.y, c.z, M6S.S17_CLUSTER_EXPLO_TAIL.get(), SoundSource.PLAYERS, 1.8f, 1f);
        Entity source = who == null ? null : level.getEntity(who);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new net.minecraft.world.phys.AABB(c, c).inflate(r))) {
            double d = e.position().add(0, e.getBbHeight() / 2, 0).distanceTo(c);
            if (d < r) {
                e.hurt(level.damageSources().explosion(direct, source), (float) (dmg * (1 - d / r)) + 1f);
                Vec3 push = e.position().subtract(c).normalize().scale(0.6 * (1 - d / r));
                e.push(push.x, 0.25, push.z);
            }
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(KIND, tag.getInt("Kind"));
        entityData.set(FACE, Direction.from3DDataValue(tag.getInt("Face")));
        anchor = NbtUtils.readBlockPos(tag.getCompound("Anchor"));
        fuse = tag.getInt("Fuse");
        shots = tag.getInt("Shots");
        drillTotal = tag.contains("DrillTotal") ? tag.getInt("DrillTotal") : DRILL;
        depth = tag.contains("Depth") ? tag.getInt("Depth") : 1;
        inset = tag.getDouble("Inset");
        if (tag.hasUUID("Owner")) {
            entityData.set(OWNER, Optional.of(tag.getUUID("Owner")));
        }
        entityData.set(STATE, tag.getInt("State"));
        placed = tag.getLong("Placed");
        round = tag.contains("Round") ? tag.getInt("Round") : -1;
        team = tag.getString("Team");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Kind", entityData.get(KIND));
        tag.putInt("Face", face().get3DDataValue());
        tag.put("Anchor", NbtUtils.writeBlockPos(anchor));
        tag.putInt("Fuse", fuse);
        tag.putInt("Shots", shots);
        tag.putInt("DrillTotal", drillTotal);
        tag.putInt("Depth", depth);
        tag.putDouble("Inset", inset);
        if (owner() != null) {
            tag.putUUID("Owner", owner());
        }
        tag.putInt("State", state());
        tag.putLong("Placed", placed);
        tag.putInt("Round", round);
        tag.putString("Team", team);
    }
}
