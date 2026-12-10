package com.terminaldetector.drmd.mixin.client;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.client.presentation.Ps1WorldFog;
import com.terminaldetector.drmd.client.sky.SkyContinuum;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.*;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** Vanilla/Sodium world geometry uses the same PS1 range without replacing either terrain shader. */
@Mixin(BackgroundRenderer.class)
public class Ps1WorldFogMixin {
    @Shadow private static float red;
    @Shadow private static float green;
    @Shadow private static float blue;

    @WrapOperation(method = "render", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;clearColor(FFFF)V"))
    private static void drmd$scaleAirColor(float r, float g, float b, float alpha, Operation<Void> clearColor,
                                           Camera camera, float tickDelta, ClientWorld world) {
        float density = SkyContinuum.nativeAirColorScale(world, camera);
        if (density >= 1f) {
            clearColor.call(r, g, b, alpha);
            return;
        }
        // applyFogColor publishes the same channels for later world draws.
        red = r * density;
        green = g * density;
        blue = b * density;
        clearColor.call(red, green, blue, alpha);
    }

    @Inject(method="applyFog",at=@At("RETURN"))
    private static void after(Camera camera,BackgroundRenderer.FogType type,float viewDistance,boolean thickFog,float tickDelta,CallbackInfo ci){
        boolean special=com.terminaldetector.drmd.client.sky.Ps1SkyBackground.protectedView(camera,thickFog);
        SkyContinuum.applyNativeFog(MinecraftClient.getInstance().world,camera,special,viewDistance);
        Ps1WorldFog.apply(camera,special,tickDelta);
    }
}
