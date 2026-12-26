package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.M6S;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;

/**
 * M6S's one channel: deploy start/stop (to everyone who can see the player), the drone's, the rappel's and the detonator's packets.
 * 21: DeployMessage carries its attempt, CueMessage (28) is new (the siege sounds' bundles, client/SoundCues).
 * 22: no packet changed; the cluster charge waits for the detonator (ChargeMessages.Detonate takes its kind), ChargeEntity's
 * synced state has DRILLING and FIRING, and two entity types are new (m6s:cluster_grenade, m6s:cluster_drill).
 * 23: C4MarkMessage (29) is new (which C4 is the hostage mode's, for its standing-by loop, client/C4IdleClient); three
 * sound events are new and three are gone (the registry is synced).
 * 24: the security cameras: CctvMessages (30-34), PingMessages.Spotted (35) and Clear (36) are new, PingMessages.Mark
 * carries the gadget's item; three blocks and a block entity type are new (m6s:cctv, cctv_pole, cctv_arm).
 * 25: KitMessage (37) is new (a plate being taken from an armour pack, a Kona station being taken up: client/KitClient);
 * two items, two entity types and twelve sound events are new (m6s:armor_pack, m6s:kona_station), Cues has four more sets.
 * Still 25 (2026-11-16, Mira's Black Mirror): no packet changed. One block, one block entity type, one item and six sound
 * events are new (m6s:black_mirror; the registries are synced), Cues has one more set at its end (MIRROR_SET), and the
 * point a CueMessage of that set carries also says where the mirror goes (BlackMirror.cuePoint).
 * 26 (2026-11-16, Finka's Adrenal Surge and Ash's rounds): AbilityMessages.Surge (38) and Status (39) are new; one item
 * (m6s:adrenal_surge) and three sound events are new.
 * 28 (2026-11-17, the Black Mirror's melee): MirrorPunchMessage (42, client -> server) is new: the one left click on a
 * mirror's cell an adventure-mode client never sends itself (Melee.punch).
 * 29 (2026-11-18, the Siege-only keys): GadgetKeyMessages.Key (43, client -> server: a gadget / drone / weapon key down
 * or up) and GadgetKeyMessages.State (44, server -> client: what to do with what the server just put in the hand) are
 * new (siege/GadgetKeys, client/GadgetKeyClient).
 */
public final class M6SNet {
    private static final String VERSION = "37";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(new ResourceLocation(M6S.MODID, "main"),
            () -> VERSION, VERSION::equals, VERSION::equals);

    private M6SNet() {
    }

