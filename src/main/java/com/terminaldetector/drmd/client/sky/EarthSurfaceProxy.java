package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.planet.PlanetClientState;
import com.terminaldetector.drmd.diag.DiagProblems;
import com.terminaldetector.drmd.world.compat.DistantHorizonsCompat;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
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

import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Distant, world-anchored Earth surface around the Continuum ingress site. */
final class EarthSurfaceProxy {
    private static final int ANCHOR_X = 8, ANCHOR_Z = 8;
    private static final int LEVEL = 3, CELL = SectionKey.cellSize(LEVEL), GRID = 32;
    private static final int RADIUS = GRID * CELL / 2;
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

        var coverage = DistantHorizonsCompat.coverage(world);
        // Without volume coverage the regular observed horizon remains the sole terrain owner.
        if (coverage != DistantHorizonsCompat.Coverage.CUBIC) return;
        // The cubic provider still owns sampled land inside its advertised vertical field.
        // Use the nearest possible ground Y across the whole sampled patch when handing off.
        double onset = Math.max(ContinuumAltitudeProfile.END_START,
                DistantHorizonsCompat.cubicVerticalViewDistance(world) + 384);
        float alpha = exposure * (float) LunarCelestialRenderer.smoothstep(onset, onset + 1600, heightAboveEarth);
        if (!Float.isFinite(alpha) || alpha < 1 / 255f || eye.y < ContinuumAltitudeProfile.EARTH_REFERENCE_Y) return;
        if (Math.abs(eye.x - ANCHOR_X) > 65_536 || Math.abs(eye.z - ANCHOR_Z) > 65_536) return;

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
            var earthView = new Matrix4f(view).translate((float) (ANCHOR_X - eye.x),
                    (float) (ContinuumAltitudeProfile.EARTH_REFERENCE_Y - eye.y), (float) (ANCHOR_Z - eye.z));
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
                var heights = new short[GRID * GRID];
                var colours = new int[GRID * GRID];
                for (int z = 0; z < GRID; z++) {
                    for (int x = 0; x < GRID; x++) {
                        int index = z * GRID + x;
                        double dx = tileStart(x) + CELL * 0.5;
                        double dz = tileStart(z) + CELL * 0.5;
                        int wx = ANCHOR_X + (int) dx, wz = ANCHOR_Z + (int) dz;
                        short observed = Math.hypot(dx, dz) <= RADIUS
                                ? observations.observedHeight(wx, wz, LEVEL) : SurfaceSection.NO_HEIGHT;
                        if (observed >= 320 || observed < -64) observed = SurfaceSection.NO_HEIGHT;
                        heights[index] = observed;
                        if (observed != SurfaceSection.NO_HEIGHT) colours[index] = observations.observedColour(wx, wz, LEVEL);
                    }
                }
                if (epoch == worldEpoch && revision == observations.observationRevision()) {
                    ready = new SurfaceTiles(epoch, revision, heights, colours);
                }
            } catch (RuntimeException failure) {
                DiagProblems.record("sky", "Earth surface samples unavailable: " + failure);
            } finally {
                BUILDING.set(false);
            }
        });
    }

    private static void prepare(SurfaceTiles sampled) {
        if (displayed != null && Arrays.equals(sampled.heights(), displayed.heights())
                && Arrays.equals(sampled.colours(), displayed.colours())) {
            displayed = sampled;
            return;
        }
        var vertices = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        for (int z = 0; z < GRID; z++) {
            for (int x = 0; x < GRID; x++) {
                int index = z * GRID + x;
                short observed = sampled.heights()[index];
                if (observed == SurfaceSection.NO_HEIGHT) continue;
                int x0 = tileStart(x), x1 = x0 + CELL;
                int z0 = tileStart(z), z1 = z0 + CELL;
                int rgb = sampled.colours()[index];
                vertex(vertices, x0, cornerHeight(sampled.heights(), x, z), z0, rgb);
                vertex(vertices, x0, cornerHeight(sampled.heights(), x, z + 1), z1, rgb);
                vertex(vertices, x1, cornerHeight(sampled.heights(), x + 1, z + 1), z1, rgb);
                vertex(vertices, x1, cornerHeight(sampled.heights(), x + 1, z), z0, rgb);
            }
        }
        var data = vertices.endNullable();
        if (data == null) closeBuffer();
        else {
            if (buffer == null) buffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
            buffer.bind();
            buffer.upload(data);
        }
        displayed = sampled;
    }

    private static int tileStart(int index) {
        return (index - GRID / 2) * CELL;
    }

    private static float cornerHeight(short[] heights, int x, int z) {
        int total = 0, count = 0;
        for (int j = Math.max(0, z - 1); j <= Math.min(GRID - 1, z); j++) {
            for (int i = Math.max(0, x - 1); i <= Math.min(GRID - 1, x); i++) {
                short value = heights[j * GRID + i];
                if (value != SurfaceSection.NO_HEIGHT) {
                    total += value;
                    count++;
                }
            }
        }
        // A vertex belongs to at least one measured tile that called this method.
        return (float) total / count - ContinuumAltitudeProfile.EARTH_REFERENCE_Y;
    }

    private static void vertex(BufferBuilder out, float x, float y, float z, int rgb) {
        // A presentation curve at sky depth leaves the saved terrain and physics untouched.
        float drop = (x * x + z * z) / 32_768f;
        float opacity = (float) (1 - LunarCelestialRenderer.smoothstep(RADIUS * 0.85, RADIUS, Math.hypot(x, z)));
        out.vertex(x, y - drop, z).color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, Math.round(opacity * 255));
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

    private record SurfaceTiles(long epoch, int observationRevision, short[] heights, int[] colours) {}
}
