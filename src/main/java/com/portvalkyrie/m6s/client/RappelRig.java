package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

final class RappelRig {
    private static final RenderType TYPE = RenderType.entitySolid(new ResourceLocation("m6s", "textures/entity/rappel_line.png"));
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final int BLACK = 0x343a40, STEEL = 0x929b9f, GREY = 0x525e64, GOLD = 0xe39b36;
    private final ClientLevel level;
    private final PoseStack.Pose pose;
    private final Vec3 cam;
    private final VertexConsumer vc;
    private int light;

    RappelRig(ClientLevel level, PoseStack ps, MultiBufferSource.BufferSource buffers, Vec3 cam) {
        this.level = level;
        this.pose = ps.last();
        this.cam = cam;
        this.vc = buffers.getBuffer(TYPE);
    }

    void finish(MultiBufferSource.BufferSource buffers) {
        buffers.endBatch(TYPE);
    }

    private int lightAt(Vec3 p) {
        return LevelRenderer.getLightColor(level, BlockPos.containing(p));
    }

    private void vertex(Vec3 p, Vec3 n, int color, float u, float v, int lit) {
        vc.vertex(pose.pose(), (float)(p.x-cam.x), (float)(p.y-cam.y), (float)(p.z-cam.z))
                .color(color >> 16 & 255, color >> 8 & 255, color & 255, 255)
                .uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(lit)
                .normal(pose.normal(), (float)n.x, (float)n.y, (float)n.z).endVertex();
    }

    // 로프는 길이 방향으로 직조를 반복하고 먼 곳에서는 면 수를 줄임
    void line(Vec3 a, Vec3 b, double radius) {
        Vec3 delta = b.subtract(a);
        double length = delta.length();
        if (length < .001) return;
        Vec3 axis = delta.normalize();
        boolean near = Math.min(a.distanceToSqr(cam), b.distanceToSqr(cam)) < 144;
        int sides = near ? 8 : 4;
        Vec3 x = axis.cross(Math.abs(axis.y) > .99 ? new Vec3(1,0,0) : UP).normalize();
        Vec3 y = axis.cross(x);
        Vec3[] normals = new Vec3[sides], offsets = new Vec3[sides];
        for (int k=0; k<sides; k++) {
            double angle = k*2*Math.PI/sides;
            normals[k] = x.scale(Math.cos(angle)).add(y.scale(Math.sin(angle)));
            offsets[k] = normals[k].scale(radius);
        }
        double step = near ? .48 : 1.44;
        int la = lightAt(a);
        Vec3 start = a;
        for (double t=0; t<length; t+=step) {
            double end = Math.min(t+step, length);
            Vec3 next = a.add(axis.scale(end));
            int lb = lightAt(next);
            float v = (float)((end-t)/step);
            for (int i=0; i<sides; i++) {
                int j = (i+1)%sides;
                float u0 = .5f*i/sides, u1 = .5f*(i+1)/sides;
                vertex(start.add(offsets[i]), normals[i], 0xffffff, u0, 0, la);
                vertex(start.add(offsets[j]), normals[j], 0xffffff, u1, 0, la);
                vertex(next.add(offsets[j]), normals[j], 0xffffff, u1, v, lb);
                vertex(next.add(offsets[i]), normals[i], 0xffffff, u0, v, lb);
            }
            la = lb;
            start = next;
        }
        // 끝단 보호 슬리브와 주황색 식별 띠
        if (length > .24 && a.distanceToSqr(cam)<400) {
            light = lightAt(a);
            bar(a,a.add(axis.scale(.17)),radius*1.45,BLACK);
            bar(a.add(axis.scale(.12)),a.add(axis.scale(.145)),radius*1.6,GOLD);
        }
    }

    private void face(Vec3 a, Vec3 b, Vec3 c, Vec3 d, Vec3 n, int color) {
        vertex(a,n,color,.75f,.5f,light);
        vertex(b,n,color,.75f,.5f,light);
        vertex(c,n,color,.75f,.5f,light);
        vertex(d,n,color,.75f,.5f,light);
    }

