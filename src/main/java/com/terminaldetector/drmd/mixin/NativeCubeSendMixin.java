package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import com.terminaldetector.drmd.world.compat.CubicSendWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.MethodHandles;

/** Optional, version-specific acceleration of BCC's full cube packet selection. */
@Pseudo
@Mixin(targets = "dev.fallingcloud.bettercubicchunks.server.PlayerCubeSender", remap = false)
public abstract class NativeCubeSendMixin {
    @Unique private CubicSendWindow drmd$sendWindow;
    @Unique private boolean drmd$checkedSender;
    @Unique private int drmd$retryClock;

    @Unique private void drmd$attachSender() {
        if (!drmd$checkedSender) {
            drmd$checkedSender = true;
            var bcc = PlatformLoader.getInstance().getModContainer("bettercubicchunks").orElse(null);
            if (bcc != null) drmd$sendWindow = CubicSendWindow.attach(this, MethodHandles.lookup(), bcc.version());
        }
    }

    @Inject(method = "tick(Ldev/fallingcloud/bettercubicchunks/server/CubicServerLevel;)V",
            at = @At("RETURN"), require = 0, remap = false)
    private void drmd$retryNearby(@Coerce Object level, CallbackInfo ci) {
        if ((++drmd$retryClock & 3) != 0) return;
        drmd$attachSender();
        if (drmd$sendWindow != null) drmd$sendWindow.retryNearby();
    }

    @Inject(method = "nearestReady(I)[J", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void drmd$nearestWindow(int limit, CallbackInfoReturnable<long[]> result) {
        drmd$attachSender();
        if (drmd$sendWindow == null) return;
        long[] selected = drmd$sendWindow.select(limit);
        if (selected != null) result.setReturnValue(selected);
    }
}
