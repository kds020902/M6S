package com.portvalkyrie.m6s.siege.softwall;

import net.minecraftforge.client.model.data.ModelProperty;

/** 부서지다 만 마루 한 칸의 겉모습. 만든 뒤 바꾸지 않아 청크를 굽는 스레드가 그대로 읽음 (client/SoftFloorModel) */
public final class SoftFloorLook {
    public static final ModelProperty<SoftFloorLook> LOOK = new ModelProperty<>();
    private final byte[] hp;
    /** 구운 면과 그것을 구운 모델 */
    public volatile Object baked;

    SoftFloorLook(byte[] hp) {
        this.hp = hp;
    }

    /** 조각의 금 단계: -1 없음, 0 온전, 1~3 금 */
    public int stage(int layer, int x, int z) {
        int h = hp[SoftFloor.at(layer, x, z)], max = SoftWallCore.SURF_HP;
        return h <= 0 ? -1 : h >= max ? 0 : h * 3 > max * 2 ? 1 : h * 3 > max ? 2 : 3;
    }
}
