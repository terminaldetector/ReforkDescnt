package com.terminaldetector.drmd;

import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.weapon.items.DescentWeaponItem;
import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.input.CraftingRecipeInput;
import net.minecraft.registry.Registries;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.TranslatableTextContent;
import net.minecraft.util.Identifier;
import java.nio.file.Files;
import java.util.List;

/** Enumerate the real registry, including retired saved IDs, rather than guessing IDs from JSON. */
@GameTestPrefix("drmd.itemresourcegametests")
public final class ItemResourceGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE)
    public void blockBodyGuideAndControlCoreCanBeCrafted(TestContext context) {
        var world = context.getWorld();
        var recipes = world.getRecipeManager();
        var guideInput = CraftingRecipeInput.create(2, 1, List.of(Items.BOOK.getDefaultStack(), Items.REDSTONE.getDefaultStack()));
        var guide = recipes.getFirstMatch(RecipeType.CRAFTING, guideInput, world).orElseThrow();
        context.assertTrue(guide.id().equals(Identifier.of("drmd", "blockbody_guide")), "ordinary book and redstone select the guide recipe");
        var result = guide.value().craft(guideInput, world.getRegistryManager());
        var saved = ItemStack.fromNbt(world.getRegistryManager(), result.encode(world.getRegistryManager())).orElseThrow();
        context.assertTrue(saved.isOf(Items.WRITTEN_BOOK), "vanilla book item opens with the standard use action");
        var content = saved.get(DataComponentTypes.WRITTEN_BOOK_CONTENT);
        context.assertTrue(content != null && content.resolved() && content.pages().size() == 26, "all guide pages survive crafting and save/load");
        for (var page : content.pages()) {
            context.assertTrue(page.raw().getContent() instanceof TranslatableTextContent translation
                    && translation.getKey().startsWith("book.drmd.blockbody."), "the reader's client translates the page");
        }

        var gripInput = CraftingRecipeInput.create(3, 3, List.of(
                Items.COPPER_INGOT.getDefaultStack(), ItemStack.EMPTY, Items.COPPER_INGOT.getDefaultStack(),
                Items.IRON_INGOT.getDefaultStack(), Items.ENDER_PEARL.getDefaultStack(), Items.IRON_INGOT.getDefaultStack(),
                ItemStack.EMPTY, Items.REDSTONE.getDefaultStack(), ItemStack.EMPTY));
        var grip = recipes.getFirstMatch(RecipeType.CRAFTING, gripInput, world).orElseThrow();
        context.assertTrue(grip.id().equals(Identifier.of("drmd", "physics_grip"))
                && grip.value().craft(gripInput, world.getRegistryManager()).isOf(ModWorldBlocks.PHYSICS_GRIP),
                "the printed recipe must craft the grip");
        System.out.println("HYRENDER_GUIDE_PASS pages=" + content.pages().size() + " grip=true");

        var alloy = Registries.ITEM.get(Identifier.of("drmd", "alloy_plate"));
        var energy = Registries.ITEM.get(Identifier.of("drmd", "energy_cell"));
        var coreInput = CraftingRecipeInput.create(3, 3, List.of(
                alloy.getDefaultStack(), Items.REDSTONE.getDefaultStack(), alloy.getDefaultStack(),
                Items.REDSTONE.getDefaultStack(), energy.getDefaultStack(), Items.REDSTONE.getDefaultStack(),
                alloy.getDefaultStack(), Items.REDSTONE.getDefaultStack(), alloy.getDefaultStack()));
        var core = recipes.getFirstMatch(RecipeType.CRAFTING, coreInput, world).orElseThrow();
        context.assertTrue(core.id().equals(Identifier.of("drmd", "ship_control_core"))
                && core.value().craft(coreInput, world.getRegistryManager()).isOf(ModWorldBlocks.SHIP_CONTROL_CORE.asItem()),
                "the printed pattern crafts the block that controls the test ship");
        context.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE)
    public void everyRegisteredDrmdItemHasAnActualModelResource(TestContext context) throws Exception {
        var table=new StringBuilder("item_id\timplementation\tweapon_def\tmodel\trender_check\n");int count=0;
        for(var id:Registries.ITEM.getIds().stream().sorted().toList())if(id.getNamespace().equals("drmd")) {
            var item=Registries.ITEM.get(id);String model="assets/drmd/models/item/"+id.getPath()+".json";
            try(var resource=ItemResourceGameTests.class.getClassLoader().getResourceAsStream(model)) {
                context.assertTrue(resource!=null,"registered item is missing its real model resource: "+id);
                var json=com.google.gson.JsonParser.parseString(new String(resource.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
                context.assertTrue(json.isJsonObject(),"model loader JSON must be an object: "+id);
            }
            table.append(id).append('\t').append(item.getClass().getName()).append('\t')
                .append(item instanceof DescentWeaponItem weapon?weapon.getDef().id:"").append('\t').append(model).append("\tNOT RUN: native model binding only\n");count++;
        }
        context.assertTrue(count>0,"empty runtime registry is not an asset pass");
        Files.writeString(com.terminaldetector.drmd.forge.loader.PlatformLoader.getInstance().getGameDir().resolve("item-resource-inventory.tsv"),table);
        context.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE)
    public void markedEquipmentAndRetiredWeaponIdsRoundTripThroughTheSavedStackCodec(TestContext context) {
        var registries = context.getWorld().getRegistryManager();
        // Audit.4 inventory entries and the separately documented legacy weapon identities.
        for (String path : List.of("plasma_granite", "enclave_herald", "drill_rig", "tunnel_drill_rig", "gravity_scanner", "cyclic_laser_kit",
                "weapon_d6_heavy", "weapon_d6_railmk2", "weapon_d6_reactor", "weapon_d6_telefrag", "weapon_d6_whiplash")) {
            var id = Identifier.of("drmd", path);
            var saved = new NbtCompound();
            saved.putString("id", id.toString());
            saved.putInt("count", 1);
            var stack = ItemStack.fromNbt(registries, saved).orElse(ItemStack.EMPTY);
            context.assertTrue(!stack.isEmpty() && Registries.ITEM.getId(stack.getItem()).equals(id), "saved identity resolves to the exact registered item " + id);
            var encoded = stack.encode(registries);
            context.assertTrue(encoded instanceof NbtCompound tag && tag.getString("id").equals(id.toString()), "ordinary save preserves the same registry ID " + id);
        }
        context.complete();
    }
}
