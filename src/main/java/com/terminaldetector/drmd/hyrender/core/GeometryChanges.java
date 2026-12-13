package com.terminaldetector.drmd.hyrender.core;

/**
 * Owner-thread invalidation cursors for one geometry frame. No consumer lists,
 * retained actors or per-write allocations. These epochs are cache keys, never
 * persisted material revisions. Two subscribers can observe the same commit.
 */
public final class GeometryChanges {
    public static final int API = 1;
    private static final int HISTORY = 128, PAGES = 4096;
    private final int[] xyz = new int[3 * HISTORY];
    private final long[] pages = new long[PAGES];
    private long epoch;

    /** A hash collision can only cause a redundant refresh after history rollover. */
    private static int page(int x, int y, int z) {
        int h = x * 73856093 ^ y * 19349663 ^ z * 83492791;
        h ^= h >>> 16;
        return h & (PAGES - 1);
    }

    public void changed(int x, int y, int z) {
        int offset = ((int)epoch & (HISTORY - 1)) * 3;
        xyz[offset] = x;
        xyz[offset+1] = y;
        xyz[offset+2] = z;
        pages[page(x >> 4, y >> 4, z >> 4)] = ++epoch;
    }

    public Cursor subscribe() { return new Cursor(); }

    public final class Cursor {
        private long observed = epoch;

        public void reset() { observed = epoch; }

        /** Consume changes since the previous poll. Bounds are inclusive and in blocks.
         * Moving the watched volume requires recapturing the view before resetting. */
        public boolean poll(int x0, int y0, int z0, int x1, int y1, int z1) {
            if (x1 < x0 || y1 < y0 || z1 < z0) throw new IllegalArgumentException("Inverted region");
            long from = observed;
            observed = epoch;
            if (from == epoch) return false;
            if (epoch - from <= HISTORY) {
                for (long n = from; n != epoch; n++) {
                    int offset = ((int)n & (HISTORY - 1)) * 3;
                    if (xyz[offset] >= x0 && xyz[offset] <= x1
                            && xyz[offset+1] >= y0 && xyz[offset+1] <= y1
                            && xyz[offset+2] >= z0 && xyz[offset+2] <= z1) return true;
                }
                return false;
            }
            // Bulk excavation must not make a swarm scan every individual edit.
            int dx = (x1 >> 4) - (x0 >> 4) + 1;
            int dy = (y1 >> 4) - (y0 >> 4) + 1;
            int dz = (z1 >> 4) - (z0 >> 4) + 1;
            if (dx > 256 || dy > 256 || dz > 256 || dx * dy * dz > 256) return true;
            for (int x = x0 >> 4; x <= (x1 >> 4); x++)
                for (int y = y0 >> 4; y <= (y1 >> 4); y++)
                    for (int z = z0 >> 4; z <= (z1 >> 4); z++)
                        if (pages[page(x,y,z)] > from) return true;
            return false;
        }
    }
}
