package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.physics.GravyPhysics;
import net.minecraft.entity.mob.MobEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MobEntity.class)
public abstract class GravityGripAiMixin {
    @Inject(method = "tickNewAi", at = @At("HEAD"), cancellable = true)
    private void drmd$yieldControlsToGravityTool(CallbackInfo ci) {
        var mob = (MobEntity)(Object)this;
        if (!GravyPhysics.controls(mob)) return;
        mob.stopMovement();
        mob.setForwardSpeed(0);
        mob.setJumping(false);
        ci.cancel();
    }
}
