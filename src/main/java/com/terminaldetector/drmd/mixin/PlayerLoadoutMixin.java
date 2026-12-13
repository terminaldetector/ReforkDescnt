package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.flight.AcceleratorModuleItem;
import com.terminaldetector.drmd.inventory.DroneArsenal;
import com.terminaldetector.drmd.inventory.DroneSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.recipe.CraftingRecipe;
import net.minecraft.recipe.input.CraftingRecipeInput;
import net.minecraft.screen.AbstractRecipeScreenHandler;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerScreenHandler.class)
public abstract class PlayerLoadoutMixin extends AbstractRecipeScreenHandler<CraftingRecipeInput, CraftingRecipe> {
    @Unique private int drmd$first;
    protected PlayerLoadoutMixin(ScreenHandlerType<?> type,int id){super(type,id);}

    @Inject(method="<init>", at=@At("RETURN"))
    private void drmd$appendEquipment(PlayerInventory inventory, boolean local, PlayerEntity owner, CallbackInfo ci) {
        drmd$first=slots.size();
        var equipment=DroneSlot.view(owner);
        var flags=addProperty(DroneSlot.status(owner));
        for(int i=0;i<DroneSlot.COUNT;i++) addSlot(new DroneSlot(owner,equipment,i,flags));
    }

    @Inject(method="quickMove",at=@At("HEAD"),cancellable=true)
    private void drmd$transferEquipment(PlayerEntity player,int index,CallbackInfoReturnable<ItemStack> ci) {
        if (index<9 || index>=slots.size()) return;
        var source=slots.get(index);
        boolean fromHull=source instanceof DroneSlot;
        if (!fromHull && (index>=45 || player.currentScreenHandler!=(Object)this)) return;
        var stack=source.getStack();
        if (stack.isEmpty() || !source.canTakeItems(player)) {
            if(fromHull) ci.setReturnValue(ItemStack.EMPTY);
            return;
        }
        var original=stack.copy();
        boolean moved=false;
        if (fromHull) {
            moved=insertItem(stack,9,45,false);
        } else if (stack.getItem() instanceof AcceleratorModuleItem || DroneArsenal.supported(stack)) {
            int start=stack.getItem() instanceof AcceleratorModuleItem?4:0;
            for(int i=start;i<(start==4?5:4);i++){
                var target=slots.get(drmd$first+i);
                if(target.hasStack() || !target.canInsert(stack))continue;
                target.setStack(stack.split(1));
                moved=true;
                break;
            }
        }
        if(!moved){
            if(fromHull)ci.setReturnValue(ItemStack.EMPTY);
            return;
        }
        if(stack.isEmpty())source.setStack(ItemStack.EMPTY);
        else source.markDirty();
        source.onTakeItem(player,stack);
        ci.setReturnValue(original);
    }
}
