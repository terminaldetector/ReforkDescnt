package com.terminaldetector.drmd.hyrender.physics;

import com.terminaldetector.drmd.world.micro.MicroGrid;

import java.util.List;

/**
 * Exact local collision proxy of an engineered 4³ cell. Identical shapes share the same
 * proxy independent of world, material and revision. Organic and thermal cuts use the mesh.
 */
public final class RigidCellShape {
    private final List<MicroGrid.Box> boxes;

    public RigidCellShape(long mask) {
        boxes = List.copyOf(MicroGrid.boxes(mask));
    }

    public List<MicroGrid.Box> boxes() {
        return boxes;
    }

    public record Hit(double fraction, int nx, int ny, int nz, boolean inside) {}

    /**
     * First positive-volume intersection on a block-local line segment. A face shared by two
     * stationary coordinates belongs to the cell on its positive side. Crossing a corner never
     * visits either tangential cell. No distance-dependent nudge, even for long 6DoF sweeps.
     * Returns null for a miss.
     */
    public Hit raycast(double x, double y, double z, double endX, double endY, double endZ) {
        double dx = endX - x, dy = endY - y, dz = endZ - z;
        if (!Double.isFinite(dx) || !Double.isFinite(dy) || !Double.isFinite(dz)
                || (dx == 0 && dy == 0 && dz == 0)) return null;
        double nearest = 1;
        int axis = 0;
        boolean inside = false;
        for (int i = 0; i < boxes.size(); i++) {
            var b = boxes.get(i);
            if (dx == 0 && (x < b.minX() || x >= b.maxX())
                    || dy == 0 && (y < b.minY() || y >= b.maxY())
                    || dz == 0 && (z < b.minZ() || z >= b.maxZ())) continue;
            double tx = dx == 0 ? Double.NEGATIVE_INFINITY : ((dx > 0 ? b.minX() : b.maxX()) - x) / dx;
            double ty = dy == 0 ? Double.NEGATIVE_INFINITY : ((dy > 0 ? b.minY() : b.maxY()) - y) / dy;
            double tz = dz == 0 ? Double.NEGATIVE_INFINITY : ((dz > 0 ? b.minZ() : b.maxZ()) - z) / dz;
            double enter = Math.max(tx, Math.max(ty, tz));
            double start = Math.max(0, enter);
            if (start >= nearest) continue;
            if (dx != 0 && ((dx > 0 ? b.maxX() : b.minX()) - x) / dx <= start
                    || dy != 0 && ((dy > 0 ? b.maxY() : b.minY()) - y) / dy <= start
                    || dz != 0 && ((dz > 0 ? b.maxZ() : b.minZ()) - z) / dz <= start) continue;
            nearest = start;
            inside = enter < 0;
            if (inside) {
                double ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
                axis = ax >= ay && ax >= az ? 1 : ay >= az ? 2 : 3;
            } else axis = tx == enter ? 1 : ty == enter ? 2 : 3;
            if (nearest == 0) break;
        }
        return axis == 0 ? null : new Hit(nearest, axis == 1 ? (dx > 0 ? -1 : 1) : 0,
                axis == 2 ? (dy > 0 ? -1 : 1) : 0, axis == 3 ? (dz > 0 ? -1 : 1) : 0, inside);
    }
}
