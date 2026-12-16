package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.world.geometry.OrganicBlock;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.terminaldetector.drmd.world.geometry.RigidTerrainBlock;
import net.minecraft.block.*;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.EmptyBlockView;

import java.util.Set;

/** Dry, state-only construction material. Never query live neighbours to classify a block.
 * Tags alone are not evidence that a machine can be moved as an inert block state. */
final class StructuralMaterials {
    private static final Set<Block> GROUND = Set.of(
            Blocks.STONE, Blocks.GRANITE, Blocks.ANDESITE, Blocks.DIORITE, Blocks.DEEPSLATE,
            Blocks.TUFF, Blocks.CALCITE, Blocks.DRIPSTONE_BLOCK, Blocks.NETHERRACK, Blocks.END_STONE,
            Blocks.BLACKSTONE, Blocks.BASALT, Blocks.SMOOTH_BASALT, Blocks.DIRT, Blocks.COARSE_DIRT,
            Blocks.ROOTED_DIRT, Blocks.GRASS_BLOCK, Blocks.PODZOL, Blocks.MYCELIUM, Blocks.CLAY);

    private StructuralMaterials() {}

    // Only dry upright stems. Tips and body segments of a growing column are one species.
    static Block stemFamily(BlockState state) {
        Block block = state.getBlock();
        if (block == Blocks.BAMBOO || block == Blocks.SUGAR_CANE || block == Blocks.CACTUS) return block;
        if (block == Blocks.TWISTING_VINES || block == Blocks.TWISTING_VINES_PLANT) return Blocks.TWISTING_VINES;
        if (block == Blocks.BIG_DRIPLEAF || block == Blocks.BIG_DRIPLEAF_STEM) return Blocks.BIG_DRIPLEAF;
        return null;
    }

    // A body renders in grid coordinates, without the random world-position offset of bamboo.
    // The same narrow, vertically contiguous primitives drive the support graph and body BVH.
    private static final VoxelShape YOUNG_BAMBOO = Block.createCuboidShape(7,0,7,9,16,9);
    private static final VoxelShape BAMBOO = Block.createCuboidShape(6.5,0,6.5,9.5,16,9.5);
    private static final VoxelShape CANE = Block.createCuboidShape(4,0,4,12,16,12);
    private static final VoxelShape CACTUS = Block.createCuboidShape(1,0,1,15,16,15);
    private static final VoxelShape VINE = Block.createCuboidShape(6,0,6,10,16,10);

    static VoxelShape shape(BlockState state) {
        if (BodyLocalGates.supports(state) && state.get(Properties.OPEN)) return BodyLocalGates.openShape(state);
        if (state.isOf(Blocks.BAMBOO)) return state.get(BambooBlock.AGE) == 0 ? YOUNG_BAMBOO : BAMBOO;
        if (state.isOf(Blocks.SUGAR_CANE)) return CANE;
        if (state.isOf(Blocks.CACTUS)) return CACTUS;
        if (stemFamily(state) == Blocks.TWISTING_VINES) return VINE;
        if (stemFamily(state) == Blocks.BIG_DRIPLEAF)
            return state.getOutlineShape(EmptyBlockView.INSTANCE,BlockPos.ORIGIN);
        return state.getCollisionShape(EmptyBlockView.INSTANCE,BlockPos.ORIGIN);
    }

    static boolean wet(BlockState state) {
        return !state.getFluidState().isEmpty() || state.contains(Properties.WATERLOGGED) && state.get(Properties.WATERLOGGED);
    }

    /** Native contents must never enter a state-only palette. These blocks can
     * transmit support, but only a proven path through them can hold a load.
     * Keep unrecognised mod capabilities, protected blocks and multiblock
     * machines out of this path. A waterlogged state must be transferable dry. */
    static boolean nativeRelease(BlockState state) {
        var block = state.getBlock();
        if (block == Blocks.CHEST || block == Blocks.TRAPPED_CHEST || block == Blocks.BARREL
                || block == Blocks.FURNACE || block == Blocks.BLAST_FURNACE || block == Blocks.SMOKER
                || block == Blocks.HOPPER || block == Blocks.DROPPER || block == Blocks.DISPENSER)
            return true;
        return !state.hasBlockEntity() && state.contains(Properties.WATERLOGGED)
                && state.get(Properties.WATERLOGGED)
                && "minecraft".equals(Registries.BLOCK.getId(block).getNamespace())
                && BlastStructuralCollapse.inert(state.with(Properties.WATERLOGGED, false));
    }

    /** These vanilla attachments depend on a wall, ceiling or floor. None can
     * carry it. Never infer this from a modded block's shape or replaceability. */
    static boolean fixture(BlockState state) {
        var block = state.getBlock();
        if (state.isAir() || state.hasBlockEntity() || block instanceof BlockEntityProvider
                || wet(state) || stemFamily(state) != null
                || !"minecraft".equals(Registries.BLOCK.getId(block).getNamespace())) return false;
        return block instanceof PlantBlock || block instanceof CarpetBlock
                || block instanceof ButtonBlock || block instanceof LadderBlock
                || block instanceof LanternBlock || block instanceof TorchBlock
                || block instanceof AbstractPressurePlateBlock || block instanceof AbstractRailBlock
                || block == Blocks.REPEATER || block == Blocks.TRIPWIRE_HOOK
                || state.isIn(BlockTags.CANDLES)
                || block == Blocks.WALL_TORCH || block == Blocks.SOUL_WALL_TORCH
                || block == Blocks.REDSTONE_WALL_TORCH || block == Blocks.REDSTONE_WIRE
                || block == Blocks.VINE || block == Blocks.COCOA || block == Blocks.SNOW
                || block == Blocks.HANGING_ROOTS || block == Blocks.GLOW_LICHEN;
    }

