package com.terminaldetector.drmd.mixin.client;
import com.terminaldetector.drmd.client.cloud.AltitudeCloudRenderer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** Keeps the Sodium and vanilla cloud entry points on the same altitude policy. */
@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.immediate.CloudRenderer",remap=false,priority=1500)
public class AltitudeCloudSodiumMixin {
    @Inject(method="render",at=@At("HEAD"),remap=false,cancellable=true)
    private void enter(CallbackInfo ci){
        if(AltitudeCloudRenderer.hideCloudLayer()){ci.cancel();return;}
        AltitudeCloudRenderer.enterCloudScope(true);
    }
    @Inject(method="render",at=@At("RETURN"),remap=false)
    private void leave(CallbackInfo ci){AltitudeCloudRenderer.leaveCloudScope();}
}
