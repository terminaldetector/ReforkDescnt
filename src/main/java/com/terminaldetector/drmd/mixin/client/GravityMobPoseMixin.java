package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.render.GravityMobPose;
import net.minecraft.entity.mob.MobEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MobEntity.class)
public abstract class GravityMobPoseMixin implements GravityMobPose.Access {
    @Unique private GravityMobPose drmd$pose;

    @Override public GravityMobPose drmd$gravityPose() { return drmd$pose; }

    @Inject(method = "tick", at = @At("TAIL"))
    private void drmd$stepPose(CallbackInfo ci) {
        var mob = (MobEntity)(Object)this;
        if (mob.getWorld().isClient) drmd$pose = GravityMobPose.step(mob, drmd$pose);
    }
}
