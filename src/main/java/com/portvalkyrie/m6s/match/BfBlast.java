package com.portvalkyrie.m6s.match;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Explosions on the Battlefield map (dimension codmap:bf) only. The user (2026-11-12): "폭발로 건물 블록 파괴가 되게" and
 * vehicles should take real damage from TACZ launchers.
 *
 * Blocks: every explosion there breaks the blocks it reaches (TACZ guns without destroy_block, grenades and shells
 * too), at most {@link #BLOCK_REACH} blocks from its centre, without drops (the match's tile repair puts them back).
 * Kept: the flag poles (beacon, stained glass, iron base, banners), barriers, unbreakable blocks and the bottom of
 * the ground (y <= {@link #FLOOR_Y}).
 *
 * Vehicles: Superb Warfare's own armour table takes a flat 50 off every hit on the YX-100 and keeps a tenth of the
 * rest, so a TACZ RPG-7 (explosion damage 120) did about 7 of its 800. A TACZ explosion's vehicles are taken out of
 * its list and hurt here instead, through the vehicle's own onHurt (the hit marker, the crew warning, the wreck at
 * 0 all stay Superb Warfare's): damage = TACZ explosion damage x falloff x the class factor below. Anti-tank means
 * an explosion damage of {@link #AT_POWER} or more (RPG-7, M202); smaller ones (40 mm grenades, HE rounds) barely
 * scratch the tank. Other explosions (SBW's own rockets and shells, hand grenades, C4) keep SBW's table.
 */
public final class BfBlast {
    public static final ResourceKey<Level> BF = ResourceKey.create(Registries.DIMENSION, new ResourceLocation("codmap", "bf"));
    public static final float BLOCK_REACH = 4.0f;
    public static final int FLOOR_Y = 59;
    public static final float AT_POWER = 80f;
    /** class factors: RPG-7 (120) leaves an APC (300) at 144 after one direct hit, so two kill it; the tank (800) takes 138, six kill it */
    public static final float APC_FACTOR = 1.3f, TANK_AT_FACTOR = 1.15f, TANK_SMALL_FACTOR = 0.25f;

    private static final String TACZ_EXPLOSION = "com.tacz.guns.util.block.ProjectileExplosion";
    private static final String SBW_VEHICLE = "com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity";
    private static Class<?> taczClass, vehicleClass;
    private static Field powerField, radiusField, ownerField;
    private static Method onHurt;
    private static boolean looked;

    private BfBlast() {
    }

    public static boolean applies(ServerLevel level) {
        return level.dimension() == BF;
    }

    private static void look() {
        if (looked) {
            return;
        }
        looked = true;
        try {
            taczClass = Class.forName(TACZ_EXPLOSION);
            powerField = taczClass.getDeclaredField("power");
            radiusField = taczClass.getDeclaredField("radius");
            ownerField = taczClass.getDeclaredField("owner");
            powerField.setAccessible(true);
            radiusField.setAccessible(true);
            ownerField.setAccessible(true);
        } catch (ReflectiveOperationException | RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().warn("BfBlast: TACZ explosion fields not found, vehicles keep their own damage table ({})", e.toString());
            taczClass = null;
        }
        try {
            vehicleClass = Class.forName(SBW_VEHICLE);
            onHurt = vehicleClass.getMethod("onHurt", float.class, Entity.class, boolean.class);
        } catch (ReflectiveOperationException | RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().warn("BfBlast: Superb Warfare vehicle class not found ({})", e.toString());
            vehicleClass = null;
        }
    }

    /** Called for every explosion in the Battlefield dimension (from SiegeEvents.onDetonate). */
    public static void onDetonate(ServerLevel level, ExplosionEvent.Detonate event, float radius) {
        look();
        Explosion ex = event.getExplosion();
        Vec3 c = ex.getPosition();
        blocks(level, event, c, radius);
        if (taczClass != null && vehicleClass != null && taczClass.isInstance(ex)) {
            vehicles(level, event, ex, c);
        }
    }

    private static void blocks(ServerLevel level, ExplosionEvent.Detonate event, Vec3 c, float radius) {
        List<BlockPos> reached = new ArrayList<>(event.getAffectedBlocks());
        event.getAffectedBlocks().clear();             // no vanilla breaking, no drops: we break them below
        double reach = Math.min(radius, BLOCK_REACH) + 0.5;
        for (BlockPos pos : reached) {
            if (pos.getY() <= FLOOR_Y || Vec3.atCenterOf(pos).distanceTo(c) > reach) {
                continue;
            }
            BlockState st = level.getBlockState(pos);
            if (st.isAir() || kept(level, pos, st)) {
                continue;
            }
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
    }

    private static boolean kept(ServerLevel level, BlockPos pos, BlockState st) {
        if (st.getDestroySpeed(level, pos) < 0 || !st.getFluidState().isEmpty()) {
            return true;
        }
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(st.getBlock());
        if (id == null) {
            return true;
        }
        String p = id.getPath();
        return p.equals("beacon") || p.endsWith("stained_glass") || p.equals("iron_block") || p.endsWith("banner")
                || p.equals("barrier") || p.equals("bedrock") || p.equals("light");
    }

    private static void vehicles(ServerLevel level, ExplosionEvent.Detonate event, Explosion ex, Vec3 c) {
        float power, radius;
        Entity owner;
        try {
            power = powerField.getFloat(ex);
            radius = radiusField.getFloat(ex);
            owner = (Entity) ownerField.get(ex);
        } catch (IllegalAccessException | RuntimeException e) {
            return;
        }
        if (!(power > 0) || !(radius > 0)) {
            return;
        }
        boolean at = power >= AT_POWER;
        double reach = radius + 1.5;
        for (Iterator<Entity> it = event.getAffectedEntities().iterator(); it.hasNext(); ) {
            Entity e = it.next();
            if (!vehicleClass.isInstance(e)) {
                continue;
            }
            it.remove();                               // not TACZ's hit on it: ours
            double d = distance(e.getBoundingBox(), c);
            if (d > reach) {
                continue;
            }
            float fall = (float) Math.max(0.2, 1 - d / reach);
            ResourceLocation type = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
            boolean tank = type != null && type.getPath().equals("yx_100");
            float factor = tank ? (at ? TANK_AT_FACTOR : TANK_SMALL_FACTOR) : APC_FACTOR;
            try {
                onHurt.invoke(e, power * fall * factor, owner, true);
            } catch (ReflectiveOperationException | RuntimeException err) {
                com.mojang.logging.LogUtils.getLogger().warn("BfBlast: vehicle damage failed ({})", err.toString());
            }
        }
    }

    private static double distance(AABB box, Vec3 p) {
        double dx = Math.max(Math.max(box.minX - p.x, 0), p.x - box.maxX);
        double dy = Math.max(Math.max(box.minY - p.y, 0), p.y - box.maxY);
        double dz = Math.max(Math.max(box.minZ - p.z, 0), p.z - box.maxZ);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
