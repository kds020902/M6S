package com.portvalkyrie.m6s.match;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.TerminalMessages;
import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 시즈 로비의 경기 준비와 전술 단말기 (서버 쪽).
 * 순서: 발판에서 시작 -> 팀 편성 -> 맵 투표 20초 -> 오퍼레이터 선택 30초 -> 데이터팩 siege:match로 출격.
 * 팀은 5명까지, 인원 차이는 1명까지, 나머지는 관전함. 경기 중에 온 사람과 관전자는 다음 경기부터 참가함.
 * 직접 고르면 확정되어 팀원이 못 고름. 고르지 않은 사람은 남은 오퍼레이터가 임시로 배정되고, 팀원이 그걸 고르면 서로 바뀜.
 * 데이터팩과는 태그(sl_lobby, sl_play, sl_spec, hs_in, hs_att, hs_def)와 점수(sl, cod_var, sl_*, hs_ab, hs_sg)로 이어짐.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SiegeLobby {
    public static final int TEAM = 5, VOTE_TICKS = 400, PICK_TICKS = 600, RUSH = 60;
    /** 단말기가 지금 할 수 있는 일 */
    public static final int NONE = 0, FREE = 1, VOTE = 2, PICK = 3, PLAN = 4, PRACTICE = 5, LOCKED = 6, WATCH = 7;
    /** 단말기에서 오는 요청 */
    public static final int DO_OP = 0, DO_SUB = 1, DO_VOTE = 2, DO_READY = 3, DO_SIDE = 4, DO_CLOSE = 5, DO_SUB2 = 6;
    private static final String LOBBY = "sl_lobby", PLAY = "sl_play", SPEC = "sl_spec";

    /** 로비에서 준비 중인 경기 */
    private static final class Session {
        final int mode;          // 3 팀전, 4 AI전
        int phase = VOTE, left = VOTE_TICKS;
        final List<UUID> att = new ArrayList<>(), def = new ArrayList<>(), spec = new ArrayList<>();
        final Map<UUID, Integer> votes = new HashMap<>();
        final Set<UUID> ready = new HashSet<>();
        final ServerBossEvent bar = new ServerBossEvent(Component.empty(), BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.PROGRESS);

        Session(int mode) {
            this.mode = mode;
        }

        int side(UUID id) {
            return att.contains(id) ? Operators.ATT : def.contains(id) ? Operators.DEF : 0;
        }

        int playing() {
            return att.size() + def.size();
        }
    }

    private static Session session;
    /** 진행 중인 경기의 참가자와 팀 (1 레드, 2 블루) */
    private static final Map<UUID, Integer> ROSTER = new HashMap<>();
    /** 서버가 켜진 뒤 명단을 알고 있는지. 경기 중에 서버가 다시 켜졌으면 sl_play 태그로 다시 만듦 */
    private static boolean known, live;
    private static int filled = -1;
    /** 지난 경기에서 관전만 한 사람: 다음 편성에서 먼저 들어감 */
    private static final Set<UUID> WAITED = new HashSet<>();
    /** 오퍼레이터를 직접 확정한 사람 -> 그때의 진영. 공수가 바뀌면 다시 골라야 함 */
    private static final Map<UUID, Integer> CHOSEN = new HashMap<>();
    private static final Set<UUID> OPEN = new HashSet<>();
    private static final Map<UUID, Integer> AWAY = new HashMap<>();

    private SiegeLobby() {
    }

    // ---------------------------------------------------------------- 점수·명령 도우미

    public static int score(MinecraftServer s, String who, String obj) {
        Scoreboard sb = s.getScoreboard();
        Objective o = sb.getObjective(obj);
        return o != null && sb.hasPlayerScore(who, o) ? sb.getOrCreatePlayerScore(who, o).getScore() : 0;
    }

    static void set(MinecraftServer s, String who, String obj, int v) {
        Scoreboard sb = s.getScoreboard();
        Objective o = sb.getObjective(obj);
        if (o == null && ("hs_sg2".equals(obj) || "sl_as2".equals(obj) || "sl_ds2".equals(obj))) {
            o = sb.addObjective(obj, net.minecraft.world.scores.criteria.ObjectiveCriteria.DUMMY,
                    Component.literal(obj), net.minecraft.world.scores.criteria.ObjectiveCriteria.RenderType.INTEGER);
        }
        if (o != null) {
            sb.getOrCreatePlayerScore(who, o).setScore(v);
        }
    }

    private static int score(ServerPlayer p, String obj) {
        return score(p.server, p.getScoreboardName(), obj);
    }

    private static void set(ServerPlayer p, String obj, int v) {
        set(p.server, p.getScoreboardName(), obj, v);
    }

    private static void run(MinecraftServer s, String cmd) {
        s.getCommands().performPrefixedCommand(s.createCommandSourceStack().withSuppressedOutput().withPermission(2), cmd);
    }

    private static void runAs(ServerPlayer p, String cmd) {
        p.server.getCommands().performPrefixedCommand(p.createCommandSourceStack().withSuppressedOutput().withPermission(2), cmd);
    }

    private static ServerPlayer player(MinecraftServer s, UUID id) {
        return s.getPlayerList().getPlayer(id);
    }

    private static boolean has(ServerPlayer p, String tag) {
        return p.getTags().contains(tag);
    }

    private static List<ServerPlayer> players(MinecraftServer s) {
        return new ArrayList<>(s.getPlayerList().getPlayers());
    }

    private static Component tag(Component c) {
        return Component.empty().append(Component.translatable("message.m6s.siege.tag").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)).append(c);
    }

    private static void say(ServerPlayer p, String key, Object... args) {
        p.sendSystemMessage(tag(Component.translatable(key, args)));
    }

    private static void deny(ServerPlayer p, String key, Object... args) {
        p.displayClientMessage(Component.translatable(key, args).withStyle(ChatFormatting.RED), true);
        p.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.MASTER, 0.6f, 0.7f);
    }

    private static void title(ServerPlayer p, Component a, Component b) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(5, 40, 10));
        p.connection.send(new ClientboundSetSubtitleTextPacket(b));
        p.connection.send(new ClientboundSetTitleTextPacket(a));
    }

    private static Component sideName(int side) {
        return Component.translatable(side == Operators.ATT ? "terminal.m6s.att" : "terminal.m6s.def")
                .withStyle(side == Operators.ATT ? ChatFormatting.GOLD : ChatFormatting.AQUA);
    }

    private static Component mapName(int map) {
        return Component.translatable("terminal.m6s.map." + map);
    }

    // ---------------------------------------------------------------- 지금 상태

    private static boolean matchOn(MinecraftServer s) {
        int mode = score(s, "#mode", "cod_var");
        return score(s, "#running", "cod_var") == 1 && (mode == 3 || mode == 4);
    }

    static int context(ServerPlayer p) {
        MinecraftServer s = p.server;
        if (matchOn(s) && has(p, "hs_in")) {
            return score(s, "#hs_phase", "cod_var") == Rounds.PLAN && !has(p, "hs_dead") ? PLAN : LOCKED;
        }
        if (has(p, "hs_tour") && score(s, "#running", "cod_var") == 2 && score(s, "#mode", "cod_var") == 9) {
            return PRACTICE;
        }
        if (has(p, LOBBY)) {
            if (session != null) {
                if (session.side(p.getUUID()) != 0) {
                    return session.phase;
                }
                if (session.spec.contains(p.getUUID())) {
                    return WATCH;
                }
            }
            return FREE;
        }
        return NONE;
    }

    static int side(ServerPlayer p) {
        int ctx = context(p);
        if (ctx == PLAN || ctx == LOCKED) {
            return has(p, "hs_att") ? Operators.ATT : has(p, "hs_def") ? Operators.DEF : 0;
        }
        if (session != null && session.side(p.getUUID()) != 0) {
            return session.side(p.getUUID());
        }
        return score(p, "sl_side") == Operators.DEF ? Operators.DEF : Operators.ATT;
    }

    private static int op(ServerPlayer p, int side) {
        int ctx = context(p);
        int v = score(p, ctx == PLAN || ctx == LOCKED ? "hs_ab" : side == Operators.ATT ? "sl_aa" : "sl_da");
        return Operators.of(v, side) ? v : 0;
    }

    private static int sub(ServerPlayer p, int side) {
        int ctx = context(p);
        return Operators.fitSub(op(p, side), score(p, ctx == PLAN || ctx == LOCKED ? "hs_sg" : side == Operators.ATT ? "sl_as" : "sl_ds"));
    }

    private static int sub2(ServerPlayer p, int side) {
        int ctx = context(p), o = op(p, side);
        return Operators.fitSub2(o, sub(p, side), score(p, ctx == PLAN || ctx == LOCKED ? "hs_sg2" : side == Operators.ATT ? "sl_as2" : "sl_ds2"));
    }

    private static boolean chosen(ServerPlayer p, int side) {
        return CHOSEN.getOrDefault(p.getUUID(), 0) == side;
    }

    /** 같은 팀원이 가진 오퍼레이터 (임시 배정 포함) */
    private static Map<Integer, ServerPlayer> held(ServerPlayer p, int side) {
        Map<Integer, ServerPlayer> out = new HashMap<>();
        int ctx = context(p);
        if (ctx == PLAN || ctx == LOCKED) {
            String t = side == Operators.ATT ? "hs_att" : "hs_def";
            for (ServerPlayer q : players(p.server)) {
                if (q != p && has(q, "hs_in") && has(q, t)) {
                    out.put(score(q, "hs_ab"), q);
                }
            }
        } else if (session != null && session.side(p.getUUID()) == side) {
            for (UUID id : side == Operators.ATT ? session.att : session.def) {
                ServerPlayer q = player(p.server, id);
                if (q != null && q != p) {
                    out.put(score(q, side == Operators.ATT ? "sl_aa" : "sl_da"), q);
                }
            }
        }
        return out;
    }

    /** 팀원이 확정해서 못 고르는 오퍼레이터와 그 사람 이름 */
    private static Map<Integer, String> taken(ServerPlayer p, int side) {
        Map<Integer, String> out = new HashMap<>();
        held(p, side).forEach((id, q) -> {
            if (chosen(q, side)) {
                out.put(id, q.getScoreboardName());
            }
        });
        return out;
    }

    private static void write(ServerPlayer p, int side, int op, int sub, int sub2) {
        set(p, side == Operators.ATT ? "sl_aa" : "sl_da", op);
        set(p, side == Operators.ATT ? "sl_as" : "sl_ds", sub);
        set(p, "hs_ab", op);
        set(p, "hs_sg", sub);
        if (Operators.dualSub(op)) {
            int s2 = Operators.fitSub2(op, sub, sub2);
            set(p, side == Operators.ATT ? "sl_as2" : "sl_ds2", s2);
            set(p, "hs_sg2", s2);
        }
    }

    /** 이번 진영에서 쓸 오퍼레이터를 정함: 고른 것 -> 그 진영에서 전에 고른 것 -> 남은 것 중 첫 번째 */
    static void settle(ServerPlayer p, int side) {
        Map<Integer, ServerPlayer> taken = held(p, side);
        int pick = 0;
        ServerPlayer bumped = null;
        int mine = score(p, "hs_ab");
        if (chosen(p, side) && Operators.of(mine, side) && (taken.get(mine) == null || !chosen(taken.get(mine), side))) {
            pick = mine;                   // 확정한 것은 임시로 배정된 팀원보다 먼저
            bumped = taken.get(mine);
        }
        for (int v : new int[]{score(p, "hs_ab"), score(p, side == Operators.ATT ? "sl_aa" : "sl_da")}) {
            if (pick == 0 && Operators.of(v, side) && !taken.containsKey(v)) {
                pick = v;
            }
        }
        for (Operators.Op o : Operators.OPS) {
            if (pick == 0 && o.side() == side && !taken.containsKey(o.id())) {
                pick = o.id();
            }
        }
        if (pick == 0) {
            pick = side == Operators.ATT ? 1 : 8;      // 5명을 넘는 예전 방식 경기에서만 생김
        }
        int sub = score(p, "hs_sg");
        Operators.Op o = Operators.op(pick);
        if (!o.subs().contains(sub)) {
            sub = Operators.fitSub(pick, score(p, side == Operators.ATT ? "sl_as" : "sl_ds"));
        }
        int sub2 = score(p, "hs_sg2");
        if (Operators.dualSub(pick) && (!o.subs().contains(sub2) || sub2 == sub)) {
            sub2 = Operators.fitSub2(pick, sub, score(p, side == Operators.ATT ? "sl_as2" : "sl_ds2"));
        }
        write(p, side, pick, sub, sub2);
        if (bumped != null) {
            settle(bumped, side);
        }
    }

    // ---------------------------------------------------------------- 단말기 요청

    public static void act(ServerPlayer p, int what, int v) {
        int ctx = context(p);
        switch (what) {
            case DO_OP -> pickOp(p, ctx, v);
            case DO_SUB -> pickSub(p, ctx, v);
            case DO_SUB2 -> pickSub2(p, ctx, v);
            case DO_VOTE -> vote(p, v);
            case DO_READY -> {
                if (ctx == PICK) {
                    if (!session.ready.remove(p.getUUID())) {
                        session.ready.add(p.getUUID());
                        CHOSEN.put(p.getUUID(), side(p));
                    }
                }
            }
            case DO_SIDE -> {
                if (ctx == FREE && (v == Operators.ATT || v == Operators.DEF)) {
                    set(p, "sl_side", v);
                    runAs(p, "function siege:defaults");
                }
            }
            case DO_CLOSE -> OPEN.remove(p.getUUID());
            default -> {
            }
        }
        if (what != DO_CLOSE) {
            refresh(p.server);
        }
    }

    private static boolean mayPick(ServerPlayer p, int ctx) {
        if (ctx == FREE || ctx == VOTE || ctx == PICK || ctx == PLAN || ctx == PRACTICE) {
            return true;
        }
        deny(p, ctx == LOCKED ? "message.m6s.siege.locked" : ctx == WATCH ? "message.m6s.siege.watching" : "message.m6s.siege.nowhere");
        return false;
    }

    private static boolean pickOp(ServerPlayer p, int ctx, int v) {
        if (!mayPick(p, ctx)) {
            return false;
        }
        int side = side(p);
        if (!Operators.of(v, side)) {
            deny(p, "message.m6s.siege.other_side");
            return false;
        }
        String who = taken(p, side).get(v);
        if (who != null) {
            deny(p, "message.m6s.siege.taken", who);
            return false;
        }
        int old = op(p, side);
        if (ctx == VOTE || ctx == PICK || ctx == PLAN) {
            if (old == v && chosen(p, side)) {          // 확정한 것을 다시 누르면 풀어서 팀원이 고를 수 있게 함
                CHOSEN.remove(p.getUUID());
                if (session != null) {
                    session.ready.remove(p.getUUID());
                }
                p.displayClientMessage(Component.translatable("message.m6s.siege.released", Component.translatable("terminal.m6s.op." + v)), true);
                return true;
            }
            CHOSEN.put(p.getUUID(), side);
            ServerPlayer q = held(p, side).get(v);
            int s1 = Operators.fitSub(v, sub(p, side));
            write(p, side, v, s1, Operators.fitSub2(v, s1, score(p, side == Operators.ATT ? "sl_as2" : "sl_ds2")));
            if (q != null) {               // 임시로 갖고 있던 팀원과 바꿈
                if (old != 0) {
                    int qs1 = Operators.fitSub(old, sub(q, side));
                    write(q, side, old, qs1, Operators.fitSub2(old, qs1, score(q, side == Operators.ATT ? "sl_as2" : "sl_ds2")));
                } else {
                    settle(q, side);
                }
                say(q, "message.m6s.siege.swapped", p.getScoreboardName(), Component.translatable("terminal.m6s.op." + v), Component.translatable("terminal.m6s.op." + op(q, side)));
            }
        } else {
            int s1 = Operators.fitSub(v, sub(p, side));
            write(p, side, v, s1, Operators.fitSub2(v, s1, score(p, side == Operators.ATT ? "sl_as2" : "sl_ds2")));
        }
        picked(p, ctx);
        return true;
    }

    private static boolean pickSub(ServerPlayer p, int ctx, int v) {
        if (!mayPick(p, ctx)) {
            return false;
        }
        int side = side(p);
        Operators.Op o = Operators.op(op(p, side));
        if (o == null || !o.subs().contains(v)) {
            deny(p, "message.m6s.siege.no_sub");
            return false;
        }
        int old1 = sub(p, side), old2 = sub2(p, side);
        write(p, side, o.id(), v, Operators.dualSub(o.id()) && v == old2 ? old1 : old2);
        picked(p, ctx);
        return true;
    }

    private static boolean pickSub2(ServerPlayer p, int ctx, int v) {
        if (!mayPick(p, ctx)) {
            return false;
        }
        int side = side(p);
        Operators.Op o = Operators.op(op(p, side));
        if (o == null || !Operators.dualSub(o.id()) || !o.subs().contains(v)) {
            deny(p, "message.m6s.siege.no_sub");
            return false;
        }
        int old1 = sub(p, side), old2 = sub2(p, side);
        write(p, side, o.id(), v == old1 ? old2 : old1, v);
        picked(p, ctx);
        return true;
    }

    private static void picked(ServerPlayer p, int ctx) {
        int side = side(p), o = op(p, side);
        Component ab = Operators.dualSub(o)
                ? Component.translatable("terminal.m6s.sub." + sub2(p, side)).withStyle(ChatFormatting.AQUA)
                : Component.translatable("terminal.m6s.op." + o + ".ability").withStyle(ChatFormatting.AQUA);
        p.displayClientMessage(Component.translatable("message.m6s.siege.picked", Component.translatable("terminal.m6s.op." + o),
                ab, Component.translatable("terminal.m6s.sub." + sub(p, side)).withStyle(ChatFormatting.GREEN)), true);
        p.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.MASTER, 0.5f, 1.3f);
        if (ctx == PRACTICE) {
            runAs(p, "function siege:kit");
        }
    }

    private static void vote(ServerPlayer p, int map) {
        if (context(p) != VOTE || map < 1 || map > 3) {
            deny(p, session != null && session.spec.contains(p.getUUID()) ? "message.m6s.siege.watching" : "message.m6s.siege.no_vote");
            return;
        }
        Integer old = session.votes.put(p.getUUID(), map);
        if (old == null || old != map) {
            p.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.MASTER, 0.7f, 1.5f);
            p.displayClientMessage(Component.translatable("message.m6s.siege.voted", mapName(map).copy().withStyle(ChatFormatting.GOLD)), true);
        }
    }

    /** 로비 발판 (sl_on 번호: 1~13 능력, 21~25 보조, 31~32 진영, 41~43 맵) */
    private static void pad(ServerPlayer p) {
        int n = score(p, "sl_on"), ctx = context(p);
        if (n >= 41 && n <= 43) {
            if (session == null) {
                if (score(p.server, "#busy", "sl") == 0) {
                    runAs(p, "function siege:pick/map" + (n - 40));
                }
            } else {
                vote(p, n - 40);
            }
        } else if (n == 31 || n == 32) {
            if (ctx == FREE) {
                runAs(p, "function siege:pick/side" + (n - 30));
                runAs(p, "function siege:defaults");
            } else {
                deny(p, "message.m6s.siege.side_locked");
            }
        } else {
            int s = n == 9 ? 8 : n == 7 ? 7 : n - 20;       // 7, 9번 받침대(이동식 방패, 클레이모어)는 보조 장비
            boolean ab = Operators.op(n) != null;
            int side = ab ? Operators.op(n).side() : Operators.sub(s) != null ? Operators.sub(s).side() : 0;
            if (side == 0) {
                return;
            }
            if (ctx == FREE && side != side(p)) {
                set(p, "sl_side", side);       // 자유롭게 둘러볼 때는 발판의 진영으로 바뀜
                runAs(p, "function siege:defaults");
            }
            if (ab) {
                if (op(p, side) != n || !chosen(p, side)) {
                    pickOp(p, ctx, n);
                }
            } else {
                pickSub(p, ctx, s);
            }
        }
        refresh(p.server);
    }

    // ---------------------------------------------------------------- 단말기 화면

    /** 우클릭이나 데이터팩 명령으로 단말기를 엶 */
    public static void open(ServerPlayer p) {
        int ctx = context(p);
        if (ctx == NONE || ctx == LOCKED) {
            deny(p, ctx == LOCKED ? "message.m6s.siege.locked" : "message.m6s.siege.nowhere");
            return;
        }
        OPEN.add(p.getUUID());
        M6SNet.sendTo(p, state(p, true));
    }

    private static TerminalMessages.State state(ServerPlayer p, boolean open) {
        int ctx = context(p), side = side(p), left = 0, my = 0, ready = 0, all = 0;
        int[] votes = new int[3];
        boolean isReady = false;
        if (session != null && (ctx == VOTE || ctx == PICK || ctx == WATCH)) {
            left = (session.left + 19) / 20;
            for (int v : session.votes.values()) {
                votes[v - 1]++;
            }
            my = session.votes.getOrDefault(p.getUUID(), 0);
            ready = session.ready.size();
            all = session.playing();
            isReady = session.ready.contains(p.getUUID());
        } else if (ctx == PLAN) {
            left = Math.max(0, score(p.server, "#hs_t", "cod_var"));
        }
        int map = matchOn(p.server) || ctx == PRACTICE ? Math.max(1, score(p.server, "#hs_map", "cod_var")) : score(p.server, "#map", "sl");
        if (ctx == PRACTICE) {
            map = score(p.server, "#cur", "sl");
        } else if (session != null && session.phase == VOTE) {
            map = 0;               // 아직 정해지지 않음
        }
        return new TerminalMessages.State(open, ctx, side, op(p, side), sub(p, side), sub2(p, side), left, map, votes, my, ready, all, isReady,
                ctx == VOTE || ctx == PICK || ctx == PLAN ? chosen(p, side) ? 2 : 1 : 0, taken(p, side));
    }

    private static void refresh(MinecraftServer s) {
        for (UUID id : new ArrayList<>(OPEN)) {
            ServerPlayer p = player(s, id);
            if (p == null) {
                OPEN.remove(id);
                continue;
            }
            TerminalMessages.State st = state(p, false);
            M6SNet.sendTo(p, st);
            if (st.ctx() == NONE || st.ctx() == LOCKED) {
                OPEN.remove(id);           // 화면은 이 상태를 받으면 스스로 닫힘
            }
        }
    }

    /** 단말기를 하나만 갖게 함. hold: 손에 바로 들게 함 (계획 단계) */
    private static void give(ServerPlayer p, boolean hold) {
        Inventory inv = p.getInventory();
        inv.clearOrCountMatchingItems(st -> st.is(Siege.TERMINAL.get()), -1, p.inventoryMenu.getCraftSlots());
        ItemStack t = new ItemStack(Siege.TERMINAL.get());
        int slot = -1;
        for (int i = 8; i >= 0 && slot < 0; i--) {
            if (inv.getItem(i).isEmpty()) {
                slot = i;
            }
        }
        if (slot >= 0) {
            inv.setItem(slot, t);
            if (hold) {
                inv.selected = slot;
                p.connection.send(new ClientboundSetCarriedItemPacket(slot));
            }
        } else if (!inv.add(t)) {
            say(p, "message.m6s.siege.full");
        }
        p.inventoryMenu.broadcastChanges();
    }

    // ---------------------------------------------------------------- 경기 준비

    private static List<ServerPlayer> inLobby(MinecraftServer s) {
        List<ServerPlayer> out = players(s);
        out.removeIf(p -> !has(p, LOBBY) || p.isSpectator() || !p.isAlive());
        return out;
    }

    private static boolean blocked(MinecraftServer s) {
        return score(s, "#running", "cod_var") != 0 || score(s, "#hs_built", "cod_var") != 1 || score(s, "#busy", "sl") != 0;
    }

    static boolean start(MinecraftServer s, int mode) {
        if (session != null) {
            return false;
        }
        List<ServerPlayer> in = inLobby(s);
        if (blocked(s) || in.isEmpty() || mode == 3 && in.size() < 2) {
            String why = !in.isEmpty() && !blocked(s) ? "message.m6s.siege.need_two" : "message.m6s.siege.busy";
            in.forEach(p -> deny(p, why));
            return false;
        }
        Collections.shuffle(in);
        in.sort((a, b) -> Boolean.compare(WAITED.contains(b.getUUID()), WAITED.contains(a.getUUID())));      // 기다린 사람 먼저
        session = new Session(mode);
        int n = Math.min(in.size(), mode == 3 ? TEAM * 2 : TEAM), capA = mode == 3 ? (n + 1) / 2 : n, capD = n - capA;
        List<ServerPlayer> rest = new ArrayList<>();
        for (int i = 0; i < in.size(); i++) {
            ServerPlayer p = in.get(i);
            if (i >= n) {
                session.spec.add(p.getUUID());
            } else if (score(p, "sl_side") == Operators.DEF && session.def.size() < capD) {
                session.def.add(p.getUUID());
            } else if (score(p, "sl_side") != Operators.DEF && session.att.size() < capA) {
                session.att.add(p.getUUID());
            } else {
                rest.add(p);
            }
        }
        for (ServerPlayer p : rest) {      // 원하는 팀이 찼으면 남은 쪽으로
            (session.att.size() < capA ? session.att : session.def).add(p.getUUID());
        }
        set(s, "#sess", "sl", 1);
        for (ServerPlayer p : in) {
            CHOSEN.remove(p.getUUID());
        }
        for (ServerPlayer p : in) {
            seat(p);
            session.bar.addPlayer(p);
            open(p);
        }
        return true;
    }

    /** 편성된 자리대로 태그와 진영을 맞추고 알려 줌 */
    private static void seat(ServerPlayer p) {
        int side = session.side(p.getUUID());
        p.removeTag(PLAY);
        p.removeTag(SPEC);
        if (side == 0) {
            p.addTag(SPEC);
            title(p, Component.translatable("message.m6s.siege.spec").withStyle(ChatFormatting.GRAY), Component.translatable("message.m6s.siege.spec.sub"));
            return;
        }
        p.addTag(PLAY);
        set(p, "sl_side", side);
        set(p, "hs_ab", score(p, side == Operators.ATT ? "sl_aa" : "sl_da"));
        set(p, "hs_sg", score(p, side == Operators.ATT ? "sl_as" : "sl_ds"));
        set(p, "hs_sg2", score(p, side == Operators.ATT ? "sl_as2" : "sl_ds2"));
        settle(p, side);
        title(p, sideName(side), Component.translatable("message.m6s.siege.seated"));
    }

    /** 나간 사람을 빼고, 새로 온 사람을 넣고, 인원 차이를 1명 안으로 맞춤 */
    private static void reconcile(MinecraftServer s) {
        Session k = session;
        Set<UUID> here = new HashSet<>();
        List<ServerPlayer> in = inLobby(s);
        in.forEach(p -> here.add(p.getUUID()));
        for (ServerPlayer p : players(s)) {
            if (!here.contains(p.getUUID()) && (k.side(p.getUUID()) != 0 || k.spec.contains(p.getUUID()))) {
                p.removeTag(PLAY);
                p.removeTag(SPEC);
                k.bar.removePlayer(p);
            }
        }
        k.att.retainAll(here);
        k.def.retainAll(here);
        k.spec.retainAll(here);
        k.votes.keySet().retainAll(here);
        k.ready.retainAll(here);
        Set<UUID> moved = new HashSet<>();
        for (ServerPlayer p : in) {
            if (k.side(p.getUUID()) == 0 && !k.spec.contains(p.getUUID())) {
                k.spec.add(p.getUUID());
                k.bar.addPlayer(p);
                moved.add(p.getUUID());
            }
        }
        while (!k.spec.isEmpty() && (k.mode == 4 ? k.att.size() : Math.min(k.att.size(), k.def.size())) < TEAM) {
            UUID id = k.spec.remove(0);
            (k.mode == 4 || k.att.size() <= k.def.size() ? k.att : k.def).add(id);
            moved.add(id);
        }
        while (k.mode == 3 && Math.abs(k.att.size() - k.def.size()) > 1) {
            List<UUID> big = k.att.size() > k.def.size() ? k.att : k.def, small = big == k.att ? k.def : k.att;
            UUID id = big.remove(big.size() - 1);
            small.add(id);
            moved.add(id);
        }
        for (UUID id : moved) {
            k.ready.remove(id);
            ServerPlayer p = player(s, id);
            if (p != null) {
                seat(p);
            }
        }
    }

    private static void cancel(MinecraftServer s, String why) {
        Session k = session;
        session = null;
        set(s, "#sess", "sl", 0);
        k.bar.removeAllPlayers();
        for (ServerPlayer p : players(s)) {
            if (has(p, PLAY) || has(p, SPEC)) {
                p.removeTag(PLAY);
                p.removeTag(SPEC);
                say(p, why);
            }
        }
        refresh(s);
    }

    private static void sessionTick(MinecraftServer s) {
        Session k = session;
        reconcile(s);
        if (k.playing() < (k.mode == 3 ? 2 : 1)) {
            cancel(s, "message.m6s.siege.cancel_few");
            return;
        }
        if (score(s, "#running", "cod_var") != 0) {
            cancel(s, "message.m6s.siege.cancel_busy");
            return;
        }
        int done = k.phase == VOTE ? k.votes.size() : k.ready.size();
        if (done >= k.playing() && k.left > RUSH) {
            k.left = RUSH;                 // 모두 끝냈으면 3초만 기다림
        }
        if (--k.left <= 0) {
            if (k.phase == VOTE) {
                decide(s);
            } else {
                launch(s);
                return;
            }
        }
        if (k.left % 10 == 0) {
            int[] v = new int[4];
            k.votes.values().forEach(m -> v[m]++);
            int sec = (k.left + 19) / 20;
            k.bar.setName(k.phase == VOTE
                    ? Component.translatable("message.m6s.siege.bar.vote", mapName(1), v[1], mapName(2), v[2], mapName(3), v[3], sec)
                    : Component.translatable("message.m6s.siege.bar.pick", mapName(score(s, "#map", "sl")), k.ready.size(), k.playing(), sec));
            k.bar.setColor(k.phase == VOTE ? BossEvent.BossBarColor.YELLOW : BossEvent.BossBarColor.BLUE);
            k.bar.setProgress(Math.min(1, k.left / (float) (k.phase == VOTE ? VOTE_TICKS : PICK_TICKS)));
            if (k.left % 20 == 0 && k.left <= RUSH) {
                k.bar.getPlayers().forEach(p -> p.playNotifySound(SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.MASTER, 1, 1));
            }
            refresh(s);
        }
    }

    /** 가장 많은 표를 받은 맵, 동점이거나 표가 없으면 그중 무작위 */
    private static void decide(MinecraftServer s) {
        int[] v = new int[4];
        session.votes.values().forEach(m -> v[m]++);
        int max = Math.max(v[1], Math.max(v[2], v[3]));
        List<Integer> top = new ArrayList<>();
        for (int m = 1; m <= 3; m++) {
            if (v[m] == max) {
                top.add(m);
            }
        }
        int map = top.get(s.overworld().random.nextInt(top.size()));
        set(s, "#map", "sl", map);
        run(s, "function siege:mapmark");
        session.phase = PICK;
        session.left = PICK_TICKS;
        for (ServerPlayer p : inLobby(s)) {
            say(p, top.size() > 1 ? "message.m6s.siege.map_tie" : "message.m6s.siege.map", mapName(map).copy().withStyle(ChatFormatting.GOLD), v[map]);
            title(p, mapName(map).copy().withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), Component.translatable("message.m6s.siege.pick_now"));
        }
    }

    private static void launch(MinecraftServer s) {
        Session k = session;
        if (blocked(s)) {
            cancel(s, "message.m6s.siege.cancel_busy");
            return;
        }
        session = null;
        set(s, "#sess", "sl", 0);
        k.bar.removeAllPlayers();
        for (ServerPlayer p : players(s)) {       // 다른 곳에 있던 사람의 옛 태그를 지움
            UUID id = p.getUUID();
            if (k.side(id) == 0) {
                p.removeTag(PLAY);
            }
            if (!k.spec.contains(id) && p.removeTag(SPEC) && p.isSpectator()) {      // 지난 경기를 보다 나갔다 온 사람: 관전에 갇히지 않게 함
                p.setGameMode(GameType.ADVENTURE);
                runAs(p, "function codmap:hub/send");
            }
        }
        for (ServerPlayer p : players(s)) {
            int side = k.side(p.getUUID());
            if (side != 0 && !chosen(p, side)) {
                say(p, "message.m6s.siege.auto", Component.translatable("terminal.m6s.op." + score(p, "hs_ab")));
            }
        }
        ROSTER.clear();
        k.att.forEach(id -> ROSTER.put(id, 1));
        k.def.forEach(id -> ROSTER.put(id, 2));
        WAITED.clear();
        known = true;
        filled = -1;
        set(s, "#p", "sl", k.mode == 3 ? 52 : 51);
        run(s, "function siege:match");
        if (!matchOn(s) || score(s, "#sl_match", "cod_var") != 1) {
            ROSTER.clear();
            set(s, "#sl_match", "cod_var", 0);
            for (ServerPlayer p : players(s)) {
                if (has(p, PLAY) || has(p, SPEC)) {
                    p.removeTag(PLAY);
                    p.removeTag(SPEC);
                    say(p, "message.m6s.siege.cancel_busy");
                }
            }
        }
        refresh(s);
    }

    // ---------------------------------------------------------------- 경기 중: 참가자 명단과 관전

    private static void team(ServerPlayer p, int team) {
        Scoreboard sb = p.getScoreboard();
        PlayerTeam t = team == 0 ? null : sb.getPlayerTeam(team == 1 ? "red" : "blue");
        if (t != null) {
            sb.addPlayerToTeam(p.getScoreboardName(), t);
        } else if (sb.getPlayersTeam(p.getScoreboardName()) != null) {
            sb.removePlayerFromTeam(p.getScoreboardName());
        }
    }

    private static void bench(ServerPlayer p) {
        for (String t : new String[]{"hs_in", "hs_att", "hs_def", "hs_dead", "hs_hold", PLAY}) {
            p.removeTag(t);
        }
        p.addTag(SPEC);
        team(p, 0);
        runAs(p, "function siege:spec");
    }

    private static void matchTick(MinecraftServer s) {
        boolean on = matchOn(s) && score(s, "#sl_match", "cod_var") == 1;
        if (!on) {
            if (live) {
                live = known = false;
                ROSTER.clear();
                AWAY.clear();
                set(s, "#sl_match", "cod_var", 0);
            }
            if (session == null && s.getTickCount() % 20 == 0) {
                for (ServerPlayer p : players(s)) {       // 경기가 끝난 뒤 다시 들어온 사람의 옛 태그
                    p.removeTag(PLAY);
                    if (p.removeTag(SPEC) && p.isSpectator()) {
                        p.setGameMode(GameType.ADVENTURE);
                        runAs(p, "function codmap:hub/send");
                    }
                }
            }
            return;
        }
        live = true;
        for (ServerPlayer p : players(s)) {
            UUID id = p.getUUID();
            if (has(p, "hs_in")) {
                if (!known && has(p, PLAY) && !ROSTER.containsKey(id)) {        // 서버를 다시 켠 뒤 돌아온 사람: 자리가 있을 때만
                    int team = p.getTeam() != null && p.getTeam().getName().equals("blue") ? 2 : 1;
                    if (ROSTER.values().stream().filter(v -> v == team).count() < TEAM) {
                        ROSTER.put(id, team);
                    }
                }
                if (!ROSTER.containsKey(id)) {
                    bench(p);
                    say(p, "message.m6s.siege.not_listed");
                } else {
                    late(s, p);
                }
            }
            if (has(p, SPEC)) {
                if (SiegeMode.arena(p.level())) {
                    AWAY.remove(id);
                    if (!p.level().dimension().location().equals(arena(s))) {      // 지난 경기의 맵에 남아 있음
                        runAs(p, "function siege:spec");
                    }
                } else if (AWAY.merge(id, 1, Integer::sum) > 40) {       // /trigger lobby로 나감
                    AWAY.remove(id);
                    p.removeTag(SPEC);
                    if (p.isSpectator()) {
                        p.setGameMode(GameType.ADVENTURE);
                    }
                }
            }
        }
        int round = score(s, "#hs_round", "cod_var");
        if (score(s, "#hs_phase", "cod_var") == 0 && filled != round) {
            filled = round;
            balance(s);
        }
        WAITED.clear();
        players(s).stream().filter(p -> has(p, SPEC)).forEach(p -> WAITED.add(p.getUUID()));
    }

    /** 이번 경기의 맵 차원 */
    private static ResourceLocation arena(MinecraftServer s) {
        int map = score(s, "#hs_map", "cod_var");
        return new ResourceLocation("siege", map == 2 ? "kanal" : map == 3 ? "chalet" : "house");
    }

    /** 나갔다가 다음 라운드 중간에 돌아온 사람: 옛 공수 역할과 목숨을 버리고 다음 라운드까지 관전함 */
    private static void late(MinecraftServer s, ServerPlayer p) {
        int phase = score(s, "#hs_phase", "cod_var"), round = score(s, "#hs_rid", "cod_var");
        if (phase < 1 || phase > 3 || score(p, "hs_rd") == round) {
            return;
        }
        set(p, "hs_rd", round);
        p.removeTag("hs_hold");
        p.removeTag("hs_att");
        p.removeTag("hs_def");
        String attack = score(s, "#hs_att", "cod_var") == 2 ? "blue" : "red";
        p.addTag(p.getTeam() != null && p.getTeam().getName().equals(attack) ? "hs_att" : "hs_def");
        runAs(p, "function codmap:hs/join_wait");
    }

    /** 누가 나가서 인원 차이가 2명 이상이면 라운드가 시작되기 전에 한 명씩 옮김. 관전자는 다음 경기에 들어감 */
    private static void balance(MinecraftServer s) {
        if (score(s, "#mode", "cod_var") == 4) {
            return;
        }
        List<List<ServerPlayer>> t = List.of(new ArrayList<>(), new ArrayList<>());
        for (ServerPlayer p : players(s)) {
            Integer team = ROSTER.get(p.getUUID());
            if (team != null && has(p, "hs_in")) {
                t.get(team - 1).add(p);
            }
        }
        while (Math.abs(t.get(0).size() - t.get(1).size()) > 1) {
            int from = t.get(0).size() > t.get(1).size() ? 1 : 2;
            ServerPlayer p = t.get(from - 1).remove(t.get(from - 1).size() - 1);
            t.get(2 - from).add(p);
            seatInMatch(s, p, 3 - from);
            say(p, "message.m6s.siege.moved");
        }
    }

    /** 명단에 넣음. 접속이 끊긴 사람까지 6명이 되면 끊긴 사람 자리를 뺌 */
    private static void seatInMatch(MinecraftServer s, ServerPlayer p, int team) {
        ROSTER.put(p.getUUID(), team);
        CHOSEN.remove(p.getUUID());        // 다른 편에서 고른 것은 더 이상 확정이 아님
        while (ROSTER.values().stream().filter(v -> v == team).count() > TEAM) {
            UUID gone = null;
            for (Map.Entry<UUID, Integer> e : ROSTER.entrySet()) {
                if (e.getValue() == team && player(s, e.getKey()) == null) {
                    gone = e.getKey();
                }
            }
            if (gone == null) {
                break;
            }
            ROSTER.remove(gone);
        }
        team(p, team);
    }

    // ---------------------------------------------------------------- 이벤트

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        MinecraftServer s = event.getServer();
        if (event.phase != TickEvent.Phase.END || s == null || s.getScoreboard().getObjective("sl") == null) {
            return;
        }
        if (session != null) {
            sessionTick(s);
        } else if (!OPEN.isEmpty() && s.getTickCount() % 10 == 0) {
            refresh(s);
        }
        matchTick(s);
        if (s.getTickCount() % 20 == 0) {
            for (ServerPlayer p : players(s)) {       // 로비·연습·계획 단계를 벗어나면 단말기를 거둠
                if (!p.isCreative() && context(p) == NONE && p.getInventory().hasAnyMatching(st -> st.is(Siege.TERMINAL.get()))) {
                    p.getInventory().clearOrCountMatchingItems(st -> st.is(Siege.TERMINAL.get()), -1, p.inventoryMenu.getCraftSlots());
                    p.inventoryMenu.broadcastChanges();
                }
            }
        }
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        session = null;
        known = live = false;
        filled = -1;
        ROSTER.clear();
        WAITED.clear();
        CHOSEN.clear();
        OPEN.clear();
        AWAY.clear();
    }

    /** 데이터팩이 부르는 명령 */
    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("m6s_siege").requires(c -> c.hasPermission(2))
                .then(Commands.literal("start_team").executes(c -> start(c.getSource().getServer(), 3) ? 1 : 0))
                .then(Commands.literal("start_ai").executes(c -> start(c.getSource().getServer(), 4) ? 1 : 0))
                .then(Commands.literal("pad").executes(c -> {
                    pad(c.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("open").executes(c -> {
                    open(c.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("give").executes(c -> {
                    give(c.getSource().getPlayerOrException(), false);
                    return 1;
                }))
                .then(Commands.literal("fit").executes(c -> {       // 장비를 주기 전에 못 쓰는 보조 장비를 바꿈
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    int ab = score(p, "hs_ab");
                    int sg = Operators.fitSub(ab, score(p, "hs_sg"));
                    set(p, "hs_sg", sg);
                    if (Operators.dualSub(ab)) {
                        set(p, "hs_sg2", Operators.fitSub2(ab, sg, score(p, "hs_sg2")));
                    }
                    return 1;
                }))
                .then(Commands.literal("plan").executes(c -> {      // 계획 단계 시작: 오퍼레이터를 정하고 단말기를 손에 줌
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    settle(p, has(p, "hs_def") ? Operators.DEF : Operators.ATT);
                    give(p, true);
                    return 1;
                }))
                .then(Commands.literal("op").executes(c -> {        // 채팅 메뉴: hs_pick 점수로 고름
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    int v = score(p, "hs_pick");
                    if (v == 99) {
                        open(p);
                    } else {
                        act(p, DO_OP, v);
                    }
                    return 1;
                }))
                .then(Commands.literal("sub").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    act(p, DO_SUB, score(p, "hs_sub"));
                    return 1;
                })));
    }
}
