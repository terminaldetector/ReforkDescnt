package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.world.level.WorldInclusion;
import net.minecraft.recipe.CraftingRecipe;
import net.minecraft.recipe.ShapedRecipe;
import net.minecraft.recipe.ShapelessRecipe;
import net.minecraft.recipe.input.CraftingRecipeInput;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({ShapedRecipe.class,ShapelessRecipe.class})
abstract class SupplyRecipeMixin {
    @Inject(method="matches(Lnet/minecraft/recipe/input/CraftingRecipeInput;Lnet/minecraft/world/World;)Z",
            at=@At("RETURN"),cancellable=true)
    private void drmd$output(CraftingRecipeInput input, World world, CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValueZ() || world==null) return;
        var rules=WorldInclusion.policy(world,null);
        if (rules!=null && rules.suppressed(((CraftingRecipe)(Object)this).getResult(world.getRegistryManager())))
            result.setReturnValue(false);
    }
}
