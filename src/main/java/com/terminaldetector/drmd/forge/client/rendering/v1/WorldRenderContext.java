package com.terminaldetector.drmd.forge.client.rendering.v1;

import net.minecraft.client.render.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.profiler.Profiler;
import org.joml.Matrix4f;

/** Both live Forge views and the shared PS1 deferred-overlay snapshot implement this interface. */
public interface WorldRenderContext {
    WorldRenderer worldRenderer();
    MatrixStack matrixStack();
    RenderTickCounter tickCounter();
    boolean blockOutlines();
    Camera camera();
    GameRenderer gameRenderer();
    LightmapTextureManager lightmapTextureManager();
    Matrix4f projectionMatrix();
    Matrix4f positionMatrix();
    ClientWorld world();
    Profiler profiler();
    boolean advancedTranslucency();
    VertexConsumerProvider consumers();
    Frustum frustum();
}