    public static void register() {
        CHANNEL.registerMessage(0, DeployMessage.class, DeployMessage::encode, DeployMessage::decode, DeployMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(1, DroneMessages.View.class, DroneMessages.View::encode, DroneMessages.View::decode,
                DroneMessages.View::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(2, DroneMessages.Input.class, DroneMessages.Input::encode, DroneMessages.Input::decode,
                DroneMessages.Input::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(3, DroneMessages.Action.class, DroneMessages.Action::encode, DroneMessages.Action::decode,
                DroneMessages.Action::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(4, PingMessages.Mark.class, PingMessages.Mark::encode, PingMessages.Mark::decode,
                PingMessages.Mark::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(5, RappelMessages.Sync.class, RappelMessages.Sync::encode, RappelMessages.Sync::decode,
                RappelMessages.Sync::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(6, RappelMessages.Input.class, RappelMessages.Input::encode, RappelMessages.Input::decode,
                RappelMessages.Input::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(7, ShakeMessage.class, ShakeMessage::encode, ShakeMessage::decode, ShakeMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(8, RappelMessages.Action.class, RappelMessages.Action::encode, RappelMessages.Action::decode,
                RappelMessages.Action::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(9, ShieldMessages.Pick.class, ShieldMessages.Pick::encode, ShieldMessages.Pick::decode,
                ShieldMessages.Pick::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(10, ShieldMessages.Fold.class, ShieldMessages.Fold::encode, ShieldMessages.Fold::decode,
                ShieldMessages.Fold::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(11, ChargeMessages.Detonate.class, ChargeMessages.Detonate::encode, ChargeMessages.Detonate::decode,
                ChargeMessages.Detonate::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(12, GaugeMessage.class, GaugeMessage::encode, GaugeMessage::decode, GaugeMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(13, VaultMessage.class, VaultMessage::encode, VaultMessage::decode, VaultMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(14, PryMessage.class, PryMessage::encode, PryMessage::decode, PryMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(15, PingMessages.Ask.class, PingMessages.Ask::encode, PingMessages.Ask::decode,
                PingMessages.Ask::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(16, RoundMessage.class, RoundMessage::encode, RoundMessage::decode, RoundMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(17, SpectateMessages.Show.class, SpectateMessages.Show::encode, SpectateMessages.Show::decode,
                SpectateMessages.Show::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(18, SpectateMessages.Step.class, SpectateMessages.Step::encode, SpectateMessages.Step::decode,
                SpectateMessages.Step::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(19, SledgeMessages.Swing.class, SledgeMessages.Swing::encode, SledgeMessages.Swing::decode,
                SledgeMessages.Swing::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(20, SledgeMessages.Swung.class, SledgeMessages.Swung::encode, SledgeMessages.Swung::decode,
                SledgeMessages.Swung::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(21, LeanMessages.Controls.class, LeanMessages.Controls::encode, LeanMessages.Controls::decode,
                LeanMessages.Controls::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(22, LeanMessages.Ask.class, LeanMessages.Ask::encode, LeanMessages.Ask::decode,
                LeanMessages.Ask::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(23, LeanMessages.Sync.class, LeanMessages.Sync::encode, LeanMessages.Sync::decode,
                LeanMessages.Sync::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(24, InteractMessage.class, InteractMessage::encode, InteractMessage::decode, InteractMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(25, HoleMessage.class, HoleMessage::encode, HoleMessage::decode, HoleMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(26, RangeMessage.class, RangeMessage::encode, RangeMessage::decode, RangeMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(27, SledgeMessages.Rejected.class, SledgeMessages.Rejected::encode, SledgeMessages.Rejected::decode,
                SledgeMessages.Rejected::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(28, CueMessage.class, CueMessage::encode, CueMessage::decode, CueMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(29, C4MarkMessage.class, C4MarkMessage::encode, C4MarkMessage::decode, C4MarkMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(30, CctvMessages.View.class, CctvMessages.View::encode, CctvMessages.View::decode, CctvMessages.View::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(31, CctvMessages.Control.class, CctvMessages.Control::encode, CctvMessages.Control::decode,
                CctvMessages.Control::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(32, CctvMessages.Rot.class, CctvMessages.Rot::encode, CctvMessages.Rot::decode, CctvMessages.Rot::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(33, CctvMessages.Static.class, CctvMessages.Static::encode, CctvMessages.Static::decode,
                CctvMessages.Static::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(34, CctvMessages.Look.class, CctvMessages.Look::encode, CctvMessages.Look::decode, CctvMessages.Look::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(35, PingMessages.Spotted.class, PingMessages.Spotted::encode, PingMessages.Spotted::decode,
                PingMessages.Spotted::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(36, PingMessages.Clear.class, PingMessages.Clear::encode, PingMessages.Clear::decode,
                PingMessages.Clear::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(37, KitMessage.class, KitMessage::encode, KitMessage::decode, KitMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(38, AbilityMessages.Surge.class, AbilityMessages.Surge::encode, AbilityMessages.Surge::decode,
                AbilityMessages.Surge::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(39, AbilityMessages.Status.class, AbilityMessages.Status::encode, AbilityMessages.Status::decode,
                AbilityMessages.Status::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        // 27 (2026-11-16): the Siege mode of the players one sees (match/SiegeMode), a shield's pinned free placement
        // (its set-down), and the pick-up and fold now carry the shield's id and free pose
        CHANNEL.registerMessage(40, ModeMessage.class, ModeMessage::encode, ModeMessage::decode, ModeMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(41, ShieldMessages.Plan.class, ShieldMessages.Plan::encode, ShieldMessages.Plan::decode,
                ShieldMessages.Plan::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        // 28 (2026-11-17): a punch on a Black Mirror from a client in adventure mode (client/MirrorPunchClient)
        CHANNEL.registerMessage(42, MirrorPunchMessage.class, MirrorPunchMessage::encode, MirrorPunchMessage::decode,
                MirrorPunchMessage::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        // 29 (2026-11-18): the Siege gadget keys (siege/GadgetKeys)
        CHANNEL.registerMessage(43, GadgetKeyMessages.Key.class, GadgetKeyMessages.Key::encode, GadgetKeyMessages.Key::decode,
                GadgetKeyMessages.Key::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(44, GadgetKeyMessages.State.class, GadgetKeyMessages.State::encode, GadgetKeyMessages.State::decode,
                GadgetKeyMessages.State::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        // 33 (2026-12-24): 전술 단말기 (match/SiegeLobby)
        CHANNEL.registerMessage(45, TerminalMessages.State.class, TerminalMessages.State::encode, TerminalMessages.State::decode,
                TerminalMessages.State::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(46, TerminalMessages.Act.class, TerminalMessages.Act::encode, TerminalMessages.Act::decode,
                TerminalMessages.Act::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        // 34 (2026-12-25): 근접 키의 근접 무기 공격 (siege/Knife)
        CHANNEL.registerMessage(47, KnifeMessage.class, KnifeMessage::encode, KnifeMessage::decode,
                KnifeMessage::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        // 35 (2026-12-25): 느리게 걷기 중인지 (match/Footsteps)
        CHANNEL.registerMessage(48, SlowWalkMessage.class, SlowWalkMessage::encode, SlowWalkMessage::decode,
                SlowWalkMessage::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        // 36 (2026-12-25): 근접 두 번을 맞아 넘을 수 있는 바리케이드 (siege/BarricadeFists)
        CHANNEL.registerMessage(49, WeakBarricadeMessage.class, WeakBarricadeMessage::encode, WeakBarricadeMessage::decode,
                WeakBarricadeMessage::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        // 37 (2026-12-26): 방패 착용 중 V키 방패 밀치기
        CHANNEL.registerMessage(50, ShieldBashMessage.class, ShieldBashMessage::encode, ShieldBashMessage::decode,
                ShieldBashMessage::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
    }

    /** 그 사람과, 그 사람이 보이는 모두에게 */
    public static void sendAround(ServerPlayer player, Object msg) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), msg);
    }

    public static void sendTo(ServerPlayer player, Object msg) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), msg);
    }

    public static void sendToServer(Object msg) {
        CHANNEL.sendToServer(msg);
    }
}
