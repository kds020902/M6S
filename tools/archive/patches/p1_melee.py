ROOT = 'E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/'


def patch(path, pairs):
    p = ROOT + path
    s = open(p, encoding='utf-8').read()
    for a, b in pairs:
        n = s.count(a)
        assert n == 1, (path, n, a[:80])
        s = s.replace(a, b)
    open(p, 'w', encoding='utf-8', newline='\n').write(s)


patch('siege/Melee.java', [
('''    /** wood (20 units): three hits a block; a barricade (all its cells together): three hits */
    private static final float WOOD = 7f;
    private static final float BARRICADE = Breakables.BARRICADE_HP / 3f;''',
'''    /** wood (20 units): three hits a block (a barricade: two rows of boards a hit, gone at the third, Breakables.meleeBarricade) */
    private static final float WOOD = 7f;'''),
('''        if (hit.getType() == HitResult.Type.BLOCK) {
            hit(level, player, hit.getBlockPos());
        }
    }''',
'''        if (hit.getType() == HitResult.Type.BLOCK) {
            hit(level, player, hit.getBlockPos(), hit.getLocation().y);
        }
    }'''),
('''        if (hit.getType() == HitResult.Type.BLOCK && level.getBlockState(hit.getBlockPos()).getBlock() instanceof BarricadeBlock) {
            LAST.put(player.getUUID(), level.getGameTime());
            Breakables.damage(level, hit.getBlockPos(), BARRICADE + 0.01f);
        }''',
'''        if (hit.getType() == HitResult.Type.BLOCK && level.getBlockState(hit.getBlockPos()).getBlock() instanceof BarricadeBlock) {
            LAST.put(player.getUUID(), level.getGameTime());
            Breakables.meleeBarricade(level, hit.getBlockPos(), hit.getLocation().y);
        }'''),
('''    public static void hit(ServerLevel level, ServerPlayer player, BlockPos pos) {
        long now = level.getGameTime();
        Long last = LAST.get(player.getUUID());
        if (last != null && now - last < 6 && now >= last) {
            return;
        }
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof BarricadeBlock) {
            LAST.put(player.getUUID(), now);
            Breakables.damage(level, pos, BARRICADE + 0.01f);
        } else''',
'''    /** a punch on this block (from a left click: where on it the player's look meets it) */
    public static void hit(ServerLevel level, ServerPlayer player, BlockPos pos) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(6));
        BlockHitResult on = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        hit(level, player, pos, on.getType() == HitResult.Type.BLOCK && on.getBlockPos().equals(pos) ? on.getLocation().y : eye.y);
    }

    /** a hit on this block at height y (a barricade: the boards there) */
    public static void hit(ServerLevel level, ServerPlayer player, BlockPos pos, double y) {
        long now = level.getGameTime();
        Long last = LAST.get(player.getUUID());
        if (last != null && now - last < 6 && now >= last) {
            return;
        }
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof BarricadeBlock) {
            LAST.put(player.getUUID(), now);
            Breakables.meleeBarricade(level, pos, y);
        } else'''),
])
print('ok')
