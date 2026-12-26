ROOT = 'E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/'


def patch(path, pairs):
    p = ROOT + path
    s = open(p, encoding='utf-8').read()
    for a, b in pairs:
        n = s.count(a)
        assert n == 1, (path, n, a[:80])
        s = s.replace(a, b)
    open(p, 'w', encoding='utf-8', newline='\n').write(s)


patch('client/DeployClient.java', [
('''                    BlockState planks = net.minecraft.world.level.block.Blocks.OAK_PLANKS.defaultBlockState();''',
'''                    BlockState planks = Siege.BARRICADE.get().defaultBlockState();'''),
('''    /** the opening of a barricade deploy: its rows, its span across and the boards' plane, and which side the player is on */''',
'''    /** a barricade deploy's panel: its rows, its span across and the boards' middle plane, and the defenders' side of it */'''),
('''        double plane = d.cells.get(0).get(normal) + 0.5;
        Entity e = mc.level.getEntity(d.entity);
        double side = e == null || e.position().get(normal) >= plane ? 1 : -1;
        return new Opening(minY, maxY, normal, across, lo, hi + 1, plane, side);''',
'''        int step = d.dir.getAxisDirection().getStep();   // the panel against the cells' face out through the opening
        double plane = d.cells.get(0).get(normal) + (step > 0 ? 1 - 1.25 / 16 : 1.25 / 16);
        return new Opening(minY, maxY, normal, across, lo, hi + 1, plane, -step);'''),
('''    /** where nail i goes: on the boards' face toward the player, high in the middle, then low */
    private static Vec3 nailSpot(Minecraft mc, Deploy d, int i) {
        Opening o = opening(mc, d);
        return i == 0 ? o.at(0.55, o.maxY + 0.62, 0.17) : o.at(0.45, o.minY + 0.4, 0.17);
    }''',
'''    /** where nail i goes: through a strap into the frame on the defenders' face, high on one side, then low on the other */
    private static Vec3 nailSpot(Minecraft mc, Deploy d, int i) {
        Opening o = opening(mc, d);
        double u = 1.6 / 16 / (o.hi - o.lo);
        return i == 0 ? o.at(u, o.maxY + 0.7, 0.09) : o.at(1 - u, o.minY + 0.35, 0.09);
    }'''),
('''    /**
     * R6, without a roll (the user's call): the boards come down from the top of the opening to the bottom between SLAP
     * and DOWN, out of the wall above when there is wall to hide them in, else unrolling from the lintel; two nails go
     * in; the fist's knock shakes them.
     */''',
'''    /**
     * R6, without a roll (the user's call): the barricade (as it will stand: BarricadeBlock.layout) comes down over the
     * opening between SLAP and DOWN, unrolling from the top (out of the ceiling when there is one right above it); two
     * nails go in through the straps; the fist's knock shakes it.
     */'''),
('''        BlockState state = Siege.BARRICADE.get().defaultBlockState().setValue(BarricadeBlock.AXIS, o.normal);
        BlockRenderDispatcher blocks = mc.getBlockRenderer();
        for (BlockPos c : d.cells) {''',
'''        Map<BlockPos, BlockState> states = BarricadeBlock.layout(mc.level, d.cells, d.dir);
        BlockRenderDispatcher blocks = mc.getBlockRenderer();
        for (BlockPos c : d.cells) {
            BlockState state = states.get(c);'''),
])
print('ok')
