package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.planet.PlanetClientState;
import com.terminaldetector.drmd.client.planet.DhTerrainCoverage;
import com.terminaldetector.drmd.client.planet.HorizonProjection;
import com.terminaldetector.drmd.world.store.EarthSurfaceWindow;
import com.terminaldetector.drmd.diag.DiagProblems;
import com.terminaldetector.drmd.world.compat.DistantHorizonsCompat;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.ContinuumTerrain;
import com.terminaldetector.drmd.world.level.LunarTerrain;
import com.terminaldetector.drmd.world.level.PlanetScale;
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
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Distant, world-anchored Earth surface around the Continuum ingress site. */
final class EarthSurfaceProxy {
    private static final int CELL = EarthObservationMesh.CELL_SIZE;
    private static final int RADIUS = EarthSurfaceWindow.RADIUS;
    private static final double FADE_START = EarthSurfaceWindow.FADE_START;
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

        float alpha = exposure * (float) LunarCelestialRenderer.smoothstep(FADE_START, FADE_END, heightAboveEarth);
        if (!Float.isFinite(alpha) || alpha < 1 / 255f || eye.y < ContinuumAltitudeProfile.EARTH_REFERENCE_Y) return;
        if (Math.abs(eye.x) > 65_536 || Math.abs(eye.z) > 65_536) return;

        // The measured horizon can also fill the unrendered part of a cubic DH frame.
        // Beyond its horizontal limit a lunar observer still needs the surveyed patch.
        if (DistantHorizonsCompat.coverage(world) == DistantHorizonsCompat.Coverage.NONE
                || DhTerrainCoverage.replacesSkySurvey(world)) {
            double distance = Math.hypot(Math.max(0, Math.abs(eye.x) - RADIUS),
                    Math.max(0, Math.abs(eye.z) - RADIUS));
            double limit = HorizonProjection.MAX_TRUE_RADIUS;
            alpha *= (float) LunarCelestialRenderer.smoothstep(limit, limit + 256, distance);
            if (alpha < 1 / 255f) return;
        }

        requestSamples(world.getTime());
        var sampled = ready;
        if (sampled == null && buffer == null) return;

        try (var state = new LunarCelestialRenderer.DrawState()) {
            if (sampled != null && sampled.epoch() == worldEpoch && sampled != displayed
                    && sampled.observationRevision() == PlanetClientState.INSTANCE.earthRevision()) prepare(sampled);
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
        long revision = observations.earthRevision();
        if (latest != null && latest.epoch() == epoch && latest.observationRevision() == revision) return;
        if (!BUILDING.compareAndSet(false, true)) return;
        sampledAt = tick;
        WORKER.execute(() -> {
            try {
                var mesh = EarthObservationMesh.sample(-RADIUS, -RADIUS, 2 * RADIUS / CELL,
                        LunarTerrain.GROUND_MIN_Y, ContinuumTerrain.SURFACE_LIMIT_Y,
                        (x, z) -> observations.observedSurfaceY(x, z, 0),
                        observations::earthColour, observations::observedRelief);
                if (epoch == worldEpoch && revision == observations.earthRevision()) {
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
        // Scaled worlds already encode the curvature in their measured heights.
        boolean curved = PlanetScale.of(sourceWorld) != null;
        sampled.mesh().forEachFacet((x, z, size, rgb, northwest, southwest, southeast, northeast) -> {
            vertex(vertices, x, northwest, z, rgb, curved);
            vertex(vertices, x, southwest, z + size, rgb, curved);
            vertex(vertices, x + size, southeast, z + size, rgb, curved);
            vertex(vertices, x + size, northeast, z, rgb, curved);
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

    private static void vertex(BufferBuilder out, float x, float y, float z, int rgb, boolean curved) {
        // A presentation curve at sky depth leaves the saved terrain and physics untouched.
        // Evaluate the chord at half-cell vertices so curved and unsplit edges meet.
        float drop = curved ? 0f : (chord(x) + chord(z)) / 32_768f;
        float opacity = (float) (1 - LunarCelestialRenderer.smoothstep(RADIUS * 0.85, RADIUS, Math.hypot(x, z)));
        // Keep the same air colour on the surveyed projection outside the local LOD footprint.
        float rim = 2.6f * opacity * (1 - opacity);
        int red = Math.round(MathHelper.lerp(rim, (float)(rgb >> 16 & 255), 78f));
        int green = Math.round(MathHelper.lerp(rim, (float)(rgb >> 8 & 255), 165f));
        int blue = Math.round(MathHelper.lerp(rim, (float)(rgb & 255), 255f));
        out.vertex(x, y - ContinuumAltitudeProfile.EARTH_REFERENCE_Y - drop, z)
                .color(red, green, blue, Math.round(opacity * 255));
    }

    private static float chord(float coordinate) {
        int offset = Math.floorMod((int) coordinate, CELL);
        return coordinate * coordinate + offset * (CELL - offset);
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

    private record SurfaceTiles(long epoch, long observationRevision, EarthObservationMesh mesh) {}
}
