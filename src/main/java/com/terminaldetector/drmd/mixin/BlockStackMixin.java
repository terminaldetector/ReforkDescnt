package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Preserve special limits on containers, equipment, and non-block items. */
@Mixin(ItemStack.class)
public abstract class BlockStackMixin {
    @ModifyReturnValue(method="getMaxCount", at=@At("RETURN"))
    private int drmd$bulkBlocks(int vanilla) {
        return vanilla == 64 && ((ItemStack)(Object)this).getItem() instanceof BlockItem ? 128 : vanilla;
    }

    // The 1.21.1 ItemStack count codec defaults an out-of-range count to one on reload.
    // This is the count field, not the MAX_STACK_SIZE component, which stays untouched.
    @ModifyConstant(method="method_57371", constant=@Constant(intValue=99))
    private static int drmd$persistBulkBlocks(int vanilla) { return 128; }
}
