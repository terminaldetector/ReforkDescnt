package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import com.terminaldetector.drmd.world.compat.CubicScheduleOrder;
import com.terminaldetector.drmd.world.compat.CubicSendWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.fallingcloud.bettercubicchunks.server.CubicServerLevel", remap = false)
public abstract class NativeCubeOrderMixin {
    @Unique private CubicScheduleOrder drmd$ringOrder;
    @Unique private boolean drmd$checkedOrder;

    @WrapOperation(method = "schedule(JJ)V", at = @At(value = "INVOKE", target = "Ljava/util/Arrays;sort([JII)V"),
            require = 0, remap = false)
    private void drmd$orderRings(long[] ranks, int from, int end, Operation<Void> original) {
        if (!drmd$checkedOrder) {
            drmd$checkedOrder = true;
            var bcc = PlatformLoader.getInstance().getModContainer("bettercubicchunks").orElse(null);
            if (bcc != null && CubicSendWindow.BCC_VERSION.equals(bcc.version())) drmd$ringOrder = new CubicScheduleOrder();
        }
        if (drmd$ringOrder == null || !drmd$ringOrder.group(ranks, from, end)) original.call(ranks, from, end);
    }
}
