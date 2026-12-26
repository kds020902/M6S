import com.portvalkyrie.m6s.siege.HandSwap;
import com.portvalkyrie.m6s.siege.HandSwap.Mode;
import com.portvalkyrie.m6s.siege.HandSwap.Phase;
import com.portvalkyrie.m6s.siege.HandSwap.Press;
import com.portvalkyrie.m6s.siege.HandSwap.Step;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Offline test of the gadget keys' hand swap (src/.../siege/HandSwap.java, the very class the mod runs; no Minecraft
 * here). Run: tools/handswap/run.sh (javac both, then java HandSwapTest). Every case checks that no stack is
 * duplicated or lost (the inventory plus what lies in the world is the same set of objects), and where each one ends up.
 */
public final class HandSwapTest {
    /** a stand-in ItemStack: an item id, a count, and a gun's loaded / reserve rounds */
    static final class St {
        final String id;
        int count;
        int loaded, reserve;

        St(String id, int count) {
            this.id = id;
            this.count = count;
        }

        St copy() {
            St s = new St(id, count);
            s.loaded = loaded;
            s.reserve = reserve;
            return s;
        }

        @Override
        public String toString() {
            return count <= 0 ? "-" : id + "x" + count;
        }
    }

    static final St EMPTY = new St("air", 0);

    /** the player's inventory: 0..35 main (0..8 hotbar), 40 the offhand; selected: the hotbar slot */
    static final class Inv implements HandSwap.Slots<St> {
        final St[] s = new St[41];
        int selected;
        final List<St> world = new ArrayList<>();     // dropped stacks

        Inv() {
            java.util.Arrays.fill(s, EMPTY);
        }

        public St get(int slot) {
            return s[slot];
        }

        public void set(int slot, St stack) {
            s[slot] = stack;
        }

        public boolean empty(St st) {
            return st == null || st == EMPTY || st.count <= 0;
        }

        public int[] slots() {
            int[] out = new int[37];
            for (int i = 0; i < 36; i++) {
                out[i] = i;
            }
            out[36] = 40;
            return out;
        }

        void drop(int slot) {
            world.add(s[slot]);
            s[slot] = EMPTY;
        }

        /** an inventory click moving a stack: the two slots' contents swap (vanilla moves the same object) */
        void click(int a, int b) {
            St t = s[a];
            s[a] = s[b];
            s[b] = t;
        }

        /** every live stack, the inventory's and the world's */
        Map<St, Integer> all() {
            Map<St, Integer> m = new IdentityHashMap<>();
            for (St st : s) {
                if (!empty(st)) {
                    m.merge(st, 1, Integer::sum);
                }
            }
            for (St st : world) {
                if (!empty(st)) {
                    m.merge(st, 1, Integer::sum);
                }
            }
            return m;
        }
    }

    static int passed, failed;

    static void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    /** no object twice, none missing (except those `used` up), none new */
    static void conserved(String what, Inv inv, Map<St, Integer> before, St... used) {
        Map<St, Integer> now = inv.all();
        boolean ok = true;
        for (Map.Entry<St, Integer> e : now.entrySet()) {
            if (e.getValue() != 1 || !before.containsKey(e.getKey())) {
                ok = false;
            }
        }
        for (St st : before.keySet()) {
            boolean gone = java.util.Arrays.asList(used).contains(st);
            if (!gone && !now.containsKey(st)) {
                ok = false;
            }
        }
        check(what + ": nothing duplicated, created or lost", ok);
    }

    static final java.util.function.BiPredicate<St, St> SAME = (a, b) -> a.id.equals(b.id) && a.loaded == b.loaded && a.reserve == b.reserve;

    /** the kit: primary in 0 (1 loaded, 2 in reserve, as the Ash launcher), secondary 1, a grenade pair at 30, a trap at 40 */
    static Inv kit() {
        Inv inv = new Inv();
        St gun = new St("primary", 1);
        gun.loaded = 1;
        gun.reserve = 2;
        inv.s[0] = gun;
        inv.s[1] = new St("secondary", 1);
        inv.s[2] = new St("melee", 1);
        inv.s[7] = new St("frag", 2);
        inv.s[30] = new St("trap", 3);
        inv.s[31] = new St("rappel", 1);
        inv.s[40] = new St("gas", 3);
        inv.selected = 0;
        return inv;
    }

    static HandSwap<St> begin(Inv inv, int from, Mode mode, int key) {
        return HandSwap.begin(inv, inv.selected, from, mode, key, inv.get(inv.selected).copy());
    }

    static Step tick(HandSwap<St> h, Inv inv, boolean using, boolean ok) {
        return h.tick(using, inv.get(h.home) == h.gadget, inv.selected == h.home, ok);
    }

