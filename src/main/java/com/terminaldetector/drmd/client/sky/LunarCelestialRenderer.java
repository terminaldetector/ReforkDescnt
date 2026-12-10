package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.diag.DiagProblems;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.LunarTerrain;
import com.terminaldetector.drmd.world.level.WorldLevels;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;
import net.minecraft.util.JsonHelper;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/** Far silhouette of the physical lunar volume. Native terrain and cubic LOD draw over it. */
public final class LunarCelestialRenderer {
    private static final Identifier MATERIAL_ID = Identifier.of("drmd", "celestial/lunar_material.json");
    private static final Box LEGACY_BOUNDS = new Box(LunarTerrain.MIN_X, LunarTerrain.BASE_Y, LunarTerrain.MIN_Z,
            LunarTerrain.MAX_X, LunarTerrain.SURFACE_Y, LunarTerrain.MAX_Z);
    private static final Box CONTINUUM_BOUNDS = new Box(ContinuumAltitudeProfile.MOON_MIN_X,
            ContinuumAltitudeProfile.MOON_BASE_Y, ContinuumAltitudeProfile.MOON_MIN_Z,
            ContinuumAltitudeProfile.MOON_MAX_X, ContinuumAltitudeProfile.MOON_SURFACE_Y,
            ContinuumAltitudeProfile.MOON_MAX_Z);
    private static final Box CUBIC_MOON_BOUNDS = box(ContinuumAltitudeProfile.moonBounds(true));
    private static final Material DEFAULT_MATERIAL = new Material(0xa6a8b1, 0x858995, 0x757883);
    private static Material material = DEFAULT_MATERIAL;
    private static VertexBuffer buffer;
    private static boolean failed;

    private LunarCelestialRenderer() {}

    private static Box box(ContinuumAltitudeProfile.MoonBounds bounds) {
        return new Box(bounds.minX(), bounds.minY(), bounds.minZ(), bounds.maxX(), bounds.maxY(), bounds.maxZ());
    }

