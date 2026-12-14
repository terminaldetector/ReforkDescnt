package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.world.level.WorldInclusion;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.SpawnRestriction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.ServerWorldAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SpawnRestriction.class)
abstract class PopulationPolicyMixin {
    @Inject(method="canSpawn",at=@At("HEAD"),cancellable=true)
    private static void drmd$natural(EntityType<?> type, ServerWorldAccess level, SpawnReason reason,
                                     BlockPos pos, Random random, CallbackInfoReturnable<Boolean> result) {
        if (reason!=SpawnReason.NATURAL && reason!=SpawnReason.CHUNK_GENERATION) return;
        var rules=WorldInclusion.policy(level.toServerWorld(),pos);
        if (rules!=null && rules.suppressed(type)) result.setReturnValue(false);
    }
}
