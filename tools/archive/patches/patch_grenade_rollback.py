"""One-off (user): roll back the 02:40 grenade change. Someone else's explosion opens the map again as before it: the
explosion's own block list as vanilla makes it, then Breakables.blast at its centre and radius (wood near, concrete
close, steel never; barricades whole, shields; floorboards leave joists through Breakables.destroy)."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(J + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(J + path, "w", encoding="utf-8").write(s)


patch("siege/SiegeEvents.java", [
    ("""    /** whether a grenade or any other foreign explosion breaks barricades (R6's frags do); deployable shields always go */
    public static final boolean GRENADES_BREAK_BARRICADES = true;

    /**
     * Grenades, rockets, killstreaks, TNT: every explosion here is someone else's. Ours never come this way (the breach
     * charges open their hole themselves and go off as ChargeEntity.blast; the cluster's bomblets and the proximity mine
     * call Breakables.blast; none of them makes a vanilla Explosion). These leave the map's walls, floors, hatches and
     * steel as they are, taken out of the explosion's own block list too; in reach and in sight they only destroy a
     * deployable shield, and barricades (GRENADES_BREAK_BARRICADES). Their damage to entities is their own.
     */
    @SubscribeEvent
    public static void onDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        event.getAffectedBlocks().removeIf(p -> {
            ResourceLocation id = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(level.getBlockState(p).getBlock());
            return id != null && M6S.MODID.equals(id.getNamespace());
        });
        Explosion ex = event.getExplosion();""", """    /**
     * Grenades, rockets, killstreaks, TNT: every explosion here is someone else's (ours never make a vanilla Explosion).
     * Its own block list stays as vanilla makes it; on top, the map's breakable blocks go as in one of our blasts
     * (Breakables.blast: wood near it, concrete closer, steel never; barricades whole, deployable shields).
     */
    @SubscribeEvent
    public static void onDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Explosion ex = event.getExplosion();"""),
    ("""        Breakables.grenade(level, ex.getPosition(), radius, GRENADES_BREAK_BARRICADES);""",
     """        Breakables.blast(level, ex.getPosition(), radius);"""),
])

patch("siege/Breakables.java", [
    ("""    /**
     * Someone else's explosion (a grenade, a rocket; SiegeEvents.onDetonate): a deployable shield in sight goes within
     * 0.75 of its radius (at least 2 blocks), a barricade in sight (whole) within 0.6 when `barricades`; nothing else of
     * the map, ever.
     */
    public static void grenade(ServerLevel level, Vec3 c, float radius, boolean barricades) {
        float rs = Math.max(2f, radius * 0.75f), rb = radius * 0.6f;
        int r = (int) Math.ceil(Math.max(rs, rb));
        BlockPos cp = BlockPos.containing(c);
        Vec3 from = level.getBlockState(cp).getCollisionShape(level, cp).isEmpty() ? c : c.add(0, 0.3, 0);   // lying on a floor
        for (BlockPos p : BlockPos.betweenClosed(cp.offset(-r, -r, -r), cp.offset(r, r, r))) {
            BlockState s = level.getBlockState(p);
            boolean shield = s.getBlock() instanceof DeployShieldBlock;
            if (!shield && !(barricades && s.getBlock() instanceof BarricadeBlock)) {
                continue;
            }
            if (Vec3.atCenterOf(p).distanceTo(c) <= (shield ? rs : rb) && inSight(level, from, p.immutable(), s.getBlock())) {
                destroy(level, p.immutable());
            }
        }
    }

    /** nothing in the way from `from` to cell p but p itself (or a cell of the same block next to it: the shield's other half, the barricade's next board) */
    private static boolean inSight(ServerLevel level, Vec3 from, BlockPos p, Block block) {
        net.minecraft.world.phys.BlockHitResult hit = level.clip(new net.minecraft.world.level.ClipContext(from, Vec3.atCenterOf(p),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, null));
        if (hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS) {
            return true;
        }
        BlockPos h = hit.getBlockPos();
        return h.equals(p) || level.getBlockState(h).is(block) && h.distManhattan(p) <= 2;
    }

    /** One of our own blasts (the cluster's bomblets, the proximity mine): wood, barricades (whole) and shields go within 0.6 of its radius, concrete within 0.35. Never steel. */""",
     """    /**
     * A blast that isn't a breach charge (the cluster's bomblets, the proximity mine, and anyone else's explosion:
     * SiegeEvents.onDetonate): wood, barricades (whole) and shields go within 0.6 of its radius, concrete within 0.35.
     * Never steel. Floorboards leave their joists (destroy).
     */"""),
])
print("grenade change rolled back")
