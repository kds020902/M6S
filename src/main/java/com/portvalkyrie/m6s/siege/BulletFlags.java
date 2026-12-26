package com.portvalkyrie.m6s.siege;

/**
 * What M6S needs to know of a TACZ bullet that TACZ keeps private (mixin/BulletPierceMixin adds it to EntityKineticBullet):
 * whether it is an explosive round (a launcher's grenade: TACZ's "explosion" flag). The bullet traces read it
 * (BlockRayTraceMixin, TaczTweaksInteractionMixin): an explosive round meets our wood instead of flying on through it.
 * Here, not in the mixin package: that package's classes may not be referenced from anywhere else.
 */
public interface BulletFlags {
    boolean m6s$explosive();

    /** the bullet's wall state (Breakables.BulletWall): the pilot soft wall's trace reads where it stopped this tick (siege/softwall/SoftWall.traceHit) */
    default Breakables.BulletWall m6s$wall() {
        return null;
    }

    static boolean explosive(Object bullet) {
        return bullet instanceof BulletFlags f && f.m6s$explosive();
    }
}
