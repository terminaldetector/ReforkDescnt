package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.weapon.items.ModItems;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.Item;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.util.Identifier;

/** Substitutions when a container first rolls loot in an Ungravity world. */
public final class ContainerSupplies {
    private ContainerSupplies() {}
    private static TagKey<Item> group(String path) {
        return TagKey.of(RegistryKeys.ITEM,Identifier.of("drmd","inclusion/adapt/"+path));
    }
    private static final TagKey<Item> ENERGY=group("cell"), ORB=group("orb"), SHIELD=group("shield");

    public static ItemStack fromRoll(ItemStack roll) {
        if (roll.isOf(Items.ENCHANTED_BOOK) || roll.isIn(ENERGY)) return new ItemStack(ModItems.ENERGY_CELL, roll.getCount());
        if (roll.isOf(Items.EXPERIENCE_BOTTLE) || roll.isIn(ORB)) return new ItemStack(ModItems.ENERGY_ORB_PICKUP, roll.getCount());
        if (roll.isOf(Items.ENCHANTED_GOLDEN_APPLE) || roll.isIn(SHIELD)) return new ItemStack(ModItems.SHIELD_ORB, roll.getCount());
        return roll;
    }
}