    static boolean eligible(BlockState state) {
        if (state.isAir() || state.hasBlockEntity() || state.getBlock() instanceof BlockEntityProvider
                || wet(state) || (state.isReplaceable() && stemFamily(state) == null) || state.isOf(Blocks.BEDROCK)) return false;
        float hardness = state.getHardness(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
        return Float.isFinite(hardness) && hardness >= 0;
    }

    /** This is a candidate for a separate downward support check, never an anchor by itself.
     * Authored rigid stone, brickwork and loose sediment cannot certify the ground below them. */
    static boolean ground(BlockState state) {
        if (state.getBlock() instanceof OrganicBlock organic) state = organic.source();
        return GROUND.contains(state.getBlock());
    }

    static boolean terrain(BlockState state) {
        return ground(state) || state.isOf(Blocks.SAND) || state.isOf(Blocks.RED_SAND)
                || state.isOf(Blocks.GRAVEL) || state.isOf(Blocks.MOSS_BLOCK)
                || state.isOf(Blocks.SOUL_SOIL) || state.isOf(Blocks.SNOW_BLOCK);
    }

    /** A stationary waterlogged slab or iron hatch can support a load only
     * where its solid actually meets it. Keep eligibility for material transfer
     * independent: fluid, machines and unsupported mechanisms stay in the world. */
    static boolean shapedSupport(BlockState state) {
        var block = state.getBlock();
        return !state.hasBlockEntity() && !(block instanceof BlockEntityProvider)
                && (block instanceof DoorBlock || block instanceof TrapdoorBlock || authoredPartial(state));
    }

    static boolean authoredPartial(BlockState state) {
        // Existing ship saves may contain custom tagged forms that do not subclass vanilla stairs.
        return partial(state) || state.isIn(BlockTags.SLABS) || state.isIn(BlockTags.STAIRS)
                || state.isIn(BlockTags.WALLS) || state.isIn(BlockTags.FENCES) || state.isIn(BlockTags.FENCE_GATES);
    }

    private static boolean partial(BlockState state) {
        Block block = state.getBlock();
        return stemFamily(state) != null || block == Blocks.CHAIN || block instanceof FlowerPotBlock
                || block instanceof PaneBlock || block instanceof SlabBlock || block instanceof StairsBlock
                || block instanceof WallBlock || block instanceof FenceBlock || block instanceof FenceGateBlock
                || CreateAssembly.girder(state);
    }

    /** Automatic transfer is stricter than loading old ship palettes. Plain blocks, pillars,
     * glass and masonry use the same passive block classes in many third-party registries. */
    static boolean passive(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof OrganicBlock organic) return passive(organic.source());
        if (block instanceof RigidTerrainBlock) return passive(OrganicMaterials.materialSource(state));
        var id = Registries.BLOCK.getId(block);
        // The control core and thruster also use vanilla's plain Block class.
        if ("drmd".equals(id.getNamespace())) return "plasma_granite".equals(id.getPath());
        if (state.emitsRedstonePower() || state.hasComparatorOutput() || state.getRenderType() != BlockRenderType.MODEL)
            return false;
        if (terrain(state)) return true;
        if (state.contains(Properties.TRIGGERED) || state.contains(Properties.LIT)
                || !(block instanceof FenceGateBlock) && (state.contains(Properties.POWERED) || state.contains(Properties.OPEN)))
            return false;
        if (partial(state)) return true;
        if (block.hasDynamicBounds()) return false;

        var type = block.getClass();
        if (type == Block.class || type == PillarBlock.class || type == TransparentBlock.class
                || type == StainedGlassBlock.class || type == TintedGlassBlock.class
                || type == GlazedTerracottaBlock.class || type == OxidizableBlock.class
                || type == ExperienceDroppingBlock.class || type == HayBlock.class) return true;

        // Non-vanilla decorative subclasses must be stateless or a conventional log,
        // and have no scheduled growth, active properties or block entity.
        if (id.getNamespace().equals("minecraft") || state.hasRandomTicks()) return false;
        if (block instanceof PillarBlock && state.isIn(BlockTags.LOGS))
            return state.getEntries().size() == 1 && state.contains(PillarBlock.AXIS);
        return state.getEntries().isEmpty() && (state.isIn(BlockTags.PLANKS) || state.isIn(BlockTags.STONE_BRICKS)
                || state.isIn(BlockTags.TERRACOTTA) || state.isIn(BlockTags.WOOL)
                || state.isIn(BlockTags.BASE_STONE_OVERWORLD) || state.isIn(BlockTags.BASE_STONE_NETHER)
                || block instanceof TransparentBlock);
    }
}
