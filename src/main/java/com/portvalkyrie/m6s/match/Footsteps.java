package com.portvalkyrie.m6s.match;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.rappel.Rappel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.PlayLevelSoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Footsteps as tactical information, R6 and Tarkov style. The server's step sound for a player (the one every other
 * client gets) is swapped for our own by surface and how loud the gait is (walking 1, crouching or the slow walk 0.7, sprinting 1.2): an ordinary sound at their feet, so Sound Physics Remastered gives it its reverb
 * and wall occlusion. One sound, never both. The mover's own step is their client's (LocalPlayer.playSound, Forge's
 * AtEntity event): the same sound in its place. With something on the chest, walking and sprinting also rustle the
 * kit (shorter reach), and a drop of 1.5 blocks or more lands with a thud. The recordings are Kenney's CC0 packs
 * (tools/make_step_sounds.py).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Footsteps {
    public enum Gait {
        SPRINT("sprint", 20, 1.2f), WALK("walk", 16, 1f), CROUCH("crouch", 6, 0.7f);

        final String id;
        /** the sound event's own reach (sounds.json) */
        final float range;
        /** 보통 걸음을 1로 본 크기. 앉기와 느리게 걷기는 겹쳐도 0.7 한 번만 */
        final float loud;

        Gait(String id, float range, float loud) {
            this.id = id;
            this.range = range;
            this.loud = loud;
        }

        static Gait of(Player p) {
            return p.isCrouching() || p.isShiftKeyDown() || slow(p) ? CROUCH : p.isSprinting() ? SPRINT : WALK;
        }
    }

    /** 보통 걸음과 장비 소리의 크기, 장비 소리가 날 확률 */
    private static final float STEP = 0.55f, GEAR = 0.22f, GEAR_CHANCE = 0.5f;
    /** 서버: 느리게 걷는 중인 사람 (net/SlowWalkMessage) */
    private static final Set<UUID> SLOW = ConcurrentHashMap.newKeySet();
    /** 앉아 걸은 거리와 지난 위치 (양쪽에서 따로 셈) */
    private static final Map<Player, double[]> CROUCHED = new WeakHashMap<>(), CROUCHED_CLIENT = new WeakHashMap<>();

    /** 서버: 느리게 걷기를 시작했거나 끝냄 */
    public static void slow(ServerPlayer p, boolean on) {
        if (on) {
            SLOW.add(p.getUUID());
        } else {
            SLOW.remove(p.getUUID());
        }
    }

    private static boolean slow(Player p) {
        return p.level().isClientSide ? p.isLocalPlayer() && Client.slow(p) : SLOW.contains(p.getUUID()) && SiegeMode.on(p);
    }

    private static final class Client {
        static boolean slow(Player p) {
            return p instanceof net.minecraft.client.player.LocalPlayer me && com.portvalkyrie.m6s.client.GadgetKeyClient.slow(me);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SLOW.remove(event.getEntity().getUUID());
    }

    /** 앉아서 걸으면 바닐라가 발소리를 내지 않으므로 같은 걸음 간격으로 직접 냄 */
    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        Player p = event.player;
        if (event.phase != TickEvent.Phase.END || p.level().isClientSide && !p.isLocalPlayer()) {
            return;
        }
        Map<Player, double[]> all = p.level().isClientSide ? CROUCHED_CLIENT : CROUCHED;
        if (!p.isShiftKeyDown() || p.isSpectator() || p.getAbilities().flying || p.isPassenger() || Rappel.of(p) != null
                || !p.onGround() && p.level().noCollision(p, p.getBoundingBox().move(0, -0.06, 0))) {     // 서버의 onGround는 틱 끝에 꺼져 있을 수 있음
            all.remove(p);
            return;
        }
        double[] a = all.get(p);
        if (a == null) {
            all.put(p, new double[]{p.getX(), p.getZ(), 0});
            return;
        }
        double go = Math.hypot(p.getX() - a[0], p.getZ() - a[1]);
        a[0] = p.getX();
        a[1] = p.getZ();
        if (go > 1) {                    // 순간 이동은 걸음이 아님
            return;
        }
        a[2] += go * 0.6;
        if (a[2] < 1) {
            return;
        }
        a[2] -= 1;
        BlockPos on = p.getOnPos();
        BlockState state = p.level().getBlockState(on);
        if (state.isAir() || p.isInWater()) {
            return;
        }
        BlockState over = p.level().getBlockState(on.above());
        SoundType type = over.is(BlockTags.INSIDE_STEP_SOUND_BLOCKS) || over.is(BlockTags.COMBINATION_STEP_SOUND_BLOCKS)
                ? over.getSoundType(p.level(), on.above(), p) : state.getSoundType(p.level(), on, p);
        String surface = stepSurface(type.getStepSound().getLocation());
        step(p.level(), p, surface == null ? "stone" : surface);
    }

    /** 걸음 하나: 서버는 다른 사람들에게, 클라이언트는 자기 것만 */
    private static void step(Level level, Player p, String surface) {
        Gait g = Gait.of(p);
        SoundEvent s = sound(surface);
        if (level.isClientSide) {
            level.playLocalSound(p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, STEP * g.loud * OWN, pitch(level), false);
        } else {
            level.playSound(p, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, STEP * g.loud, pitch(level));
        }
        gear(level, p, g);
    }

    /** 걸음새와 상관없이 같은 소리와 거리(16칸)를 쓰고 크기만 바꿈. 거리까지 다르면 정한 비율보다 더 차이 남 */
    private static SoundEvent sound(String surface) {
        return M6S.STEPS.get("step_" + surface + "_walk").get();
    }

    /** one's own steps against what the others hear right beside them */
    private static final float OWN = 0.8f;
    /** the kit's rustle reaches 12 (sprinting) and 8 (walking), a landing 20; a landing is a drop of 1.5 or more */
    private static final float GEAR_SPRINT = 12, GEAR_WALK = 8, LAND = 20, LAND_FROM = 1.5f;

    private static final String[] SURFACES = {"wood", "metal", "carpet", "stone", "glass", "grass"};
    private static final Set<String> WOOD = Set.of("wood", "bamboo_wood", "cherry_wood", "nether_wood", "bamboo_wood_hanging_sign",
            "nether_wood_hanging_sign", "hanging_sign", "ladder", "scaffolding", "bamboo");
    private static final Set<String> METAL = Set.of("metal", "netherite_block", "copper", "chain", "anvil", "lantern");
    private static final Set<String> CARPET = Set.of("wool", "moss_carpet");
    private static final Set<String> SOFT = Set.of("grass", "gravel", "sand", "suspicious_sand", "suspicious_gravel", "rooted_dirt", "moss", "snow",
            "mud", "soul_sand", "soul_soil", "nylium", "vine", "azalea", "azalea_leaves", "cherry_leaves", "wart_block", "nether_sprouts", "roots",
            "fungus", "stem", "powder_snow");

    private Footsteps() {
    }

    /** each surface and gait's sound event, the kit's rustles and the landing, by name */
    public static Map<String, RegistryObject<SoundEvent>> register(DeferredRegister<SoundEvent> sounds) {
        Map<String, RegistryObject<SoundEvent>> out = new HashMap<>();
        for (String s : SURFACES) {
            for (Gait g : Gait.values()) {
                String name = "step_" + s + "_" + g.id;
                out.put(name, sounds.register(name, () -> SoundEvent.createFixedRangeEvent(new ResourceLocation(M6S.MODID, name), g.range)));
            }
        }
        for (Map.Entry<String, Float> e : Map.of("gear_sprint", GEAR_SPRINT, "gear_walk", GEAR_WALK, "land", LAND).entrySet()) {
            String name = e.getKey();
            float range = e.getValue();
            out.put(name, sounds.register(name, () -> SoundEvent.createFixedRangeEvent(new ResourceLocation(M6S.MODID, name), range)));
        }
        return out;
    }

    private static String surface(String type) {
        return WOOD.contains(type) ? "wood" : METAL.contains(type) ? "metal" : CARPET.contains(type) ? "carpet"
                : "glass".equals(type) ? "glass" : SOFT.contains(type) ? "grass" : "stone";
    }

    /** the surface of a block's step sound (block.TYPE.step), or null if it is not one */
    private static String stepSurface(ResourceLocation id) {
        String path = id.getPath();
        if (!"minecraft".equals(id.getNamespace()) || !path.startsWith("block.") || !path.endsWith(".step")) {
            return null;
        }
        return surface(path.substring("block.".length(), path.length() - ".step".length()));
    }

    private static float pitch(Level level) {
        return 0.95f + level.random.nextFloat() * 0.1f;
    }

    /** the kit moving with a step: for the others from the server, the mover's own from their client */
    private static void gear(Level level, Player p, Gait g) {
        if (level.random.nextFloat() >= GEAR_CHANCE || p.getItemBySlot(EquipmentSlot.CHEST).isEmpty()) {
            return;
        }
        SoundEvent s = M6S.STEPS.get("gear_walk").get();
        if (level.isClientSide) {
            level.playLocalSound(p.getX(), p.getY() + 0.9, p.getZ(), s, SoundSource.PLAYERS, GEAR * g.loud * OWN, pitch(level), false);
        } else {
            level.playSound(p, p.getX(), p.getY() + 0.9, p.getZ(), s, SoundSource.PLAYERS, GEAR * g.loud, pitch(level));
        }
    }

    /** a player's step on the server (in the players' category, right at a player) goes out to the others as ours */
    @SubscribeEvent
    public static void onSound(PlayLevelSoundEvent.AtPosition event) {
        Level level = event.getLevel();
        if (level.isClientSide || event.getSource() != SoundSource.PLAYERS || event.getSound() == null) {
            return;
        }
        String surface = stepSurface(event.getSound().value().getLocation());
        if (surface == null) {
            return;
        }
        Vec3 at = event.getPosition();
        for (Player p : level.players()) {
            if (p.position().distanceToSqr(at) < 1e-4) {
                event.setSound(null);
                // 레펠 중 벽을 딛는 소리는 따로 냄
                if (Rappel.of(p) != null) {
                    return;
                }
                step(level, p, surface);
                return;
            }
        }
    }

    /** the mover's own step, on their client: the same recording in vanilla's place */
    @SubscribeEvent
    public static void onOwnSound(PlayLevelSoundEvent.AtEntity event) {
        Level level = event.getLevel();
        if (!level.isClientSide || !(event.getEntity() instanceof Player p) || event.getSound() == null) {
            return;
        }
        String surface = stepSurface(event.getSound().value().getLocation());
        if (surface == null) {
            return;
        }
        if (Rappel.of(p) != null) {
            event.setSound(null);
            return;
        }
        Gait g = Gait.of(p);
        event.setSound(M6S.STEPS.get("step_" + surface + "_walk").getHolder().orElseThrow());
        event.setNewVolume(STEP * g.loud * OWN);
        event.setNewPitch(pitch(level));
        gear(level, p, g);
    }

    /** coming down from 1.5 blocks or more: a thud and the floor's step, louder the further the drop */
    @SubscribeEvent
    public static void onFall(LivingFallEvent event) {
        if (!(event.getEntity() instanceof Player p) || event.getDistance() < LAND_FROM || p.isSpectator()) {
            return;
        }
        Level level = p.level();
        String surface = stepSurface(p.getBlockStateOn().getSoundType(level, p.getOnPos(), p).getStepSound().getLocation());
        float v = Mth.clamp(0.45f + (event.getDistance() - LAND_FROM) * 0.15f, 0.45f, 1f);
        SoundEvent thud = M6S.STEPS.get("land").get();
        SoundEvent step = M6S.STEPS.get("step_" + (surface == null ? "stone" : surface) + "_sprint").get();
        if (level.isClientSide) {
            level.playLocalSound(p.getX(), p.getY(), p.getZ(), thud, SoundSource.PLAYERS, v * OWN, pitch(level), false);
            level.playLocalSound(p.getX(), p.getY(), p.getZ(), step, SoundSource.PLAYERS, v * OWN, pitch(level) * 0.9f, false);
        } else {
            level.playSound(p, p.getX(), p.getY(), p.getZ(), thud, SoundSource.PLAYERS, v, pitch(level));
            level.playSound(p, p.getX(), p.getY(), p.getZ(), step, SoundSource.PLAYERS, v, pitch(level) * 0.9f);
        }
    }
}
