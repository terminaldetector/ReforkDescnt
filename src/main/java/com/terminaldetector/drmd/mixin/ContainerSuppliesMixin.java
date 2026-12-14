package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.world.level.WorldInclusion;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.loot.context.LootContext;
import net.minecraft.loot.context.LootContextParameters;
import net.minecraft.util.math.BlockPos;
import net.minecraft.item.ItemStack;
import net.minecraft.loot.LootTable;
import net.minecraft.loot.context.LootContextType;
import net.minecraft.loot.context.LootContextTypes;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;

@Mixin(LootTable.class)
abstract class ContainerSuppliesMixin {
    @Shadow public abstract LootContextType getType();

    // Forge funnels every overload through this one splitter before global loot modifiers.
    @WrapOperation(method = "generateLoot(Lnet/minecraft/loot/context/LootContext;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;",
            at = @At(value = "INVOKE", target =
            "Lnet/minecraft/loot/LootTable;processStacks(Lnet/minecraft/server/world/ServerWorld;Ljava/util/function/Consumer;)Ljava/util/function/Consumer;"), require = 1, allow = 1)
    private Consumer<ItemStack> drmd$rollSupplies(ServerWorld world, Consumer<ItemStack> output,
                                                  Operation<Consumer<ItemStack>> original,
                                                  @Local(argsOnly=true) LootContext context) {
        Consumer<ItemStack> splitAndDeliver = original.call(world, output);
        if (getType()!=LootContextTypes.CHEST) return splitAndDeliver;
        var origin=context.get(LootContextParameters.ORIGIN);
        var rules=WorldInclusion.policy(world,origin==null?null:BlockPos.ofFloored(origin));
        if (rules==null) return splitAndDeliver;
        // Apply before vanilla splits the rolls. Some supplies stack to 16 instead of 64.
        return stack -> {
            var goods=rules.supply(stack);
            if (!goods.isEmpty()) splitAndDeliver.accept(goods);
        };
    }
}
