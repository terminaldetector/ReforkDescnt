package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.network.BeltCatalogueSync.StationStrike;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

/** A single world-space beam between confirmed endpoints. Real terrain and the lunar shell occlude it. */
final class BeltStrikeRenderer {
    private static final int SIDES = 8;
    private static final int[] SEGMENT = {0, 1, 3, 0, 3, 2, 4, 1, 0, 5, 2, 3};
    private static VertexBuffer cylinder, flash;

    private BeltStrikeRenderer() {}

    static void draw(StationStrike strike, float light, Vec3d eye, Matrix4f view, Matrix4f projection, ShaderProgram shader) {
        var start = strike.event().origin();
        var axis = strike.event().end().subtract(start);
        double length = axis.length();
        if (!Double.isFinite(length)) return;
        shader.getUniform("NearObject").set(0);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        var origin = new Matrix4f().translation((float)(start.x-eye.x), (float)(start.y-eye.y), (float)(start.z-eye.z));
        // A cold/unobserved cube may terminate the trace at the muzzle. Only this verified source flashes.
        if (flash == null) createFlash();
        shader.getUniform("BodyTransform").set(new Matrix4f(origin).scale(6f * light));
        flash.bind();
        flash.draw(view, projection, shader);
        if (!(length > 0)) return;
        if (cylinder == null) createCylinder();
        float radius = 2.5f * (0.25f + 0.75f * light);
        Vec3d dir = axis.multiply(1 / length);
        // Both common near-vertical shots and oblique strikes have a stable cross-section.
        boolean vertical = Math.abs(dir.y) > 0.9;
        var model = origin.rotateTowards((float)dir.x, (float)dir.y, (float)dir.z, 0, vertical ? 0 : 1, vertical ? 1 : 0)
                .scale(radius, radius, (float)length);
        shader.getUniform("BodyTransform").set(model);
        // Both layers occupy exactly the server segment. Their VBO is shared across shots.
        // The enclosing sky pass restores blend state. No particle chain or impact prediction.
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        cylinder.bind();
        cylinder.draw(view, projection, shader);
    }

    private static void createFlash() {
        var out = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);
        for (int i = 0; i < SIDES; i++) {
            double angle = i * 2 * Math.PI / SIDES, next = (i + 1) * 2 * Math.PI / SIDES;
            for (float pole : new float[]{-1f, 1f}) {
                out.vertex((float)Math.cos(angle), 0, (float)Math.sin(angle)).color(208, 93, 255, 255);
                out.vertex((float)Math.cos(next), 0, (float)Math.sin(next)).color(208, 93, 255, 255);
                out.vertex(0, pole, 0).color(255, 228, 255, 255);
            }
        }
        flash = new VertexBuffer(VertexBuffer.Usage.STATIC);
        flash.bind();
        flash.upload(out.end());
    }

    private static void createCylinder() {
        var out = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);
        tube(out, 1.65f, 162, 55, 255, 40);
        tube(out, 1f, 209, 99, 255, 96);
        tube(out, .48f, 255, 237, 255, 255);
        cylinder = new VertexBuffer(VertexBuffer.Usage.STATIC);
        cylinder.bind();
        cylinder.upload(out.end());
    }

    private static void tube(net.minecraft.client.render.BufferBuilder out, float radius, int r, int g, int b, int alpha) {
        for (int i=0; i<SIDES; i++) {
            double angle = i * 2 * Math.PI / SIDES, next = (i+1) * 2 * Math.PI / SIDES;
            float x = (float)Math.cos(angle), y = (float)Math.sin(angle);
            float u = (float)Math.cos(next), v = (float)Math.sin(next);
            // Indices 0/1 are the rim at the muzzle, 2/3 at impact, 4/5 the two cap centers.
            for (int corner : SEGMENT) {
                boolean center = corner >= 4;
                float vx = center ? 0 : (corner % 2 == 0 ? x : u);
                float vy = center ? 0 : (corner % 2 == 0 ? y : v);
                float vz = corner == 2 || corner == 3 || corner == 5 ? 1f : 0f;
                out.vertex(radius * vx, radius * vy, vz).color(r, g, b, alpha);
            }
        }
    }

    static void release() {
        if (cylinder != null) cylinder.close();
        if (flash != null) flash.close();
        cylinder = null;
        flash = null;
    }
}
