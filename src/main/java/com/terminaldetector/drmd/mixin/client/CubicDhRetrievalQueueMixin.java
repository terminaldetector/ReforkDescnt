package com.terminaldetector.drmd.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.terminaldetector.drmd.world.compat.CubicDhQueueAccess;
import com.terminaldetector.drmd.world.compat.CubicDhRequestOrder;
import com.terminaldetector.drmd.world.compat.CubicDhSortBudget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.Comparator;

/** Keep native uploads and octant masks. Avoid sorting work DH will skip. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree", remap = false)
public abstract class CubicDhRetrievalQueueMixin {
    @Unique private CubicDhRequestOrder drmd$requestOrder;
    @Unique private CubicDhSortBudget drmd$sortBudget;

    @Inject(method = "<init>(Lcom/seibel/distanthorizons/core/level/IDhClientLevel;IIIII"
            + "Lcom/seibel/distanthorizons/core/file/fullDatafile/V2/FullDataSourceProviderV2;)V",
            at = @At("RETURN"), require = 0, remap = false)
    private void drmd$bindRetrieval(@Coerce Object level, int diameter, int radius, int x, int y, int z,
                                   @Coerce Object provider, CallbackInfo ci) {
        if (radius > 0) drmd$requestOrder = CubicDhQueueAccess.bind(level, null);
        if (drmd$requestOrder != null) drmd$sortBudget = new CubicDhSortBudget(MethodHandles.lookup(), provider);
    }

    @Inject(method = "startQueuedRetrievalTasks", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void drmd$skipFullRetrievalQueue(CallbackInfo ci) {
        if (drmd$sortBudget != null && drmd$sortBudget.defer(System.nanoTime())) ci.cancel();
    }

    @WrapOperation(method = "loadQueuedSections", at = @At(value = "INVOKE",
            target = "Ljava/util/ArrayList;sort(Ljava/util/Comparator;)V"), require = 0, remap = false)
    private void drmd$sortReadyMeshes(ArrayList<Object> sections, Comparator<Object> comparator, Operation<Void> original) {
        if (drmd$sortBudget != null) drmd$sortBudget.prune(sections);
        original.call(sections, comparator);
    }

    @WrapOperation(method = "startQueuedRetrievalTasks", at = @At(value = "INVOKE",
            target = "Ljava/util/ArrayList;sort(Ljava/util/Comparator;)V"), require = 0, remap = false)
    private void drmd$surfaceSlots(ArrayList<Long> positions, Comparator<Long> comparator, Operation<Void> original,
                                   @Local(index = 2) int cameraY) {
        original.call(positions, comparator);
        if (drmd$requestOrder != null) drmd$requestOrder.interleave(positions, cameraY);
    }

    @Inject(method = "startQueuedRetrievalTasks", at = @At(value = "INVOKE",
            target = "Ljava/util/Set;add(Ljava/lang/Object;)Z"), require = 0, remap = false)
    private void drmd$countAdmission(CallbackInfo ci) {
        if (drmd$requestOrder != null) drmd$requestOrder.admitted();
    }
}
