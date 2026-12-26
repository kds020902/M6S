package com.portvalkyrie.m6s.siege;

import java.util.function.BiPredicate;

/**
 * The server's temporary hand swap for the Siege gadget keys (siege/GadgetKeys), kept free of Minecraft types so the
 * same class is run by the offline test (tools/handswap/HandSwapTest.java).
 * <p>
 * A gadget anywhere in the player's own inventory (main 0..35, offhand 40) is put in the hand by swapping the contents
 * of two slots: the selected hotbar slot ({@link #home}, where the weapon was) and the gadget's slot ({@link #from}).
 * Nothing is ever copied, created or removed here: every move is a swap of two slots' contents, so whatever happens
 * between {@link #begin} and {@link #restore} (the gadget used up, thrown, dropped, the weapon moved, the player dead
 * or gone), the stacks in the inventory are the same stacks, only in other slots. The restore finds the weapon by
 * identity (or, if an inventory click replaced its object, by a snapshot match) and swaps it back into {@link #home};
 * if it is no longer in the inventory at all, nothing is moved.
 * <p>
 * The phases: ARMED (swapped, the client told to start the use; waits for the use, or the key to come up), IN_USE (the
 * gadget's own use is running: the hold, a throwable's cook), DRAWN (a drawn gadget such as Ash's launcher, kept in the
 * hand until the player switches away), DONE (restored).
 */
public final class HandSwap<S> {
    /** the inventory as the swap sees it: get / set by slot, and whether a stack is empty */
    public interface Slots<S> {
        S get(int slot);

        void set(int slot, S stack);

        boolean empty(S stack);

        /** every slot that may hold the weapon or the gadget (the main inventory and the offhand) */
        int[] slots();
    }

    public enum Mode { HOLD, CLICK, DRAW }

    public enum Phase { ARMED, IN_USE, DRAWN, DONE }

    /** what the server does after a {@link #tick} */
    public enum Step { NONE, RESTORE, CANCEL_AND_RESTORE }

    /** a gadget key pressed while a swap of this player's is on record */
    public enum Press { START, IGNORE, PUT_AWAY, SWITCH }

    /**
     * What a press of gadget key `key` does with `active` on record: nothing on record, start; a drawn gadget (Ash's
     * launcher) and its own key again, put it away; a drawn one and the other key, put it away and start that one;
     * a hold or a click under way (a double press, a press of the other key meanwhile), nothing.
     */
    public static Press press(HandSwap<?> active, int key) {
        if (active == null || active.phase == Phase.DONE) {
            return Press.START;
        }
        if (active.mode == Mode.DRAW) {
            return active.key == key ? Press.PUT_AWAY : Press.SWITCH;
        }
        return Press.IGNORE;
    }

    /** how long an armed swap waits (ticks) for the use while the key is still held, and for a click's use at all */
    public static final int ARMED_MAX = 600, CLICK_MAX = 40;

    public final int home, from;
    public final S weapon, gadget;
    /** the weapon as it was (a copy), to find it by if an inventory click replaced its object */
    public final S weaponSnapshot;
    public final Mode mode;
    public final int key;
    private Phase phase;
    private int age;
    private boolean released;

    private HandSwap(int home, int from, S weapon, S gadget, S weaponSnapshot, Mode mode, int key) {
        this.home = home;
        this.from = from;
        this.weapon = weapon;
        this.gadget = gadget;
        this.weaponSnapshot = weaponSnapshot;
        this.mode = mode;
        this.key = key;
        this.phase = mode == Mode.DRAW ? Phase.DRAWN : Phase.ARMED;
    }

    /**
     * The gadget at `from` goes into the hand (`home`, the selected slot) and whatever was there to `from`: one swap,
     * done at once on the server thread. home == from: it is in the hand already, nothing moves.
     */
    public static <S> HandSwap<S> begin(Slots<S> inv, int home, int from, Mode mode, int key, S weaponSnapshot) {
        S weapon = inv.get(home);
        S gadget = inv.get(from);
        if (home != from) {
            inv.set(home, gadget);
            inv.set(from, weapon);
        }
        return new HandSwap<>(home, from, weapon, gadget, weaponSnapshot, mode, key);
    }

