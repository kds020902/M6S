ROOT = 'E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/'


def patch(path, pairs, root=ROOT):
    p = root + path
    s = open(p, encoding='utf-8').read()
    for a, b in pairs:
        n = s.count(a)
        assert n == 1, (path, n, a[:80])
        s = s.replace(a, b)
    open(p, 'w', encoding='utf-8', newline='\n').write(s)


# ---- drones: the scan replaces the instant mark
s = open(ROOT + 'drone/Drones.java', encoding='utf-8').read()
i = s.index('    /** Left click while driving: mark the enemy player or the hostage under the crosshair for the team, 4 s. */')
j = s.index('    // ---------------------------------------------------------------- the body left behind')
s = s[:i] + '''    /** Left click held on the camera: 1 s on the shared gauge, then the team's marker on what is under the crosshair. */
    private static void scanStart(ServerPlayer p) {
        DroneEntity d = driven(p);
        if (d == null || SCANS.containsKey(p.getUUID())) {
            return;
        }
        Vec3[] look = {d.lookVector()};
        SCANS.put(p.getUUID(), com.portvalkyrie.m6s.siege.HoldJob.gauged(p, look, SCAN, "drone_scan")
                .check(h -> {          // driving something else or nothing: stopped quietly; looked off: cancelled
                    if (driven(p) != d) {
                        return com.portvalkyrie.m6s.siege.HoldJob.End.DROPPED;
                    }
                    if (scanned(p, d) != null) {
                        look[0] = d.lookVector();    // staying on them, wherever they go
                        return null;
                    }
                    return d.lookVector().dot(look[0]) < 0.975 ? com.portvalkyrie.m6s.siege.HoldJob.End.CANCELLED : null;
                })
                .done(() -> {
                    scanStop(p, false);
                    Entity target = scanned(p, d);
                    if (target == null) {
                        ServerLevel level = p.serverLevel();
                        level.playSound(null, d.blockPosition(), SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.PLAYERS, 0.5f, 0.6f);
                        tell(p, "message.m6s.drone.no_target", ChatFormatting.GRAY);
                        return;
                    }
                    Pings.mark(p, target, target instanceof HostageEntity ? Pings.SPOT : Pings.ENEMY);
                    Scoreboard sb = p.server.getScoreboard();
                    Objective obj = sb.getObjective("cod_var");
                    if (target instanceof HostageEntity && obj != null && attacker(p.server, d, sb.hasPlayerScore("#hs_att", obj)
                            ? sb.getOrCreatePlayerScore("#hs_att", obj).getScore() : 0)) {
                        sb.getOrCreatePlayerScore("#hs_spot", obj).setScore(1);     // the datapack's intel, as the camera's sight gives it
                    }
                })
                .ended(e -> scanStop(p, e == com.portvalkyrie.m6s.siege.HoldJob.End.CANCELLED)));
    }

    private static void scanStop(ServerPlayer p, boolean cancelled) {
        com.portvalkyrie.m6s.siege.HoldJob<Vec3[]> j = SCANS.remove(p.getUUID());
        if (j != null) {
            j.closeGauge(cancelled);
        }
    }

    /** the enemy player or the hostage under the drone's crosshair, in sight within 32 */
    private static Entity scanned(ServerPlayer p, DroneEntity d) {
        ServerLevel level = p.serverLevel();
        Vec3 eye = d.getEyePosition();
        Vec3 end = eye.add(d.lookVector().scale(32));
        HitResult block = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, d));
        if (block.getType() != HitResult.Type.MISS) {
            end = block.getLocation();
        }
        AABB box = d.getBoundingBox().expandTowards(end.subtract(eye)).inflate(1);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(level, d, eye, end, box,
                e -> e != d && e != p && !e.isSpectator() && e.isPickable());
        Entity target = hit == null ? null : hit.getEntity();
        return target instanceof HostageEntity || target instanceof Player && Pings.enemy(p, target) ? target : null;
    }

''' + s[j:]
open(ROOT + 'drone/Drones.java', 'w', encoding='utf-8', newline='\n').write(s)

