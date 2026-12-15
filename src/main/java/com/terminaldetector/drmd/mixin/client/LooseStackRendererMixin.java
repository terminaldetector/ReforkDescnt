package com.terminaldetector.drmd.mixin.client;

import net.minecraft.client.render.entity.ItemEntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** One mesh per dropped stack regardless of count. Inventory contents and pickup are untouched. */
@Mixin(ItemEntityRenderer.class)
abstract class LooseStackRendererMixin {
    @Inject(method = "getRenderedAmount(I)I", at = @At("HEAD"), cancellable = true)
    private static void drmd$singleMesh(int count, CallbackInfoReturnable<Integer> result) {
        if (count > 1) result.setReturnValue(1);
    }
}
