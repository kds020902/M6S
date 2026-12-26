package com.portvalkyrie.m6s.match;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;

/**
 * 전술 단말기가 보여 주는 오퍼레이터와 보조 장비 표. 번호는 데이터팩의 hs_ab(1~6, 8, 10~15, 21~24), hs_sg/hs_sg2(1~9)와 같음.
 * 지급 수량은 데이터팩 hs/kit_ability, hs/kit_sub, hs/kit_sub2와 맞춰야 함.
 * 이름과 설명은 lang의 terminal.m6s.op.N / terminal.m6s.sub.N.
 */
public final class Operators {
    public static final int ATT = 1, DEF = 2;
    /** 고유 장비 대신 서로 다른 보조 장비 2개를 챙기는 오퍼레이터 */
    public static final int STRIKER = 14, SENTRY = 15;

    /** subs: 고를 수 있는 보조 장비, 첫 번째가 기본값 */
    public record Op(int id, int side, String item, String tag, int count, List<Integer> subs) {
        public ItemStack icon() {
            return stack(item, tag);
        }
    }

    public record Sub(int id, int side, String item, String tag, int count) {
        public ItemStack icon() {
            return stack(item, tag);
        }
    }

    private static final String THROW = "lrtactical:throwable";

    /**
     * 젬짱 기획(2026-12-24)의 지급표. 6번은 캅칸 EDD, 이동식 방패(옛 7번)와 클레이모어(옛 9번)는 보조 장비로 옮김.
     * 퓨즈와 애쉬의 돌파 폭약은 기본 지급에서 빠져서 보조 장비로 남겨 둠. 조합은 subs만 고치면 됨.
     */
    public static final List<Op> OPS = List.of(
            new Op(1, ATT, "m6s:hard_breach", null, 3, List.of(3, 2, 8)),
            new Op(2, ATT, "m6s:cluster_charge", null, 3, List.of(3, 8, 6)),
            new Op(3, ATT, "m6s:sledgehammer", null, 1, List.of(1, 2)),
            new Op(4, ATT, "m6s:adrenal_surge", null, 1, List.of(3, 2)),
            new Op(5, ATT, "tacz:modern_kinetic_gun", "{GunId:\"sfms:mgl320\",GunFireMode:\"SEMI\",GunCurrentAmmoCount:1,DummyAmmo:2,M6sAsh:1b}", 3, List.of(2, 8, 6)),
            new Op(21, ATT, "m6s:shock_drone", null, 2, List.of(2, 8)),
            new Op(22, ATT, "m6s:flare_guard", null, 4, List.of(3, 8)),
            new Op(23, ATT, "m6s:tower_guard", null, 1, List.of(3, 2)),
            new Op(STRIKER, ATT, "m6s:breach_charge", null, 2, List.of(1, 2, 3, 6, 8)),
            new Op(6, DEF, "m6s:proximity_mine", null, 5, List.of(4, 5, 9)),
            new Op(8, DEF, "m6s:gas_grenade", null, 3, List.of(7, 4, 9)),
            new Op(10, DEF, "m6s:jammer", null, 2, List.of(5, 7, 9)),
            new Op(11, DEF, "m6s:armor_pack", null, 1, List.of(4, 9)),
            new Op(12, DEF, "m6s:kona_station", null, 1, List.of(4, 5, 7, 9)),
            new Op(13, DEF, "m6s:black_mirror", null, 2, List.of(5, 9)),
            new Op(24, DEF, "m6s:arc_pack", null, 4, List.of(4, 7)),
            new Op(SENTRY, DEF, "m6s:shield_kit", null, 2, List.of(4, 5, 7, 9)));

    public static final List<Sub> SUBS = List.of(
            new Sub(1, ATT, THROW, "{ThrowableId:\"lrtactical:m67\"}", 2),
            new Sub(2, ATT, THROW, "{ThrowableId:\"lrtactical:flash_grenade\"}", 2),
            new Sub(3, ATT, THROW, "{ThrowableId:\"lrtactical:smoke_grenade\"}", 2),
            new Sub(4, DEF, THROW, "{ThrowableId:\"lrtactical:rgn\"}", 2),
            new Sub(5, DEF, "superbwarfare:c4_bomb", "{Control:1b}", 1),
            new Sub(6, ATT, "m6s:breach_charge", null, 3),
            new Sub(7, DEF, "m6s:shield_kit", null, 1),
            new Sub(8, ATT, "m6s:trap", null, 2),
            new Sub(9, DEF, "m6s:barbed_wire", null, 2));

    private Operators() {
    }

    public static Op op(int id) {
        return OPS.stream().filter(o -> o.id == id).findFirst().orElse(null);
    }

    public static Sub sub(int id) {
        return SUBS.stream().filter(o -> o.id == id).findFirst().orElse(null);
    }

    public static boolean of(int id, int side) {
        Op o = op(id);
        return o != null && o.side == side;
    }

    public static boolean dualSub(int op) {
        return op == STRIKER || op == SENTRY;
    }

    /** 오퍼레이터가 못 쓰는 보조 장비면 기본값으로 바꿈 */
    public static int fitSub(int op, int sub) {
        Op o = op(op);
        return o == null || o.subs.contains(sub) ? sub : o.subs.get(0);
    }

    /** 보조 장비 2를 오퍼레이터 목록에 맞추고, 보조 장비 1과 겹치지 않게 고름 */
    public static int fitSub2(int op, int sub1, int sub2) {
        Op o = op(op);
        if (o == null || !dualSub(op)) {
            return 0;
        }
        if (o.subs.contains(sub2) && sub2 != sub1) {
            return sub2;
        }
        for (int id : o.subs) {
            if (id != sub1) {
                return id;
            }
        }
        return 0;
    }

    static ItemStack stack(String id, String tag) {
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id));
        if (item == null || item == Items.AIR) {
            return new ItemStack(Items.BARRIER);      // 모드가 빠졌을 때
        }
        ItemStack s = new ItemStack(item);
        if (tag != null) {
            try {
                s.setTag(TagParser.parseTag(tag));
            } catch (CommandSyntaxException e) {
                throw new IllegalStateException(e);
            }
        }
        return s;
    }
}
