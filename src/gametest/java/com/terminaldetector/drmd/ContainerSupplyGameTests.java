package com.terminaldetector.drmd;

import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.level.WorldGenerationProfile;
import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

@GameTestPrefix("drmd.containersupplygametests")
public class ContainerSupplyGameTests {
    @GameTest(templateName = EMPTY_STRUCTURE)
    public void freshChestUsesItsPresetAndKeepsContentsOnSecondOpen(TestContext ctx) {
        var world = ctx.getWorld();
        var pos = ctx.getAbsolutePos(new BlockPos(2, 2, 2));
        world.setBlockState(pos, Blocks.CHEST.getDefaultState(), 2);
        var chest = (ChestBlockEntity)world.getBlockEntity(pos);
        var table = RegistryKey.of(RegistryKeys.LOOT_TABLE, Identifier.of("ung_chest_probe", "known_supplies"));
        chest.setLootTable(table, 417L);
        var player = ctx.createMockCreativeServerPlayerInWorld();
        try {
            var first = chest.createMenu(1, player.getInventory(), player);
            ctx.assertTrue(first != null && chest.getLootTable() == null, "opening a real chest consumes its pending table");
            var quantities = new HashMap<Item, Integer>();
            var slots = new ArrayList<ItemStack>();
            for (int i = 0; i < chest.size(); i++) {
                var stack = chest.getStack(i);
                slots.add(stack.copy());
                if (stack.isEmpty()) continue;
                ctx.assertTrue(stack.getCount() <= stack.getMaxCount(), "each rolled stack respects its final item's limit");
                quantities.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
            Map<Item,Integer> expected = WorldGenerationProfile.usesUngravityContent(world)
                    ? Map.of(Items.REDSTONE, 13, ModItems.ENERGY_CELL, 2, ModItems.ENERGY_ORB_PICKUP, 29, ModItems.SHIELD_ORB, 21)
                    : Map.of(Items.REDSTONE, 13, Items.ENCHANTED_BOOK, 2, Items.EXPERIENCE_BOTTLE, 29, Items.ENCHANTED_GOLDEN_APPLE, 21);
            ctx.assertTrue(quantities.equals(expected), "fresh chest quantities match the world preset: " + quantities);
            first.onClosed(player);

            var second = chest.createMenu(2, player.getInventory(), player);
            ctx.assertTrue(second != null && chest.getLootTable() == null, "reopening the same chest retains its inventory");
            for (int i = 0; i < slots.size(); i++)
                ctx.assertTrue(ItemStack.areEqual(slots.get(i), chest.getStack(i)), "slot " + i + " stayed identical after reopening");
            second.onClosed(player);
            ctx.complete();
        } finally {
            player.discard();
        }
    }
}
