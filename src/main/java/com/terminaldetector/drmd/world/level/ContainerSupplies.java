package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.weapon.items.ModItems;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

/** Substitutions when a container first rolls loot in an Ungravity world. */
public final class ContainerSupplies {
    private ContainerSupplies() {}

    public static ItemStack fromRoll(ItemStack roll) {
        if (roll.isOf(Items.ENCHANTED_BOOK)) return new ItemStack(ModItems.ENERGY_CELL, roll.getCount());
        if (roll.isOf(Items.EXPERIENCE_BOTTLE)) return new ItemStack(ModItems.ENERGY_ORB_PICKUP, roll.getCount());
        if (roll.isOf(Items.ENCHANTED_GOLDEN_APPLE)) return new ItemStack(ModItems.SHIELD_ORB, roll.getCount());
        return roll;
    }
}
