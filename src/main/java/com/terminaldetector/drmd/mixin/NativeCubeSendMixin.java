package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import com.terminaldetector.drmd.world.compat.CubicSendWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.MethodHandles;

/** Optional, version-specific acceleration of BCC's full cube packet selection. */
@Pseudo
@Mixin(targets = "dev.fallingcloud.bettercubicchunks.server.PlayerCubeSender", remap = false)
public abstract class NativeCubeSendMixin {
    @Unique private CubicSendWindow drmd$sendWindow;
    @Unique private boolean drmd$checkedSender;

    @Inject(method = "nearestReady(I)[J", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void drmd$nearestWindow(int limit, CallbackInfoReturnable<long[]> result) {
        if (!drmd$checkedSender) {
            drmd$checkedSender = true;
            var bcc = PlatformLoader.getInstance().getModContainer("bettercubicchunks").orElse(null);
            if (bcc != null) drmd$sendWindow = CubicSendWindow.attach(this, MethodHandles.lookup(), bcc.version());
        }
        if (drmd$sendWindow == null) return;
        long[] selected = drmd$sendWindow.select(limit);
        if (selected != null) result.setReturnValue(selected);
    }
}
