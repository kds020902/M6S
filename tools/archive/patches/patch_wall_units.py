"""One-off: walls take normalised bullet units, one cell per wall per bullet, half for each wall crossed."""
S = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(S + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(S + path, "w", encoding="utf-8").write(s)


patch("siege/BreakableBlock.java", [(
    "        WOOD(20f), CONCRETE(40f), BARRICADE(12f);",
    "        /** in wall units: a pistol round is 1, a big calibre 2 (concrete: 1 per big-calibre round, nothing else) */\n"
    "        WOOD(20f), CONCRETE(40f), BARRICADE(15f);")])

patch("siege/Breakables.java", [
    ("""    /** a barricade's hit points: three melee hits, or about a rifle magazine */
    public static final float BARRICADE_HP = 150f;""",
     """    /** a barricade's hit points (wall units): three melee hits, or a magazine of any normal gun, not one sniper shot */
    public static final float BARRICADE_HP = BreakableBlock.Kind.BARRICADE.hp;
    /** the pack's median pistol round: one wall unit */
    private static final float PISTOL = 8.6f;"""),
    ("""    // ---------------------------------------------------------------- damage
""", """    // ---------------------------------------------------------------- bullets against walls

    /**
     * What one bullet does to walls, kept across its ticks. units: its normalised wall damage,
     * clamp(damage / 8.6, 0.25, 2), a big calibre (damage 14+ or .338/.50/12.7/.408 ammo) 2, a shotgun pellet
     * (clamped) x 2 / pellets so a shell is about 4. Concrete only takes big calibres, 1 unit each. Each wall the
     * bullet crosses halves what it does to the next.
     */
    public static final class BulletWall {
        final it.unimi.dsi.fastutil.longs.LongOpenHashSet done = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        long last = Long.MIN_VALUE;
        boolean inWall;
        float factor = 1f;
        float units = -1f;
        boolean big;
        boolean skip;

        public boolean ready() {
            return units >= 0;
        }

        public void init(float damage, ResourceLocation ammo, int pellets, boolean explosive) {
            String a = ammo == null ? "" : ammo.getPath().toLowerCase(java.util.Locale.ROOT);
            big = pellets <= 1 && (damage >= 14f || a.contains("338") || a.contains("50bmg") || a.contains("50_bmg")
                    || a.contains("127") || a.contains("12_7") || a.contains("408") || a.equals("50"));
            float u = Math.max(0.25f, Math.min(2f, damage / PISTOL));
            units = big ? 2f : pellets > 1 ? u * 2f / pellets : u;
            skip = explosive;   // explosive rounds open walls by their blast, like grenades
        }
    }

    // ---------------------------------------------------------------- damage
"""),
    ("""    /**
     * A bullet's step this tick, from where onBulletTick is about to trace it (its HEAD: tacz-tweaks cancels the
     * method after its own ray trace, so nothing after that runs). The bullet flies through our wood and
     * barricades (BlockRayTraceMixin), so each wooden block it crosses takes its damage once and each barricade
     * once; the step ends at the first solid block that stops bullets.
     */
    public static void bulletPass(ServerLevel level, Vec3 from, Vec3 motion, LongSet done, float dmg) {
        double len = motion.length();
        if (len < 1e-4 || dmg <= 0) {
            return;
        }""", """    /**
     * A bullet's step this tick, from where onBulletTick is about to trace it (its HEAD: tacz-tweaks cancels the
     * method after its own ray trace, so nothing after that runs). The bullet flies through our wood and
     * barricades (BlockRayTraceMixin). No collateral: in each wall only the first breakable cell it enters takes
     * damage; the cells behind or beside it in the same wall are skipped until the ray comes out into air or a
     * non-breakable block, and the next wall takes half. Concrete stops it (big calibres chip the cell they hit).
     */
    public static void bulletPass(ServerLevel level, Vec3 from, Vec3 motion, BulletWall w) {
        double len = motion.length();
        if (len < 1e-4 || w.skip || !w.ready()) {
            return;
        }"""),
    ("""        for (int i = 0; i <= steps; i++, p = p.add(step)) {
            mp.set(Math.floor(p.x), Math.floor(p.y), Math.floor(p.z));
            BlockState s = level.getBlockState(mp);
            if (s.isAir()) {
                continue;
            }
            if (bulletPasses(s)) {
                BreakableBlock b = (BreakableBlock) s.getBlock();
                if (b.kind == BreakableBlock.Kind.BARRICADE) {
                    List<BlockPos> unit = unit(level, mp.immutable());
                    if (!unit.isEmpty() && done.add(anchor(unit).asLong())) {
                        barricadeDamage(level, unit, dmg);
                    }
                } else if (done.add(mp.asLong())) {
                    damage(level, mp.immutable(), dmg);
                }
                continue;
            }
            if (!s.is(BULLET_IGNORE) && !s.getCollisionShape(level, mp).isEmpty()) {
                return;
            }
        }""", """        for (int i = 0; i <= steps; i++, p = p.add(step)) {
            mp.set(Math.floor(p.x), Math.floor(p.y), Math.floor(p.z));
            long cell = mp.asLong();
            if (cell == w.last) {
                continue;
            }
            w.last = cell;
            BlockState s = level.getBlockState(mp);
            if (s.getBlock() instanceof BreakableBlock b) {
                boolean first = !w.inWall;
                w.inWall = true;
                if (b.kind == BreakableBlock.Kind.CONCRETE) {   // stops the bullet
                    if (first && w.big && w.done.add(cell)) {
                        damage(level, mp.immutable(), 1f * w.factor);
                    }
                    return;
                }
                if (first) {
                    if (b.kind == BreakableBlock.Kind.BARRICADE) {
                        List<BlockPos> unit = unit(level, mp.immutable());
                        if (!unit.isEmpty() && w.done.add(anchor(unit).asLong())) {
                            barricadeDamage(level, unit, w.units * w.factor);
                        }
                    } else if (w.done.add(cell)) {
                        damage(level, mp.immutable(), w.units * w.factor);
                    }
                }
                continue;
            }
            if (w.inWall) {          // out of that wall: the next one takes half
                w.inWall = false;
                w.factor *= 0.5f;
            }
            if (!s.isAir() && !s.is(BULLET_IGNORE) && !s.getCollisionShape(level, mp).isEmpty()) {
                return;
            }
        }"""),
])

patch("mixin/BulletPierceMixin.java", [
    ("""import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.server.level.ServerLevel;""", """import com.tacz.guns.api.TimelessAPI;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;"""),
    ("""import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;""", """import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;"""),
    (""" * tacz-tweaks cancels onBulletTick right after its own block ray trace. Each block (and each barricade) takes a
 * given bullet's damage once.
 */""", """ * tacz-tweaks cancels onBulletTick right after its own block ray trace. The bullet's wall damage is worked out
 * once from its damage, ammo and the gun's pellet count (Breakables.BulletWall).
 */"""),
    ("""    @Unique
    private final LongOpenHashSet m6s$hit = new LongOpenHashSet();

    @Inject(method = "onBulletTick", at = @At("HEAD"))
    private void m6s$step(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (self.level() instanceof ServerLevel level) {
            Vec3 from = self.position();
            float dmg = ((EntityKineticBullet) (Object) this).getDamage(from);
            Breakables.bulletPass(level, from, self.getDeltaMovement(), m6s$hit, dmg);
        }
    }""", """    @Shadow
    private ResourceLocation gunId;
    @Shadow
    private boolean explosion;
    @Unique
    private final Breakables.BulletWall m6s$wall = new Breakables.BulletWall();

    @Inject(method = "onBulletTick", at = @At("HEAD"))
    private void m6s$step(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (!(self.level() instanceof ServerLevel level)) {
            return;
        }
        Vec3 from = self.position();
        if (!m6s$wall.ready()) {
            EntityKineticBullet bullet = (EntityKineticBullet) (Object) this;
            int pellets = gunId == null ? 1
                    : TimelessAPI.getCommonGunIndex(gunId).map(i -> i.getBulletData().getBulletAmount()).orElse(1);
            m6s$wall.init(bullet.getDamage(from), bullet.getAmmoId(), pellets, explosion);
        }
        Breakables.bulletPass(level, from, self.getDeltaMovement(), m6s$wall);
    }"""),
])

patch("siege/Melee.java", [
    ("""    /** wood: three hits a block; a barricade (all its cells together): three hits */
    private static final float WOOD = 7f;""", """    /** wood (20 units): three hits a block; a barricade (all its cells together): three hits */
    private static final float WOOD = 7f;"""),
])
print("units patched")
