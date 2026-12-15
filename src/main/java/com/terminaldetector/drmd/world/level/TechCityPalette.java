package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.entity.ModWorldBlocks;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.Direction;

/** The same layout drives actual chunk blocks, light sources and the survey. */
final class TechCityPalette {
    private TechCityPalette() {}

    // Resolve after block registration. No lookup of optional Create registry entries
    // on a generation worker, even for an individual kinetic socket.
    private static final BlockState[] STATES = states();

    static BlockState state(TechCity.Cell cell) {
        return STATES[cell.ordinal()];
    }

    private static BlockState[] states() {
        var cells=TechCity.Cell.values();
        var states=new BlockState[cells.length];
        for (var cell:cells) states[cell.ordinal()]=switch(cell) {
            case AIR -> Blocks.AIR.getDefaultState();
            case STONE -> Blocks.STONE.getDefaultState();
            case ROAD -> Blocks.GRAY_CONCRETE.getDefaultState();
            case DECK -> Blocks.SMOOTH_STONE.getDefaultState();
            case ARMOUR -> Blocks.POLISHED_BLACKSTONE_BRICKS.getDefaultState();
            case METAL -> Blocks.IRON_BLOCK.getDefaultState();
            case COPPER -> Blocks.WAXED_CUT_COPPER.getDefaultState();
            case TEAL -> Blocks.WAXED_OXIDIZED_CUT_COPPER.getDefaultState();
            case STRIPE -> Blocks.YELLOW_CONCRETE.getDefaultState();
            case GLASS -> Blocks.CYAN_STAINED_GLASS.getDefaultState();
            case SMOKE -> Blocks.BLUE_STAINED_GLASS.getDefaultState();
            case RED -> Blocks.RED_CONCRETE.getDefaultState();
            case WARM -> Blocks.OCHRE_FROGLIGHT.getDefaultState();
            case COOL -> Blocks.SEA_LANTERN.getDefaultState();
            case VIOLET -> Blocks.PEARLESCENT_FROGLIGHT.getDefaultState();
            case WATER -> Blocks.WATER.getDefaultState();
            case NORTH_STEP, SOUTH_STEP -> Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.getDefaultState()
                    .with(Properties.HORIZONTAL_FACING,cell==TechCity.Cell.NORTH_STEP?Direction.NORTH:Direction.SOUTH);
            case LADDER -> Blocks.LADDER.getDefaultState().with(Properties.HORIZONTAL_FACING,Direction.SOUTH);
            case BENCH -> Blocks.CRAFTING_TABLE.getDefaultState();
            case SMITH -> Blocks.SMITHING_TABLE.getDefaultState();
            case BEARING -> ModWorldBlocks.MECHANICAL_BEARING.getDefaultState().with(Properties.FACING,Direction.UP);
            case DRIVE -> ModWorldBlocks.ROTARY_DRIVE.getDefaultState().with(Properties.FACING,Direction.UP);
            case SLIDE -> ModWorldBlocks.SLIDING_BEARING.getDefaultState().with(Properties.FACING,Direction.UP);
            case MOTOR -> ModWorldBlocks.LINEAR_DRIVE.getDefaultState().with(Properties.FACING,Direction.UP);
        };
        return states;
    }
}
