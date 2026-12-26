package com.portvalkyrie.m6s.rappel;

import com.portvalkyrie.m6s.rappel.Rappel.Start;
import com.portvalkyrie.m6s.siege.BarricadeBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** World queries for attaching to a rope; no player-session or movement side effects. */
final class RappelAnchors {
    /** 발에서 이 높이까지의 지붕 끝에 줄을 걸 수 있음 */
    private static final int REACH_UP = 32;
    /** 이보다 먼 지붕 끝은 거의 바로 위에 있을 때만 겨눌 수 있음 */
    private static final double AIM_NEAR = 14;
    /** 벽에서 줄을 걸 수 있는 가로 거리 (달리는 중이면 더 멀리) */
    private static final double REACH = 3, REACH_RUN = 5;
    /** 벽에서 튀어나온 처마·난간을 이만큼까지 허용 */
    private static final int OVERHANG = 4;
    /** 처마·난간 끝의 최대 두께 (더 두꺼우면 윗층으로 봄) */
    private static final int RIM = 3;

    private RappelAnchors() {
    }

    /**
     * Where a player could hook on right now (either side: the client asks it for the prompt): inside at an open
     * window or out on a ledge under the eaves, looking out, the roof over that wall (leaning out); standing at an edge
     * looking out, that edge (whatever the crosshair finds further off); else the edge aimed at (from above only the
     * one at the feet); else the top of the wall faced.
     */
    static Start find(Player p) {
        Start s = fromWindow(p);
        if (s != null && Rappel.canStart(p, s)) return s;
        s = fromAbove(p);
        if (s != null && Rappel.canStart(p, s)) return s;
        s = fromAim(p);
        if (s != null && Rappel.canStart(p, s)) return s;
        s = fromBelow(p);
        return s != null && Rappel.canStart(p, s) ? s : null;
    }

    /** an edge's hang and the column outside it the rappeller starts over */
    private record Edge(Hang hang, Vec3 col) {
    }

    /** how far up a rappel spot must see the sky */
    private static final int SKY = 24;

    /** nothing with a body over p for SKY blocks (or up to the build height) */
    static boolean sky(net.minecraft.world.level.Level level, BlockPos p) {
        int top = Math.min(p.getY() + SKY, level.getMaxBuildHeight());
        for (BlockPos.MutableBlockPos m = p.mutable().move(Direction.UP); m.getY() < top; m.move(Direction.UP)) {
            if (!RappelGeo.free(level, m)) {
                return false;
            }
        }
        return true;
    }

    /** a body that spans the whole cell across (a full block, a slab, a step), not a shutter, rail or pane */
    private static boolean spans(net.minecraft.world.level.BlockGetter level, BlockPos p) {
        var s = level.getBlockState(p).getCollisionShape(level, p);
        return !RappelGeo.thin(level.getBlockState(p)) && !s.isEmpty() && s.min(Direction.Axis.X) < 0.01 && s.max(Direction.Axis.X) > 0.99
                && s.min(Direction.Axis.Z) < 0.01 && s.max(Direction.Axis.Z) > 0.99;
    }

    /**
     * Eaves b standing over a lower storey's ledge (a stepped wall: the upper storey set back under the eaves): the
     * row of the ledge's top, where the eaves' column meets that storey's wall with a drop in front of it; or
     * Integer.MIN_VALUE. Shutters and rails on the ledge don't count.
     */
    private static int ledgeUnder(net.minecraft.world.level.BlockGetter level, BlockPos b, Direction out) {
        for (int d = 2; d <= 8; d++) {
            BlockPos c = b.below(d);
            if (!spans(level, c)) {
                continue;
            }
            BlockPos o = c.relative(out);
            boolean drop = RappelGeo.free(level, o) && RappelGeo.free(level, o.below()) && RappelGeo.free(level, o.below(2));
            return drop && !RappelGeo.free(level, c.below()) ? c.getY() : Integer.MIN_VALUE;
        }
        return Integer.MIN_VALUE;
    }

