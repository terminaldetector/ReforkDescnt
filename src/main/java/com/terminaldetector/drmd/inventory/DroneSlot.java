package com.terminaldetector.drmd.inventory;

import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.entity.SupporterService;
import com.terminaldetector.drmd.flight.AcceleratorModuleItem;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.screen.Property;
import net.minecraft.screen.slot.Slot;
import net.minecraft.server.network.ServerPlayerEntity;

/** Appended after vanilla's offhand. The server always writes through to the current hull. */
public final class DroneSlot extends Slot {
    public static final int COUNT = 7;
    // Keep the original indices for the two left mounts, chin, roof and propulsion.
    // The matching mounts on the right are independent slots appended to the end.
    private static final int[] X = {185, 185, 239, 239, 185, 293, 293};
    private static final int[] Y = {34, 13, 57, -16, -16, 34, 13};
    private final PlayerEntity owner;
    private final Property support;

    public DroneSlot(PlayerEntity owner, Inventory inventory, int bank, Property support) {
        super(inventory, bank, X[bank], Y[bank]);
        this.owner = owner;
        this.support = support;
    }

    public static int first(PlayerScreenHandler menu) {
        for (int i=46; i<menu.slots.size(); ++i) if (menu.getSlot(i) instanceof DroneSlot) return i;
        return -1;
    }
    public int supporterFlags() { return support.get(); }
    @Override public boolean canBeHighlighted() { return false; }
    @Override public int getMaxItemCount() { return 1; }
    @Override public boolean canTakeItems(PlayerEntity player) {
        return player == owner && player.currentScreenHandler == player.playerScreenHandler
                && (player.getWorld().isClient || DroneLoadout.menuOpen(player)) && inventory.canPlayerUse(player);
    }
    @Override public boolean canInsert(ItemStack stack) {
        if (!canTakeItems(owner)) return false;
        if (getIndex()==4) return stack.getItem() instanceof AcceleratorModuleItem;
        if (getIndex()>=5 && owner.getVehicle() instanceof PyroShipEntity ship && !ship.isSolGlider()) return false;
        return FlightRack.accepts(inventory,getIndex(),stack);
    }

    public static Property status(PlayerEntity owner) {
        if (!(owner instanceof ServerPlayerEntity player)) return Property.create();
        return new Property() {
            @Override public int get() { return SupporterService.flags(player); }
            @Override public void set(int value) { }
        };
    }

    public static Inventory view(PlayerEntity player) {
        // Client prediction is an ordinary synchronized container mirror, never a write
        // into a client-side ship while mount packets are still arriving.
        if (player.getWorld().isClient) return new SimpleInventory(COUNT);
        return new Inventory() {
            private Inventory current() { return DroneLoadout.of(player); }
            public int size(){return COUNT;}
            public boolean isEmpty(){return !DroneLoadout.pilotValid(player) || current().isEmpty();}
            public ItemStack getStack(int i){return DroneLoadout.pilotValid(player)?current().getStack(i):ItemStack.EMPTY;}
            public void setStack(int i,ItemStack stack){if(canPlayerUse(player))current().setStack(i,stack);}
            public ItemStack removeStack(int i,int n){return canPlayerUse(player)?current().removeStack(i,n):ItemStack.EMPTY;}
            public ItemStack removeStack(int i){return canPlayerUse(player)?current().removeStack(i):ItemStack.EMPTY;}
            public void markDirty(){if(canPlayerUse(player))current().markDirty();}
            public boolean canPlayerUse(PlayerEntity p){return p==player && DroneLoadout.menuOpen(p) && current().canPlayerUse(p);}
            public void clear(){if(canPlayerUse(player))current().clear();}
        };
    }
}
