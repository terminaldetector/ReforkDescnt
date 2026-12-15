package com.terminaldetector.drmd.client.sky;
import net.minecraft.client.gl.ShaderProgram;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.diag.DiagProblems;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.level.ArchonMoon;
import com.terminaldetector.drmd.world.level.LunarPhase;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.LunarTerrain;
import com.terminaldetector.drmd.world.level.WorldLevels;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents;
import com.terminaldetector.drmd.forge.resource.ResourceManagerHelper;
import com.terminaldetector.drmd.forge.resource.SimpleSynchronousResourceReloadListener;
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

import java.util.EnumMap;
import java.util.List;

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
    static final long COVERAGE_REFRESH_NANOS = 100_000_000L;
    private static final double MAX_HANDOFF_DISTANCE = 96;
    private static final EnumMap<Face, Coverage> COVERAGE = new EnumMap<>(Face.class);
    private static Material material = DEFAULT_MATERIAL;
    private static ClientWorld coverageWorld;
    private static VertexBuffer buffer;
    private static boolean failed;
    private static boolean previewFailed;

    private LunarCelestialRenderer() {}

    private static Box box(ContinuumAltitudeProfile.MoonBounds bounds) {
        return new Box(bounds.minX(), bounds.minY(), bounds.minZ(), bounds.maxX(), bounds.maxY(), bounds.maxZ());
    }

    // The silhouette and orbital occlusion must use the same half-open bounds as generation.
    private static PlanetScale lastScale;
    private static Box scaledBox;

    static Box scaledMoon(ClientWorld world) {
        var scale = PlanetScale.of(world);
        if (scale == null) return null;
        if (lastScale != scale) {
            scaledBox = box(ContinuumAltitudeProfile.moonBounds(world));
            lastScale = scale;
        }
        return scaledBox;
    }

    public static void register() {
        EarthSurfaceProxy.register();
        CubismPlanetView.register();
        ArchonMoonRenderer.register();
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> release());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(LunarCelestialRenderer::release));
        ResourceManagerHelper.get(ResourceType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
            @Override
            public Identifier getReloadId() {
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

    /** Lightmap sky channel only. Preserve torchlight, night vision, and the Overworld day cycle on Earth. */
    public static float skyBrightness(ClientWorld world, float vanilla) {
        var scale = PlanetScale.of(world);
        if (scale == null || OffscreenWorldView.busy()) return vanilla;
        var client = MinecraftClient.getInstance();
        if (client.world != world || client.gameRenderer == null) return vanilla;
        var camera = client.gameRenderer.getCamera();
        if (!camera.isReady()) return vanilla;
        var eye = camera.getPos();
        double altitude = -scale.moonDepth(eye.x, eye.y, eye.z);
        if (altitude >= 1200) return vanilla;
        float light = .035f + .965f * LunarPhase.illumination(world, eye);
        return MathHelper.lerp((float)smoothstep(256,1200,altitude), light, vanilla);
    }

    public static boolean replacesVanillaMoon(ClientWorld world) {
        return !failed && ArchonMoonRenderer.ready() && bounds(world) != null;
    }

    static Box bounds(ClientWorld world) {
        if (world == null) return null;
        if (ContinuumAltitudeProfile.applies(world) && world.getBottomY() <= ContinuumAltitudeProfile.MOON_BASE_Y
                && CubicAvailability.backend(world) == CubicAvailability.Backend.NATIVE_CUBIC) {
            Box scaled = scaledMoon(world);
            if (scaled != null) return scaled;
            return ContinuumAltitudeProfile.hasCubicMoon(world) ? CUBIC_MOON_BOUNDS : CONTINUUM_BOUNDS;
        }
        if (WorldLevels.isLunarColumn(world) && world.getBottomY() <= LunarTerrain.BASE_Y
                && world.getTopY() > LunarTerrain.SURFACE_Y) return LEGACY_BOUNDS;
        return null;
    }

    /** Cubism's coastal dishes and city draw after the sky. Clip their rays to the
     * same projected box/sphere intersection, including the thin older worlds. */
    static void setMoonOccluder(ShaderProgram program, ClientWorld world, Camera camera, Vec3d origin) {
        Box body = bounds(world);
        if (body == null || SkyContinuum.stockSkyNearEarth(camera)) {
            program.getUniform("Moon").set(0f, 0f, 0f, 0f);
            return;
        }
        double y = camera.getPos().y;
        var shape = body == CUBIC_MOON_BOUNDS ? LunarLighting.archon(y, LunarLighting.square())
                : LunarLighting.project(body, y, LunarLighting.square());
        var centre = body.getCenter().subtract(origin);
        program.getUniform("Moon").set((float)centre.x, (float)centre.y, (float)centre.z, (float)shape.halfXZ());
        program.getUniform("MoonTerms").set((float)shape.halfY(), shape.clipSphere() ? (float)shape.radius() : 0f);
    }

    /** Run after the vanilla sky and before distant/static terrain so real geometry can cover the proxy. */
    public static void draw(Matrix4f view, Matrix4f projection, float tickDelta, Camera camera, float exposure) {
        var client = MinecraftClient.getInstance();
        var world = client.world;
        if (world == null || exposure <= 0 || !Float.isFinite(exposure) || OffscreenWorldView.busy()) return;
        Vec3d eye = camera.getPos();
        var air = SkyContinuum.sample(world, eye);
        var shader = SkyEnvelopeShader.program();
        boolean continuum = ContinuumAltitudeProfile.applies(world);
        // Draw the nearer half-space last at clear depth. A missing lunar program, the
        // stock Moon option or a missing lunar band must never suppress Earth or its orbit.
        boolean earthFirst = eye.y >= ContinuumAltitudeProfile.MOON_BASE_Y * .5;
        if (continuum && earthFirst) drawEarth(world, view, projection, shader, tickDelta, eye, air.relativeHeight(), exposure);
        if (!SkyContinuum.stockSkyNearEarth(camera)) {
            var bounds = bounds(world);
            if (bounds != null) drawMoon(client, world, view, projection, shader, tickDelta, eye, bounds, exposure, air.density());
        }
        if (continuum && !earthFirst) drawEarth(world, view, projection, shader, tickDelta, eye, air.relativeHeight(), exposure);
    }

    private static void drawEarth(ClientWorld world, Matrix4f view, Matrix4f projection, ShaderProgram shader,
                                  float tickDelta, Vec3d eye, double height, float exposure) {
        if (com.terminaldetector.drmd.client.DescentClientState.lostEarth()) return;
        CubismPlanetView.draw(world, view, projection, tickDelta, eye, exposure);
        if (shader != null) EarthSurfaceProxy.draw(world, view, projection, shader, tickDelta, eye, height, exposure);
    }

    private static void drawMoon(MinecraftClient client, ClientWorld world, Matrix4f view, Matrix4f projection,
                                 ShaderProgram shader, float tickDelta, Vec3d eye, Box bounds, float exposure, float density) {
        if (failed) return;
        boolean rounded = bounds == CUBIC_MOON_BOUNDS;
        double distance = rounded ? -ArchonMoon.surfaceDepth(eye.x, eye.y, eye.z)
                : eye.distanceTo(closestPoint(bounds, eye));
        if (!Double.isFinite(distance)) return;
        if (rounded && distance <= 0) {
            if (previewFailed || shader == null) return;
            try {
                LunarShaftPreview.draw(client, world, eye, view, projection, shader);
            } catch (RuntimeException | LinkageError failure) {
                LunarShaftPreview.release();
                DiagProblems.record("sky", "Lunar lining preview unavailable: " + failure);
                previewFailed = true;
            }
            return;
        }
        LunarShaftPreview.release();
        boolean scaled = bounds == scaledBox;
        if (distance <= 0 || (!scaled && distance >= 262_144)) return;

        var lighting = LunarLighting.sample(world.getMoonPhase(), world.getLunarTime(), world.getSkyAngle(tickDelta),
                density, world.getRainGradient(tickDelta),
                rounded ? null : bounds);
        float alpha = exposure * lighting.transmission() * (scaled ? 1f : (float) (1 - smoothstep(196_608, 262_144, distance)));
        if (alpha < 1 / 255f) return;
        double handoffDistance = Math.min(MAX_HANDOFF_DISTANCE, client.options.getClampedViewDistance() * 16.0);
        if (coverageWorld != world) {
            COVERAGE.clear();
            ArchonMoonRenderer.clearCoverage();
            coverageWorld = world;
        }

        try (var state = new DrawState()) {
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            // Only the final approach needs CPU patches for resident-section handoff.
            // A sky pass cannot draw the unscaled underside over the whole Earth sky.
            if (rounded || distance > 192 || shader == null) {
                if (!ArchonMoonRenderer.ready()) return;
                ArchonMoonRenderer.draw(client, world, view, projection, eye, rounded ? null : bounds, distance, handoffDistance,
                        lighting, alpha, material.regolith(), material.stone(), material.underside());
                return;
            }
            var vertices = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
            emitVisibleFaces(vertices, client, world, bounds, eye, lighting, alpha, handoffDistance);
            var geometry = vertices.endNullable();
            if (geometry == null) return;
            if (buffer == null) buffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
            buffer.bind();
            buffer.upload(geometry);
            buffer.draw(view, projection, shader);
        } catch (RuntimeException | LinkageError failure) {
            failed = true;
            releaseMoon();
            DiagProblems.record("sky", "Lunar silhouette unavailable: " + failure);
        }
    }

    private static Vec3d closestPoint(Box bounds, Vec3d eye) {
        return new Vec3d(MathHelper.clamp(eye.x, bounds.minX, bounds.maxX),
                MathHelper.clamp(eye.y, bounds.minY, bounds.maxY),
                MathHelper.clamp(eye.z, bounds.minZ, bounds.maxZ));
    }

    static double smoothstep(double start, double end, double value) {
        double t = MathHelper.clamp((value - start) / (end - start), 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static void emitVisibleFaces(BufferBuilder out, MinecraftClient client, ClientWorld world,
                                         Box bounds, Vec3d eye, LunarLighting lighting, float alpha, double range) {
        long now = System.nanoTime();
        var yz = new LunarFaceHandoff.Rect((int) bounds.minY, (int) bounds.minZ, (int) bounds.maxY, (int) bounds.maxZ);
        var xz = new LunarFaceHandoff.Rect((int) bounds.minX, (int) bounds.minZ, (int) bounds.maxX, (int) bounds.maxZ);
        var xy = new LunarFaceHandoff.Rect((int) bounds.minX, (int) bounds.minY, (int) bounds.maxX, (int) bounds.maxY);
        for (Face face : Face.ALL) {
            switch (face) {
                case WEST -> emitFace(out, client, world, face, (int) bounds.minX, eye.x, yz, eye.y, eye.z,
                        range, now, material.stone(), -lighting.x(), alpha);
                case EAST -> emitFace(out, client, world, face, (int) bounds.maxX, eye.x, yz, eye.y, eye.z,
                        range, now, material.stone(), lighting.x(), alpha);
                case BOTTOM -> emitFace(out, client, world, face, (int) bounds.minY, eye.y, xz, eye.x, eye.z,
                        range, now, material.underside(), -lighting.y(), alpha);
                case TOP -> emitFace(out, client, world, face, (int) bounds.maxY, eye.y, xz, eye.x, eye.z,
                        range, now, material.regolith(), lighting.y(), alpha);
                case NORTH -> emitFace(out, client, world, face, (int) bounds.minZ, eye.z, xy, eye.x, eye.y,
                        range, now, material.stone(), -lighting.z(), alpha);
                case SOUTH -> emitFace(out, client, world, face, (int) bounds.maxZ, eye.z, xy, eye.x, eye.y,
                        range, now, material.stone(), lighting.z(), alpha);
            }
        }
    }

    private static void emitFace(BufferBuilder out, MinecraftClient client, ClientWorld world, Face face, int plane,
                                 double eyeNormal, LunarFaceHandoff.Rect rect, double eyeU, double eyeV, double range,
                                 long now, int rgb, float sunlight, float alpha) {
        double normal = plane - eyeNormal;
        if (normal * face.outward >= 0) return;
        var window = LunarFaceHandoff.near(rect, eyeU, eyeV, normal, range);
        if (window == null) {
            emitPatch(out, face, rect, (float) normal, eyeU, eyeV, rgb, sunlight, alpha);
            return;
        }
        var coverage = COVERAGE.get(face);
        if (coverage == null || !window.equals(coverage.window()) || now - coverage.sampledAt() >= COVERAGE_REFRESH_NANOS) {
            BlockPos.Mutable probe = new BlockPos.Mutable();
            boolean scaled = PlanetScale.of(world) != null;
            var patches = LunarFaceHandoff.fallback(rect, window,
                    (u, v) -> patchReady(client, world, face, plane, u, v, probe, scaled));
            coverage = new Coverage(now, window, patches);
            COVERAGE.put(face, coverage);
        }
        for (var patch : coverage.patches()) {
            emitPatch(out, face, patch, (float) normal, eyeU, eyeV, rgb, sunlight, alpha);
        }
    }

    private static boolean patchReady(MinecraftClient client, ClientWorld world, Face face, int plane,
                                      int u, int v, BlockPos.Mutable probe, boolean scaled) {
        if (scaled) {
            // All six sides can have recessed relief. An empty outer cube alone is insufficient.
            int first = D6ChunkPos.blockToChunk(plane - (face.outward > 0 ? 1 : 0));
            int last = D6ChunkPos.blockToChunk(plane - (face.outward > 0 ? 1 : 0)
                    - face.outward * ArchonMoon.MAX_RELIEF);
            for (int section = first; ; section -= face.outward) {
                boolean ready = switch (face) {
                    case WEST, EAST -> sectionReady(client, world, section, u, v, probe);
                    case NORTH, SOUTH -> sectionReady(client, world, u, v, section, probe);
                    case BOTTOM, TOP -> sectionReady(client, world, u, section, v, probe);
                };
                if (!ready) return false;
                if (section == last) return true;
            }
        }
        int inward = D6ChunkPos.blockToChunk(plane - (face.outward > 0 ? 1 : 0));
        return switch (face) {
            case WEST, EAST -> sectionReady(client, world, inward, u, v, probe);
            case NORTH, SOUTH -> sectionReady(client, world, u, v, inward, probe);
            case BOTTOM -> sectionReady(client, world, u, inward, v, probe);
            case TOP -> topPatchReady(client, world, plane, u, v, probe);
        };
    }

    private static boolean topPatchReady(MinecraftClient client, ClientWorld world, int plane,
                                         int x, int z, BlockPos.Mutable probe) {
        // The envelope can sit above craters or below raised ground in the older presets.
        // Empty sections have no mesh. Require their loaded data and every nonempty mesh across the relief.
        int first = D6ChunkPos.blockToChunk(Math.max(plane - 80, world.getBottomY()));
        int last = D6ChunkPos.blockToChunk(Math.min(plane + 31, world.getTopY() - 1));
        if (first > last) return false;
        for (int y = first; y <= last; y++) {
            if (!sectionReady(client, world, x, y, z, probe)) return false;
        }
        return true;
    }

    static boolean sectionReady(MinecraftClient client, ClientWorld world, int x, int y, int z,
                                        BlockPos.Mutable probe) {
        // FULL data alone cannot replace a visible patch. No loads or render builds are started here.
        var cube = new D6ChunkPos(x, y, z);
        if (!CubicAvailability.available(world, cube)) return false;
        probe.set(cube.minBlockX(), cube.minBlockY(), cube.minBlockZ());
        if (client.worldRenderer.isRenderingReady(probe)) return true;
        var column = CubicAvailability.loadedColumn(world, x, z);
        if (column == null) return false;
        var section = column.getSection(world.getSectionIndex(probe.getY()));
        return section != null && section.isEmpty();
    }

    private static void emitPatch(BufferBuilder out, Face face, LunarFaceHandoff.Rect patch, float normal,
                                  double eyeU, double eyeV, int rgb, float sunlight, float alpha) {
        float u0 = (float) (patch.minU() - eyeU), u1 = (float) (patch.maxU() - eyeU);
        float v0 = (float) (patch.minV() - eyeV), v1 = (float) (patch.maxV() - eyeV);
        // Both sides use the same winding because the sky pass disables culling.
        switch (face) {
            case WEST, EAST -> quad(out, rgb, sunlight, alpha,
                    normal, u0, v0, normal, u0, v1, normal, u1, v1, normal, u1, v0);
            case TOP, BOTTOM -> quad(out, rgb, sunlight, alpha,
                    u0, normal, v0, u0, normal, v1, u1, normal, v1, u1, normal, v0);
            case NORTH, SOUTH -> quad(out, rgb, sunlight, alpha,
                    u0, v0, normal, u0, v1, normal, u1, v1, normal, u1, v0, normal);
        }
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
        CubismPlanetView.release();
        releaseMoon();
    }

    private static void releaseMoon() {
        COVERAGE.clear();
        coverageWorld = null;
        lastScale = null;
        scaledBox = null;
        ArchonMoonRenderer.release();
        LunarShaftPreview.release();
        previewFailed = false;
        if (buffer == null) return;
        buffer.close();
        buffer = null;
    }

    private record Material(int regolith, int stone, int underside) {}

    private record Coverage(long sampledAt, LunarFaceHandoff.Window window, List<LunarFaceHandoff.Rect> patches) {}

    private enum Face {
        WEST(-1), EAST(1), BOTTOM(-1), TOP(1), NORTH(-1), SOUTH(1);

        private static final Face[] ALL = values();
        private final int outward;

        Face(int outward) {
            this.outward = outward;
        }
    }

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
