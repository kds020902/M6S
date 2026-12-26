"""One-off (user): from the hard breach's detonator press to its hole nothing but m6s:hard_breach may sound. No click,
no lava pops; its hole and blast break blocks, glass, shields and mines with their particles but no sound; and any
sound played while it goes off (the hit players' and drones' hurt and death sounds) is dropped (GadgetEvents)."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "siege/Breakables.java", [
    ("""    /**
     * A unit comes down in one go: splinters from every cell and one break sound (the user's for a barricade, the
     * block's own for a hatch).
     */
    private static void destroyUnit(ServerLevel level, List<BlockPos> unit) {""", """    /**
     * A unit comes down in one go: splinters from every cell and one break sound (the user's for a barricade, the
     * block's own for a hatch), none when quiet.
     */
    private static void destroyUnit(ServerLevel level, List<BlockPos> unit) {
        destroyUnit(level, unit, false);
    }

    private static void destroyUnit(ServerLevel level, List<BlockPos> unit, boolean quiet) {"""),
    ("""        if (first.getBlock() instanceof BarricadeBlock) {
            level.playSound(null, BlockPos.containing(c), M6S.BARRICADE_BREAK.get(), SoundSource.BLOCKS, 1.2f, 0.95f + level.random.nextFloat() * 0.1f);
        } else {
            level.playSound(null, BlockPos.containing(c), first.getSoundType().getBreakSound(), SoundSource.BLOCKS, 1.2f, 0.8f);
        }""", """        if (quiet) {
            // no sound
        } else if (first.getBlock() instanceof BarricadeBlock) {
            level.playSound(null, BlockPos.containing(c), M6S.BARRICADE_BREAK.get(), SoundSource.BLOCKS, 1.2f, 0.95f + level.random.nextFloat() * 0.1f);
        } else {
            level.playSound(null, BlockPos.containing(c), first.getSoundType().getBreakSound(), SoundSource.BLOCKS, 1.2f, 0.8f);
        }"""),
    ("""    public static boolean destroy(ServerLevel level, BlockPos pos) {
        Long2FloatOpenHashMap pending = PENDING.get(level.dimension());
        if (pending != null) {
            pending.remove(pos.asLong());
        }
        if (level.getBlockState(pos).getBlock() instanceof BarricadeBlock) {
            destroyUnit(level, unit(level, pos));
            return true;
        }
        List<BlockPos> hatch = hatchUnit(level, pos);
        if (!hatch.isEmpty()) {
            destroyUnit(level, hatch);
            return true;
        }
        BlockState st = level.getBlockState(pos);
        FloorJoistsBlock.Wood wood = FloorJoistsBlock.woodOf(st);
        if (wood != null) {   // floorboards leave their joists (R6): no way down but a hatch
            level.levelEvent(2001, pos, Block.getId(st));
            level.setBlock(pos, FloorJoistsBlock.shaped(level, pos, wood), 3);
            return true;
        }
        return level.destroyBlock(pos, false);
    }""", """    public static boolean destroy(ServerLevel level, BlockPos pos) {
        return destroy(level, pos, false);
    }

    /** quiet: the block's particles but no sound at all (the hard breach has only the user's) */
    public static boolean destroy(ServerLevel level, BlockPos pos, boolean quiet) {
        Long2FloatOpenHashMap pending = PENDING.get(level.dimension());
        if (pending != null) {
            pending.remove(pos.asLong());
        }
        if (level.getBlockState(pos).getBlock() instanceof BarricadeBlock) {
            destroyUnit(level, unit(level, pos), quiet);
            return true;
        }
        List<BlockPos> hatch = hatchUnit(level, pos);
        if (!hatch.isEmpty()) {
            destroyUnit(level, hatch, quiet);
            return true;
        }
        BlockState st = level.getBlockState(pos);
        FloorJoistsBlock.Wood wood = FloorJoistsBlock.woodOf(st);
        if (wood != null) {   // floorboards leave their joists (R6): no way down but a hatch
            breakEffect(level, pos, st, quiet);
            level.setBlock(pos, FloorJoistsBlock.shaped(level, pos, wood), 3);
            return true;
        }
        if (quiet) {
            breakEffect(level, pos, st, true);
            return level.removeBlock(pos, false);
        }
        return level.destroyBlock(pos, false);
    }

    /** a block's breaking: vanilla's particles and sound, or (quiet) the same particles only */
    public static void breakEffect(ServerLevel level, BlockPos pos, BlockState st, boolean quiet) {
        if (!quiet) {
            level.levelEvent(2001, pos, Block.getId(st));
        } else if (!st.isAir()) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, st), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    16, 0.3, 0.3, 0.3, 0.1);
        }
    }"""),
])

patch(J + "siege/ProximityMineEntity.java", [
    ("""    /** a breach charge's blast in reach: gone, as when it is shot */
    public void destroyByBlast() {
        if (level() instanceof ServerLevel level && !isRemoved()) {
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.1, getZ(), 8, 0.1, 0.05, 0.1, 0.01);
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 1f, 1.2f);
            discard();
        }
    }""", """    /** a breach charge's blast in reach: gone, as when it is shot */
    public void destroyByBlast() {
        destroyByBlast(false);
    }

    /** quiet: no break sound (the hard breach has only the user's sound) */
    public void destroyByBlast(boolean quiet) {
        if (level() instanceof ServerLevel level && !isRemoved()) {
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.1, getZ(), 8, 0.1, 0.05, 0.1, 0.01);
            if (!quiet) {
                level.playSound(null, getX(), getY(), getZ(), SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 1f, 1.2f);
            }
            discard();
        }
    }"""),
])

patch(J + "siege/ChargeEntity.java", [
    ("""    /** tickCount when it was set off (both sides: the hard breach's cut glows through by it) */
    private int setOffTick;""", """    /** tickCount when it was set off (both sides: the hard breach's cut glows through by it) */
    private int setOffTick;
    /** a hard breach is going off right now (server thread): every other sound is dropped (GadgetEvents.onSound) */
    private static boolean quiet;

    public static boolean quiet() {
        return quiet;
    }"""),
    ("""        mine.get(0).setOff(level);
        // the detonator's click (placeholder)
        level.playSound(null, p.getX(), p.getEyeY(), p.getZ(), SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.PLAYERS, 0.7f, 1.9f);""",
     """        mine.get(0).setOff(level);
        if (kind != Kind.HARD) {   // the detonator's click (placeholder); the hard breach has only the user's sound
            level.playSound(null, p.getX(), p.getEyeY(), p.getZ(), SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.PLAYERS, 0.7f, 1.9f);
        }"""),
    ("""        if (tickCount % 6 == 0) {
            Vec3 p = far.add(cutPoint(uv, r, random.nextFloat() * b));
            level.sendParticles(ParticleTypes.FALLING_LAVA, p.x, p.y, p.z, 2, 0.05, 0.0, 0.05, 0);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, p.x, p.y, p.z, 1, 0.1, 0.1, 0.1, 0.005);
        }
        if (tickCount % 12 == 0) {
            level.playSound(null, far.x, far.y, far.z, SoundEvents.LAVA_POP, SoundSource.PLAYERS, 0.8f, 0.7f);
        }
    }""", """        if (tickCount % 6 == 0) {
            Vec3 p = far.add(cutPoint(uv, r, random.nextFloat() * b));
            level.sendParticles(ParticleTypes.FALLING_LAVA, p.x, p.y, p.z, 2, 0.05, 0.0, 0.05, 0);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, p.x, p.y, p.z, 1, 0.1, 0.1, 0.1, 0.005);
        }
    }"""),
    ("""            case HARD -> {
                openHole(level, true, 3);
                effects(level, position(), true, false);   // the bang is in its own sound, playing since the press
                blast(level, 1.5, 5.0, 0.5f);
                discard();
            }""", """            case HARD -> {               // the bang is in its own sound, playing since the press: nothing else sounds
                quiet = true;
                try {
                    openHole(level, true, 3);
                    effects(level, position(), true, false);
                    blast(level, 1.5, 5.0, 0.5f);
                } finally {
                    quiet = false;
                }
                discard();
            }"""),
    ("""            if (Breakables.canBreak(s, steel) && !(onWall && floor(s))) {
                Breakables.destroy(level, p);
            }""", """            if (Breakables.canBreak(s, steel) && !(onWall && floor(s))) {
                Breakables.destroy(level, p, quiet);
            }"""),
    ("""            if (e instanceof ProximityMineEntity mine) {
                if (seen(level, c, mid)) {
                    mine.destroyByBlast();
                }
                continue;
            }""", """            if (e instanceof ProximityMineEntity mine) {
                if (seen(level, c, mid)) {
                    mine.destroyByBlast(quiet);
                }
                continue;
            }"""),
    ("""            if ((boards || shield || glass) && seenBlock(level, c, p.immutable())) {
                if (boards) {
                    Breakables.destroy(level, p.immutable());     // the whole barricade, with its break sound
                } else {
                    level.destroyBlock(p.immutable(), false);
                }
            }""", """            if ((boards || shield || glass) && seenBlock(level, c, p.immutable())) {
                if (boards) {
                    Breakables.destroy(level, p.immutable(), quiet);     // the whole barricade, with its break sound
                } else if (quiet) {
                    Breakables.breakEffect(level, p.immutable(), s, true);
                    level.removeBlock(p.immutable(), false);
                } else {
                    level.destroyBlock(p.immutable(), false);
                }
            }"""),
])

patch(J + "siege/GadgetEvents.java", [
    ("""    /**
     * Our blocks only come down by M6S's rules""", """    /** A hard breach going off: nothing sounds but the user's thermite (the hit players' and drones' hurt sounds dropped). */
    @SubscribeEvent
    public static void onSound(net.minecraftforge.event.PlayLevelSoundEvent event) {
        if (ChargeEntity.quiet() && !event.getLevel().isClientSide() && event.getSound() != null && !event.getSound().is(M6S.HARD_BREACH.getId())) {
            event.setSound(null);
        }
    }

    /**
     * Our blocks only come down by M6S's rules"""),
])
print("hard breach quiet patched")
