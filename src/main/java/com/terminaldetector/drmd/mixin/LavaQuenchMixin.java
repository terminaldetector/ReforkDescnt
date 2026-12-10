package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.terminaldetector.drmd.world.atmosphere.FluidHeat;
import net.minecraft.block.BlockState;
import net.minecraft.block.FluidBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FluidBlock.class)
abstract class LavaQuenchMixin {
    // The first replacement is the water quench. The second forms basalt against blue ice.
    @WrapOperation(method = "receiveNeighborFluids", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/World;setBlockState(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;)Z"))
    private boolean drmd$evaporateContact(World world, BlockPos lava, BlockState cooled, Operation<Boolean> original,
                                          @Local(ordinal = 1) BlockPos water) {
        boolean changed = original.call(world, lava, cooled);
        if (changed && world instanceof ServerWorld server) FluidHeat.afterLavaQuench(server, lava, water);
        return changed;
    }
}
