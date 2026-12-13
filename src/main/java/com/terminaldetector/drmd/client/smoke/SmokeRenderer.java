package com.terminaldetector.drmd.client.smoke;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.network.ModNetworking.SmokePayload;
import com.terminaldetector.drmd.world.smoke.SmokeSystem;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderPhase;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class SmokeRenderer {
    private static final int SNAPSHOT_TIMEOUT = 20;
    private static final float MAX_ANGULAR_RADIUS = .35f;
    private static final SmokeBatch BATCH = new SmokeBatch();
    private static final Vector3f FORWARD = new Vector3f(), RIGHT = new Vector3f(), UP = new Vector3f();
    private static ClientWorld world;
    private static int snapshotAge;

    private SmokeRenderer() {}

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(SmokePayload.ID, (payload, context) ->
                context.client().execute(() -> accept(context.client().world, payload)));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (world != client.world || ++snapshotAge >= SNAPSHOT_TIMEOUT) clear();
            DescentClientState.smokeObscurity = client.player == null || BATCH.size() == 0 ? 0f
                    : BATCH.obscurity(client.player.getEyePos(), blend(snapshotAge));
        });
        WorldRenderEvents.AFTER_TRANSLUCENT.register(SmokeRenderer::render);
    }

    private static void clear() {
        world = null;
        snapshotAge = 0;
        BATCH.clear();
    }

    private static void accept(ClientWorld current, SmokePayload payload) {
        if (current == null || !current.getRegistryKey().getValue().equals(payload.dimension())) return;
        if (world != current) clear();
        world = current;
        BATCH.replace(payload.clouds(), blend(snapshotAge));
        snapshotAge = 0;
    }

    private static float blend(float age) {
        return MathHelper.clamp(age / SmokeSystem.SNAPSHOT_INTERVAL, 0f, 1f);
    }

    private static void render(WorldRenderContext context) {
        if (world == null || world != context.world() || BATCH.size() == 0 || context.matrixStack() == null) return;
        var camera = context.camera();
        var cameraPos = camera.getPos();
        var rotation = camera.getRotation();
        var forward = FORWARD.set(0, 0, -1).rotate(rotation);
        var frustum = context.frustum();
        int drawLimit = switch (MinecraftClient.getInstance().options.getParticles().getValue()) {
            case MINIMAL -> 8;
            case DECREASED -> 16;
            case ALL -> SmokeSystem.MAX_VISIBLE;
        };
        double coverageLimit = .65 * drawLimit / SmokeSystem.MAX_VISIBLE;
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
            double range = SmokeSystem.viewDistance(cloud.radius);
            double distanceSq = x * x + y * y + z * z;
            if (distanceSq >= range * range) continue;
            float radius = Math.min(cloud.radius, (float) depth * MAX_ANGULAR_RADIUS);
            float alpha = .65f * cloud.density * Math.min(1f, radius / cloud.radius);
            alpha *= MathHelper.clamp((float) ((1 - distanceSq / (range * range)) * 4), 0f, 1f);
            if (cloud.arriving) alpha *= blend;
            if (alpha < .01f) continue;
            double extent = radius * Math.sqrt(2);
            if (frustum != null && !frustum.isVisible(new Box(
                    worldX - extent, worldY - extent, worldZ - extent,
                    worldX + extent, worldY + extent, worldZ + extent))) continue;

            double angularRadius = radius / depth;
            double area = angularRadius * angularRadius;
            if (coverage + area > coverageLimit) continue;
            coverage += area;
            BATCH.add(cloud, depth, x, y, z, radius, alpha);
            if (BATCH.drawCount() == drawLimit) break;
        }

        if (BATCH.drawCount() == 0) return;
        var buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        var matrix = context.matrixStack().peek().getPositionMatrix();
        var right = RIGHT.set(1, 0, 0).rotate(rotation);
        var up = UP.set(0, 1, 0).rotate(rotation);
        for (int i = 0; i < BATCH.drawCount(); i++) {
            var puff = BATCH.puff(i);
            float size = puff.size;
            float r = (puff.color >> 16 & 255) / 255f;
            float g = (puff.color >> 8 & 255) / 255f;
            float b = (puff.color & 255) / 255f;
            float rx = right.x * size, ry = right.y * size, rz = right.z * size;
            float ux = up.x * size, uy = up.y * size, uz = up.z * size;
            vertex(buffer, matrix, puff, -rx - ux, -ry - uy, -rz - uz, 0, 1, r, g, b);
            vertex(buffer, matrix, puff, rx - ux, ry - uy, rz - uz, 1, 1, r, g, b);
            vertex(buffer, matrix, puff, rx + ux, ry + uy, rz + uz, 1, 0, r, g, b);
            vertex(buffer, matrix, puff, -rx + ux, -ry + uy, -rz + uz, 0, 0, r, g, b);
        }
        var built = buffer.endNullable();
        if (built != null) SmokeLayer.LAYER.draw(built);
    }

    private static void vertex(BufferBuilder buffer, Matrix4f matrix, SmokeBatch.Cloud puff,
                               float x, float y, float z, float u, float v, float r, float g, float b) {
        buffer.vertex(matrix, puff.x + x, puff.y + y, puff.z + z)
                .texture(u, v).color(r, g, b, puff.alpha);
    }

    private static final class SmokeLayer extends RenderLayer {
        private static final RenderLayer LAYER = of("drmd_smoke", VertexFormats.POSITION_TEXTURE_COLOR,
                VertexFormat.DrawMode.QUADS, 4096, false, false, MultiPhaseParameters.builder()
                        .program(new RenderPhase.ShaderProgram(GameRenderer::getPositionTexColorProgram))
                        .texture(new RenderPhase.Texture(Identifier.of("drmd", "textures/misc/smoke.png"), true, false))
                        .transparency(TRANSLUCENT_TRANSPARENCY).cull(DISABLE_CULLING).writeMaskState(COLOR_MASK)
                        .build(false));

        private SmokeLayer() {
            super("drmd_smoke_phases", VertexFormats.POSITION_TEXTURE_COLOR, VertexFormat.DrawMode.QUADS,
                    4096, false, false, () -> {}, () -> {});
        }
    }
}
