package com.terminaldetector.drmd.inventory;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.network.ModNetworking;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventories;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.collection.DefaultedList;

/** Permanent pilot upgrades. Only the tier travels with equipment sync. Vanilla menus sync one page. */
public final class FlightCargo {
    public static final int SLOTS = 54;
    private final SimpleInventory[] sections = new SimpleInventory[2];
    private int tier = 1;

    private static FlightCargo of(PlayerEntity p) { return DescentPlayerData.get(p).cargo; }
    public static int tier(PlayerEntity p) { return of(p).tier; }
    public static int pages(PlayerEntity p) { return tier(p) - 1; }

    public static void mirrorTier(PlayerEntity p, int value) {
        if (p.getWorld().isClient) of(p).tier = Math.clamp(value, 1, 3);
    }

    public static boolean upgrade(ServerPlayerEntity p, int next) {
        var hold = of(p);
        if (!p.isAlive() || p.isSpectator() || next > 3 || next != hold.tier + 1) return false;
        hold.sections[next - 2] = new SimpleInventory(SLOTS);
        hold.tier = next;
        if (p.networkHandler != null) ModNetworking.syncPlayer(p, DescentPlayerData.get(p));
        return true;
    }

    public static SimpleInventory page(PlayerEntity p, int index) {
        if (p.getWorld().isClient || index < 0 || index >= pages(p)) throw new IllegalArgumentException("Locked cargo page");
        return of(p).sections[index];
    }

    public static void open(ServerPlayerEntity p, int index) {
        if (!p.isAlive() || p.isSpectator() || index < 0 || index >= pages(p)
                || p.currentScreenHandler != p.playerScreenHandler || !p.currentScreenHandler.getCursorStack().isEmpty()) return;
        var inventory = page(p,index);
        DroneLoadout.setMenuOpen(p, false);
        p.openHandledScreen(new SimpleNamedScreenHandlerFactory(
                (id, playerInventory, owner) -> GenericContainerScreenHandler.createGeneric9x6(id, playerInventory, inventory),
                Text.translatable("drmd.cargo.open", index + 1)));
    }

    /** Mutate only the accepted part. Fill matching stacks across both pages before opening another slot. */
    public static void insert(PlayerEntity p, ItemStack incoming) {
        if (incoming.isEmpty() || p.getWorld().isClient || !p.isAlive() || p.isSpectator()) return;
        var hold = of(p);
        for (int pass = 0; pass < 2; pass++) {
            for (int page = 0; page < hold.tier - 1; page++) {
                var inv = hold.sections[page];
                for (int i = 0; i < SLOTS; i++) {
                    var stack = inv.getStack(i);
                    if (stack.isEmpty() != (pass == 1)) continue;
                    if (!stack.isEmpty() && !ItemStack.areItemsAndComponentsEqual(stack, incoming)) continue;
                    int count = Math.min(incoming.getCount(), inv.getMaxCount(incoming) - stack.getCount());
                    if (count <= 0) continue;
                    if (stack.isEmpty()) inv.setStack(i, incoming.split(count));
                    else {
                        stack.increment(count);
                        incoming.decrement(count);
                        inv.markDirty();
                    }
                    if (incoming.isEmpty()) return;
                }
            }
        }
    }

    public void dropContents(PlayerEntity p) {
        for (int page = 0; page < tier - 1; page++) {
            var inv = sections[page];
            for (int i = 0; i < SLOTS; i++) {
                var stack = inv.removeStack(i);
                if (!stack.isEmpty()) p.dropItem(stack, true, false);
            }
        }
    }

    public NbtCompound save(PlayerEntity p) {
        var tag = new NbtCompound();
        tag.putInt("Tier", tier);
        for (int page = 0; page < tier - 1; page++) {
            var list = DefaultedList.ofSize(SLOTS, ItemStack.EMPTY);
            for (int i = 0; i < SLOTS; i++) list.set(i, sections[page].getStack(i));
            tag.put("Page" + page, Inventories.writeNbt(new NbtCompound(), list, p.getRegistryManager()));
        }
        return tag;
    }

    public void load(PlayerEntity p, NbtCompound tag) {
        tier = Math.clamp(tag.getInt("Tier"), 1, 3);
        for (int page = 0; page < sections.length; page++) {
            sections[page] = null;
            if (page >= tier - 1) continue;
            var list = DefaultedList.ofSize(SLOTS, ItemStack.EMPTY);
            Inventories.readNbt(tag.getCompound("Page" + page), list, p.getRegistryManager());
            sections[page] = new SimpleInventory(SLOTS);
            for (int i = 0; i < SLOTS; i++) sections[page].setStack(i, list.get(i));
        }
    }
}
