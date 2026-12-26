ROOT = 'E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/'


def patch(path, pairs):
    p = ROOT + path
    s = open(p, encoding='utf-8').read()
    for a, b in pairs:
        n = s.count(a)
        assert n == 1, (path, n, a[:80])
        s = s.replace(a, b)
    open(p, 'w', encoding='utf-8', newline='\n').write(s)


patch('rappel/RappelGeo.java', [
('''import com.portvalkyrie.m6s.siege.BarricadeBlock;
''', ''),
('''        BlockState s = l.getBlockState(m);
        return glass(s) || s.getBlock() instanceof BarricadeBlock;''',
'''        return glass(l.getBlockState(m));      // (a barricade is in the room behind the window, not in the wall)'''),
])

patch('rappel/Rappel.java', [
('''import com.portvalkyrie.m6s.siege.BreakableBlock;
''', ''),
('''     * feet, so a doorway, open at the feet, never is one; standing in it, the room's floor is lower than the sill), a
     * lintel over it, the open air beyond (glass or a barricade in it shuts it).''',
'''     * feet, so a doorway, open at the feet, never is one; standing in it, the room's floor is lower than the sill), a
     * lintel over it, the open air beyond (glass in it, or a barricade in front of it, shuts it).'''),
('''                    || k == 0 && height(level, in.atY(yo - 1)) > 0.2      // on the sill: the room's floor lower (no doorway)''',
'''                    || k == 0 && height(level, in.atY(yo - 1)) > 0.2      // on the sill: the room's floor lower (no doorway)
                    || k > 0 && (BarricadeBlock.standing(level.getBlockState(in.atY(yo)))
                            || BarricadeBlock.standing(level.getBlockState(in.atY(yo + 1))))'''),
('''    /** a window in front: its glass and boards, the feet's point in its opening, where the swing lands, a barricade that still holds */
    private record Window(List<BlockPos> breaks, Vec3 entry, Vec3 land, boolean barred) {
    }

    /**
     * The window right in front at body height: the two cells into the wall (and anything in front of it) must be
     * open, glass or a barricade, with free 2-high room behind.
     */''',
'''    /**
     * a window in front: its glass, the barricade on its room side, the feet's point in its opening, where the swing
     * lands, whether the barricade still holds and where the feet meet its boards
     */
    private record Window(List<BlockPos> breaks, List<BlockPos> bars, Vec3 entry, Vec3 land, boolean barred, Vec3 contact) {
    }

    /**
     * The window right in front at body height: the two cells into the wall (and anything in front of it) must be
     * open or glass, with free 2-high room behind; a barricade (R6: on the room side, against the opening) in either
     * or the cell after them is the window's.
     */'''),
('''            List<BlockPos> panes = new ArrayList<>();
            int deepest = 0, first = 0;
            boolean open = true;
            boolean barred = false;
            for (int layer = 1; layer <= 2 && open; layer++) {
                for (int k = 0; k < 2; k++) {
                    BlockPos c = base.above(k).relative(in, layer);
                    BlockState s = level.getBlockState(c);
                    if (RappelGeo.glass(s) || s.getBlock() instanceof BarricadeBlock) {
                        panes.add(c);
                        deepest = layer;
                        first = first == 0 ? layer : first;
                        barred |= s.getBlock() instanceof BarricadeBlock && s.getValue(BreakableBlock.CRACK) < 2;
                    } else if (!RappelGeo.free(level, c)) {
                        open = false;
                    }
                }
            }
            if (!open) {
                continue;
            }''',
'''            List<BlockPos> panes = new ArrayList<>(), bars = new ArrayList<>();
            int deepest = 0, first = 0;
            boolean open = true;
            boolean barred = false;
            for (int layer = 1; layer <= 3 && open; layer++) {
                for (int k = 0; k < 2; k++) {
                    BlockPos c = base.above(k).relative(in, layer);
                    BlockState s = level.getBlockState(c);
                    if (BarricadeBlock.standing(s) && s.getValue(BarricadeBlock.FACING) == held.out()) {
                        bars.add(c);
                        deepest = Math.max(deepest, layer);
                        barred |= Breakables.holds(level, c);
                    } else if (layer == 3) {
                        // past the wall: only its barricade counts
                    } else if (RappelGeo.glass(s)) {
                        panes.add(c);
                        deepest = Math.max(deepest, layer);
                        first = first == 0 ? layer : first;
                    } else if (!RappelGeo.free(level, c)) {
                        open = false;
                    }
                }
            }
            if (!open) {
                continue;
            }'''),
('''            if (land == null || panes.isEmpty() && !(RappelGeo.free(level, base.relative(in, 2)) && RappelGeo.free(level, base.relative(in, 2).above()))) {
                continue;
            }''',
'''            if (land == null || panes.isEmpty() && bars.isEmpty()
                    && !(RappelGeo.free(level, base.relative(in, 2)) && RappelGeo.free(level, base.relative(in, 2).above()))) {
                continue;
            }'''),
('''            return new Window(windowGlass(level, panes), entry, floor, barred);''',
'''            Vec3 contact = entry;      // the feet against the boards' outer face (the glass gone by then)
            if (!bars.isEmpty()) {
                BlockState b = level.getBlockState(bars.get(0));
                Vec3 n = Vec3.atLowerCornerOf(held.out().getNormal());
                double face = BarricadeBlock.plane(b, bars.get(0)).add(n.scale(0.75 / 16)).subtract(entry).dot(n);
                contact = entry.add(n.scale(face + 0.3));
            }
            return new Window(windowGlass(level, panes), bars, entry, floor, barred, contact);'''),
('''        RappelSeat seat = RappelSeat.of(Siege.RAPPEL_SEAT.get(), level, w.barred ? RappelSeat.BOUNCE : RappelSeat.CRASH, out, p.position(),
                w.entry, w.land);
        Vec3 from = p.position();
        Runnable inBreak = () -> {     // in through it: the glass bursts, what is left of boards goes
            boolean glass = false;
            for (BlockPos c : w.breaks) {
                BlockState s = level.getBlockState(c);
                if (s.getBlock() instanceof BarricadeBlock) {
                    Breakables.destroy(level, c);     // the whole barricade, with its break sound
                } else if (RappelGeo.glass(s)) {
                    level.destroyBlock(c, false);
                    level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), c.getX() + 0.5, c.getY() + 0.5, c.getZ() + 0.5,
                            12, 0.3, 0.3, 0.3, 0.15);
                    glass = true;
                }
            }
            if (glass) {
                level.playSound(null, w.entry.x, w.entry.y + 1, w.entry.z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.5f, 0.9f);
            }
        };''',
'''        // a bounce's swing ends with the feet on the boards (RappelSeat: 0.35 out from its entry point)
        Vec3 seatEntry = w.barred ? w.contact.subtract(Vec3.atLowerCornerOf(out.getNormal()).scale(0.35)) : w.entry;
        RappelSeat seat = RappelSeat.of(Siege.RAPPEL_SEAT.get(), level, w.barred ? RappelSeat.BOUNCE : RappelSeat.CRASH, out, p.position(),
                seatEntry, w.land);
        Vec3 from = p.position();
        Runnable shatter = () -> {     // the glass bursts
            boolean glass = false;
            for (BlockPos c : w.breaks) {
                BlockState s = level.getBlockState(c);
                if (RappelGeo.glass(s)) {
                    level.destroyBlock(c, false);
                    level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), c.getX() + 0.5, c.getY() + 0.5, c.getZ() + 0.5,
                            12, 0.3, 0.3, 0.3, 0.15);
                    glass = true;
                }
            }
            if (glass) {
                level.playSound(null, w.entry.x, w.entry.y + 1, w.entry.z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.5f, 0.9f);
            }
        };
        Runnable inBreak = () -> {     // in through it: the glass bursts, what is left of the boards goes (the straps stay)
            shatter.run();
            for (BlockPos c : w.bars) {
                if (BarricadeBlock.standing(level.getBlockState(c))) {
                    Breakables.destroy(level, c);
                }
            }
        };'''),
('''            seat.onBreak = () -> {
                BlockPos b = w.breaks.isEmpty() ? BlockPos.containing(w.entry) : w.breaks.get(0);
                level.playSound(null, b, M6S.BARRICADE_HIT.get(), SoundSource.BLOCKS, 1.3f, 0.8f);   // no damage to it
                tell(p, "barricaded");
            };''',
'''            seat.onBreak = () -> {     // the glass bursts, the feet meet the boards (no damage to them)
                shatter.run();
                level.playSound(null, w.bars.get(0), M6S.BARRICADE_HIT.get(), SoundSource.BLOCKS, 1.3f, 0.8f);
                tell(p, "barricaded");
            };'''),
('''            seat.barred = () -> w.breaks.stream().anyMatch(c -> level.getBlockState(c).getBlock() instanceof BarricadeBlock
                    && level.getBlockState(c).getValue(BreakableBlock.CRACK) < 2);''',
'''            seat.barred = () -> w.bars.stream().anyMatch(c -> Breakables.holds(level, c));'''),
])
print('ok')
