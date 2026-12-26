package com.portvalkyrie.m6s.rappel;

import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;

/**
 * A rappeller's rope: tied along the roof edge whose surface is at edgeTop, `lip` blocks out from the wall (1 under
 * eaves that stick out over it). The player follows the wall's outline (RappelGeo) read at row wallY, round corners
 * and steps, held RappelGeo.OFF out from it, with the feet no higher than topFeet (eyes just over the edge, or the head
 * just under the eaves). Normally wallY is the row under the edge's block; under eaves that stand over a lower storey's
 * ledge (a stepped wall) it is that storey's wall top, so the rappeller hangs off the outermost face (ledge()). out0 is
 * the face it was hooked on, for when no wall is near enough to tell.
 */
public record Hang(Direction out0, int edgeTop, double topFeet, int lip, boolean inverted, int wallY, int under, boolean loose) {
    /** under 값이 없음 */
    public static final int NONE = Integer.MIN_VALUE;

    /** a hang on a flush wall: the outline read from the row under the roof edge's block */
    public Hang(Direction out0, int edgeTop, double topFeet, int lip, boolean inverted) {
        this(out0, edgeTop, topFeet, lip, inverted, edgeTop - 2);
    }

    public Hang(Direction out0, int edgeTop, double topFeet, int lip, boolean inverted, int wallY) {
        this(out0, edgeTop, topFeet, lip, inverted, wallY, NONE, false);
    }

    /** 튀어나온 처마·난간 밑에서 안쪽 벽에 붙어 매달림 (under: 벽 바로 앞 칸을 막는 가장 낮은 줄) */
    public boolean underEave() {
        return under != NONE;
    }

    /** 계단·반블록 테두리도 벽으로 보는 매달림으로 바꿈 */
    Hang asLoose() {
        return new Hang(out0, edgeTop, topFeet, lip, inverted, wallY, under, true);
    }

    /** 계단식 지붕 단차에 맞춰 지붕·벽 기준 높이를 dy만큼 옮김 */
    public Hang shifted(int dy) {
        if (dy == 0) {
            return this;
        }
        int nextUnder = under == NONE ? NONE : under + dy;
        return new Hang(out0, edgeTop + dy, topFeet + dy, lip, inverted, wallY + dy, nextUnder, loose);
    }

    /** the wall row the outline is read from */
    public int refY() {
        return wallY;
    }

    /** eaves over a lower storey's ledge: the outline is that storey's wall, the edge straight above it */
    public boolean ledge() {
        return !underEave() && wallY < edgeTop - 2;
    }

    public Hang flipped() {
        return new Hang(out0, edgeTop, topFeet, lip, !inverted, wallY, under, loose);
    }

    public Hang upright() {
        return inverted ? flipped() : this;
    }

    public void write(FriendlyByteBuf b) {
        b.writeEnum(out0);
        b.writeInt(edgeTop);
        b.writeDouble(topFeet);
        b.writeVarInt(lip);
        b.writeBoolean(inverted);
        b.writeInt(wallY);
        b.writeInt(under);
        b.writeBoolean(loose);
    }

    public static Hang read(FriendlyByteBuf b) {
        return new Hang(b.readEnum(Direction.class), b.readInt(), b.readDouble(), b.readVarInt(), b.readBoolean(), b.readInt(), b.readInt(), b.readBoolean());
    }
}
