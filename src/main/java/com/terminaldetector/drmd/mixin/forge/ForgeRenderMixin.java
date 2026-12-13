package com.terminaldetector.drmd.mixin.forge;

import com.terminaldetector.drmd.client.compat.OptiFineBridge;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.*;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldRenderer.class)
abstract class ForgeRenderMixin implements WorldRenderEvents.ViewOwner {
    @Unique private WorldRenderEvents.View drmd$view;

    @Override public WorldRenderContext drmd$currentView() {
        return drmd$view;
    }

    @WrapMethod(method = "render")
    private void drmd$openView(RenderTickCounter ticks, boolean outlines, Camera camera, GameRenderer game,
                               LightmapTextureManager lightmap, Matrix4f position, Matrix4f projection, Operation<Void> original) {
        // OptiFine also invokes the world renderer while building a shadow map.
        // Never publish that camera to sky, portal, cockpit or particle callbacks.
        if (OptiFineBridge.shadowPass()) {
            var outer = drmd$view;
            drmd$view = null;
            try { original.call(ticks, outlines, camera, game, lightmap, position, projection); }
            finally { drmd$view = outer; }
            return;
        }
        var renderer = (WorldRenderer) (Object) this;
        var client = MinecraftClient.getInstance();
        // WorldRenderer already multiplies the global model-view by position. A second copy on
        // the object stack would rotate cockpit geometry and world-space smoke twice.
        var view = new WorldRenderEvents.View(renderer, new MatrixStack(), ticks, outlines, camera, game,
                lightmap, position, projection, client.world, client.getProfiler(),
                renderer.getTranslucentFramebuffer() != null, client.getBufferBuilders().getEntityVertexConsumers());
        var previous = drmd$view;
        drmd$view = view;
        try {
            WorldRenderEvents.START.fire(view);
            original.call(ticks, outlines, camera, game, lightmap, position, projection);
        } finally {
            drmd$view = previous;
            WorldRenderEvents.END.fire(view);
        }
    }

    // AFTER_PARTICLES is still inside the Fabulous particles target. Wait for the main target
    // to be rebound, including when clouds are disabled.
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/option/GameOptions;getCloudRenderModeValue()Lnet/minecraft/client/option/CloudRenderMode;"))
    private void drmd$afterTranslucent(CallbackInfo ci) {
        if (drmd$view != null) WorldRenderEvents.afterTranslucent(drmd$view);
    }
}
