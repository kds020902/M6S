"""One-off (user, step 4): the four hold-and-cancel state machines (Deploys' jobs, ShieldPickup, the hostage's carry
and revive hold, GadgetItem's HOLDING) run on one HoldJob. Each keeps its own tick source, order, checks, messages,
sounds and gauge, so behaviour and timings stay as they were."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(J + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(J + path, "w", encoding="utf-8").write(s)


# ---------------------------------------------------------------- Deploys: the deploy's hold
patch("siege/Deploys.java", [
    ("""    private static final class Job {
        final Plan plan;
        final Level level;
        final Item item;
        int ticks;

        Job(Plan plan, Level level, Item item) {
            this.plan = plan;
            this.level = level;
            this.item = item;
        }
    }""", """    /** a deploy going up: its plan, and the hold (crouched, the same item, the same world, near it, the wood still there) */
    private record Job(Plan plan, HoldJob<Plan> hold) {
    }"""),
    ("""        Job job = JOBS.get(id);
        if (job != null) {
            if (!crouch || held != job.item || job.level != level || player.position().distanceTo(job.plan.centre()) > REACH + 1
                    || !stillValid(level, job.plan)) {
                stop(player, job.plan.kind, true);
                return;
            }
            job.ticks++;
            if (job.ticks >= job.plan.kind.duration) {
                finish(level, player, job.plan);
            }
            return;
        }""", """        Job job = JOBS.get(id);
        if (job != null) {
            job.hold.tick();
            return;
        }"""),
    ("""        JOBS.put(id, new Job(plan, level, held));""", """        Item item = held;
        Level at = level;
        HoldJob<Plan> hold = HoldJob.of(player, plan, plan.kind.duration)
                .check(h -> {
                    boolean still = player.isShiftKeyDown() && !player.isSpectator() && player.isAlive();
                    return !still || player.getMainHandItem().getItem() != item || player.level() != at
                            || player.position().distanceTo(plan.centre()) > REACH + 1 || !stillValid((ServerLevel) player.level(), plan)
                            ? HoldJob.End.CANCELLED : null;
                })
                .done(() -> finish((ServerLevel) player.level(), player, plan))
                .ended(e -> stop(player, plan.kind, true));
        JOBS.put(id, new Job(plan, hold));"""),
])

# ---------------------------------------------------------------- ShieldPickup: the pick-up's hold
patch("siege/ShieldPickup.java", [
    ("""    private record Job(BlockPos lower, long start, long last) {
    }

    private static final Map<UUID, Job> JOBS = new HashMap<>();""", """    /** each player's pick-up: the shield's lower half, held while the use key repeats on it */
    private static final Map<UUID, HoldJob<BlockPos>> JOBS = new HashMap<>();"""),
    ("""        long now = level.getGameTime();
        Job j = JOBS.get(player.getUUID());
        if (j != null && j.lower.equals(lower)) {
            JOBS.put(player.getUUID(), new Job(lower, j.start, now));
            return;
        }""", """        HoldJob<BlockPos> j = JOBS.get(player.getUUID());
        if (j != null && j.target.equals(lower)) {
            j.poke();
            return;
        }"""),
    ("""        JOBS.put(player.getUUID(), new Job(lower, now, now));
        com.portvalkyrie.m6s.net.GaugeMessage.start(player, "shield_pick", TICKS);   // the shared gauge
        level.playSound(null, lower, SoundEvents.ARMOR_EQUIP_IRON, SoundSource.PLAYERS, 0.8f, 0.8f);""",
     """        HoldJob<BlockPos> job = HoldJob.gauged(player, lower, TICKS, "shield_pick")
                .check(h -> {   // the shield gone: stopped quietly; let go, stood up, walked off: cancelled
                    if (!(player.level().getBlockState(lower).getBlock() instanceof DeployShieldBlock)) {
                        return HoldJob.End.DROPPED;
                    }
                    return h.sincePoke() > 6 || !player.isShiftKeyDown() || !player.isAlive()
                            || player.position().distanceTo(Vec3.atCenterOf(lower)) > 4 ? HoldJob.End.CANCELLED : null;
                })
                .at(done -> {
                    if (done == TICKS / 2) {   // the legs fold in
                        ((ServerLevel) player.level()).playSound(null, lower, SoundEvents.PISTON_CONTRACT, SoundSource.PLAYERS, 0.6f, 1.5f);
                    }
                })
                .done(() -> take((ServerLevel) player.level(), player, lower))
                .ended(e -> stop(player, e == HoldJob.End.CANCELLED));
        JOBS.put(player.getUUID(), job);
        level.playSound(null, lower, SoundEvents.ARMOR_EQUIP_IRON, SoundSource.PLAYERS, 0.8f, 0.8f);"""),
    ("""    private static void stop(ServerPlayer player, boolean cancelled) {
        JOBS.remove(player.getUUID());
        pose(player, false);
        com.portvalkyrie.m6s.net.GaugeMessage.stop(player, cancelled);""", """    private static void stop(ServerPlayer player, boolean cancelled) {
        HoldJob<BlockPos> j = JOBS.remove(player.getUUID());
        pose(player, false);
        if (j != null) {
            j.closeGauge(cancelled);
        }"""),
    ("""        Job j = JOBS.get(player.getUUID());
        if (j == null) {
            return;
        }
        long now = level.getGameTime();
        if (!(level.getBlockState(j.lower).getBlock() instanceof DeployShieldBlock) || now - j.last > 6 || !player.isShiftKeyDown()
                || !player.isAlive() || player.position().distanceTo(Vec3.atCenterOf(j.lower)) > 4) {
            stop(player, level.getBlockState(j.lower).getBlock() instanceof DeployShieldBlock);
            return;
        }
        long done = now - j.start;
        if (done == TICKS / 2) {
            level.playSound(null, j.lower, SoundEvents.PISTON_CONTRACT, SoundSource.PLAYERS, 0.6f, 1.5f);   // the legs fold in
        }
        if (done >= TICKS) {
            take(level, player, j.lower);
        }""", """        HoldJob<BlockPos> j = JOBS.get(player.getUUID());
        if (j != null) {
            j.tick();
        }"""),
])

# ---------------------------------------------------------------- GadgetItem: a gadget held on (vanilla item use times it)
patch("siege/GadgetItem.java", [
    ("""    /** the face each player is holding a charge against (server) */
    private static final Map<UUID, BlockHitResult> HOLDING = new HashMap<>();""",
     """    /** each player's gadget held on (server): the face, the checks and sounds; vanilla item use times it */
    private static final Map<UUID, HoldJob<BlockHitResult>> HOLDING = new HashMap<>();"""),
    ("""        player.startUsingItem(hand);
        if (level instanceof ServerLevel sl) {
            HOLDING.put(player.getUUID(), hit);""", """        player.startUsingItem(hand);
        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            HOLDING.put(player.getUUID(), hold(sl, sp, hit));"""),
    ("""    /** Still looking at the same face, and it can still take the charge; otherwise the hold stops. */
    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
        if (!(level instanceof ServerLevel sl) || !(entity instanceof ServerPlayer player) || !isHeld()) {
            return;
        }
        if (type == Type.SHIELD) {
            BlockHitResult held = HOLDING.get(player.getUUID());
            // walked off, or the spot filled up: no shield
            if (held == null || player.position().distanceTo(Vec3.atCenterOf(held.getBlockPos().above())) > 3
                    || shieldCheck(sl, held.getBlockPos(), held.getDirection()) != null) {
                HOLDING.remove(player.getUUID());
                player.stopUsingItem();
                tell(sl, player, "message.m6s.gadget.shield_cancelled", false);
                return;
            }
            int done = SHIELD_HOLD - remaining;
            BlockPos at = held.getBlockPos().above();
            if (done == 4) {             // set down
                sl.playSound(null, at, SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.35f, 1.7f);
            } else if (done == 9) {      // the panel comes up
                sl.playSound(null, at, SoundEvents.PISTON_EXTEND, SoundSource.PLAYERS, 0.6f, 1.5f);
            } else if (done == 14) {     // the legs kick out
                sl.playSound(null, at, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.PLAYERS, 0.7f, 1.4f);
            }
            return;
        }
        BlockHitResult held = HOLDING.get(player.getUUID());
        if (held == null || !aimingAt(player, held) || chargeCheck(sl, player, held) != null) {
            HOLDING.remove(player.getUUID());
            player.stopUsingItem();
            tell(sl, player, "message.m6s.gadget.charge_cancelled", false);
            return;
        }
        int done = holdTicks() - remaining;   // placeholders: the slap on the wall, the unfold, each corner
        if (!detonated() ? remaining == HOLD / 2 : done == contactTick()) {
            sl.playSound(null, held.getBlockPos(), SoundEvents.WOOL_PLACE, SoundSource.PLAYERS, 1f, 0.7f);
        } else if (type == Type.BREACH && done == BREACH_UNFOLDED) {
            sl.playSound(null, held.getBlockPos(), SoundEvents.WOOL_STEP, SoundSource.PLAYERS, 0.8f, 1.1f);
        } else if (type == Type.HARD && java.util.Arrays.stream(HARD_CORNERS).anyMatch(c -> c == done)) {
            sl.playSound(null, held.getBlockPos(), SoundEvents.WOOL_STEP, SoundSource.PLAYERS, 0.6f, 1.3f);
        }
    }""", """    /**
     * The gadget's hold on `hit`: the shield needs the player within 3 and the spot still free; a charge, the same
     * face still aimed at and still able to take it. Otherwise it stops (the use too) with its message. Placeholder
     * sounds along the way: the shield set down, its panel up, its legs out; a charge's slap on the wall, unfold, corners.
     */
    private HoldJob<BlockHitResult> hold(ServerLevel sl, ServerPlayer player, BlockHitResult hit) {
        boolean shield = type == Type.SHIELD;
        return HoldJob.of(player, hit, holdTicks())
                .check(h -> (shield ? player.position().distanceTo(Vec3.atCenterOf(hit.getBlockPos().above())) > 3
                        || shieldCheck(sl, hit.getBlockPos(), hit.getDirection()) != null
                        : !aimingAt(player, hit) || chargeCheck(sl, player, hit) != null) ? HoldJob.End.CANCELLED : null)
                .at(done -> {
                    if (shield) {
                        BlockPos at = hit.getBlockPos().above();
                        if (done == 4) {             // set down
                            sl.playSound(null, at, SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.35f, 1.7f);
                        } else if (done == 9) {      // the panel comes up
                            sl.playSound(null, at, SoundEvents.PISTON_EXTEND, SoundSource.PLAYERS, 0.6f, 1.5f);
                        } else if (done == 14) {     // the legs kick out
                            sl.playSound(null, at, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.PLAYERS, 0.7f, 1.4f);
                        }
                    } else if (!detonated() ? holdTicks() - done == HOLD / 2 : done == contactTick()) {
                        sl.playSound(null, hit.getBlockPos(), SoundEvents.WOOL_PLACE, SoundSource.PLAYERS, 1f, 0.7f);
                    } else if (type == Type.BREACH && done == BREACH_UNFOLDED) {
                        sl.playSound(null, hit.getBlockPos(), SoundEvents.WOOL_STEP, SoundSource.PLAYERS, 0.8f, 1.1f);
                    } else if (type == Type.HARD && java.util.Arrays.stream(HARD_CORNERS).anyMatch(c -> c == done)) {
                        sl.playSound(null, hit.getBlockPos(), SoundEvents.WOOL_STEP, SoundSource.PLAYERS, 0.6f, 1.3f);
                    }
                })
                .ended(e -> {
                    HOLDING.remove(player.getUUID());
                    player.stopUsingItem();
                    tell(sl, player, shield ? "message.m6s.gadget.shield_cancelled" : "message.m6s.gadget.charge_cancelled", false);
                });
    }

    /** Each tick of the use: the hold's checks and sounds (no hold on record: stopped as a cancel). */
    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
        if (!(level instanceof ServerLevel sl) || !(entity instanceof ServerPlayer player) || !isHeld()) {
            return;
        }
        HoldJob<BlockHitResult> h = HOLDING.get(player.getUUID());
        if (h == null) {
            player.stopUsingItem();
            tell(sl, player, type == Type.SHIELD ? "message.m6s.gadget.shield_cancelled" : "message.m6s.gadget.charge_cancelled", false);
            return;
        }
        h.step(holdTicks() - remaining);
    }"""),
    ("""        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && type == Type.SHIELD) {
            BlockHitResult held = HOLDING.remove(player.getUUID());""", """        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && type == Type.SHIELD) {
            BlockHitResult held = target(HOLDING.remove(player.getUUID()));"""),
    ("""        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && isCharge()) {
            BlockHitResult held = HOLDING.remove(player.getUUID());""", """        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && isCharge()) {
            BlockHitResult held = target(HOLDING.remove(player.getUUID()));"""),
    ("""    /** Let go too early: nothing placed. */""", """    private static BlockHitResult target(HoldJob<BlockHitResult> h) {
        return h == null ? null : h.target;
    }

    /** Let go too early: nothing placed. */"""),
])

# ---------------------------------------------------------------- HostageEntity: the carry or revive hold
patch("siege/HostageEntity.java", [
    ("""    private UUID actor;
    private int actMode;
    private int actTicks;
    private int actState;
    private int actSlot;
    private long actStart;
    private long lastPoke;
    private Item actItem;""", """    /** the carry or revive in progress (its target: CARRY or REVIVE), null when nobody holds on */
    private HoldJob<Integer> hold;"""),
    ("""        if (actor != null && !actor.equals(player.getUUID()) && now - lastPoke <= 6) {
            player.displayClientMessage(Component.translatable("message.m6s.hostage.busy"), true);
            return InteractionResult.CONSUME;
        }
        if (!player.getUUID().equals(actor) || actMode != mode) {
            actor = player.getUUID();
            actMode = mode;
            actTicks = 0;
            actState = state();
            actSlot = player.getInventory().selected;
            actItem = player.getMainHandItem().getItem();
            actStart = now;
            if (player instanceof ServerPlayer sp) {   // the shared gauge
                com.portvalkyrie.m6s.net.GaugeMessage.start(sp, mode == CARRY ? "hostage_carry" : "hostage_revive",
                        mode == CARRY ? CARRY_TICKS : REVIVE_TICKS);
            }
        }
        lastPoke = now;
        return InteractionResult.CONSUME;
    }""", """        if (hold != null && !hold.player.getUUID().equals(player.getUUID()) && hold.sincePoke() <= 6) {
            player.displayClientMessage(Component.translatable("message.m6s.hostage.busy"), true);
            return InteractionResult.CONSUME;
        }
        if ((hold == null || !hold.player.getUUID().equals(player.getUUID()) || hold.target != mode) && player instanceof ServerPlayer sp) {
            hold = hold(sp, mode);
        }
        if (hold != null) {
            hold.poke();
        }
        return InteractionResult.CONSUME;
    }

    /**
     * The hold, each tick: still pressing, near, the same item and slot, the hostage as it was, not hurt since it
     * began (and sneaking, to carry); done when it has run its time. The gauge shows it.
     */
    private HoldJob<Integer> hold(ServerPlayer starter, int mode) {
        UUID who = starter.getUUID();
        int state0 = state(), slot = starter.getInventory().selected;
        Item item = starter.getMainHandItem().getItem();
        return HoldJob.gauged(starter, mode, mode == CARRY ? CARRY_TICKS : REVIVE_TICKS, mode == CARRY ? "hostage_carry" : "hostage_revive")
                .check(h -> {
                    ServerPlayer p = current(who);
                    Long hurt = p == null ? null : HURT.get(who);
                    boolean ok = p != null && p.isAlive() && p.level() == level() && h.sincePoke() <= 6 && p.distanceTo(this) <= 2.5
                            && state() == state0 && p.getInventory().selected == slot && p.getMainHandItem().getItem() == item
                            && (mode != CARRY || p.isShiftKeyDown()) && (hurt == null || hurt < h.start);
                    return ok ? null : p == null ? HoldJob.End.DROPPED : HoldJob.End.CANCELLED;
                })
                .ended(e -> {
                    if (e == HoldJob.End.CANCELLED) {
                        HoldJob<Integer> h = hold;
                        h.closeGauge(true);
                        if (h.done() > 0) {
                            current(who).displayClientMessage(Component.translatable(mode == CARRY ? "message.m6s.hostage.carry_cancelled"
                                    : "message.m6s.hostage.revive_cancelled").withStyle(ChatFormatting.GRAY), true);
                        }
                    }
                    hold = null;
                })
                .done(() -> {
                    HoldJob<Integer> h = hold;
                    hold = null;
                    h.closeGauge(false);
                    done(current(who), mode);
                });
    }

    private ServerPlayer current(UUID who) {
        return level().getServer() == null ? null : level().getServer().getPlayerList().getPlayer(who);
    }"""),
    ("""    /** The hold, each tick: still pressing, near, same item, same state, not hurt; done when it has run its time. */
    private void tickHold(ServerLevel level) {
        if (actor == null) {
            return;
        }
        ServerPlayer p = level.getServer().getPlayerList().getPlayer(actor);
        long now = level.getGameTime();
        Long hurt = p == null ? null : HURT.get(p.getUUID());
        boolean ok = p != null && p.isAlive() && p.level() == level && now - lastPoke <= 6 && p.distanceTo(this) <= 2.5
                && state() == actState && p.getInventory().selected == actSlot && p.getMainHandItem().getItem() == actItem
                && (actMode != CARRY || p.isShiftKeyDown()) && (hurt == null || hurt < actStart);
        if (!ok) {
            if (p != null) {
                com.portvalkyrie.m6s.net.GaugeMessage.stop(p, true);
                if (actTicks > 0) {
                    p.displayClientMessage(Component.translatable(actMode == CARRY ? "message.m6s.hostage.carry_cancelled"
                            : "message.m6s.hostage.revive_cancelled").withStyle(ChatFormatting.GRAY), true);
                }
            }
            actor = null;
            return;
        }
        int need = actMode == CARRY ? CARRY_TICKS : REVIVE_TICKS;
        actTicks++;
        if (actTicks < need) {
            return;
        }
        int mode = actMode;
        actor = null;
        com.portvalkyrie.m6s.net.GaugeMessage.stop(p, false);
        if (mode == CARRY) {""", """    private void tickHold(ServerLevel level) {
        if (hold != null) {
            hold.tick();
        }
    }

    /** the hold has run its time: carried off, or back on its feet */
    private void done(ServerPlayer p, int mode) {
        ServerLevel level = (ServerLevel) level();
        if (mode == CARRY) {"""),
    ("""            if (actor == null && --bleed <= 0) {   // someone reviving: the bleeding waits""",
     """            if (hold == null && --bleed <= 0) {   // someone reviving: the bleeding waits"""),
])
print("hold jobs merged")
