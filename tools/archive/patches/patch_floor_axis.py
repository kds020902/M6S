"""One-off (user): floorboards and their joists get a direction. floor_oak/floor_walnut: `axis` x|z (default x, today's
look), from the placer's facing, the boards along it. floor_joists: the same `axis` (the boards'), parallel I-beams
across it only, board stubs only on the two sides where the boards' ends meet the floor left; a floorboard breaking
into joists hands its axis on."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"
T = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "siege/Siege.java", [
    ("""                return id.equals("wood_hatch") ? new HatchBlock(props) : new BreakableBlock(BreakableBlock.Kind.WOOD, props);""",
     """                return id.equals("wood_hatch") ? new HatchBlock(props) : id.startsWith("floor_") ? new FloorBlock(props)
                        : new BreakableBlock(BreakableBlock.Kind.WOOD, props);"""),
])

patch(J + "siege/FloorJoistsBlock.java", [
    (""" * What breakable floorboards leave when bullets, melee or a charge break them (R6's floor joists): dark steel
 * I-beams in a grid, splintered board stubs where the hole meets the floor that is left (`north` .. `west`, worked
 * out from the neighbours).""", """ * What breakable floorboards leave when bullets, melee or a charge break them (R6's floor joists): parallel dark
 * steel I-beams across the boards' direction (`axis`, the boards': handed on by the floorboard, or from the placer's
 * facing), splintered board stubs where the boards' ends meet the floor that is left (`north` .. `west`, worked out
 * from the neighbours; the model shows the two sides across `axis`)."""),
    ("""    public static final BooleanProperty WEST = BlockStateProperties.WEST;""", """    public static final BooleanProperty WEST = BlockStateProperties.WEST;
    /** the boards' direction (FloorBlock.AXIS); the beams run across it */
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;"""),
    ("""        registerDefaultState(stateDefinition.any().setValue(WOOD, Wood.OAK).setValue(NORTH, false).setValue(EAST, false)
                .setValue(SOUTH, false).setValue(WEST, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(WOOD, NORTH, EAST, SOUTH, WEST);
    }""", """        registerDefaultState(stateDefinition.any().setValue(WOOD, Wood.OAK).setValue(AXIS, Direction.Axis.X).setValue(NORTH, false)
                .setValue(EAST, false).setValue(SOUTH, false).setValue(WEST, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(WOOD, AXIS, NORTH, EAST, SOUTH, WEST);
    }"""),
    ("""    /** the joists for `pos`, stubs toward each neighbour that is still floor */
    public static BlockState shaped(BlockGetter level, BlockPos pos, Wood wood) {
        BlockState s = Siege.FLOOR_JOISTS.get().defaultBlockState().setValue(WOOD, wood);""",
     """    /** the joists for `pos` under boards along `axis`, stubs toward each neighbour that is still floor */
    public static BlockState shaped(BlockGetter level, BlockPos pos, Wood wood, Direction.Axis axis) {
        BlockState s = Siege.FLOOR_JOISTS.get().defaultBlockState().setValue(WOOD, wood).setValue(AXIS, axis);"""),
    ("""        return shaped(ctx.getLevel(), ctx.getClickedPos(), Wood.OAK);
    }""", """        return shaped(ctx.getLevel(), ctx.getClickedPos(), Wood.OAK, ctx.getHorizontalDirection().getAxis());
    }

    @Override
    public BlockState rotate(BlockState state, net.minecraft.world.level.block.Rotation rotation) {
        return FloorBlock.turn(state, rotation, AXIS);
    }"""),
])

patch(J + "siege/Breakables.java", [
    ("""            level.setBlock(pos, FloorJoistsBlock.shaped(level, pos, wood), 3);""",
     """            level.setBlock(pos, FloorJoistsBlock.shaped(level, pos, wood, st.getValue(FloorBlock.AXIS)), 3);   // across the same way"""),
])

patch(T, [
    ("""            save_json(f"models/block/{bid}_{k}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/{bid}_{k}"}})
            variants[f"crack={k}"] = {"model": f"{NS}:block/{bid}_{k}"}""",
     """            save_json(f"models/block/{bid}_{k}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/{bid}_{k}"}})
            if bid in ("floor_oak", "floor_walnut"):   # the boards run along `axis`: x as drawn, z turned a quarter
                for axis, rot in (("x", 0), ("z", 90)):
                    variants[f"axis={axis},crack={k}"] = {"model": f"{NS}:block/{bid}_{k}", **({"y": rot} if rot else {})}
            else:
                variants[f"crack={k}"] = {"model": f"{NS}:block/{bid}_{k}"}"""),
    ("""# joists every half block both ways (gaps 5 px), the cross ones a pixel lower so the flanges don't fight
JOISTS = [e for c in (4, 12) for e in ibeam("x", c, 16)] + [e for c in (4, 12) for e in ibeam("z", c, 15)]""",
     """# parallel joists every half block (gaps 5 px), across the boards: drawn along z for boards along x (axis=x)
JOISTS = [e for c in (4, 12) for e in ibeam("z", c, 16)]"""),
    ("""joist_parts = [{"apply": {"model": f"{NS}:block/floor_joists"}}]""",
     """joist_parts = [{"when": {"axis": "x"}, "apply": {"model": f"{NS}:block/floor_joists"}},
               {"when": {"axis": "z"}, "apply": {"model": f"{NS}:block/floor_joists", "y": 90}}]"""),
    ("""    for side, rot in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
        apply = {"model": f"{NS}:block/floor_joists_stub_{wood}"}
        if rot:
            apply["y"] = rot
        joist_parts.append({"when": {side: "true", "wood": wood}, "apply": apply})""",
     """    # the boards' broken ends: only where they run into the hole (east/west for boards along x, north/south along z)
    for side, rot, axis in (("north", 0, "z"), ("east", 90, "x"), ("south", 180, "z"), ("west", 270, "x")):
        apply = {"model": f"{NS}:block/floor_joists_stub_{wood}"}
        if rot:
            apply["y"] = rot
        joist_parts.append({"when": {side: "true", "wood": wood, "axis": axis}, "apply": apply})"""),
])
print("floor axis patched")
