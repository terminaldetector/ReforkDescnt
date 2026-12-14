package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.network.BeltCatalogueSync.LunarDebris;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.level.LunarDebrisBelt;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitRecord;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.UUID;

/** Render analytic orbits and far-away physical receipts from the lunar shell registry.
 * Near fragments are handed to the existing belt worker; subpixel glints use
 * one dynamic page, in the same eye space and lunar shadow as the station. */
final class LunarDebrisView {
    private static final int COUNT = LunarDebrisBelt.COUNT;
    private static final int STRIDE = 5;
    private final float[] glints = new float[STRIDE * COUNT];
    private final UUID[] ids = new UUID[COUNT];
    private LunarDebris event;
    private long retired;
    private int count;
    private VertexBuffer points;

    interface Receiver {
        void visible(int index, AsteroidOrbitRecord.Pose pose, double distanceSquared, float depth);
    }

    void accept(ClientWorld world, LunarDebris next) {
        if (event == null || !event.eventId().equals(next.eventId())) {
            retired = 0;
            for (int i = 0; i < COUNT; i++) {
                ids[i] = LunarDebrisBelt.id(next.eventId(), i);
                if (BodySpatialIndex.find(world, ids[i]).isPresent()) retired |= 1L << i;
            }
        }
        event = next;
        retired |= next.handedOff();
    }

    void physical(UUID id) {
        if (!active()) return;
        for (int i = 0; i < COUNT; i++) {
            if (id.equals(ids[i])) {
                retired |= 1L << i;
                return;
            }
        }
    }

    void clear() {
        event = null;
        count = 0;
        retired = 0;
    }

    boolean active() { return event != null && (retired != -1L || !event.tracked().isEmpty()); }
    boolean hasGlints() { return count != 0; }

    void collect(ClientWorld world, double tick, Vec3d eye, Matrix4f vp, double margin, double focalPixels, Receiver receiver) {
        count = 0;
        if (!active() || tick < event.epochTick() || !(focalPixels > 0)) return;
        Vector4f clip = new Vector4f();
        // A demolished or unloaded body vanishes from the next receipt. A locally
        // tracked body always wins, even if its entity arrived before this packet.
        // Only use a point for distant physical objects: never restore the intact
        // analytic design after another pilot has modified its grid.
        for (var point : event.tracked()) {
            if (BodySpatialIndex.find(world, ids[point.index()]).isPresent()) continue;
            var p = point.at(tick);
            double x = p.x-eye.x, y = p.y-eye.y, z = p.z-eye.z;
            vp.transform(clip.set((float)x, (float)y, (float)z, 1));
            if (clip.w <= point.radius() || Math.abs(clip.x) > clip.w || Math.abs(clip.y) > clip.w) continue;
            addGlint(x,y,z,clip.w,focalPixels, Math.min(2, 2 * point.radius() * focalPixels / clip.w));
        }
        for (long bits = ~retired; bits != 0; bits &= bits - 1) {
            int i = Long.numberOfTrailingZeros(bits);
            var pose = LunarDebrisBelt.pose(event.eventId(), event.epochTick(), event.moonEdge(), i, tick);
            var p = pose.centre();
            double x = p.x-eye.x, y = p.y-eye.y, z = p.z-eye.z;
            vp.transform(clip.set((float)x, (float)y, (float)z, 1));
            int radius = LunarDebrisBelt.radius(i);
            double threshold = clip.w + radius * margin;
            if (Math.abs(clip.x) > threshold || Math.abs(clip.y) > threshold) continue;
            double pixels = 2 * radius * focalPixels / Math.max(1, clip.w);
            if (pixels >= 2 || clip.w <= radius) {
                receiver.visible(i, pose, x*x + y*y + z*z, clip.w);
                continue;
            }
            // Cover roughly one pixel even at the surface of Earth. This
            // presentation alone never adds volume or scales up a collider.
            addGlint(x,y,z,clip.w,focalPixels,pixels);
        }
    }

    private void addGlint(double x, double y, double z, float depth, double focalPixels, double pixels) {
        int at = count++ * STRIDE;
        glints[at] = (float)x;
        glints[at+1] = (float)y;
        glints[at+2] = (float)z;
        glints[at+3] = (float)(Math.max(1.05, pixels) * .5 * depth / focalPixels);
        glints[at+4] = (float)Math.clamp(Math.sqrt(pixels), .12, 1);
    }

    void drawGlints(Matrix4f view, Matrix4f projection, ShaderProgram shader) {
        if (count == 0) return;
        var out = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        for (int i = 0; i < count * STRIDE; i += STRIDE) {
            float x = glints[i], y = glints[i+1], z = glints[i+2], half = glints[i+3];
            int alpha = Math.round(230 * glints[i+4]);
            for (int corner = 0; corner < 4; corner++) {
                float a = corner == 0 || corner == 3 ? -half : half;
                float b = corner < 2 ? -half : half;
                out.vertex(x+a*view.m00()+b*view.m01(), y+a*view.m10()+b*view.m11(),
                        z+a*view.m20()+b*view.m21()).color(184, 201, 216, alpha);
            }
        }
        if (points == null) points = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        points.bind();
        points.upload(out.end());
        shader.getUniform("BodyTransform").set(new Matrix4f());
        shader.getUniform("HullSlices").set(-1);
        shader.getUniform("WingAxis").set(0);
        shader.getUniform("NearObject").set(0);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        points.draw(view, projection, shader);
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
    }

    void release() {
        if (points != null) points.close();
        points = null;
    }
}
