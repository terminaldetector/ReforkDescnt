package com.terminaldetector.drmd.client.smoke;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.diag.DiagProblems;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import com.terminaldetector.drmd.forge.resource.ResourceManagerHelper;
import com.terminaldetector.drmd.forge.resource.SimpleSynchronousResourceReloadListener;
import com.terminaldetector.drmd.network.ModNetworking.SmokePayload;
import com.terminaldetector.drmd.world.smoke.SmokeSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderPhase;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class SmokeRenderer {
    private static final boolean RENDER = !"false".equalsIgnoreCase(System.getProperty("drmd.smoke.render"));
    private static final int SNAPSHOT_TIMEOUT = 20;
    private static final float MAX_ANGULAR_RADIUS = .35f;
    private static final SmokeBatch BATCH = new SmokeBatch();
    private static final Vector3f FORWARD = new Vector3f(), RIGHT = new Vector3f(), UP = new Vector3f();
    private static final Identifier TEXTURE = Identifier.of("drmd", "textures/misc/smoke.png");
    private static final SmokeFootprint FOOTPRINT = new SmokeFootprint();
    private static volatile SmokeFootprint.Bounds bounds = SmokeFootprint.Bounds.FULL;
    private static ClientWorld world;
    private static int snapshotAge;

    private SmokeRenderer() {}

    public static void register() {
        if (RENDER) ResourceManagerHelper.get(ResourceType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
            @Override public Identifier getReloadId() { return Identifier.of("drmd", "smoke_footprint"); }
            @Override public void reload(ResourceManager resources) {
                bounds = SmokeFootprint.Bounds.FULL;
                var texture = resources.getResource(TEXTURE);
                if (texture.isEmpty()) return;
                try (var stream = texture.get().getInputStream(); var image = NativeImage.read(stream)) {
                    bounds = SmokeFootprint.bounds(image.getWidth(), image.getHeight(), image::getColor);
                } catch (java.io.IOException | RuntimeException failure) {
                    DiagProblems.record("smoke", "Using full smoke texture: " + failure);
                }
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(SmokePayload.ID, (payload, context) ->
                context.client().execute(() -> accept(context.client().world, payload)));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (world == null) return;
            if (world != client.world || ++snapshotAge >= SNAPSHOT_TIMEOUT) {
                clear();
                return;
            }
            DescentClientState.smokeObscurity = client.player == null || !BATCH.hasCover() ? 0f
                    : BATCH.obscurity(client.player.getEyePos(), blend(snapshotAge));
        });
        if (RENDER) WorldRenderEvents.AFTER_TRANSLUCENT.register(SmokeRenderer::render);
    }

    private static void clear() {
        DescentClientState.smokeObscurity = 0f;
        world = null;
        snapshotAge = 0;
        BATCH.clear();
    }

    private static void accept(ClientWorld current, SmokePayload payload) {
        if (current == null || !current.getRegistryKey().getValue().equals(payload.dimension())) return;
        if (world != current) clear();
        // Preserve HUD/AI concealment even with a disabled renderer. No decorative interpolation.
        BATCH.replace(payload.clouds(), blend(snapshotAge), RENDER && DescentConfig.smokeBudget > 0 && bounds != SmokeFootprint.Bounds.EMPTY);
        if (BATCH.size() == 0) {
            clear();
            return;
        }
        world = current;
        snapshotAge = 0;
    }

    private static float blend(float age) {
        return MathHelper.clamp(age / SmokeSystem.SNAPSHOT_INTERVAL, 0f, 1f);
    }

    private static void render(WorldRenderContext context) {
        if (world == null || world != context.world() || BATCH.size() == 0 || context.matrixStack() == null) return;
        int budget = DescentConfig.smokeBudget;
        if (budget <= 0) return;
        int visibleRange = DescentConfig.smokeRange;
        var sprite = bounds;
        if (sprite == SmokeFootprint.Bounds.EMPTY) return;
        float extent = sprite.extent();
        var camera = context.camera();
        var cameraPos = camera.getPos();
        var rotation = camera.getRotation();
        var forward = FORWARD.set(0, 0, -1).rotate(rotation);
        var right = RIGHT.set(1, 0, 0).rotate(rotation);
        var up = UP.set(0, 1, 0).rotate(rotation);
        FOOTPRINT.begin(context.projectionMatrix(), context.positionMatrix(), right, up);
        int drawLimit = switch (MinecraftClient.getInstance().options.getParticles().getValue()) {
            case MINIMAL -> 8;
            case DECREASED -> 16;
            case ALL -> SmokeSystem.MAX_VISIBLE;
        };
        drawLimit = Math.min(drawLimit, budget);
        // Allow at least one foreground cloud on the lowest nonzero dynamic budget.
        double coverageLimit = Math.max(.65 * drawLimit / SmokeSystem.MAX_VISIBLE,
                (double) MAX_ANGULAR_RADIUS * MAX_ANGULAR_RADIUS + 1e-6);
        double fillLimit = (double) drawLimit / SmokeSystem.MAX_VISIBLE;
        double fill = 0;
        float blend = blend(snapshotAge + context.tickCounter().getTickDelta(false));
        double coverage = 0;
        BATCH.beginDraw();

        for (int i = 0; i < BATCH.size(); i++) {
            var cloud = BATCH.get(i);
            double worldX = cloud.worldX(blend);
            double worldY = cloud.worldY(blend);
            double worldZ = cloud.worldZ(blend);
            float x = (float) (worldX - cameraPos.x);
            float y = (float) (worldY - cameraPos.y);
            float z = (float) (worldZ - cameraPos.z);
            double depth = x * forward.x + y * forward.y + z * forward.z;
            if (depth <= .15) continue;
            float physicalRadius = cloud.radiusAt(blend);
            double range = Math.min(visibleRange, SmokeSystem.viewDistance(physicalRadius));
            double distanceSq = x * x + y * y + z * z;
            if (distanceSq >= range * range) continue;
            float radius = Math.min(physicalRadius, (float) depth * MAX_ANGULAR_RADIUS);
            float alpha = .65f * cloud.densityAt(blend) * Math.min(1f, radius / physicalRadius);
            alpha *= MathHelper.clamp((float) ((1 - distanceSq / (range * range)) * 4), 0f, 1f);
            if (cloud.arriving) alpha *= blend;
            if (alpha < .01f) continue;
            double angularRadius = radius / depth;
            double area = angularRadius * angularRadius;
            if (coverage + area > coverageLimit) continue;
            // Keep the original coverage budget, even when the transparent border is removed.
            if (!FOOTPRINT.visible(x, y, z, radius * extent)) continue;
            float projected = FOOTPRINT.coverage(x, y, z, radius, sprite);
            // Keep the nearest visible plume even when one zoomed sprite fills the view.
            if (!(projected > 0) || (fill > 0 && fill + projected > fillLimit)) continue;
            fill += projected;
            coverage += area;
            BATCH.add(cloud, depth, x, y, z, radius, alpha);
            if (BATCH.drawCount() == drawLimit || fill >= fillLimit) break;
        }

        if (BATCH.drawCount() == 0) return;
        var buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        var matrix = context.matrixStack().peek().getPositionMatrix();
        for (int i = 0; i < BATCH.drawCount(); i++) {
            var puff = BATCH.puff(i);
            int argb = ((int) (puff.alpha * 255f) << 24) | (puff.color & 0xffffff);
            float l = sprite.left(), r = sprite.right(), t = sprite.top(), b = sprite.bottom();
            if (sprite.trimCorners(puff.size, puff.depth)) {
                float upper = sprite.topCut(), lower = sprite.bottomCut();
                if (upper > 0) strip(buffer, matrix, puff, argb, t, l + upper, r - upper, t + upper, l, r);
                if (lower > 0) strip(buffer, matrix, puff, argb, b - lower, l, r, b, l + lower, r - lower);
                t += upper;
                b -= lower;
            }
            strip(buffer, matrix, puff, argb, t, l, r, b, l, r);
        }
        var built = buffer.endNullable();
        if (built != null) SmokeLayer.LAYER.draw(built);
    }

    private static void strip(BufferBuilder buffer, Matrix4f matrix, SmokeBatch.Cloud puff, int argb,
                              float top, float tl, float tr, float bottom, float bl, float br) {
        vertex(buffer, matrix, puff, bl, bottom, argb);
        vertex(buffer, matrix, puff, br, bottom, argb);
        vertex(buffer, matrix, puff, tr, top, argb);
        vertex(buffer, matrix, puff, tl, top, argb);
    }

    private static void vertex(BufferBuilder buffer, Matrix4f matrix, SmokeBatch.Cloud puff,
                               float u, float v, int argb) {
        // Keep the original centre even for an asymmetric replacement texture.
        float x = (2 * u - 1) * puff.size, y = (1 - 2 * v) * puff.size;
        buffer.vertex(matrix, puff.x + (RIGHT.x * x + UP.x * y), puff.y + (RIGHT.y * x + UP.y * y),
                puff.z + (RIGHT.z * x + UP.z * y)).texture(u, v).color(argb);
    }

    private static final class SmokeLayer extends RenderLayer {
        private static final RenderLayer LAYER = of("drmd_smoke", VertexFormats.POSITION_TEXTURE_COLOR,
                VertexFormat.DrawMode.QUADS, 4096, false, false, MultiPhaseParameters.builder()
                        .program(new RenderPhase.ShaderProgram(GameRenderer::getPositionTexColorProgram))
                        .texture(new RenderPhase.Texture(TEXTURE, true, false))
                        .transparency(TRANSLUCENT_TRANSPARENCY).cull(DISABLE_CULLING).writeMaskState(COLOR_MASK)
                        .build(false));

        private SmokeLayer() {
            super("drmd_smoke_phases", VertexFormats.POSITION_TEXTURE_COLOR, VertexFormat.DrawMode.QUADS,
                    4096, false, false, () -> {}, () -> {});
        }
    }
}
