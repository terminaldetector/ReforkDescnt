package com.terminaldetector.drmd.world.compat;

import java.util.Arrays;

/**
 * Memoize only positive neighbour tests within one native scheduling pass.
 * BCC applies completions and evicts outside that pass. Its ready branch runs
 * before lock checks and clears a FULL cube from pending before returning true.
 * The cache holds no chunk references, only cube keys and requested status enums.
 */
public final class CubicReadyNeighbours {
    private static final int SIZE = 2048;
    private final long[] keys = new long[SIZE];
    private final Object[] stages = new Object[SIZE];
    private boolean active;

    public void begin() {
        Arrays.fill(stages, null);
        active = true;
    }

    public void end() { active = false; }

    private static int slot(long key) {
        long mixed = key * 0x9e3779b97f4a7c15L;
        return (int) (mixed >>> 53);
    }

    public boolean ready(long key, Object stage, int depth) {
        if (!active || depth < 1 || depth > 6 || stage == null) return false;
        int slot = slot(key);
        return stages[slot] == stage && keys[slot] == key;
    }

    public void remember(long key, Object stage, int depth) {
        if (!active || depth < 1 || depth > 6 || stage == null) return;
        int slot = slot(key);
        stages[slot] = stage;
        keys[slot] = key;
    }
}
