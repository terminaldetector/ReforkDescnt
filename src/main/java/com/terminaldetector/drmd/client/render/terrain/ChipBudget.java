package com.terminaldetector.drmd.client.render.terrain;

/** Shared by all cuts on the client. A saturated budget discards cosmetic work immediately. */
final class ChipBudget {
    static final int CAPACITY = 128;
    private static final int MAX_BIRTHS = 16;
    private int issued;

    void beginTick() { issued = 0; }

    int claim(long removed, double distanceSq, int radius, int limit, int live) {
        int room = Math.min(CAPACITY, limit) - live;
        if (room <= 0 || issued >= MAX_BIRTHS || removed == 0 || !(distanceSq < radius * radius)) return 0;
        int wanted = Math.min(6, 1 + (Long.bitCount(removed) + 3) / 4);
        if (distanceSq > .25 * radius * radius) wanted /= 2;
        int n = Math.min(Math.min(room, MAX_BIRTHS - issued), wanted);
        issued += n;
        return n;
    }

    // Stratify over set bits, never across an intact subcell. A tiny cut can emit both grit and dust.
    static int sample(long removed, int i, int count) {
        int rank = (2 * i + 1) * Long.bitCount(removed) / (2 * count);
        return Long.numberOfTrailingZeros(Long.expand(1L << rank, removed));
    }
}