    public static void main(String[] args) {
        // 1. a hold from outside the hotbar, done: one used, the rest back where it was
        {
            Inv inv = kit();
            Map<St, Integer> before = inv.all();
            St gun = inv.s[0], trap = inv.s[30];
            HandSwap<St> h = begin(inv, 30, Mode.HOLD, 0);
            check("hold: the trap is in the hand", inv.s[0] == trap && inv.s[30] == gun);
            check("hold: armed, no use yet", tick(h, inv, false, true) == Step.NONE && h.phase() == Phase.ARMED);
            check("hold: the use starts", tick(h, inv, true, true) == Step.NONE && h.phase() == Phase.IN_USE);
            tick(h, inv, true, true);
            trap.count--;                                          // finishUsingItem: one put down
            check("hold: done -> restore", tick(h, inv, false, true) == Step.RESTORE);
            check("hold: restored", h.restore(inv, SAME) && inv.s[0] == gun && inv.s[30] == trap && trap.count == 2);
            check("hold: gun's loaded / reserve untouched", gun.loaded == 1 && gun.reserve == 2);
            conserved("hold", inv, before);
        }
        // 2. death mid-use: cancelled, back first, then everything drops once
        {
            Inv inv = kit();
            Map<St, Integer> before = inv.all();
            St gun = inv.s[0];
            HandSwap<St> h = begin(inv, 30, Mode.HOLD, 0);
            tick(h, inv, true, true);
            check("death: cancel the use and restore", h.abort(true) == Step.CANCEL_AND_RESTORE);
            h.restore(inv, SAME);
            check("death: the gun is home before the drops", inv.s[0] == gun);
            for (int s : inv.slots()) {
                if (!inv.empty(inv.s[s])) {
                    inv.drop(s);
                }
            }
            conserved("death", inv, before);
            check("death: a second abort does nothing", h.abort(false) == Step.NONE);
        }
        // 3. disconnect while armed (the key still held): restored before the save
        {
            Inv inv = kit();
            Map<St, Integer> before = inv.all();
            St gun = inv.s[0], gas = inv.s[40];
            HandSwap<St> h = begin(inv, 40, Mode.HOLD, 0);
            check("offhand: the gas grenade is in the hand", inv.s[0] == gas && inv.s[40] == gun);
            tick(h, inv, false, true);
            check("logout: restore", h.abort(false) == Step.RESTORE);
            h.restore(inv, SAME);
            check("logout: saved as it was", inv.s[0] == gun && inv.s[40] == gas);
            conserved("logout", inv, before);
        }
        // 4. the weapon moved to another slot meanwhile (an inventory click): found by identity, swapped home
        {
            Inv inv = kit();
            Map<St, Integer> before = inv.all();
            St gun = inv.s[0], trap = inv.s[30], rope = inv.s[31];
            HandSwap<St> h = begin(inv, 30, Mode.HOLD, 0);
            inv.click(30, 31);                                     // gun -> 31, rope -> 30
            tick(h, inv, false, true);
            h.release();
            check("slot moved: key up -> restore", tick(h, inv, false, true) == Step.RESTORE);
            h.restore(inv, SAME);
            check("slot moved: gun home, trap where the gun was", inv.s[0] == gun && inv.s[31] == trap && inv.s[30] == rope);
            conserved("slot moved", inv, before);
        }
        // 5. the gadget dropped mid-hold: the use cancelled, the gun home, the trap only in the world
        {
            Inv inv = kit();
            Map<St, Integer> before = inv.all();
            St gun = inv.s[0], trap = inv.s[30];
            HandSwap<St> h = begin(inv, 30, Mode.HOLD, 0);
            tick(h, inv, true, true);
            inv.drop(0);
            check("dropped: cancel and restore", tick(h, inv, true, true) == Step.CANCEL_AND_RESTORE);
            h.restore(inv, SAME);
            check("dropped: gun home, the gadget not made again", inv.s[0] == gun && inv.s[30] == EMPTY && inv.world.contains(trap)
                    && java.util.Arrays.stream(inv.s).noneMatch(x -> x == trap));
            conserved("dropped", inv, before);
        }
        // 6. double press: a second press during a hold or a click does nothing; a drawn one is put away / switched
        {
            Inv inv = kit();
            Map<St, Integer> before = inv.all();
            HandSwap<St> h = begin(inv, 30, Mode.HOLD, 0);
            check("double press during a hold: ignored", HandSwap.press(h, 0) == Press.IGNORE && HandSwap.press(h, 1) == Press.IGNORE);
            HandSwap<St> c = h;
            tick(c, inv, true, true);
            tick(c, inv, false, true);
            c.restore(inv, SAME);
            check("after the hold: a press starts again", HandSwap.press(c, 0) == Press.START);
            St gun = inv.s[0], ash = new St("ash_launcher", 1);
            ash.loaded = 1;
            ash.reserve = 2;
            inv.s[20] = ash;
            before = inv.all();
            HandSwap<St> d = begin(inv, 20, Mode.DRAW, 0);
            check("draw: drawn", d.phase() == Phase.DRAWN && inv.s[0] == ash);
            for (int i = 0; i < 700; i++) {
                tick(d, inv, false, true);
            }
            check("draw: stays drawn while held", d.phase() == Phase.DRAWN);
            check("draw: same key again puts it away", HandSwap.press(d, 0) == Press.PUT_AWAY);
            check("draw: other key switches", HandSwap.press(d, 1) == Press.SWITCH);
            d.abort(false);
            d.restore(inv, SAME);
            check("draw: put away", inv.s[0] == gun && inv.s[20] == ash && ash.loaded == 1 && ash.reserve == 2);
            conserved("double press / draw", inv, before);
        }
        // 7. the last one used up: the gun back, the empty stack where the gadget was
        {
            Inv inv = kit();
            Map<St, Integer> before = inv.all();
            St gun = inv.s[0], frag = inv.s[7];
            frag.count = 1;
            HandSwap<St> h = begin(inv, 7, Mode.HOLD, 1);
            tick(h, inv, true, true);
            frag.count = 0;                                        // the throw used the last one (the object is still there, count 0)
            check("used up: restore", tick(h, inv, false, true) == Step.RESTORE);
            h.restore(inv, SAME);
            check("used up: gun home, nothing in slot 7", inv.s[0] == gun && inv.empty(inv.s[7]));
            conserved("used up", inv, before, frag);
        }
        // 8. a drawn launcher, the gun dropped meanwhile: nothing moved back, nothing made
        {
            Inv inv = kit();
            St ash = new St("ash_launcher", 1);
            inv.s[25] = ash;
            Map<St, Integer> before = inv.all();
            HandSwap<St> d = begin(inv, 25, Mode.DRAW, 0);
            inv.drop(25);                                          // the gun (now at 25) thrown out of the inventory screen
            d.abort(false);
            check("weapon gone: nothing to put back", !d.restore(inv, SAME) && inv.s[0] == ash);
            conserved("weapon gone", inv, before);
        }
        // 9. the wheel to another slot while drawn: restore at once
        {
            Inv inv = kit();
            St ash = new St("ash_launcher", 1);
            inv.s[25] = ash;
            Map<St, Integer> before = inv.all();
            St gun = inv.s[0];
            HandSwap<St> d = begin(inv, 25, Mode.DRAW, 0);
            inv.selected = 3;
            check("wheel: restore", tick(d, inv, false, true) == Step.RESTORE);
            d.restore(inv, SAME);
            check("wheel: back", inv.s[0] == gun && inv.s[25] == ash);
            conserved("wheel", inv, before);
        }
        // 10. an inventory move that made a new object of the gun (shift-click split): found by the snapshot
        {
            Inv inv = kit();
            St gun = inv.s[0], trap = inv.s[30];
            HandSwap<St> h = begin(inv, 30, Mode.HOLD, 0);
            St moved = gun.copy();
            inv.s[30] = EMPTY;
            inv.s[12] = moved;                                     // the same gun, another object, in 12
            Map<St, Integer> before = inv.all();
            h.abort(false);
            h.restore(inv, SAME);
            check("snapshot: the gun (new object) home", inv.s[0] == moved && inv.s[12] == trap);
            conserved("snapshot", inv, before);
        }
        // 11. a bare hand: the gadget back where it came from
        {
            Inv inv = kit();
            inv.selected = 5;                                      // empty slot
            Map<St, Integer> before = inv.all();
            St trap = inv.s[30];
            HandSwap<St> h = begin(inv, 30, Mode.HOLD, 0);
            check("bare hand: trap in the hand", inv.s[5] == trap && inv.empty(inv.s[30]));
            h.abort(false);
            h.restore(inv, SAME);
            check("bare hand: trap back", inv.s[30] == trap && inv.empty(inv.s[5]));
            conserved("bare hand", inv, before);
        }
        // 12. a click whose release never comes: given up after CLICK_MAX
        {
            Inv inv = kit();
            Map<St, Integer> before = inv.all();
            St gun = inv.s[0];
            HandSwap<St> h = begin(inv, 30, Mode.CLICK, 1);
            Step s = Step.NONE;
            for (int i = 0; i <= HandSwap.CLICK_MAX + 1 && s == Step.NONE; i++) {
                s = tick(h, inv, false, true);
            }
            check("click timeout: restore", s == Step.RESTORE);
            h.restore(inv, SAME);
            check("click timeout: back", inv.s[0] == gun);
            conserved("click timeout", inv, before);
        }
        // 13. out of the mode (or downed, or another dimension) mid-use
        {
            Inv inv = kit();
            Map<St, Integer> before = inv.all();
            St gun = inv.s[0];
            HandSwap<St> h = begin(inv, 30, Mode.HOLD, 0);
            tick(h, inv, true, true);
            check("mode off: cancel and restore", tick(h, inv, true, false) == Step.CANCEL_AND_RESTORE);
            h.restore(inv, SAME);
            check("mode off: back", inv.s[0] == gun);
            conserved("mode off", inv, before);
        }
        // 14. the gadget already in the hand: nothing swapped, nothing to restore
        {
            Inv inv = kit();
            inv.selected = 7;
            Map<St, Integer> before = inv.all();
            HandSwap<St> h = begin(inv, 7, Mode.HOLD, 1);
            check("in hand: no swap", !h.swapped() && !h.restore(inv, SAME));
            conserved("in hand", inv, before);
        }
        System.out.println("HandSwap offline test: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
