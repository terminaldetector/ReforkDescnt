package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.terminaldetector.drmd.world.compat.NativeForcedColumns;
import net.minecraft.server.command.ForceLoadCommand;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ForceLoadCommand.class)
abstract class CubicForceLoadCommandMixin {
    @WrapOperation(method = "executeChange", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/world/ServerWorld;setChunkForced(IIZ)Z"), require = 1, allow = 1)
    private static boolean drmd$rememberAltitude(ServerWorld world, int x, int z, boolean add,
                                                Operation<Boolean> original,
                                                @Local(argsOnly = true) ServerCommandSource source) {
        boolean changed = original.call(world, x, z, add);
        if (changed && add) NativeForcedColumns.remember(world, x, MathHelper.floor(source.getPosition().y), z);
        return changed;
    }
}
