package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.EarthSurfaceWindow;
import com.terminaldetector.drmd.world.store.SectionKey;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.List;

/** Read-only annotations on the visible terrain. The server owns the actual impacts.
 * No extra quads, terrain samples, height offsets or physical owners. */
public final class PendingImpactMap {
    public static final PendingImpactMap EMPTY = new PendingImpactMap(List.of());
    public static final long NONE = Long.MIN_VALUE;
    private final long[] points;
    private final LongOpenHashSet[] byLevel = new LongOpenHashSet[SectionKey.MAX_LEVEL + 1];
    // Earth draws L0 colours only inside its fixed survey footprint.
    private final LongOpenHashSet earthCells = new LongOpenHashSet(0);

    PendingImpactMap(List<Long> columns) {
        points = new long[columns.size()];
        if (!columns.isEmpty()) {
            for (int i = 0; i < byLevel.length; i++) byLevel[i] = new LongOpenHashSet(columns.size());
            for (int i = 0; i < points.length; i++) {
                long point = columns.get(i);
                points[i] = point;
                int x = (int)(point >> 32), z = (int) point;
                int r = EarthSurfaceWindow.RADIUS;
                if (x >= -r && x < r && z >= -r && z < r) earthCells.add(cell(x, z, 0));
                for (int level = 0; level < byLevel.length; level++)
                    byLevel[level].add(cell(x, z, level));
            }
        }
    }

    private static long cell(int x, int z, int level) {
        int pitch = SectionKey.cellSize(level);
        return ((long) Math.floorDiv(x, pitch) << 32) | (Math.floorDiv(z, pitch) & 0xffffffffL);
    }

    boolean matches(List<Long> columns) {
        if (points.length != columns.size()) return false;
        for (int i = 0; i < points.length; i++) if (points[i] != columns.get(i)) return false;
        return true;
    }

    boolean sameEarth(PendingImpactMap other) { return earthCells.equals(other.earthCells); }
    boolean sameTints(PendingImpactMap other) {
        if (points.length == 0 || other.points.length == 0) return points.length == other.points.length;
        // All coarser grids are dyadic reductions of these exact L0 footprints.
        return byLevel[0].equals(other.byLevel[0]);
    }

    /** One colour cue per covered patch. Reduce contrast when many chunks share a coarse pixel. */
    int tint(int x, int z, int level, int rgb) {
        if (points.length == 0 || !byLevel[level].contains(cell(x, z, level))) return rgb;
        int strength = Math.max(2, 6 - level);
        int r = ((rgb >> 16 & 255) * (8 - strength) + 255 * strength) >> 3;
        int g = ((rgb >> 8 & 255) * (8 - strength) + 145 * strength) >> 3;
        int b = ((rgb & 255) * (8 - strength) + 25 * strength) >> 3;
        return (r << 16) | (g << 8) | b;
    }

    /** The HUD can still locate a pending column when the ground is not yet surveyed or DH owns it. */
    public long nearest(double x, double z) {
        long nearest = NONE;
        double distance = Double.POSITIVE_INFINITY;
        for (long point : points) {
            double dx = (int)(point >> 32) + .5 - x, dz = (int)point + .5 - z;
            double d = dx * dx + dz * dz;
            if (d < distance) {
                nearest = point;
                distance = d;
            }
        }
        return nearest;
    }
}