    /** the bottom of the overhang in cell p (an eave's slab) */
    private static double under(net.minecraft.world.level.BlockGetter level, BlockPos p) {
        return p.getY() + level.getBlockState(p).getCollisionShape(level, p).min(Direction.Axis.Y);
    }

    /**
     * The rope tied on edge block b, its outside toward `out`: the wall straight under it, or one in under it (eaves
     * sticking out, the head stops under them); eaves over a lower storey's ledge hang the rappeller off that storey's
     * wall, the outermost face, the rope on the eaves' outer face. From the roof the rappeller goes over and hangs at the
     * top; from below they hang where they are (no higher than the top), and must be near the wall.
     */
    private static Start onEdge(Player p, net.minecraft.world.level.Level level, BlockPos b, Direction out, boolean fromRoof) {
        // 발에서 1.5칸 이하인 끝에는 줄을 걸지 않음 (뛰어넘는 높이)
        if (!fromRoof && b.getY() + height(level, b) - p.getY() <= com.portvalkyrie.m6s.siege.Vault.LOW_MAX) {
            return null;
        }
        if (fromRoof) {      // 깊은 처마 위에서는 끝을 넘어 안쪽 벽으로 내려감
            Start deep = underRim(p, level, b, out);
            if (deep != null) {
                return deep;
            }
        }
        Edge e = edgeAt(level, b, out);
        if (e == null) {
            return null;
        }
        Start s = onHang(p, level, e, e.hang, out, fromRoof);
        if (s == null && e.hang.lip() == 0 && !e.hang.ledge() && !RappelGeo.firm(level, e.hang.refY(), b.getX(), b.getZ())) {
            s = onHang(p, level, e, e.hang.asLoose(), out, fromRoof);      // 테두리가 계단·반블록이면 그것을 벽으로 보고 다시 확인
        }
        return s;
    }

    private static Start onHang(Player p, net.minecraft.world.level.Level level, Edge e, Hang h, Direction out, boolean fromRoof) {
        // from the roof: over the edge, at the top; from below: pulled 1.5 off the ground, no higher than the top
        Vec3 from = fromRoof ? e.col.with(Direction.Axis.Y, h.topFeet()) : p.position().with(Direction.Axis.Y, Math.min(p.getY() + 1.5, h.topFeet()));
        RappelGeo.Held held = RappelGeo.hold(level, h, from, out.getStepX(), out.getStepZ());
        if (held == null || !RappelGeo.anchorable(level, h, held)) {
            return null;
        }
        if (!fromRoof && held.pos().subtract(p.position()).horizontalDistance() > reach(p) + 0.5) {
            return null;
        }
        if (!level.noCollision(p, p.getDimensions(p.getPose()).makeBoundingBox(held.pos()))) {
            return null;
        }
        return new Start(h, held, fromRoof);
    }

    /** The hang on edge block b, its outside toward `out` (see onEdge), or null. */
    private static Edge edgeAt(net.minecraft.world.level.Level level, BlockPos b, Direction out) {
        if (!RappelGeo.solidVisible(level, b) || !RappelGeo.free(level, b.above()) || !RappelGeo.free(level, b.above(2)) || !RappelGeo.free(level, b.above(3))) {
            return null;
        }
        // outdoors only: open sky over the drop in front of the edge (a stairwell, hole, gallery or sill inside the
        // house has a ceiling or a roof over it); the edge itself may stand under eaves (a lower storey's ledge)
        if (!sky(level, b.relative(out))) {
            return null;
        }
        int top = b.getY() + 1;
        Hang h;
        Vec3 col;
        if (!RappelGeo.free(level, b.below())) {
            if (!RappelGeo.free(level, b.relative(out))) {
                return null;
            }
            h = new Hang(out, top, top - 1.5, 0, false);
            col = Vec3.atBottomCenterOf(b.relative(out));
        } else if (!RappelGeo.free(level, b.relative(out.getOpposite()).below()) && RappelGeo.free(level, b.relative(out))) {   // eaves, 1 deep
            int ledge = ledgeUnder(level, b, out);
            if (ledge != Integer.MIN_VALUE) {      // over a ledge: off the lower storey's wall, the outline read at its top
                h = new Hang(out, top, under(level, b) - 1.82, 0, false, ledge - 1);
                col = Vec3.atBottomCenterOf(b.relative(out));
            } else {
                h = new Hang(out, top, under(level, b) - 1.82, 1, false);
                col = Vec3.atBottomCenterOf(b);
            }
        } else {
            return null;
        }
        return new Edge(h, col);
    }

