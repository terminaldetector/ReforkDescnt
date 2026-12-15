package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import com.terminaldetector.drmd.world.compat.CubicReadyNeighbours;
import com.terminaldetector.drmd.world.compat.CubicSendWindow;
import com.terminaldetector.drmd.world.compat.CubicScheduleBudget;
import com.terminaldetector.drmd.world.compat.CubicScheduleBudgetAccess;
import com.terminaldetector.drmd.world.compat.CubicSaveAccess;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Carry the native scheduler's own time allowance into its recursive dependency walk. */
@Pseudo
@Mixin(targets="dev.fallingcloud.bettercubicchunks.server.CubicServerLevel",remap=false)
public abstract class NativeCubicScheduleBudgetMixin implements CubicScheduleBudgetAccess, CubicSaveAccess {
    @Shadow(remap=false) @Final private ConcurrentLinkedQueue<?> completed;
    @Shadow(remap=false) protected abstract void applyCompleted(long allowanceNanos);
    @Shadow(remap=false) public abstract void saveAll(boolean flush);

    @Override public boolean drmd$applyReadyCubes() {
        if (completed.isEmpty()) return false;
        // Native application releases generation references and commits block/light data.
        // Never substitute a raw decrement, start a new generation pass or run an extra tick.
        applyCompleted(500_000L);
        return true;
    }

    @Override public void drmd$flushAppliedCubes() { saveAll(true); }


    @Unique private final CubicScheduleBudget drmd$generationBudget=new CubicScheduleBudget();
    @Unique private CubicReadyNeighbours drmd$ready;
    @Unique private boolean drmd$readyChecked;

    @Inject(method="schedule(JJ)V",at=@At("HEAD"),remap=false)
    private void drmd$beginGenerationPass(long tick,long allowanceNanos,CallbackInfo ci){
        drmd$generationBudget.begin(System.nanoTime(), allowanceNanos);
        if (!drmd$readyChecked) {
            var bcc = PlatformLoader.getInstance().getModContainer("bettercubicchunks").orElse(null);
            if (bcc != null && CubicSendWindow.BCC_VERSION.equals(bcc.version())) drmd$ready = new CubicReadyNeighbours();
            drmd$readyChecked = true;
        }
        if (drmd$ready != null) drmd$ready.begin();
    }
    @Inject(method="schedule(JJ)V",at=@At("RETURN"),remap=false)
    private void drmd$endGenerationPass(long tick,long allowanceNanos,CallbackInfo ci){
        if (drmd$ready != null) drmd$ready.end();
        drmd$generationBudget.end(System.nanoTime());
    }
    @Inject(method="advance(JLdev/fallingcloud/bettercubicchunks/core/CubeStatus;I)Z",at=@At("HEAD"),cancellable=true,remap=false)
    private void drmd$boundRecursiveGeneration(long cube,@Coerce Object desiredStatus,int depth,CallbackInfoReturnable<Boolean> ci){
        if (!drmd$generationBudget.admit(System.nanoTime())) ci.setReturnValue(false);
        else if (drmd$ready != null && drmd$ready.ready(cube, desiredStatus, depth)) ci.setReturnValue(true);
    }

    // BCC 0.1.1: fifth return is the status.isOrAfter(target) success path.
    // Exclude out-of-world, unavailable, newly advanced and failed requests.
    @Inject(method="advance(JLdev/fallingcloud/bettercubicchunks/core/CubeStatus;I)Z",
            at=@At(value="RETURN", ordinal=4), require=0, remap=false)
    private void drmd$rememberReady(long cube, @Coerce Object desiredStatus, int depth, CallbackInfoReturnable<Boolean> ci) {
        if (drmd$ready != null && ci.getReturnValueZ()) drmd$ready.remember(cube, desiredStatus, depth);
    }
    @Override public CubicScheduleBudget.Snapshot drmd$generationBudgetSnapshot(){return drmd$generationBudget.snapshot();}
}