    /** 들고 있는(DRAW) 가젯을 원래 무기 복귀 정보 그대로 사용 모드(HOLD/CLICK)로 전환 */
    public HandSwap<S> activate(Mode nextMode) {
        return new HandSwap<>(home, from, weapon, gadget, weaponSnapshot, nextMode, key);
    }

    public Phase phase() {
        return phase;
    }

    public boolean swapped() {
        return home != from;
    }

    /** the client's key came up (or a click's use has been sent) */
    public void release() {
        released = true;
    }

    public boolean released() {
        return released;
    }

    /**
     * One server tick. using: the player is using an item now; gadgetHome: the gadget's stack is still the one in the
     * home slot (not dropped, moved or replaced; a used-up stack still counts while its object is there); selectedHome:
     * the selected slot is still home; ok: still allowed at all (in the mode, alive, not downed, in the same dimension,
     * nothing else holding them).
     */
    public Step tick(boolean using, boolean gadgetHome, boolean selectedHome, boolean ok) {
        if (phase == Phase.DONE) {
            return Step.NONE;
        }
        age++;
        boolean inUse = phase == Phase.IN_USE || phase == Phase.ARMED && using;
        if (!ok || !gadgetHome || !selectedHome) {
            return end(inUse && using ? Step.CANCEL_AND_RESTORE : Step.RESTORE);
        }
        switch (phase) {
            case ARMED -> {
                if (using) {
                    phase = Phase.IN_USE;
                    return Step.NONE;
                }
                if (released || age > (mode == Mode.CLICK ? CLICK_MAX : ARMED_MAX)) {
                    return end(Step.RESTORE);
                }
                return Step.NONE;
            }
            case IN_USE -> {
                return using ? Step.NONE : end(Step.RESTORE);     // done or cancelled: the gadget's own rules decided which
            }
            default -> {
                return Step.NONE;                                  // DRAWN: until the player switches away (selectedHome) or presses again
            }
        }
    }

    /** ended from outside (death, logout, a dimension change, the mode off, a weapon key, a second press of a drawn one) */
    public Step abort(boolean using) {
        if (phase == Phase.DONE) {
            return Step.NONE;
        }
        boolean inUse = phase == Phase.IN_USE || phase == Phase.ARMED && using;
        return end(inUse && using ? Step.CANCEL_AND_RESTORE : Step.RESTORE);
    }

    private Step end(Step s) {
        phase = Phase.DONE;
        return s;
    }

    /**
     * The weapon back in home by one swap of two slots (whatever is in home now goes where the weapon is). Nothing moves
     * when nothing was swapped, when the weapon is already home, or when it is no longer in the inventory. A bare hand
     * (the weapon was empty): the gadget, if its stack is still in home, goes back to `from` when that slot is still empty.
     * Returns whether anything moved.
     */
    public boolean restore(Slots<S> inv, BiPredicate<S, S> sameAsSnapshot) {
        phase = Phase.DONE;
        if (!swapped()) {
            return false;
        }
        if (inv.empty(weapon)) {
            if (inv.get(home) == gadget && !inv.empty(gadget) && inv.empty(inv.get(from))) {
                S was = inv.get(from);
                inv.set(from, gadget);
                inv.set(home, was);
                return true;
            }
            return false;
        }
        int w = find(inv, weapon, null);
        if (w < 0 && weaponSnapshot != null && sameAsSnapshot != null) {
            w = find(inv, weaponSnapshot, sameAsSnapshot);
        }
        if (w < 0 || w == home) {
            return false;
        }
        S there = inv.get(home);
        inv.set(home, inv.get(w));
        inv.set(w, there);
        return true;
    }

    /** the slot holding `stack` (by identity, or by `same` against a snapshot), -1 if none; `from` is looked at first */
    private int find(Slots<S> inv, S stack, BiPredicate<S, S> same) {
        if (matches(inv.get(from), stack, same, inv)) {
            return from;
        }
        for (int s : inv.slots()) {
            if (matches(inv.get(s), stack, same, inv)) {
                return s;
            }
        }
        return -1;
    }

    private static <S> boolean matches(S in, S stack, BiPredicate<S, S> same, Slots<S> inv) {
        if (in == null || inv.empty(in)) {
            return false;
        }
        return same == null ? in == stack : same.test(in, stack);
    }
}
