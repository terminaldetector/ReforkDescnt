package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.level.WorldModeAuthority;
import net.minecraft.block.*;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.*;
import net.minecraft.world.BlockView;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.chunk.ProtoChunk;
import java.util.Set;

/** Non-destructive adapter: vanilla states, growth, drops and saves retain their identity. */
public final class NaturalGeometry {
    private NaturalGeometry() {}
    // Bedrock is an immutable structural boundary. Its full cube pins adjacent
    // slopes, including an isolated foundation surrounded by air on five sides.
    private static final Set<Block> GROUND=Set.of(Blocks.STONE,Blocks.GRANITE,Blocks.DIORITE,
        Blocks.ANDESITE,Blocks.DEEPSLATE,Blocks.TUFF,Blocks.CALCITE,Blocks.DIRT,Blocks.GRASS_BLOCK,
        Blocks.COARSE_DIRT,Blocks.ROOTED_DIRT,Blocks.PODZOL,Blocks.MYCELIUM,Blocks.CLAY,
        Blocks.SAND,Blocks.RED_SAND,Blocks.GRAVEL,Blocks.NETHERRACK,Blocks.END_STONE,
        Blocks.BASALT,Blocks.SMOOTH_BASALT,Blocks.BLACKSTONE,
        Blocks.SANDSTONE,Blocks.RED_SANDSTONE,Blocks.MAGMA_BLOCK,
        Blocks.WARPED_NYLIUM,Blocks.CRIMSON_NYLIUM,Blocks.SCULK,
        Blocks.AMETHYST_BLOCK,Blocks.BUDDING_AMETHYST,Blocks.GLOWSTONE,Blocks.SHROOMLIGHT,
        Blocks.TERRACOTTA,Blocks.SNOW_BLOCK,Blocks.MOSS_BLOCK,
        // Explicit block identities work before server tags arrive at model bake.
        Blocks.DRIPSTONE_BLOCK, Blocks.SOUL_SOIL, Blocks.ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE,
        Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE, Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE,
        Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE, Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE,
        Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE, Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE,
        Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE, Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE,
        Blocks.NETHER_QUARTZ_ORE, Blocks.NETHER_GOLD_ORE, Blocks.ANCIENT_DEBRIS,
        Blocks.RAW_COPPER_BLOCK, Blocks.RAW_IRON_BLOCK,
        Blocks.WHITE_TERRACOTTA, Blocks.ORANGE_TERRACOTTA, Blocks.YELLOW_TERRACOTTA,
        Blocks.RED_TERRACOTTA, Blocks.BROWN_TERRACOTTA, Blocks.LIGHT_GRAY_TERRACOTTA);
    /** Tag-independent superset for the Forge model bake. Runtime tags can arrive later. */
    public static boolean modelCandidate(Block block) {
        return GROUND.contains(block) || HybridOwnership.treeType(block.getClass());
    }

    public static boolean modelCandidate(BlockState state) {
        return GROUND.contains(state.getBlock()) || HybridOwnership.treeCandidate(state);
    }

    /** Intact material mask. Fracture/heat overlays are classified from the immutable Data snapshot. */
    public static HybridMaterialPolicy.Mask material(BlockState state) {
        return applies(state) ? HybridMaterialPolicy.Mask.SMOOTH_NATURAL : HybridMaterialPolicy.Mask.HARD_ENGINEERED;
    }
    public static boolean applies(BlockState state) {
        if (GROUND.contains(state.getBlock())) return true;
        if (state.getBlock() instanceof PillarBlock && state.isIn(BlockTags.LOGS)
                || state.getBlock() instanceof LeavesBlock && state.isIn(BlockTags.LEAVES))
            return HybridOwnership.treeCandidate(state);
        return false;
    }
    /**
     * Placement checks during decoration (including SnowAndFreezeFeature) see temporary,
     * incomplete neighbours. Use block-defined support there. CubeGenRegion and
     * CubeScratchChunk inherit these two vanilla classes, even on a generation worker.
     * Never use the thread name to decide whether a live collider is needed.
     */
    public static boolean usesLiveShape(BlockState state, BlockView world) {
        return world != EmptyBlockView.INSTANCE && !(world instanceof ChunkRegion)
                && !(world instanceof ProtoChunk) && applies(state) && !HybridOwnership.virtualAssembly(world)
                && !WorldModeAuthority.isVanilla(world);
    }
    /** Read original log properties; never substitute the material or mutate its palette state. */
    public static HybridMesh.LogAxis logAxis(BlockState state) {
        if (!(state.getBlock() instanceof PillarBlock) || !state.isIn(BlockTags.LOGS)
                || !state.contains(PillarBlock.AXIS) || !HybridOwnership.treeCandidate(state))
            return HybridMesh.LogAxis.NONE;
        return switch(state.get(PillarBlock.AXIS)) {
            case X -> HybridMesh.LogAxis.X;case Y -> HybridMesh.LogAxis.Y;case Z -> HybridMesh.LogAxis.Z;
        };
    }
    /** Restrict the fluid shortcut to known terrain blocks. Trees, waterlogged
     * cuts, moving machinery and third-party occlusion rules keep their providers. */
    public static VoxelShape fluidBoundary(BlockState state, BlockView world, BlockPos pos) {
        if (!GROUND.contains(state.getBlock()) || !usesLiveShape(state,world)) return null;
        return BoundedHybridShape.fluidBoundary(HybridTerrain.collisionSnapshot(world,pos,state));
    }

    public static double pathHeight(BlockState state,BlockView world,BlockPos pos) {
        return BoundedHybridShape.pathHeight(HybridTerrain.collisionSnapshot(world,pos,state));
    }

    public static VoxelShape shape(BlockState state,BlockView world,BlockPos pos) {
        var key=HybridTerrain.collisionSnapshot(world,pos,state);
        return shape(key);
    }
    public static VoxelShape shape(HybridMesh.Neighbourhood key) {
        return BoundedHybridShape.from(key);
    }
}
