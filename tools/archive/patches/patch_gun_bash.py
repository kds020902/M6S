"""One-off: TACZ's gun melee (the V bash) knocks a barricade once, like a punch, when the bash lands."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/siege/"


def patch(path, pairs):
    s = open(J + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(J + path, "w", encoding="utf-8").write(s)


patch("SiegeEvents.java", [
    ("""    /** Carrying the hostage you can only fire a pistol. */""",
     """    /**
     * TACZ's gun melee (the bash, V): TACZ posts this once per bash it accepts (cooldowns passed), on the server, before
     * the hit lands after the gun's prep time. One barricade hit when it lands (Melee.bash), within the gun's melee
     * distance (at least 2.5). The gun's own hit on entities is TACZ's and goes on as normal.
     */
    @SubscribeEvent
    public static void onGunMelee(GunMeleeEvent event) {
        if (event.getLogicalSide() != LogicalSide.SERVER || !(event.getShooter() instanceof ServerPlayer player)) {
            return;
        }
        ItemStack gun = event.getGunItemStack();
        IGun iGun = IGun.getIGunOrNull(gun);
        float reach = 2.5f;
        int delay = 0;
        if (iGun != null) {
            GunMeleeData melee = TimelessAPI.getCommonGunIndex(iGun.getGunId(gun)).map(i -> i.getGunData().getMeleeData()).orElse(null);
            if (melee != null) {
                reach = Math.max(reach, melee.getDistance());
                if (melee.getDefaultMeleeData() != null) {
                    reach = Math.max(reach, melee.getDefaultMeleeData().getDistance());
                    delay = Math.round(melee.getDefaultMeleeData().getPrepTime() * 20);
                }
            }
        }
        Melee.bash(player, Math.min(reach, 4f), Math.max(0, Math.min(delay, 20)));
    }

    /** Carrying the hostage you can only fire a pistol. */"""),
    ("""import com.tacz.guns.api.event.common.GunShootEvent;""", """import com.tacz.guns.api.event.common.GunMeleeEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import com.tacz.guns.resource.pojo.data.gun.GunMeleeData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.LogicalSide;"""),
])
patch("Melee.java", [
    (""" * {@link #swing} for every swing; a plain punch on a barricade comes through
 * {@link GadgetEvents#onLeftClickBlock}.
 */""", """ * {@link #swing} for every swing; a plain punch on a barricade comes through
 * {@link GadgetEvents#onLeftClickBlock}; a TACZ gun bash through {@link #bash} (SiegeEvents.onGunMelee).
 */"""),
    ("""    public static void hit(ServerLevel level, ServerPlayer player, BlockPos pos) {""",
     """    /** bashes waiting for their prep time: player -> {game time it lands, reach} */
    private static final Map<UUID, double[]> BASH = new HashMap<>();

    /**
     * A gun bash: `delay` ticks on (when it lands), one hit on the barricade the player then looks at within `reach`.
     * One bash, one hit (a second bash before the first lands replaces it, as TACZ's cooldown allows only one).
     */
    public static void bash(ServerPlayer player, float reach, int delay) {
        if (player.isSpectator() || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        if (delay <= 0) {
            bashNow(level, player, reach);
        } else {
            BASH.put(player.getUUID(), new double[]{level.getGameTime() + delay, reach});
        }
    }

    private static void bashNow(ServerLevel level, ServerPlayer player, double reach) {
        Vec3 eye = player.getEyePosition();
        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(reach)), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.BLOCK && level.getBlockState(hit.getBlockPos()).getBlock() instanceof BarricadeBlock) {
            LAST.put(player.getUUID(), level.getGameTime());
            Breakables.damage(level, hit.getBlockPos(), BARRICADE + 0.01f);
        }
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onTick(net.minecraftforge.event.TickEvent.PlayerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)
                || !(p.level() instanceof ServerLevel level)) {
            return;
        }
        double[] b = BASH.get(p.getUUID());
        if (b != null && level.getGameTime() >= b[0]) {
            BASH.remove(p.getUUID());
            if (p.isAlive()) {
                bashNow(level, p, b[1]);
            }
        }
    }

    public static void hit(ServerLevel level, ServerPlayer player, BlockPos pos) {"""),
    ("""public final class Melee {""", """@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = com.portvalkyrie.m6s.M6S.MODID, bus = net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus.FORGE)
public final class Melee {"""),
])
print("gun bash patched")
