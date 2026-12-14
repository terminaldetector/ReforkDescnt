package com.terminaldetector.drmd.world.contraption;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

/** An open vanilla gate has no actor collision at all. Retain two real folded
 * leaves in the local grid so either one can be hit, gripped or closed from
 * both sides. A 10/16 passage remains between them. */
final class BodyLocalGates {
    private BodyLocalGates() {}

    private static final VoxelShape[] OPEN = leaves();

    static boolean supports(BlockState state) {
        return state.getBlock() instanceof FenceGateBlock && state.isIn(BlockTags.FENCE_GATES)
                && !state.hasBlockEntity() && !StructuralMaterials.wet(state);
    }

    static VoxelShape openShape(BlockState state) {
        return OPEN[state.get(Properties.HORIZONTAL_FACING).getId() * 2
                + (state.get(FenceGateBlock.IN_WALL) ? 1 : 0)];
    }

    private static VoxelShape[] leaves() {
        var shapes = new VoxelShape[12];
        for (var face : Direction.Type.HORIZONTAL) for (int wall=0;wall<=1;wall++) {
            int low=5-3*wall, high=16-3*wall;
            int start=face.getDirection()==Direction.AxisDirection.POSITIVE?7:0;
            int end=start+9;
            boolean x=face.getAxis()==Direction.Axis.X;
            shapes[face.getId()*2+wall]=VoxelShapes.union(
                    x?Block.createCuboidShape(start,low,0,end,high,3):Block.createCuboidShape(0,low,start,3,high,end),
                    x?Block.createCuboidShape(start,low,13,end,high,16):Block.createCuboidShape(13,low,start,16,high,end));
        }
        return shapes;
    }
}
