package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.planet.PlanetMap;

/**
 * Direct-mapped cache for missing cells in legacy worlds. Every lookup is made
 * after consulting current survey data. It stores only deterministic seed noise,
 * never heights received from the server, edits, world objects or packet snapshots.
 * One lazy 1.5 MiB table for the single horizon worker, with no eviction queues.
 */
final class HorizonSeedHeights {
    private static final int CAPACITY = 1 << 17;
    private static final ThreadLocal<HorizonSeedHeights> LOCAL = ThreadLocal.withInitial(HorizonSeedHeights::new);
    private final long[] keys = new long[CAPACITY];
    private final float[] values = new float[CAPACITY];
    private long seed;
    private boolean ready;

    private HorizonSeedHeights() {}

    static HorizonSeedHeights forSeed(long seed) {
        var cache = LOCAL.get();
        if (!cache.ready || seed != cache.seed) {
            cache.seed = seed;
            cache.ready = true;
            java.util.Arrays.fill(cache.values, Float.NaN);
        }
        return cache;
    }

    float at(double x, double z) {
        // Cell centres are integral on this grid. Preserve the exact sampling
        // function for fractional or out-of-range coordinates if the pitch changes.
        int ix = (int)x, iz = (int)z;
        if (x != ix || z != iz) return PlanetMap.height(seed, x, z);
        long key = ((long)ix << 32) ^ (iz & 0xffffffffL);
        long mixed = key * 0x9E3779B97F4A7C15L;
        int slot = (int)(mixed >>> 47);
        if (keys[slot] == key && !Float.isNaN(values[slot])) return values[slot];
        float height = PlanetMap.height(seed, x, z);
        keys[slot] = key;
        values[slot] = height;
        return height;
    }
}
