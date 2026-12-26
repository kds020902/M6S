package com.portvalkyrie.m6s.siege;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.scores.Team;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;
import java.util.function.Predicate;

/** 바닥에 내려놓는 가젯(재머, 코나, 방탄판 가방, 가스통, 함정, 방패)이 함께 쓰는 규칙 */
final class Placed {
    private Placed() {
    }

    /** 놓은 사람의 편이 아닌지 확인. 놓은 사람도 그 뒤 다른 팀으로 옮겼으면 적으로 봄 */
    static boolean enemy(@Nullable Entity e, @Nullable UUID owner, String team) {
        if (e == null) {
            return true;
        }
        if (e.isSpectator()) {
            return false;
        }
        Team t = e.getTeam();
        if (e.getUUID().equals(owner)) {
            return !team.isEmpty() && t != null && !team.equals(t.getName());
        }
        return team.isEmpty() || t == null || !team.equals(t.getName());
    }

    /**
     * 피해 원인으로 넘길 설치자. 맞는 사람이 설치자 본인(공수 교대 뒤)이면 null:
     * 본인을 원인으로 넘기면 같은 팀 아군 공격으로 보고 피해가 안 들어감
     */
    @Nullable
    static Entity causer(ServerLevel level, @Nullable UUID owner, Entity victim) {
        return owner == null || victim.getUUID().equals(owner) ? null : level.getEntity(owner);
    }

    /** 이 피해로 부서지는지 확인: 총알과 폭발은 누구 것이든, 손은 적의 것만 */
    static boolean breaks(DamageSource source, Predicate<Entity> enemy) {
        return source.is(DamageTypeTags.IS_PROJECTILE) || source.getDirectEntity() instanceof Projectile
                || source.is(DamageTypeTags.IS_EXPLOSION) || source.isCreativePlayer()
                || source.getEntity() != null && enemy.test(source.getEntity());
    }

    /** 회수한 가젯을 돌려줌: 빈손이면 손, 아니면 인벤토리, 가득 차면 바닥 */
    static void giveBack(ServerPlayer p, ItemStack item) {
        if (p.getMainHandItem().isEmpty()) {
            p.setItemInHand(InteractionHand.MAIN_HAND, item);
        } else if (!p.getInventory().add(item)) {
            p.drop(item, false);
        }
    }
}
