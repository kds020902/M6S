package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {
    private ClientSetup() {
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Siege.HOSTAGE.get(), HostageRenderer::new);
        event.registerEntityRenderer(Siege.CHARGE.get(), GadgetRenderer::new);
        event.registerEntityRenderer(Siege.MINE.get(), GadgetRenderer::new);
        event.registerEntityRenderer(Siege.CLUSTER_GRENADE.get(), GadgetRenderer::new);
        event.registerEntityRenderer(Siege.CLUSTER_DRILL.get(), GadgetRenderer::new);
        event.registerEntityRenderer(Siege.DRONE.get(), DroneRenderer::new);
        event.registerEntityRenderer(Siege.ARC_UNIT.get(), ArcPackRenderer::new);
        event.registerEntityRenderer(Siege.JAMMER.get(), GadgetRenderer::new);
        event.registerEntityRenderer(Siege.ARMOR_PACK.get(), KitRenderer::new);     // Rook's pack and the Kona station: their original meshes
        event.registerEntityRenderer(Siege.KONA.get(), KitRenderer::new);
        event.registerEntityRenderer(Siege.RAPPEL_SEAT.get(), net.minecraft.client.renderer.entity.NoopRenderer::new);
        event.registerEntityRenderer(Siege.GAS_CLOUD.get(), GadgetRenderer::new);   // the canister lying where it landed (the cloud is GasClient's)
        event.registerEntityRenderer(Siege.GAS_CANISTER.get(), GadgetRenderer::new);   // the same canister while it waits for its thrower's press
        event.registerEntityRenderer(Siege.BARBED_WIRE.get(), BarbedWireRenderer::new); // 시즈 콘서티나 철조망 3D 렌더러
        event.registerBlockEntityRenderer(Siege.SHIELD_BE.get(), ctx -> new ShieldBlockRenderer());   // the standing shield's original mesh
        event.registerBlockEntityRenderer(Siege.MIRROR_BE.get(), ctx -> new MirrorRenderer());        // the Black Mirror's original mesh, one way
    }

    /** the player renderers have just been built (every resource reload): their wide arms narrowed (client/ArmThin) */
    @SubscribeEvent
    public static void addLayers(EntityRenderersEvent.AddLayers event) {
        ArmThin.onAddLayers(event);
    }

    /** m6s:placed: the reinforcement's folded unit is standing at the wall, so the hand holding it is empty (the icon stays) */
    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            FirstPersonCompat.register();
            ItemProperties.register(Siege.TOWER.get(), new ResourceLocation(M6S.MODID, "extended"),
                    (stack, level, entity, seed) -> stack.hasTag() && stack.getTag().getBoolean("Extended") ? 1f : 0f);
            ItemProperties.register(Siege.REINFORCEMENT.get(), new ResourceLocation(M6S.MODID, "placed"),
                    (stack, level, entity, seed) -> entity != null && DeployClient.placed(entity) ? 1f : 0f);
            // the barricade's boards are the roll in the world while it goes up: the hand is empty
            ItemProperties.register(Siege.BARRICADE_KIT.get(), new ResourceLocation(M6S.MODID, "placed"),
                    (stack, level, entity, seed) -> entity != null && DeployClient.handsFree(entity) ? 1f : 0f);
            // the breach charges (R6): the item is its detonator while one of the holder's waits on a wall; the hand is
            // empty once the charge being put on has gone onto the wall
            for (net.minecraft.world.item.Item it : java.util.List.of(Siege.BREACH_CHARGE.get(), Siege.HARD_BREACH.get())) {
                ItemProperties.register(it, new ResourceLocation(M6S.MODID, "detonator"),
                        (stack, level, entity, seed) -> entity != null && ChargeClient.detonator(entity, stack) ? 1f : 0f);
                ItemProperties.register(it, new ResourceLocation(M6S.MODID, "placing"),
                        (stack, level, entity, seed) -> entity != null && ChargeClient.placing(entity, stack) ? 1f : 0f);
            }
            // the cluster charge waits for the same detonator (its hold has no pad on the wall: no m6s:placing)
            ItemProperties.register(Siege.CLUSTER_CHARGE.get(), new ResourceLocation(M6S.MODID, "detonator"),
                    (stack, level, entity, seed) -> entity != null && ChargeClient.detonator(entity, stack) ? 1f : 0f);
            // the jammer and the cluster charge being set down (or folding back into the hands) are a unit in the world
            // from the moment they leave the hand (SetClient): the hand holding them is empty. (The shield's kit is never
            // drawn in a hand at all: its model there is empty, the shield itself is SetClient's the whole time.)
            for (net.minecraft.world.item.Item it : java.util.List.of(Siege.JAMMER_ITEM.get(), Siege.CLUSTER_CHARGE.get())) {
                ItemProperties.register(it, new ResourceLocation(M6S.MODID, "placing"),
                        (stack, level, entity, seed) -> entity != null && SetClient.unitOut(entity, stack) ? 1f : 0f);
            }
            // 캅칸 EDD: 우클릭 설치 중에는 손에 전동 드릴(edd_drill) 모델로 전환함
            ItemProperties.register(Siege.PROXIMITY_MINE.get(), new ResourceLocation(M6S.MODID, "placing"),
                    (stack, level, entity, seed) -> entity != null && entity.isUsingItem() && entity.getUseItem() == stack ? 1f : 0f);
        });
    }

    /** 드론 구멍의 벽 부분을 옆 벽 그림으로 그리는 모델 */
    @SubscribeEvent
    public static void registerGeometry(ModelEvent.RegisterGeometryLoaders event) {
        event.register("drone_hole", DroneHoleModel.LOADER);
        event.register("barricade", BarricadeModel.LOADER);
        event.register("soft_wall", SoftWallModel.LOADER);
    }

    /** 뜯긴 마루의 남은 조각을 장선 모델에 덧붙임 */
    @SubscribeEvent
    public static void wrapFloor(ModelEvent.ModifyBakingResult event) {
        SoftFloorModel.wrap(event.getModels());
    }

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(DroneClient.KEY);
        event.register(RappelClient.KEY_ATTACH);
        event.register(RappelClient.KEY_FLIP);
        event.register(PingClient.KEY);
        event.register(LeanClient.KEY_LEFT);
        event.register(LeanClient.KEY_RIGHT);
        event.register(InteractClient.KEY);
        event.register(HelpClient.KEY);
        event.register(ScanClient.KEY);
        SiegeBindings.all().forEach(event::register);   // the Siege-only keys and the profile's rows (2026-11-18)
    }

    @SubscribeEvent
    public static void registerOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("ping", PingClient::hud);          // the gadget marks' pictures, the scanned warning
        event.registerAboveAll("jam_static", JamClient::hud);    // under the drone's and the camera's own frame and the spectator's strip
        event.registerAboveAll("drone", DroneClient::hud);
        event.registerAboveAll("cctv", CctvClient::hud);
        event.registerAboveAll("round", RoundClient::hud);
        event.registerAboveAll("spectate", SpectateClient::hud);
        event.registerAbove(net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.HOTBAR.id(), "rappel_prompt", RappelClient::hud);
        event.registerAbove(net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.HOTBAR.id(), "kit_status", KitClient::hud);   // a pack's plates left, a station's state
        event.registerAbove(net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.HOTBAR.id(), "ability_status", AbilityClient::hud);   // a surge's time, uses and wait; Ash's shots
        event.registerAbove(net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.HOTBAR.id(), "interact_prompt", InteractClient::hud);
        event.registerAbove(net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.HOTBAR.id(), "hold_gauge", HoldGauge::hud);   // the same spot
    }

    /** The reinforcement's deploy ghosts are not any block's model, so they are baked on their own. */
    @SubscribeEvent
    public static void registerModels(ModelEvent.RegisterAdditional event) {
        DeployClient.ghosts().forEach(event::register);
        SoftWallRenderer.models().forEach(event::register);   // the pilot soft wall's steel: the approved reinforced wall on its thin face (walls2)
        G5.models().forEach(event::register);   // the jammer's and the cluster charge's parts, the gas canister
        event.register(GadgetRenderer.BREACH_MODEL);   // the charges as placed on a wall
        event.register(GadgetRenderer.HARD_MODEL);
        event.register(DeployHands.LEFT);
        event.register(DeployHands.RIGHT);
        event.register(EddClient.MODEL);
        event.register(EddClient.FOLDED_MODEL);
        event.register(EddClient.FLAP_MODEL);
        event.register(GadgetRenderer.BREACH_LIGHT);
        event.register(GadgetRenderer.HARD_LIGHT);
        event.register(GadgetRenderer.GRENADE_MODEL);
        event.register(GadgetRenderer.GRENADE_LIGHT);
        event.register(GadgetRenderer.DRILL_MODEL);
        ChargeClient.models().forEach(event::register);   // the soft breach's halves, the detonator's parts
        event.register(DroneRenderer.MODEL);
        event.register(DroneRenderer.SHOCK_MODEL);
    }
}
