package com.terminaldetector.drmd.client.render.terrain;

/** Shared by all cuts on the client. A saturated budget discards cosmetic work immediately. */
final class ChipBudget {
    static final int CAPACITY = 128;
    static final int MAX_BIRTHS = 16;
    static final int MAX_CONTACTS = 16;
    private int issued;
    private int crowdedTicks, slowTicks;

    void beginTick() {
        issued = crowdedTicks = slowTicks = 0;
    }

    void beginTick(int fps, int bursts) {
        issued = 0;
        // Hold for a few ticks so consecutive network batches do not oscillate.
        // Zero is Minecraft's uninitialised FPS counter, not an overloaded GPU.
        crowdedTicks = bursts >= MAX_BIRTHS / 2 || fps > 0 && fps < 30
                ? 8 : Math.max(0, crowdedTicks - 1);
        slowTicks = fps > 0 && fps < 20 ? 8 : Math.max(0, slowTicks - 1);
    }

    private int births() { return slowTicks > 0 ? 4 : crowdedTicks > 0 ? 8 : MAX_BIRTHS; }

    int claim(long removed, double distanceSq, int radius, int limit, int live) {
        int room = Math.min(CAPACITY, limit) - live;
        if (room <= 0 || issued >= births() || removed == 0 || !(distanceSq < radius * radius)) return 0;
        int wanted = Math.min(crowdedTicks > 0 ? 3 : 6, 1 + (Long.bitCount(removed) + 3) / 4);
        if (distanceSq > .25 * radius * radius) wanted /= 2;
        int n = Math.min(Math.min(room, births() - issued), wanted);
        issued += n;
        return n;
    }

    // Vanilla particle collision can enter the full 6DoF terrain solver. Only close, solid
    // chips justify that cost. Cosmetic dust still follows the local gravity field.
    static boolean contact(double distanceSq, int radius, int contacts, boolean dust) {
        return !dust && contacts < MAX_CONTACTS && distanceSq <= .25 * radius * radius;
    }

    boolean allowContact(double distanceSq, int radius, int contacts, boolean dust) {
        int limit = slowTicks > 0 ? 2 : crowdedTicks > 0 ? 4 : MAX_CONTACTS;
        return contacts < limit && contact(distanceSq, radius, contacts, dust);
    }

    // Stratify over set bits, never across an intact subcell. A tiny cut can emit both grit and dust.
    static int sample(long removed, int i, int count) {
        int rank = (2 * i + 1) * Long.bitCount(removed) / (2 * count);
        return Long.numberOfTrailingZeros(Long.expand(1L << rank, removed));
    }

    // X, Z, Y have strides 1, 4, 16. Treat the unknown neighbouring block as open
    // for this cosmetic impulse without requesting a world read. Never aim an initial
    // component into a surviving adjacent subcell, including on bit 63.
    static double impulse(long remaining, int bit, int stride, double jitter) {
        int coordinate = bit / stride & 3;
        boolean negative = coordinate > 0 && (remaining & 1L << (bit - stride)) != 0;
        boolean positive = coordinate < 3 && (remaining & 1L << (bit + stride)) != 0;
        if (negative && positive) return 0;
        if (negative || positive) return (negative ? 1 : -1) * (.055 + Math.abs(jitter));
        return (coordinate - 1.5) * .045 + jitter;
    }
}
