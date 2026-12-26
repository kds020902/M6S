package com.portvalkyrie.m6s.match;

import com.portvalkyrie.m6s.cctv.CctvBlock;
import com.portvalkyrie.m6s.drone.DroneEntity;
import com.portvalkyrie.m6s.siege.BarbedWireEntity;
import com.portvalkyrie.m6s.siege.ChargeEntity;
import com.portvalkyrie.m6s.siege.DeployShieldBlock;
import com.portvalkyrie.m6s.siege.JammerEntity;
import com.portvalkyrie.m6s.siege.ProximityMineEntity;
import com.portvalkyrie.m6s.siege.ShieldOwners;
import com.portvalkyrie.m6s.siege.Siege;
import com.portvalkyrie.m6s.siege.Trap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.scores.Team;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * The deployed gadgets the ping key tells apart from the scenery (Pings.ask): pinged, an enemy one is a red mark with
 * its item's picture for the team. Entities: the signal disruptor, the armour pack, the Kona station, the breach / hard breach / cluster charge on a
 * wall, the proximity mine, the drone, a waiting gas canister, the trap (superbwarfare's claymore, ours tagged or not) and superbwarfare's C4.
 * Blocks: the deployable shield, Mira's Black Mirror, and a working security camera (the defenders', so an enemy's only to the attackers).
 * Whose side one is on is its placer's team, as each gadget already keeps it; a dead (spectating) pinger counts as
 * the side they were on.
 */
public final class Gadgets {
    private static final ResourceLocation CLAYMORE = new ResourceLocation("superbwarfare", "claymore");
    private static final ResourceLocation C4 = new ResourceLocation("superbwarfare", "c4");

    private Gadgets() {
    }

    @Nullable
    private static ResourceLocation type(Entity e) {
        return ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
    }

    public static boolean is(Entity e) {
        if (e instanceof com.portvalkyrie.m6s.siege.ArcPack || e instanceof JammerEntity || e instanceof com.portvalkyrie.m6s.siege.ArmorPackEntity || e instanceof com.portvalkyrie.m6s.siege.KonaEntity
                || e instanceof ChargeEntity || e instanceof ProximityMineEntity || e instanceof BarbedWireEntity || e instanceof DroneEntity
                || e instanceof com.portvalkyrie.m6s.siege.GasCanisterEntity) {
            return true;
        }
        ResourceLocation id = type(e);
        return CLAYMORE.equals(id) || C4.equals(id);
    }

    /** not the pinger's own and not their team's: by the team's name it went down for */
    private static boolean other(ServerPlayer p, @Nullable UUID owner, String team) {
        if (p.getUUID().equals(owner)) {
            return false;
        }
        Team t = p.getTeam();
        return team.isEmpty() || t == null || !team.equals(t.getName());
    }

    /** by its owner as they are now (the gadgets that keep no team of their own) */
    private static boolean other(ServerPlayer p, @Nullable UUID owner) {
        if (p.getUUID().equals(owner)) {
            return false;
        }
        ServerPlayer o = owner == null ? null : p.server.getPlayerList().getPlayer(owner);
        return o == null || !p.isAlliedTo(o);
    }

    public static boolean enemy(ServerPlayer p, Entity e) {
        if (e instanceof com.portvalkyrie.m6s.siege.ArcPack a) return a.enemy(p);
        if (e instanceof JammerEntity j) {
            return other(p, j.owner(), j.team());
        }
        if (e instanceof com.portvalkyrie.m6s.siege.ArmorPackEntity a) {
            return other(p, a.owner(), a.team());
        }
        if (e instanceof com.portvalkyrie.m6s.siege.KonaEntity k) {
            return other(p, k.owner(), k.team());
        }
        if (e instanceof ChargeEntity c) {
            return other(p, c.owner(), c.team());
        }
        if (e instanceof ProximityMineEntity m) {
            return other(p, m.owner(), m.team());
        }
        if (e instanceof BarbedWireEntity w) {
            return other(p, w.owner(), w.team());
        }
        if (e instanceof DroneEntity d) {
            return other(p, d.owner());
        }
        if (e instanceof com.portvalkyrie.m6s.siege.GasCanisterEntity g) {
            return other(p, g.owner(), g.team());
        }
        return e instanceof OwnableEntity o ? other(p, o.getOwnerUUID()) : true;
    }

    private static ItemStack item(String namespace, String path) {
        Item i = ForgeRegistries.ITEMS.getValue(new ResourceLocation(namespace, path));
        return i == null ? ItemStack.EMPTY : new ItemStack(i);
    }

    /** the picture its mark shows (empty: none to show, the mark is the red diamond alone) */
    public static ItemStack icon(Entity e) {
        if (e instanceof com.portvalkyrie.m6s.siege.ArcPack a) return a.getItem();
        if (e instanceof JammerEntity) {
            return new ItemStack(Siege.JAMMER_ITEM.get());
        }
        if (e instanceof com.portvalkyrie.m6s.siege.ArmorPackEntity) {
            return new ItemStack(Siege.ARMOR_PACK_ITEM.get());
        }
        if (e instanceof com.portvalkyrie.m6s.siege.KonaEntity) {
            return new ItemStack(Siege.KONA_ITEM.get());
        }
        if (e instanceof ChargeEntity c) {
            return new ItemStack(ChargeEntity.item(c.kind()));
        }
        if (e instanceof ProximityMineEntity m) {
            return m.displayItem();
        }
        if (e instanceof BarbedWireEntity) {
            return new ItemStack(Siege.BARBED_WIRE_ITEM.get());
        }
        if (e instanceof DroneEntity) {
            return new ItemStack(Siege.DRONE_ITEM.get());
        }
        if (e instanceof com.portvalkyrie.m6s.siege.GasCanisterEntity) {
            return Siege.gasGrenade();
        }
        if (Trap.is(e)) {
            return new ItemStack(Siege.TRAP.get());
        }
        return C4.equals(type(e)) ? item("superbwarfare", "c4_bomb") : item("superbwarfare", "claymore_mine");
    }

    /** 블록형 가젯 판별 결과: 아이콘과 적군 여부 */
    public record BlockMark(ItemStack icon, boolean enemy) {
    }

    /** 해당 위치의 설치형 블록 가젯(방패·블랙미러·CCTV)을 아군/적군 모두 찾아 반환 */
    @Nullable
    public static BlockMark block(ServerPlayer p, ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof DeployShieldBlock) {
            com.portvalkyrie.m6s.siege.DeployShieldBlockEntity.Entry e = ShieldOwners.hit(level, pos, p.getEyePosition(),
                    p.getEyePosition().add(p.getLookAngle().scale(8)));
            UUID owner = e == null ? null : ShieldOwners.of(level).owner(e.id());
            // 주인이 없는 맵 기본 방패는 수비팀 소유로 봄
            boolean enemy = owner != null ? other(p, owner) : p.getTags().contains("hs_att");
            return new BlockMark(new ItemStack(Siege.SHIELD_KIT.get()), enemy);
        }
        if (s.getBlock() instanceof com.portvalkyrie.m6s.siege.BlackMirrorBlock) {
            UUID owner = com.portvalkyrie.m6s.siege.BlackMirror.owner(level, pos);
            boolean enemy = owner != null ? other(p, owner, com.portvalkyrie.m6s.siege.BlackMirror.team(level, pos)) : p.getTags().contains("hs_att");
            return new BlockMark(new ItemStack(Siege.BLACK_MIRROR_ITEM.get()), enemy);
        }
        if (s.getBlock() instanceof CctvBlock && !s.getValue(CctvBlock.BROKEN)) {
            return new BlockMark(new ItemStack(Siege.CCTV_ITEM.get()), p.getTags().contains("hs_att"));
        }
        return null;
    }

}
