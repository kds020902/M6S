package com.portvalkyrie.m6s;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * M6S's own client settings (config/m6s-client.toml): looks, and the Siege mode's press / hold choices. Nothing here
 * reaches a server or another player.
 * No other mod's config is touched for these (the user, 2026-11-17: no global config changes).
 */
public final class M6SClientConfig {
    public static final ForgeConfigSpec SPEC;
    /** client/ArmThin: every wide (4 px) player arm and sleeve drawn at the slim skin's 3 px; slim skins as they are */
    public static final ForgeConfigSpec.BooleanValue SLIM_ARMS;
    /**
     * The Siege mode's press / hold choices (client/SiegeKeys, LeanClient, GadgetKeyClient; 2026-11-18). Each is how
     * that key works inside the mode only; outside it the player's own vanilla / ParCool settings are as they were.
     */
    public static final ForgeConfigSpec.BooleanValue CROUCH_TOGGLE, PRONE_TOGGLE, LEAN_TOGGLE, SLOW_WALK_TOGGLE;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        SLIM_ARMS = b.comment("Draw every player's arms at the slim skin's width (3 px instead of 4 px): third person, first-person hands, TaCZ gun hands, M6S gadget hands, First Person's body. Slim skins stay as they are. Looks only (no hitbox change). 팔 두께를 slim 수준으로.")
                .define("slimArms", true);
        b.comment("Siege mode keys (M6S). Press = toggle, hold = only while held. Inside the Siege mode only; the keys themselves are in Controls (M6S, M6S: Siege mode keys).",
                "시즈 모드 키 설정. 토글/누르고 있기 선택. 모드 안에서만 적용되고 키 배치는 조작 설정의 M6S 범주에서 바꿉니다.").push("siegeControls");
        CROUCH_TOGGLE = b.comment("Crouch (C) is a toggle in the mode (false: held). 앉기 토글").define("crouchToggle", true);
        PRONE_TOGGLE = b.comment("Prone (Left Ctrl, ParCool's crawl) is a toggle in the mode (false: held). 엎드리기 토글").define("proneToggle", true);
        LEAN_TOGGLE = b.comment("Lean (Q / E) is a toggle (false: lean only while held). 기울이기 토글").define("leanToggle", true);
        SLOW_WALK_TOGGLE = b.comment("Slow walk (Left Alt) is a toggle (false: only while held). 느리게 걷기 토글").define("slowWalkToggle", false);
        b.pop();
        SPEC = b.build();
    }

    private M6SClientConfig() {
    }

    /** a Siege press / hold setting, or its default while the file is not loaded yet */
    public static boolean get(ForgeConfigSpec.BooleanValue v) {
        try {
            return SPEC.isLoaded() ? v.get() : v.getDefault();
        } catch (IllegalStateException e) {
            return v.getDefault();
        }
    }

    /** the setting, or its default while the file is not loaded yet (the first resource load can come before it) */
    public static boolean slimArms() {
        try {
            return !SPEC.isLoaded() || SLIM_ARMS.get();
        } catch (IllegalStateException e) {
            return true;
        }
    }
}
