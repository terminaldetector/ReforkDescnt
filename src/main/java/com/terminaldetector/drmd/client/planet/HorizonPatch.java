package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;

/**
 * The range of one world-aligned ring in a completed CPU mesh. The stamp is shared
 * only by exact copies, allowing an unchanged GPU page to survive a neighbouring edit
 * even when an extra relief patch has shifted all subsequent array offsets.
 */
record HorizonPatch(HorizonGrid.Bounds outer, HorizonGrid.Bounds inner, int pitch, int nextPitch,
                    int first, int end, int detailUsed, int remaining, HorizonPageBounds[] stamp) {
    boolean reusable(HorizonGrid.Bounds bounds, HorizonGrid.Bounds hole, int cell, int outside,
                     int budget, long[] changed) {
        if (!outer.equals(bounds) || !java.util.Objects.equals(inner, hole)
                || pitch != cell || nextPitch != outside || budget < detailUsed
                // A previous pass may have skipped a nine-face patch but still
                // fitted a cheaper peak. Revisit that decision if headroom changed.
                || (remaining < SurveyPatch.DETAIL_COST && budget != detailUsed + remaining)) return false;
        for (long key : changed) if (affected(key)) return false;
        return true;
    }

    boolean affected(long key) {
        int level = SectionKey.level(key);
        if (SectionKey.cellSize(level) > Math.max(nextPitch, SectionKey.BASE_CELL)) return false;
        // The fine ring samples the next pitch across its edge. At an intermediate
        // seam vertex, even the neighbouring coarse endpoint consults four samples.
        long side = SectionKey.sectionSize(level);
        long x = SectionKey.sectionX(key) * side, z = SectionKey.sectionZ(key) * side;
        long pad = 2L * Math.max(nextPitch, SectionKey.BASE_CELL);
        if (x >= outer.maxX()+pad || z >= outer.maxZ()+pad ||
                x+side <= outer.minX()-pad || z+side <= outer.minZ()-pad) return false;
        return inner == null || x < inner.minX()+pad || z < inner.minZ()+pad ||
                x+side > inner.maxX()-pad || z+side > inner.maxZ()-pad;
    }
}
