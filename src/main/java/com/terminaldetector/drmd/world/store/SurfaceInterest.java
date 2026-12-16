package com.terminaldetector.drmd.world.store;

import java.util.LinkedHashSet;
import java.util.function.LongPredicate;

/**
 * Per-pilot lookahead and revision priority inside the existing section budget.
 * Does not generate a chunk. The normal three-by-three survey remains first for
 * new regions. Spare bandwidth visits the apron of the finer high-altitude rings.
 */
final class SurfaceInterest {
    private final LinkedHashSet<Long> revisions = new LinkedHashSet<>();
    private int cursor;
    private int lastX, lastZ;
    private boolean located, watchesEarth;
    private int forwardX, forwardZ;
    private static final int MAX_PROBES = 24;
    private static final int[][] APRON = apron();

    boolean hasRevisions() { return !revisions.isEmpty(); }

    void watchEarth(boolean active) { watchesEarth = active; }

    void changed(long key) {
        revisions.add(key);
        if (revisions.size() > MemorySectionStorage.STREAM_CAPACITY) revisions.removeFirst();
    }

    void delivered(long key) {
        revisions.remove(key);
    }

    void move(int x, int z) { move(x, z, 20); }

    /** Predict two seconds from actual elapsed time. A scheduler skip, pause or
     * portal jump must not project an enormous velocity down the next corridor. */
    void move(int x, int z, int elapsed) {
        long dx = (long)x - lastX, dz = (long)z - lastZ;
        boolean continuous = located && elapsed > 0 && elapsed <= 40
                && Math.abs(dx) <= 512 && Math.abs(dz) <= 512;
        forwardX = x + (continuous ? Math.clamp(dx * 40 / elapsed, -512, 512) : 0);
        forwardZ = z + (continuous ? Math.clamp(dz * 40 / elapsed, -512, 512) : 0);
        lastX = x;
        lastZ = z;
        located = true;
    }

    boolean observes(long key) {
        if (watchesEarth && EarthSurfaceWindow.contains(key)) return true;
        int level = SectionKey.level(key);
        return located && Math.abs(SectionKey.sectionX(key) - SectionKey.sectionOf(lastX, level)) <= reach(level)
                && Math.abs(SectionKey.sectionZ(key) - SectionKey.sectionOf(lastZ, level)) <= reach(level);
    }

    /** Service an already displayed edit before a new survey, including tiles
     * no longer in the small immediate window. Never hold up an unfinished fold. */
    boolean revision(LongPredicate send) {
        int tries = Math.min(8, revisions.size());
        for (int i = 0; i < tries; i++) {
            long key = revisions.removeFirst();
            // A delivered radial chart can remain visible from orbit while the
            // pilot is far outside the XZ apron of the original survey.
            if (SurfaceChart.tag(key) == 0 && !observes(key)) continue;
            if (send.test(key)) return true;
            revisions.add(key);
        }
        return false;
    }

    int extend(int budget, LongPredicate send) {
        int sent = 0;
        for (int i = 0; i < MAX_PROBES && sent < budget; i++) {
            int[] at = APRON[cursor];
            cursor = (cursor + 1) % APRON.length;
            int level = at[0];
            int x = SectionKey.sectionOf(forwardX, level) + at[1];
            int z = SectionKey.sectionOf(forwardZ, level) + at[2];
            if (send.test(SectionKey.of(level, x, z))) sent++;
        }
        return sent;
    }

    // With the 1.8x altitude refinement, a ring extends at most 104 cells,
    // plus its coarse boundary neighbours. The outer crop limits L3 and L4.
    private static int reach(int level) {
        return level < 3 ? 4 : level == 3 ? 3 : level == 4 ? 2 : 1;
    }

    private static int[][] apron() {
        var offsets = new java.util.ArrayList<int[]>();
        for (int radius = 2; radius <= 4; radius++) {
            for (int l = 0; l <= SectionKey.MAX_LEVEL && radius <= reach(l); l++) {
                for (int z = -radius; z <= radius; z++)
                    for (int x = -radius; x <= radius; x++)
                        if (Math.max(Math.abs(x), Math.abs(z)) == radius)
                            offsets.add(new int[]{l, x, z});
            }
        }
        return offsets.toArray(int[][]::new);
    }
}
