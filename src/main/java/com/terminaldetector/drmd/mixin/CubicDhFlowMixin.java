package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import com.terminaldetector.drmd.world.compat.CubicDhFlow;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.invoke.MethodHandles;

/** Keep BCC's own readiness, lighting, snapshot, unload and DH submission paths. */
@Pseudo
@Mixin(targets = "dev.fallingcloud.bettercubicchunks.compat.dh.cubic.DhCubicHandOff", remap = false)
public abstract class CubicDhFlowMixin {
    @Unique private static volatile CubicDhFlow drmd$flow;
    @Unique private static volatile boolean drmd$bound;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void drmd$skipFullQueue(CallbackInfo ci) {
        if (!drmd$bound) {
            var loader = PlatformLoader.getInstance();
            var bcc = loader.getModContainer("bettercubicchunks").orElse(null);
            var dh = loader.getModContainer("distanthorizons").orElse(null);
            if (bcc != null && dh != null)
                drmd$flow = CubicDhFlow.bind(MethodHandles.lookup(), bcc.version(), dh.version());
            drmd$bound = true;
        }
        if (drmd$flow != null && drmd$flow.saturated()) ci.cancel();
    }

    @ModifyConstant(method = "tick", constant = @Constant(longValue = 40L), require = 0, remap = false)
    private static long drmd$queueDelay(long original) {
        CubicDhFlow flow = drmd$flow;
        return flow == null ? original : flow.quietTicks();
    }

    // BCC immediately reads both primitives. No Entry reference escapes this iteration.
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/longs/Long2LongMap$FastEntrySet;iterator()Lit/unimi/dsi/fastutil/objects/ObjectIterator;"),
            require = 0, remap = false)
    private static ObjectIterator<Long2LongMap.Entry> drmd$scan(Long2LongMap.FastEntrySet entries,
            Operation<ObjectIterator<Long2LongMap.Entry>> original) {
        return drmd$flow == null ? original.call(entries) : entries.fastIterator();
    }

    @WrapOperation(method = "sortNearestFirst", at = @At(value = "INVOKE", target = "Ljava/util/Arrays;sort([J)V"),
            require = 0, remap = false)
    private static void drmd$sort(long[] words, Operation<Void> original) {
        if (drmd$flow == null || !drmd$flow.order(words)) original.call((Object) words);
    }
}
