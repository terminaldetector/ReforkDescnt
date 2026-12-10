package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import net.minecraft.block.BlockState;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockItem.class)
public class ConstructionBlockItemMixin {
    @ModifyExpressionValue(method = "getPlacementState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/block/Block;getPlacementState(Lnet/minecraft/item/ItemPlacementContext;)Lnet/minecraft/block/BlockState;"))
    private BlockState drmd$authorMasonry(BlockState state, ItemPlacementContext context) {
        return OrganicMaterials.forConstruction(context.getWorld(), state);
    }
}
