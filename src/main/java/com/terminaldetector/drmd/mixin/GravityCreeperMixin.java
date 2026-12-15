package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.physics.GravityMobMotion;
import net.minecraft.entity.mob.CreeperEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Creeper.tick advances independently of mob AI. Retain vanilla ownership
 * of the final ignition, cancellation events, difficulty and griefing rules. */
@Mixin(CreeperEntity.class)
public abstract class GravityCreeperMixin implements GravityMobMotion.CreeperLanding {
    @Shadow private int currentFuseTime;
    @Shadow private int fuseTime;

    @Inject(method="getFuseSpeed",at=@At("HEAD"),cancellable=true)
    private void drmd$deferSwell(CallbackInfoReturnable<Integer> result) {
        if (GravityMobMotion.phase((CreeperEntity)(Object)this)!=GravityMobMotion.Phase.FREE)
            result.setReturnValue(-1);
    }

    @Override public void drmd$igniteOnLanding() {
        var creeper=(CreeperEntity)(Object)this;
        creeper.ignite();
        currentFuseTime=Math.max(0,fuseTime-5);
    }
}
