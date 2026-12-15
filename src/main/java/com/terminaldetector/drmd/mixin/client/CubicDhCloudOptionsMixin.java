package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.sky.SkyContinuum;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leave the user's cloud option intact when the native atmosphere owns the cloud layer. */
@Pseudo
// The combined cubic DH jar ships separate wrappers. NeoForge calls the
// suffixed implementation directly, bypassing the unsuffixed entry point.
@Mixin(targets = {
        "com.seibel.distanthorizons.common.wrappers.minecraft.MinecraftClientWrapper",
        "com.seibel.distanthorizons.common.wrappers.minecraft.MinecraftClientWrapper_neoforge"
}, remap = false)
public class CubicDhCloudOptionsMixin {
    @Inject(method = "disableVanillaClouds", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void drmd$keepCloudOption(CallbackInfo ci) {
        if (SkyContinuum.active(MinecraftClient.getInstance().world)) ci.cancel();
    }
}
