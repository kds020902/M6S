import sys
ROOT = 'E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/'


def patch(path, pairs):
    p = ROOT + path
    s = open(p, encoding='utf-8').read()
    for a, b in pairs:
        n = s.count(a)
        assert n == 1, (path, n, a[:80])
        s = s.replace(a, b)
    open(p, 'w', encoding='utf-8', newline='\n').write(s)


patch('siege/BreakableBlock.java', [
('''        /** in wall units: a pistol round is 1, a big calibre 2 (concrete: 1 per big-calibre round, nothing else) */
        WOOD(20f), CONCRETE(40f), BARRICADE(15f);''',
'''        /** in wall units: a pistol round is 1, a big calibre 2 (concrete: 1 per big-calibre round, nothing else); a barricade cell's four boards */
        WOOD(20f), CONCRETE(40f), BARRICADE(10f);'''),
])

patch('siege/Breakables.java', [
('''import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;''',
'''import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;'''),
(''' * Damage and destruction of the hostage map's breakable blocks (wood, concrete, barricades, steel, shields).
 * A barricade is one unit, like a door's halves: all its connected cells of the same axis share one pool of
 * {@link #BARRICADE_HP}, show the same crack stage and go together.
 */''',
''' * Damage and destruction of the hostage map's breakable blocks (wood, concrete, barricades, steel, shields).
 * A barricade (R6) comes down board by board: each board has its own {@link #BOARD_HP} (bullets on the board they
 * hit, a shotgun's pellets hard, a melee hit two rows right across); a blast, or a third melee hit, takes all of it.
 * Its cells stay as the straps on the frame.
 */'''),
('''    /** a barricade's hit points (wall units): three melee hits, or a magazine of any normal gun, not one sniper shot */
    public static final float BARRICADE_HP = BreakableBlock.Kind.BARRICADE.hp;''',
'''    /** a barricade board's hit points (wall units): a pistol round is 1, so about 20 take a door's or window's 7 or 8 */
    public static final float BOARD_HP = BreakableBlock.Kind.BARRICADE.hp / 4;
    /** a shotgun pellet on boards: a shell of 8 is about 10 units, so a couple up close take a barricade */
    private static final float PELLET = 1.25f;'''),
('''    /** game time of the last barricade knock, per barricade */
    private static final Map<ResourceKey<Level>, Long2LongOpenHashMap> LAST_HIT = new HashMap<>();''',
'''    /** game time of the last barricade knock, per barricade */
    private static final Map<ResourceKey<Level>, Long2LongOpenHashMap> LAST_HIT = new HashMap<>();
    /** damage on each board of a barricade cell; melee hits on each barricade (its anchor cell) */
    private static final Map<ResourceKey<Level>, Long2ObjectOpenHashMap<float[]>> BOARD_DAMAGE = new HashMap<>();
    private static final Map<ResourceKey<Level>, Long2IntOpenHashMap> MELEE_HITS = new HashMap<>();'''),
('''        float units = -1f;
        boolean big;
        boolean skip;''',
'''        float units = -1f;
        int pellets = 1;
        boolean big;
        boolean skip;'''),
('''            units = big ? 2f : pellets > 1 ? u * 2f / pellets : u;''',
'''            units = big ? 2f : pellets > 1 ? u * 2f / pellets : u;
            this.pellets = pellets;'''),
('''        if (b.kind == BreakableBlock.Kind.BARRICADE) {
            barricadeDamage(level, unit(level, pos), amount);
            return;
        }''',
'''        if (b.kind == BreakableBlock.Kind.BARRICADE) {    // (bullets and melee have their own: by the board they hit)
            int k = BarricadeBlock.boardAt(st, pos, pos.getY() + 0.5);
            boardDamage(level, pos, k < 0 ? lowestBoard(st) : k, amount);
            return;
        }'''),
('''    /** The whole barricade takes the hit: shared damage, one crack stage on every cell, one knock. */
    private static void barricadeDamage(ServerLevel level, List<BlockPos> unit, float amount) {
        unitDamage(level, unit, amount, BARRICADE_HP, true);
    }

    /** A unit (barricade or big hatch) takes the hit: one pool of hp, one crack stage on every cell. */
    private static void unitDamage(ServerLevel level, List<BlockPos> unit, float amount, float hp, boolean barricade) {''',
'''    /** A big hatch takes the hit: one pool of hp, one crack stage on every cell. */
    private static void unitDamage(ServerLevel level, List<BlockPos> unit, float amount, float hp) {'''),
('''            unitDamage(level, hatch, amount, BreakableBlock.Kind.WOOD.hp, false);''',
'''            unitDamage(level, hatch, amount, BreakableBlock.Kind.WOOD.hp);'''),
('''        if (!barricade) {
            return;
        }
        long now = level.getGameTime();
        Long2LongOpenHashMap last = LAST_HIT.computeIfAbsent(level.dimension(), k -> new Long2LongOpenHashMap());
        if (now - last.getOrDefault(key, Long.MIN_VALUE / 2) >= 3) {   // a burst of bullets is one knock
            last.put(key, now);
            level.playSound(null, BlockPos.containing(centre(unit)), M6S.BARRICADE_HIT.get(), SoundSource.BLOCKS, 1.0f,
                    0.92f + level.random.nextFloat() * 0.16f);
        }
    }

    /** A new barricade starts whole. */
    public static void resetBarricade(ServerLevel level, List<BlockPos> cells) {
        Long2FloatOpenHashMap pool = UNIT_DAMAGE.get(level.dimension());
        if (pool != null && !cells.isEmpty()) {
            pool.remove(anchor(cells).asLong());
        }
    }

    /** All cells of the barricade at start: barricade cells of the same axis joined up, down or along the boards. */
    public static List<BlockPos> unit(ServerLevel level, BlockPos start) {
        BlockState s0 = level.getBlockState(start);
        List<BlockPos> out = new ArrayList<>();
        if (!(s0.getBlock() instanceof BarricadeBlock)) {
            return out;
        }
        Direction.Axis axis = s0.getValue(BarricadeBlock.AXIS);
        Direction along = Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE);
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> todo = new ArrayDeque<>();
        todo.add(start.immutable());
        seen.add(start.immutable());
        while (!todo.isEmpty() && out.size() < 16) {
            BlockPos p = todo.poll();
            out.add(p);
            for (BlockPos n : new BlockPos[]{p.above(), p.below(), p.relative(along), p.relative(along.getOpposite())}) {
                BlockState s = level.getBlockState(n);
                if (!seen.contains(n) && s.getBlock() instanceof BarricadeBlock && s.getValue(BarricadeBlock.AXIS) == axis) {
                    seen.add(n);
                    todo.add(n);
                }
            }
        }
        return out;
    }''',
'''    }

    // ---------------------------------------------------------------- barricades: board by board

    /** the barricade's knock (the user's), a burst of bullets one knock */
    private static void knock(ServerLevel level, List<BlockPos> unit) {
        if (unit.isEmpty()) {
            return;
        }
        long now = level.getGameTime(), key = anchor(unit).asLong();
        Long2LongOpenHashMap last = LAST_HIT.computeIfAbsent(level.dimension(), k -> new Long2LongOpenHashMap());
        if (now - last.getOrDefault(key, Long.MIN_VALUE / 2) >= 3) {
            last.put(key, now);
            level.playSound(null, BlockPos.containing(centre(unit)), M6S.BARRICADE_HIT.get(), SoundSource.BLOCKS, 1.0f,
                    0.92f + level.random.nextFloat() * 0.16f);
        }
    }

    private static int lowestBoard(BlockState s) {
        return Integer.numberOfTrailingZeros(BarricadeBlock.mask(s) | 16) & 3;
    }

    /** A board of a barricade cell takes a hit: a knock, holes once it is past half, and at its hit points it falls. */
    public static void boardDamage(ServerLevel level, BlockPos pos, int k, float amount) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof BarricadeBlock) || k < 0 || !s.getValue(BarricadeBlock.BOARDS[k]) || amount <= 0) {
            return;
        }
        knock(level, unit(level, pos));
        float[] d = BOARD_DAMAGE.computeIfAbsent(level.dimension(), x -> new Long2ObjectOpenHashMap<>())
                .computeIfAbsent(pos.asLong(), x -> new float[4]);
        d[k] += amount;
        if (d[k] >= BOARD_HP - 0.01f) {
            knockOut(level, Map.of(pos.immutable(), 1 << k), false);
        } else if (holed(level, pos, BarricadeBlock.mask(s)) != s.getValue(BarricadeBlock.HOLED)) {
            level.setBlock(pos, s.setValue(BarricadeBlock.HOLED, true), 3);
        }
    }

    /** a cell shot through: one of its boards still there is past half its hit points */
    private static boolean holed(ServerLevel level, BlockPos pos, int mask) {
        Long2ObjectOpenHashMap<float[]> all = BOARD_DAMAGE.get(level.dimension());
        float[] d = all == null ? null : all.get(pos.asLong());
        for (int k = 0; d != null && k < 4; k++) {
            if ((mask & (1 << k)) != 0 && d[k] >= BOARD_HP / 2) {
                return true;
            }
        }
        return false;
    }

    /** These boards fall (cell -> bits): splinters from each, one break sound (the user's) unless quiet; gone for good. */
    private static void knockOut(ServerLevel level, Map<BlockPos, Integer> boards, boolean quiet) {
        Long2ObjectOpenHashMap<float[]> all = BOARD_DAMAGE.computeIfAbsent(level.dimension(), x -> new Long2ObjectOpenHashMap<>());
        Vec3 sum = Vec3.ZERO;
        int fell = 0;
        for (Map.Entry<BlockPos, Integer> e : boards.entrySet()) {
            BlockPos p = e.getKey();
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof BarricadeBlock)) {
                continue;
            }
            int had = BarricadeBlock.mask(s), gone = had & e.getValue(), left = had & ~gone;
            if (gone == 0) {
                continue;
            }
            float[] d = all.get(p.asLong());
            Vec3 plane = BarricadeBlock.plane(s, p);
            for (int k = 0; k < 4; k++) {
                if ((gone & (1 << k)) != 0) {
                    if (d != null) {
                        d[k] = 0;
                    }
                    double y = p.getY() + k * 0.25 + 0.125;
                    level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), plane.x, y, plane.z, 8, 0.3, 0.06, 0.3, 0.08);
                    sum = sum.add(plane.x, y, plane.z);
                    fell++;
                }
            }
            level.setBlock(p, BarricadeBlock.withMask(s, left).setValue(BarricadeBlock.HOLED, holed(level, p, left)), 3);
        }
        if (fell > 0 && !quiet) {
            Vec3 c = sum.scale(1.0 / fell);
            level.playSound(null, c.x, c.y, c.z, M6S.BARRICADE_BREAK.get(), SoundSource.BLOCKS, fell >= 4 ? 1.2f : 0.9f,
                    0.95f + level.random.nextFloat() * 0.1f);
        }
    }

    /**
     * A melee hit on a barricade at height y: the board there and the nearer of the rows above and below it come off
     * right across the barricade; its third melee hit takes all of it.
     */
    public static void meleeBarricade(ServerLevel level, BlockPos pos, double y) {
        List<BlockPos> unit = unit(level, pos);
        if (unit.stream().noneMatch(c -> BarricadeBlock.standing(level.getBlockState(c)))) {
            return;
        }
        long key = anchor(unit).asLong();
        Long2IntOpenHashMap hits = MELEE_HITS.computeIfAbsent(level.dimension(), x -> new Long2IntOpenHashMap());
        int n = hits.get(key) + 1;
        knock(level, unit);
        if (n >= 3) {
            destroyUnit(level, unit);
            return;
        }
        hits.put(key, n);
        int y0 = unit.stream().mapToInt(BlockPos::getY).min().orElse(pos.getY());
        int top = 4 * (unit.stream().mapToInt(BlockPos::getY).max().orElse(pos.getY()) - y0 + 1) - 1;
        double at = (y - y0) * 4;
        int row = Math.max(0, Math.min(top, (int) Math.floor(at)));
        int other = at - row < 0.5 ? row - 1 : row + 1;
        if (other < 0 || other > top) {
            other = row == 0 ? 1 : row - 1;
        }
        Map<BlockPos, Integer> off = new HashMap<>();
        for (BlockPos c : unit) {
            int bits = 0;
            for (int r : new int[]{row, other}) {
                int k = r - 4 * (c.getY() - y0);
                if (k >= 0 && k < 4) {
                    bits |= 1 << k;
                }
            }
            if (bits != 0) {
                off.put(c, bits);
            }
        }
        knockOut(level, off, false);
    }

    /**
     * Enough of a barricade gone to vault through (R6): the bottom row's two lowest boards (above a door's gap), or
     * half its boards.
     */
    public static boolean vaultable(net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        List<BlockPos> unit = unit(level, pos);
        if (unit.isEmpty()) {
            return false;
        }
        int y0 = unit.stream().mapToInt(BlockPos::getY).min().orElse(0);
        int all = 0, left = 0;
        boolean low = true;
        for (BlockPos c : unit) {
            BlockState s = level.getBlockState(c);
            int m = BarricadeBlock.mask(s);
            all += 4;
            left += Integer.bitCount(m);
            if (c.getY() == y0) {
                int first = BarricadeBlock.part(s).low() ? 0 : 1;   // a door's lowest board is its gap
                low &= (m & (3 << first)) == 0;
            }
        }
        return low || left * 2 <= all;
    }

    /** a barricade cell that still stops a body: boards left, and not so few that it can be vaulted */
    public static boolean holds(net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        return BarricadeBlock.standing(level.getBlockState(pos)) && !vaultable(level, pos);
    }

    /** A new barricade starts whole. */
    public static void resetBarricade(ServerLevel level, List<BlockPos> cells) {
        Long2ObjectOpenHashMap<float[]> boards = BOARD_DAMAGE.get(level.dimension());
        for (BlockPos c : cells) {
            if (boards != null) {
                boards.remove(c.asLong());
            }
        }
        Long2IntOpenHashMap hits = MELEE_HITS.get(level.dimension());
        if (hits != null && !cells.isEmpty()) {
            hits.remove(anchor(cells).asLong());
        }
    }

    /** All cells of the barricade at start: barricade cells facing the same way joined up, down or across (at most 3 x 3). */
    public static List<BlockPos> unit(net.minecraft.world.level.BlockGetter level, BlockPos start) {
        BlockState s0 = level.getBlockState(start);
        List<BlockPos> out = new ArrayList<>();
        if (!(s0.getBlock() instanceof BarricadeBlock)) {
            return out;
        }
        Direction facing = s0.getValue(BarricadeBlock.FACING), along = facing.getClockWise();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> todo = new ArrayDeque<>();
        todo.add(start.immutable());
        seen.add(start.immutable());
        while (!todo.isEmpty() && out.size() < 9) {
            BlockPos p = todo.poll();
            out.add(p);
            for (BlockPos n : new BlockPos[]{p.above(), p.below(), p.relative(along), p.relative(along.getOpposite())}) {
                BlockState s = level.getBlockState(n);
                if (!seen.contains(n) && s.getBlock() instanceof BarricadeBlock && s.getValue(BarricadeBlock.FACING) == facing) {
                    seen.add(n);
                    todo.add(n);
                }
            }
        }
        return out;
    }'''),
('''    private static void destroyUnit(ServerLevel level, List<BlockPos> unit, boolean quiet) {
        if (unit.isEmpty()) {
            return;
        }
        Long2FloatOpenHashMap pool = UNIT_DAMAGE.get(level.dimension());''',
'''    private static void destroyUnit(ServerLevel level, List<BlockPos> unit, boolean quiet) {
        if (unit.isEmpty()) {
            return;
        }
        if (level.getBlockState(unit.get(0)).getBlock() instanceof BarricadeBlock) {   // every board; the straps stay on the frame
            Map<BlockPos, Integer> all = new HashMap<>();
            unit.forEach(c -> all.put(c, 15));
            knockOut(level, all, quiet);
            resetBarricade(level, unit);
            return;
        }
        Long2FloatOpenHashMap pool = UNIT_DAMAGE.get(level.dimension());'''),
('''        Vec3 c = centre(unit);
        BlockState first = level.getBlockState(unit.get(0));
        if (quiet) {
            // no sound
        } else if (first.getBlock() instanceof BarricadeBlock) {
            level.playSound(null, BlockPos.containing(c), M6S.BARRICADE_BREAK.get(), SoundSource.BLOCKS, 1.2f, 0.95f + level.random.nextFloat() * 0.1f);
        } else {
            level.playSound(null, BlockPos.containing(c), first.getSoundType().getBreakSound(), SoundSource.BLOCKS, 1.2f, 0.8f);
        }''',
'''        Vec3 c = centre(unit);
        BlockState first = level.getBlockState(unit.get(0));
        if (!quiet) {
            level.playSound(null, BlockPos.containing(c), first.getSoundType().getBreakSound(), SoundSource.BLOCKS, 1.2f, 0.8f);
        }'''),
('''    /**
     * A unit comes down in one go: splinters from every cell and one break sound (the user's for a barricade, the
     * block's own for a hatch), none when quiet.
     */''',
'''    /**
     * A unit comes down in one go: splinters from every cell and one break sound (the user's for a barricade, the
     * block's own for a hatch), none when quiet. A barricade's cells stay, as its straps.
     */'''),
('''            BlockState s = level.getBlockState(mp);
            if (s.getBlock() instanceof BreakableBlock b) {
                boolean first = !w.inWall;''',
'''            BlockState s = level.getBlockState(mp);
            if (s.getBlock() instanceof BarricadeBlock) {   // the board it goes through, if any (a panel, not a wall)
                int k = BarricadeBlock.boardAt(s, mp, from, motion);
                if (k >= 0) {
                    if (w.done.add(cell)) {
                        boardDamage(level, mp.immutable(), k, (w.pellets > 1 ? PELLET : w.units) * w.factor);
                    }
                    w.factor *= 0.5f;
                }
                continue;
            }
            if (s.getBlock() instanceof BreakableBlock b) {
                boolean first = !w.inWall;'''),
('''                if (first) {
                    if (b.kind == BreakableBlock.Kind.BARRICADE) {
                        List<BlockPos> unit = unit(level, mp.immutable());
                        if (!unit.isEmpty() && w.done.add(anchor(unit).asLong())) {
                            barricadeDamage(level, unit, w.units * w.factor);
                        }
                    } else {
                        List<BlockPos> hatch = hatchUnit(level, mp.immutable());
                        if (hatch.isEmpty() ? w.done.add(cell) : w.done.add(anchor(hatch).asLong())) {
                            damage(level, mp.immutable(), w.units * w.factor);
                        }
                    }
                }''',
'''                if (first) {
                    List<BlockPos> hatch = hatchUnit(level, mp.immutable());
                    if (hatch.isEmpty() ? w.done.add(cell) : w.done.add(anchor(hatch).asLong())) {
                        damage(level, mp.immutable(), w.units * w.factor);
                    }
                }'''),
('''     * SiegeEvents.onDetonate): wood, barricades (whole) and shields go within 0.6 of its radius, concrete within 0.35.''',
'''     * SiegeEvents.onDetonate): wood, barricades (every board) and shields go within 0.6 of its radius, concrete within 0.35.'''),
])
print('ok')
