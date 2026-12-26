ROOT = 'E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/'


def patch(path, pairs, root=ROOT):
    p = root + path
    s = open(p, encoding='utf-8').read()
    for a, b in pairs:
        n = s.count(a)
        assert n == 1, (path, n, a[:80])
        s = s.replace(a, b)
    open(p, 'w', encoding='utf-8', newline='\n').write(s)


patch('siege/GadgetItem.java', [
('''    public enum Type { BREACH, HARD, CLUSTER, REINFORCE, BARRICADE, SHIELD, MINE }''',
'''    public enum Type { BREACH, HARD, CLUSTER, REINFORCE, BARRICADE, SHIELD, MINE, TRAP }'''),
('''    /** the ticks right click is held to put this one down */
    public int holdTicks() {
        return type == Type.HARD ? HARD_HOLD : type == Type.SHIELD ? SHIELD_HOLD : HOLD;
    }''',
'''    /** the ticks right click is held to put this one down */
    public int holdTicks() {
        return type == Type.HARD ? HARD_HOLD : type == Type.SHIELD ? SHIELD_HOLD : HOLD;
    }

    /** put down on the floor, held on it (the shield, the trap) */
    private boolean floorHeld() {
        return type == Type.SHIELD || type == Type.TRAP;
    }

    private String cancelled() {
        return "message.m6s.gadget." + (type == Type.SHIELD ? "shield_cancelled" : type == Type.TRAP ? "trap_cancelled" : "charge_cancelled");
    }'''),
('''    /** a gadget put down by holding right click: the charges on a wall, the shield on the floor */
    public boolean isHeld() {
        return isCharge() || type == Type.SHIELD;
    }''',
'''    /** a gadget put down by holding right click: the charges on a wall, the shield and the trap on the floor */
    public boolean isHeld() {
        return isCharge() || floorHeld();
    }'''),
('''    /** why a shield can't go down on top of `pos` (face up, 2 free above), or null; world reads only (the client asks too) */
    public static String shieldCheck(Level level, BlockPos pos, Direction face) {
        if (face != Direction.UP) {
            return "floor_only";
        }
        for (int dy = 1; dy <= 2; dy++) {''',
'''    /** why a shield can't go down on top of `pos` (face up, 2 free above), or null; world reads only (the client asks too) */
    public static String shieldCheck(Level level, BlockPos pos, Direction face) {
        return floorCheck(level, pos, face, 2);
    }

    private static String floorCheck(Level level, BlockPos pos, Direction face, int height) {
        if (face != Direction.UP) {
            return "floor_only";
        }
        for (int dy = 1; dy <= height; dy++) {'''),
('''        String fail = type == Type.SHIELD ? shieldCheck(level, hit.getBlockPos(), hit.getDirection()) : chargeCheck(level, player, hit);
        if (type == Type.SHIELD && com.portvalkyrie.m6s.rappel.Rappel.of(player) != null) {   // R6: no shields from the rope
            fail = "not_on_rope";
        }''',
'''        String fail = floorHeld() ? floorCheck(level, hit.getBlockPos(), hit.getDirection(), type == Type.SHIELD ? 2 : 1) : chargeCheck(level, player, hit);
        if (floorHeld() && com.portvalkyrie.m6s.rappel.Rappel.of(player) != null) {   // R6: no shields or traps from the rope
            fail = "not_on_rope";
        }'''),
('''            sl.playSound(null, hit.getBlockPos(), type == Type.SHIELD ? SoundEvents.ARMOR_EQUIP_IRON : SoundEvents.ARMOR_EQUIP_LEATHER,''',
'''            sl.playSound(null, hit.getBlockPos(), floorHeld() ? SoundEvents.ARMOR_EQUIP_IRON : SoundEvents.ARMOR_EQUIP_LEATHER,'''),
('''     * The gadget's hold on `hit`: the shield needs the player within 3 and the spot still free; a charge, the same''',
'''     * The gadget's hold on `hit`: the shield and the trap need the player within 3 and the spot still free; a charge, the same'''),
('''        boolean shield = type == Type.SHIELD;
        return HoldJob.of(player, hit, holdTicks())
                .check(h -> (shield ? player.position().distanceTo(Vec3.atCenterOf(hit.getBlockPos().above())) > 3
                        || shieldCheck(sl, hit.getBlockPos(), hit.getDirection()) != null''',
'''        boolean shield = type == Type.SHIELD;
        return HoldJob.of(player, hit, holdTicks())
                .check(h -> (floorHeld() ? player.position().distanceTo(Vec3.atCenterOf(hit.getBlockPos().above())) > 3
                        || floorCheck(sl, hit.getBlockPos(), hit.getDirection(), shield ? 2 : 1) != null'''),
('''                    tell(sl, player, shield ? "message.m6s.gadget.shield_cancelled" : "message.m6s.gadget.charge_cancelled", false);
                });
    }''',
'''                    tell(sl, player, cancelled(), false);
                });
    }'''),
('''            player.stopUsingItem();
            tell(sl, player, type == Type.SHIELD ? "message.m6s.gadget.shield_cancelled" : "message.m6s.gadget.charge_cancelled", false);
            return;''',
'''            player.stopUsingItem();
            tell(sl, player, cancelled(), false);
            return;'''),
('''        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && isCharge()) {
            BlockHitResult held = target(HOLDING.remove(player.getUUID()));''',
'''        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && type == Type.TRAP) {
            BlockHitResult held = target(HOLDING.remove(player.getUUID()));
            if (held != null && floorCheck(sl, held.getBlockPos(), held.getDirection(), 1) == null
                    && Trap.place(sl, held.getBlockPos(), held.getLocation(), player) && !player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            return stack;
        }
        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && isCharge()) {
            BlockHitResult held = target(HOLDING.remove(player.getUUID()));'''),
('''        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && HOLDING.remove(player.getUUID()) != null) {
            tell(sl, player, type == Type.SHIELD ? "message.m6s.gadget.shield_cancelled" : "message.m6s.gadget.charge_cancelled", false);
        }''',
'''        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && HOLDING.remove(player.getUUID()) != null) {
            tell(sl, player, cancelled(), false);
        }'''),
])

