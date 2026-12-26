"""One-off: the deployable shield goes down with a short hold (0.9 s, R6-like: set down, the panel up, the legs out)
and comes back up with a 1 s sneak-hold; ghost, poses and the fold-away are client side (ShieldClient)."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(J + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(J + path, "w", encoding="utf-8").write(s)


patch("siege/GadgetItem.java", [
    ("""    public boolean isCharge() {
        return type == Type.BREACH || type == Type.HARD || type == Type.CLUSTER;
    }""", """    public boolean isCharge() {
        return type == Type.BREACH || type == Type.HARD || type == Type.CLUSTER;
    }

    /** how long the shield is held down before it stands (R6: set down, the panel up, the legs out) */
    public static final int SHIELD_HOLD = 18;

    /** a gadget put down by holding right click: the charges on a wall, the shield on the floor */
    public boolean isHeld() {
        return isCharge() || type == Type.SHIELD;
    }

    /** why a shield can't go down on top of `pos` (face up, 2 free above), or null; world reads only (the client asks too) */
    public static String shieldCheck(Level level, BlockPos pos, Direction face) {
        if (face != Direction.UP) {
            return "floor_only";
        }
        for (int dy = 1; dy <= 2; dy++) {
            if (!level.getBlockState(pos.above(dy)).isAir()) {
                return "floor_only";
            }
        }
        return null;
    }"""),
    ("""    public InteractionResult startHold(Level level, Player player, InteractionHand hand, BlockHitResult hit) {
        String fail = chargeCheck(level, hit.getBlockPos(), hit.getDirection());""",
     """    public InteractionResult startHold(Level level, Player player, InteractionHand hand, BlockHitResult hit) {
        String fail = type == Type.SHIELD ? shieldCheck(level, hit.getBlockPos(), hit.getDirection())
                : chargeCheck(level, hit.getBlockPos(), hit.getDirection());"""),
    ("""        if (level instanceof ServerLevel sl) {
            HOLDING.put(player.getUUID(), hit);
            sl.playSound(null, hit.getBlockPos(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 1f, 0.8f);
        }
        return InteractionResult.CONSUME;""", """        if (level instanceof ServerLevel sl) {
            HOLDING.put(player.getUUID(), hit);
            sl.playSound(null, hit.getBlockPos(), type == Type.SHIELD ? SoundEvents.ARMOR_EQUIP_IRON : SoundEvents.ARMOR_EQUIP_LEATHER,
                    SoundSource.PLAYERS, 1f, 0.8f);
        }
        return InteractionResult.CONSUME;"""),
    ("""        return isCharge() ? HOLD : 0;""", """        return isCharge() ? HOLD : type == Type.SHIELD ? SHIELD_HOLD : 0;"""),
    ("""        if (!(level instanceof ServerLevel sl) || !(entity instanceof ServerPlayer player) || !isCharge()) {
            return;
        }""", """        if (!(level instanceof ServerLevel sl) || !(entity instanceof ServerPlayer player) || !isHeld()) {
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
        }"""),
    ("""        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && isCharge()) {
            BlockHitResult held = HOLDING.remove(player.getUUID());""", """        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && type == Type.SHIELD) {
            BlockHitResult held = HOLDING.remove(player.getUUID());
            if (held != null && shield(sl, held.getBlockPos(), held.getDirection(), player) == null && !player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            return stack;
        }
        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && isCharge()) {
            BlockHitResult held = HOLDING.remove(player.getUUID());"""),
    ("""        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && HOLDING.remove(player.getUUID()) != null) {
            tell(sl, player, "message.m6s.gadget.charge_cancelled", false);
        }""", """        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && HOLDING.remove(player.getUUID()) != null) {
            tell(sl, player, type == Type.SHIELD ? "message.m6s.gadget.shield_cancelled" : "message.m6s.gadget.charge_cancelled", false);
        }"""),
    ("""            case SHIELD -> shield(level, pos, face, player);""", """            case SHIELD -> "charge_hold";                 // held too: GadgetEvents starts it"""),
])
patch("siege/GadgetEvents.java", [
    ("""        if (gadget.isCharge()) {   // held against the wall, on both sides so the motion starts at once""",
     """        if (gadget.isHeld()) {     // held on the wall or the floor, on both sides so the motion starts at once"""),
    ("""            if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof ServerPlayer player) {
                pickUpShield(level, player, event.getPos());
            }
            return;""", """            if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof ServerPlayer player) {
                ShieldPickup.click(level, player, event.getPos());   // held for 1 s, the use key repeating
            }
            return;"""),
])
print("shield hold patched")
