package com.portvalkyrie.m6s.client;

import net.minecraft.client.Minecraft;
import net.minecraftforge.client.settings.IKeyConflictContext;
import net.minecraftforge.client.settings.KeyConflictContext;

/**
 * When the M6S Siege keys are live (2026-11-18). Forge hands a key's presses only to mappings whose context is active
 * (KeyMappingLookup.getAll), and isDown() is false while it is not, so a Siege key bound to the same key as something of
 * vanilla's or another mod's takes nothing from it outside the mode:
 * <ul>
 *   <li>{@link #SIEGE}: no screen open and the server says the Siege mode is on for this player (match/SiegeMode), or the
 *   view is on a drone or a camera. It says it conflicts with IN_GAME (so Forge's modifier rules treat it as an in-game
 *   key: Shift, Ctrl or Alt held do not switch it off) and with the other two.</li>
 *   <li>{@link #VIEW}: no screen open and the view on a drone or a camera (the next drone / camera key).</li>
 *   <li>{@link #PROFILE}: never active: the M6S Siege profile's own rows (sprint, crouch, prone, ...: SiegeBindings),
 *   which are settings, not keys; their key is put on vanilla's or the other mod's mapping while the mode is on
 *   (SiegeKeys). They conflict with nothing, so the controls screen marks no clash for them.</li>
 * </ul>
 */
public enum SiegeKeyContext implements IKeyConflictContext {
    SIEGE {
        @Override
        public boolean isActive() {
            Minecraft mc = Minecraft.getInstance();
            return mc.screen == null && (com.portvalkyrie.m6s.match.SiegeMode.clientOn || DroneClient.away());
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this || other == VIEW || other == KeyConflictContext.IN_GAME;
        }
    },
    VIEW {
        @Override
        public boolean isActive() {
            return Minecraft.getInstance().screen == null && DroneClient.away();
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this || other == SIEGE;
        }
    },
    PROFILE {
        @Override
        public boolean isActive() {
            return false;
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return false;
        }
    }
}