patch('drone/Drones.java', [
('''import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.DroneMessages;''',
'''import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.match.Pings;
import com.portvalkyrie.m6s.net.DroneMessages;'''),
(''' * The server side of R6 drones: who drives which drone, deploying and reconnecting, the driver's input and
 * pings, the body left behind''',
''' * The server side of R6 drones: who drives which drone, deploying and reconnecting, the driver's input and
 * scans, the body left behind'''),
('''    private static final Map<UUID, Long> LAST_PING = new HashMap<>();''',
'''    /** the left click held on an enemy or the hostage (the camera's look at last), each driver's; the ticks of it */
    private static final Map<UUID, com.portvalkyrie.m6s.siege.HoldJob<Vec3[]>> SCANS = new HashMap<>();
    private static final int SCAN = 20;'''),
('''    private static DroneEntity driven(ServerPlayer p) {''',
'''    public static DroneEntity driven(ServerPlayer p) {'''),
('''            case DroneMessages.Action.PING -> ping(p);''',
'''            case DroneMessages.Action.SCAN -> scanStart(p);
            case DroneMessages.Action.SCAN_OFF -> {
                com.portvalkyrie.m6s.siege.HoldJob<Vec3[]> j = SCANS.get(p.getUUID());
                if (j != null) {
                    j.stop(com.portvalkyrie.m6s.siege.HoldJob.End.CANCELLED);
                }
            }'''),
('''        MinecraftServer server = event.getServer();
        CONTROL.entrySet().removeIf(e -> {   // drivers whose drone or body is gone''',
'''        MinecraftServer server = event.getServer();
        new ArrayList<>(SCANS.values()).forEach(com.portvalkyrie.m6s.siege.HoldJob::tick);
        CONTROL.entrySet().removeIf(e -> {   // drivers whose drone or body is gone'''),
('''        if (event.getEntity() instanceof ServerPlayer p) {
            CONTROL.remove(p.getUUID());
            removeAll(p);
        }''',
'''        if (event.getEntity() instanceof ServerPlayer p) {
            CONTROL.remove(p.getUUID());
            SCANS.remove(p.getUUID());
            removeAll(p);
        }'''),
])

patch('net/DroneMessages.java', [
('''/** The drone's packets: who watches which drone, the driver's input, the driver's actions, team pings. */''',
'''/** The drone's packets: who watches which drone, the driver's input, the driver's actions. */'''),
('''    /** driver -> server: 0 back to the body, 1 next drone (or reconnect), 2 ping what the camera looks at */''',
'''    /** driver -> server: 0 back to the body, 1 next drone (or reconnect), 2 the scan's left click down, 3 let go */'''),
('''        public static final int PING = 2;
''', '''        public static final int SCAN = 2;
        public static final int SCAN_OFF = 3;
'''),
('''
    /** server -> the pinger's team: entity `id` is marked for `ticks` */
    public record Ping(int id, int ticks) {
        public static void encode(Ping m, FriendlyByteBuf b) {
            b.writeInt(m.id);
            b.writeVarInt(m.ticks);
        }

        public static Ping decode(FriendlyByteBuf b) {
            return new Ping(b.readInt(), b.readVarInt());
        }

        public static void handle(Ping m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> DroneClient.ping(m)));
            ctx.get().setPacketHandled(true);
        }
    }
''', ''),
])

patch('net/M6SNet.java', [
('private static final String VERSION = "11";', 'private static final String VERSION = "12";'),
('''        CHANNEL.registerMessage(4, DroneMessages.Ping.class, DroneMessages.Ping::encode, DroneMessages.Ping::decode,
                DroneMessages.Ping::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));''',
'''        CHANNEL.registerMessage(4, PingMessages.Mark.class, PingMessages.Mark::encode, PingMessages.Mark::decode,
                PingMessages.Mark::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));'''),
('''        CHANNEL.registerMessage(14, PryMessage.class, PryMessage::encode, PryMessage::decode, PryMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));''',
'''        CHANNEL.registerMessage(14, PryMessage.class, PryMessage::encode, PryMessage::decode, PryMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(15, PingMessages.Ask.class, PingMessages.Ask::encode, PingMessages.Ask::decode,
                PingMessages.Ask::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));'''),
])

patch('client/ClientSetup.java', [
('''        event.register(RappelClient.KEY_FLIP);
''', '''        event.register(RappelClient.KEY_FLIP);
        event.register(PingClient.KEY);
'''),
])

