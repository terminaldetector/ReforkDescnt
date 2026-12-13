package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.planet.PlanetClientState;
import com.terminaldetector.drmd.diag.DiagProblems;
import com.terminaldetector.drmd.world.compat.DistantHorizonsCompat;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.ContinuumTerrain;
import com.terminaldetector.drmd.world.level.LunarTerrain;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Distant, world-anchored Earth surface around the Continuum ingress site. */
final class EarthSurfaceProxy {
    private static final int CELL = EarthObservationMesh.CELL_SIZE;
    private static final int RADIUS = 1_024;
    private static final double FADE_START = 384;
    private static final double FADE_END = 960;
    private static final int REFRESH_TICKS = 20;
    private static final AtomicBoolean BUILDING = new AtomicBoolean();
    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor(task -> {
        var thread = new Thread(task, "drmd-earth-surface");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 2);
        return thread;
    });

    private static volatile long worldEpoch;
    private static volatile SurfaceTiles ready;
    private static ClientWorld sourceWorld;
    private static SurfaceTiles displayed;
    private static VertexBuffer buffer;
    private static long sampledAt = Long.MIN_VALUE;
    private static boolean failed;

    private EarthSurfaceProxy() {}

    static void register() {
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> release());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(EarthSurfaceProxy::release));
    }

    static void draw(ClientWorld world, Matrix4f view, Matrix4f projection, ShaderProgram shader, float tickDelta,
                     Vec3d eye, double heightAboveEarth, float exposure) {
        if (world != sourceWorld) {
            release();
            sourceWorld = world;
        }
        if (!DescentConfig.planetFloor || failed) return;

        // The regular observed horizon covers the no-DH case. With DH, the sky-depth mesh
        // backs the measured footprint until DH or near terrain actually writes its pixels.
        if (DistantHorizonsCompat.coverage(world) == DistantHorizonsCompat.Coverage.NONE) return;
        float alpha = exposure * (float) LunarCelestialRenderer.smoothstep(FADE_START, FADE_END, heightAboveEarth);
        if (!Float.isFinite(alpha) || alpha < 1 / 255f || eye.y < ContinuumAltitudeProfile.EARTH_REFERENCE_Y) return;
        if (Math.abs(eye.x) > 65_536 || Math.abs(eye.z) > 65_536) return;

        requestSamples(world.getTime());
        var sampled = ready;
        if (sampled == null && buffer == null) return;

        try (var state = new LunarCelestialRenderer.DrawState()) {
            if (sampled != null && sampled.epoch() == worldEpoch && sampled != displayed) prepare(sampled);
            if (buffer == null) return;
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            double sun = Math.cos(world.getSkyAngle(tickDelta) * Math.PI * 2);
            float brightness = 0.32f + 0.68f * (float) Math.max(0, sun);
            RenderSystem.setShaderColor(brightness, brightness, brightness, alpha);
            var earthView = new Matrix4f(view).translate((float) -eye.x,
                    (float) (ContinuumAltitudeProfile.EARTH_REFERENCE_Y - eye.y), (float) -eye.z);
            buffer.bind();
            buffer.draw(earthView, projection, shader);
        } catch (RuntimeException | LinkageError failure) {
            closeBuffer();
            failed = true;
            DiagProblems.record("sky", "Measured Earth surface unavailable: " + failure);
        }
    }

    private static void requestSamples(long tick) {
        if (sampledAt != Long.MIN_VALUE && tick - sampledAt < REFRESH_TICKS) return;
        var observations = PlanetClientState.INSTANCE;
        var latest = ready;
        long epoch = worldEpoch;
        int revision = observations.observationRevision();
        if (latest != null && latest.epoch() == epoch && latest.observationRevision() == revision) return;
        if (!BUILDING.compareAndSet(false, true)) return;
        sampledAt = tick;
        WORKER.execute(() -> {
            try {
                var mesh = EarthObservationMesh.sample(-RADIUS, -RADIUS, 2 * RADIUS / CELL,
                        LunarTerrain.GROUND_MIN_Y, ContinuumTerrain.SURFACE_LIMIT_Y,
                        (x, z) -> observations.observedHeight(x, z, 0),
                        (x, z) -> observations.observedColour(x, z, 0));
                if (epoch == worldEpoch && revision == observations.observationRevision()) {
                    ready = new SurfaceTiles(epoch, revision, mesh);
                }
            } catch (RuntimeException failure) {
                DiagProblems.record("sky", "Earth surface samples unavailable: " + failure);
            } finally {
                BUILDING.set(false);
            }
        });
    }

    private static void prepare(SurfaceTiles sampled) {
        if (displayed != null && displayed.mesh().sameSurface(sampled.mesh())) {
            displayed = sampled;
            return;
        }
        var vertices = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        sampled.mesh().forEachPatch((x, z, rgb, northwest, southwest, southeast, northeast) -> {
            vertex(vertices, x, northwest, z, rgb);
            vertex(vertices, x, southwest, z + CELL, rgb);
            vertex(vertices, x + CELL, southeast, z + CELL, rgb);
            vertex(vertices, x + CELL, northeast, z, rgb);
        });
        var data = vertices.endNullable();
        if (data == null) closeBuffer();
        else {
            if (buffer == null) buffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
            buffer.bind();
            buffer.upload(data);
        }
        displayed = sampled;
    }

    private static void vertex(BufferBuilder out, float x, float y, float z, int rgb) {
        // A presentation curve at sky depth leaves the saved terrain and physics untouched.
        float drop = (x * x + z * z) / 32_768f;
        float opacity = (float) (1 - LunarCelestialRenderer.smoothstep(RADIUS * 0.85, RADIUS, Math.hypot(x, z)));
        out.vertex(x, y - ContinuumAltitudeProfile.EARTH_REFERENCE_Y - drop, z)
                .color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, Math.round(opacity * 255));
    }

    private static void release() {
        worldEpoch++;
        ready = null;
        displayed = null;
        sourceWorld = null;
        sampledAt = Long.MIN_VALUE;
        failed = false;
        closeBuffer();
    }

    private static void closeBuffer() {
        if (buffer == null) return;
        buffer.close();
        buffer = null;
    }

    private record SurfaceTiles(long epoch, int observationRevision, EarthObservationMesh mesh) {}
}
