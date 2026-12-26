package com.portvalkyrie.m6s.cctv;

import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * What a camera keeps besides its block state: where it looks (the server's; saved as the turn away from the way the
 * block faces, so a rotated copy of the map still looks out from its wall), when it was broken (to be mended at the
 * next round's start even if its chunk was not loaded then), and until when it is switched off (Cctv.disable; not
 * saved). The block alone makes it, however the block got there, and it tells Cctv it is there as its chunk loads.
 */
public class CctvBlockEntity extends BlockEntity {
    /** the cameras this client has loaded: the drone key asks the server only where there is one to open (DroneClient) */
    private static final Set<CctvBlockEntity> CLIENT = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

    private float turn;
    private float pitch;
    /** game time it was broken at, 0 if never */
    long brokenAt;
    /** game time until which it is switched off */
    long disabledUntil;
    /** its look changed this tick: the watchers are told (Cctv.onTick) */
    boolean moved;

    public CctvBlockEntity(BlockPos pos, BlockState state) {
        super(Siege.CCTV_BE.get(), pos, state);
        pitch = CctvBlock.wall(state) ? 15 : 30;
    }

    private float base() {
        return getBlockState().getValue(CctvBlock.FACING).toYRot();
    }

    public float yaw() {
        return Mth.wrapDegrees(base() + turn);
    }

    public float pitch() {
        return pitch;
    }

    /** turned to yaw / pitch, kept inside what its mount allows */
    void look(float yaw, float pitch) {
        boolean wall = CctvBlock.wall(getBlockState());
        float t = Mth.wrapDegrees(Cctv.clampYaw(wall, base(), yaw) - base());
        float p = Cctv.clampPitch(wall, pitch);
        if (t != turn || p != this.pitch) {
            turn = t;
            this.pitch = p;
            moved = true;
            setChanged();
        }
    }

    public static boolean clientKnown() {
        synchronized (CLIENT) {
            CLIENT.removeIf(BlockEntity::isRemoved);
            return !CLIENT.isEmpty();
        }
    }

    public static void clientClear() {
        CLIENT.clear();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && level.isClientSide) {
            CLIENT.add(this);
        } else if (level != null) {
            Cctv.loaded(this);
        }
    }

    private void gone() {
        if (level != null && level.isClientSide) {
            CLIENT.remove(this);
        } else {
            Cctv.unloaded(this);
        }
    }

    @Override
    public void setRemoved() {
        gone();
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        gone();
        super.onChunkUnloaded();
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putFloat("Turn", turn);
        tag.putFloat("Pitch", pitch);
        if (brokenAt != 0) {
            tag.putLong("BrokenAt", brokenAt);
        }
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        boolean wall = CctvBlock.wall(getBlockState());
        if (tag.contains("Turn")) {
            float t = tag.getFloat("Turn");
            turn = !Float.isFinite(t) ? 0 : wall ? Mth.clamp(t, -Cctv.WALL_YAW, Cctv.WALL_YAW) : Mth.wrapDegrees(t);
        }
        if (tag.contains("Pitch")) {
            float p = tag.getFloat("Pitch");
            pitch = Float.isFinite(p) ? Cctv.clampPitch(wall, p) : pitch;
        }
        brokenAt = tag.getLong("BrokenAt");
    }
}
