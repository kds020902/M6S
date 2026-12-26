ROOT = 'E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/'


def patch(path, pairs):
    p = ROOT + path
    s = open(p, encoding='utf-8').read()
    for a, b in pairs:
        n = s.count(a)
        assert n == 1, (path, n, a[:80])
        s = s.replace(a, b)
    open(p, 'w', encoding='utf-8', newline='\n').write(s)


patch('siege/BarricadeBlock.java', [
('''    /**
     * The states a barricade over these cells (the room side of an opening, FACING out through it) starts as: each
     * cell's place, a window's (`window`) bottom row with its skirt, a door's without its lowest board.
     */
    public static Map<BlockPos, BlockState> planned(BlockState base, List<BlockPos> cells, Direction facing, boolean window) {''',
'''    /** room for a barricade cell: air, a barricade's straps, or a carpet or the like it takes the place of */
    public static boolean room(BlockState s) {
        return s.isAir() || s.getBlock() instanceof BarricadeBlock && mask(s) == 0 || s.canBeReplaced()
                || s.getBlock() instanceof net.minecraft.world.level.block.CarpetBlock;
    }

    /** a window's barricade: open under its bottom row (a door's stands on the floor) */
    public static boolean window(BlockGetter level, List<BlockPos> cells) {
        int y0 = cells.stream().mapToInt(BlockPos::getY).min().orElse(0);
        for (BlockPos c : cells) {
            if (c.getY() == y0 && !level.getBlockState(c.below()).getCollisionShape(level, c.below()).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** the states a barricade over these cells goes up as (the deploy, and its ghost) */
    public static Map<BlockPos, BlockState> layout(BlockGetter level, List<BlockPos> cells, Direction facing) {
        return planned(Siege.BARRICADE.get().defaultBlockState(), cells, facing, window(level, cells));
    }

    /**
     * The states a barricade over these cells (the room side of an opening, FACING out through it) starts as: each
     * cell's place, a window's (`window`) bottom row with its skirt, a door's without its lowest board.
     */
    public static Map<BlockPos, BlockState> planned(BlockState base, List<BlockPos> cells, Direction facing, boolean window) {'''),
])

