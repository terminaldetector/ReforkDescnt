package com.terminaldetector.drmd.world.store;

import java.util.LinkedHashMap;

/** Server thread only. Misses are shared across pilots, reads are budgeted per pilot.
 * Repeated probes of unexplored cells used to stat up to 79 files per player every pass.
 * Ingestion and parent publication invalidate immediately. The expiry also allows IO retries. */
final class SurfaceLookupBudget {
    static final int MAX_COLD_READS = 8;
    static final int RETRY_TICKS = 600;
    private static final int MAX_MISSES = 4096;
    private final LinkedHashMap<Long, Integer> missing = new LinkedHashMap<>();
    private SurfaceStore store;
    private int now, remaining;

    void beginPlayer(SurfaceStore current, int tick) {
        if (current != store) {
            reset();
            store = current;
        }
        now = tick;
        remaining = MAX_COLD_READS;
    }

    /** Mid-pass revisions are already resident. No extra cold reads while flying. */
    void revisionsOnly(SurfaceStore current, int tick) {
        beginPlayer(current, tick);
        remaining = 0;
    }

    SurfaceSection read(long key) {
        if (store.pending(key)) return null;
        var resident = store.resident(key);
        if (resident != null || remaining == 0) return resident;
        Integer last = missing.get(key);
        if (last != null && now - last >= 0 && now - last < RETRY_TICKS) return null;
        remaining--;
        SurfaceSection section = store.peek(key);
        if (section == null) {
            missing.putLast(key, now);
            if (missing.size() > MAX_MISSES) missing.pollFirstEntry();
        } else {
            missing.remove(key);
        }
        return section;
    }

    void invalidate(long key) { missing.remove(key); }
    void reset() {
        missing.clear();
        store = null;
    }
}
