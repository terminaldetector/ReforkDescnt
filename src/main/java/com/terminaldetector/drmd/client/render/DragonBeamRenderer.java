package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.client.light.LightCollector;
import com.terminaldetector.drmd.network.ModNetworking.DragonBeamPayload;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.WeakHashMap;

/** The server owns the hit. Only the muzzle follows the interpolated head bones on the client. */
public final class DragonBeamRenderer {
    private static final RenderLayer LAYER = RenderLayer.getEntityTranslucentEmissive(
            Identifier.ofVanilla("textures/misc/white.png"), false);
    private static final WeakHashMap<EnderDragonEntity, Shot> ACTIVE = new WeakHashMap<>();
    private record Shot(Vec3d end, int age, int received) {}
    private DragonBeamRenderer() {}

    public static void accept(EnderDragonEntity dragon, DragonBeamPayload packet) {
        var end = new Vec3d(packet.x(), packet.y(), packet.z());
        if (packet.elapsed() < 0 || packet.elapsed() >= DragonBeamPayload.END || !(dragon.squaredDistanceTo(end) < 128 * 128))
            ACTIVE.remove(dragon);
        else ACTIVE.put(dragon, new Shot(end, packet.elapsed(), dragon.age));
    }

    private static boolean live(EnderDragonEntity dragon, Shot shot) {
        return dragon.isAlive() && !dragon.isRemoved() && !dragon.isInvisible() && dragon.age - shot.received < 9;
    }

    public static void lights(ClientWorld world, float delta, LightCollector lights) {
        if (ACTIVE.isEmpty()) return;
        ACTIVE.forEach((dragon, shot) -> {
            if (dragon.getWorld() != world || !live(dragon, shot)) return;
            var start = dragon.head.getLerpedPos(delta).add(0, dragon.head.getHeight() * .5, 0);
            if (shot.age >= DragonBeamPayload.FIRE) lights.segment(start, shot.end, 0xff153b, 6f, 1.35f);
            else lights.point(start, 0xff205a, 4f, .25f + shot.age * .035f);
        });
    }

    public static void draw(EnderDragonEntity dragon, float delta, MatrixStack.Entry visor, MatrixStack.Entry base,
                            VertexConsumerProvider buffers) {
        var shot = ACTIVE.get(dragon);
        if (visor == null || shot == null || !live(dragon, shot)) return;
        // Transform the central hot pixel of PrimeArmour back into dragon-relative coordinates.
        var head = new Matrix4f(base.getPositionMatrix()).invert().mul(visor.getPositionMatrix());
        var pixel = head.transformPosition(new Vector3f(0, -2f/16, -15f/16));
        var start = new Vec3d(pixel.x, pixel.y, pixel.z);
        var end = shot.end.subtract(dragon.getLerpedPos(delta));
        var ray = end.subtract(start);
        double length = ray.length();
        if (!(length > .01 && length < 144)) return;
        var axis = ray.multiply(1 / length);
        var right = axis.crossProduct(Math.abs(axis.y) < .95 ? new Vec3d(0,1,0) : new Vec3d(1,0,0)).normalize();
        var up = right.crossProduct(axis);
        boolean firing = shot.age >= DragonBeamPayload.FIRE;
        boolean locked = shot.age >= DragonBeamPayload.LOCK;
        double charge = Math.min(1, (shot.age + dragon.age - shot.received + delta) / DragonBeamPayload.FIRE);
        var out = buffers.getBuffer(LAYER);
        double core = firing ? .095 : locked ? .032 : .016;
        tube(out, base, start, end, right, up, core, core, firing ? 0xfffff9e5 : locked ? 0xffff7741 : 0xbbff205a);
        tube(out, base, start, end, right, up, core*1.9, core*1.9, firing ? 0x99ff183c : 0x47ff1141);
        if (firing) tube(out, base, start, end, right, up, .34, .31, 0x36ff002d);
        double flare = .13 + charge * .32;
        var tip = start.add(axis.multiply(Math.min(length, flare * 2.5)));
        tube(out, base, start, tip, right, up, flare, .01, 0x99ff1848);
        tube(out, base, start, tip, right, up, flare*.52, .01, 0xf0fffacc);
        if (locked) tube(out, base, end, end.subtract(axis.multiply(Math.min(.5, length))), right, up,
                firing ? .42 : .17, .01, 0xbaff432e);
    }

    private static void tube(VertexConsumer out, MatrixStack.Entry base, Vec3d a, Vec3d b, Vec3d right, Vec3d up,
                             double ra, double rb, int colour) {
        var p = a.add(right.multiply(ra));
        var q = b.add(right.multiply(rb));
        for (int i = 1; i <= 8; i++) {
            double angle = Math.PI * i / 4;
            var radial = right.multiply(Math.cos(angle)).add(up.multiply(Math.sin(angle)));
            var nextP = a.add(radial.multiply(ra));
            var nextQ = b.add(radial.multiply(rb));
            vertex(out, base, p, colour);
            vertex(out, base, q, colour);
            vertex(out, base, nextQ, colour);
            vertex(out, base, nextP, colour);
            p = nextP;
            q = nextQ;
        }
    }

    private static void vertex(VertexConsumer out, MatrixStack.Entry base, Vec3d p, int colour) {
        out.vertex(base.getPositionMatrix(), (float)p.x, (float)p.y, (float)p.z)
                .color(colour).texture(0,0).overlay(OverlayTexture.DEFAULT_UV)
                .light(LightmapTextureManager.MAX_LIGHT_COORDINATE).normal(base,0,1,0);
    }
}
