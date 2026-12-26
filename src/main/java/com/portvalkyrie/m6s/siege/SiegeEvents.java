package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.event.common.GunMeleeEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import com.tacz.guns.resource.pojo.data.gun.GunMeleeData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.LogicalSide;
import com.tacz.guns.api.item.IGun;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.reflect.Field;
import java.util.Locale;

@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SiegeEvents {
    private static Field radiusField;

    private SiegeEvents() {
    }

    // concrete under bullets: Breakables.bulletPass (big calibres only, 1 unit a round, the cell they hit only)

    /** Hurt while carrying or reviving: the hold on the hostage stops. */
    @SubscribeEvent
    public static void onHurt(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (event.getEntity() instanceof Player p && !p.level().isClientSide) {
            HostageEntity.actorHurt(p);
        }
    }

    /** Logged out: their hurt and hint times for the hostage go (another save could have a lower clock). */
    @SubscribeEvent
    public static void onLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        HostageEntity.forget(event.getEntity());
        GadgetItem.forget(event.getEntity().getUUID());
    }

    /** The server stopped (a save closed): nothing kept by game time or position may reach the next save. */
    @SubscribeEvent
    public static void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        HostageEntity.clearAll();
        GadgetItem.clearAll();
        Breakables.clearAll();
    }

    /**
     * Grenades, rockets, killstreaks, TNT: every explosion here is someone else's (ours never make a vanilla Explosion).
     * Its own block list stays as vanilla makes it; on top, the map's breakable blocks go as in one of our blasts
     * (Breakables.blast: wood near it, concrete closer, steel never; barricades whole, deployable shields).
     */
    @SubscribeEvent
    public static void onDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Explosion ex = event.getExplosion();
        float radius = 3f;
        try {
            if (radiusField == null) {
                radiusField = ObfuscationReflectionHelper.findField(Explosion.class, "f_46017_");
            }
            radius = radiusField.getFloat(ex);
        } catch (RuntimeException | IllegalAccessException ignored) {
            // keep the default
        }
        com.portvalkyrie.m6s.cctv.Cctv.blast(level, ex.getPosition(), radius * 2);     // as far as it hurts, in sight: the cameras break
        if (com.portvalkyrie.m6s.match.BfBlast.applies(level)) {
            com.portvalkyrie.m6s.match.BfBlast.onDetonate(level, event, radius);     // the Battlefield map: blocks and vehicles
            return;
        }
        Breakables.blast(level, ex.getPosition(), radius * breachShare(ex.getDirectSourceEntity()));
    }

    /** 폭발 반경 대비 벽 파괴 비율: C4 1/3, 충격 수류탄(RGN) 0.6048 (0.504에서 20% 증가), 일반 수류탄 1/4 */
    public static final float C4_SHARE = 1 / 3f, IMPACT_SHARE = 0.6048f, GRENADE_SHARE = 1 / 4f;

    private static float breachShare(net.minecraft.world.entity.Entity source) {
        if (source instanceof me.xjqsh.lrtactical.entity.ThrowableItemEntity th) {
            net.minecraft.nbt.CompoundTag tag = th.getItem().getTag();
            if (tag != null && "lrtactical:rgn".equals(tag.getString("ThrowableId"))) {
                return IMPACT_SHARE;
            }
            return GRENADE_SHARE;
        }
        net.minecraft.resources.ResourceLocation id = source == null ? null
                : net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(source.getType());
        if (id == null) {
            return 1;
        }
        if (id.getNamespace().equals("superbwarfare") && id.getPath().equals("c4")) {
            return C4_SHARE;
        }
        // LesRaisins Tactical의 투척물 및 SBW 수류탄 기본 비율
        return id.getNamespace().equals("lrtactical") || id.getPath().contains("grenade") ? GRENADE_SHARE : 1;
    }

    /**
     * TACZ's gun melee (the bash, V): TACZ posts this once per bash it accepts (cooldowns passed), on the server, before
     * the hit lands after the gun's prep time. One barricade hit when it lands (Melee.bash), within the gun's melee
     * distance (at least 2.5). The gun's own hit on entities is TACZ's and goes on as normal.
     */
    @SubscribeEvent
    public static void onGunMelee(GunMeleeEvent event) {
        if (event.getLogicalSide() != LogicalSide.SERVER || !(event.getShooter() instanceof ServerPlayer player)) {
            return;
        }
        ItemStack gun = event.getGunItemStack();
        IGun iGun = IGun.getIGunOrNull(gun);
        float reach = 2.5f;
        int delay = 0;
        if (iGun != null) {
            GunMeleeData melee = TimelessAPI.getCommonGunIndex(iGun.getGunId(gun)).map(i -> i.getGunData().getMeleeData()).orElse(null);
            if (melee != null) {
                reach = Math.max(reach, melee.getDistance());
                if (melee.getDefaultMeleeData() != null) {
                    reach = Math.max(reach, melee.getDefaultMeleeData().getDistance());
                    delay = Math.round(melee.getDefaultMeleeData().getPrepTime() * 20);
                }
            }
        }
        Melee.bash(player, Math.min(reach, 4f), Math.max(0, Math.min(delay, 20)));
    }

    /** the lobby (dimension codmap:hub): guns fire only on the shooting range, where the datapack tags players RANGE_TAG */
    public static final String RANGE_TAG = "pv_range";
    private static final net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> HUB = net.minecraft.resources.ResourceKey.create(
            net.minecraft.core.registries.Registries.DIMENSION, new net.minecraft.resources.ResourceLocation("codmap", "hub"));

    /** Carrying the hostage you can only fire a pistol. In the lobby, only on the shooting range (creative players excepted). */
    @SubscribeEvent
    public static void onShoot(GunShootEvent event) {
        LivingEntity shooter = event.getShooter();
        // the range tag is the server's; the client goes by what the server told it (match/Range)
        if (shooter instanceof Player lp && lp.level().dimension() == HUB && !lp.isCreative()
                && !(event.getLogicalSide().isServer() ? lp.getTags().contains(RANGE_TAG) : com.portvalkyrie.m6s.match.Range.clientIn)) {
            event.setCanceled(true);
            if (event.getLogicalSide().isServer()) {
                lp.displayClientMessage(Component.translatable("message.m6s.range_only"), true);
            }
            return;
        }
        if (shooter.getPassengers().stream().noneMatch(p -> p instanceof HostageEntity)) {
            return;
        }
        ItemStack gun = event.getGunItemStack();
        IGun iGun = IGun.getIGunOrNull(gun);
        if (iGun == null) {
            return;
        }
        boolean pistol = TimelessAPI.getCommonGunIndex(iGun.getGunId(gun)).map(i -> "pistol".equals(i.getType())).orElse(true);
        if (!pistol) {
            event.setCanceled(true);
            if (event.getLogicalSide().isServer() && shooter instanceof Player p) {
                p.displayClientMessage(Component.translatable("message.m6s.hostage.pistol_only"), true);
            }
        }
    }

    /** AI defenders hold the post they spawned at. */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof Pillager p) || !p.getTags().contains("hs_def")) {
            return;
        }
        CompoundTag data = p.getPersistentData();
        if (!data.contains("hs_post")) {
            BlockPos b = p.blockPosition();
            data.putIntArray("hs_post", new int[]{b.getX(), b.getY(), b.getZ()});
        }
        int[] a = data.getIntArray("hs_post");
        if (a.length == 3 && p.goalSelector.getAvailableGoals().stream().noneMatch(w -> w.getGoal() instanceof HoldPostGoal)) {
            p.goalSelector.addGoal(1, new HoldPostGoal(p, new BlockPos(a[0], a[1], a[2])));
        }
    }
}