    private static double reach(Player p) {
        return p.isSprinting() ? REACH_RUN : REACH;
    }

    /**
     * 벽 w 바로 앞 칸이 u줄에서 막힐 때(처마·난간·발코니 밑) 안쪽 벽에 붙는 매달림을 만듦.
     * 바깥으로 OVERHANG칸 안에 하늘이 열려야 하고, 끝이 얇고 그 위가 비어 있어야 함 (실내·윗층은 제외).
     */
    private static Hang underHang(net.minecraft.world.level.Level level, BlockPos w, Direction out, int u) {
        BlockPos o = w.relative(out).atY(u);
        if (RappelGeo.free(level, o) || !RappelGeo.free(level, o.below()) || !RappelGeo.free(level, o.below(2)) || !RappelGeo.free(level, o.below(3))
                || !RappelGeo.firm(level, u - 2, w.getX(), w.getZ())) {
            return null;
        }
        for (int v = 3; v <= 5 && RappelGeo.free(level, o.atY(u - v)); v++) {      // 처마 중간에 보가 내려와 있으면 그 아래로 봄
            Hang h = underHang(level, o, out, u, u - v);
            if (h != null) {
                return h;
            }
        }
        return null;
    }

    /** 처마 끝 칸의 양옆이 트였는지 확인 (방 안에서 창·문으로 내다보는 경우는 제외) */
    private static boolean wide(net.minecraft.world.level.Level level, BlockPos c, Direction out) {
        int shut = 0;
        for (int i = -2; i <= 2; i++) {
            if (!RappelGeo.free(level, c.relative(out.getClockWise(), i))) {
                shut++;
            }
        }
        return shut <= 1;
    }

    private static Hang underHang(net.minecraft.world.level.Level level, BlockPos o, Direction out, int u, int see) {
        for (int n = 1; n <= OVERHANG; n++) {
            BlockPos c = o.relative(out, n).atY(see);
            if (!RappelGeo.free(level, c)) {
                return null;
            }
            if (!sky(level, c)) {
                continue;
            }
            if (n > 1 && !wide(level, c.relative(out.getOpposite()), out)) {
                return null;
            }
            BlockPos r = o.relative(out, n - 1).atY(see + 1);
            int y = r.getY();
            while (y <= u + RIM && RappelGeo.free(level, r.atY(y))) {
                y++;
            }
            int bottom = y;
            while (y <= bottom + RIM && !RappelGeo.free(level, r.atY(y))) {
                y++;
            }
            if (y == bottom || y > bottom + RIM || !RappelGeo.free(level, r.atY(y + 1)) || !RappelGeo.free(level, r.atY(y + 2))) {
                return null;
            }
            return new Hang(out, y, under(level, o) - 1.82, n, false, u - 2, u, false);
        }
        return null;
    }

    /** 처마 밑 매달림을 시작할 수 있는지 확인 (feet: 매달릴 발 높이) */
    private static Start startUnder(Player p, net.minecraft.world.level.Level level, BlockPos w, Direction out, int u, double feet, boolean fromRoof, Vec3 over) {
        Hang h = underHang(level, w, out, u);
        if (h == null) {
            return null;
        }
        Vec3 from = Vec3.atBottomCenterOf(w.relative(out)).with(Direction.Axis.Y, Math.min(feet, h.topFeet()));
        RappelGeo.Held held = RappelGeo.hold(level, h, from, out.getStepX(), out.getStepZ());
        if (held == null || !RappelGeo.anchorable(level, h, held)
                || !level.noCollision(p, p.getDimensions(p.getPose()).makeBoundingBox(held.pos()))) {
            return null;
        }
        return new Start(h, held, fromRoof, over);
    }

