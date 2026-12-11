package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.world.level.ContainerSupplies;
import com.terminaldetector.drmd.world.level.WorldGenerationProfile;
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

    @WrapOperation(method = {
            "generateLoot(Lnet/minecraft/loot/context/LootContextParameterSet;JLjava/util/function/Consumer;)V",
            "generateLoot(Lnet/minecraft/loot/context/LootContextParameterSet;Ljava/util/function/Consumer;)V",
            "generateLoot(Lnet/minecraft/loot/context/LootContext;Ljava/util/function/Consumer;)V"
    }, at = @At(value = "INVOKE", target =
            "Lnet/minecraft/loot/LootTable;processStacks(Lnet/minecraft/server/world/ServerWorld;Ljava/util/function/Consumer;)Ljava/util/function/Consumer;"), require = 3)
    private Consumer<ItemStack> drmd$rollSupplies(ServerWorld world, Consumer<ItemStack> output,
                                                  Operation<Consumer<ItemStack>> original) {
        Consumer<ItemStack> splitAndDeliver = original.call(world, output);
        if (getType() != LootContextTypes.CHEST || !WorldGenerationProfile.usesUngravityContent(world)) {
            return splitAndDeliver;
        }
        // Apply before vanilla splits the rolls. Some supplies stack to 16 instead of 64.
        return stack -> splitAndDeliver.accept(ContainerSupplies.fromRoll(stack));
    }
}