    // 금속 막대와 핀
    private void bar(Vec3 a, Vec3 b, double r, int color) {
        Vec3 axis = b.subtract(a).normalize();
        Vec3 x = axis.cross(Math.abs(axis.y) > .99 ? new Vec3(1,0,0) : UP).normalize();
        Vec3 y = axis.cross(x);
        Vec3[] dir = {x,y,x.scale(-1),y.scale(-1)};
        Vec3[] p = new Vec3[4], q = new Vec3[4];
        for (int k=0; k<4; k++) {
            Vec3 shift = dir[k].subtract(dir[(k+1)%4]).scale(r);
            p[k] = a.add(shift);
            q[k] = b.add(shift);
        }
        for (int k=0; k<4; k++) {
            int j = (k+1)%4;
            face(p[k],p[j],q[j],q[k],dir[k],color);
        }
        face(p[3],p[2],p[1],p[0],axis.scale(-1),color);
        face(q[0],q[1],q[2],q[3],axis,color);
    }

    private void link(Vec3 bottom, Vec3 side, double scale) {
        double r = .009*scale;
        Vec3 top = bottom.add(0,.105*scale,0);
        Vec3 half = side.scale(.033*scale);
        bar(bottom, bottom.subtract(half).add(0,.025*scale,0),r,STEEL);
        bar(bottom, bottom.add(half).add(0,.025*scale,0),r,STEEL);
        for (int sign : new int[]{-1,1}) {
            Vec3 offset = half.scale(sign);
            Vec3 low = bottom.add(offset).add(0,.025*scale,0);
            Vec3 high = top.add(offset).add(0,-.018*scale,0);
            bar(low,high,r,STEEL);
            bar(high,top,r,STEEL);
            if (sign>0) bar(low.lerp(high,.18),low.lerp(high,.76),r*1.55,GOLD);
        }
    }

    void hook(Vec3 tie, Vec3 out, boolean ceiling) {
        if (tie.distanceToSqr(cam)<.12) return;
        light = lightAt(tie);
        Vec3 side = UP.cross(out).normalize();
        Vec3 joint = tie.add(0,.105,0);
        link(tie,side,1);
        bar(joint.subtract(side.scale(.106)),joint.add(side.scale(.106)),.021,BLACK);
        for (int sign : new int[]{-1,1}) {
            Vec3 pin = joint.add(side.scale(sign*.079));
            bar(pin,pin.add(out.scale(.028)),.014,GOLD);
            if (ceiling) {
                Vec3 pad = pin.add(0,.038,0);
                bar(pin,pad,.017,STEEL);
                bar(pad.subtract(out.scale(.075)),pad.add(out.scale(.075)),.022,GREY);
            } else {
                Vec3 back = pin.subtract(out.scale(.265));
                bar(pin,back,.022,GREY);
                bar(back,back.add(0,-.154,0),.021,BLACK);
                bar(pin,pin.add(0,-.14,0),.022,BLACK);
                bar(pin.add(0,-.135,0),pin.add(0,-.17,0).subtract(out.scale(.045)),.018,STEEL);
            }
        }
    }

    Vec3 descender(Vec3 waist, Vec3 out) {
        if (waist.distanceToSqr(cam)>225) return waist;
        light = lightAt(waist);
        Vec3 side = UP.cross(out).normalize();
        Vec3 base = waist.subtract(out.scale(.18));
        bar(waist,base,.022,BLACK);
        link(base,side,.84);
        Vec3 brake = base.add(0,.11,0);
        bar(brake.add(0,-.028,0),brake.add(0,.044,0),.031,GREY);
        bar(brake,brake.add(out.scale(-.04)),.013,STEEL);
        bar(brake,brake.add(side.scale(.087)).add(0,-.042,0),.013,GOLD);
        return brake;
    }
}