package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.terminaldetector.drmd.world.portal.PortalTravel;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.ExplosiveProjectileEntity;
import net.minecraft.entity.projectile.thrown.ThrownEntity;
import net.minecraft.util.hit.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Both vanilla tick paths have already determined their nearest contact here. */
@Mixin({ThrownEntity.class, ExplosiveProjectileEntity.class})
public abstract class PortalThrownMixin {
    @Inject(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/hit/HitResult;getType()Lnet/minecraft/util/hit/HitResult$Type;"),
            require = 1, allow = 1, cancellable = true)
    private void drmd$portalTrace(CallbackInfo ci, @Local HitResult hit) {
        if (PortalTravel.crossTrace((Entity)(Object)this, hit)) ci.cancel();
    }
}
