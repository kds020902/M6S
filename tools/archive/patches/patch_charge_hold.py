"""One-off: charges are held against the wall (vanilla item use) instead of clicked on."""
p = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/siege/GadgetItem.java"
s = open(p, encoding="utf-8").read()


def rep(a, b, n=1):
    global s
    assert s.count(a) == n, (s.count(a), a[:90])
    s = s.replace(a, b)


rep('''    private String charge(ServerLevel level, BlockPos pos, Direction face, BlockState target, Player player) {
        if (target.getBlock() instanceof SolidWallBlock) {
            return "outer_wall";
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
        ChargeEntity.place(level, pos, face, switch (type) {
            case HARD -> ChargeEntity.Kind.HARD;
            case CLUSTER -> ChargeEntity.Kind.CLUSTER;
            default -> ChargeEntity.Kind.BREACH;
        }, player);
        return null;
    }''', '''    // ---------------------------------------------------------------- charges: hold right click on the wall (R6)

    /** how long right click is held on the wall before a charge sits */
    public static final int HOLD = 20;
    /** the face each player is holding a charge against (server) */
    private static final Map<UUID, BlockHitResult> HOLDING = new HashMap<>();

    public boolean isCharge() {
        return type == Type.BREACH || type == Type.HARD || type == Type.CLUSTER;
    }

    /** Why a charge cannot go on this face, or null. World reads only, so the client asks too before it starts the hold. */
    public String chargeCheck(Level level, BlockPos pos, Direction face) {
        BlockState target = level.getBlockState(pos);
        if (target.getBlock() instanceof SolidWallBlock) {
            return "outer_wall";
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
    }

    /** Right click on a wall: start holding the charge against it (both sides, so the motion shows at once). */
    public InteractionResult startHold(Level level, Player player, InteractionHand hand, BlockHitResult hit) {
        String fail = chargeCheck(level, hit.getBlockPos(), hit.getDirection());
        if (fail != null) {
            if (level instanceof ServerLevel sl) {
                tell(sl, player, "message.m6s.gadget." + fail, true);
            }
            return InteractionResult.FAIL;
        }
        player.startUsingItem(hand);
        if (level instanceof ServerLevel sl) {
            HOLDING.put(player.getUUID(), hit);
            sl.playSound(null, hit.getBlockPos(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 1f, 0.8f);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return isCharge() ? HOLD : 0;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;   // the motion is KitClientExtensions'
    }

    /** Still looking at the same face, and it can still take the charge; otherwise the hold stops. */
    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
        if (!(level instanceof ServerLevel sl) || !(entity instanceof ServerPlayer player) || !isCharge()) {
            return;
        }
        BlockHitResult held = HOLDING.get(player.getUUID());
        if (held == null || !aimingAt(player, held) || chargeCheck(sl, held.getBlockPos(), held.getDirection()) != null) {
            HOLDING.remove(player.getUUID());
            player.stopUsingItem();
            tell(sl, player, "message.m6s.gadget.charge_cancelled", false);
            return;
        }
        if (remaining == HOLD / 2) {
            sl.playSound(null, held.getBlockPos(), SoundEvents.WOOL_PLACE, SoundSource.PLAYERS, 1f, 0.7f);
        }
    }

    private static boolean aimingAt(ServerPlayer player, BlockHitResult held) {
        HitResult now = player.pick(player.getBlockReach(), 1f, false);
        return now instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK
                && b.getBlockPos().equals(held.getBlockPos()) && b.getDirection() == held.getDirection();
    }

    /** The hold is done: the charge sits on the face (checked once more), one item used. */
    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && isCharge()) {
            BlockHitResult held = HOLDING.remove(player.getUUID());
            if (held != null && chargeCheck(sl, held.getBlockPos(), held.getDirection()) == null) {
                ChargeEntity.place(sl, held.getBlockPos(), held.getDirection(), switch (type) {
                    case HARD -> ChargeEntity.Kind.HARD;
                    case CLUSTER -> ChargeEntity.Kind.CLUSTER;
                    default -> ChargeEntity.Kind.BREACH;
                }, player);
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
            }
        }
        return stack;
    }

    /** Let go too early: nothing placed. */
    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && HOLDING.remove(player.getUUID()) != null) {
            tell(sl, player, "message.m6s.gadget.charge_cancelled", false);
        }
    }''')
rep('''            case BREACH, HARD, CLUSTER -> charge(level, pos, face, target, player);''',
    '''            case BREACH, HARD, CLUSTER -> "charge_hold";   // GadgetEvents starts the hold instead''')
rep('''import net.minecraft.world.InteractionResult;''', '''import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;''')
rep('''import net.minecraft.world.item.ItemStack;''', '''import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;''')
rep('''import net.minecraft.world.phys.BlockHitResult;''', '''import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;''')
rep(''' * The barricade and the reinforcement are not clicked into place: crouching puts them up ({@link Deploys}).''',
    ''' * The barricade and the reinforcement are not clicked into place: crouching puts them up ({@link Deploys}).
 * Charges are held against the wall for {@link #HOLD} ticks (vanilla item use, so other players see it).''')
open(p, "w", encoding="utf-8").write(s)
print("ok")