patch('siege/Deploys.java', [
(''' *   <li>Barricade kit at a doorway or window: boards across the opening (up to 3 x 3), 1.5 s. Window glass in the
 *   opening counts as open and is smashed when the boards go up.</li>''',
''' *   <li>Barricade kit facing a doorway or window (up to 3 x 3): R6's barricade on the player's side, in the room
 *   cells in front of the opening, flush against it (BarricadeBlock), 3 s. A window keeps its glass.</li>'''),
('''    /** What goes up: the cells, and dir = boards' direction (barricade) or the defenders' side (reinforcement). */
    /**''',
'''    /**'''),
('''    public record Plan(Kind kind, List<BlockPos> cells, Direction dir) {''',
'''    /** What goes up: the cells, and dir = out through the opening (barricade) or the defenders' side (reinforcement). */
    public record Plan(Kind kind, List<BlockPos> cells, Direction dir) {'''),
('''                String key = kit ? "message.m6s.barricade.no_opening" : lastFail != null ? lastFail : "message.m6s.reinforce.no_wood";''',
'''                String key = lastFail != null ? lastFail : kit ? "message.m6s.barricade.no_opening" : "message.m6s.reinforce.no_wood";'''),
('''        if (plan.kind == Kind.BARRICADE) {
            Direction.Axis axis = plan.dir.getAxis();
            BlockState bar = Siege.BARRICADE.get().defaultBlockState().setValue(BarricadeBlock.AXIS, axis);
            for (BlockPos c : plan.cells) {
                if (glass(level.getBlockState(c))) {
                    level.destroyBlock(c, false);    // glass break sound and shards
                }
            }
            for (BlockPos c : plan.cells) {
                level.setBlock(c, bar, 3);
            }
            Breakables.resetBarricade(level, plan.cells);
            pushOut(player, plan.cells, axis);''',
'''        if (plan.kind == Kind.BARRICADE) {
            Map<BlockPos, BlockState> states = BarricadeBlock.layout(level, plan.cells, plan.dir);
            for (BlockPos c : plan.cells) {
                level.setBlock(c, states.get(c), 2);
            }
            for (BlockPos c : plan.cells) {   // its own places, not its neighbours' guess
                level.setBlock(c, states.get(c), 3);
            }
            Breakables.resetBarricade(level, plan.cells);
            pushOut(level, plan.cells);'''),
('''                case BARRICADE -> open(s);''',
'''                case BARRICADE -> BarricadeBlock.room(s);'''),
('''    /** Window glass, plain or stained, blocks or panes: smashed when the boards go up. */
    static boolean glass(BlockState s) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(s.getBlock());
        return id != null && id.getPath().contains("glass");
    }

    /** room for a barricade: air, or glass it will smash */
    static boolean open(BlockState s) {
        return s.isAir() || glass(s);
    }

    /** A player standing in the doorway steps back to the side they came from instead of ending up inside the boards. */
    private static void pushOut(ServerPlayer player, List<BlockPos> cells, Direction.Axis axis) {
        BlockPos any = cells.get(0);
        AABB box = player.getBoundingBox();
        boolean inside = false;
        for (BlockPos c : cells) {
            AABB panel = axis == Direction.Axis.X
                    ? new AABB(c.getX(), c.getY(), c.getZ() + 0.375, c.getX() + 1, c.getY() + 1, c.getZ() + 0.625)
                    : new AABB(c.getX() + 0.375, c.getY(), c.getZ(), c.getX() + 0.625, c.getY() + 1, c.getZ() + 1);
            inside |= box.intersects(panel);
        }
        if (!inside) {
            return;
        }
        Vec3 p = player.position();
        if (axis == Direction.Axis.X) {
            double mid = any.getZ() + 0.5;
            player.teleportTo(p.x, p.y, p.z < mid ? mid - 0.83 : mid + 0.83);
        } else {
            double mid = any.getX() + 0.5;
            player.teleportTo(p.x < mid ? mid - 0.83 : mid + 0.83, p.y, p.z);
        }
    }

    /** The doorway or window in front of the player (or the one they stand in), boards across their facing first. */
    static Plan findBarricade(ServerLevel level, ServerPlayer player) {
        Direction facing = player.getDirection();
        BlockPos feet = player.blockPosition();
        Direction[] alongs = {facing.getClockWise(), facing};
        for (int d : new int[]{1, 0, 2}) {
            for (int dy = 0; dy <= 1; dy++) {
                BlockPos c = feet.relative(facing, d).above(dy);
                if (!open(level.getBlockState(c))) {
                    continue;
                }
                for (Direction along : alongs) {
                    Plan o = opening(level, c, along.getAxis());
                    if (o != null) {
                        return o;
                    }
                }
            }
        }
        return null;
    }

    /**
     * The air opening containing start, at most 3 wide along `axis` and 3 high: solid frame at both ends and
     * above, something solid underneath, no full block in front or behind (a passage, not a niche).
     */
    static Plan opening(ServerLevel level, BlockPos start, Direction.Axis axis) {''',
'''    /** Window glass, plain or stained, blocks or panes (it stays: the barricade goes up behind it). */
    static boolean glass(BlockState s) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(s.getBlock());
        return id != null && id.getPath().contains("glass");
    }

    /** an opening's cell: air, or a window's glass */
    static boolean open(BlockState s) {
        return s.isAir() || glass(s);
    }

    /** Anyone standing in the new panel steps back off it, to the side they are on. */
    private static void pushOut(ServerLevel level, List<BlockPos> cells) {
        for (BlockPos c : cells) {
            BlockState s = level.getBlockState(c);
            if (!(s.getBlock() instanceof BarricadeBlock) || s.getCollisionShape(level, c).isEmpty()) {
                continue;
            }
            AABB panel = s.getCollisionShape(level, c).bounds().move(c);
            Direction f = s.getValue(BarricadeBlock.FACING);
            Direction.Axis ax = f.getAxis();
            for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, panel.inflate(0.01))) {
                if (!p.getBoundingBox().intersects(panel) || p.isSpectator()) {
                    continue;
                }
                double mid = (panel.min(ax) + panel.max(ax)) / 2, at = ax == Direction.Axis.X ? p.getX() : p.getZ();
                double to = at < mid ? panel.min(ax) - p.getBbWidth() / 2 - 0.02 : panel.max(ax) + p.getBbWidth() / 2 + 0.02;
                p.teleportTo(ax == Direction.Axis.X ? to : p.getX(), p.getY(), ax == Direction.Axis.Z ? to : p.getZ());
            }
        }
    }

    /**
     * The doorway or window the player faces (one or two blocks ahead): the barricade's cells are the room cells in
     * front of it on the player's side, which must be free (air, a torn-down barricade's straps, a rug).
     */
    static Plan findBarricade(ServerLevel level, ServerPlayer player) {
        Direction facing = player.getDirection();
        BlockPos feet = player.blockPosition();
        for (int d : new int[]{1, 2}) {
            for (int dy = 0; dy <= 1; dy++) {
                BlockPos c = feet.relative(facing, d).above(dy);
                if (!open(level.getBlockState(c))) {
                    continue;
                }
                List<BlockPos> hole = opening(level, c, facing.getClockWise().getAxis());
                if (hole == null) {
                    continue;
                }
                List<BlockPos> cells = new ArrayList<>();
                for (BlockPos o : hole) {
                    BlockPos r = o.relative(facing.getOpposite());
                    BlockState s = level.getBlockState(r);
                    if (BarricadeBlock.standing(s)) {
                        lastFail = "message.m6s.barricade.already";
                        return null;
                    }
                    if (!BarricadeBlock.room(s)) {
                        lastFail = "message.m6s.barricade.no_room";
                        return null;
                    }
                    cells.add(r);
                }
                return new Plan(Kind.BARRICADE, cells, facing);
            }
        }
        return null;
    }

    /**
     * The opening (air or glass) containing start, at most 3 wide along `axis` and 3 high: solid frame at both ends
     * and above, something solid underneath, no full block in front or behind (a passage, not a niche).
     */
    static List<BlockPos> opening(ServerLevel level, BlockPos start, Direction.Axis axis) {'''),
('''        return new Plan(Kind.BARRICADE, cells, along);
    }''',
'''        return cells;
    }'''),
])
print('ok')
