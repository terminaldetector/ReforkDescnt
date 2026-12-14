package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.forge.registry.ForgeRegistries;

import com.terminaldetector.drmd.world.level.WorldModeAuthority;
import net.minecraft.block.*;
import net.minecraft.registry.*;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;

/** Explicit material identity separates terrain from player-built blocks of the same material. */
public final class OrganicMaterials {
    private static final Map<Block,OrganicBlock> MATERIALS=new HashMap<>();
    private static final Map<Block,RigidTerrainBlock> RIGID=new HashMap<>();
    private static final Set<Block> MASONRY = Set.of(Blocks.STONE, Blocks.GRANITE, Blocks.DIORITE,
            Blocks.ANDESITE, Blocks.DEEPSLATE, Blocks.TUFF, Blocks.CALCITE, Blocks.NETHERRACK,
            Blocks.END_STONE, Blocks.SANDSTONE, Blocks.RED_SANDSTONE, Blocks.TERRACOTTA, Blocks.BASALT, Blocks.SMOOTH_BASALT, Blocks.BLACKSTONE,
            Blocks.WHITE_TERRACOTTA, Blocks.ORANGE_TERRACOTTA, Blocks.YELLOW_TERRACOTTA, Blocks.RED_TERRACOTTA, Blocks.BROWN_TERRACOTTA, Blocks.LIGHT_GRAY_TERRACOTTA);
    private OrganicMaterials() {}
    public static void register() {
        for(Block source:new Block[]{Blocks.STONE,Blocks.GRANITE,Blocks.DIORITE,Blocks.ANDESITE,
            Blocks.DEEPSLATE,Blocks.TUFF,Blocks.CALCITE,Blocks.DIRT,Blocks.COARSE_DIRT,Blocks.CLAY,
            Blocks.NETHERRACK,Blocks.END_STONE,Blocks.SANDSTONE,Blocks.RED_SANDSTONE,Blocks.TERRACOTTA,Blocks.BASALT,Blocks.SMOOTH_BASALT,Blocks.BLACKSTONE,
            Blocks.WHITE_TERRACOTTA, Blocks.ORANGE_TERRACOTTA, Blocks.YELLOW_TERRACOTTA, Blocks.RED_TERRACOTTA, Blocks.BROWN_TERRACOTTA, Blocks.LIGHT_GRAY_TERRACOTTA}) {
            var id=Identifier.of("drmd","organic_"+Registries.BLOCK.getId(source).getPath());
            var block=new OrganicBlock(source.getDefaultState(),AbstractBlock.Settings.copy(source).nonOpaque().dynamicBounds());
            ForgeRegistries.register(Registries.BLOCK,id,block);MATERIALS.put(source,block);
            var rigidId=Identifier.of("drmd","rigid_"+Registries.BLOCK.getId(source).getPath());
            var rigid=new RigidTerrainBlock(source.getDefaultState(),AbstractBlock.Settings.copy(source));
            ForgeRegistries.register(Registries.BLOCK,rigidId,rigid);RIGID.put(source,rigid);
        }
    }
    public static BlockState intact(BlockState source) {
        var block=MATERIALS.get(source.getBlock());
        // Non-default properties retain the BE adapter rather than silently losing orientation.
        return block!=null && source.equals(block.source())?block.getDefaultState():null;
    }

    /** Full authored blocks carry the override in the chunk palette, with the original axis when present. */
    public static BlockState rigid(BlockState source) {
        var block=RIGID.get(source.getBlock());
        return block==null ? null : block.fromMaterial(source);
    }

    /** Player placement of inert masonry establishes the authored geometry in the chunk palette. */
    public static BlockState forConstruction(World world, BlockState state) {
        if (state == null || !MASONRY.contains(state.getBlock()) || WorldModeAuthority.isVanilla(world)) return state;
        var authored = rigid(state);
        return authored != null ? authored : state;
    }

    public static BlockState materialSource(BlockState state) {
        if (state.getBlock() instanceof OrganicBlock organic) return organic.source();
        if (state.getBlock() instanceof RigidTerrainBlock rigid) return rigid.material(state);
        return state;
    }
}
