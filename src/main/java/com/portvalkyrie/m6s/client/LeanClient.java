package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.match.Lean;
import com.portvalkyrie.m6s.net.LeanMessages;
import com.portvalkyrie.m6s.net.M6SNet;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Siege's lean on the client (match/Lean has the rules), only while the server says the Siege controls are on (the
 * hostage mode and its tour). The lean keys toggle it (the user: "토글"): a press leans that way, a second press of the
 * same key stands straight, the other key goes over to the other side; sprinting, a seat, leaving the mode or the
 * server's refusal stand one straight again. Also on the rope, upright or upside down (R6). The server is told when it
 * changes and tells everyone else.
 * <ul>
 *   <li>First person (one's own view, or a spectated player's): the camera rolls {@link Lean#ROLL} and goes
 *   {@link Lean#SHIFT} to the side, eased, stopped short of walls (the server works out the same eye).</li>
 *   <li>Seen from outside: only the upper body leans, {@link Lean#TORSO_TILT} from the hips; the legs stay planted.
 *   The model's own parts (head, body, arms and their overlays) are turned about the hip joint after the model is
 *   posed and before it is drawn (mixin/LeanRenderMixin, {@link #poseUpperBody}), so whatever posed it before us (Not
 *   Enough Animations, TACZ's gun poses, the rappel's arms) keeps its pose and only gets the tilt on top, the held item
 *   and the armour follow the arm and body, and First Person Model's body (drawn by the same renderer) leans with the
 *   camera. Nothing tilts the whole model any more. The parts are put back once the player is drawn.</li>
 * </ul>
 * The switch itself also turns the Siege key profile on and off (SiegeKeys).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class LeanClient {
    public static final KeyMapping KEY_LEFT = new KeyMapping("key.m6s.lean_left", SiegeKeyContext.SIEGE, InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_Q, "key.categories.m6s");
    public static final KeyMapping KEY_RIGHT = new KeyMapping("key.m6s.lean_right", SiegeKeyContext.SIEGE, InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_E, "key.categories.m6s");
    private static final float TORSO = (float) Math.toRadians(Lean.TORSO_TILT);

    /** the server's switch: in the hostage mode or its tour; and what the interact key may do there (InteractClient's prompt) */
    private static boolean controls, defends, carries;
    /** the toggled lean (-1 left, 0, 1 right), and what the server was last told */
    private static int toggled, asked;
    /** entity id -> {the way it leans, how far over it is, and was a tick ago} */
    private static final Map<Integer, float[]> LEANS = new HashMap<>();
    private static Method setPosition;
    private static boolean noCamera;

    /** the model parts turned for the player being drawn now, and their x, y and roll before (put back after) */
    private static final ModelPart[] TURNED = new ModelPart[8];
    private static final float[] WAS = new float[24];
    private static int turned;

    private LeanClient() {
    }

    public static boolean controls() {
        return controls;
    }

    public static boolean defends() {
        return defends;
    }

    public static boolean carries() {
        return carries;
    }

    /** the server's switch (LeanMessages.Controls): the lean keys work, the Siege key profile goes on; or all of it off */
    public static void controls(boolean on, boolean mayDefend, boolean mayCarry) {
        boolean was = controls;
        controls = on;
        com.portvalkyrie.m6s.match.SiegeMode.clientOn = on;
        if (was != on) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                mc.player.refreshDimensions();   // the low crouch's size and eye height (match/LowCrouch)
            }
            VaultClient.reset();
        }
        defends = on && mayDefend;
        carries = on && mayCarry;
        if (!on) {
            toggled = 0;
        }
        SiegeKeys.set(on);
    }

    /** the server's word on who leans (one's own: only a refusal counts, the keys lead) */
    public static void sync(int entity, int dir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.getId() == entity) {
            if (dir == 0 && asked != 0) {     // turned down: straight again, until the next press
                toggled = 0;
                asked = 0;
                target(entity, 0);
            }
            return;
        }
        target(entity, dir);
    }

    private static void target(int entity, int dir) {
        float[] l = LEANS.get(entity);
        if (l != null) {
            l[0] = dir;
        } else if (dir != 0) {
            LEANS.put(entity, new float[]{dir, 0, 0});
        }
    }

    /** how far over this entity is, -1 (left) .. 1 (right) */
    static float amount(Entity e, float partial) {
        float[] l = LEANS.get(e.getId());
        return l == null ? 0 : Mth.lerp(partial, l[2], l[1]);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        SiegeKeys.tick();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            LEANS.clear();
            asked = 0;
            toggled = 0;
            return;
        }
        if (controls && Lean.allowed(p)) {
            boolean left = usable(mc, KEY_LEFT), right = usable(mc, KEY_RIGHT);
            boolean toggle = com.portvalkyrie.m6s.M6SClientConfig.get(com.portvalkyrie.m6s.M6SClientConfig.LEAN_TOGGLE);
            while (KEY_LEFT.consumeClick()) {
                if (left && toggle) {
                    toggled = toggled == -1 ? 0 : -1;
                }
            }
            while (KEY_RIGHT.consumeClick()) {
                if (right && toggle) {
                    toggled = toggled == 1 ? 0 : 1;
                }
            }
            if (!toggle) {               // the hold choice (M6SClientConfig.LEAN_TOGGLE off): leaning only while a key is held
                toggled = left && KEY_LEFT.isDown() ? -1 : right && KEY_RIGHT.isDown() ? 1 : 0;
            }
        } else {                         // sprinting, on a seat, out of the mode...: straight, and a press now is no lean later
            toggled = 0;
            while (KEY_LEFT.consumeClick()) {
                // nothing
            }
            while (KEY_RIGHT.consumeClick()) {
                // nothing
            }
        }
        int want = toggled;
        if (want != asked) {
            asked = want;
            M6SNet.sendToServer(new LeanMessages.Ask(want));
        }
        target(p.getId(), want);
        for (Iterator<Map.Entry<Integer, float[]>> it = LEANS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Integer, float[]> en = it.next();
            float[] l = en.getValue();
            l[2] = l[1];
            l[1] += Mth.clamp(l[0] - l[1], -1f / Lean.EASE, 1f / Lean.EASE);
            if (l[0] == 0 && l[1] == 0 && l[2] == 0 || mc.level.getEntity(en.getKey()) == null) {
                it.remove();
            }
        }
    }

    /**
     * A lean key may lean: always with the Siege key profile on (it takes drop and the inventory off Q and E); with it
     * off (siegeControls false), not while the key is also drop's or the inventory's, or each lean would drop the gun or
     * open the inventory (SiegeKeys' lean_only line tells the player to bind the lean keys).
     */
    static boolean usable(Minecraft mc, KeyMapping lean) {
        return SiegeKeys.active() || !shares(lean, mc.options.keyDrop) && !shares(lean, mc.options.keyInventory);
    }

    private static boolean shares(KeyMapping a, KeyMapping b) {
        return !a.isUnbound() && !b.isUnbound() && a.same(b);
    }

    /** First person (one's own view, or a spectated player's): to the side as far as the walls let it, and rolled. */
    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        Camera camera = event.getCamera();
        Entity e = camera.getEntity();
        if (!(e instanceof Player) || camera.isDetached()) {
            return;
        }
        float partial = (float) event.getPartialTick();
        float a = amount(e, partial);
        if (Math.abs(a) < 1e-3f) {
            return;
        }
        event.setRoll(event.getRoll() + Lean.ROLL * a);   // upside down too: the roll is the screen's, and so is the side
        Vec3 off = Lean.shift(e, camera.getPosition(), e.getViewYRot(partial), a);
        if (noCamera || off.lengthSqr() < 1e-8) {
            return;
        }
        try {                            // Camera.setPosition(Vec3) is protected and Forge has no event for it
            if (setPosition == null) {
                setPosition = ObfuscationReflectionHelper.findMethod(Camera.class, "m_90581_", Vec3.class);
            }
            setPosition.invoke(camera, camera.getPosition().add(off));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            noCamera = true;
            LogUtils.getLogger().warn("M6S: the lean can't move the camera; it only rolls", ex);
        }
    }

    /**
     * The upper body's lean on the posed model (LeanRenderMixin, right after setupAnim, so after Not Enough Animations'
     * and every other pose): head, body and arms with their overlays turned {@link Lean#TORSO_TILT} about the hip joint
     * (between the legs' pivots), the legs left as they are. A part's turn is the outermost one (ModelPart turns z
     * last), so adding to its roll and moving its pivot round the hip is exactly the whole upper body turning, crouched
     * or not. The model's frame is the body's own: upside down on the rope the renderer's flip carries it over, so the
     * player's right is still their right.
     */
    public static void poseUpperBody(LivingEntity e, EntityModel<?> model, float partial) {
        restoreUpperBody();              // nothing left over from a render that never got to its end
        if (!(e instanceof Player) || !(model instanceof HumanoidModel<?> m) || inScreen) {
            return;                      // a screen's figure (the inventory's) stands straight: only the world's lean
        }
        float a = amount(e, partial);
        if (Math.abs(a) < 1e-3f) {
            return;
        }
        float phi = -a * TORSO;          // + is to the player's right: the model's x runs to their left, so its z turns the other way
        float hx = (m.rightLeg.x + m.leftLeg.x) / 2, hy = (m.rightLeg.y + m.leftLeg.y) / 2;
        float c = Mth.cos(phi), s = Mth.sin(phi);
        turn(m.head, hx, hy, c, s, phi);
        turn(m.hat, hx, hy, c, s, phi);
        turn(m.body, hx, hy, c, s, phi);
        turn(m.rightArm, hx, hy, c, s, phi);
        turn(m.leftArm, hx, hy, c, s, phi);
        if (m instanceof PlayerModel<?> pm) {
            turn(pm.jacket, hx, hy, c, s, phi);
            turn(pm.rightSleeve, hx, hy, c, s, phi);
            turn(pm.leftSleeve, hx, hy, c, s, phi);
        }
    }

    private static void turn(ModelPart part, float hx, float hy, float c, float s, float phi) {
        if (turned >= TURNED.length) {
            return;
        }
        TURNED[turned] = part;
        WAS[turned * 3] = part.x;
        WAS[turned * 3 + 1] = part.y;
        WAS[turned * 3 + 2] = part.zRot;
        turned++;
        float dx = part.x - hx, dy = part.y - hy;
        part.x = hx + dx * c - dy * s;
        part.y = hy + dx * s + dy * c;
        part.zRot += phi;
    }

    /** the player is drawn (layers too): the shared model's parts back as setupAnim left them (it never resets some of them) */
    public static void restoreUpperBody() {
        for (int i = turned - 1; i >= 0; i--) {
            ModelPart part = TURNED[i];
            part.x = WAS[i * 3];
            part.y = WAS[i * 3 + 1];
            part.zRot = WAS[i * 3 + 2];
            TURNED[i] = null;
        }
        turned = 0;
    }

    /** a screen is being drawn now (between its render events): a player drawn meanwhile is its figure, not the world's */
    private static boolean inScreen;

    static boolean inScreen() {
        return inScreen;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onScreenRender(ScreenEvent.Render.Pre event) {
        inScreen = true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onScreenRendered(ScreenEvent.Render.Post event) {
        inScreen = false;
    }

    /** each frame starts in the world (a screen's render cancelled before its end leaves no flag behind) */
    @SubscribeEvent
    public static void onFrame(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            inScreen = false;
        }
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            LEANS.clear();
            toggled = 0;
        }
    }

    /** left the world: the controls are off and the keys are the player's own again */
    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        LEANS.clear();
        asked = 0;
        toggled = 0;
        controls(false, false, false);
        com.portvalkyrie.m6s.match.SiegeMode.clientClear();
    }
}