    public static void register() {
        EarthSurfaceProxy.register();
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> release());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(LunarCelestialRenderer::release));
        ResourceManagerHelper.get(ResourceType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
            @Override
            public Identifier getFabricId() {
                return MATERIAL_ID;
            }

            @Override
            public void reload(ResourceManager resources) {
                Material next = readMaterial(resources);
                MinecraftClient.getInstance().execute(() -> {
                    material = next;
                    failed = false;
                    release();
                });
            }
        });
    }

    public static boolean replacesVanillaMoon(ClientWorld world) {
        return bounds(world) != null;
    }

    private static Box bounds(ClientWorld world) {
        if (world == null) return null;
        if (ContinuumAltitudeProfile.applies(world) && world.getBottomY() <= ContinuumAltitudeProfile.MOON_BASE_Y
                && CubicAvailability.backend(world) == CubicAvailability.Backend.NATIVE_CUBIC)
            return ContinuumAltitudeProfile.hasCubicMoon(world) ? CUBIC_MOON_BOUNDS : CONTINUUM_BOUNDS;
        if (WorldLevels.isLunarColumn(world) && world.getBottomY() <= LunarTerrain.BASE_Y
                && world.getTopY() > LunarTerrain.SURFACE_Y) return LEGACY_BOUNDS;
        return null;
    }

    /** Run after the vanilla sky and before distant/static terrain so real geometry can cover the proxy. */
    public static void draw(Matrix4f view, Matrix4f projection, float tickDelta, Camera camera, float exposure) {
        var client = MinecraftClient.getInstance();
        var world = client.world;
        var shader = SkyEnvelopeShader.program();
        if (exposure <= 0 || !Float.isFinite(exposure) || shader == null || OffscreenWorldView.busy()) return;
        var bounds = bounds(world);
        if (bounds == null) return;

        Vec3d eye = camera.getPos();
        boolean continuum = bounds != LEGACY_BOUNDS;
        double heightAboveEarth = continuum ? eye.y - SkyContinuum.surfaceReference(world, eye.x, eye.z) : 0;
        if (continuum) EarthSurfaceProxy.draw(world, view, projection, shader, tickDelta, eye, heightAboveEarth, exposure);
        if (failed) return;
        Vec3d closest = closestPoint(bounds, eye);
        double distance = eye.distanceTo(closest);
        if (!Double.isFinite(distance) || distance <= 0 || distance >= 262_144) return;

        float atmosphere = exposure;
        if (continuum) atmosphere *= (float) smoothstep(ContinuumAltitudeProfile.MOON_FAR_START - 400.0,
                ContinuumAltitudeProfile.MOON_FAR_START + 800.0, heightAboveEarth);
        else atmosphere *= 1 - 0.8f * world.getRainGradient(tickDelta);
        double viewDistance = (double) client.options.getClampedViewDistance() * 16;
        if (distance < viewDistance && nativeSurfacePresent(world, bounds, closest)) {
            atmosphere *= (float) smoothstep(8, viewDistance, distance);
        }
        float alpha = atmosphere * (float) (1 - smoothstep(196_608, 262_144, distance));
        if (alpha < 1 / 255f) return;

        // Vanilla's sun begins in +Y, then rotates by sky angle around X and -90 degrees around Y.
        double angle = world.getSkyAngle(tickDelta) * Math.PI * 2;
        float sunX = (float) -Math.sin(angle);
        float sunY = (float) Math.cos(angle);
        try (var state = new DrawState()) {
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            var vertices = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
            emitVisibleFaces(vertices, bounds, eye, sunX, sunY, alpha);
            if (buffer == null) buffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
            buffer.bind();
            buffer.upload(vertices.end());
            buffer.draw(view, projection, shader);
        } catch (RuntimeException | LinkageError failure) {
            failed = true;
            release();
            DiagProblems.record("sky", "Lunar silhouette unavailable: " + failure);
        }
    }

    private static Vec3d closestPoint(Box bounds, Vec3d eye) {
        return new Vec3d(MathHelper.clamp(eye.x, bounds.minX, bounds.maxX),
                MathHelper.clamp(eye.y, bounds.minY, bounds.maxY),
                MathHelper.clamp(eye.z, bounds.minZ, bounds.maxZ));
    }

    private static boolean nativeSurfacePresent(ClientWorld world, Box bounds, Vec3d closest) {
        // Query inside the generator's half-open box. Never request a cube to test the handoff.
        var block = BlockPos.ofFloored(Math.min(closest.x, bounds.maxX - 1),
                Math.min(closest.y, bounds.maxY - 1), Math.min(closest.z, bounds.maxZ - 1));
        return CubicAvailability.available(world, D6ChunkPos.ofBlock(block.getX(), block.getY(), block.getZ()));
    }

    static double smoothstep(double start, double end, double value) {
        double t = MathHelper.clamp((value - start) / (end - start), 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static void emitVisibleFaces(BufferBuilder out, Box bounds, Vec3d eye, float sunX, float sunY, float alpha) {
        float west = (float) (bounds.minX - eye.x), east = (float) (bounds.maxX - eye.x);
        float floor = (float) (bounds.minY - eye.y), top = (float) (bounds.maxY - eye.y);
        float north = (float) (bounds.minZ - eye.z), south = (float) (bounds.maxZ - eye.z);
        // The visible outside faces of a convex box do not overlap in projection.
        if (west > 0) quad(out, material.stone(), -sunX, alpha,
                west, floor, north, west, floor, south, west, top, south, west, top, north);
        if (east < 0) quad(out, material.stone(), sunX, alpha,
                east, floor, south, east, floor, north, east, top, north, east, top, south);
        if (floor > 0) quad(out, material.underside(), -sunY, alpha,
                west, floor, south, west, floor, north, east, floor, north, east, floor, south);
        if (top < 0) quad(out, material.regolith(), sunY, alpha,
                west, top, north, west, top, south, east, top, south, east, top, north);
        if (north > 0) quad(out, material.stone(), 0, alpha,
                east, floor, north, west, floor, north, west, top, north, east, top, north);
        if (south < 0) quad(out, material.stone(), 0, alpha,
                west, floor, south, east, floor, south, east, top, south, west, top, south);
    }

    private static void quad(BufferBuilder out, int rgb, float sunlight, float alpha,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz) {
        float brightness = (0.25f + 0.75f * Math.max(0, sunlight)) / 255;
        float r = (rgb >> 16 & 255) * brightness;
        float g = (rgb >> 8 & 255) * brightness;
        float b = (rgb & 255) * brightness;
        out.vertex(ax, ay, az).color(r, g, b, alpha);
        out.vertex(bx, by, bz).color(r, g, b, alpha);
        out.vertex(cx, cy, cz).color(r, g, b, alpha);
        out.vertex(dx, dy, dz).color(r, g, b, alpha);
    }

    private static Material readMaterial(ResourceManager resources) {
        try {
            var resource = resources.getResource(MATERIAL_ID);
            if (resource.isEmpty()) return DEFAULT_MATERIAL;
            try (var reader = resource.get().getReader()) {
                var json = JsonHelper.deserialize(reader);
                if (JsonHelper.getInt(json, "version") != 1) throw new IllegalArgumentException("Unsupported lunar material version");
                return new Material(readColor(JsonHelper.getString(json, "regolith")),
                        readColor(JsonHelper.getString(json, "stone")), readColor(JsonHelper.getString(json, "underside")));
            }
        } catch (RuntimeException | java.io.IOException failure) {
            DiagProblems.record("sky", "Lunar material unavailable: " + failure);
            return DEFAULT_MATERIAL;
        }
    }

    private static int readColor(String color) {
        if (color.length() != 7 || color.charAt(0) != '#') throw new IllegalArgumentException("Expected #RRGGBB lunar colour");
        return Integer.parseUnsignedInt(color, 1, 7, 16);
    }

    private static void release() {
        if (buffer == null) return;
        buffer.close();
        buffer = null;
    }

    private record Material(int regolith, int stone, int underside) {}

    /** The sky stage may be owned by a portal, PS1 target or shaderpack on the next draw. */
    static final class DrawState implements AutoCloseable {
        final int vao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        final int array = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        final int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        final int depthFunction = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        final int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        final int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        final boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST), depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        final boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE), blend = GL11.glIsEnabled(GL11.GL_BLEND);
        final float[] color = RenderSystem.getShaderColor().clone();

        @Override public void close() {
            GlStateManager._glBindVertexArray(vao);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, array);
            GlStateManager._glUseProgram(program);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.depthFunc(depthFunction);
            RenderSystem.depthMask(depthWrite);
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
        }
    }
}
