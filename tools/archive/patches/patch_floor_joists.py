"""One-off (group 4): m6s:floor_joists. Broken floorboards (not hatches) leave their joists: registered with an item
in the creative tab after the hatch, put in by Breakables.destroy, passed by bullets."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "siege/Siege.java", [
    ("""    public static final RegistryObject<Block> FRONT_DOOR = BLOCKS.register("front_door", () -> new FrontDoorBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.WOOD).strength(1.0f, 3600000f).sound(SoundType.WOOD).noLootTable().noOcclusion()));""",
     """    public static final RegistryObject<Block> FRONT_DOOR = BLOCKS.register("front_door", () -> new FrontDoorBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.WOOD).strength(1.0f, 3600000f).sound(SoundType.WOOD).noLootTable().noOcclusion()));
    /** what broken floorboards leave (R6): steel joists, walked on, seen and shot through */
    public static final RegistryObject<Block> FLOOR_JOISTS = BLOCKS.register("floor_joists", () -> new FloorJoistsBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.METAL).strength(50f, 3600000f).sound(SoundType.METAL).noLootTable().noOcclusion()
            .isViewBlocking((s, l, p) -> false).isSuffocating((s, l, p) -> false).isRedstoneConductor((s, l, p) -> false)));"""),
    ("""        for (RegistryObject<Block> b : List.of(GATE_PANEL, FRONT_DOOR)) {""",
     """        for (RegistryObject<Block> b : List.of(GATE_PANEL, FRONT_DOOR, FLOOR_JOISTS)) {"""),
    ("""                "siding_blue", "wallpaper_red", "wallpaper_green", "brick_wall", "cinder_wall", "concrete_wall", "floor_oak", "floor_walnut",
                "wood_hatch"));""", """                "siding_blue", "wallpaper_red", "wallpaper_green", "brick_wall", "cinder_wall", "concrete_wall", "floor_oak", "floor_walnut",
                "wood_hatch", "floor_joists"));"""),
])

patch(J + "siege/Breakables.java", [
    ("""    /** M6S blocks a bullet flies through (doing its damage on the way): wood and barricades. */
    public static boolean bulletPasses(BlockState s) {
        return s.getBlock() instanceof BreakableBlock b && b.kind != BreakableBlock.Kind.CONCRETE;
    }""", """    /** M6S blocks a bullet flies through (doing its damage on the way): wood and barricades; the joists of a broken floor. */
    public static boolean bulletPasses(BlockState s) {
        return s.getBlock() instanceof BreakableBlock b && b.kind != BreakableBlock.Kind.CONCRETE || s.getBlock() instanceof FloorJoistsBlock;
    }"""),
    ("""        List<BlockPos> hatch = hatchUnit(level, pos);
        if (!hatch.isEmpty()) {
            destroyUnit(level, hatch);
            return true;
        }
        return level.destroyBlock(pos, false);
    }""", """        List<BlockPos> hatch = hatchUnit(level, pos);
        if (!hatch.isEmpty()) {
            destroyUnit(level, hatch);
            return true;
        }
        BlockState st = level.getBlockState(pos);
        FloorJoistsBlock.Wood wood = FloorJoistsBlock.woodOf(st);
        if (wood != null) {   // floorboards leave their joists (R6): no way down but a hatch
            level.levelEvent(2001, pos, Block.getId(st));
            level.setBlock(pos, FloorJoistsBlock.shaped(level, pos, wood), 3);
            return true;
        }
        return level.destroyBlock(pos, false);
    }"""),
    ("""            if (!s.isAir() && !s.is(BULLET_IGNORE) && !s.getCollisionShape(level, mp).isEmpty()) {
                return;
            }""", """            if (!s.isAir() && !s.is(BULLET_IGNORE) && !(s.getBlock() instanceof FloorJoistsBlock) && !s.getCollisionShape(level, mp).isEmpty()) {
                return;
            }"""),
])
print("floor joists patched")
