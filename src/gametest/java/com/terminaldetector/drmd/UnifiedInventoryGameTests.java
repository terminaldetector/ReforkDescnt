package com.terminaldetector.drmd;

import com.terminaldetector.drmd.inventory.DroneLoadout;
import com.terminaldetector.drmd.weapon.items.ModItems;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.world.GameMode;
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class UnifiedInventoryGameTests {
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "unified-inventory")
    public void playerCraftArmorOffhandAndDroneLoadoutRoundTrip(TestContext c) {
        var owner = c.createMockCreativeServerPlayerInWorld();
        try {
            owner.changeGameMode(GameMode.SURVIVAL);
            var menu = owner.playerScreenHandler;
            var bag = owner.getInventory();
            var loadout = DroneLoadout.of(owner);
            bag.clear();
            loadout.clear();
            c.assertTrue(owner.interactionManager.getGameMode() == GameMode.SURVIVAL
                    && owner.currentScreenHandler == menu && !owner.hasVehicle(), "live Survival player menu");
            checkLayout(c, owner, menu);

            // Validate mapping of every socket independently, even when backed by a forwarding inventory.
            for (int i = 0; i < 5; i++) {
                var value = new ItemStack(i < 4 ? ModItems.LASER : ModItems.ACCELERATOR_MODULE_GREEN);
                value.set(DataComponentTypes.CUSTOM_NAME, Text.literal("socket " + i));
                loadout.setStack(i, value);
            }
            for (int i = 0; i < 5; i++) {
                var slot = menu.getSlot(46 + i);
                c.assertTrue(ItemStack.areEqual(slot.getStack(), loadout.getStack(i)), "reads socket " + i);
                slot.setStack(ItemStack.EMPTY);
                c.assertTrue(loadout.getStack(i).isEmpty(), "writes socket " + i);
            }
            c.assertTrue(loadout.isEmpty() && bag.isEmpty(), "no starter copies");

            // The vanilla shield socket must not be used as the drone's right-hand slot.
            var shield = new ItemStack(Items.SHIELD);
            shield.setDamage(7);
            var offhand = shield.copy();
            bag.setStack(9, shield);
            shift(c, owner, menu, 9);
            checkShield(c, owner, menu, offhand);

            bag.setStack(10, new ItemStack(Items.IRON_HELMET));
            shift(c, owner, menu, 10);
            c.assertTrue(!menu.getSlot(10).hasStack() && menu.getSlot(5).getStack().isOf(Items.IRON_HELMET)
                    && owner.getEquippedStack(EquipmentSlot.HEAD).isOf(Items.IRON_HELMET), "helmet equipped");
            shift(c, owner, menu, 5);
            c.assertTrue(!menu.getSlot(5).hasStack() && count(menu, 9, 45, Items.IRON_HELMET) == 1,
                    "one helmet returned to the backpack");

            bag.setStack(11, new ItemStack(Items.COBBLESTONE, 17));
            shift(c, owner, menu, 11);
            c.assertTrue(!menu.getSlot(11).hasStack() && count(menu, 36, 45, Items.COBBLESTONE) == 17,
                    "ordinary stack goes to the hotbar");
            shift(c, owner, menu, 36);
            c.assertTrue(count(menu, 9, 36, Items.COBBLESTONE) == 17 && !menu.getSlot(36).hasStack()
                    && loadout.isEmpty(), "ordinary stack returns to backpack without entering a socket");

            var accelerator = ModItems.ACCELERATOR_MODULE_GREEN;
            var module = new ItemStack(accelerator);
            module.set(DataComponentTypes.CUSTOM_NAME, Text.literal("flight module"));
            var expected = module.copy();
            bag.setStack(12, module);
            shift(c, owner, menu, 12);
            c.assertTrue(!menu.getSlot(12).hasStack() && bag.count(accelerator) == 0
                    && ItemStack.areEqual(menu.getSlot(50).getStack(), expected)
                    && ItemStack.areEqual(loadout.getStack(4), expected)
                    && count(menu, 0, 51, accelerator) == 1,
                    "accelerator wins over the empty utility socket and moves once");

            // Exercise the recipe lookup and the vanilla crafting-result slot while the module is fitted.
            bag.setStack(13, new ItemStack(Items.OAK_LOG));
            menu.onSlotClick(13, 0, SlotActionType.PICKUP, owner);
            menu.onSlotClick(1, 0, SlotActionType.PICKUP, owner);
            c.assertTrue(menu.getCursorStack().isEmpty() && menu.getSlot(1).getStack().isOf(Items.OAK_LOG)
                    && ItemStack.areEqual(menu.getSlot(0).getStack(), new ItemStack(Items.OAK_PLANKS, 4)),
                    "vanilla 2x2 grid produces four planks");
            shift(c, owner, menu, 0);
            c.assertTrue(!menu.getSlot(0).hasStack() && menu.getCraftingInput().isEmpty()
                    && count(menu, 0, 51, Items.OAK_LOG) == 0 && count(menu, 9, 45, Items.OAK_PLANKS) == 4,
                    "crafting consumes one log and gives exactly four planks");
            checkShield(c, owner, menu, offhand);

            menu.onClosed(owner);
            var reopened = new PlayerScreenHandler(bag, true, owner);
            owner.currentScreenHandler = reopened;
            checkLayout(c, owner, reopened);
            checkShield(c, owner, reopened, offhand);
            c.assertTrue(ItemStack.areEqual(reopened.getSlot(50).getStack(), expected)
                    && count(reopened, 0, 51, accelerator) == 1, "same module on a fresh player menu");
            shift(c, owner, reopened, 50);
            c.assertTrue(loadout.isEmpty() && !reopened.getSlot(50).hasStack() && !menu.getSlot(50).hasStack()
                    && count(reopened, 9, 45, accelerator) == 1 && bag.count(accelerator) == 1,
                    "unequip clears both views and returns exactly one module");
            c.assertTrue(bag.count(Items.IRON_HELMET) == 1 && bag.count(Items.COBBLESTONE) == 17
                    && bag.count(Items.OAK_PLANKS) == 4 && bag.count(Items.OAK_LOG) == 0,
                    "all vanilla inventory totals conserved");
            checkShield(c, owner, reopened, offhand);
            reopened.onClosed(owner);
            System.out.println("UNIFIED_INVENTORY_PASS slots=51 armor=true hotbar=true craft=4 offhand=true module=1");
        } finally {
            owner.currentScreenHandler = owner.playerScreenHandler;
            owner.discard();
        }
        c.complete();
    }

    private static void shift(TestContext c, ServerPlayerEntity owner, PlayerScreenHandler menu, int slot) {
        menu.onSlotClick(slot, 0, SlotActionType.QUICK_MOVE, owner);
        c.assertTrue(menu.getCursorStack().isEmpty(), "empty cursor after shift-click " + slot);
    }

    private static int count(PlayerScreenHandler menu, int start, int end, Item item) {
        int count = 0;
        for (int slot = start; slot < end; slot++) {
            var stack = menu.getSlot(slot).getStack();
            if (stack.isOf(item)) count += stack.getCount();
        }
        return count;
    }

    private static void checkShield(TestContext c, ServerPlayerEntity owner, PlayerScreenHandler menu, ItemStack expected) {
        c.assertTrue(ItemStack.areEqual(owner.getOffHandStack(), expected)
                && ItemStack.areEqual(menu.getSlot(45).getStack(), expected)
                && count(menu, 0, 51, Items.SHIELD) == 1, "offhand remains a single shield with preserved damage");
    }

    private static void checkLayout(TestContext c, ServerPlayerEntity owner, PlayerScreenHandler menu) {
        c.assertTrue(menu.slots.size() == 51 && menu.getCraftingResultSlotIndex() == 0
                && menu.getCraftingWidth() == 2 && menu.getCraftingHeight() == 2, "46 vanilla + 5 drone slots");
        for (int i = 1; i < 5; i++) {
            var slot = menu.getSlot(i);
            c.assertTrue(slot.inventory == menu.getCraftingInput() && slot.getIndex() == i - 1, "craft grid " + i);
        }
        for (int i = 5; i <= 45; i++) {
            int index = i < 9 ? 44 - i : i < 36 ? i : i < 45 ? i - 36 : 40;
            var slot = menu.getSlot(i);
            c.assertTrue(slot.inventory == owner.getInventory() && slot.getIndex() == index,
                    "vanilla slot " + i + " should map to " + index);
        }
    }
}
