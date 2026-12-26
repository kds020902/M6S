"""One-off (group 2): the breach and hard breach charges wait for their detonator (R6). GadgetItem: hold times,
the reach and window rules, the detonator mode guard, no stack used on placing."""
ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "siege/GadgetItem.java", [
    (""" * The barricade and the reinforcement are not clicked into place: crouching puts them up ({@link Deploys}).
 * Charges are held against the wall for {@link #HOLD} ticks (vanilla item use, so other players see it).
 */""", """ * The barricade and the reinforcement are not clicked into place: crouching puts them up ({@link Deploys}).
 * Charges are held against the wall for {@link #holdTicks} (vanilla item use, so other players see it). The breach
 * and hard breach charges then wait for the item's detonator (R6): with one on a wall the item in hand is the
 * detonator (ChargeClient sends the press, {@link ChargeEntity#detonateNext}), and a sneaking hold puts on another
 * while the stack has one left. The stack counts the charges on walls until they go off or are lost.
 */"""),
    ("""    // ---------------------------------------------------------------- charges: hold right click on the wall (R6)

    /** how long right click is held on the wall before a charge sits */
    public static final int HOLD = 20;""", """    // ---------------------------------------------------------------- charges: hold right click on the wall (R6)

    /** how long right click is held on the wall before a charge sits: R6's soft breach about a second */
    public static final int HOLD = 20;
    /** the hard breach about two: pressed on, then its four corners */
    public static final int HARD_HOLD = 40;
    /** the soft breach in the hold: pressed to the wall (the hand lets go), unfolded up it, smoothed on */
    public static final int BREACH_CONTACT = 6, BREACH_UNFOLDED = 12, BREACH_SMOOTHED = 18;
    /** the hard breach in the hold: pressed to the wall, then each corner pressed (the press peaks), done */
    public static final int HARD_CONTACT = 8, HARD_DONE = 34;
    public static final int[] HARD_CORNERS = {15, 20, 25, 30};
    /** R6 has the charges put on by hand: the spot is within this of the eyes */
    public static final double CHARGE_REACH = 2.6;"""),
    ("""    public boolean isCharge() {
        return type == Type.BREACH || type == Type.HARD || type == Type.CLUSTER;
    }
""", """    public boolean isCharge() {
        return type == Type.BREACH || type == Type.HARD || type == Type.CLUSTER;
    }

    /** set off by its own item, R6's detonator: the breach and the hard breach (the cluster has its fuse) */
    public boolean detonated() {
        return type == Type.BREACH || type == Type.HARD;
    }

    public ChargeEntity.Kind chargeKind() {
        return switch (type) {
            case HARD -> ChargeEntity.Kind.HARD;
            case CLUSTER -> ChargeEntity.Kind.CLUSTER;
            default -> ChargeEntity.Kind.BREACH;
        };
    }

    /** the ticks right click is held to put this one down */
    public int holdTicks() {
        return type == Type.HARD ? HARD_HOLD : type == Type.SHIELD ? SHIELD_HOLD : HOLD;
    }

    /** the hand has let go of the charge: it is on the wall, being unfolded or pressed on (both sides) */
    public int contactTick() {
        return type == Type.HARD ? HARD_CONTACT : BREACH_CONTACT;
    }

    /**
     * With `waiting` of the player's charges of this kind on walls, the stack still has one to put on (a creative
     * player always has).
     */
    public static boolean spare(Player player, ItemStack stack, int waiting) {
        return player.getAbilities().instabuild || stack.getCount() > waiting;
    }
"""),
    ("""    /** Why a charge cannot go on this face, or null. World reads only, so the client asks too before it starts the hold. */
    public String chargeCheck(Level level, BlockPos pos, Direction face) {
        BlockState target = level.getBlockState(pos);
        if (target.getBlock() instanceof SolidWallBlock w) {
            return w.refusal();
        }
        boolean steel = target.is(Siege.REINFORCED.get());
        if (steel && type != Type.HARD) {
            return "steel";
        }
        if (!steel && !(target.getBlock() instanceof BreakableBlock)) {
            return "not_breakable";
        }
        Vec3 at = Vec3.atCenterOf(pos).add(face.getStepX() * 0.53, face.getStepY() * 0.53, face.getStepZ() * 0.53);
        if (!level.getEntitiesOfClass(ChargeEntity.class, new AABB(at, at).inflate(0.4)).isEmpty()) {
            return "occupied";
        }
        return null;
    }""", """    /**
     * Why a charge cannot go on this spot, or null. World reads only, so the client asks too before it starts the
     * hold. From the rope a soft breach also goes on the window's glass in front (R6), and both breach charges
     * have to be put on within {@link #CHARGE_REACH}.
     */
    public String chargeCheck(Level level, Player player, BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos();
        Direction face = hit.getDirection();
        BlockState target = level.getBlockState(pos);
        boolean window = type == Type.BREACH && com.portvalkyrie.m6s.rappel.RappelGeo.glass(target)
                && com.portvalkyrie.m6s.rappel.Rappel.of(player) != null;
        if (!window) {
            if (target.getBlock() instanceof SolidWallBlock w) {
                return w.refusal();
            }
            boolean steel = target.is(Siege.REINFORCED.get());
            if (steel && type != Type.HARD) {
                return "steel";
            }
            if (!steel && !(target.getBlock() instanceof BreakableBlock)) {
                return "not_breakable";
            }
        }
        if (detonated() && player.getEyePosition().distanceTo(hit.getLocation()) > CHARGE_REACH) {
            return "too_far";
        }
        Vec3 at = Vec3.atCenterOf(pos).add(face.getStepX() * 0.53, face.getStepY() * 0.53, face.getStepZ() * 0.53);
        if (!level.getEntitiesOfClass(ChargeEntity.class, new AABB(at, at).inflate(0.4)).isEmpty()) {
            return "occupied";
        }
        if (detonated()) {   // no overlapping another breach charge on the face
            Vec3 spot = ChargeEntity.clamp(level, pos, face, hit.getLocation());
            Vec3[] ax = ChargeEntity.planeAxes(face);
            Vec3 n = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
            for (ChargeEntity c : level.getEntitiesOfClass(ChargeEntity.class, new AABB(spot, spot).inflate(2))) {
                Vec3 d = c.position().subtract(spot);
                if (c.kind() != ChargeEntity.Kind.CLUSTER && c.face() == face && Math.abs(d.dot(n)) < 0.3
                        && Math.abs(d.dot(ax[0])) < 2 * ChargeEntity.HALF_W - 0.05 && Math.abs(d.dot(ax[1])) < 2 * ChargeEntity.HALF_H - 0.05) {
                    return "occupied";
                }
            }
        }
        return null;
    }"""),
    ("""    /** Right click on a wall: start holding the charge against it (both sides, so the motion shows at once). */
    public InteractionResult startHold(Level level, Player player, InteractionHand hand, BlockHitResult hit) {
        String fail = type == Type.SHIELD ? shieldCheck(level, hit.getBlockPos(), hit.getDirection())
                : chargeCheck(level, hit.getBlockPos(), hit.getDirection());""", """    /**
     * Right click on a wall: start holding the charge against it (both sides, so the motion shows at once). With
     * a breach charge already waiting, a right click is the detonator's (ChargeClient never sends it here) unless
     * the player sneaks and has one left.
     */
    public InteractionResult startHold(Level level, Player player, InteractionHand hand, BlockHitResult hit) {
        if (detonated() && level instanceof ServerLevel sl) {
            int waiting = ChargeEntity.waiting(sl, player.getUUID(), chargeKind()).size();
            if (waiting > 0 && !(player.isShiftKeyDown() && spare(player, player.getItemInHand(hand), waiting))) {
                return InteractionResult.FAIL;
            }
        }
        String fail = type == Type.SHIELD ? shieldCheck(level, hit.getBlockPos(), hit.getDirection()) : chargeCheck(level, player, hit);"""),
    ("""    @Override
    public int getUseDuration(ItemStack stack) {
        return isCharge() ? HOLD : type == Type.SHIELD ? SHIELD_HOLD : 0;
    }""", """    @Override
    public int getUseDuration(ItemStack stack) {
        return isHeld() ? holdTicks() : 0;
    }"""),
    ("""        BlockHitResult held = HOLDING.get(player.getUUID());
        if (held == null || !aimingAt(player, held) || chargeCheck(sl, held.getBlockPos(), held.getDirection()) != null) {
            HOLDING.remove(player.getUUID());
            player.stopUsingItem();
            tell(sl, player, "message.m6s.gadget.charge_cancelled", false);
            return;
        }
        if (remaining == HOLD / 2) {
            sl.playSound(null, held.getBlockPos(), SoundEvents.WOOL_PLACE, SoundSource.PLAYERS, 1f, 0.7f);
        }
    }""", """        BlockHitResult held = HOLDING.get(player.getUUID());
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
    }"""),
    ("""        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && isCharge()) {
            BlockHitResult held = HOLDING.remove(player.getUUID());
            if (held != null && chargeCheck(sl, held.getBlockPos(), held.getDirection()) == null) {
                ChargeEntity.place(sl, held.getBlockPos(), held.getDirection(), switch (type) {
                    case HARD -> ChargeEntity.Kind.HARD;
                    case CLUSTER -> ChargeEntity.Kind.CLUSTER;
                    default -> ChargeEntity.Kind.BREACH;
                }, player, held.getLocation());   // centred where the player aimed
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
            }
        }
        return stack;
    }""", """        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && isCharge()) {
            BlockHitResult held = HOLDING.remove(player.getUUID());
            if (held != null && chargeCheck(sl, player, held) == null) {
                ChargeEntity.place(sl, held.getBlockPos(), held.getDirection(), chargeKind(), player, held.getLocation());   // centred where aimed
                if (!detonated()) {
                    if (!player.getAbilities().instabuild) {
                        stack.shrink(1);
                    }
                } else if (ChargeEntity.waiting(sl, player.getUUID(), chargeKind()).size() == 1) {   // the item is the detonator now
                    tell(sl, player, spare(player, stack, 1) ? "message.m6s.gadget.detonator_more" : "message.m6s.gadget.detonator", false);
                }
            }
        }
        return stack;
    }"""),
])
print("breach detonator patched")
