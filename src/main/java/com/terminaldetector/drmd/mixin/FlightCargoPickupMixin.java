package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.inventory.FlightCargo;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Unslotted pickup only. Explicit slot transfers and pre-existing overflow keep vanilla semantics. */
@Mixin(PlayerInventory.class)
public abstract class FlightCargoPickupMixin {
    @Shadow @Final public PlayerEntity player;

    @Inject(method="insertStack(Lnet/minecraft/item/ItemStack;)Z", at=@At("RETURN"), cancellable=true)
    private void drmd$overflow(ItemStack remaining, CallbackInfoReturnable<Boolean> ci) {
        if (remaining.isEmpty() || !(player instanceof ServerPlayerEntity pilot) || pilot.isCreative()
                || !DescentPlayerData.get(pilot).isEnabled() || FlightCargo.pages(pilot) == 0) return;
        int before = remaining.getCount();
        FlightCargo.insert(pilot, remaining);
        if (remaining.getCount() < before) ci.setReturnValue(true);
    }
}
