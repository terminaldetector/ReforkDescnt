package com.terminaldetector.drmd.world.compat;

import java.util.ArrayList;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * DH cubic v1 fills a bounded waiting list, then chooses the closest request again
 * when a generation slot becomes available. At flight altitude both passes can
 * choose hundreds of air sections before reaching the ground. Give one in three
 * slots to an existing surface request, alternating scale. The other two slots
 * keep the provider's order, including caves and the interior of the planet.
 * Each instance belongs to one DH queue and is used by its single queue thread.
 */
public final class CubicDhRequestOrder {
    private static final int SEA_Y = 63;
    private static final int STRIDE = 3;
    private static final boolean STATS = Boolean.getBoolean("drmd.cubicDhStats");
    private long issued;
    private long surfaces;

    /** Bit fields from DhSectionPos.encodeCubic. Vertical size stops growing at 2048. */
    static int surfaceBand(long key) {
        int detail = (int) (key & 127);
        // Only rough generation (DH levels 1..12). Level zero may need the server thread.
        if ((key & 128L) == 0 || detail < 7 || detail > 18) return -1;
        int height = 1 << Math.min(detail, 11);
        int minY = (short) (key >>> 48) * height;
        if (SEA_Y < minY || SEA_Y >= minY + height) return -1;
        // Start with a medium tile, then a broad one and a finer one.
        return detail >= 11 ? 1 : detail >= 9 ? 0 : 2;
    }

    private static int rank(long pos, long admission) {
        int band = surfaceBand(pos);
        if (band < 0) return 3;
        int preferred = (int) (admission / STRIDE % 3);
        return (band + 3 - preferred) % 3;
    }

    static boolean nearEarth(int y) {
        return y >= -64 && y < 2063;
    }

    /**
     * Called after DH's regular sort. Rotate a small prefix instead of sorting by
     * a changing comparator. No position is synthesized, dropped or duplicated.
     * Only admissions advance the phase, never retries while the queue is full.
     */
    public void interleave(ArrayList<Long> sorted, int cameraY) {
        if (!nearEarth(cameraY)) return;
        int start = (int) ((STRIDE - issued % STRIDE) % STRIDE);
        for (int slot = start; slot < 3 * STRIDE && slot < sorted.size(); slot += STRIDE) {
            int best = -1;
            int bestRank = 3;
            for (int i = slot; i < sorted.size(); i++) {
                int priority = rank(sorted.get(i), issued + slot);
                if (priority < bestRank) {
                    best = i;
                    bestRank = priority;
                    if (priority == 0) break;
                }
            }
            if (best < 0) break;
            if (best != slot) sorted.add(slot, sorted.remove(best));
        }
    }

    public void admitted() { issued++; }

    /**
     * Use the provider's own distance mapper and tie breaker for candidates of
     * the selected scale. Null delegates the entire choice to native reduceEntries.
     */
    public <T,R> R choose(Map<Long,T> waiting, int targetY,
                          Function<Map.Entry<Long,T>,R> map, BiFunction<R,R,R> reduce) {
        long admission = issued++;
        if (admission % STRIDE != 0 || !nearEarth(targetY)) return null;
        int bestRank = 3;
        R best = null;
        for (var entry : waiting.entrySet()) {
            int priority = rank(entry.getKey(), admission);
            if (priority >= 3 || priority > bestRank) continue;
            R candidate = map.apply(entry);
            best = priority == bestRank ? reduce.apply(best, candidate) : candidate;
            bestRank = priority;
        }
        if (STATS) {
            if (best != null) surfaces++;
            if (admission < 9 || admission % 96 == 0) {
                System.getLogger("drmd.cubicDh").log(System.Logger.Level.INFO,
                        "DH generation picks=" + issued + " surfacePicks=" + surfaces
                                + " waiting=" + waiting.size() + " targetY=" + targetY);
            }
        }
        return best;
    }
}
