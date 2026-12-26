"""One-off: a 2 x 2 of hatches is one hatch (shared damage, opens at once, one big trapdoor); so is its steel version."""
S = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(S + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(S + path, "w", encoding="utf-8").write(s)


patch("siege/Siege.java", [
    ("""        for (String id : WOOD) {
            BREAKABLE.put(id, BLOCKS.register(id, () -> new BreakableBlock(BreakableBlock.Kind.WOOD, BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD).strength(1.0f, 1200f).sound(SoundType.WOOD).noLootTable())));
        }""", """        for (String id : WOOD) {
            BREAKABLE.put(id, BLOCKS.register(id, () -> {
                BlockBehaviour.Properties props = BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.0f, 1200f)
                        .sound(SoundType.WOOD).noLootTable();
                return id.equals("wood_hatch") ? new HatchBlock(props) : new BreakableBlock(BreakableBlock.Kind.WOOD, props);
            }));
        }"""),
])

patch("siege/ReinforcedWallBlock.java", [
    ("""    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);""",
     """    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);
    /** a steel floor made from a 2 x 2 hatch keeps its corner: one big plate, one unit for the hard breach */
    public static final EnumProperty<HatchBlock.Quad> QUAD = HatchBlock.QUAD;"""),
    ("""        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, Part.BOTTOM));""",
     """        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, Part.BOTTOM)
                .setValue(QUAD, HatchBlock.Quad.SINGLE));"""),
    ("""        builder.add(FACING, PART);""", """        builder.add(FACING, PART, QUAD);"""),
    ("""     * the tagilla mod; worlds saved then""", """     * the tagilla mod; worlds saved then"""),
] if False else [
    ("""    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);""",
     """    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);
    /** a steel floor made from a 2 x 2 hatch keeps its corner: one big plate, one unit for the hard breach */
    public static final EnumProperty<HatchBlock.Quad> QUAD = HatchBlock.QUAD;"""),
    ("""        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, Part.BOTTOM));""",
     """        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, Part.BOTTOM)
                .setValue(QUAD, HatchBlock.Quad.SINGLE));"""),
    ("""        builder.add(FACING, PART);""", """        builder.add(FACING, PART, QUAD);"""),
])

patch("siege/Breakables.java", [
    ("""    public static void damage(ServerLevel level, BlockPos pos, float amount) {
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof BreakableBlock b) || amount <= 0) {
            return;
        }
        if (b.kind == BreakableBlock.Kind.BARRICADE) {
            barricadeDamage(level, unit(level, pos), amount);
            return;
        }""", """    /** a 2 x 2 hatch, wooden or steel: its four cells (empty if pos is not part of one) */
    public static List<BlockPos> hatchUnit(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof HatchBlock && s.getValue(HatchBlock.QUAD) != HatchBlock.Quad.SINGLE) {
            return HatchBlock.square(level, pos, s.getValue(HatchBlock.QUAD), x -> x.getBlock() instanceof HatchBlock);
        }
        if (s.getBlock() instanceof ReinforcedWallBlock && s.getValue(ReinforcedWallBlock.FACING) == Direction.UP
                && s.getValue(ReinforcedWallBlock.QUAD) != HatchBlock.Quad.SINGLE) {
            return HatchBlock.square(level, pos, s.getValue(ReinforcedWallBlock.QUAD),
                    x -> x.getBlock() instanceof ReinforcedWallBlock && x.getValue(ReinforcedWallBlock.FACING) == Direction.UP);
        }
        return List.of();
    }

    public static void damage(ServerLevel level, BlockPos pos, float amount) {
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof BreakableBlock b) || amount <= 0) {
            return;
        }
        if (b.kind == BreakableBlock.Kind.BARRICADE) {
            barricadeDamage(level, unit(level, pos), amount);
            return;
        }
        List<BlockPos> hatch = hatchUnit(level, pos);
        if (!hatch.isEmpty()) {
            unitDamage(level, hatch, amount, BreakableBlock.Kind.WOOD.hp, false);
            return;
        }"""),
    ("""    /** The whole barricade takes the hit: shared damage, one crack stage on every cell, one knock. */
    private static void barricadeDamage(ServerLevel level, List<BlockPos> unit, float amount) {
        if (unit.isEmpty()) {
            return;
        }
        long key = anchor(unit).asLong();
        Long2FloatOpenHashMap pool = UNIT_DAMAGE.computeIfAbsent(level.dimension(), k -> new Long2FloatOpenHashMap());
        float acc = pool.get(key) + amount;
        if (acc >= BARRICADE_HP - 0.01f) {
            destroyUnit(level, unit);
            return;
        }
        pool.put(key, acc);
        int crack = Math.min(3, (int) (4 * acc / BARRICADE_HP));""", """    /** The whole barricade takes the hit: shared damage, one crack stage on every cell, one knock. */
    private static void barricadeDamage(ServerLevel level, List<BlockPos> unit, float amount) {
        unitDamage(level, unit, amount, BARRICADE_HP, true);
    }

    /** A unit (barricade or 2 x 2 hatch) takes the hit: one pool of hp, one crack stage on every cell. */
    private static void unitDamage(ServerLevel level, List<BlockPos> unit, float amount, float hp, boolean barricade) {
        if (unit.isEmpty()) {
            return;
        }
        long key = anchor(unit).asLong();
        Long2FloatOpenHashMap pool = UNIT_DAMAGE.computeIfAbsent(level.dimension(), k -> new Long2FloatOpenHashMap());
        float acc = pool.get(key) + amount;
        if (acc >= hp - 0.01f) {
            destroyUnit(level, unit);
            return;
        }
        pool.put(key, acc);
        int crack = Math.min(3, (int) (4 * acc / hp));"""),
    ("""        for (BlockPos c : unit) {
            BlockState s = level.getBlockState(c);
            if (s.getValue(BreakableBlock.CRACK) != crack) {
                level.setBlock(c, s.setValue(BreakableBlock.CRACK, crack), 3);
            }
        }
        long now = level.getGameTime();""", """        for (BlockPos c : unit) {
            BlockState s = level.getBlockState(c);
            if (s.hasProperty(BreakableBlock.CRACK) && s.getValue(BreakableBlock.CRACK) != crack) {
                level.setBlock(c, s.setValue(BreakableBlock.CRACK, crack), 3);
            }
        }
        if (!barricade) {
            return;
        }
        long now = level.getGameTime();"""),
    ("""    /** The barricade comes down in one go: splinters from every cell, the user's break sound once. */
    private static void destroyUnit(ServerLevel level, List<BlockPos> unit) {
        if (unit.isEmpty()) {
            return;
        }
        Long2FloatOpenHashMap pool = UNIT_DAMAGE.get(level.dimension());
        if (pool != null) {
            pool.remove(anchor(unit).asLong());
        }
        Vec3 c = centre(unit);
        level.playSound(null, BlockPos.containing(c), M6S.BARRICADE_BREAK.get(), SoundSource.BLOCKS, 1.2f, 0.95f + level.random.nextFloat() * 0.1f);""",
     """    /**
     * A unit comes down in one go: splinters from every cell and one break sound (the user's for a barricade, the
     * block's own for a hatch).
     */
    private static void destroyUnit(ServerLevel level, List<BlockPos> unit) {
        if (unit.isEmpty()) {
            return;
        }
        Long2FloatOpenHashMap pool = UNIT_DAMAGE.get(level.dimension());
        if (pool != null) {
            pool.remove(anchor(unit).asLong());
        }
        Vec3 c = centre(unit);
        BlockState first = level.getBlockState(unit.get(0));
        if (first.getBlock() instanceof BarricadeBlock) {
            level.playSound(null, BlockPos.containing(c), M6S.BARRICADE_BREAK.get(), SoundSource.BLOCKS, 1.2f, 0.95f + level.random.nextFloat() * 0.1f);
        } else {
            level.playSound(null, BlockPos.containing(c), first.getSoundType().getBreakSound(), SoundSource.BLOCKS, 1.2f, 0.8f);
        }"""),
    ("""        if (level.getBlockState(pos).getBlock() instanceof BarricadeBlock) {
            destroyUnit(level, unit(level, pos));
            return true;
        }
        return level.destroyBlock(pos, false);""", """        if (level.getBlockState(pos).getBlock() instanceof BarricadeBlock) {
            destroyUnit(level, unit(level, pos));
            return true;
        }
        List<BlockPos> hatch = hatchUnit(level, pos);
        if (!hatch.isEmpty()) {
            destroyUnit(level, hatch);
            return true;
        }
        return level.destroyBlock(pos, false);"""),
    ("""                    } else if (w.done.add(cell)) {
                        damage(level, mp.immutable(), w.units * w.factor);
                    }""", """                    } else {
                        List<BlockPos> hatch = hatchUnit(level, mp.immutable());
                        if (hatch.isEmpty() ? w.done.add(cell) : w.done.add(anchor(hatch).asLong())) {
                            damage(level, mp.immutable(), w.units * w.factor);
                        }
                    }"""),
])

patch("siege/Deploys.java", [
    ("""        if (face == Direction.UP) {
            if (!isFloorWood(aimed)) {
                return null;
            }
            int dx""", """        if (face == Direction.UP) {
            if (!isFloorWood(aimed)) {
                return null;
            }
            List<BlockPos> hatch = Breakables.hatchUnit(level, pos);
            if (hatch.size() == 4) {   // a big hatch is reinforced whole
                return new Plan(Kind.FLOOR, hatch, Direction.UP);
            }
            int dx"""),
    ("""            BlockState steel = Siege.REINFORCED.get().defaultBlockState().setValue(ReinforcedWallBlock.FACING, plan.dir);
            for (BlockPos c : plan.cells) {
                boolean below = plan.cells.contains(c.below());
                boolean above = plan.cells.contains(c.above());
                level.setBlock(c, steel.setValue(ReinforcedWallBlock.PART, ReinforcedWallBlock.partFor(plan.dir, below, above)), 3);
            }""", """            BlockState steel = Siege.REINFORCED.get().defaultBlockState().setValue(ReinforcedWallBlock.FACING, plan.dir);
            List<HatchBlock.Quad> quads = new ArrayList<>();   // a big hatch stays one plate: its corners carry over
            for (BlockPos c : plan.cells) {
                BlockState was = level.getBlockState(c);
                quads.add(was.getBlock() instanceof HatchBlock ? was.getValue(HatchBlock.QUAD) : HatchBlock.Quad.SINGLE);
            }
            for (int i = 0; i < plan.cells.size(); i++) {
                BlockPos c = plan.cells.get(i);
                boolean below = plan.cells.contains(c.below());
                boolean above = plan.cells.contains(c.above());
                level.setBlock(c, steel.setValue(ReinforcedWallBlock.PART, ReinforcedWallBlock.partFor(plan.dir, below, above))
                        .setValue(ReinforcedWallBlock.QUAD, quads.get(i)), 3);
            }"""),
])
print("hatch patched")