    /** 벽 w 앞 칸을 y줄부터 올려다보고 처음 막히는 줄에 매달림을 만듦 */
    private static Start lookUnder(Player p, net.minecraft.world.level.Level level, BlockPos w, Direction out, int y, double feet, Vec3 over) {
        BlockPos o = w.relative(out);
        for (int u = y; u <= y + REACH_UP - 2; u++) {
            if (!RappelGeo.free(level, o.atY(u))) {
                return startUnder(p, level, w, out, u, feet, false, over);
            }
        }
        return null;
    }

    /** 지붕 끝 b가 벽에서 2칸 이상 튀어나왔으면 안쪽 벽을 찾아 매달림을 만듦 */
    private static Start underRim(Player p, net.minecraft.world.level.Level level, BlockPos b, Direction out) {
        if (!sky(level, b.relative(out))) {
            return null;
        }
        int bottom = b.getY();
        while (!RappelGeo.free(level, b.atY(bottom - 1))) {
            if (b.getY() - --bottom >= RIM) {
                return null;
            }
        }
        for (int n = 1; n <= OVERHANG; n++) {
            BlockPos w = b.relative(out.getOpposite(), n);
            int u = bottom;
            for (int d = 0; d < RIM && !RappelGeo.free(level, w.relative(out).atY(u - 1)); d++) {
                u--;
            }
            for (int d = 0; d < RIM && RappelGeo.free(level, w.relative(out).atY(u)); d++) {
                u++;
            }
            if (!RappelGeo.firm(level, u - 2, w.getX(), w.getZ())) {
                continue;
            }
            return n == 1 ? null : startUnder(p, level, w, out, u, u, true, null);
        }
        return null;
    }

    /** 발밑이나 바로 옆의 낮은 바닥(두꺼운 눈, 반블록, 흙길). 걸어서 올라서는 높이라 벽으로 보지 않음 */
    private static boolean low(Player p, net.minecraft.world.level.Level level, BlockPos c) {
        return c.getY() <= p.blockPosition().getY() + 1 && c.getY() + height(level, c) <= p.getY() + p.getStepHeight() + 0.01;
    }

    /** the height of the body in cell p over its floor (0 if none): a carpet is low, a sill is not */
    private static double height(net.minecraft.world.level.BlockGetter level, BlockPos p) {
        var s = level.getBlockState(p).getCollisionShape(level, p);
        return s.isEmpty() ? 0 : s.max(Direction.Axis.Y);
    }

