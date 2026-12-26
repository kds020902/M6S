package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * A hostage mode C4 standing by: the user's clip as a quiet loop (tools/make_siege_sounds.py, c4_idle_loop), from where
 * the C4 is, to listeners within a few blocks. One instance per C4, like the jammer's hum (JamClient):
 * <ul>
 *   <li>which C4s: the server says so as this client begins to see one (C4MarkMessage; the tag is the server's). The
 *   entity is superbwarfare's and is only ever looked up by id and checked by its registry name: no class of that mod
 *   is touched, and without the mod nothing is ever marked;</li>
 *   <li>started once, when the listener is within {@link #START} of it and it has no instance; never restarted by a
 *   packet or a tick while that instance plays;</li>
 *   <li>stopped when the C4 is gone from this client (blown, removed, out of view, its chunk unloaded) or the listener
 *   is beyond {@link #END}; all of them with the world or the connection.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class C4IdleClient extends AbstractTickableSoundInstance {
    private static final ResourceLocation C4 = new ResourceLocation("superbwarfare", "c4");
    /** sounds.json gives the loop 8 blocks; it starts just outside that and ends a little further */
    private static final double START = 9, END = 12;
    /** ticks a mark waits for its entity (the mark can come a moment before the client has it) */
    private static final int WAIT = 100;
    /** entity id -> ticks waited for it so far, or -1 once it has been seen */
    private static final Map<Integer, Integer> MARKED = new HashMap<>();
    private static final Map<Integer, C4IdleClient> PLAYING = new HashMap<>();

    private final Entity c4;

    private C4IdleClient(Entity c4) {
        super(M6S.C4_IDLE.get(), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());   // the blast's category
        this.c4 = c4;
        looping = true;
        delay = 0;
        volume = 0.4f;
        pitch = 1f;
        x = c4.getX();
        y = c4.getY();
        z = c4.getZ();
    }

    @Override
    public void tick() {
        Entity listener = Minecraft.getInstance().getCameraEntity();
        if (c4.isRemoved() || listener == null || listener.distanceToSqr(c4) > END * END) {
            stop();
            return;
        }
        x = c4.getX();
        y = c4.getY();
        z = c4.getZ();
    }

    /** the server: entity `id` is a hostage mode C4 */
    public static void mark(int id) {
        MARKED.putIfAbsent(id, 0);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (mc.level == null) {
            MARKED.clear();
            PLAYING.clear();       // the sound engine has stopped everything with the world
            return;
        }
        if (mc.isPaused() || MARKED.isEmpty() || mc.level.getGameTime() % 5 != 0) {
            return;
        }
        PLAYING.values().removeIf(AbstractTickableSoundInstance::isStopped);
        Entity listener = mc.getCameraEntity();
        for (Iterator<Map.Entry<Integer, Integer>> it = MARKED.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Integer, Integer> m = it.next();
            Entity e = mc.level.getEntity(m.getKey());
            if (e == null || e.isRemoved()) {
                // gone (its loop has stopped itself), or not here yet: a mark is kept WAIT ticks for an entity never seen
                if (m.getValue() < 0 || m.getValue() + 5 > WAIT) {
                    it.remove();
                } else {
                    m.setValue(m.getValue() + 5);
                }
                continue;
            }
            if (!C4.equals(ForgeRegistries.ENTITY_TYPES.getKey(e.getType()))) {   // not a C4 at all: never ours
                it.remove();
                continue;
            }
            m.setValue(-1);
            if (listener != null && !PLAYING.containsKey(m.getKey()) && listener.distanceToSqr(e) < START * START) {
                C4IdleClient s = new C4IdleClient(e);
                PLAYING.put(m.getKey(), s);
                mc.getSoundManager().play(s);
            }
        }
    }

    private static void clear() {
        Minecraft mc = Minecraft.getInstance();
        for (C4IdleClient s : PLAYING.values()) {
            mc.getSoundManager().stop(s);
        }
        PLAYING.clear();
        MARKED.clear();
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            clear();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }
}