patch('siege/ChargeEntity.java', [
('''    private static float throughArmour(LivingEntity le, float want) {''',
'''    static float throughArmour(LivingEntity le, float want) {'''),
('''            if (e instanceof ProximityMineEntity mine) {
                if (seen(level, c, mid)) {
                    mine.destroyByBlast(quiet);
                }
                continue;
            }''',
'''            if (e instanceof ProximityMineEntity mine) {
                if (seen(level, c, mid)) {
                    mine.destroyByBlast(quiet);
                }
                continue;
            }
            if (Trap.is(e)) {
                if (seen(level, c, mid)) {
                    Trap.disarm(e);
                }
                continue;
            }'''),
])

patch('siege/Siege.java', [
('''    public static final RegistryObject<Item> PROXIMITY_MINE = gadget("proximity_mine", GadgetItem.Type.MINE, 4);''',
'''    public static final RegistryObject<Item> PROXIMITY_MINE = gadget("proximity_mine", GadgetItem.Type.MINE, 4);
    public static final RegistryObject<Item> TRAP = gadget("trap", GadgetItem.Type.TRAP, 4);'''),
('''                REINFORCEMENT, BARRICADE_KIT, SHIELD_KIT, PROXIMITY_MINE, HOSTAGE_EGG));''',
'''                REINFORCEMENT, BARRICADE_KIT, SHIELD_KIT, PROXIMITY_MINE, TRAP, HOSTAGE_EGG));'''),
])

patch('M6S.java', [
('''                if (i == Siege.PROXIMITY_MINE && !Siege.gasGrenade().isEmpty()) {      // the defenders' other gadgets''',
'''                if (i == Siege.TRAP && !Siege.gasGrenade().isEmpty()) {      // the defenders' last gadget'''),
])

patch('client/HoldGauge.java', [
('''                case CLUSTER -> "cluster_charge";
                default -> "shield_kit";''',
'''                case CLUSTER -> "cluster_charge";
                case TRAP -> "trap";
                default -> "shield_kit";'''),
])

