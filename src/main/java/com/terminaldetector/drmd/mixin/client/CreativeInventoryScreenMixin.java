package com.terminaldetector.drmd.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.client.screen.UnifiedInventoryScreen;
import com.terminaldetector.drmd.inventory.DroneSlot;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep the catalogue, hotbar, trash and loader tab pagination under vanilla ownership. */
@Mixin(CreativeInventoryScreen.class)
public abstract class CreativeInventoryScreenMixin extends HandledScreen<ScreenHandler> {
    protected CreativeInventoryScreenMixin(ScreenHandler handler, PlayerInventory inventory, Text title) {
        super(handler, inventory, title);
    }

    @Inject(method="init()V", at=@At("TAIL"))
    private void drmd$equipmentButton(CallbackInfo ci) {
        if (client == null || client.player == null || client.player.currentScreenHandler != handler) return;
        // The bottom creative tabs project 28 pixels beyond the panel. Keep the top page controls clear.
        int top = y + backgroundHeight + 30;
        int left = x + (backgroundWidth - 68) / 2;
        if (top + 16 > height) {
            left = 2;
            top = 2;
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Ungravity"), button -> {
            // Creative stacks on the cursor have not yet been committed to a real slot.
            if (handler.getCursorStack().isEmpty()) UnifiedInventoryScreen.open();
        }).dimensions(left, top, 68, 16).build());
    }

    @Inject(method="setSelectedTab", at=@At("TAIL"))
    private void drmd$hideEquipmentWrappers(ItemGroup tab, CallbackInfo ci) {
        if (tab.getType() != ItemGroup.Type.INVENTORY || client == null || client.player == null) return;
        var playerSlots = client.player.playerScreenHandler.slots;
        // The creative wrapper's vanilla index is the source menu index. Forge's
        // getSlotIndex() instead delegates to the underlying inventory index.
        // Never edit playerSlots or the creative screen's saved catalogue list.
        for (int i = handler.slots.size() - 1; i >= 0; --i) {
            var wrapper = handler.slots.get(i);
            int index = wrapper.getIndex();
            if (index >= 0 && index < playerSlots.size() && playerSlots.get(index) instanceof DroneSlot slot
                    && wrapper.inventory == slot.inventory) handler.slots.remove(i);
        }
    }

    // Shift-clicking the trash enumerates playerScreenHandler.getStacks(), independently
    // of the visible wrappers. No CreativeAction packet may clear a drone socket.
    @WrapOperation(method="onMouseClick(Lnet/minecraft/screen/slot/Slot;IILnet/minecraft/screen/slot/SlotActionType;)V",
            at=@At(value="INVOKE", ordinal=0,
                    target="Lnet/minecraft/client/network/ClientPlayerInteractionManager;clickCreativeStack(Lnet/minecraft/item/ItemStack;I)V"))
    private void drmd$keepEquipmentOnTrash(ClientPlayerInteractionManager manager, ItemStack stack, int index,
                                            Operation<Void> original) {
        if (client != null && client.player != null) {
            var slots = client.player.playerScreenHandler.slots;
            if (index >= 0 && index < slots.size() && slots.get(index) instanceof DroneSlot) return;
        }
        original.call(manager, stack, index);
    }
}
