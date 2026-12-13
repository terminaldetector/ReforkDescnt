package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import com.terminaldetector.drmd.world.contraption.StemCollision;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.block.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The same warped volume supplies picking, camera and server/client collision. */
@Mixin(AbstractBlock.AbstractBlockState.class)
public class NaturalGeometryMixin {
    // Classify once at palette bootstrap. Ordinary terrain collision takes just one extra branch.
    @Unique private boolean drmd$stem;

    @Inject(method="initShapeCache()V",at=@At("TAIL"))
    private void drmd$classifyStem(CallbackInfo ci) {
        var block=((BlockState)(Object)this).getBlock();
        drmd$stem=block instanceof BambooBlock || block instanceof SugarCaneBlock
                || block instanceof TwistingVinesBlock || block instanceof TwistingVinesPlantBlock
                || block instanceof BigDripleafStemBlock;
    }

    @Unique
    private void drmd$collision(BlockView world,BlockPos pos,CallbackInfoReturnable<VoxelShape> cir) {
        BlockState state=(BlockState)(Object)this;
        if(drmd$stem) {
            var shape=StemCollision.live(state,world,pos);
            if(shape!=null)cir.setReturnValue(shape);
        } else if(NaturalGeometry.usesLiveShape(state,world)) {
            cir.setReturnValue(NaturalGeometry.shape(state,world,pos));
        }
    }

    @Inject(method="getCollisionShape(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/util/shape/VoxelShape;",at=@At("HEAD"),cancellable=true)
    private void drmd$uncachedNaturalShape(BlockView world,BlockPos pos,CallbackInfoReturnable<VoxelShape> cir) {
        drmd$collision(world,pos,cir);
    }
    @Inject(method="getCollisionShape(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/ShapeContext;)Lnet/minecraft/util/shape/VoxelShape;",at=@At("HEAD"),cancellable=true)
    private void drmd$contextCollision(BlockView world,BlockPos pos,ShapeContext context,CallbackInfoReturnable<VoxelShape> cir) {
        drmd$collision(world,pos,cir);
    }
    @Inject(method={"getOutlineShape(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/ShapeContext;)Lnet/minecraft/util/shape/VoxelShape;",
        "getCameraCollisionShape"},at=@At("HEAD"),cancellable=true)
    private void drmd$naturalShape(BlockView world,BlockPos pos,ShapeContext context,CallbackInfoReturnable<VoxelShape> cir) {
        BlockState state=(BlockState)(Object)this;
        // Bootstrap caches must describe the vanilla block, not an isolated block in an empty world.
        if(NaturalGeometry.usesLiveShape(state,world))
            cir.setReturnValue(NaturalGeometry.shape(state,world,pos));
    }
}
