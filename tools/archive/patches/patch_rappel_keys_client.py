"""One-off: the rappel keys on the client (hold Tab to hook on, C to flip, a Tab tap to let go, sneak = fast descent),
the hold's progress, the player list kept out while hooking on; the texts."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(J + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(J + path, "w", encoding="utf-8").write(s)


patch("rappel/Rappel.java", [
    ("""    public static final double UP = 0.125, DOWN = 0.2, SIDE = 0.1, UP_FAST = 0.175, DOWN_FAST = 0.3, SIDE_FAST = 0.175;""",
     """    public static final double UP = 0.125, DOWN = 0.2, SIDE = 0.1, UP_FAST = 0.175, DOWN_FAST = 0.3, SIDE_FAST = 0.175;
    /** sneaking on the rope: the fast way down (7 blocks a second) */
    public static final double DROP = 0.35;"""),
])
patch("client/RappelClient.java", [
    ("""    private static float forward, strafe;
    private static boolean jump, sneak, sprint;""", """    /** hold to hook on (1.5 s, where a rooftop edge is in reach); a tap on the rope lets go */
    public static final KeyMapping KEY_ATTACH = new KeyMapping("key.m6s.rappel", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_TAB, "key.categories.m6s");
    /** on the rope: hang upside down, or back */
    public static final KeyMapping KEY_FLIP = new KeyMapping("key.m6s.rappel_flip", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_C, "key.categories.m6s");
    private static final int HOLD = 30;
    private static final int TAP = 6;
    private static float forward, strafe;
    private static boolean jump, sneak, sprint;
    private static int hold, tap;
    private static boolean holdValid, waitRelease;"""),
    ("""        double dy = forward > 0.1 ? (sprint ? Rappel.UP_FAST : Rappel.UP) : forward < -0.1 ? -(sprint ? Rappel.DOWN_FAST : Rappel.DOWN) : 0;""",
     """        double dy = sneak ? -Rappel.DROP
                : forward > 0.1 ? (sprint ? Rappel.UP_FAST : Rappel.UP) : forward < -0.1 ? -(sprint ? Rappel.DOWN_FAST : Rappel.DOWN) : 0;"""),
    ("""    /** Upside down the view rolls over; through a window entry it swings (after everyone else's camera changes). */""",
     """    /**
     * The rappel keys. Off the rope (with the rope in the inventory, or in creative): holding the attach key counts up
     * to 1.5 s while find() has a spot, with a bar on the action bar, then asks the server to hook on (nowhere: the
     * usual message); letting go early cancels. On the rope: the flip key turns you over, a tap of the attach key lets go.
     */
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.screen != null) {
            hold = tap = 0;
            holdValid = false;
            return;
        }
        boolean down = KEY_ATTACH.isDown();
        if (mine() != null) {
            hold = 0;
            holdValid = false;
            if (down) {
                tap++;
            } else {
                if (tap > 0 && tap <= TAP && !(p.getVehicle() instanceof RappelSeat)) {
                    M6SNet.sendToServer(new RappelMessages.Action(Rappel.RELEASE));
                }
                tap = 0;
            }
            while (KEY_FLIP.consumeClick()) {
                M6SNet.sendToServer(new RappelMessages.Action(Rappel.FLIP));
            }
            waitRelease = down;
            return;
        }
        tap = 0;
        while (KEY_FLIP.consumeClick()) {
            // nothing to flip off the rope
        }
        if (!down) {
            if (hold > TAP && hold < HOLD && holdValid) {
                mc.gui.setOverlayMessage(Component.translatable("message.m6s.rappel.cancelled").withStyle(ChatFormatting.GRAY), false);
            }
            hold = 0;
            holdValid = false;
            waitRelease = false;
            return;
        }
        if (waitRelease || !Rappel.allowed(p) || p.isPassenger() || p.isSpectator()) {
            return;
        }
        if (hold % 5 == 0) {
            holdValid = Rappel.find(p) != null;
        }
        hold++;
        if (holdValid && hold % 2 == 0) {
            int n = Math.round(10f * hold / HOLD);
            mc.gui.setOverlayMessage(Component.translatable("message.m6s.rappel.hooking")
                    .append(Component.literal(" " + "■".repeat(n) + "□".repeat(10 - n)).withStyle(ChatFormatting.YELLOW)), false);
        }
        if (hold >= HOLD) {
            waitRelease = true;
            if (holdValid) {
                M6SNet.sendToServer(new RappelMessages.Action(Rappel.ATTACH));
            } else {
                mc.gui.setOverlayMessage(Component.translatable("message.m6s.rappel.no_edge").withStyle(ChatFormatting.GOLD), false);
            }
            hold = 0;
            holdValid = false;
        }
    }

    /** while the attach key (Tab, the player list's key too) is held for hooking on at a valid spot, no player list */
    @SubscribeEvent
    public static void onOverlay(RenderGuiOverlayEvent.Pre event) {
        if (holdValid && hold > 0 && event.getOverlay().id().equals(VanillaGuiOverlay.PLAYER_LIST.id())) {
            event.setCanceled(true);
        }
    }

    /** Upside down the view rolls over; through a window entry it swings (after everyone else's camera changes). */"""),
    ("""import net.minecraft.client.Minecraft;""", """import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;"""),
    ("""import net.minecraftforge.client.event.RenderPlayerEvent;""", """import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.client.settings.KeyConflictContext;"""),
    ("""import org.joml.Matrix4f;""", """import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;"""),
])
patch("client/ClientSetup.java", [
    ("""        event.register(DroneClient.KEY);""", """        event.register(DroneClient.KEY);
        event.register(RappelClient.KEY_ATTACH);
        event.register(RappelClient.KEY_FLIP);"""),
])

p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()
i = s.index('    "message.m6s.rappel.hint": (')
j = s.index("\n", s.index("),", i)) + 1
s = s[:i] + '''    "message.m6s.rappel.hint": ("Rappel: forward/back up and down · strafe along the wall, round corners · sprint faster · sneak drops fast · %s upside down · jump crashes through the window in front · tap %s to let go",
                                "레펠: 앞/뒤 오르내리기 · 좌우 벽 따라 이동(모서리도) · 달리기 빠르게 · 웅크리기 빠른 하강 · %s 거꾸로 · 점프로 앞 창문 돌입 · %s 짧게 눌러 놓기"),
    "message.m6s.rappel.hooking": ("Hooking the rope", "레펠 거는 중"),
    "message.m6s.rappel.cancelled": ("Rappel cancelled", "레펠 취소"),
    "key.m6s.rappel": ("Rappel (hold to hook on, tap to let go)", "레펠 걸기"),
    "key.m6s.rappel_flip": ("Rappel: upside down", "레펠 거꾸로 전환"),
''' + s[j:]


def rep(old, new):
    global s
    assert s.count(old) == 1, old[:90]
    s = s.replace(old, new)


rep('''    "message.m6s.barricade.weak_rappel": ("Weakened barricade · sprint at it to crash in", "약해진 바리케이드 · 달리기로 돌입할 수 있어요"),''',
    '''    "message.m6s.barricade.weak_rappel": ("Weakened barricade · jump to crash in", "약해진 바리케이드 · 점프로 돌입할 수 있어요"),''')
open(p, "w", encoding="utf-8").write(s)
print("client keys patched")
