package com.portvalkyrie.m6s.client;

import com.mojang.logging.LogUtils;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.KnifeMessage;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.ShieldBashMessage;
import com.portvalkyrie.m6s.rappel.Rappel;
import com.portvalkyrie.m6s.siege.Knife;
import com.portvalkyrie.m6s.siege.Siege;
import com.tacz.guns.api.item.IGun;
import me.xjqsh.lrtactical.api.LrTacticalAPI;
import me.xjqsh.lrtactical.api.item.IMeleeWeapon;
import me.xjqsh.lrtactical.api.melee.MeleeAction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 근접 키(V)로 적을 치는 쪽: 근접 무기를 잠깐 꺼내 휘두르고 들고 있던 총으로 돌아옴. 피해는 서버가 줌 (siege/Knife) */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class KnifeClient {
    /** 휘두르기를 기다리는 한도, 총으로 돌아오기까지의 틱 */
    private static final int SWING = 4, BACK = 14;
    private static int tick = -1;
    private static int back;
    private static int from, slot;
    private static boolean swung;
    private static LocalPlayer who;

    private KnifeClient() {
    }

    /** 키를 눌렀을 때. true면 총 근접은 하지 않음 */
    public static boolean press() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.screen != null || !Knife.able(p) || DroneClient.away() || Rappel.CLIENT.containsKey(p.getId())) {
            return false;
        }
        // 방패 착용 중엔 칼 대신 오로지 방패 밀치기만 수행
        ItemStack main = p.getMainHandItem(), off = p.getOffhandItem();
        ItemStack shield = main.is(Siege.FLARE.get()) || main.is(Siege.TOWER.get()) ? main
                : off.is(Siege.FLARE.get()) || off.is(Siege.TOWER.get()) ? off : ItemStack.EMPTY;
        if (!shield.isEmpty()) {
            if (!(shield.is(Siege.TOWER.get()) && shield.hasTag() && shield.getTag().getBoolean("Extended"))) {
                ShieldFirstPersonClient.triggerBash();
                M6SNet.sendToServer(new ShieldBashMessage());
            }
            return true;
        }
        if (tick >= 0) {
            return true;                 // 휘두르는 중
        }
        ItemStack held = p.getMainHandItem();
        int at = Knife.slot(p);
        if (at < 0 || IGun.getIGunOrNull(held) == null && IMeleeWeapon.of(held) == null) {
            return false;
        }
        LivingEntity t = Knife.look(p);
        if (t == null) {
            return false;
        }
        who = p;
        from = p.getInventory().selected;
        slot = at;
        tick = 0;
        swung = false;
        back = BACK + IMeleeWeapon.of(p.getInventory().getItem(at)).getAttackDelay(p, p.getInventory().getItem(at), MeleeAction.LEFT, 0);
        p.getInventory().selected = at;
        M6SNet.sendToServer(new KnifeMessage(t.getId(), at));
        return true;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || tick < 0) {
            return;
        }
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || p != who) {
            tick = -1;
            who = null;
            return;
        }
        tick++;
        // 그사이 직접 다른 칸을 고르면 되돌리지 않음
        boolean mine = p.isAlive() && p.getInventory().selected == slot;
        // 꺼낸 무기의 모션이 준비된 뒤에 휘두름 (보통 2틱째)
        if (mine && !swung && (tick >= SWING || ready(p.getMainHandItem()))) {
            swung = true;
            swing(p);
        }
        if (mine && tick == back) {
            p.getInventory().selected = from;
        }
        if (tick >= Math.max(back, Knife.COOLDOWN)) {
            tick = -1;
            who = null;
        }
    }

    /** V 공격 중인지: 무기 바꾸는 모션을 기다리지 않음 (KnifeDrawMixin) */
    public static boolean quick() {
        return tick >= 0 && tick <= back;
    }

    private static boolean ready(ItemStack stack) {
        return LrTacticalAPI.getMeleeDisplay(stack).map(d -> d.getStateMachine() == null || d.getStateMachine().isInitialized()).orElse(true);
    }

    private static void swing(LocalPlayer p) {
        ItemStack stack = p.getMainHandItem();
        String action = MeleeAction.LEFT.getId();
        // TaCZ 안에 든 라이브러리 형식이라 이름으로 부름
        var renderer = IClientItemExtensions.of(stack).getCustomRenderer();
        try {
            renderer.getClass().getMethod("triggerAnimation", ItemStack.class, String.class).invoke(renderer, stack, action);
        } catch (ReflectiveOperationException e) {
            LogUtils.getLogger().debug("M6S: no melee animation for {}", stack, e);
        }
        p.swing(InteractionHand.MAIN_HAND);
        LrTacticalAPI.getMeleeDisplay(stack).ifPresent(d -> {
            var id = d.getSounds().get(action);
            if (id != null) {
                p.level().playLocalSound(p.getX(), p.getEyeY(), p.getZ(), SoundEvent.createVariableRangeEvent(id), SoundSource.PLAYERS, 1f, 1f, false);
            }
        });
    }
}
