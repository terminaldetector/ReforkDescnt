package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.world.contraption.boarding.BoardingPose;
import com.terminaldetector.drmd.world.contraption.boarding.VanillaBodyClip;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.FallingBlockEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.vehicle.VehicleEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public class BoardingWorldMovementMixin {
    @Inject(method="onTrackedDataSet",at=@At("TAIL"))
    private void boardingFrameChanged(net.minecraft.entity.data.TrackedData<?> data,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if((Object)this instanceof PlayerEntity p&&p instanceof BoardingPose.Access a&&a.drmd$boardingFrameData(data))p.calculateDimensions();
    }
    @Inject(method="adjustMovementForCollisions(Lnet/minecraft/util/math/Vec3d;)Lnet/minecraft/util/math/Vec3d;",at=@At("HEAD"),cancellable=true)
    private void orientedWorld(Vec3d delta,CallbackInfoReturnable<Vec3d> cir) {
        // Only the movement already checked against actual oriented world geometry bypasses the
        // vanilla AABB narrowphase. Native moves still get the material check below.
        if((Object)this instanceof PlayerEntity player&&BoardingPose.checkedMove(player))cir.setReturnValue(delta);
    }
    @Inject(method="adjustMovementForCollisions(Lnet/minecraft/util/math/Vec3d;)Lnet/minecraft/util/math/Vec3d;",at=@At("RETURN"),cancellable=true)
    private void drmd$clipNativeHull(Vec3d requested,CallbackInfoReturnable<Vec3d> cir) {
        Entity actor=(Entity)(Object)this;
        // Native vehicles, falling construction and items outside the deck motor
        // budget also sweep solid hulls. Leave projectiles and special movers alone.
        if (!(actor instanceof LivingEntity || actor instanceof VehicleEntity
                || actor instanceof ItemEntity || actor instanceof FallingBlockEntity)) return;
        var allowed=cir.getReturnValue();
        var clipped=VanillaBodyClip.clip(actor,allowed);
        if (clipped!=allowed) cir.setReturnValue(clipped);
    }
}
