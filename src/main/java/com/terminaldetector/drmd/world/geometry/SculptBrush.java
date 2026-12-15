package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.micro.MicroGrid;

/** Sphere in the block's local frame. Its coordinates may lie outside the
 * block when a single stroke straddles a block, chunk or cubic section seam. */
record SculptBrush(double x, double y, double z, double radius) {
    static final double MIN_RADIUS = .25;
    static final double MAX_RADIUS = 1.5;

    SculptBrush {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !(radius >= MIN_RADIUS && radius <= MAX_RADIUS)) {
            throw new IllegalArgumentException("Invalid terrain brush");
        }
    }

    private static double gap(double centre) {
        return Math.max(0, Math.max(HybridCellRaster.MIN - centre, centre - HybridCellRaster.MAX));
    }

    /** Broad phase including possible overhangs outside the unit cube. */
    boolean reachesBlock() {
        double dx = gap(x), dy = gap(y), dz = gap(z);
        return dx*dx + dy*dy + dz*dz <= radius*radius;
    }

    /** Sample the centre of each warped hexahedron, including empty sites
     * when restoring. The same lattice drives visible faces and collision. */
    long selection(HybridMesh mesh, boolean restore) {
        long cells = mesh.occupancy();
        if (cells == MicroGrid.EMPTY || !reachesBlock()) return 0;
        long candidates = restore ? ~cells : cells;
        long selected = 0;
        while (candidates != 0) {
            int bit = Long.numberOfTrailingZeros(candidates);
            candidates &= candidates - 1;
            int i = bit & 3, j = bit >>> 4, k = bit >>> 2 & 3;
            double sx = 0, sy = 0, sz = 0;
            for (int corner = 0; corner < 8; corner++) {
                var p = mesh.vertex(i + (corner & 1), j + (corner >>> 2), k + (corner >>> 1 & 1));
                sx += p.x();
                sy += p.y();
                sz += p.z();
            }
            double dx = sx*.125 - x, dy = sy*.125 - y, dz = sz*.125 - z;
            if (dx*dx + dy*dy + dz*dz <= radius*radius) selected |= 1L << bit;
        }
        return selected;
    }
}
