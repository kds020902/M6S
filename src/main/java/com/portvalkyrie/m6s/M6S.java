package com.portvalkyrie.m6s;

import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.siege.HostageEntity;
import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.IForgeRegistry;
import net.minecraftforge.registries.MissingMappingsEvent;
import net.minecraftforge.registries.RegistryObject;

/**
 * M6S: the Port Valkyrie modpack's R6-style hostage mode. Breakable walls and floors, breaching gadgets,
 * barricades, deployable shields, proximity mines and a hostage that attackers carry out. It used to live in
 * the tagilla mod; worlds saved then still name these blocks tagilla:*, which {@link #remapOld} moves over.
 */
@Mod(M6S.MODID)
public class M6S {
    public static final String MODID = "m6s";
    /** the mod that held these registry entries before M6S */
    private static final String OLD = "tagilla";

    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MODID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, MODID);
    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, MODID);
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);
    /** other players' steps by surface and gait (match/Footsteps) */
    public static final java.util.Map<String, RegistryObject<SoundEvent>> STEPS = com.portvalkyrie.m6s.match.Footsteps.register(SOUNDS);

    /** everything of the mod in its own creative tab (and in no vanilla one), in Siege.creativeOrder() */
    public static final RegistryObject<CreativeModeTab> TAB = TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.m6s.main"))
            .icon(() -> new ItemStack(Siege.BREACH_CHARGE.get()))
            .displayItems((params, out) -> Siege.creativeOrder().forEach(i -> {
                out.accept(i.get());
                if (i == Siege.TRAP && !Siege.gasGrenade().isEmpty()) {      // the defenders' last gadget
                    out.accept(Siege.gasGrenade());
                }
            }))
            .build());

    public static final RegistryObject<SoundEvent> BARRICADE_HIT = sound("barricade_hit");
    public static final RegistryObject<SoundEvent> BARRICADE_BREAK = sound("barricade_break");
    public static final RegistryObject<SoundEvent> HARD_BREACH = sound("hard_breach");
    public static final RegistryObject<SoundEvent> DRONE_WHIRR = sound("drone_whirr");
    public static final RegistryObject<SoundEvent> WIRE_GRIP = sound("wire_grip");
    public static final RegistryObject<SoundEvent> WIRE_PULL = sound("wire_pull");
    public static final RegistryObject<SoundEvent> WIRE_OPEN = sound("wire_open");
    public static final RegistryObject<SoundEvent> WIRE_TAKE = sound("wire_take");
    public static final RegistryObject<SoundEvent> WIRE_REEL = sound("wire_reel");
    public static final RegistryObject<SoundEvent> EDD_SEAT = sound("edd_seat");
    public static final RegistryObject<SoundEvent> EDD_MOTOR = sound("edd_motor");
    public static final RegistryObject<SoundEvent> EDD_SNAP = sound("edd_snap");
    public static final RegistryObject<SoundEvent> RAPPEL_HOOK = sound("rappel_hook");
    public static final RegistryObject<SoundEvent> RAPPEL_STEP = sound("rappel_step");
    public static final RegistryObject<SoundEvent> RAPPEL_MOVE = sound("rappel_move");
    public static final RegistryObject<SoundEvent> RAPPEL_ENTRY = sound("rappel_entry");
    public static final RegistryObject<SoundEvent> BREACH_BLAST = sound("breach_blast");
    /** the breaching hammer: placeholders (vanilla files, sounds.json) until the user's clips */
    public static final RegistryObject<SoundEvent> SLEDGE_SWING = sound("sledge_swing");
    public static final RegistryObject<SoundEvent> SLEDGE_HIT = sound("sledge_hit");
    public static final RegistryObject<SoundEvent> SLEDGE_CLANG = sound("sledge_clang");
    /** the hammer on a body (CC0, tools/make_sledge_sounds.py) */
    public static final RegistryObject<SoundEvent> SLEDGE_BODY = sound("sledge_body");
    /** the signal disruptor: its hum (a loop of the user's clip, client/JamClient); switched on and off are placeholders still */
    public static final RegistryObject<SoundEvent> JAMMER_HUM = sound("jammer_hum");
    public static final RegistryObject<SoundEvent> JAMMER_ON = sound("jammer_on");
    public static final RegistryObject<SoundEvent> JAMMER_OFF = sound("jammer_off");
    /** the drone's hop and a gadget refused, from the CC0 clips in ref/ (tools/make_gadget_sounds.py) */
    public static final RegistryObject<SoundEvent> DRONE_JUMP = sound("drone_jump");
    public static final RegistryObject<SoundEvent> GADGET_DENY = sound("gadget_deny");
    /**
     * Cut from the siege clips the user reviewed (tools/make_siege_sounds.py has the cut table). A deploy's or an
     * install's pieces are played by each client in a bundle per player and attempt (siege/Cues, client/SoundCues).
     */
    public static final RegistryObject<SoundEvent> REINFORCE_CONTACT = sound("reinforce_contact");
    public static final RegistryObject<SoundEvent> REINFORCE_RISE = sound("reinforce_rise");
    public static final RegistryObject<SoundEvent> REINFORCE_LOCK = sound("reinforce_lock");
    public static final RegistryObject<SoundEvent> BARRICADE_SLAP = sound("barricade_slap");
    public static final RegistryObject<SoundEvent> BARRICADE_UNFOLD = sound("barricade_unfold");
    public static final RegistryObject<SoundEvent> BARRICADE_SHOT1 = sound("barricade_shot1");
    public static final RegistryObject<SoundEvent> BARRICADE_SHOT2 = sound("barricade_shot2");
    public static final RegistryObject<SoundEvent> BARRICADE_KNOCK = sound("barricade_knock");
    /** the hard breach stuck on the wall, then pressed home: the user's own two clips (2026-11-15) */
    public static final RegistryObject<SoundEvent> HARD_INSTALL_CONTACT = sound("hard_install_contact");
    public static final RegistryObject<SoundEvent> HARD_INSTALL_SET = sound("hard_install_set");
    /** a click of the older install clip: only the cluster charge's drill ratchet now (ChargeEntity.drilling) */
    public static final RegistryObject<SoundEvent> HARD_INSTALL_CORNER1 = sound("hard_install_corner1");
    public static final RegistryObject<SoundEvent> HARD_INSTALL_CORNER2 = sound("hard_install_corner2");
    public static final RegistryObject<SoundEvent> HARD_INSTALL_CORNER3 = sound("hard_install_corner3");
    public static final RegistryObject<SoundEvent> HARD_INSTALL_CORNER4 = sound("hard_install_corner4");
    public static final RegistryObject<SoundEvent> BREACH_INSTALL = sound("breach_install");
    public static final RegistryObject<SoundEvent> BREACH_PRESS = sound("breach_press");
    public static final RegistryObject<SoundEvent> BREACH_TRIGGER = sound("breach_trigger");
    public static final RegistryObject<SoundEvent> CLUSTER_STICK = sound("cluster_stick");
    public static final RegistryObject<SoundEvent> CLUSTER_ARM = sound("cluster_arm");
    public static final RegistryObject<SoundEvent> CLUSTER_LAUNCH = sound("cluster_launch");
    public static final RegistryObject<SoundEvent> CLUSTER_BOMBLET = sound("cluster_bomblet");
    public static final RegistryObject<SoundEvent> DRONE_THROW = sound("drone_throw");
    public static final RegistryObject<SoundEvent> DRONE_LAND = sound("drone_land");
    /** what a jammed drone's screen sounds like, to whoever is looking through it (a loop, client/JamClient) */
    public static final RegistryObject<SoundEvent> DRONE_JAMMED = sound("drone_jammed");
    /** the hostage mode's C4 going off (superbwarfare's; siege/C4Compat) */
    public static final RegistryObject<SoundEvent> C4_BLAST = sound("c4_blast");
    /** a gadget taken in hand (siege/GadgetDraw) and a hostage mode C4 standing by (a loop, client/C4IdleClient): the user's clips */
    public static final RegistryObject<SoundEvent> GADGET_DRAW = sound("gadget_draw");
    public static final RegistryObject<SoundEvent> C4_IDLE = sound("c4_idle");
    /**
     * The user's selected 17-gadget set (2026-11-16; tools/make_sound17.py converts it and writes these events and
     * tools/sound17_manifest.json: every file's source, original event and hash). An event with several files is the
     * random variations of one condition; a layer is two events played together; a switch is two events picked by
     * the condition in code. Nothing here is cut, mixed or synthesised.
     */
    public static final RegistryObject<SoundEvent> S17_HARD_TRIGGER = sound("s17_hard_trigger");
    public static final RegistryObject<SoundEvent> S17_HARD_BURN = sound("s17_hard_burn");
    public static final RegistryObject<SoundEvent> S17_HARD_EXPLO = sound("s17_hard_explo");
    public static final RegistryObject<SoundEvent> S17_BREACH_EQUIP = sound("s17_breach_equip");
    public static final RegistryObject<SoundEvent> S17_BREACH_DEPLOYED = sound("s17_breach_deployed");
    public static final RegistryObject<SoundEvent> S17_BREACH_EXPLO_TAIL = sound("s17_breach_explo_tail");
    public static final RegistryObject<SoundEvent> S17_CLUSTER_SET = sound("s17_cluster_set");
    public static final RegistryObject<SoundEvent> S17_CLUSTER_ACTIVATION = sound("s17_cluster_activation");
    public static final RegistryObject<SoundEvent> S17_CLUSTER_LAUNCH = sound("s17_cluster_launch");
    public static final RegistryObject<SoundEvent> S17_CLUSTER_FUSE = sound("s17_cluster_fuse");
    public static final RegistryObject<SoundEvent> S17_CLUSTER_EXPLO = sound("s17_cluster_explo");
    public static final RegistryObject<SoundEvent> S17_CLUSTER_EXPLO_TAIL = sound("s17_cluster_explo_tail");
    public static final RegistryObject<SoundEvent> S17_DRONE_EQUIP = sound("s17_drone_equip");
    public static final RegistryObject<SoundEvent> S17_DRONE_THROW = sound("s17_drone_throw");
    public static final RegistryObject<SoundEvent> S17_DRONE_IMPACT_LOW_A = sound("s17_drone_impact_low_a");
    public static final RegistryObject<SoundEvent> S17_DRONE_IMPACT_LOW_B = sound("s17_drone_impact_low_b");
    public static final RegistryObject<SoundEvent> S17_DRONE_IMPACT_HIGH_A = sound("s17_drone_impact_high_a");
    public static final RegistryObject<SoundEvent> S17_DRONE_IMPACT_HIGH_B = sound("s17_drone_impact_high_b");
    public static final RegistryObject<SoundEvent> S17_DRONE_LAND_LOW_A = sound("s17_drone_land_low_a");
    public static final RegistryObject<SoundEvent> S17_DRONE_LAND_LOW_B = sound("s17_drone_land_low_b");
    public static final RegistryObject<SoundEvent> S17_DRONE_LAND_HIGH_A = sound("s17_drone_land_high_a");
    public static final RegistryObject<SoundEvent> S17_DRONE_LAND_HIGH_B = sound("s17_drone_land_high_b");
    public static final RegistryObject<SoundEvent> S17_DRONE_ENGINE_SLOW = sound("s17_drone_engine_slow");
    public static final RegistryObject<SoundEvent> S17_DRONE_ENGINE_FAST = sound("s17_drone_engine_fast");
    public static final RegistryObject<SoundEvent> S17_DRONE_TURN_A = sound("s17_drone_turn_a");
    public static final RegistryObject<SoundEvent> S17_DRONE_TURN_B = sound("s17_drone_turn_b");
    public static final RegistryObject<SoundEvent> S17_DRONE_DEACTIVATE = sound("s17_drone_deactivate");
    public static final RegistryObject<SoundEvent> S17_GAS_STICK = sound("s17_gas_stick");
    public static final RegistryObject<SoundEvent> S17_GAS_EXPLO = sound("s17_gas_explo");
    public static final RegistryObject<SoundEvent> S17_GAS_LOOP = sound("s17_gas_loop");
    /** ToxicSmoke_Trigger (the selected set's, stored until 2026-11-26): the thrower's press that sets a waiting canister off (GasCanisterEntity.detonate) */
    public static final RegistryObject<SoundEvent> S17_GAS_TRIGGER = sound("s17_gas_trigger");
    public static final RegistryObject<SoundEvent> S17_JAMMER_DISARM = sound("s17_jammer_disarm");
    public static final RegistryObject<SoundEvent> S17_SHIELD_EQUIP = sound("s17_shield_equip");
    public static final RegistryObject<SoundEvent> S17_SHIELD_SET = sound("s17_shield_set");
    public static final RegistryObject<SoundEvent> S17_SHIELD_SET_WOOD = sound("s17_shield_set_wood");
    public static final RegistryObject<SoundEvent> S17_SHIELD_EXPAND = sound("s17_shield_expand");
    public static final RegistryObject<SoundEvent> S17_SHIELD_PICKUP = sound("s17_shield_pickup");
    /** DeployableShield_Unequip (random of 2, the selected set's; wired 2026-11-16): the carried shield put away (GadgetDraw) */
    public static final RegistryObject<SoundEvent> S17_SHIELD_UNEQUIP = sound("s17_shield_unequip");
    public static final RegistryObject<SoundEvent> S17_SHIELD_DESTROYED = sound("s17_shield_destroyed");
    public static final RegistryObject<SoundEvent> S17_SLEDGE_DRAW = sound("s17_sledge_draw");
    public static final RegistryObject<SoundEvent> S17_SLEDGE_WOOD_FLOOR = sound("s17_sledge_wood_floor");
    public static final RegistryObject<SoundEvent> S17_SLEDGE_DRYWALL = sound("s17_sledge_drywall");
    public static final RegistryObject<SoundEvent> S17_SLEDGE_METAL = sound("s17_sledge_metal");
    public static final RegistryObject<SoundEvent> S17_SLEDGE_HARD_WALL = sound("s17_sledge_hard_wall");
    /** Rook's armour pack and Thunderbird's Kona station (2026-11-16): the selected set's clips of those two, nothing else */
    public static final RegistryObject<SoundEvent> S17_PACK_EQUIP = sound("s17_pack_equip");
    public static final RegistryObject<SoundEvent> S17_PACK_SET = sound("s17_pack_set");
    public static final RegistryObject<SoundEvent> S17_PACK_ENTRY = sound("s17_pack_entry");
    public static final RegistryObject<SoundEvent> S17_PACK_INTERACT = sound("s17_pack_interact");
    public static final RegistryObject<SoundEvent> S17_PACK_EXIT = sound("s17_pack_exit");
    public static final RegistryObject<SoundEvent> S17_KONA_EQUIP = sound("s17_kona_equip");
    public static final RegistryObject<SoundEvent> S17_KONA_DEPLOY = sound("s17_kona_deploy");
    public static final RegistryObject<SoundEvent> S17_KONA_PICKUP = sound("s17_kona_pickup");
    public static final RegistryObject<SoundEvent> S17_KONA_ACTIVATED = sound("s17_kona_activated");
    public static final RegistryObject<SoundEvent> S17_KONA_ACTIVATION = sound("s17_kona_activation");
    public static final RegistryObject<SoundEvent> S17_KONA_DEACTIVATE = sound("s17_kona_deactivate");
    public static final RegistryObject<SoundEvent> S17_KONA_DESTRUCTION = sound("s17_kona_destruction");

    /**
     * Mira's Black Mirror (2026-11-16): the selected set's clips of it. Plant and Destruction are each two layers the
     * original plays together (two actions of one event). Its two Deployed events are the canister going off
     * (2026-11-16, siege/BlackMirror.requestEject / popDue): Deployed_Piston one sound (EJECT_PISTON) as the pressure
     * goes; Deployed_Explosion, at the glass's pop, its four actions as four layers played together: two single sounds
     * (EJECT_A, EJECT_B) and two random containers (EJECT_C of four, EJECT_D of five). Never one random bag of eleven,
     * never all eleven in a row (tools/make_sound17.py, the bank's action -> container -> sound paths).
     */
    public static final RegistryObject<SoundEvent> S17_MIRROR_EQUIP = sound("s17_mirror_equip");
    public static final RegistryObject<SoundEvent> S17_MIRROR_SET_A = sound("s17_mirror_set_a");
    public static final RegistryObject<SoundEvent> S17_MIRROR_SET_B = sound("s17_mirror_set_b");
    public static final RegistryObject<SoundEvent> S17_MIRROR_BREAK = sound("s17_mirror_break");
    public static final RegistryObject<SoundEvent> S17_MIRROR_DESTRUCTION_A = sound("s17_mirror_destruction_a");
    public static final RegistryObject<SoundEvent> S17_MIRROR_DESTRUCTION_B = sound("s17_mirror_destruction_b");
    public static final RegistryObject<SoundEvent> S17_MIRROR_EJECT_PISTON = sound("s17_mirror_eject_piston");
    public static final RegistryObject<SoundEvent> S17_MIRROR_EJECT_A = sound("s17_mirror_eject_a");
    public static final RegistryObject<SoundEvent> S17_MIRROR_EJECT_B = sound("s17_mirror_eject_b");
    public static final RegistryObject<SoundEvent> S17_MIRROR_EJECT_C = sound("s17_mirror_eject_c");
    public static final RegistryObject<SoundEvent> S17_MIRROR_EJECT_D = sound("s17_mirror_eject_d");
    /**
     * Finka's Adrenal Surge (2026-11-16, siege/AdrenalSurge): the set's three clips of it. Start once at the presser when
     * the server accepts the press; Loop_Intro then Loop_Main on each player given it (client/AbilityClient). Its Stop
     * event is no clip: it is the loop's stop.
     */
    public static final RegistryObject<SoundEvent> S17_ADRENAL_START = sound("s17_adrenal_start");
    public static final RegistryObject<SoundEvent> S17_ADRENAL_LOOP_INTRO = sound("s17_adrenal_loop_intro");
    public static final RegistryObject<SoundEvent> S17_ADRENAL_LOOP_MAIN = sound("s17_adrenal_loop_main");
    /**
     * Ash's breaching round (2026-11-25, siege/AshRounds; the other tool's extraction, converted by tools/make_ash_sounds.py
     * and nothing else; the roles are the user's decisions of that day). Only a MARKED launcher's shots, reloads and rounds:
     * <ul>
     *   <li>FIRE, the weapon bank's two shot events: 698697417 (mono, its mixers carry two attenuations and aux sends: the
     *   positional shot) for everyone else at the shooter, 2630616041 (3 channels, no attenuation anywhere up its mixers:
     *   the shooter's own) for the shooter alone. Each a whole shot from its first sample, so never both for one listener;</li>
     *   <li>RELOAD (1922142754), once a reload, on the reloading player, stopped if the reload is broken off;</li>
     *   <li>CONTACT (event 1860451557): ONE of its twelve clips, the four material groups pooled (the user: no switch by
     *   material), as the round sticks;</li>
     *   <li>EXPLO (Play_S_G_BonfireLauncher_Explo): three layers played together at the breach, one of L1's three, one of
     *   L2's three, one of the shared tail's four. Never one bag of ten.</li>
     * </ul>
     * The server's sound packets carry the seed, so every client plays the same variation. The gun pack's own shot and
     * reload sounds are kept off for a marked launcher only (mixin/AshGunSoundMixin, mixin/AshGunSoundSendMixin). The
     * four Shells clips are stored and unregistered (s17_store/candidate/ash): when a shell is heard is not decided.
     */
    public static final RegistryObject<SoundEvent> S17_ASH_FIRE = sound("s17_ash_fire");
    public static final RegistryObject<SoundEvent> S17_ASH_FIRE_OWN = sound("s17_ash_fire_own");
    public static final RegistryObject<SoundEvent> S17_ASH_RELOAD = sound("s17_ash_reload");
    public static final RegistryObject<SoundEvent> S17_ASH_CONTACT = sound("s17_ash_contact");
    public static final RegistryObject<SoundEvent> S17_ASH_EXPLO_L1 = sound("s17_ash_explo_l1");
    public static final RegistryObject<SoundEvent> S17_ASH_EXPLO_L2 = sound("s17_ash_explo_l2");
    public static final RegistryObject<SoundEvent> S17_ASH_EXPLO_TAIL = sound("s17_ash_explo_tail");

    public static final RegistryObject<SoundEvent> SHOCK_DRAW = sound("shock_draw");
    public static final RegistryObject<SoundEvent> SHOCK_JUMP = sound("shock_jump");
    public static final RegistryObject<SoundEvent> FLARE_FIRE = sound("flare_fire");
    public static final RegistryObject<SoundEvent> TOWER_OPEN = sound("tower_open");
    private static RegistryObject<SoundEvent> sound(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(MODID, name)));
    }

    public M6S() {
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        Siege.init(bus);
        ENTITIES.register(bus);
        ITEMS.register(bus);
        SOUNDS.register(bus);
        TABS.register(bus);
        bus.addListener(this::attributes);
        bus.addListener(this::setup);
        MinecraftForge.EVENT_BUS.addListener(M6S::remapOld);
        // the arm width (client/ArmThin): M6S's own client file, read on clients only
        net.minecraftforge.fml.ModLoadingContext.get().registerConfig(net.minecraftforge.fml.config.ModConfig.Type.CLIENT,
                M6SClientConfig.SPEC, "m6s-client.toml");
    }

    private void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(M6SNet::register);
    }

    private void attributes(EntityAttributeCreationEvent event) {
        event.put(Siege.HOSTAGE.get(), HostageEntity.createAttributes().build());
        event.put(Siege.DRONE.get(), com.portvalkyrie.m6s.drone.DroneEntity.createAttributes().build());
    }

    /** tagilla:drywall_white and the rest, saved before the split, load as m6s:drywall_white. */
    private static void remapOld(MissingMappingsEvent event) {
        remap(event, ForgeRegistries.Keys.BLOCKS, ForgeRegistries.BLOCKS);
        remap(event, ForgeRegistries.Keys.ITEMS, ForgeRegistries.ITEMS);
        remap(event, ForgeRegistries.Keys.ENTITY_TYPES, ForgeRegistries.ENTITY_TYPES);
    }

    private static <T> void remap(MissingMappingsEvent event, ResourceKey<? extends Registry<T>> key, IForgeRegistry<T> registry) {
        for (MissingMappingsEvent.Mapping<T> m : event.getMappings(key, OLD)) {
            ResourceLocation now = new ResourceLocation(MODID, m.getKey().getPath());
            if (registry.containsKey(now)) {
                m.remap(registry.getValue(now));
            }
        }
    }
}