patch('client/DroneClient.java', [
(''' * movement input is held at zero, WASD / Space / mouse look go to the server every tick (Input), left click pings,
 * Shift goes back to the body, V reconnects or cycles. Also draws the HUD and the team's "!" ping markers.''',
''' * movement input is held at zero, WASD / Space / mouse look go to the server every tick (Input), left click held
 * scans (Drones; its gauge the shared one), Shift goes back to the body, V reconnects or cycles. Also draws the HUD.'''),
('''import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
''', ''),
('''import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
''', '''import net.minecraft.world.entity.Entity;
'''),
('''import com.mojang.blaze3d.vertex.PoseStack;
''', ''),
('''import net.minecraftforge.client.event.RenderLevelStageEvent;
''', ''),
('''import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;''', '''import java.util.Set;'''),
('''    private static boolean shiftWas = true;
    private static long lastPing;
    private static final Map<Integer, Long> MARKS = new HashMap<>();
''', '''    private static boolean shiftWas = true;
    private static boolean attackWas = true;
'''),
('''        shiftWas = true;   // the Shift used to sneak just now is not a "go back"
''', '''        shiftWas = true;   // the Shift used to sneak just now is not a "go back"
        attackWas = true;  // nor a click held from before a scan
'''),
('''    public static void ping(DroneMessages.Ping m) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        MARKS.put(m.id(), mc.level.getGameTime() + m.ticks());
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL.value(), 1.7f, 0.7f));
    }

''', ''),
('''        shiftWas = shift;
        float forward =''', '''        shiftWas = shift;
        boolean attack = mc.options.keyAttack.isDown();
        if (attack != attackWas) {
            M6SNet.sendToServer(new DroneMessages.Action(attack ? DroneMessages.Action.SCAN : DroneMessages.Action.SCAN_OFF));
        }
        attackWas = attack;
        float forward ='''),
('''    /** No shooting, swinging or using with the body; left click pings instead. */''',
'''    /** No shooting, swinging or using with the body; left click scans instead (read in onTick, held). */'''),
('''        event.setSwingHand(false);
        Minecraft mc = Minecraft.getInstance();
        if (event.isAttack() && mc.level != null && mc.level.getGameTime() - lastPing >= 20) {
            lastPing = mc.level.getGameTime();
            M6SNet.sendToServer(new DroneMessages.Action(DroneMessages.Action.PING));
        }
    }''', '''        event.setSwingHand(false);
    }'''),
('''        if (event.getLevel().isClientSide()) {
            stop();
            MARKS.clear();
        }''', '''        if (event.getLevel().isClientSide()) {
            stop();
        }'''),
('''    // ---------------------------------------------------------------- HUD and pings
''', '''    // ---------------------------------------------------------------- HUD
'''),
])
s = open(ROOT + 'client/DroneClient.java', encoding='utf-8').read()
i = s.index('    /** "!" over what the team pinged, seen through walls for 4 s. */')
s = s[:i].rstrip() + '\n}\n'
open(ROOT + 'client/DroneClient.java', 'w', encoding='utf-8', newline='\n').write(s)

patch('make_siege_assets.py', [
('''    "hud.m6s.drone.controls": ("WASD move · Space jump · Left click ping · Shift back · %s next drone",
                               "WASD 이동 · Space 점프 · 좌클릭 표시 · Shift 복귀 · %s 다음 드론"),''',
'''    "hud.m6s.drone.controls": ("WASD move · Space jump · Hold left click scan · Shift back · %s next drone",
                               "WASD 이동 · Space 점프 · 좌클릭 꾹 스캔 · Shift 복귀 · %s 다음 드론"),
    "hud.m6s.gauge.drone_scan": ("Scanning", "스캔 중"),
    "message.m6s.drone.no_target": ("Nothing detected", "감지된 대상 없음"),
    "key.m6s.ping": ("Ping", "핑"),'''),
], root='E:/CurseForge/m6s-mod/tools/')

patch('m6s_audit.py', [
('''    want += ["hud.m6s.gauge.trap",''',
'''    want += ["hud.m6s.gauge.drone_scan", "message.m6s.drone.no_target", "key.m6s.ping"]
    want += ["hud.m6s.gauge.trap",'''),
], root='E:/CurseForge/m6s-mod/tools/')
print('ok')
