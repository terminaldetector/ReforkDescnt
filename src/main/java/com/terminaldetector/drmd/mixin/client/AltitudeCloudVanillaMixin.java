package com.terminaldetector.drmd.mixin.client;
import com.terminaldetector.drmd.client.cloud.AltitudeCloudRenderer;
import net.minecraft.client.render.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(value=WorldRenderer.class,priority=1500)
public class AltitudeCloudVanillaMixin {
    @Inject(method={"renderWeather","tickRainSplashing"}, at=@At("HEAD"), cancellable=true)
    private void drmd$regionalRain(CallbackInfo ci) {
        if (com.terminaldetector.drmd.client.sky.RegionalCloudRenderer.active(
                net.minecraft.client.MinecraftClient.getInstance().world)) ci.cancel();
    }

    @Inject(method="renderClouds",at=@At("HEAD"),cancellable=true)
    private void enter(CallbackInfo ci){
        if(AltitudeCloudRenderer.hideCloudLayer()){ci.cancel();return;}
        AltitudeCloudRenderer.enterCloudScope(false);
    }
    @Inject(method="renderClouds",at=@At("RETURN"))
    private void leave(CallbackInfo ci){AltitudeCloudRenderer.leaveCloudScope();}
}
