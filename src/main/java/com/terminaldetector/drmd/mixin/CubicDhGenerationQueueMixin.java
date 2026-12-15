package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.world.compat.CubicDhQueueAccess;
import com.terminaldetector.drmd.world.compat.CubicDhRequestOrder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;

@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.generation.queues.WorldGenerationQueue", remap = false)
public abstract class CubicDhGenerationQueueMixin {
    @Unique private CubicDhRequestOrder drmd$genOrder;
    @Unique private volatile int drmd$genY;

    @Inject(method = "<init>(Lcom/seibel/distanthorizons/api/interfaces/override/worldGenerator/IDhApiWorldGenerator;"
            + "Lcom/seibel/distanthorizons/core/level/IDhServerLevel;)V",
            at = @At("RETURN"), require = 0, remap = false)
    private void drmd$bindGenOrder(@Coerce Object generator, @Coerce Object level, CallbackInfo ci) {
        drmd$genOrder = CubicDhQueueAccess.bind(level, generator);
    }

    @Inject(method = "setTargetBlockY(I)V", at = @At("HEAD"), require = 0, remap = false)
    private void drmd$targetHeight(int y, CallbackInfo ci) { drmd$genY = y; }

    @WrapOperation(method = "tryStartNextWorldGenTask", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/ConcurrentHashMap;reduceEntries(JLjava/util/function/Function;"
                    + "Ljava/util/function/BiFunction;)Ljava/lang/Object;"), require = 0, remap = false)
    private Object drmd$pickSurface(ConcurrentHashMap<Long,Object> queue, long threshold,
            Function<Map.Entry<Long,Object>,Object> map, BiFunction<Object,Object,Object> reduce,
            Operation<Object> original) {
        var choice = drmd$genOrder == null ? null : drmd$genOrder.choose(queue, drmd$genY, map, reduce);
        return choice != null ? choice : original.call(queue, threshold, map, reduce);
    }
}