    /**
     * Inside at an open window (on the floor before it, its inner face within 1.5, or standing in it on its sill), or
     * out on a ledge under the eaves at its rim, looking out (within 70 degrees of straight out; up or down doesn't
     * matter): the rope goes up to the roof edge over that wall, never the sill or the rim, and the rappeller leans out
     * over the sill or the rim onto the wall outside, off its outermost face, about at the opening's height.
     */
    private static Start fromWindow(Player p) {
        if (!p.onGround()) {
            return null;
        }
        net.minecraft.world.level.Level level = p.level();
        Vec3 look = Vec3.directionFromRotation(0, p.getYRot());
        BlockPos feet = p.blockPosition();
        List<Direction> ways = new ArrayList<>();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (d.getStepX() * look.x + d.getStepZ() * look.z >= 0.342) {     // cos 70
                ways.add(d);
            }
        }
        ways.sort(java.util.Comparator.comparingDouble(d -> -(d.getStepX() * look.x + d.getStepZ() * look.z)));
        for (Direction d : ways) {
            Start s = throughWindow(p, level, feet, d);
            if (s == null) {
                s = overLedge(p, level, feet, d);
            }
            if (s != null) {
                return s;
            }
        }
        return null;
    }

    /**
     * A window ahead toward d: its opening 2 open cells over a sill (on the floor before it the sill is the cell at the
     * feet, so a doorway, open at the feet, never is one; standing in it, the room's floor is lower than the sill), a
     * lintel over it, the open air beyond (glass in it, or a barricade in front of it, shuts it).
     */
    private static Start throughWindow(Player p, net.minecraft.world.level.Level level, BlockPos feet, Direction d) {
        for (int k = 0; k <= 2; k++) {
            BlockPos o = feet.relative(d, k);
            if (k > 0) {
                double face = d.getAxis() == Direction.Axis.X ? (d.getStepX() > 0 ? o.getX() : o.getX() + 1)
                        : (d.getStepZ() > 0 ? o.getZ() : o.getZ() + 1);
                double at = d.getAxis() == Direction.Axis.X ? p.getX() : p.getZ();
                if (Math.abs(face - at) > 1.5) {
                    return null;
                }
                if (k == 2 && (!RappelGeo.free(level, feet.relative(d)) || !RappelGeo.free(level, feet.relative(d).above()))) {
                    return null;
                }
            }
            int yo = k == 0 ? feet.getY() : feet.getY() + 1;
            BlockPos in = o.relative(d.getOpposite()), out = o.relative(d);
            if (!RappelGeo.free(level, o.atY(yo)) || !RappelGeo.free(level, o.atY(yo + 1)) || !spans(level, o.atY(yo - 1))
                    || RappelGeo.free(level, o.atY(yo + 2)) && RappelGeo.free(level, o.atY(yo + 3))
                    || k == 0 && height(level, in.atY(yo - 1)) > 0.2      // on the sill: the room's floor lower (no doorway)
                    || k > 0 && (BarricadeBlock.standing(level.getBlockState(in.atY(yo)))
                            || BarricadeBlock.standing(level.getBlockState(in.atY(yo + 1))))
                    || !RappelGeo.free(level, out.atY(yo)) || !RappelGeo.free(level, out.atY(yo + 1))) {
                continue;
            }
            BlockPos edge = roofOver(level, o, d, yo);
            Edge e = edge == null ? null : edgeAt(level, edge, d);
            if (e == null) {      // 창 위로 처마·난간이 튀어나와 있으면 그 밑에 매달림
                return lookUnder(p, level, o, d, yo + 2, yo - 0.3, Vec3.atBottomCenterOf(o.atY(yo)).add(0, 0.05, 0));
            }
            Hang h = e.hang;
            Vec3 near = Vec3.atBottomCenterOf(o.relative(d, 2)).with(Direction.Axis.Y, Math.min(yo - 0.3, h.topFeet()));
            RappelGeo.Held held = RappelGeo.hold(level, h, near, d.getStepX(), d.getStepZ());
            if (held == null || !RappelGeo.anchorable(level, h, held) || held.pos().distanceTo(Vec3.atCenterOf(o)) > 3
                    || !level.noCollision(p, p.getDimensions(p.getPose()).makeBoundingBox(held.pos()))) {
                return null;
            }
            return new Start(h, held, false, Vec3.atBottomCenterOf(o.atY(yo)).add(0, 0.05, 0));
        }
        return null;
    }

    /**
     * The roof edge over wall column o (outside toward d), from an opening at yo: the column's real top (4 free above)
     * within REACH_UP, or eaves sticking out over it near that top; null if anything outside juts out lower (a balcony,
     * a canopy) or there is no top.
     */
    private static BlockPos roofOver(net.minecraft.world.level.Level level, BlockPos o, Direction d, int yo) {
        BlockPos h = o.relative(d);
        for (int y = yo + 2; y <= yo + REACH_UP; y++) {
            BlockPos at = o.atY(y);
            if (RappelGeo.free(level, at.below()) || !RappelGeo.free(level, at) || !RappelGeo.free(level, at.above()) || !RappelGeo.free(level, at.above(2)) || !RappelGeo.free(level, at.above(3))) {
                continue;
            }
            for (int yy = yo; yy <= y + 1; yy++) {
                BlockPos hy = h.atY(yy);
                if (!RappelGeo.free(level, hy)) {
                    return yy >= y - 3 ? hy : null;
                }
            }
            return at.below();
        }
        return null;
    }

    /**
     * Out on a ledge with the eaves straight over it (a stepped wall), at its rim looking out: over the rim onto the
     * ledge's wall below it, the rope from the eaves (never the rim). Shutters or a rail at the rim don't stop it.
     */
    private static Start overLedge(Player p, net.minecraft.world.level.Level level, BlockPos feet, Direction d) {
        for (int k = 1; k <= 2; k++) {
            BlockPos c = feet.relative(d, k);
            if (spans(level, c) || spans(level, c.above())) {
                return null;
            }
            int drop = 0;
            while (drop < 3 && !spans(level, c.below(drop + 1))) {
                drop++;
            }
            if (drop < 3) {
                if (drop > 1) {
                    return null;
                }
                continue;
            }
            BlockPos col = c.relative(d.getOpposite());
            BlockPos rim = spans(level, col.atY(feet.getY())) ? col.atY(feet.getY()) : col.atY(feet.getY() - 1);
            if (!spans(level, rim)) {
                return null;
            }
            for (int y = rim.getY() + 3; y <= rim.getY() + 8; y++) {
                BlockPos eave = col.atY(y);
                if (RappelGeo.free(level, eave)) {
                    continue;
                }
                Edge e = edgeAt(level, eave, d);
                if (e == null || !e.hang.ledge() || e.hang.refY() != rim.getY() - 1) {
                    return null;
                }
                Hang h = e.hang;
                double rimTop = rim.getY() + height(level, rim);
                Vec3 near = Vec3.atBottomCenterOf(col.relative(d, 2)).with(Direction.Axis.Y, Math.min(rimTop - 1.6, h.topFeet()));
                RappelGeo.Held held = RappelGeo.hold(level, h, near, d.getStepX(), d.getStepZ());
                if (held == null || !RappelGeo.anchorable(level, h, held)
                        || !level.noCollision(p, p.getDimensions(p.getPose()).makeBoundingBox(held.pos()))) {
                    return null;
                }
                Vec3 over = Vec3.atBottomCenterOf(col).add(Vec3.atLowerCornerOf(d.getNormal()).scale(0.45)).with(Direction.Axis.Y, rimTop + 0.1);
                return new Start(h, held, false, over);
            }
            return null;
        }
        return null;
    }

    /** looking at the edge itself: an eave, a roof's rim, a wall's top (its outer face, its top, or under it from below) */
    private static Start fromAim(Player p) {
        net.minecraft.world.level.Level level = p.level();
        Vec3 eye = p.getEyePosition();
        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(REACH_UP + 2)), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, p));
        if (hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        // 먼 곳은 높은 지붕만 봄 (멀리 있는 낮은 담은 제외)
        Vec3 far = hit.getLocation().subtract(eye);
        if (far.length() > AIM_NEAR && far.horizontalDistance() > reach(p) + OVERHANG) {
            return null;
        }
        BlockPos b = hit.getBlockPos();
        if (RappelGeo.thin(level.getBlockState(b))) {      // 눈을 보고 있으면 그 밑의 블록으로 봄
            b = b.below();
        }
        if (RappelGeo.invisible(level, b) || b.getY() > p.getBlockY() + REACH_UP) {
            return null;
        }
        boolean fromRoof = p.getY() >= b.getY() + 0.5;
        if (fromRoof) {   // from above only the edge being stood at: across within 2, its top within 1 of the feet
            double dx = Math.max(0, Math.max(b.getX() - p.getX(), p.getX() - b.getX() - 1));
            double dz = Math.max(0, Math.max(b.getZ() - p.getZ(), p.getZ() - b.getZ() - 1));
            double top = b.getY() + level.getBlockState(b).getCollisionShape(level, b).max(Direction.Axis.Y);
            if (Math.hypot(dx, dz) > 2 || Math.abs(top - p.getY()) > 1.05) {
                return null;
            }
        }
        Direction out = hit.getDirection();
        if (!out.getAxis().isHorizontal()) {
            Vec3 toward = Vec3.atCenterOf(b).subtract(p.position());
            Direction best = null;
            double bestDot = 0.2;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if (!RappelGeo.free(level, b.relative(d)) || !RappelGeo.free(level, b.relative(d).below())) {
                    continue;
                }
                double dot = (d.getStepX() * toward.x + d.getStepZ() * toward.z) * (fromRoof ? 1 : -1);
                if (dot > bestDot) {
                    best = d;
                    bestDot = dot;
                }
            }
            if (best == null) {
                return null;
            }
            out = best;
        }
        return onEdge(p, level, b, out, fromRoof);
    }

    /**
     * Standing on a roof or ledge looking out: the first column ahead (1-2 out) with a drop of 3+ under the feet
     * (shutters, rails and panes on the way down don't stop it); the edge is the first body under the feet's level,
     * the slab stood on included.
     */
    private static Start fromAbove(Player p) {
        if (!p.onGround()) {
            return null;
        }
        net.minecraft.world.level.Level level = p.level();
        Direction f = p.getDirection();
        BlockPos feet = p.blockPosition();
        for (int k = 1; k <= 2; k++) {
            BlockPos c = feet.relative(f, k);
            if (k == 1 && !RappelGeo.free(level, c) && low(p, level, c) && RappelGeo.free(level, c.above()) && RappelGeo.free(level, c.above(2))) {
                continue;          // 가장자리가 눈이나 반블록만큼만 높음
            }
            if (!RappelGeo.free(level, c) || !RappelGeo.free(level, c.above())) {
                return null;
            }
            int drop = 0;
            while (drop < 3 && !spans(level, c.below(drop + 1))) {
                drop++;
            }
            if (drop < 3) {
                if (drop > 1) {
                    return null;
                }
                continue;          // a lower lip (eaves): the drop may be one further out
            }
            BlockPos e = c.relative(f.getOpposite());
            for (int y = spans(level, e.atY(feet.getY())) ? feet.getY() : feet.getY() - 1; y >= feet.getY() - 3; y--) {
                if (!RappelGeo.free(level, e.atY(y))) {
                    return onEdge(p, level, e.atY(y), f, true);
                }
            }
            return null;
        }
        return null;
    }

    /**
     * Facing an outer wall: its column's real top (solid, 4 free above: past every window) 2-32 over the feet. The
     * rope goes up the column outside it; eaves sticking out over it near the top are where it is tied, anything lower
     * in the way (a balcony, an upper floor sticking out) means no rappel here.
     */
    private static Start fromBelow(Player p) {
        net.minecraft.world.level.Level level = p.level();
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        double len = Math.min(reach(p) / Math.max(look.horizontalDistance(), 0.2), REACH_UP);      // 올려다봐도 가로 거리는 같음
        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(look.scale(len)), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, p));
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getDirection().getAxis().isHorizontal()
                || RappelGeo.invisible(level, hit.getBlockPos())) {
            return null;
        }
        Direction out = hit.getDirection();
        for (int in = 0; in <= 2; in++) {      // 창 안쪽 바리케이드를 보고 있으면 바깥벽까지 나와서 봄
            BlockPos w = hit.getBlockPos().relative(out, in);
            if (in > 0 && !RappelGeo.free(level, w)) {
                break;
            }
            Start s = upWall(p, level, w, out);
            if (s == null) {
                s = lookUnder(p, level, w, out, p.blockPosition().getY() + 2, p.getY() + 1.5, null);
            }
            if (s != null) {
                return s;
            }
        }
        return null;
    }

    /** 바깥벽 w를 따라 올라가 지붕 끝을 찾음 */
    private static Start upWall(Player p, net.minecraft.world.level.Level level, BlockPos w, Direction out) {
        BlockPos h = w.relative(out);
        int feet = p.blockPosition().getY();
        for (int y = Math.max(feet + 2, w.getY() + 1); y <= feet + REACH_UP; y++) {
            BlockPos at = w.atY(y);
            if (RappelGeo.free(level, at.below()) || !RappelGeo.free(level, at) || !RappelGeo.free(level, at.above()) || !RappelGeo.free(level, at.above(2)) || !RappelGeo.free(level, at.above(3))) {
                continue;
            }
            for (int yy = feet; yy <= y + 1; yy++) {
                BlockPos hy = h.atY(yy);
                if (RappelGeo.free(level, hy) || low(p, level, hy)) {
                    continue;
                }
                if (yy >= y - 3 && yy >= feet + 2) {
                    return onEdge(p, level, hy, out, false);     // eaves
                }
                return null;
            }
            return onEdge(p, level, at.below(), out, false);
        }
        return null;
    }

}
