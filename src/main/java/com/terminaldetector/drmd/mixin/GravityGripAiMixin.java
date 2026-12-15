package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.physics.GravityMobMotion;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Metadata covers late observers, without persisting capture or changing NoAI. */
@Mixin(MobEntity.class)
public abstract class GravityGripAiMixin implements GravityMobMotion.Tracked {
    @Unique private static final TrackedData<Long> DRMD_GRAVITY_UNTIL=
            DataTracker.registerData(MobEntity.class,TrackedDataHandlerRegistry.LONG);
    @Unique private Vec3d drmd$incoming;

    @Inject(method="initDataTracker",at=@At("TAIL"))
    private void drmd$initGrip(DataTracker.Builder builder, CallbackInfo ci) {
        builder.add(DRMD_GRAVITY_UNTIL,0L);
    }

    @Override public long drmd$gravityUntil() {
        return ((MobEntity)(Object)this).getDataTracker().get(DRMD_GRAVITY_UNTIL);
    }

    @Override public void drmd$gravityUntil(long tick) {
        var mob=(MobEntity)(Object)this;
        if (mob.getWorld().isClient) throw new IllegalStateException("Grip state is server-owned");
        mob.getDataTracker().set(DRMD_GRAVITY_UNTIL,tick);
    }

    @Inject(method="tickNewAi",at=@At("HEAD"),cancellable=true)
    private void drmd$yieldControlsToGravityTool(CallbackInfo ci) {
        var mob=(MobEntity)(Object)this;
        drmd$incoming=null;
        if (drmd$gravityUntil()==0) return;
        var phase=GravityMobMotion.phase(mob);
        if (phase==GravityMobMotion.Phase.FREE) return;
        if (phase==GravityMobMotion.Phase.THROWN || mob instanceof CreeperEntity) {
            drmd$stopSteering(mob);
            ci.cancel();
        } else {
            // Ordinary mobs keep target selection, attack cooldowns and sight.
            drmd$incoming=mob.getVelocity();
        }
    }

    @Inject(method="tickNewAi",at=@At("RETURN"))
    private void drmd$leaveSteeringToTether(CallbackInfo ci) {
        if (drmd$incoming==null) return;
        var mob=(MobEntity)(Object)this;
        if (GravityMobMotion.phase(mob)==GravityMobMotion.Phase.HELD) {
            drmd$stopSteering(mob);
            mob.setVelocity(drmd$incoming);
        }
        drmd$incoming=null;
    }

    @Unique private static void drmd$stopSteering(MobEntity mob) {
        mob.setForwardSpeed(0);
        mob.setSidewaysSpeed(0);
        mob.setUpwardSpeed(0);
        mob.setJumping(false);
    }
}
