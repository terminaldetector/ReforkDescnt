package com.terminaldetector.drmd.forge.client.rendering.v1;

import com.terminaldetector.drmd.forge.client.ClientCallbacks;
import net.minecraft.client.render.*;
import net.minecraft.client.util.BufferAllocator;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.profiler.Profiler;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

public final class WorldRenderEvents {
    public static final ClientCallbacks<WorldRenderContext> START = new ClientCallbacks<>();
    public static final ClientCallbacks<WorldRenderContext> BEFORE_ENTITIES = new ClientCallbacks<>();
    public static final ClientCallbacks<WorldRenderContext> AFTER_ENTITIES = new ClientCallbacks<>();
    public static final ClientCallbacks<WorldRenderContext> AFTER_TRANSLUCENT = new ClientCallbacks<>();
    public static final ClientCallbacks<WorldRenderContext> END = new ClientCallbacks<>();

    private WorldRenderEvents() {}

    // Keep the shared immediate provider for entity rendering. The late pass is outside the
    // vanilla batch and must not flush pending geometry belonging to other mods.
    private static BufferAllocator lateBuffer;
    private static VertexConsumerProvider.Immediate lateConsumers;

    public static void afterTranslucent(View view) {
        if (lateBuffer == null) {
            lateBuffer = new BufferAllocator(32 * 1024);
            lateConsumers = VertexConsumerProvider.immediate(lateBuffer);
        }
        AFTER_TRANSLUCENT.fire(view.withConsumers(lateConsumers));
        // PS1 overlays defer drawing. Their snapshot retains this same provider and flushes later.
        lateConsumers.draw();
    }

    public static void close() {
        if (lateBuffer != null) lateBuffer.close();
        lateBuffer = null;
        lateConsumers = null;
    }

    public interface ViewOwner {
        WorldRenderContext drmd$currentView();
    }

    // Forge 52 supplies the position matrix for both arguments at some stages. Keep the
    // original render invocation's projection, including any off-axis clipping plane.
    public record View(WorldRenderer worldRenderer, MatrixStack matrixStack, RenderTickCounter tickCounter,
                       boolean blockOutlines, Camera camera, GameRenderer gameRenderer,
                       LightmapTextureManager lightmapTextureManager, Matrix4f positionMatrix,
                       Matrix4f projectionMatrix, ClientWorld world, Profiler profiler, boolean advancedTranslucency,
                       VertexConsumerProvider consumers) implements WorldRenderContext {
        private View withConsumers(VertexConsumerProvider target) {
            return new View(worldRenderer, matrixStack, tickCounter, blockOutlines, camera, gameRenderer,
                    lightmapTextureManager, positionMatrix, projectionMatrix, world, profiler,
                    advancedTranslucency, target);
        }

        @Override public Frustum frustum() { return worldRenderer.getFrustum(); }
    }

    public static void stage(RenderLevelStageEvent event) {
        var stage = event.getStage();
        ClientCallbacks<WorldRenderContext> callbacks;
        if (stage == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) callbacks = BEFORE_ENTITIES;
        else if (stage == RenderLevelStageEvent.Stage.AFTER_ENTITIES) callbacks = AFTER_ENTITIES;
        else return;
        var view = ((ViewOwner) event.getLevelRenderer()).drmd$currentView();
        if (view != null) callbacks.fire(view);
    }
}
