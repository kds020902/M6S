package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.client.KitClientExtensions;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The hostage mode's gadgets. Players stay in adventure mode, where Forge skips Item#onItemUseFirst and
 * #useOn (no CanPlaceOn), so {@link GadgetEvents} catches the right click on a block and calls {@link #use}.
 * The barricade and the reinforcement are not clicked into place: crouching puts them up ({@link Deploys}).
 * Charges are held against the wall for {@link #holdTicks} (vanilla item use, so other players see it). All three
 * (breach, hard breach, cluster) then wait for the item's detonator (R6): with one on a wall the item in hand is the
 * detonator (ChargeClient sends the press, {@link ChargeEntity#detonateNext}).
 */
public class GadgetItem extends Item {
    public enum Type { BREACH, HARD, CLUSTER, REINFORCE, BARRICADE, SHIELD, MINE, TRAP, JAMMER, ARMOR_PACK, KONA, MIRROR }

    private static final com.portvalkyrie.m6s.Throttle CHAT = new com.portvalkyrie.m6s.Throttle(30);

    private final Type type;

    public GadgetItem(Type type, Properties props) {
        super(props);
        this.type = type;
    }

    public Type type() {
        return type;
    }

    /**
     * The R6 hand motion while a barricade or reinforcement goes up. Item's constructor asks before {@link #type}
     * is set, so every gadget gets the extension and it only acts during a deploy.
     */
    @Override
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(KitClientExtensions.INSTANCE);
    }

    /** Server side of a right click on a block with this gadget in hand. */
    public InteractionResult use(ServerLevel level, Player player, ItemStack stack, BlockHitResult hit) {
        String fail = switch (type) {   // the charges and the shield never come here: GadgetEvents holds them on
            case REINFORCE -> "reinforce_hint";
            case BARRICADE -> "barricade_hint";
            default -> "floor_only";
        };
        boolean kit = type == Type.BARRICADE || type == Type.REINFORCE;
        boolean key = kit && com.portvalkyrie.m6s.match.Lean.controls(player);    // in the hostage mode the interact key puts them up
        tell(level, player, Component.translatable("message.m6s.gadget." + fail + (key ? "_key" : ""),
                Component.keybind(key ? "key.m6s.interact" : "key.sneak")), !kit);
        return InteractionResult.FAIL;
    }

    /**
     * A chat line, at most once per 1.5 s per player (the datapack's mode hints rewrite the action bar every
     * second, so action bar messages would vanish): red with the refusal's double knock (m6s:gadget_deny) for a refusal, gold for a hint.
     */
    public static void tell(ServerLevel level, Player player, String key, boolean refuse) {
        tell(level, player, Component.translatable(key), refuse);
    }

    public static void tell(ServerLevel level, Player player, net.minecraft.network.chat.MutableComponent text, boolean refuse) {
        if (CHAT.ready(player)) {
            player.sendSystemMessage(text.withStyle(refuse ? ChatFormatting.RED : ChatFormatting.GOLD));
            if (refuse) {
                level.playSound(null, player.blockPosition(), com.portvalkyrie.m6s.M6S.GADGET_DENY.get(), SoundSource.PLAYERS, 0.8f, 1f);
            }
        }
    }

    // ---------------------------------------------------------------- charges: hold right click on the wall (R6)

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
    public static final double CHARGE_REACH = 2.6;
    /** each player's gadget held on (server): the face, the checks and sounds; vanilla item use times it */
    private static final Map<UUID, HoldJob<BlockHitResult>> HOLDING = new HashMap<>();
    /** each player's charge install under way, by its number: its sound bundle's name on the clients (CueMessage) */
    private static final Map<UUID, Integer> CUE_ATTEMPT = new HashMap<>();

    /** this one's hold has a sound bundle (siege/Cues): the charges, and the shield (the selected set, 2026-11-16) */
    private boolean cued() {
        return isCharge() || type == Type.SHIELD || meshKit() || type == Type.MIRROR;
    }

    /**
     * Mira's Black Mirror (2026-11-16): held onto a wall's face like a charge, for BlackMirror.HOLD ticks; where it may
     * go and what it becomes is siege/BlackMirror's, how it looks on the way client/MirrorClient's.
     */
    public boolean mirror() {
        return type == Type.MIRROR;
    }

    /** nothing of this one sounds but the selected set's own clips: no stand-in sound along its hold */
    private boolean ownSounds() {
        return meshKit() || mirror();
    }

    /**
     * Rook's armour pack and the Kona station (2026-11-16): set down on the floor as their original meshes
     * (client/KitClient). Nothing of theirs sounds but the selected set's own clips, so the stand-in sounds the
     * trap and the jammer have along their hold are not played for them.
     */
    public boolean meshKit() {
        return type == Type.ARMOR_PACK || type == Type.KONA;
    }

    /**
     * The armour pack's hold: 30 ticks. Its Plant clip begins at PACK_CUE; the bag is on the floor at PACK_DOWN (the
     * clip's first hit); its cover opens from PACK_LID0 to PACK_LID1 (the clip's second hit in the middle of it).
     */
    public static final int PACK_HOLD = 30, PACK_CUE = 6, PACK_DOWN = 11, PACK_LID0 = 21, PACK_LID1 = 27;
    /** the Kona station's hold: 24 ticks, its legs on the floor at KONA_DOWN (the Deploy clip's hit 0.75 s in) */
    public static final int KONA_HOLD = 24, KONA_DOWN = 15;

    /** room for one of the two where it would stand (its entity's box clear of every block): world reads only, both sides ask */
    public static boolean roomFor(Level level, Type type, Vec3 at) {
        net.minecraft.world.entity.EntityType<?> t = type == Type.KONA ? Siege.KONA.get() : Siege.ARMOR_PACK.get();
        return level.noCollision(t.getDimensions().makeBoundingBox(at).deflate(0.02, 0, 0.02).move(0, 0.02, 0));
    }

    /** where a floor gadget held on `hit` goes down: under the point aimed at, on top of that block (JammerEntity.place's too) */
    public static Vec3 floorSpot(BlockHitResult hit) {
        return new Vec3(hit.getLocation().x, hit.getBlockPos().getY() + 1, hit.getLocation().z);
    }

    /**
     * A hold's sounds (siege/Cues), played by the clients from the start message. The shield's set-down clip is a
     * switch by surface in the original: on a wooden floor (a block that sounds of wood) its wood group, else the default.
     */
    private Cues cues(ServerLevel level, BlockPos on) {
        if (meshKit()) {
            return type == Type.KONA ? Cues.KONA_SET : Cues.PACK_SET;
        }
        if (mirror()) {
            return Cues.MIRROR_SET;
        }
        if (type == Type.SHIELD) {
            net.minecraft.world.level.block.SoundType t = level.getBlockState(on).getSoundType();
            boolean wood = t == net.minecraft.world.level.block.SoundType.WOOD || t == net.minecraft.world.level.block.SoundType.BAMBOO_WOOD
                    || t == net.minecraft.world.level.block.SoundType.CHERRY_WOOD || t == net.minecraft.world.level.block.SoundType.NETHER_WOOD;
            return wood ? Cues.SHIELD_WOOD : Cues.SHIELD;
        }
        return type == Type.HARD ? Cues.HARD : type == Type.CLUSTER ? Cues.CLUSTER : Cues.BREACH;
    }

    /** the install ended: cancelled, its sounds stop on every client (that install's alone); done, they ring out */
    private static void cueStop(ServerPlayer player, boolean cancelled) {
        Integer attempt = CUE_ATTEMPT.remove(player.getUUID());
        if (attempt != null) {
            com.portvalkyrie.m6s.net.M6SNet.sendAround(player, com.portvalkyrie.m6s.net.CueMessage.stop(player.getId(), attempt, cancelled));
        }
    }

    public boolean isCharge() {
        return type == Type.BREACH || type == Type.HARD || type == Type.CLUSTER;
    }

    /** set off by its own item, R6's detonator: the breach, the hard breach and the cluster */
    public boolean detonated() {
        return type == Type.BREACH || type == Type.HARD || type == Type.CLUSTER;
    }

    /**
     * Laid on the face as a 1 x 1.5 pad (the breach and the hard breach): put on by hand within CHARGE_REACH, never
     * over another pad, and ChargeClient draws it on the wall with both hands on it during the hold. The cluster is
     * a box knocked onto one cell.
     */
    public boolean padded() {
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
        return type == Type.HARD ? HARD_HOLD : type == Type.SHIELD ? SHIELD_HOLD : type == Type.ARMOR_PACK ? PACK_HOLD : type == Type.KONA ? KONA_HOLD
                : type == Type.MIRROR ? BlackMirror.HOLD : type == Type.MINE ? Edd.HOLD : HOLD;
    }

    /** put down on the floor, held on it (the shield, the trap, the jammer) */
    private boolean floorHeld() {
        return type == Type.SHIELD || type == Type.TRAP || type == Type.JAMMER || meshKit();
    }

    private String cancelled() {
        return "message.m6s.gadget." + (type == Type.SHIELD ? "shield_cancelled" : type == Type.TRAP ? "trap_cancelled"
                : type == Type.JAMMER ? "jammer_cancelled" : type == Type.ARMOR_PACK ? "pack_cancelled" : type == Type.KONA ? "kona_cancelled"
                : type == Type.MIRROR ? "mirror_cancelled" : type == Type.MINE ? "edd_cancelled" : "charge_cancelled");
    }

    /** the hand has let go of the charge: it is on the wall, being unfolded or pressed on (both sides) */
    public int contactTick() {
        return type == Type.HARD ? HARD_CONTACT : BREACH_CONTACT;
    }

    /** how long the shield is held down before it stands (unchanged by the 2026-11-16 mesh rework and the 2026-11-17 order: client/ShieldAnim lays its motion over these) */
    public static final int SHIELD_HOLD = 18;
    /** the tick of that hold the folded unit's foot meets the floor (locked there from then on): the Plant clip (Cues.SHIELD) and ShieldAnim.SET_DOWN */
    public static final int SHIELD_PLANT = 9;
    /** the tick the grips and the top plate start to be pulled up out of the folded unit on the floor: the Expand clip (Cues.SHIELD) and ShieldAnim.EXPAND */
    public static final int SHIELD_EXPAND = 10;

    /** a gadget put down by holding right click: the charges on a wall, the shield, the trap and the jammer on the floor */
    public boolean isHeld() {
        return isCharge() || floorHeld() || mirror() || type == Type.MINE;
    }

    /**
     * Why a shield can't go down where `hit` is aimed by `player` (2026-11-16, free placement: siege/ShieldGeom, its
     * real turned shape on the real top it stands on), or null; world reads only (the client asks too).
     */
    public static String shieldCheck(Level level, BlockHitResult hit, Player player) {
        ShieldGeom.Pose pose = ShieldGeom.plan(hit, player.getYRot());
        return pose == null ? "floor_only" : ShieldGeom.check(level, pose, player);
    }

    /** 캅칸 EDD를 이 면에 못 붙이는 이유, 붙일 수 있으면 null */
    private static String eddCheck(Level level, Player player, BlockHitResult hit) {
        String[] why = new String[1];
        return Edd.forPlayer(level, player, hit, why) == null ? why[0] : null;
    }

    /** each player's shield set-down under way: where the server pinned it at the start (it never moves after) */
    private static final Map<UUID, ShieldGeom.Pose> SHIELD_AT = new HashMap<>();

    private static String floorCheck(Level level, BlockPos pos, Direction face, int height) {
        if (face != Direction.UP) {
            return "floor_only";
        }
        for (int dy = 1; dy <= height; dy++) {
            if (!level.getBlockState(pos.above(dy)).isAir() && !com.portvalkyrie.m6s.siege.softwall.SoftWall.vacant(level, pos.above(dy))) {   // (an emptied pilot wall cell is open)
                return "floor_only";
            }
        }
        return null;
    }

    /**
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
        // a Black Mirror, or a frame over a plain wall (2026-11-16: its cells are no BreakableBlock, so every charge was
        // refused there): the wall left round the window is the wall it was; the mirror itself (its glass, its frame, the
        // far bezel) takes Fuze alone (Siege's Y6S3 note), drilled, not a soft breach (ChargeEntity.setOff); the open
        // window takes nothing. The same answer decides where it sits and whether it holds (ChargeEntity).
        BlackMirror.Surface mirror = window ? null : BlackMirror.surface(level, pos, face, hit.getLocation());
        if (mirror != null) {
            if (mirror.part() == BlackMirror.Part.OPENING) {
                return "mirror_open";
            }
            // 얇은 벽에 달린 거울 칸: 남은 벽의 끝·구멍 옆면에는 그 벽처럼 못 붙임
            if (face.getAxis() != mirror.back().getAxis() && com.portvalkyrie.m6s.siege.softwall.SoftWall.housed(level, pos) != null) {
                return "softwall_edge";
            }
            if (mirror.device() && type != Type.CLUSTER) {
                return "mirror_glass";
            }
            if (!mirror.device() && mirror.wall() != null && mirror.wall().steel() && type != Type.HARD && type != Type.CLUSTER) {
                return "steel";
            }
        } else if (!window && com.portvalkyrie.m6s.siege.softwall.SoftWall.is(target)) {      // the pilot soft wall (siege/softwall): one of its two faces, steel for the hard breach and the cluster only
            String why = com.portvalkyrie.m6s.siege.softwall.SoftWall.chargeRefusal(level, pos, face, type == Type.HARD, type == Type.CLUSTER);
            if (why != null) {
                return why;
            }
        } else if (!window) {
            if (target.getBlock() instanceof SolidWallBlock w) {
                return w.refusal();
            }
            boolean steel = target.is(Siege.REINFORCED.get());
            if (steel && type != Type.HARD && type != Type.CLUSTER) {   // the cluster drills through steel (ChargeEntity.DRILLING)
                return "steel";
            }
            boolean boards = com.portvalkyrie.m6s.siege.softwall.SoftFloor.partial(level, pos);     // 일부만 뜯긴 마루
            if (!steel && !boards && !(target.getBlock() instanceof BreakableBlock)) {
                return "not_breakable";
            }
        }
        if (padded() && player.getEyePosition().distanceTo(hit.getLocation()) > CHARGE_REACH) {
            return "too_far";
        }
        Vec3 at = ChargeEntity.attachmentPoint(level, pos, face, chargeKind(), hit.getLocation());   // where it will sit
        if (!window && com.portvalkyrie.m6s.siege.softwall.SoftWall.is(target)) {      // what is under it there, on the wall's outer face (a hole will not hold it)
            boolean cluster = type == Type.CLUSTER;
            if (com.portvalkyrie.m6s.siege.softwall.SoftWall.support(level, pos, face, at, cluster ? ChargeEntity.CLUSTER_HALF : ChargeEntity.HALF_W, cluster ? ChargeEntity.CLUSTER_HALF : ChargeEntity.HALF_H)
                    < (cluster ? com.portvalkyrie.m6s.siege.softwall.SoftWall.MIN_CLUSTER : com.portvalkyrie.m6s.siege.softwall.SoftWall.MIN_PAD)) {
                return "softwall_hole";
            }
        }
        if (!window && face.getAxis() != Direction.Axis.Y && com.portvalkyrie.m6s.siege.softwall.SoftFloor.partial(level, pos)) {
            return "softwall_edge";        // 뜯긴 마루의 옆면: 붙어도 바로 떨어짐
        }
        if (!window && com.portvalkyrie.m6s.siege.softwall.SoftFloor.is(target) && face.getAxis() == Direction.Axis.Y
                && !ChargeEntity.floorHolds(level, pos, face, chargeKind(), at, 1)) {
            return "softwall_hole";
        }
        if (target.getBlock() instanceof BarricadeBlock && !ChargeEntity.boardBehind(level, face, chargeKind(), at)) {
            return "not_breakable";   // no board of the barricade behind it there: it would come straight off
        }
        if (!level.getEntitiesOfClass(ChargeEntity.class, new AABB(at, at).inflate(0.4), c -> c.face() == face).isEmpty()) {   // not one on a thin panel's other side
            return "occupied";
        }
        if (padded()) {   // no overlapping another breach charge on the face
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
    }

    /** 같은 종류의 폭약이 대기 중이면 추가 부착을 차단 */
    public InteractionResult startHold(Level level, Player player, InteractionHand hand, BlockHitResult hit) {
        if (detonated() && level instanceof ServerLevel sl
                && !ChargeEntity.waiting(sl, player.getUUID(), chargeKind()).isEmpty()) {
            return InteractionResult.FAIL;
        }
        String fail = type == Type.SHIELD ? shieldCheck(level, hit, player)
                : floorHeld() ? floorCheck(level, hit.getBlockPos(), hit.getDirection(), 1)
                : mirror() ? BlackMirror.check(level, player, hit) : type == Type.MINE ? eddCheck(level, player, hit) : chargeCheck(level, player, hit);
        if ((floorHeld() || type == Type.MINE) && com.portvalkyrie.m6s.rappel.Rappel.of(player) != null) {   // R6: no shields, traps or jammers from the rope
            fail = "not_on_rope";
        }
        if (fail == null && meshKit() && !roomFor(level, type, floorSpot(hit))) {     // not into a wall or onto a ledge too small for it
            fail = "no_room";
        }
        if (fail != null) {
            if (level instanceof ServerLevel sl) {
                tell(sl, player, "message.m6s.gadget." + fail, true);
            }
            return InteractionResult.FAIL;
        }
        player.startUsingItem(hand);
        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            if (type == Type.SHIELD) {        // pinned now, told to everyone who sees it (their units go exactly there)
                ShieldGeom.Pose pose = ShieldGeom.plan(hit, player.getYRot());
                SHIELD_AT.put(player.getUUID(), pose);
                com.portvalkyrie.m6s.net.M6SNet.sendAround(sp,
                        new com.portvalkyrie.m6s.net.ShieldMessages.Plan(sp.getId(), pose));
            }
            HOLDING.put(player.getUUID(), hold(sl, sp, hit));
            if (!ownSounds()) {     // (the pack, the station and the mirror: their own clips only, Cues.PACK_SET / KONA_SET / MIRROR_SET)
                sl.playSound(null, hit.getBlockPos(), floorHeld() ? SoundEvents.ARMOR_EQUIP_IRON : SoundEvents.ARMOR_EQUIP_LEATHER,
                        SoundSource.PLAYERS, 1f, 0.8f);
            }
            if (cued()) {
                cueStop(sp, true);   // never two of one player's at once
                int attempt = Cues.nextAttempt();
                CUE_ATTEMPT.put(sp.getUUID(), attempt);
                BlockPos at = floorHeld() ? hit.getBlockPos().above() : hit.getBlockPos();
                Vec3 from = meshKit() ? floorSpot(hit).add(0, 0.15, 0) : new Vec3(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5);
                if (type == Type.SHIELD && SHIELD_AT.get(sp.getUUID()) != null) {   // the shield: from where it will stand
                    from = SHIELD_AT.get(sp.getUUID()).world(0, 0.3, 0);
                }
                if (mirror()) {       // where it sounds from also says which two cells and which way (BlackMirror.cuePoint)
                    BlackMirror.Plan plan = BlackMirror.plan(sl, hit, null);
                    from = plan == null ? from : BlackMirror.cuePoint(plan);
                }
                com.portvalkyrie.m6s.net.M6SNet.sendAround(sp, com.portvalkyrie.m6s.net.CueMessage.start(sp.getId(), attempt,
                        cues(sl, hit.getBlockPos()), from.x, from.y, from.z));
            }
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return isHeld() ? holdTicks() : 0;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;   // the motion is KitClientExtensions'
    }

    /**
     * The gadget's hold on `hit`: the shield and the trap need the player within 3 and the spot still free; a charge, the same
     * face still aimed at and still able to take it. Otherwise it stops (the use too) with its message. Placeholder
     * sounds along the way: the trap and the jammer put down. A charge's (on the wall, unfolded, pressed, the corners)
     * and the shield's base meeting the floor (the selected set's Plant) are the user's clips, played by the clients
     * (Cues) and stopped there when the hold is cancelled.
     */
    private HoldJob<BlockHitResult> hold(ServerLevel sl, ServerPlayer player, BlockHitResult hit) {
        boolean shield = type == Type.SHIELD;
        return HoldJob.of(player, hit, holdTicks())
                .check(h -> !com.portvalkyrie.m6s.match.SiegeMode.gadgets(player) || !player.isAlive()
                        || com.portvalkyrie.m6s.rappel.Rappel.isBleeding(player) ? HoldJob.End.CANCELLED   // out of the mode, dead or down: stopped
                        : shield ? shieldHold(sl, player, h.done()) ? null : HoldJob.End.CANCELLED
                        : (floorHeld() ? player.position().distanceTo(Vec3.atCenterOf(hit.getBlockPos().above())) > 3
                        || floorCheck(sl, hit.getBlockPos(), hit.getDirection(), 1) != null
                        || meshKit() && !roomFor(sl, type, floorSpot(hit))
                        : !aimingAt(player, hit) || (mirror() ? BlackMirror.check(sl, player, hit) : type == Type.MINE ? eddCheck(sl, player, hit) : chargeCheck(sl, player, hit)) != null)
                        ? HoldJob.End.CANCELLED : null)
                .at(done -> {
                    // the shield: its folded foot on the floor at SHIELD_PLANT is the selected set's Plant, played by the clients
                    // (Cues.SHIELD). Nothing else sounds: no leg or leaf moves any more (the trapdoor stand-in for the
                    // legs kicking out went with them).
                    if (type == Type.MINE) {
                        var cue = switch (done) {
                            case 1 -> com.portvalkyrie.m6s.M6S.EDD_SEAT;
                            case 4 -> com.portvalkyrie.m6s.M6S.EDD_MOTOR;
                            case 15 -> com.portvalkyrie.m6s.M6S.EDD_SNAP;
                            default -> null;
                        };
                        if (cue != null) sl.playSound(null, hit.getBlockPos(), cue.get(), SoundSource.PLAYERS, 0.85f, 1f);
                    } else if (!shield && !isCharge() && !ownSounds() && holdTicks() - done == HOLD / 2) {
                        sl.playSound(null, hit.getBlockPos(), SoundEvents.WOOL_PLACE, SoundSource.PLAYERS, 1f, 0.7f);
                    }
                })
                .ended(e -> {
                    HOLDING.remove(player.getUUID());
                    SHIELD_AT.remove(player.getUUID());
                    cueStop(player, true);
                    player.stopUsingItem();
                    tell(sl, player, cancelled(), false);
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
            cueStop(player, true);
            tell(sl, player, cancelled(), false);
            return;
        }
        h.step(holdTicks() - remaining);
    }

    private static boolean aimingAt(ServerPlayer player, BlockHitResult held) {
        HitResult now = Breakables.underCovering(player.level(), player.pick(player.getBlockReach(), 1f, false));
        return now instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK
                && b.getBlockPos().equals(held.getBlockPos()) && b.getDirection() == held.getDirection();
    }

    /** The hold is done: the charge sits on the face (checked once more), one item used. */
    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && type == Type.SHIELD) {
            // the one moment it stands: where it was pinned (checked once more), every cell of it made, one kit used up
            BlockHitResult held = target(HOLDING.remove(player.getUUID()));
            ShieldGeom.Pose pose = SHIELD_AT.remove(player.getUUID());
            cueStop(player, false);
            if (held != null && pose != null && ShieldGeom.check(sl, pose, player) == null
                    && ShieldOwners.place(sl, pose, player.getUUID(), false) != 0 && !player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            return stack;
        }
        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && meshKit()) {
            // the one moment it is put down: the entity is made and the item used up here, once, by the server
            BlockHitResult held = target(HOLDING.remove(player.getUUID()));
            cueStop(player, false);
            if (held != null && floorCheck(sl, held.getBlockPos(), held.getDirection(), 1) == null && roomFor(sl, type, floorSpot(held))) {
                if (type == Type.ARMOR_PACK) {
                    ArmorPackEntity.place(sl, floorSpot(held), player);
                } else {
                    KonaEntity.place(sl, floorSpot(held), player, Kona.cooldown(stack));
                }
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
            }
            return stack;
        }
        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && mirror()) {
            // the one moment it is put in: the two wall cells become the mirror and one item is used up here, once, by the server
            BlockHitResult held = target(HOLDING.remove(player.getUUID()));
            cueStop(player, false);
            BlackMirror.Plan plan = held == null || BlackMirror.check(sl, player, held) != null ? null : BlackMirror.plan(sl, held, null);
            if (plan != null && BlackMirror.place(sl, plan, player) && !player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            return stack;
        }
        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && type == Type.MINE) {
            BlockHitResult held = target(HOLDING.remove(player.getUUID()));
            Edd.Spot spot = held == null ? null : Edd.forPlayer(sl, player, held, new String[1]);
            if (spot != null) {
                ProximityMineEntity.place(sl, spot, player);
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
            }
            return stack;
        }
        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && type == Type.TRAP) {
            BlockHitResult held = target(HOLDING.remove(player.getUUID()));
            if (held != null && floorCheck(sl, held.getBlockPos(), held.getDirection(), 1) == null
                    && Trap.place(sl, held.getBlockPos(), held.getLocation(), player) && !player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            return stack;
        }
        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && type == Type.JAMMER) {
            BlockHitResult held = target(HOLDING.remove(player.getUUID()));
            if (held != null && floorCheck(sl, held.getBlockPos(), held.getDirection(), 1) == null) {
                JammerEntity.place(sl, new Vec3(held.getLocation().x, held.getBlockPos().getY() + 1, held.getLocation().z), player);
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
            }
            return stack;
        }
        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player && isCharge()) {
            BlockHitResult held = target(HOLDING.remove(player.getUUID()));
            cueStop(player, false);
            if (held != null && ChargeEntity.waiting(sl, player.getUUID(), chargeKind()).isEmpty()
                    && chargeCheck(sl, player, held) == null) {
                ChargeEntity.place(sl, held.getBlockPos(), held.getDirection(), chargeKind(), player, held.getLocation());   // centred where aimed
                if (ChargeEntity.waiting(sl, player.getUUID(), chargeKind()).size() == 1) {   // the item is the detonator now
                    tell(sl, player, "message.m6s.gadget.detonator", false);
                }
            }
        }
        return stack;
    }

    private static BlockHitResult target(HoldJob<BlockHitResult> h) {
        return h == null ? null : h.target;
    }

    /** Let go too early: nothing placed. */
    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        if (level instanceof ServerLevel sl && entity instanceof ServerPlayer player) {
            drop(sl, player);
        }
    }

    /** 놓지 않고 슬롯만 바꿔도 설치를 취소함 (끝난 설치는 HOLDING이 이미 비어 있음) */
    @Override
    public void onStopUsing(ItemStack stack, LivingEntity entity, int count) {
        if (entity instanceof ServerPlayer player && count > 0) {
            drop(player.serverLevel(), player);
        }
    }

    private void drop(ServerLevel sl, ServerPlayer player) {
        if (HOLDING.remove(player.getUUID()) != null) {
            SHIELD_AT.remove(player.getUUID());
            cueStop(player, true);
            tell(sl, player, cancelled(), false);
        }
    }

    /** 나간 사람의 설치 기록 비움 */
    static void forget(UUID id) {
        HOLDING.remove(id);
        CUE_ATTEMPT.remove(id);
        SHIELD_AT.remove(id);
    }

    static void clearAll() {
        HOLDING.clear();
        CUE_ATTEMPT.clear();
        SHIELD_AT.clear();
    }

    /**
     * The shield's hold, each tick: the placer within 3 of where it will stand, and every 4 ticks (and on the last) the
     * whole check again (someone walked into it, a door shut on it): siege/ShieldGeom.
     */
    private static boolean shieldHold(ServerLevel level, ServerPlayer player, int done) {
        ShieldGeom.Pose pose = SHIELD_AT.get(player.getUUID());
        if (pose == null || player.position().distanceTo(pose.origin()) > 3) {
            return false;
        }
        return done % 4 != 0 || ShieldGeom.check(level, pose, player) == null;
    }
}
