"""One-off (user): (1) the breach charges take the furniture in their reach with them (the hole's 3 x 3 and 2 cells out
on either side of it, no drops, the block's particles; the hard breach silent as always); (2) a carpet or other thin
covering on the floor no longer stops a charge or a reinforcement: the floor under it is the target."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(J + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(J + path, "w", encoding="utf-8").write(s)


patch("siege/Breakables.java", [
    ("""    /** a block's breaking: vanilla's particles and sound, or (quiet) the same particles only */""",
     """    /** the map's furniture: whole furniture mods and vanilla's decor (never anything a wall, floor, stair or door is made of) */
    private static final Set<String> FURNITURE_MODS = Set.of("refurbished_furniture", "tarkovdayz", "frontline_decorations");
    private static final Set<Block> DECOR = Set.of(net.minecraft.world.level.block.Blocks.LANTERN, net.minecraft.world.level.block.Blocks.SOUL_LANTERN,
            net.minecraft.world.level.block.Blocks.CHAIN, net.minecraft.world.level.block.Blocks.BOOKSHELF,
            net.minecraft.world.level.block.Blocks.CHISELED_BOOKSHELF, net.minecraft.world.level.block.Blocks.CRAFTING_TABLE,
            net.minecraft.world.level.block.Blocks.SMITHING_TABLE, net.minecraft.world.level.block.Blocks.SMOKER,
            net.minecraft.world.level.block.Blocks.FURNACE, net.minecraft.world.level.block.Blocks.BLAST_FURNACE,
            net.minecraft.world.level.block.Blocks.GRINDSTONE, net.minecraft.world.level.block.Blocks.JUKEBOX,
            net.minecraft.world.level.block.Blocks.LOOM, net.minecraft.world.level.block.Blocks.CARTOGRAPHY_TABLE,
            net.minecraft.world.level.block.Blocks.FLETCHING_TABLE, net.minecraft.world.level.block.Blocks.STONECUTTER,
            net.minecraft.world.level.block.Blocks.LECTERN, net.minecraft.world.level.block.Blocks.BARREL,
            net.minecraft.world.level.block.Blocks.CHEST, net.minecraft.world.level.block.Blocks.TRAPPED_CHEST,
            net.minecraft.world.level.block.Blocks.COMPOSTER, net.minecraft.world.level.block.Blocks.BREWING_STAND,
            net.minecraft.world.level.block.Blocks.BELL, net.minecraft.world.level.block.Blocks.DECORATED_POT,
            net.minecraft.world.level.block.Blocks.ENCHANTING_TABLE, net.minecraft.world.level.block.Blocks.CAKE);

    public static boolean furniture(BlockState s) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(s.getBlock());
        if (id == null) {
            return false;
        }
        if (FURNITURE_MODS.contains(id.getNamespace())) {
            return true;
        }
        return "minecraft".equals(id.getNamespace()) && (s.getBlock() instanceof net.minecraft.world.level.block.CarpetBlock
                || s.is(net.minecraft.tags.BlockTags.BEDS) || s.is(net.minecraft.tags.BlockTags.FLOWER_POTS)
                || s.is(net.minecraft.tags.BlockTags.CANDLES) || s.is(net.minecraft.tags.BlockTags.CANDLE_CAKES)
                || s.is(net.minecraft.tags.BlockTags.BANNERS) || s.is(net.minecraft.tags.BlockTags.ALL_SIGNS)
                || s.is(net.minecraft.tags.BlockTags.ANVIL) || s.is(net.minecraft.tags.BlockTags.CAULDRONS) || DECOR.contains(s.getBlock()));
    }

    /** a piece of furniture gone in a blast: its particles (and, unless quiet, its break sound), nothing dropped, not even what was in it */
    public static void removeFurniture(ServerLevel level, BlockPos pos, boolean quiet) {
        BlockState st = level.getBlockState(pos);
        breakEffect(level, pos, st, quiet);
        net.minecraft.world.Clearable.tryClear(level.getBlockEntity(pos));
        level.removeBlock(pos, false);
    }

    /**
     * A carpet or another thin covering lying on the floor under it (a rug on floorboards or a hatch): a gadget aimed at
     * it is aimed at the floor, from above at the covering's top (a charge sits on the carpet, the carpet goes with it).
     * Anything else as it was.
     */
    public static BlockHitResult underCovering(net.minecraft.world.level.BlockGetter level, HitResult aim) {
        if (!(aim instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            return aim instanceof BlockHitResult b ? b : null;
        }
        BlockPos pos = hit.getBlockPos();
        BlockState s = level.getBlockState(pos);
        net.minecraft.world.phys.shapes.VoxelShape shape = s.getShape(level, pos);
        boolean thin = s.getBlock() instanceof net.minecraft.world.level.block.CarpetBlock
                || !shape.isEmpty() && shape.min(Direction.Axis.Y) <= 1e-3 && shape.max(Direction.Axis.Y) <= 2.01 / 16;
        if (!thin || level.getBlockState(pos.below()).isAir()) {
            return hit;
        }
        double top = pos.getY() + (shape.isEmpty() ? 1 / 16.0 : shape.max(Direction.Axis.Y));
        return new BlockHitResult(new Vec3(hit.getLocation().x, top, hit.getLocation().z), Direction.UP, pos.below(), hit.isInside());
    }

    /** a block's breaking: vanilla's particles and sound, or (quiet) the same particles only */"""),
    ("""import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;""", """import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;"""),
])

patch("siege/ChargeEntity.java", [
    ("""    /** a floor or hatch cell, wooden or reinforced */""", """    /**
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

    /** a floor or hatch cell, wooden or reinforced */"""),
    ("""            case BREACH -> {
                openHole(level, false, 2);
                effects(level, position(), true, true);""", """            case BREACH -> {
                openHole(level, false, 2);
                clearFurniture(level, 2);
                effects(level, position(), true, true);"""),
    ("""                    openHole(level, true, 3);
                    effects(level, position(), true, false);""", """                    openHole(level, true, 3);
                    clearFurniture(level, 3);
                    effects(level, position(), true, false);"""),
])

patch("siege/GadgetEvents.java", [
    ("""            event.setCancellationResult(event.getEntity().isUsingItem() ? InteractionResult.CONSUME
                    : gadget.startHold(event.getLevel(), event.getEntity(), event.getHand(), event.getHitVec()));""",
     """            event.setCancellationResult(event.getEntity().isUsingItem() ? InteractionResult.CONSUME
                    : gadget.startHold(event.getLevel(), event.getEntity(), event.getHand(), gadget.isCharge()
                    ? Breakables.underCovering(event.getLevel(), event.getHitVec()) : event.getHitVec()));   // a charge on a rug: the floor"""),
])

patch("siege/GadgetItem.java", [
    ("""    private static boolean aimingAt(ServerPlayer player, BlockHitResult held) {
        HitResult now = player.pick(player.getBlockReach(), 1f, false);""",
     """    private static boolean aimingAt(ServerPlayer player, BlockHitResult held) {
        HitResult now = Breakables.underCovering(player.level(), player.pick(player.getBlockReach(), 1f, false));"""),
])

patch("client/ChargeClient.java", [
    ("""                    HitResult hit = p.pick(GadgetItem.CHARGE_REACH + 0.5, 1f, false);""",
     """                    HitResult hit = com.portvalkyrie.m6s.siege.Breakables.underCovering(mc.level, p.pick(GadgetItem.CHARGE_REACH + 0.5, 1f, false));"""),
])

patch("siege/Deploys.java", [
    ("""        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(REACH)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }""", """        BlockHitResult hit = Breakables.underCovering(level, level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(REACH)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player)));   // a rug on a hatch: the hatch
        if (hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }"""),
])
print("furniture + carpet patched")
