package com.terminaldetector.drmd.world.portal.mirror;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import java.util.Map;

/** A panel occupies the first two texels outward from its mounting surface. */
public final class MirrorPanelGeometry {
    private MirrorPanelGeometry() {}

    private static final double THICKNESS = 2.0 / 16.0;
    private static final Map<Direction, VoxelShape> SHAPES = Map.of(
            Direction.UP,    VoxelShapes.cuboid(0, 0, 0, 1, THICKNESS, 1),
            Direction.DOWN,  VoxelShapes.cuboid(0, 1 - THICKNESS, 0, 1, 1, 1),
            Direction.EAST,  VoxelShapes.cuboid(0, 0, 0, THICKNESS, 1, 1),
            Direction.WEST,  VoxelShapes.cuboid(1 - THICKNESS, 0, 0, 1, 1, 1),
            Direction.SOUTH, VoxelShapes.cuboid(0, 0, 0, 1, 1, THICKNESS),
            Direction.NORTH, VoxelShapes.cuboid(0, 0, 1 - THICKNESS, 1, 1, 1));

    public static VoxelShape shape(Direction facing) {
        return SHAPES.get(facing);
    }

    public static Vec3d front(BlockPos pos, Vec3d normal) {
        return Vec3d.ofCenter(pos).add(normal.multiply(THICKNESS - .5));
    }
}
