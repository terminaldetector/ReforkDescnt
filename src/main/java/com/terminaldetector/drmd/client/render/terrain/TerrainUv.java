package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;

/** Sample the original baked face in its own plane. A grass ramp unfolds
 * the upper XZ texture down to the opposite edge of the lower block.
 * Use the quarter-cell lattice so displacement never stretches a seam apart. */
enum TerrainUv {
    TOP(0, 2), SIDE_X(0, 1), SIDE_Z(2, 1),
    NORTH(0, 2), SOUTH(0, 2), WEST(0, 2), EAST(0, 2);

    final int uAxis;
    final int vAxis;

    TerrainUv(int uAxis, int vAxis) {
        this.uAxis = uAxis;
        this.vAxis = vAxis;
    }

    // HybridMesh directions are DOWN, UP, NORTH, SOUTH, WEST, EAST.
    static TerrainUv of(int direction, boolean topTemplate) {
        if (direction < 2) return TOP;
        if (!topTemplate) return direction < 4 ? SIDE_X : SIDE_Z;
        return switch (direction) {
            case 2 -> NORTH;
            case 3 -> SOUTH;
            case 4 -> WEST;
            case 5 -> EAST;
            default -> throw new IllegalArgumentException("Unknown terrain face");
        };
    }

    double u(Point p) {
        return switch (this) {
            case WEST -> 1 - p.y();
            case EAST -> p.y();
            case SIDE_Z -> p.z();
            default -> p.x();
        };
    }

    double v(Point p) {
        return switch (this) {
            case NORTH -> 1 - p.y();
            case TOP, WEST, EAST -> p.z();
            default -> p.y();
        };
    }
}
