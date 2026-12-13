package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.world.micro.MicroGrid;

/** Maps the exact server ray entry to one occupied quarter-cell in the block's own frame. */
public final class HullChisel {
    private static final double EPS = 1e-7;

    private HullChisel() {}

    public static long select(Vec3 point, Vec3 normal, Vec3 direction, long occupied) {
        if (!Double.isFinite(point.lengthSquared()) || !Double.isFinite(direction.lengthSquared())
                || normal.lengthSquared() != 1 || normal.dot(direction) >= 0) return 0;
        int x = quarter(point.x(), normal.x(), direction.x());
        int y = quarter(point.y(), normal.y(), direction.y());
        int z = quarter(point.z(), normal.z(), direction.z());
        return MicroGrid.inRange(x, y, z) ? occupied & (1L << MicroGrid.index(x, y, z)) : 0;
    }

    private static int quarter(double point, double normal, double direction) {
        // Step inward on the struck face. For a diagonal edge crossing, choose the
        // side the ray enters. A stationary coordinate belongs to the positive side.
        double scaled = (point - EPS * normal) * MicroGrid.EDGE;
        double seam = Math.rint(scaled);
        if (normal == 0 && Math.abs(scaled - seam) < 1e-10)
            return (int) seam - (direction < -1e-12 ? 1 : 0);
        return (int) Math.floor(scaled);
    }
}
