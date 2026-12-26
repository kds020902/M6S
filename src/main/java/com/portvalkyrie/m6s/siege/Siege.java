package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Registry of the hostage mode: breakable map blocks, steel and shields, gadgets, the hostage, charges and mines. */
public final class Siege {
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, M6S.MODID);

    /** breakable wood (bullets pass, they and melee break it) and concrete (big calibres and explosions only) */
    public static final String[] WOOD = {"drywall_white", "drywall_cream", "drywall_sage", "drywall_blue", "wallpaper_red",
            "wallpaper_green", "siding_white", "siding_blue", "floor_oak", "floor_walnut", "wood_hatch"};
    public static final String[] CONCRETE = {"concrete_wall", "brick_wall", "cinder_wall"};
    public static final Map<String, RegistryObject<Block>> BREAKABLE = new LinkedHashMap<>();
    public static final List<RegistryObject<Item>> BLOCK_ITEMS = new ArrayList<>();

    static {
        for (String id : WOOD) {
            BREAKABLE.put(id, BLOCKS.register(id, () -> {
                BlockBehaviour.Properties props = BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.0f, 1200f)
                        .sound(SoundType.WOOD).noLootTable();
                return id.equals("wood_hatch") ? new HatchBlock(props) : id.startsWith("floor_") ? new FloorBlock(props)
                        : new BreakableBlock(BreakableBlock.Kind.WOOD, props);
            }));
        }
        for (String id : CONCRETE) {
            BREAKABLE.put(id, BLOCKS.register(id, () -> new BreakableBlock(BreakableBlock.Kind.CONCRETE, BlockBehaviour.Properties.of()
                    .mapColor(MapColor.STONE).strength(3.0f, 1200f).sound(SoundType.STONE).noLootTable())));
        }
    }

    /** the R6 barricade: a thin panel of boards across a doorway or window */
    public static final RegistryObject<Block> BARRICADE = BLOCKS.register("barricade", () -> new BarricadeBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.WOOD).strength(0.5f, 1200f).sound(SoundType.WOOD).noLootTable()
            .noOcclusion().isViewBlocking((s, l, p) -> false).isSuffocating((s, l, p) -> false)));
    /** unbreakable walls with the look of the breakable ones: outer siding and brick, inner drywall and wallpaper */
    public static final String[] SOLID = {"siding_white_solid", "siding_blue_solid", "brick_wall_solid", "drywall_white_solid",
            "drywall_cream_solid", "drywall_sage_solid", "drywall_blue_solid", "wallpaper_red_solid", "wallpaper_green_solid"};
    public static final Map<String, RegistryObject<Block>> SOLID_WALLS = new LinkedHashMap<>();

    static {
        for (String id : SOLID) {
            boolean brick = id.startsWith("brick");
            boolean outer = brick || id.startsWith("siding");
            SOLID_WALLS.put(id, BLOCKS.register(id, () -> new SolidWallBlock(outer, BlockBehaviour.Properties.of()
                    .mapColor(brick ? MapColor.STONE : MapColor.WOOD).strength(brick ? 3.0f : 1.0f, 3600000f)
                    .sound(brick ? SoundType.STONE : SoundType.WOOD).noLootTable())));
        }
    }

    /** outer walls in one block: brick, siding, tan stucco or the stone base outside, drywall inside (OuterWallBlock) */
    public static final String[] OUTER = {"outer_brick_cream", "outer_siding_white", "outer_stucco_cream", "outer_stucco_white",
            "outer_stone_cream"};
    public static final Map<String, RegistryObject<Block>> OUTER_WALLS = new LinkedHashMap<>();

    static {
        for (String id : OUTER) {
            boolean brick = id.contains("brick") || id.contains("stucco") || id.contains("stone");   // masonry: stone sound and hardness
            OUTER_WALLS.put(id, BLOCKS.register(id, () -> new OuterWallBlock(BlockBehaviour.Properties.of()
                    .mapColor(brick ? MapColor.STONE : MapColor.WOOD).strength(brick ? 3.0f : 1.0f, 3600000f)
                    .sound(brick ? SoundType.STONE : SoundType.WOOD).noLootTable())));
        }
    }

    /** wooden floors and hatches: reinforced as floors, never as part of a wall */
    private static final List<String> FLOORS = List.of("floor_oak", "floor_walnut", "wood_hatch");

    public static boolean isFloor(BlockState s) {
        for (String f : FLOORS) {
            if (s.is(BREAKABLE.get(f).get())) {
                return true;
            }
        }
        return false;
    }

    /** R6 steel: ribbed panel, pistons and floor struts on the defenders' side */
    public static final RegistryObject<Block> REINFORCED = BLOCKS.register("reinforced_wall", () -> new ReinforcedWallBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.METAL).strength(50f, 3600000f).sound(SoundType.METAL).noLootTable()));
    public static final RegistryObject<Block> SHIELD = BLOCKS.register("deploy_shield", () -> new DeployShieldBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.METAL).strength(3f, 1200f).sound(SoundType.METAL).noLootTable().noOcclusion()
            .dynamicShape()));   // free placement: each cell's shape is its block entity's (siege/ShieldGeom), never cached by state
    /** R6 House's shut driveway gate and locked front door: solid as the walls, never open */
    public static final RegistryObject<Block> GATE_PANEL = BLOCKS.register("gate_panel", () -> new GatePanelBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.WOOD).strength(1.0f, 3600000f).sound(SoundType.WOOD).noLootTable()));
    public static final RegistryObject<Block> FRONT_DOOR = BLOCKS.register("front_door", () -> new FrontDoorBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.WOOD).strength(1.0f, 3600000f).sound(SoundType.WOOD).noLootTable().noOcclusion()));
    /** what broken floorboards leave (R6): steel joists, walked on, seen and shot through */
    public static final RegistryObject<Block> FLOOR_JOISTS = BLOCKS.register("floor_joists", () -> new FloorJoistsBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.METAL).strength(50f, 3600000f).sound(SoundType.METAL).noLootTable().noOcclusion().dynamicShape()
            .isViewBlocking((s, l, p) -> false).isSuffocating((s, l, p) -> false).isRedstoneConductor((s, l, p) -> false)));

    /** bullet- and blast-proof glazing (firing range): never breaks */
    public static final RegistryObject<Block> BALLISTIC_GLASS = BLOCKS.register("ballistic_glass", () -> new BallisticGlassBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.NONE).strength(-1.0f, 3600000f).sound(SoundType.GLASS).noLootTable().noOcclusion()
            .isViewBlocking((st, l, pos) -> false).isSuffocating((st, l, pos) -> false).isRedstoneConductor((st, l, pos) -> false)));

    /**
     * R6's security camera and what it hangs from outdoors (cctv/): the operator's blocks, on the map by hand or by the
     * datapack. Nobody mines them (as the ballistic glass) and no blast takes the block away: a camera that is shot or
     * blown up stays, broken (cctv/Cctv).
     */
    public static final DeferredRegister<net.minecraft.world.level.block.entity.BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, M6S.MODID);
    public static final RegistryObject<Block> CCTV = BLOCKS.register("cctv", () -> new com.portvalkyrie.m6s.cctv.CctvBlock(cctvProps()));
    public static final RegistryObject<Block> CCTV_POLE = BLOCKS.register("cctv_pole", () -> new com.portvalkyrie.m6s.cctv.CctvPoleBlock(cctvProps()));
    public static final RegistryObject<Block> CCTV_ARM = BLOCKS.register("cctv_arm", () -> new com.portvalkyrie.m6s.cctv.CctvArmBlock(cctvProps()));
    public static final RegistryObject<net.minecraft.world.level.block.entity.BlockEntityType<com.portvalkyrie.m6s.cctv.CctvBlockEntity>> CCTV_BE =
            BLOCK_ENTITIES.register("cctv", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(com.portvalkyrie.m6s.cctv.CctvBlockEntity::new, CCTV.get()).build(null));
    /** every cell of the standing deployable shields: their free place, the cell's shape, the anchor that draws the mesh */
    public static final RegistryObject<net.minecraft.world.level.block.entity.BlockEntityType<DeployShieldBlockEntity>> SHIELD_BE =
            BLOCK_ENTITIES.register("deploy_shield", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(DeployShieldBlockEntity::new, SHIELD.get()).build(null));
    /**
     * Mira's Black Mirror in a wall (2026-11-16, siege/BlackMirror): the wall cells its window is cut through (2 to 6,
     * free placement). Solid to bodies while the glass is in, the wall round the window once it is out (its shape is
     * the block entity's: dynamicShape, never cached by state); nothing to sight; nobody mines it (as the ballistic
     * glass). No block item: it is put there from the gadget, m6s:black_mirror.
     */
    public static final RegistryObject<Block> BLACK_MIRROR = BLOCKS.register("black_mirror", () -> new BlackMirrorBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.METAL).strength(-1.0f, 3600000f).sound(SoundType.METAL).noLootTable().noOcclusion().dynamicShape()
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)
            .isViewBlocking((st, l, pos) -> false).isSuffocating((st, l, pos) -> false).isRedstoneConductor((st, l, pos) -> false)));
    public static final RegistryObject<net.minecraft.world.level.block.entity.BlockEntityType<BlackMirrorBlockEntity>> MIRROR_BE =
            BLOCK_ENTITIES.register("black_mirror", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(BlackMirrorBlockEntity::new, BLACK_MIRROR.get()).build(null));
    public static final RegistryObject<Item> CCTV_ITEM = M6S.ITEMS.register("cctv", () -> new BlockItem(CCTV.get(), new Item.Properties()));
    /**
     * 2026-11-17, PILOT ONLY: the thin soft wall holed where it is hit, with its wooden frame (siege/softwall). Placed by an
     * operator from the creative tab; no map and no other block uses it. Its shape is its block entity's record
     * (dynamicShape); it never goes to air (a wall shot to nothing still knows it was a wall: no barricade goes in it).
     */
    public static final RegistryObject<Block> PILOT_DRYWALL = BLOCKS.register("pilot_drywall", () -> new com.portvalkyrie.m6s.siege.softwall.PilotDrywallBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.0f, 1200f).sound(SoundType.WOOD).noLootTable().noOcclusion().dynamicShape()
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)
                    .isViewBlocking((st, l, pos) -> false).isSuffocating((st, l, pos) -> false).isRedstoneConductor((st, l, pos) -> false)));
    public static final RegistryObject<net.minecraft.world.level.block.entity.BlockEntityType<com.portvalkyrie.m6s.siege.softwall.PilotDrywallBlockEntity>> PILOT_DRYWALL_BE =
            BLOCK_ENTITIES.register("pilot_drywall", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(com.portvalkyrie.m6s.siege.softwall.PilotDrywallBlockEntity::new, PILOT_DRYWALL.get()).build(null));
    /** 부서지다 만 마루에 남은 조각 (siege/softwall/SoftFloor) */
    public static final RegistryObject<net.minecraft.world.level.block.entity.BlockEntityType<com.portvalkyrie.m6s.siege.softwall.SoftFloorBlockEntity>> SOFT_FLOOR_BE =
            BLOCK_ENTITIES.register("soft_floor", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(com.portvalkyrie.m6s.siege.softwall.SoftFloorBlockEntity::new, FLOOR_JOISTS.get()).build(null));
    public static final RegistryObject<Item> PILOT_DRYWALL_ITEM = M6S.ITEMS.register("pilot_drywall",
            () -> new com.portvalkyrie.m6s.siege.softwall.PilotWallItem(PILOT_DRYWALL.get(), false, new Item.Properties()));
    public static final RegistryObject<Item> PILOT_DRYWALL_REINFORCED_ITEM = M6S.ITEMS.register("pilot_drywall_reinforced",
            () -> new com.portvalkyrie.m6s.siege.softwall.PilotWallItem(PILOT_DRYWALL.get(), true, new Item.Properties()));

    /** 드론 구멍: 드론·총알·투척물만 지나가는 부서지지 않는 벽 (DroneHoleBlock) */
    public static final RegistryObject<Block> DRONE_HOLE = BLOCKS.register("drone_hole", () -> new DroneHoleBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.METAL).strength(3.0f, 3600000f).sound(SoundType.STONE).noLootTable().noOcclusion()
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)
            .isViewBlocking((st, l, pos) -> false).isSuffocating((st, l, pos) -> false).isRedstoneConductor((st, l, pos) -> false)));
    public static final RegistryObject<net.minecraft.world.level.block.entity.BlockEntityType<DroneHoleBlockEntity>> DRONE_HOLE_BE =
            BLOCK_ENTITIES.register("drone_hole", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(DroneHoleBlockEntity::new, DRONE_HOLE.get()).build(null));

    private static BlockBehaviour.Properties cctvProps() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(-1.0f, 3600000f).sound(SoundType.METAL).noLootTable()
                .noOcclusion().pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)
                .isViewBlocking((s, l, p) -> false).isSuffocating((s, l, p) -> false).isRedstoneConductor((s, l, p) -> false);
    }

    static {
        BLOCK_ITEMS.add(CCTV_ITEM);
        for (RegistryObject<Block> b : List.of(CCTV_POLE, CCTV_ARM)) {
            BLOCK_ITEMS.add(M6S.ITEMS.register(b.getId().getPath(), () -> new BlockItem(b.get(), new Item.Properties())));
        }
    }

    static {
        for (RegistryObject<Block> b : BREAKABLE.values()) {
            BLOCK_ITEMS.add(M6S.ITEMS.register(b.getId().getPath(), () -> new BlockItem(b.get(), new Item.Properties())));
        }
        for (RegistryObject<Block> b : List.of(BARRICADE, REINFORCED)) {
            BLOCK_ITEMS.add(M6S.ITEMS.register(b.getId().getPath(), () -> new BlockItem(b.get(), new Item.Properties())));
        }
        for (RegistryObject<Block> b : SOLID_WALLS.values()) {
            BLOCK_ITEMS.add(M6S.ITEMS.register(b.getId().getPath(), () -> new BlockItem(b.get(), new Item.Properties())));
        }
        for (RegistryObject<Block> b : OUTER_WALLS.values()) {
            BLOCK_ITEMS.add(M6S.ITEMS.register(b.getId().getPath(), () -> new BlockItem(b.get(), new Item.Properties())));
        }
        for (RegistryObject<Block> b : List.of(GATE_PANEL, FRONT_DOOR, FLOOR_JOISTS, BALLISTIC_GLASS, DRONE_HOLE)) {
            BLOCK_ITEMS.add(M6S.ITEMS.register(b.getId().getPath(), () -> new BlockItem(b.get(), new Item.Properties())));
        }
        BLOCK_ITEMS.add(PILOT_DRYWALL_ITEM);              // the pilot soft wall last in the tab (2026-11-17)
        BLOCK_ITEMS.add(PILOT_DRYWALL_REINFORCED_ITEM);
    }

    public static final RegistryObject<Item> BREACH_CHARGE = gadget("breach_charge", GadgetItem.Type.BREACH, 4);
    public static final RegistryObject<Item> HARD_BREACH = gadget("hard_breach", GadgetItem.Type.HARD, 3);
    public static final RegistryObject<Item> CLUSTER_CHARGE = gadget("cluster_charge", GadgetItem.Type.CLUSTER, 3);
    public static final RegistryObject<Item> REINFORCEMENT = gadget("reinforcement", GadgetItem.Type.REINFORCE, 4);
    public static final RegistryObject<Item> BARRICADE_KIT = gadget("barricade_kit", GadgetItem.Type.BARRICADE, 4);
    public static final RegistryObject<Item> SHIELD_KIT = gadget("shield_kit", GadgetItem.Type.SHIELD, 2);
    public static final RegistryObject<Item> PROXIMITY_MINE = gadget("proximity_mine", GadgetItem.Type.MINE, 5);
    public static final RegistryObject<Item> TRAP = gadget("trap", GadgetItem.Type.TRAP, 4);
    /** Mute's signal disruptor (R6, defenders): the item and what it puts on the floor, siege/Jammer */
    public static final RegistryObject<Item> SHOCK = M6S.ITEMS.register("shock_drone", () -> new FieldKit(21, 2));
    public static final RegistryObject<Item> FLARE = M6S.ITEMS.register("flare_guard", () -> new FieldKit(22, 1));
    public static final RegistryObject<Item> TOWER = M6S.ITEMS.register("tower_guard", () -> new FieldKit(23, 1));
    public static final RegistryObject<Item> ARC = M6S.ITEMS.register("arc_pack", () -> new FieldKit(24, 4));
    public static final RegistryObject<EntityType<ArcPack>> ARC_UNIT = M6S.ENTITIES.register("arc_unit",
            () -> EntityType.Builder.<ArcPack>of(ArcPack::new, MobCategory.MISC).sized(0.4f, 0.3f)
                    .clientTrackingRange(8).updateInterval(10).build("arc_unit"));
    public static final RegistryObject<Item> JAMMER_ITEM = gadget("jammer", GadgetItem.Type.JAMMER, 2);
    public static final RegistryObject<EntityType<JammerEntity>> JAMMER = M6S.ENTITIES.register("jammer",
            () -> EntityType.Builder.<JammerEntity>of(JammerEntity::new, MobCategory.MISC).sized(0.4f, 0.3f).clientTrackingRange(8)
                    .updateInterval(10).build("jammer"));
    /**
     * Rook's armour pack and Thunderbird's Kona station (R6, defenders; 2026-11-16): one of each in a stack, set down
     * on the floor from the item held (siege/ArmorPackEntity + ArmorPlates, siege/KonaEntity + Kona). Both are drawn
     * as their original meshes (client/KitClient, client/KitRenderer).
     */
    public static final RegistryObject<Item> ARMOR_PACK_ITEM = gadget("armor_pack", GadgetItem.Type.ARMOR_PACK, 1);
    public static final RegistryObject<Item> KONA_ITEM = gadget("kona_station", GadgetItem.Type.KONA, 1);
    public static final RegistryObject<EntityType<ArmorPackEntity>> ARMOR_PACK = M6S.ENTITIES.register("armor_pack",
            () -> EntityType.Builder.<ArmorPackEntity>of(ArmorPackEntity::new, MobCategory.MISC).sized(0.8f, 0.29f).clientTrackingRange(8)
                    .updateInterval(10).build("armor_pack"));
    public static final RegistryObject<EntityType<KonaEntity>> KONA = M6S.ENTITIES.register("kona_station",
            () -> EntityType.Builder.<KonaEntity>of(KonaEntity::new, MobCategory.MISC).sized(0.45f, 0.25f).clientTrackingRange(8)
                    .updateInterval(10).build("kona_station"));
    /**
     * Mira's Black Mirror (R6, defenders; 2026-11-16): two in a stack, held onto a wall (siege/BlackMirror). In the
     * hands and on the wall it is its original mesh (client/MirrorClient, client/MirrorRenderer).
     */
    public static final RegistryObject<Item> BLACK_MIRROR_ITEM = gadget("black_mirror", GadgetItem.Type.MIRROR, 2);
    /** Finka's Adrenal Surge (R6, attackers; 2026-11-16): pressed from the hand, nothing placed (siege/AdrenalSurge) */
    public static final RegistryObject<Item> ADRENAL_SURGE = M6S.ITEMS.register("adrenal_surge",
            () -> new AdrenalSurgeItem(new Item.Properties().stacksTo(1)));
    /** Sledge's breaching hammer (R6, attackers): 25 swings that land, siege/Sledge */
    public static final RegistryObject<Item> SLEDGEHAMMER = M6S.ITEMS.register("sledgehammer",
            () -> new SledgeItem(new Item.Properties().durability(25)));

    public static final RegistryObject<EntityType<HostageEntity>> HOSTAGE = M6S.ENTITIES.register("hostage",
            () -> EntityType.Builder.of(HostageEntity::new, MobCategory.MISC).sized(0.6f, 1.8f).clientTrackingRange(10).build("hostage"));
    public static final RegistryObject<EntityType<ChargeEntity>> CHARGE = M6S.ENTITIES.register("charge",
            () -> EntityType.Builder.<ChargeEntity>of(ChargeEntity::new, MobCategory.MISC).sized(0.4f, 0.4f).clientTrackingRange(8)
                    .updateInterval(20).build("charge"));
    /** the cluster charge's grenades (flying, 20 ticks each) and its drill tip on the far side of steel */
    public static final RegistryObject<EntityType<ClusterGrenadeEntity>> CLUSTER_GRENADE = M6S.ENTITIES.register("cluster_grenade",
            () -> EntityType.Builder.<ClusterGrenadeEntity>of(ClusterGrenadeEntity::new, MobCategory.MISC)
                    .sized(ClusterGrenadeEntity.SIZE, ClusterGrenadeEntity.SIZE).noSave().clientTrackingRange(8).updateInterval(5)
                    .build("cluster_grenade"));
    public static final RegistryObject<EntityType<ClusterDrillEntity>> CLUSTER_DRILL = M6S.ENTITIES.register("cluster_drill",
            () -> EntityType.Builder.<ClusterDrillEntity>of(ClusterDrillEntity::new, MobCategory.MISC)
                    .sized(ClusterDrillEntity.SIZE, ClusterDrillEntity.SIZE).noSave().clientTrackingRange(8).updateInterval(20)
                    .build("cluster_drill"));
    public static final RegistryObject<EntityType<ProximityMineEntity>> MINE = M6S.ENTITIES.register("proximity_mine",
            () -> EntityType.Builder.<ProximityMineEntity>of(ProximityMineEntity::new, MobCategory.MISC).sized(0.32f, 0.44f)
                    .clientTrackingRange(8).updateInterval(10).build("proximity_mine"));
    /** R6 drone: the item and the rover it drops */
    public static final RegistryObject<EntityType<com.portvalkyrie.m6s.drone.DroneEntity>> DRONE = M6S.ENTITIES.register("drone",
            () -> EntityType.Builder.<com.portvalkyrie.m6s.drone.DroneEntity>of(com.portvalkyrie.m6s.drone.DroneEntity::new, MobCategory.MISC)
                    .sized(0.3f, 0.18f).clientTrackingRange(8).updateInterval(1).build("drone"));
    public static final RegistryObject<Item> DRONE_ITEM = M6S.ITEMS.register("drone",
            () -> new com.portvalkyrie.m6s.drone.DroneItem(new Item.Properties().stacksTo(2)));
    /** the invisible seat a rappeller rides through a window entry */
    public static final RegistryObject<EntityType<com.portvalkyrie.m6s.rappel.RappelSeat>> RAPPEL_SEAT = M6S.ENTITIES.register("rappel_seat",
            () -> EntityType.Builder.<com.portvalkyrie.m6s.rappel.RappelSeat>of(com.portvalkyrie.m6s.rappel.RappelSeat::new, MobCategory.MISC)
                    .sized(0.1f, 0.1f).noSave().clientTrackingRange(8).updateInterval(1).build("rappel_seat"));
    /** R6 스모크 전용 원격 독가스 수류탄 독립 아이템 */
    public static final RegistryObject<Item> GAS_GRENADE_ITEM = M6S.ITEMS.register("gas_grenade",
            () -> new GasGrenadeItem(new Item.Properties().stacksTo(3)));
    /** the gas grenade's cloud (R6 Smoke) */
    public static final RegistryObject<EntityType<GasCloud>> GAS_CLOUD = M6S.ENTITIES.register("gas_cloud",
            () -> EntityType.Builder.<GasCloud>of(GasCloud::new, MobCategory.MISC).sized(0.1f, 0.1f).noSave().clientTrackingRange(8)
                    .updateInterval(40).build("gas_cloud"));
    /** the gas grenade's canister where it landed, waiting for its thrower's press (R6 Smoke, 2026-11-26: siege/GasCanisterEntity) */
    public static final RegistryObject<EntityType<GasCanisterEntity>> GAS_CANISTER = M6S.ENTITIES.register("gas_canister",
            () -> EntityType.Builder.<GasCanisterEntity>of(GasCanisterEntity::new, MobCategory.MISC).sized(0.3f, 0.2f).clientTrackingRange(8)
                    .updateInterval(10).build("gas_canister"));
    /** R6 rappel rope (attackers) */
    public static final RegistryObject<Item> RAPPEL = M6S.ITEMS.register("rappel",
            () -> new com.portvalkyrie.m6s.rappel.RappelItem(new Item.Properties().stacksTo(1)));
    /** R6 barbed wire (Y9S2): floor concertina coil (2칸 문 커버 지름 2.2칸) */
    public static final RegistryObject<EntityType<BarbedWireEntity>> BARBED_WIRE = M6S.ENTITIES.register("barbed_wire",
            () -> EntityType.Builder.<BarbedWireEntity>of(BarbedWireEntity::new, MobCategory.MISC)
                    .sized(2.2f, BarbedWireEntity.HEIGHT).clientTrackingRange(8).updateInterval(10).build("barbed_wire"));
    public static final RegistryObject<Item> BARBED_WIRE_ITEM = M6S.ITEMS.register("barbed_wire",
            () -> new BarbedWireItem(new Item.Properties().stacksTo(2)));
    /** 전술 단말기: 오퍼레이터와 보조 장비를 고름 (match/SiegeLobby) */
    public static final RegistryObject<Item> TERMINAL = M6S.ITEMS.register("op_terminal", () -> new TerminalItem(new Item.Properties().stacksTo(1)));
    public static final RegistryObject<Item> HOSTAGE_EGG = M6S.ITEMS.register("hostage_spawn_egg",
            () -> new ForgeSpawnEggItem(HOSTAGE, 0xD9A066, 0x3A4A6B, new Item.Properties()));

    private Siege() {
    }

    private static RegistryObject<Item> gadget(String id, GadgetItem.Type type, int stack) {
        return M6S.ITEMS.register(id, () -> new GadgetItem(type, new Item.Properties().stacksTo(stack)));
    }

    /** 스모크 전용 독립 원격 독가스 수류탄 아이템 */
    public static ItemStack gasGrenade() {
        return new ItemStack(GAS_GRENADE_ITEM.get());
    }

    /**
     * The M6S creative tab: the attackers' gadgets, the defenders', the hostage, the breakable walls and floors, the
     * solid walls (look-alikes, two-faced outer walls, the gate and the front door), then the rest that goes on a map
     * (barricade, reinforced wall, and whatever block comes later). The deployable shield goes down from its kit.
     */
    /** 구형 소프트월: 더 쓰지 않음 (신형 m6s:pilot_drywall만 사용). /m6s_wall convert 로 신형 벽으로 바꿈 */
    public static final List<String> OLD_SOFT = List.of("drywall_white", "drywall_cream", "drywall_sage", "drywall_blue", "siding_white",
            "siding_blue", "wallpaper_red", "wallpaper_green");

    public static List<RegistryObject<Item>> creativeOrder() {
        List<RegistryObject<Item>> out = new ArrayList<>(List.of(BREACH_CHARGE, HARD_BREACH, CLUSTER_CHARGE, SLEDGEHAMMER, DRONE_ITEM, SHOCK, FLARE, TOWER, ARC, RAPPEL, ADRENAL_SURGE,
                REINFORCEMENT, BARRICADE_KIT, SHIELD_KIT, BARBED_WIRE_ITEM, PROXIMITY_MINE, GAS_GRENADE_ITEM, JAMMER_ITEM, ARMOR_PACK_ITEM, KONA_ITEM, BLACK_MIRROR_ITEM, TRAP, TERMINAL, HOSTAGE_EGG));
        Map<String, RegistryObject<Item>> blocks = new LinkedHashMap<>();
        BLOCK_ITEMS.forEach(i -> blocks.put(i.getId().getPath(), i));
        List<String> order = new ArrayList<>(List.of("drywall_white", "drywall_cream", "drywall_sage", "drywall_blue", "siding_white",
                "siding_blue", "wallpaper_red", "wallpaper_green", "brick_wall", "cinder_wall", "concrete_wall", "floor_oak", "floor_walnut",
                "wood_hatch", "floor_joists"));
        // 구형 소프트월(통블록 석고·벽지·사이딩)은 목록에서 뺀. 블록 등록은 옛 저장본을 위해 남겨 둠
        OLD_SOFT.forEach(blocks::remove);
        order.removeAll(OLD_SOFT);
        order.addAll(List.of(SOLID));
        order.addAll(List.of(OUTER));
        order.addAll(List.of("gate_panel", "front_door", "drone_hole"));
        for (String id : order) {
            RegistryObject<Item> i = blocks.remove(id);
            if (i != null) {
                out.add(i);
            }
        }
        out.addAll(blocks.values());
        return out;
    }

    public static void init(IEventBus bus) {
        BLOCKS.register(bus);
        BLOCK_ENTITIES.register(bus);
    }
}
