package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.render.GravityMobPose;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.QuadrupedEntityModel;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(QuadrupedEntityModel.class)
public abstract class GravityQuadrupedPoseMixin {
    @Shadow @Final protected ModelPart head;
    @Shadow @Final protected ModelPart leftHindLeg;
    @Shadow @Final protected ModelPart rightHindLeg;
    @Shadow @Final protected ModelPart leftFrontLeg;
    @Shadow @Final protected ModelPart rightFrontLeg;

    @Inject(method = "setAngles(Lnet/minecraft/entity/Entity;FFFFF)V", at = @At("RETURN"))
    private void drmd$poseLimbs(Entity entity, float walk, float speed, float age, float yaw, float pitch, CallbackInfo ci) {
        var pose = GravityMobPose.of(entity);
        if (pose != null) pose.fourLegs(Math.clamp(age - entity.age, 0f, 1f), age, head,
                leftFrontLeg, rightFrontLeg, leftHindLeg, rightHindLeg);
    }
}
