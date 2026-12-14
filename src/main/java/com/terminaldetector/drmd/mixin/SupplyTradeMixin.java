package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.terminaldetector.drmd.world.level.WorldInclusion;
import net.minecraft.entity.passive.MerchantEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.village.TradeOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MerchantEntity.class)
abstract class SupplyTradeMixin {
    @ModifyExpressionValue(method="fillRecipesFromPool", at=@At(value="INVOKE",
            target="Lnet/minecraft/village/TradeOffers$Factory;create(Lnet/minecraft/entity/Entity;Lnet/minecraft/util/math/random/Random;)Lnet/minecraft/village/TradeOffer;"))
    private TradeOffer drmd$offer(TradeOffer offer) {
        var merchant=(MerchantEntity)(Object)this;
        return offer!=null && merchant.getWorld() instanceof ServerWorld world
                ? WorldInclusion.newOffer(WorldInclusion.policy(world,merchant.getBlockPos()),offer) : offer;
    }
}
