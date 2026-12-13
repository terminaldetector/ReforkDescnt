package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.inventory.DroneSlot;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryListener;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CreativeInventoryListener.class)
public abstract class CreativeInventoryListenerMixin {
    /** Server-owned equipment updates must not echo back as creative stack creation. */
    @Inject(method="onSlotUpdate", at=@At("HEAD"), cancellable=true)
    private void drmd$skipEquipment(ScreenHandler handler, int index, ItemStack stack, CallbackInfo ci) {
        if (index >= 0 && index < handler.slots.size() && handler.getSlot(index) instanceof DroneSlot) ci.cancel();
    }
}
