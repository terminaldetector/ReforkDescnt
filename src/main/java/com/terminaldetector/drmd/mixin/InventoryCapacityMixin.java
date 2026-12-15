package com.terminaldetector.drmd.mixin;

import net.minecraft.inventory.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** getMaxCount(stack) still respects the item's own limit and narrower slots. */
@Mixin(Inventory.class)
public interface InventoryCapacityMixin {
    @ModifyConstant(method="getMaxCountPerStack", constant=@Constant(intValue=99))
    private int drmd$bulkSlotLimit(int vanilla) { return 128; }
}
