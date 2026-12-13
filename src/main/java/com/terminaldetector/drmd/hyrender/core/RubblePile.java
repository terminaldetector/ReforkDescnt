package com.terminaldetector.drmd.hyrender.core;

/** Loose material has no authored faces. A pile grows from its centre outwards,
 * never removing an occupied cell or increasing the volume of the incoming piece. */
public final class RubblePile {
    public static final int MAX_FRAGMENT = 32;
    public static final int CAPACITY = 48;
    private static final long[] BY_VOLUME = masks();

    private RubblePile() {}

    private static long[] masks() {
        // 4x4 footprint, centre, sides and corners. Start the next crest before
        // filling corners; every new quarter has a solid quarter directly below it.
        int[] order = {
                5,6,10,9, 1,14,7,8,2,13,4,11,
                21,22,26,25, 0,15,3,12, 17,30,23,24,18,29,20,27,
                37,38,42,41, 16,31,19,28, 33,46,39,40,34,45,36,43,
                32,47,35,44
        };
        long[] masks = new long[CAPACITY+1];
        for (int i = 0; i < order.length; i++) masks[i+1] = masks[i] | (1L << order[i]);
        return masks;
    }

    public static boolean isPile(long mask) {
        int volume = Long.bitCount(mask);
        return volume > 0 && volume <= CAPACITY && mask == BY_VOLUME[volume];
    }

    /** Only a whole heap detached from a known loose owner can move into a fresh
     * cell above the normal shard limit. The body's revision starts at zero and
     * is independent of the source material's edit receipt. */
    public static boolean canRelocate(long mask, long bodyRevision, boolean looseOwner) {
        return looseOwner && bodyRevision == 0 && isPile(mask);
    }

    /** Returns zero on refusal. A partially excavated pile must never be filled over
     * its remaining cells. In particular, a failed settlement leaves its actor alive. */
    public static long combine(long existing, long incoming) {
        int added = Long.bitCount(incoming);
        int total = Long.bitCount(existing) + added;
        if (added == 0 || added > MAX_FRAGMENT || total > CAPACITY
                || existing != 0 && !isPile(existing)) return 0;
        return BY_VOLUME[total];
    }
}
