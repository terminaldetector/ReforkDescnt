package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.forge.registry.ForgeRegistries;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.babel.BabelPanel;
import net.minecraft.state.property.Properties;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.MapColor;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

/**
 * Map entities from d6_entities.fgd — placeable blocks with BE logic.
 */
public final class ModBlocks {
	public static final Block CHECKPOINT = register("checkpoint",
			new CheckpointBlock(AbstractBlock.Settings.copy(Blocks.BEACON).mapColor(MapColor.EMERALD_GREEN)));
	public static final Block DOCK = register("dock",
			new DockBlock(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).mapColor(MapColor.DIAMOND_BLUE)));
	public static final Block COMBAT_ZONE = register("combat_zone",
			new MarkerBlock(AbstractBlock.Settings.copy(Blocks.GLASS).nonOpaque().mapColor(MapColor.RED)));
	// Glass rather than Blocks.LIGHT, with the glow set as a constant.
	//
	// Settings.copy carries the source block's luminance *function* across, and LIGHT's reads
	// state.get(LEVEL_15). AbstractBlockState applies that function while the state manager is still
	// being built, so a MarkerBlock — which has no level property — threw before it was ever
	// registered, taking the whole mod's init down with it. LIGHT is also the wrong donor otherwise:
	// it is unbreakable, drops nothing and is replaceable, none of which suits a marker you place.
	public static final Block NAV_NODE = register("nav_node",
			new MarkerBlock(AbstractBlock.Settings.copy(Blocks.GLASS).nonOpaque()
					.mapColor(MapColor.YELLOW).luminance(state -> 15)));
	public static final Block OBJECTIVE = register("objective",
			new MarkerBlock(AbstractBlock.Settings.copy(Blocks.GOLD_BLOCK).mapColor(MapColor.GOLD)));

	public static final Block BABEL_TERMINAL=register("babel_terminal",new BabelPanel(
            AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).luminance(s->6)));
    public static final Block BABEL_LIFT=register("babel_lift",new BabelPanel(
            AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).luminance(s->4)));
    public static final Block BABEL_RELAY=register("babel_relay",new BabelPanel.Relay(
            AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).luminance(s->s.get(Properties.POWERED)?11:2)));

    public static final Block SUBSPACE_ENERGY=register("subspace_energy",
            new com.terminaldetector.drmd.world.subspace.SubspaceNode(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).luminance(s->14)));
    public static final Block SUBSPACE_VAULT=register("subspace_vault",
            new com.terminaldetector.drmd.world.subspace.SubspaceNode(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).luminance(s->10)));

    private ModBlocks() {}

	private static Block register(String id, Block block) {
		Identifier ident = Identifier.of(DescentMod.MOD_ID, id);
		ForgeRegistries.register(Registries.BLOCK, ident, block);
		ForgeRegistries.register(Registries.ITEM, ident, new BlockItem(block, new Item.Settings()));
		return block;
	}

	public static void register() {
		DescentMod.LOGGER.info("Registered DRMD map blocks");
	}
}
