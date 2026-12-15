package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.render.GravityMobPose;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.CreeperEntityModel;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CreeperEntityModel.class)
public abstract class GravityCreeperPoseMixin {
    @Shadow @Final private ModelPart head;
    @Shadow @Final private ModelPart leftHindLeg;
    @Shadow @Final private ModelPart rightHindLeg;
    @Shadow @Final private ModelPart leftFrontLeg;
    @Shadow @Final private ModelPart rightFrontLeg;

    @Inject(method = "setAngles(Lnet/minecraft/entity/Entity;FFFFF)V", at = @At("RETURN"))
    private void drmd$poseLimbs(Entity entity, float walk, float speed, float age, float yaw, float pitch, CallbackInfo ci) {
        var pose = GravityMobPose.of(entity);
        if (pose != null) pose.fourLegs(Math.clamp(age - entity.age, 0f, 1f), age, head,
                leftFrontLeg, rightFrontLeg, leftHindLeg, rightHindLeg);
    }
}
