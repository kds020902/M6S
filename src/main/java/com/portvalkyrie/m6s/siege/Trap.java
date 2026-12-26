package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.DroneEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The claymore (공격팀 보조 장비, 2026-12-24부터): superbwarfare's claymore, the same entity, model and trip, set down by our item and tagged.
 * Only tagged ones change (ClaymoreMixin; SBW's own item stays as it is for other modes): the blast is ours, a share
 * of the health whatever the armour, falling off with distance; shot, it is only disarmed; the hostage and drones
 * don't trip it. Sides are by the team it was placed for ({@link #trips}): everyone else trips it, sneaking or not,
 * its placer too once moved to the other team. Its placer, an
 * attacker (tag hs_att or hs_tour) or a creative player picks it back up as the shield: sneak and hold right click for 1 s.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Trap {
    public static final String TAG = "m6s_trap";
    /** 설치 당시 팀 이름 (persistent data) */
    private static final String TEAM = "m6s_team";
    /** 클레이모어: FULL 칸까지 최대 체력만큼, REACH에서 0 (방어구 무시) */
    public static final float DAMAGE = 1.0f;
    /** the blast's reach, as SBW's claymore_explosion_radius */
    private static final double REACH = 4, FULL = 2;
    private static final int PICK = 20;
    private static final Map<UUID, HoldJob<Entity>> PICKING = new HashMap<>();

    private Trap() {
    }

    public static boolean is(Entity e) {
        return e.getTags().contains(TAG);
    }

    /** a tagged SBW claymore on the floor, facing the way the player looks, armed by itself after its 2 s */
    public static boolean place(ServerLevel level, BlockPos floor, Vec3 at, ServerPlayer player) {
        EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation("superbwarfare", "claymore"));
        Entity e = type == null ? null : type.create(level);
        if (e == null) {
            return false;
        }
        e.moveTo(at.x, floor.getY() + 1, at.z, player.getYRot(), 0);
        e.setYHeadRot(player.getYRot());
        e.setYBodyRot(player.getYRot());
        CompoundTag t = e.saveWithoutId(new CompoundTag());     // SBW's owner, as it reads it
        t.putUUID("Owner", player.getUUID());
        e.load(t);
        e.addTag(TAG);
        e.getPersistentData().putString(TEAM, player.getTeam() == null ? "" : player.getTeam().getName());
        level.addFreshEntity(e);
        level.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.ARMOR_EQUIP_IRON, SoundSource.PLAYERS, 0.8f, 1.2f);   // a placeholder
        return true;
    }

    private static Entity owner(Entity trap) {
        return trap instanceof OwnableEntity o ? o.getOwner() : null;
    }

    private static UUID ownerId(Entity trap) {
        return trap instanceof OwnableEntity o ? o.getOwnerUUID() : null;
    }

    /** 밟으면 터지는 대상인지 확인 (대상 종류·크리에이티브는 SBW가 거름) */
    public static boolean trips(Entity trap, Entity e) {
        return !(e instanceof HostageEntity || e instanceof DroneEntity)
                && Placed.enemy(e, ownerId(trap), trap.getPersistentData().getString(TEAM));
    }

    /** It went off (SBW's particles and sound are out by now): {@link #DAMAGE} of the health at its centre, nothing past REACH. */
    public static void blast(Entity trap) {
        if (!(trap.level() instanceof ServerLevel level)) {
            return;
        }
        Vec3 c = trap.position().add(0, 0.3, 0);
        com.portvalkyrie.m6s.cctv.Cctv.blast(level, c, REACH);
        UUID who = ownerId(trap);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(REACH))) {
            Vec3 mid = e.position().add(0, e.getBbHeight() / 2, 0);
            double d = mid.distanceTo(c);
            if (!e.isAlive() || d >= REACH) {
                continue;
            }
            int clear = 0;
            for (Vec3 to : new Vec3[]{e.position().add(0, 0.2, 0), mid, e.getEyePosition()}) {
                clear += level.clip(new ClipContext(c, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, trap)).getType() == HitResult.Type.MISS ? 1 : 0;
            }
            float lose = e.getMaxHealth() * DAMAGE * (float) Math.min(1, (REACH - d) / (REACH - FULL)) * clear / 3f;
            if (lose < 0.25f) {
                continue;
            }
            e.invulnerableTime = 0;
            e.hurt(level.damageSources().explosion(trap, Placed.causer(level, who, e)), ChargeEntity.throughArmour(e, lose));
            Vec3 push = new Vec3(mid.x - c.x, 0, mid.z - c.z).normalize().scale(0.4 * (1 - d / REACH));
            e.push(push.x, 0.15 * (1 - d / REACH), push.z);
            e.hurtMarked = true;
        }
    }

    /** Shot or caught in a charge's blast: gone with a pop, nobody hurt. */
    public static void disarm(Entity trap) {
        if (trap.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.LARGE_SMOKE, trap.getX(), trap.getY() + 0.2, trap.getZ(), 8, 0.15, 0.1, 0.15, 0.02);
            level.playSound(null, trap.getX(), trap.getY(), trap.getZ(), SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.BLOCKS, 0.8f, 0.7f);   // a placeholder
        }
        trap.discard();
    }

    public static boolean busy(Player p) {
        return PICKING.containsKey(p.getUUID());
    }

    /** a trapped entity right clicked while sneaking: its placer's, an attacker's or a creative player's to take back up (캅칸 EDD도 씀) */
    public static void interact(Entity trap, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer p && hand == InteractionHand.MAIN_HAND && p.isShiftKeyDown()) {
            pick(trap, p, false);
        }
    }

    /** key: by the interact key (siege/Interact), kept going by it and the look instead of the sneak and the use key's repeat */
    static void pick(Entity trap, ServerPlayer p, boolean key) {
        HoldJob<Entity> j = PICKING.get(p.getUUID());
        if (j != null && j.target == trap) {
            j.poke();
            return;
        }
        boolean wire = trap instanceof BarbedWireEntity;
        boolean edd = trap instanceof ProximityMineEntity, arc = trap instanceof ArcPack;
        if (!(trap instanceof BarbedWireEntity w ? w.mayPick(p, Interact.defends(p))
                : trap instanceof ProximityMineEntity m ? m.mayPick(p, Interact.defends(p))
                : arc ? p.getAbilities().instabuild || Interact.defends(p)
                : p.getAbilities().instabuild || p.getTags().contains("hs_att") || p.getTags().contains("hs_tour") || owner(trap) == p)) {
            p.displayClientMessage(Component.translatable("message.m6s.trap.not_yours").withStyle(ChatFormatting.GOLD), true);
            return;
        }
        PICKING.put(p.getUUID(), HoldJob.gauged(p, trap, PICK, wire ? "wire_pick" : edd ? "edd_pick" : arc ? "arc_pick" : "trap_pick")
                .check(h -> {   // gone: stopped quietly; let go, stood up, walked off: cancelled
                    if (trap.isRemoved()) {
                        return HoldJob.End.DROPPED;
                    }
                    boolean on = key ? Interact.held(p) && Interact.looksAt(p, trap.position()) : h.sincePoke() <= 6 && (wire || p.isShiftKeyDown());
                    return !on || !p.isAlive() || p.position().distanceTo(trap.position()) > 4 ? HoldJob.End.CANCELLED : null;
                })
                .at(t -> {
                    if (wire && (t == 1 || t == 9)) p.level().playSound(null, trap.getX(), trap.getY(), trap.getZ(),
                            (t == 1 ? M6S.WIRE_TAKE : M6S.WIRE_REEL).get(), SoundSource.PLAYERS, 0.8f, 1f);
                })
                .done(() -> {
                    stop(p, false);
                    if (trap.isRemoved()) return;
                    trap.discard();
                    if (wire && p.isCreative()) return;
                    ItemStack kit = new ItemStack(wire ? Siege.BARBED_WIRE_ITEM.get() : edd ? Siege.PROXIMITY_MINE.get() : arc ? Siege.ARC.get() : Siege.TRAP.get());
                    Placed.giveBack(p, kit);
                })
                .ended(e -> stop(p, e == HoldJob.End.CANCELLED)));
    }

    private static void stop(ServerPlayer p, boolean cancelled) {
        HoldJob<Entity> j = PICKING.remove(p.getUUID());
        if (j != null) {
            j.closeGauge(cancelled);
        }
        if (cancelled) {
            p.displayClientMessage(Component.translatable("message.m6s.trap.pick_cancelled").withStyle(ChatFormatting.GRAY), true);
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer p) {
            HoldJob<Entity> j = PICKING.get(p.getUUID());
            if (j != null) {
                j.tick();
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PICKING.remove(event.getEntity().getUUID());
    }
}
