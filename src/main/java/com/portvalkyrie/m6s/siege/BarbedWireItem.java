package com.portvalkyrie.m6s.siege;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.WeakHashMap;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.sounds.SoundSource;
import com.portvalkyrie.m6s.M6S;

/** 시즈 수비팀 보조 가젯: 철조망 설치 아이템 (최대 2개) */
public class BarbedWireItem extends Item {
    public BarbedWireItem(Properties props) {
        super(props);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockPos clicked = ctx.getClickedPos();
        var state = level.getBlockState(clicked);
        boolean slope = state.getBlock() instanceof net.minecraft.world.level.block.StairBlock
                || state.getBlock() instanceof net.minecraft.world.level.block.SlabBlock;
        if (ctx.getClickedFace() != Direction.UP && !slope) {
            return InteractionResult.PASS;
        }
        Player player = ctx.getPlayer();
        if (player == null || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        BlockPos above = clicked.above();
        if (!level.getBlockState(above).getCollisionShape(level, above).isEmpty()) {
            return InteractionResult.FAIL;
        }
        if (state.getCollisionShape(level, clicked).isEmpty() || player.isUsingItem()) return InteractionResult.FAIL;
        if (level instanceof ServerLevel) {
            Vec3 at = ctx.getClickLocation();
            if (ctx.getClickedFace() != Direction.UP || state.getBlock() instanceof StairBlock) {
                double top = clicked.getY() + state.getCollisionShape(level, clicked).max(Direction.Axis.Y);
                at = new Vec3(clicked.getX() + 0.5, top, clicked.getZ() + 0.5);
            }
            targets.put(player, new Target(clicked.immutable(), state, at));
        }
        player.startUsingItem(ctx.getHand());
        return InteractionResult.CONSUME;
    }

    public static final int HOLD = 28;
    private record Target(BlockPos pos, net.minecraft.world.level.block.state.BlockState state, Vec3 at) {
        boolean valid(Player p) {
            Level l = p.level();
            return p.isAlive() && !p.isSpectator() && p.getEyePosition().distanceToSqr(at) <= 25
                    && l.getBlockState(pos) == state
                    && l.getBlockState(pos.above()).getCollisionShape(l, pos.above()).isEmpty()
                    && p.getViewVector(1).dot(at.subtract(p.getEyePosition()).normalize()) > 0.72;
        }
    }
    private final WeakHashMap<Player, Target> targets = new WeakHashMap<>();

    @Override
    public int getUseDuration(ItemStack stack) { return HOLD; }

    @Override
    public void onUseTick(Level level, LivingEntity user, ItemStack stack, int left) {
        if (!(level instanceof ServerLevel sl) || !(user instanceof Player p)) return;
        Target t = targets.get(p);
        if (t == null || !t.valid(p)) {
            targets.remove(p);
            p.stopUsingItem();
            return;
        }
        int tick = HOLD - left;
        if (tick == 1 || tick == 16) {
            sl.playSound(null, t.pos, (tick == 1 ? M6S.WIRE_GRIP : M6S.WIRE_PULL).get(), SoundSource.PLAYERS, 0.75f, 1f);
        }
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity user, int left) {
        if (!level.isClientSide) targets.remove(user);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity user) {
        if (level instanceof ServerLevel sl && user instanceof Player p) {
            Target t = targets.remove(p);
            if (t != null && t.valid(p) && !stack.isEmpty() && BarbedWireEntity.place(sl, t.at, p) != null
                    && !p.getAbilities().instabuild) stack.shrink(1);
        }
        return stack;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tip, TooltipFlag flag) {
        tip.add(Component.translatable("item.m6s.barbed_wire.desc").withStyle(ChatFormatting.GRAY));
    }
}