patch('client/KitClientExtensions.java', [
('''    /** putting the shield down: both arms set it down in front,''',
'''    /** setting the trap down: both arms low in front of the feet */
    private static final HumanoidModel.ArmPose TRAP = HumanoidModel.ArmPose.create("M6S_TRAP", true, (model, entity, arm) ->
            pose(model, -0.7f - crouch(entity), 0.25f));

    /** putting the shield down: both arms set it down in front,'''),
('''        if (ShieldClient.deploying(entity, 0) >= 0 && entity.getUsedItemHand() == hand) {
            return SHIELD;
        }''',
'''        if (ShieldClient.deploying(entity, 0) >= 0 && entity.getUsedItemHand() == hand) {
            return SHIELD;
        }
        if (entity.isUsingItem() && entity.getUsedItemHand() == hand && entity.getUseItem().getItem() instanceof GadgetItem g
                && g.type() == GadgetItem.Type.TRAP) {
            return TRAP;
        }'''),
])

patch('m6s.mixins.json', [
('''    "BulletPierceMixin",
''', '''    "BulletPierceMixin",
    "ClaymoreMixin",
'''),
], root='E:/CurseForge/m6s-mod/src/main/resources/')

patch('make_siege_assets.py', [
('''save_json("models/item/hostage_spawn_egg.json", {"parent": "minecraft:item/template_spawn_egg"})''',
'''save_json("models/item/hostage_spawn_egg.json", {"parent": "minecraft:item/template_spawn_egg"})
save_json("models/item/trap.json", {"parent": "superbwarfare:item/claymore_mine"})     # SBW's claymore, our item (siege/Trap)'''),
('''    "barricade_kit": ("Barricade", "바리케이드"), "shield_kit": ("Deployable shield", "설치형 방패"),''',
'''    "barricade_kit": ("Barricade", "바리케이드"), "shield_kit": ("Deployable shield", "설치형 방패"), "trap": ("Trap bomb", "설치형 폭탄"),'''),
('''    "hud.m6s.gauge.shield_pick": ("Picking up the shield", "방패 회수"),''',
'''    "hud.m6s.gauge.shield_pick": ("Picking up the shield", "방패 회수"),
    "hud.m6s.gauge.trap": ("Placing the trap", "설치형 폭탄 설치"),
    "hud.m6s.gauge.trap_pick": ("Picking up the trap", "설치형 폭탄 회수"),
    "message.m6s.gadget.trap_cancelled": ("Trap not placed", "설치형 폭탄 설치 취소"),
    "message.m6s.trap.not_yours": ("You can't pick up the other team's trap", "다른 팀 폭탄은 주울 수 없어요"),
    "message.m6s.trap.pick_cancelled": ("Trap pick-up cancelled", "설치형 폭탄 회수 취소"),'''),
], root='E:/CurseForge/m6s-mod/tools/')

patch('m6s_audit.py', [
('''"barricade_kit", "shield_kit", "proximity_mine", "hostage_spawn_egg", "drone", "rappel"]''',
'''"barricade_kit", "shield_kit", "proximity_mine", "trap", "hostage_spawn_egg", "drone", "rappel"]'''),
('''    want += ["message.m6s.vault.hint", "hud.m6s.pry.prompt", "hud.m6s.gauge.barricade_pry", "item.m6s.gas_grenade",''',
'''    want += ["hud.m6s.gauge.trap", "hud.m6s.gauge.trap_pick", "message.m6s.gadget.trap_cancelled", "message.m6s.trap.not_yours", "message.m6s.trap.pick_cancelled"]
    want += ["message.m6s.vault.hint", "hud.m6s.pry.prompt", "hud.m6s.gauge.barricade_pry", "item.m6s.gas_grenade",'''),
('''for m in ("BlockRayTraceMixin", "BulletPierceMixin", "LrtMeleeMixin", "TaczTweaksInteractionMixin"):''',
'''for m in ("BlockRayTraceMixin", "BulletPierceMixin", "ClaymoreMixin", "LrtMeleeMixin", "TaczTweaksInteractionMixin"):'''),
], root='E:/CurseForge/m6s-mod/tools/')
print('ok')
