package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.terminaldetector.drmd.world.level.WorldInclusion;
import net.minecraft.structure.StructureTemplate.StructureBlockInfo;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.structure.StructureTemplate;
import net.minecraft.world.ServerWorldAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Classify the final material once, after the structure processors and orientation
 * transforms. Never mutate the shared template, its palette or terrain outside it. */
@Mixin(StructureTemplate.class)
public abstract class StructureMasonryMixin {
    @ModifyReturnValue(method="processBlockInfos", at=@At("RETURN"),remap=false)
    private static List<StructureBlockInfo> drmd$contents(List<StructureBlockInfo> blocks, ServerWorldAccess access) {
        return WorldInclusion.adapt(access,blocks);
    }

    @ModifyExpressionValue(method = "place", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/block/BlockState;rotate(Lnet/minecraft/util/BlockRotation;)Lnet/minecraft/block/BlockState;"),
            require = 1, allow = 1)
    private BlockState drmd$structureMaterial(BlockState state, ServerWorldAccess access) {
        return OrganicMaterials.forConstruction(access.toServerWorld(), state);
    }
}
