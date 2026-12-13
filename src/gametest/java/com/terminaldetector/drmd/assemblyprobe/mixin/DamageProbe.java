package com.terminaldetector.drmd.assemblyprobe.mixin;

import com.terminaldetector.drmd.FixtureEvents;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

/** Forge's attack event precedes immunity checks. Trace only hits admitted to the hurt window. */
@Mixin(LivingEntity.class)
public abstract class DamageProbe {
    @Inject(method = "damage", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/LivingEntity;isSleeping()Z"))
    private void drmd$attempt(DamageSource source, float amount, CallbackInfoReturnable<Boolean> ci) {
        FixtureEvents.attempt((LivingEntity)(Object)this, source, amount);
    }

    @Inject(method = "damage", at = @At("TAIL"), locals = LocalCapture.CAPTURE_FAILHARD)
    private void drmd$damaged(DamageSource source, float amount, CallbackInfoReturnable<Boolean> ci,
                              float initial, boolean blocked) {
        FixtureEvents.damage((LivingEntity)(Object)this, source, initial, amount, blocked);
    }
}
