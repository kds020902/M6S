"""One-off: the reinforcement deploy plays m6s:reinforce_deploy (cut on cancel), sets SIDE, and lays one plate over a
2 x 2 floorboard patch; the stop message says whether it was cancelled; the two new sound events."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(J + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(J + path, "w", encoding="utf-8").write(s)


patch("siege/Deploys.java", [
    (""" *   <li>Reinforcement facing a wooden wall: steel over two columns floor to ceiling (connected wood only), or
 *   looking down at a wooden floor or hatch: a 2 x 2 patch, 2 s. The defenders' side is the player's side.</li>""",
     """ *   <li>Reinforcement facing a wooden wall: steel over two columns floor to ceiling (connected wood only), or
 *   looking down at a wooden floor or hatch: a 2 x 2 patch, 2 s. The defenders' side is the player's side. As in
 *   Siege: the folded unit is set down at the foot of the wall, the slats run up to the ceiling, the lever fires the
 *   anchors through and the panel is locked (on a floor: the plate is laid down, opens over the hatch, bolts in).
 *   One sound, m6s:reinforce_deploy, cut so its clank lands on the lock (DeployClient.LOCK).</li>"""),
    ("""        } else {
            level.playSound(null, plan.at(), SoundEvents.IRON_DOOR_OPEN, SoundSource.PLAYERS, 0.9f, 0.6f);
        }
    }""", """        } else {
            level.playSound(null, plan.at(), M6S.REINFORCE_DEPLOY.get(), SoundSource.PLAYERS, 1f, 1f);
        }
    }"""),
    ("""    private static void stop(ServerPlayer player, Kind kind, boolean cancelled) {
        JOBS.remove(player.getUUID());
        RELEASE.add(player.getUUID());
        M6SNet.sendAround(player, DeployMessage.stop(player.getId()));
        if (cancelled) {
            player.displayClientMessage(Component.translatable(prefix(kind) + "cancelled").withStyle(ChatFormatting.GRAY), true);
        }
    }""", """    private static void stop(ServerPlayer player, Kind kind, boolean cancelled) {
        Job job = JOBS.remove(player.getUUID());
        RELEASE.add(player.getUUID());
        M6SNet.sendAround(player, DeployMessage.stop(player.getId(), cancelled));
        if (cancelled) {
            player.displayClientMessage(Component.translatable(prefix(kind) + "cancelled").withStyle(ChatFormatting.GRAY), true);
            if (kind != Kind.BARRICADE && job != null) {   // the panel drops back: cut its sound for everyone in earshot
                Vec3 c = job.plan.centre();
                ClientboundStopSoundPacket cut = new ClientboundStopSoundPacket(M6S.REINFORCE_DEPLOY.getId(), SoundSource.PLAYERS);
                for (ServerPlayer p : player.serverLevel().players()) {
                    if (p.distanceToSqr(c) < 24 * 24) {
                        p.connection.send(cut);
                    }
                }
            }
        }
    }"""),
    ("""        } else {
            if (t == 6 || t == 14) {     // the panel grinding up out of the floor
                level.playSound(null, at, SoundEvents.GRINDSTONE_USE, SoundSource.PLAYERS, 0.5f, 0.6f);
            }
            if (t == 24) {               // the struts kicking out
                level.playSound(null, at, SoundEvents.PISTON_EXTEND, SoundSource.PLAYERS, 1.0f, 0.7f);
            }
            if (t == 32) {
                level.playSound(null, at, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.PLAYERS, 1.0f, 0.6f);
            }
        }
    }""", """        }
    }"""),
    ("""            BlockState steel = Siege.REINFORCED.get().defaultBlockState().setValue(ReinforcedWallBlock.FACING, plan.dir);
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
            }
            level.playSound(null, plan.at(), SoundEvents.ANVIL_PLACE, SoundSource.PLAYERS, 0.8f, 1.1f);""",
     """            BlockState steel = Siege.REINFORCED.get().defaultBlockState().setValue(ReinforcedWallBlock.FACING, plan.dir);
            List<HatchBlock.Quad> quads = new ArrayList<>();   // a big hatch stays one plate: its corners carry over
            boolean square = plan.kind == Kind.FLOOR && squarePatch(plan.cells);
            for (BlockPos c : plan.cells) {
                BlockState was = level.getBlockState(c);
                quads.add(was.getBlock() instanceof HatchBlock ? was.getValue(HatchBlock.QUAD)
                        : square ? corner(plan.cells, c) : HatchBlock.Quad.SINGLE);   // floorboards: one plate over a 2 x 2 too
            }
            Direction left = plan.dir.getClockWise();
            for (int i = 0; i < plan.cells.size(); i++) {
                BlockPos c = plan.cells.get(i);
                boolean below = plan.cells.contains(c.below());
                boolean above = plan.cells.contains(c.above());
                level.setBlock(c, steel.setValue(ReinforcedWallBlock.PART, ReinforcedWallBlock.partFor(plan.dir, below, above))
                        .setValue(ReinforcedWallBlock.QUAD, quads.get(i))
                        .setValue(ReinforcedWallBlock.SIDE, ReinforcedWallBlock.sideFor(plan.dir, plan.cells.contains(c.relative(left)),
                                plan.cells.contains(c.relative(left.getOpposite())))), 3);
            }"""),
    ("""    private static boolean stillValid(ServerLevel level, Plan plan) {""",
     """    /** four floor cells making an exact 2 x 2 */
    private static boolean squarePatch(List<BlockPos> cells) {
        if (cells.size() != 4) {
            return false;
        }
        BlockPos nw = northWest(cells);
        return cells.contains(nw) && cells.contains(nw.east()) && cells.contains(nw.south()) && cells.contains(nw.east().south());
    }

    private static BlockPos northWest(List<BlockPos> cells) {
        int x = Integer.MAX_VALUE, z = Integer.MAX_VALUE;
        for (BlockPos p : cells) {
            x = Math.min(x, p.getX());
            z = Math.min(z, p.getZ());
        }
        return new BlockPos(x, cells.get(0).getY(), z);
    }

    private static HatchBlock.Quad corner(List<BlockPos> cells, BlockPos c) {
        BlockPos nw = northWest(cells);
        boolean east = c.getX() > nw.getX();
        boolean south = c.getZ() > nw.getZ();
        return south ? (east ? HatchBlock.Quad.SE : HatchBlock.Quad.SW) : (east ? HatchBlock.Quad.NE : HatchBlock.Quad.NW);
    }

    private static boolean stillValid(ServerLevel level, Plan plan) {"""),
    ("import net.minecraft.network.chat.Component;",
     "import net.minecraft.network.chat.Component;\nimport net.minecraft.network.protocol.game.ClientboundStopSoundPacket;"),
])
patch("net/DeployMessage.java", [
    (""" * stopped (kind null). dir: the way a barricade's boards run (east = x, south = z) or the reinforcement's
 * defenders' side (up for a floor).
 */
public record DeployMessage(int entityId, Deploys.Kind kind, List<BlockPos> cells, Direction dir, int duration) {
    public static DeployMessage stop(int entityId) {
        return new DeployMessage(entityId, null, List.of(), Direction.NORTH, 0);
    }""", """ * stopped (kind null; duration -1 when cancelled, 0 when it went up). dir: the way a barricade's boards run (east =
 * x, south = z) or the reinforcement's defenders' side (up for a floor).
 */
public record DeployMessage(int entityId, Deploys.Kind kind, List<BlockPos> cells, Direction dir, int duration) {
    public static DeployMessage stop(int entityId, boolean cancelled) {
        return new DeployMessage(entityId, null, List.of(), Direction.NORTH, cancelled ? -1 : 0);
    }"""),
])
patch("M6S.java", [
    ("""    public static final RegistryObject<SoundEvent> HARD_BREACH = sound("hard_breach");""",
     """    public static final RegistryObject<SoundEvent> HARD_BREACH = sound("hard_breach");
    public static final RegistryObject<SoundEvent> REINFORCE_DEPLOY = sound("reinforce_deploy");
    public static final RegistryObject<SoundEvent> DRONE_WHIRR = sound("drone_whirr");"""),
])
print("deploy patched")
