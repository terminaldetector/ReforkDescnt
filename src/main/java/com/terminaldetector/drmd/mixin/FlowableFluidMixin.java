package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.world.atmosphere.AtmosphereRules;
import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.util.shape.VoxelShape;
import com.terminaldetector.drmd.world.level.PlanetCoast;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.fluid.Fluid;
import net.minecraft.fluid.FlowableFluid;
import net.minecraft.block.BlockState;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.Direction;
import net.minecraft.fluid.FluidState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * End / near-space edge: fluid has no preferred down — blobs hang in weightlessness.
 */
@Mixin(FlowableFluid.class)
public abstract class FlowableFluidMixin {
    @WrapOperation(method="receivesFlow", at=@At(value="INVOKE",
            target="Lnet/minecraft/block/BlockState;getCollisionShape(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/util/shape/VoxelShape;"))
    private VoxelShape drmd$fluidBoundary(BlockState state, BlockView world, BlockPos pos, Operation<VoxelShape> original) {
        var boundary=NaturalGeometry.fluidBoundary(state,world,pos);
        return boundary!=null ? boundary : original.call(state,world,pos);
    }

	@Inject(method = "canFlow", at = @At("HEAD"), cancellable = true)
	private void drmd$holdOcean(BlockView view, BlockPos source, BlockState block, Direction direction,
								BlockPos target, BlockState dest, FluidState state, Fluid fluid,
								CallbackInfoReturnable<Boolean> cir) {
		if (!(view instanceof World world) || !fluid.isIn(FluidTags.WATER)) return;
		var scale = PlanetScale.of(world);
		if (scale == null) return;
		// The existing deferred fluid queue retries the source once the other cube is FULL.
		// A missing neighbour is a placeholder, not air available to flood.
		if (world instanceof ServerWorld && ((source.getX() >> 4) != (target.getX() >> 4)
				|| (source.getY() >> 4) != (target.getY() >> 4) || (source.getZ() >> 4) != (target.getZ() >> 4))
				&& !CubicAvailability.available(world, D6ChunkPos.ofBlock(target.getX(),target.getY(),target.getZ()))) {
			cir.setReturnValue(false);
			return;
		}
		if (PlanetCoast.crossesSea(scale, source.getX(), source.getY(), source.getZ(),
				target.getX(), target.getY(), target.getZ())) cir.setReturnValue(false);
	}

	@Inject(method = "getVelocity", at = @At("HEAD"), cancellable = true)
	private void drmd$weightlessVelocity(BlockView world, BlockPos pos, FluidState state,
										 CallbackInfoReturnable<Vec3d> cir) {
		World w = world instanceof World ww ? ww : null;
		if (AtmosphereRules.isWeightlessFluid(w, pos.getX(), pos.getY(), pos.getZ())) {
			cir.setReturnValue(Vec3d.ZERO);
		}
	}
}
