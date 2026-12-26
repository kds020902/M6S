"""One-off: the breach charge and the hard breach go off as explosives (damage to the living in sight with falloff,
credited to the placer; drones, barricades, glass, shields and mines in reach go too; a camera shake), no terrain."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(J + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(J + path, "w", encoding="utf-8").write(s)


patch("siege/ChargeEntity.java", [
    ("""            case BREACH -> {
                openHole(level, false, 2);
                boom(level, position(), 2.6, 12f, true);
                discard();
            }
            case HARD -> {
                openHole(level, true, 3);
                boom(level, position(), 1.8, 6f, true, false);
                discard();
            }""", """            case BREACH -> {
                openHole(level, false, 2);
                effects(level, position(), true, true);
                blast(level, 1.5, 4.5, 40f);
                discard();
            }
            case HARD -> {
                openHole(level, true, 3);
                effects(level, position(), true, false);
                blast(level, 1.5, 5.0, 30f);
                discard();
            }"""),
    ("""    /** Smoke, sound, and falling-off damage to everything living within r (the owner's charge, so the owner gets the kill). */
    private void boom(ServerLevel level, Vec3 c, double r, float dmg, boolean big) {""", """    /** smoke and (loud) the vanilla explosion sound (the hard breach brings its own) */
    private static void effects(ServerLevel level, Vec3 c, boolean big, boolean loud) {
        level.sendParticles(big ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.EXPLOSION, c.x, c.y, c.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, c.x, c.y, c.z, big ? 30 : 10, 0.6, 0.6, 0.6, 0.02);
        if (loud) {
            level.playSound(null, c.x, c.y, c.z, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, big ? 3f : 1.8f, big ? 0.9f : 1.2f);
        }
    }

    /**
     * The breach charges go off as explosives (after their cut is open, so the blast goes through the hole and both
     * sides get it). Everything living within `reach` that the blast can see (3 rays to feet, middle and eyes; a wall
     * that is still standing stops it) takes explosion damage credited to the placer, so kills count and team rules
     * apply: `core` within `lethal`, falling off to nothing at `reach`, and a small push away. A drone dies of any of it,
     * the hostage is hurt as by any explosion. In reach and in sight: barricades break whole, glass shatters, deployable
     * shields and proximity mines are destroyed. No other block is touched. Players near it feel the shake.
     */
    private void blast(ServerLevel level, double lethal, double reach, float core) {
        Vec3 c = position();
        Entity source = owner == null ? null : level.getEntity(owner);
        net.minecraft.world.damagesource.DamageSource ds = level.damageSources().explosion(this, source);
        for (Entity e : level.getEntities(this, new net.minecraft.world.phys.AABB(c, c).inflate(reach))) {
            Vec3 mid = e.position().add(0, e.getBbHeight() / 2, 0);
            double d = mid.distanceTo(c);
            if (d >= reach) {
                continue;
            }
            if (e instanceof ProximityMineEntity mine) {
                if (seen(level, c, mid)) {
                    mine.destroyByBlast();
                }
                continue;
            }
            if (!(e instanceof LivingEntity le) || !le.isAlive()) {
                continue;
            }
            int clear = 0;
            for (Vec3 to : new Vec3[]{e.position().add(0, 0.2, 0), mid, e.getEyePosition()}) {
                clear += seen(level, c, to) ? 1 : 0;
            }
            if (clear == 0) {
                continue;
            }
            float dmg = (float) (d <= lethal ? core : core * (reach - d) / (reach - lethal)) * clear / 3f;
            le.hurt(ds, Math.max(1f, dmg));
            Vec3 push = new Vec3(mid.x - c.x, 0, mid.z - c.z).normalize().scale(0.4 * (1 - d / reach));
            le.push(push.x, 0.15 * (1 - d / reach), push.z);
            le.hurtMarked = true;
        }
        BlockPos at = BlockPos.containing(c);
        int r = (int) Math.ceil(reach);
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-r, -r, -r), at.offset(r, r, r))) {
            Vec3 pc = Vec3.atCenterOf(p);
            if (pc.distanceTo(c) > reach) {
                continue;
            }
            BlockState s = level.getBlockState(p);
            boolean boards = s.getBlock() instanceof BarricadeBlock, shield = s.getBlock() instanceof DeployShieldBlock;
            boolean glass = !boards && !shield && com.portvalkyrie.m6s.rappel.RappelGeo.glass(s);
            if ((boards || shield || glass) && seenBlock(level, c, p.immutable())) {
                if (boards) {
                    Breakables.destroy(level, p.immutable());     // the whole barricade, with its break sound
                } else {
                    level.destroyBlock(p.immutable(), false);
                }
            }
        }
        for (net.minecraft.server.level.ServerPlayer pl : level.players()) {
            double d = pl.position().distanceTo(c);
            if (d < reach * 3) {
                com.portvalkyrie.m6s.net.M6SNet.sendTo(pl, new com.portvalkyrie.m6s.net.ShakeMessage((float) (1 - d / (reach * 3))));
            }
        }
    }

    /** nothing solid between the charge and `to` */
    private boolean seen(ServerLevel level, Vec3 from, Vec3 to) {
        net.minecraft.world.phys.BlockHitResult hit = level.clip(new net.minecraft.world.level.ClipContext(from, to,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, this));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS || hit.getLocation().distanceTo(to) < 0.1;
    }

    /** the blast reaches block p: the first thing in the way is p itself */
    private boolean seenBlock(ServerLevel level, Vec3 from, BlockPos p) {
        net.minecraft.world.phys.BlockHitResult hit = level.clip(new net.minecraft.world.level.ClipContext(from, Vec3.atCenterOf(p),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, this));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS || hit.getBlockPos().equals(p);
    }

    /** Smoke, sound, and falling-off damage to everything living within r (the owner's charge, so the owner gets the kill). */
    private void boom(ServerLevel level, Vec3 c, double r, float dmg, boolean big) {"""),
])
patch("siege/ProximityMineEntity.java", [
    ("""    @Override
    public boolean hurt(DamageSource source, float amount) {""", """    /** a breach charge's blast in reach: gone, as when it is shot */
    public void destroyByBlast() {
        if (level() instanceof ServerLevel level && !isRemoved()) {
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.1, getZ(), 8, 0.1, 0.05, 0.1, 0.01);
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 1f, 1.2f);
            discard();
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {"""),
])
patch("net/M6SNet.java", [
    ("""        CHANNEL.registerMessage(6, RappelMessages.Input.class, RappelMessages.Input::encode, RappelMessages.Input::decode,
                RappelMessages.Input::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));""",
     """        CHANNEL.registerMessage(6, RappelMessages.Input.class, RappelMessages.Input::encode, RappelMessages.Input::decode,
                RappelMessages.Input::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(7, ShakeMessage.class, ShakeMessage::encode, ShakeMessage::decode, ShakeMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));"""),
    ('private static final String VERSION = "3";', 'private static final String VERSION = "4";'),
])
print("blast patched")
