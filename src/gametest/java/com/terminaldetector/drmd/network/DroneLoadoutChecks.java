package com.terminaldetector.drmd.network;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;

public final class DroneLoadoutChecks {
    private DroneLoadoutChecks() {}

    public static void check(TestContext c) {
        var inventory = new SimpleInventory(5);
        var session = new DroneLoadoutSync.Session(new Object(), c.getWorld(), 1, false);
        var empty = new DroneLoadoutSync.Snapshot(session, inventory);
        c.assertTrue(empty.matches(inventory), "repeated empty loadout stays quiet");
        inventory.setStack(4, new ItemStack(Items.IRON_INGOT, 3));
        c.assertTrue(!empty.matches(inventory), "last slot changed");
        var full = new DroneLoadoutSync.Snapshot(session, inventory);
        inventory.setStack(4, inventory.getStack(4).copy());
        c.assertTrue(full.matches(inventory), "identical stack replacement requires no packet");
        inventory.getStack(4).decrement(1);
        c.assertTrue(!full.matches(inventory), "in-place count change requires a packet");
        var reduced = new DroneLoadoutSync.Snapshot(session, inventory);
        inventory.getStack(4).set(DataComponentTypes.CUSTOM_NAME, Text.literal("updated"));
        c.assertTrue(!reduced.matches(inventory), "in-place component change requires a packet");
        var named = new DroneLoadoutSync.Snapshot(session, inventory);
        inventory.clear();
        c.assertTrue(!named.matches(inventory) && empty.matches(inventory), "clearing the last item sends an empty loadout");
    }
}
