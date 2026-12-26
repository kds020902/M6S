"""One-off: sneak + right click a deployable shield (either half) picks it back up as a kit: its placer, a defender
(tag hs_def) or a creative player; adventure mode too (RightClickBlock)."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/siege/"


def patch(path, pairs):
    s = open(J + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(J + path, "w", encoding="utf-8").write(s)


patch("GadgetItem.java", [
    ("""        level.setBlock(pos.above(), lower, 3);
        level.setBlock(pos.above(2), lower.setValue(DeployShieldBlock.HALF, DoubleBlockHalf.UPPER), 3);""",
     """        level.setBlock(pos.above(), lower, 3);
        level.setBlock(pos.above(2), lower.setValue(DeployShieldBlock.HALF, DoubleBlockHalf.UPPER), 3);
        ShieldOwners.of(level).put(pos.above(), player.getUUID());   // they may pick it back up"""),
])
patch("GadgetEvents.java", [
    ("""    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getItemStack().getItem() instanceof GadgetItem gadget) || event.getEntity().isSpectator()) {
            return;
        }""", """    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity().isShiftKeyDown() && !event.getEntity().isSpectator() && event.getHand() == InteractionHand.MAIN_HAND
                && event.getLevel().getBlockState(event.getPos()).getBlock() instanceof DeployShieldBlock) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof ServerPlayer player) {
                pickUpShield(level, player, event.getPos());
            }
            return;
        }
        if (!(event.getItemStack().getItem() instanceof GadgetItem gadget) || event.getEntity().isSpectator()) {
            return;
        }"""),
    ("""    /** A punch on a barricade knocks it (the client only sends it when the held item may break barricades). */""",
     """    /**
     * Sneak + right click on either half of a deployable shield: both halves go and the kit comes back (to the empty
     * hand, else the inventory, else at the feet). Its placer, a defender (tag hs_def) or a creative player may.
     */
    private static void pickUpShield(ServerLevel level, ServerPlayer player, BlockPos hit) {
        BlockState s = level.getBlockState(hit);
        BlockPos lower = s.getValue(DeployShieldBlock.HALF) == DoubleBlockHalf.LOWER ? hit : hit.below();
        ShieldOwners owners = ShieldOwners.of(level);
        java.util.UUID owner = owners.get(lower);
        if (!player.getAbilities().instabuild && !player.getTags().contains("hs_def") && !player.getUUID().equals(owner)) {
            player.displayClientMessage(Component.translatable("message.m6s.shield.not_yours").withStyle(ChatFormatting.GOLD), true);
            return;
        }
        owners.remove(lower);
        level.setBlock(lower.above(), Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(lower, Blocks.AIR.defaultBlockState(), 3);
        ItemStack kit = new ItemStack(Siege.SHIELD_KIT.get());
        if (player.getMainHandItem().isEmpty()) {
            player.setItemInHand(InteractionHand.MAIN_HAND, kit);
        } else if (!player.getInventory().add(kit)) {
            player.drop(kit, false);
        }
        level.playSound(null, lower, SoundEvents.ARMOR_EQUIP_IRON, SoundSource.PLAYERS, 1f, 1.1f);
    }

    /** A punch on a barricade knocks it (the client only sends it when the held item may break barricades). */"""),
    ("""import net.minecraft.world.InteractionResult;""", """import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;"""),
])
p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()
a = '''    "message.m6s.barricade.weak": ('''
assert s.count(a) == 1
s = s.replace(a, '''    "message.m6s.shield.not_yours": ("You can't pick up the other team's shield", "다른 팀 방패는 주울 수 없어요"),
''' + a)
open(p, "w", encoding="utf-8").write(s)
print("shield pickup patched")
